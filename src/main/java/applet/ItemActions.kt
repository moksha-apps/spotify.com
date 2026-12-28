package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

private data class Option(val path: String, val title: String, val label: String, val inverse: String, val token: String) {
    val rename get() = label in listOf("Change playlist name", "Draft playlist name", "Change display name", "Draft display name")
    val draft get() = rename && label.startsWith("Draft ")
}

private val batchLabels = setOf(
    "Add to Liked Songs", "Remove from Liked Songs", "Save to Your Library", "Remove from Your Library",
    "Save to Your Episodes", "Remove from Your Episodes", "Mark as played", "Mark as unplayed",
)

private fun resource(path: String) = MessageDigest.getInstance("SHA-256")
    .digest(path.toByteArray()).joinToString("") { "%02x".format(it) }

// Keep only the opaque receipt key. Neither the labels nor the Spotify links
// need to survive closing the player. Serialize even across activity recreation.
private val actionLock = Mutex()

private class Changes(val session: Session, val prefs: SharedPreferences) {
    var working by mutableStateOf(false)
    var message by mutableStateOf("")
    var blocked by mutableStateOf(true)
    var review by mutableStateOf(false)
    var undo by mutableStateOf<Option?>(null)
    var epoch by mutableStateOf<String?>(null)
    var owner by mutableStateOf<String?>(null)

    fun invalidate() {
        owner = null
        undo = null
        message = ""
        review = false
        blocked = true
    }

    private suspend fun requireOwner(expected: String, generation: String?) {
        check(session.accountScope("main") == expected && owner == expected && epoch == generation)
        currentCoroutineContext().ensureActive()
    }

    private suspend fun save(scope: String, key: Submission?, reviewed: Boolean = false) {
        withContext(Dispatchers.IO) {
            val editor = prefs.edit()
            if (key == null) editor.remove(scope) else editor.putString(scope, JSONObject()
                .put("context", key.context).put("command", key.command).put("target", key.target)
                .put("submissionId", key.submissionId).put("attemptId", key.attemptId)
                .put("beforeRevision", key.beforeRevision).put("reviewed", reviewed).toString())
            check(editor.commit())
        }
    }

    suspend fun reconcile(option: Option? = null, acknowledge: Boolean = false, name: String? = null): Boolean {
        if (working) return false
        var confirmed = false
        working = true
        val expected = owner
        val generation = epoch
        val maySend = option != null && !blocked && expected != null
        val mayReview = acknowledge && review
        blocked = true
        review = false
        try {
            actionLock.withLock {
                val scope = session.accountScope("main") ?: run { invalidate(); return false }
                if (generation != epoch || (expected != null && scope != expected)) return false
                owner = scope
                val stored = withContext(Dispatchers.IO) { prefs.getString(scope, null)?.let { JSONObject(it) } }
                requireOwner(scope, generation)
                val key: Submission
                val status: String?
                val reviewed = stored?.optBoolean("reviewed") == true
                if (stored != null) {
                    key = Submission(stored.getString("context"), stored.getString("command"), stored.getString("target"),
                        stored.getString("submissionId"), stored.getString("attemptId"), stored.getString("beforeRevision"))
                    status = if (reviewed) "reviewed" else session.lookup(key)?.status
                } else if (maySend) {
                    checkNotNull(option)
                    check(option.rename == (name != null))
                    undo = null
                    val target = resource(option.path)
                    val revision = session.actionRevision("main", "changeItem", target)
                    requireOwner(scope, generation)
                    key = Submission("main", "changeItem", target, UUID.randomUUID().toString(),
                        UUID.randomUUID().toString(), revision)
                    save(scope, key)
                    requireOwner(scope, generation)
                    val args = JSONObject().put("token", option.token)
                    if (name != null) args.put("name", name)
                    val handle = session.perform(key, args, ControlJson)
                    status = try {
                        withContext(NonCancellable) { handle.await().status }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        requireOwner(scope, generation)
                        session.lookup(key)?.status
                    }
                } else {
                    blocked = false
                    return false
                }
                requireOwner(scope, generation)
                when (status) {
                    null -> message = "No change recorded. Check Spotify before trying again."
                    "dispatched" -> { message = "Waiting for Spotify. Check again shortly."; return false }
                    "uncertain" -> if (!mayReview) {
                        message = "Spotify may have made the change. Check the player before acknowledging. Nothing will be repeated."
                        review = true
                        return false
                    } else message = "Reviewed. No further input sent."
                    "confirmed" -> {
                        message = when {
                            stored != null -> "Spotify confirmed the previous step. Check the page for any unsaved edits."
                            option?.draft == true -> "Name filled in. Review all details and choose Save or Cancel in Spotify."
                            else -> "Change visible on Spotify."
                        }
                        if (stored == null && option?.inverse?.isNotBlank() == true) undo = option
                    }
                    "rejected", "cancelled" -> message = "Change refused or cancelled. Check the current item in Spotify."
                    "reviewed" -> message = "Review complete."
                    else -> error("Unknown outcome")
                }
                if (status != null) {
                    if (!reviewed) save(scope, key, true)
                    requireOwner(scope, generation)
                    session.markReviewed(key)
                }
                save(scope, null)
                confirmed = status == "confirmed" && stored == null && scope == owner && generation == epoch
                blocked = false
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            message = "Could not verify the last change. Check the player and refresh."
        } finally {
            working = false
        }
        return confirmed
    }
}

@Composable internal fun ItemActions(session: Session, path: String?, close: () -> Unit, visit: (PlayerPage?) -> Unit) {
    val context = LocalContext.current
    val changes = remember(session) { Changes(session, context.getSharedPreferences("item-receipts", Context.MODE_PRIVATE)) }
    val tasks = rememberCoroutineScope()
    var options by remember(session, path) { mutableStateOf(emptyList<Option>()) }
    var chosen by remember(session, path) { mutableStateOf<Option?>(null) }
    var batch by remember(session, path, changes.epoch) { mutableStateOf(emptyList<Option>()) }
    var confirming by remember(session, path, changes.epoch) { mutableStateOf(false) }
    var running by remember(session, path) { mutableStateOf(false) }
    var stopped by remember(session, path) { mutableStateOf(false) }
    var completed by remember(session, path) { mutableIntStateOf(0) }
    var refresh by remember(session) { mutableIntStateOf(0) }
    val dismiss by rememberUpdatedState(close)
    LaunchedEffect(session) {
        session.onSignal { signal ->
            if (signal is SessionSignal.Account && signal.context == "main") {
                if (!signal.verified || changes.epoch != signal.epoch) {
                    if (changes.owner != null) dismiss()
                    changes.invalidate()
                    options = emptyList()
                    chosen = null
                    changes.epoch = if (signal.verified) signal.epoch else null
                }
            }
        }.use { awaitCancellation() }
    }
    LaunchedEffect(session, changes.epoch, refresh, path) {
        options = emptyList()
        chosen = null
        batch = emptyList()
        confirming = false
        if (path == null && withContext(Dispatchers.IO) {
                runCatching { changes.prefs.all.isEmpty() }.getOrDefault(false)
            }) return@LaunchedEffect
        while (changes.working) delay(100)
        changes.reconcile()
        val owner = changes.owner ?: return@LaunchedEffect
        if (path == null) return@LaunchedEffect
        val query = Query("main", "itemActions", mapOf("feedKey" to "active"), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    options = if (state is FeedState.Rows && !state.cached && changes.owner == owner) {
                        state.items.mapNotNull {
                            val row = it.value
                            val target = row.getString("path")
                            if (path.isNotEmpty() && target != path) null else Option(target, row.getString("title"),
                                row.getString("label"), row.getString("inverse"), row.getString("token"))
                        }
                    } else emptyList()
                    chosen = chosen?.takeIf { it in options }
                    if (!running && batch.any { it !in options }) {
                        batch = emptyList()
                        confirming = false
                        changes.message = "The available items changed. Select them again."
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { options = emptyList(); chosen = null }
    }
    if (path == null) {
        if (changes.owner != null && changes.blocked && changes.message.isNotBlank()) Note(changes.message)
        return
    }
    Dialog(onDismissRequest = { if (!changes.working && !running) close() }) {
        Column(Modifier.fillMaxWidth().background(colors.bar, colors.shape).padding(18.dp)) {
            Title("Page actions")
            if (running) {
                Note("Confirmed " + completed + " of " + batch.size + ".")
                if (!stopped) Link("Stop after this item") { stopped = true }
            } else if (changes.working) Note("Checking Spotify…")
            else {
                if (changes.message.isNotBlank()) Note(changes.message)
                val pick = chosen
                if (changes.review) Link("I checked Spotify") { tasks.launch { changes.reconcile(acknowledge = true) } }
                if (changes.owner == null) Note("A visible account link is required. Open your account menu in Spotify and return.")
                else if (batch.isNotEmpty() && !changes.blocked) {
                    val label = batch.first().label
                    Title(label, size = 18)
                    Note(if (confirming) "Review all selected items. Changes stop at the first unconfirmed result."
                        else "Select up to 20 items. Changes are checked one at a time.")
                    val candidates = if (confirming) batch else options.filter { it.label == label }
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(candidates, key = { it.token }) { item ->
                            if (confirming) Note(item.title, Modifier.padding(vertical = 6.dp))
                            else Link((if (item in batch) "✓ " else "") + item.title) {
                                if (item in batch) batch = batch - item
                                else if (batch.size < 20 && batch.none { it.path == item.path }) batch = batch + item
                            }
                        }
                    }
                    if (confirming) Link("Confirm " + batch.size + " changes") {
                        val selected = batch
                        val account = changes.owner
                        val epoch = changes.epoch
                        if (!running && account != null && selected.isNotEmpty() && selected.all { it in options }) {
                            running = true
                            completed = 0
                            stopped = false
                            tasks.launch {
                                try {
                                    for (item in selected) {
                                        ensureActive()
                                        if (stopped || account != changes.owner || epoch != changes.epoch ||
                                            item !in options || !changes.reconcile(item)) break
                                        completed++
                                    }
                                    if (account == changes.owner && epoch == changes.epoch) {
                                        val extra = if (changes.blocked) " " + changes.message else ""
                                        changes.message = "Confirmed " + completed + " of " + selected.size + " changes." + extra
                                        changes.undo = null
                                    }
                                } finally {
                                    batch = emptyList()
                                    confirming = false
                                    running = false
                                }
                            }
                        }
                    } else Link("Review " + batch.size + " selected") { confirming = true }
                    Link("Cancel selection") { batch = emptyList(); confirming = false }
                } else if (pick != null && pick.rename && !changes.blocked) {
                    var draft by remember(pick) { mutableStateOf(pick.title) }
                    var review by remember(pick) { mutableStateOf(false) }
                    val next = draft.trim()
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Title(pick.label, size = 18)
                        Note("Current name · " + pick.title)
                        if (!review) {
                            FilterField(draft, "New name") { draft = it }
                            if (next.isNotEmpty() && next != pick.title) {
                                if (next.any { it.isISOControl() } || "  " in next) Note("Use single spaces between words.")
                                else Link("Review name") { review = true }
                            }
                        } else {
                            Note("New name · " + next)
                            Note(if (pick.draft) "Fill in the name only. Review privacy, artwork and any other changes in Spotify before saving."
                                else "This saves the new name to Spotify. Anyone who can see this item can see the change.")
                            Link(if (pick.draft) "Fill name in Spotify" else "Save name") {
                                if (chosen == pick && pick in options) {
                                    chosen = null
                                    tasks.launch { changes.reconcile(pick, name = next) }
                                }
                            }
                            Link("Edit name") { review = false }
                        }
                        Link("Cancel") { chosen = null }
                    }
                } else if (pick != null && !changes.blocked) {
                    Note(pick.title)
                    Note(when (pick.label) {
                        "Clear queue" -> "Remove every manually queued item? You cannot undo this here."
                        "Make collaborator" -> "This person may be able to change the playlist."
                        "Remove as collaborator" -> "This person may lose editing access."
                        "Make public" -> "Other people may be able to see this playlist."
                        "End private session" -> "Your usual Spotify listening visibility will resume."
                        else -> "This changes Spotify for the signed-in account."
                    })
                    Link("Confirm · " + pick.label) {
                        if (chosen == pick && pick in options) {
                            chosen = null
                            tasks.launch { changes.reconcile(pick) }
                        }
                    }
                    Link("Cancel") { chosen = null }
                } else if (!changes.blocked) {
                    if (options.isEmpty()) {
                        Note(when (path) {
                            "/settings" -> "Open Spotify’s account menu and return with Private session visible. If unavailable, check Privacy in Spotify."
                            "" -> "For name changes, open Edit details on your playlist or Edit profile in Spotify, then return with the form open. If Spotify cannot identify the form, finish there."
                            else -> "No direct control for this item. Opening it in Spotify may stop playback."
                        })
                        if (collectionPath.matches(path)) Link("Open item in Spotify") {
                            tasks.launch {
                                val owner = changes.owner ?: return@launch
                                val current = try { session.accountScope("main") }
                                    catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                                if (owner == current && changes.owner == owner) { close(); visit(PlayerPage.Entry(path)) }
                                else { changes.invalidate(); close() }
                            }
                        }
                    }
                    changes.undo?.let { last ->
                        options.singleOrNull { it.path == last.path && it.label == last.inverse }?.let { reverse ->
                            Link("Undo · " + last.label) { chosen = reverse }
                        }
                    }
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(options, key = { it.token }) { option ->
                            Column {
                                Note(option.title)
                                Link(option.label) { chosen = option }
                                if (path.isEmpty() && option.label in batchLabels && options.any {
                                        it.label == option.label && it.path != option.path
                                    }) Link("Select several") { batch = listOf(option) }
                            }
                        }
                    }
                }
                if (batch.isEmpty()) {
                    Link("Refresh") { refresh++ }
                    Link("Check in Spotify") { close(); visit(null) }
                    Link("Close", close)
                }
            }
        }
    }
}
