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

internal data class Option(val path: String, val title: String, val label: String, val inverse: String, val token: String,
    val list: String = "", val exact: Boolean = false) {
    /** Whether the applet may make this change itself. The control must also name the item it changes. */
    val on get() = exact && list.isEmpty() && proven(label, path)
    val rename get() = label in listOf("Change playlist name", "Draft playlist name", "Change display name", "Draft display name")
    val draft get() = rename && label.startsWith("Draft ")
}

/**
 * The changes made from here, each with the one kind of item it was watched on. Spotify's control and its
 * confirmation both name that item. Every other change opens Spotify's own page instead.
 */
private val writes = mapOf("Add to Liked Songs" to "track", "Follow" to "artist", "Unfollow" to "artist")
internal fun proven(label: String, path: String) = writes[label]?.let { path.startsWith("/$it/") } == true

/** In one of the person's lists, though Spotify does not say which until its menu is open. */
internal const val KEPT = "In your lists"
internal const val ADD_TO_LIST = "Add to playlist"

/** Changes that can run over several chosen rows, one at a time. */
internal val batchLabels = listOf(
    "Add to Liked Songs", "Remove from Liked Songs", "Save to Your Library", "Remove from Your Library",
    "Save to Your Episodes", "Remove from Your Episodes", "Mark as played", "Mark as unplayed",
)
private val saves = setOf("Add to Liked Songs", "Save to Your Library", "Save to Your Episodes", "Follow")
private val unsaves = setOf("Remove from Liked Songs", "Remove from Your Library", "Remove from Your Episodes", "Unfollow", KEPT)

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
    "Exclude from your taste profile" to "Left out of your taste profile", "Include in your taste profile" to "Counted in your taste profile",
    "Don't play this artist" to "Spotify won’t play this artist", "Allow to play this artist" to "Spotify may play this artist",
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

    suspend fun reconcile(option: Option? = null, acknowledge: Boolean = false, name: String? = null, again: Boolean = false, by: String? = null): Boolean {
        if (working || (option != null && (!option.on || by == null || by != owner))) return false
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
                    if (again) args.put("again", true)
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
                        message = "Spotify may have made this change. Look for it on Spotify’s page first. The applet won’t send it again."
                        review = true
                        return false
                    } else message = "Reviewed. No further input sent."
                    "confirmed" -> {
                        message = when {
                            stored != null -> "Spotify confirmed the previous step. Check the page for any unsaved edits."
                            option?.draft == true -> "Name filled in. Review all details and choose Save or Cancel in Spotify."
                            option != null && option.list.isNotEmpty() -> "Added to ${option.list}"
                            else -> option?.let { said[it.label] } ?: "Changed on Spotify"
                        }
                        if (stored == null && option != null && proven(option.inverse, option.path)) undo = option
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
            message = "Spotify hasn’t confirmed the last change. Look for it on Spotify’s page."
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
    /** The menu that may be open on Spotify's page. Only its own sheet may close it. */
    private var ticket = 0
    /** The last claim made here rather than by a sheet. */
    private var own = 0
    /** Opens the queue, for the message after something joins it. */
    var queue: () -> Unit = {}
    /** Offers Spotify's own page for a change the applet does not make: the item, the change and the item's name. */
    var elsewhere: (String, String, String) -> Unit = { _, _, _ -> }

    val unresolved get() = changes.owner != null && changes.blocked && !changes.working && changes.message.isNotBlank()

    /** Whether the account that asked for a change is still the one signed in. */
    private fun mine(who: String?) = who != null && who == site.holder && (changes.owner == null || changes.owner == who)

    fun of(path: String) = options.filter { it.path == path }

    /** True or false when Spotify shows it, null when it shows neither. */
    fun saved(path: String): Boolean? = guesses[path] ?: of(path).let { rows ->
        when {
            rows.any { it.label in unsaves } -> true
            rows.any { it.label in saves } -> false
            else -> null
        }
    }

    /** Kept in a list of the person's, so there is no single thing to undo from here. */
    fun kept(path: String) = path !in guesses && of(path).any { it.label == KEPT }

    suspend fun watch() = session.onSignal { signal ->
        if (signal is SessionSignal.Account && signal.context == "browse" && (!signal.verified || changes.epoch != signal.epoch)) {
            changes.invalidate()
            options = emptyList()
            // Going to an item's page costs the proof for a moment. The menu that asked for it stays, without names.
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
                            row.getString("inverse"), row.getString("token"), row.optString("list"),
                            row.optBoolean("exact"))
                    } else emptyList()
                }
            }
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { options = emptyList() }
    }

    fun refresh() { round++ }

    private suspend fun ask(path: String?, lists: Boolean = false) = try {
        session.control("browse", "itemMenu", JSONObject().apply { if (path != null) put("path", path).put("lists", lists) }, ControlJson, ControlJson)
    } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    /** Claims Spotify's page for one item's menu. The claim before it can no longer close anything. */
    fun claim() = ++ticket

    /**
     * Opens Spotify's own menu for [path], on the page it is showing when the item is there and on the
     * item's own page otherwise. True once the menu stands open.
     */
    suspend fun reveal(path: String, claim: Int, lists: Boolean = false): Boolean = withTimeoutOrNull(12_000) {
        while (claim == ticket) {
            if (changes.epoch != null) when (ask(path, lists)?.optString("state")) {
                "open" -> return@withTimeoutOrNull claim == ticket
                "none" -> if (subject != path) subject = path
            }
            delay(400)
        }
        false
    } == true

    /** Closes the menu and lets Spotify move on, once no change needs the page it is on. */
    fun leave(claim: Int = own) {
        scope.launch {
            while (holds > 0 || changes.working) delay(100)
            if (claim != ticket) return@launch
            ask(null)
            if (claim == ticket) subject = null
        }
    }

    private inline fun <T> hold(work: () -> T): T { holds++; try { return work() } finally { holds-- } }

    private suspend fun find(path: String, labels: Set<String>, list: String = ""): Option? {
        fun look() = options.firstOrNull { it.path == path && it.label in labels && it.list == list }
        look()?.let { return it }
        val claim = claim().also { own = it }
        reveal(path, claim, list.isNotEmpty())
        return withTimeoutOrNull(3000) { snapshotFlow { look() }.first { it != null } }
    }

    /** Shows the new state at once and puts the old one back if Spotify does not confirm it. */
    fun toggle(path: String, was: Boolean) {
        val who = site.holder
        if (path in guesses || !mine(who)) return
        val option = of(path).firstOrNull { it.label in if (was) unsaves - KEPT else saves } ?: return
        if (!option.on) return elsewhere(path, option.label, option.title)
        guesses[path] = !was
        scope.launch {
            try {
                hold { apply(option, who) }
            } finally {
                guesses.remove(path)
                leave()
            }
        }
    }

    /** Presses one named control on [path], going there first when needed. */
    fun press(path: String, label: String, title: String) {
        if (!proven(label, path)) return elsewhere(path, label, title)
        val who = site.holder
        scope.launch {
            try { hold {
                val option = find(path, setOf(label))
                if (!mine(who)) Unit else if (option == null) over.say("Spotify didn’t offer this here") else choose(option)
            } }
            finally { leave() }
        }
    }

    fun choose(option: Option) {
        if (!option.on) return elsewhere(option.path, option.label, option.title)
        val ask = question(option)
        val who = site.holder
        if (ask == null) {
            // Taken now, so the sheet that is closing leaves Spotify's menu open for this.
            holds++
            scope.launch { try { apply(option, who) } finally { holds--; leave() } }
        }
        else over.ask(ask.first, ask.second, ask.third, danger = option.label in setOf("Clear queue", "Remove as collaborator")) {
            scope.launch { apply(option, who); leave() }
        }
    }

    /** Makes one change for [who], the account it was chosen under. Under any other it is dropped. */
    private suspend fun apply(option: Option, who: String?, name: String? = null, again: Boolean = false): Boolean {
        if (!mine(who)) return false
        if (changes.working || changes.blocked) {
            if (changes.blocked && !changes.working) review() else over.say("Still checking the last change")
            return false
        }
        val now = hold { find(option.path, setOf(option.label), option.list) }
        if (!mine(who)) return false
        if (now == null) { over.say("Spotify changed this page. Try again."); return false }
        val done = hold { changes.reconcile(now, name = name, again = again, by = who) }
        if (!mine(who)) return false
        if (done && now.list.isNotEmpty() && !again && ask(null)?.optString("answer") == "already") {
            over.ask("Already in ${now.list}", "“${now.title}” is in this playlist. Adding it again makes a second copy.", "Add anyway", "Don’t add") {
                scope.launch { apply(now, who, again = true); leave() }
            }
            return false
        }
        val last = changes.undo?.takeIf { done && it.path == option.path }
        if (done && option.label == "Add to queue") over.say(changes.message, "View", queue)
        else if (last == null) over.say(changes.message.ifBlank { "Spotify changed this page. Try again." }, if (done || !changes.review) "" else "Check") { review() }
        else over.say(changes.message, "Undo") {
            scope.launch {
                hold {
                    val back = find(last.path, setOf(last.inverse))
                    if (!mine(who)) Unit else if (back == null) over.say("Spotify no longer offers the undo") else apply(back, who)
                }
                leave()
            }
        }
        return done
    }

    /** Runs one change over the chosen rows and stops at the first one Spotify does not confirm. */
    fun batch(label: String, paths: List<String>, done: () -> Unit) {
        if (chosen.second > 0 || paths.size !in 1..20) return
        val account = changes.owner ?: return
        val epoch = changes.epoch
        stopping = false
        chosen = 0 to paths.size
        scope.launch {
            var count = 0
            try {
                for (path in paths) {
                    val option = of(path).firstOrNull { it.label == label } ?: break
                    if (stopping || account != changes.owner || epoch != changes.epoch || !changes.reconcile(option, by = account)) break
                    count++
                    chosen = count to paths.size
                }
                if (!mine(account)) return@launch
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
    fun rename(option: Option) = if (!option.on) elsewhere(option.path, option.label, option.title) else over.open(if ("display" in option.label) "Change your name" else "Rename playlist") {
        val who = remember { site.holder }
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
                enabled = clean && next != option.title) { over.close(); scope.launch { apply(option, who, next) } }
        }
    }
}
