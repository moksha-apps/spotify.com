package applet

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

internal data class Option(val path: String, val title: String, val label: String, val inverse: String, val token: String) {
    val rename get() = label in listOf("Change playlist name", "Draft playlist name", "Change display name", "Draft display name")
    val draft get() = rename && label.startsWith("Draft ")
}

/** Changes that can run over several chosen rows, one at a time. */
internal val batchLabels = listOf(
    "Add to Liked Songs", "Remove from Liked Songs", "Save to Your Library", "Remove from Your Library",
    "Save to Your Episodes", "Remove from Your Episodes", "Mark as played", "Mark as unplayed",
)
private val saves = setOf("Add to Liked Songs", "Save to Your Library", "Save to Your Episodes", "Follow")
private val unsaves = setOf("Remove from Liked Songs", "Remove from Your Library", "Remove from Your Episodes", "Unfollow")

private val said = mapOf(
    "Add to Liked Songs" to "Added to Liked Songs", "Remove from Liked Songs" to "Removed from Liked Songs",
    "Save to Your Library" to "Saved to Your Library", "Remove from Your Library" to "Removed from Your Library",
    "Save to Your Episodes" to "Saved to Your Episodes", "Remove from Your Episodes" to "Removed from Your Episodes",
    "Follow" to "Following", "Unfollow" to "Unfollowed", "Make public" to "Anyone can find this now",
    "Make private" to "Only people you invite can find this", "Add to this playlist" to "Added to this playlist",
    "Remove from this playlist" to "Removed from this playlist", "Add to queue" to "Added to queue",
    "Remove from queue" to "Removed from queue", "Clear queue" to "Queue cleared", "Hide song" to "Hidden here",
    "Start private session" to "Nobody sees what you play now", "End private session" to "Private session ended",
    "Mark as played" to "Marked as played", "Mark as unplayed" to "Marked as unplayed",
)

/** Changes other people notice, or that cannot be taken back, ask first. */
private fun question(option: Option): Triple<String, String, String>? = when (option.label) {
    "Clear queue" -> Triple("Clear the queue?", "It removes everything you added. This can’t be undone here.", "Clear queue")
    "Make public" -> Triple("Make “${option.title}” public?", "It shows on your profile and people can find it in search.", "Make public")
    "Make collaborator" -> Triple("Let ${option.title} edit?", "They may add, remove and move songs in this playlist.", "Make collaborator")
    "Remove as collaborator" -> Triple("Remove ${option.title}?", "They may no longer be able to edit this playlist.", "Remove")
    "End private session" -> Triple("End private session?", "People who follow you may see what you play again.", "End session")
    else -> null
}

private fun resource(path: String) = MessageDigest.getInstance("SHA-256")
    .digest(path.toByteArray()).joinToString("") { "%02x".format(it) }

// Keep only the opaque receipt key. Neither the labels nor the Spotify links
// need to survive closing the player. Serialize even across activity recreation.
private val actionLock = Mutex()

internal class Changes(private val session: Session, private val prefs: SharedPreferences) {
    var working by mutableStateOf(false)
    var message by mutableStateOf("")
    var blocked by mutableStateOf(true)
    var review by mutableStateOf(false)
    var undo by mutableStateOf<Option?>(null)
    var epoch by mutableStateOf<String?>(null)
    var owner by mutableStateOf<String?>(null)

    val clean get() = runCatching { prefs.all.isEmpty() }.getOrDefault(false)

    fun invalidate() {
        owner = null
        undo = null
        message = ""
        review = false
        blocked = true
    }

    private suspend fun requireOwner(expected: String, generation: String?) {
        check(session.accountScope("browse") == expected && owner == expected && epoch == generation)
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
                val scope = session.accountScope("browse") ?: run { invalidate(); return false }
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
                    val revision = session.actionRevision("browse", "changeItem", target)
                    requireOwner(scope, generation)
                    key = Submission("browse", "changeItem", target, UUID.randomUUID().toString(),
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
                            else -> option?.let { said[it.label] } ?: "Changed on Spotify"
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


/** What Spotify offers for the page it is showing, and the one place that changes anything there. */
internal class Actions(
    private val session: Session, prefs: SharedPreferences, private val site: Site,
    private val over: Overlay, private val scope: CoroutineScope,
) {
    val changes = Changes(session, prefs)
    var options by mutableStateOf(emptyList<Option>()); private set
    /** The page a menu needs. While set, Spotify stays there instead of on the visible screen. */
    var subject by mutableStateOf<String?>(null); private set
    var chosen by mutableStateOf(0 to 0); private set
    private val guesses = mutableStateMapOf<String, Boolean>()
    private var round by mutableIntStateOf(0)
    private var stopping = false
    private var holds = 0
    /** Opens the queue, for the message after something joins it. */
    var queue: () -> Unit = {}

    val unresolved get() = changes.owner != null && changes.blocked && !changes.working && changes.message.isNotBlank()

    fun of(path: String) = options.filter { it.path == path }

    /** True or false when Spotify shows it, null when it shows neither. */
    fun saved(path: String): Boolean? = guesses[path] ?: of(path).let { rows ->
        when {
            rows.any { it.label in unsaves } -> true
            rows.any { it.label in saves } -> false
            else -> null
        }
    }

    suspend fun watch() = session.onSignal { signal ->
        if (signal is SessionSignal.Account && signal.context == "browse" && (!signal.verified || changes.epoch != signal.epoch)) {
            changes.invalidate()
            options = emptyList()
            // Going to an item's page costs the proof for a moment. What was asked for there still counts.
            if (!site.moving) forget()
            changes.epoch = if (signal.verified) signal.epoch else null
        }
    }.use {
        snapshotFlow { Triple(changes.epoch, round, site.account) }.collectLatest { read() }
    }

    /** Nothing chosen for one account may carry on under another. */
    fun forget() {
        subject = null
        guesses.clear()
        stopping = true
        over.close()
    }

    private suspend fun read() {
        options = emptyList()
        if (site.account != Account.Member) return
        while (changes.working) delay(100)
        changes.reconcile()
        val owner = changes.owner ?: return
        val query = Query("browse", "itemActions", mapOf("feedKey" to "active"), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    options = if (state is FeedState.Rows && !state.cached && changes.owner == owner) state.items.map {
                        val row = it.value
                        Option(row.getString("path"), row.getString("title"), row.getString("label"),
                            row.getString("inverse"), row.getString("token"))
                    } else emptyList()
                }
            }
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { options = emptyList() }
    }

    fun refresh() { round++ }

    /** Moves Spotify to [path] so its own controls for that item can be read. */
    fun visit(path: String) { subject = path }

    /** Lets Spotify move on once no change needs the page it is on. */
    fun leave() {
        val left = subject ?: return
        scope.launch {
            while (holds > 0 || changes.working) delay(100)
            if (subject == left) subject = null
        }
    }

    private inline fun <T> hold(work: () -> T): T { holds++; try { return work() } finally { holds-- } }

    private suspend fun find(path: String, labels: Set<String>): Option? {
        of(path).firstOrNull { it.label in labels }?.let { return it }
        subject = path
        return withTimeoutOrNull(9000) {
            snapshotFlow { options.firstOrNull { it.path == path && it.label in labels } }.first { it != null }
        }
    }

    /** Shows the new state at once and puts the old one back if Spotify does not confirm it. */
    fun toggle(path: String, was: Boolean) {
        if (path in guesses) return
        guesses[path] = !was
        scope.launch {
            try {
                hold {
                    val option = find(path, if (was) unsaves else saves)
                    if (option == null) over.say("Spotify didn’t offer this here") else apply(option)
                }
            } finally {
                guesses.remove(path)
                leave()
            }
        }
    }

    /** Presses one named control on [path], going there first when needed. */
    fun press(path: String, label: String) {
        scope.launch {
            try { hold { find(path, setOf(label))?.let { choose(it) } ?: over.say("Spotify didn’t offer this here") } }
            finally { leave() }
        }
    }

    fun choose(option: Option) {
        val ask = question(option)
        if (ask == null) scope.launch { apply(option) }
        else over.ask(ask.first, ask.second, ask.third, danger = option.label in setOf("Clear queue", "Remove as collaborator")) {
            scope.launch { apply(option) }
        }
    }

    private suspend fun apply(option: Option, name: String? = null): Boolean {
        if (changes.working || changes.blocked) {
            if (changes.blocked && !changes.working) review() else over.say("Still checking the last change")
            return false
        }
        val now = options.firstOrNull { it.path == option.path && it.label == option.label }
        if (now == null) { over.say("Spotify changed this page. Try again."); return false }
        val done = hold { changes.reconcile(now, name = name) }
        val last = changes.undo?.takeIf { done && it.path == option.path }
        if (done && option.label == "Add to queue") over.say(changes.message, "View", queue)
        else if (last == null) over.say(changes.message, if (done || !changes.review) "" else "Check") { review() }
        else over.say(changes.message, "Undo") {
            scope.launch {
                hold {
                    val back = find(last.path, setOf(last.inverse))
                    if (back == null) over.say("Spotify no longer offers the undo") else apply(back)
                }
                leave()
            }
        }
        return done
    }

    /** Runs one change over the chosen rows and stops at the first one Spotify does not confirm. */
    fun batch(label: String, paths: List<String>, done: () -> Unit) {
        if (chosen.second > 0 || paths.size !in 1..20) return
        val account = changes.owner
        val epoch = changes.epoch
        stopping = false
        chosen = 0 to paths.size
        scope.launch {
            var count = 0
            try {
                for (path in paths) {
                    val option = of(path).firstOrNull { it.label == label } ?: break
                    if (stopping || account != changes.owner || epoch != changes.epoch || !changes.reconcile(option)) break
                    count++
                    chosen = count to paths.size
                }
                changes.undo = null
                val rest = if (changes.blocked) " " + changes.message else ""
                over.say("${said[label] ?: label} · $count of ${paths.size}$rest")
            } finally { chosen = 0 to 0; done() }
        }
    }
    fun stopBatch() { stopping = true }

    /** Asks about the one change whose result is still unknown. Nothing is ever sent twice. */
    fun review() = over.open("Check the last change") {
        Column(Modifier.padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (changes.working) "Checking Spotify…" else changes.message, style = body(colors.muted))
            if (changes.review) Button("I checked Spotify", Modifier.fillMaxWidth(), Look.Primary) {
                scope.launch { changes.reconcile(acknowledge = true); if (!changes.blocked) over.close() }
            }
            if (changes.blocked) Button("Check again", Modifier.fillMaxWidth(), Look.Outline, busy = changes.working) {
                scope.launch { changes.reconcile(); if (!changes.blocked) over.close() }
            }
        }
    }

    /** Spotify only offers a name change while its own edit form is open. */
    fun rename(option: Option) = over.open(if ("display" in option.label) "Change your name" else "Rename playlist") {
        var draft by remember { mutableStateOf(option.title) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val next = draft.trim()
        val clean = next.isNotEmpty() && next.none { it.isISOControl() } && "  " !in next
        Column(Modifier.padding(horizontal = Gutter, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
            Field(draft, "New name", icon = Icon.Pencil, focus = focus, keyboard = ImeAction.Done) { draft = it }
            Note(when {
                next.isNotEmpty() && !clean -> "Use single spaces between words."
                option.draft -> "This fills in the name on Spotify’s form. Save it there."
                else -> "Anyone who can see this can see the new name."
            })
            Button(if (option.draft) "Fill in name" else "Save", Modifier.fillMaxWidth(), Look.Primary,
                enabled = clean && next != option.title) { over.close(); scope.launch { apply(option, next) } }
        }
    }
}
