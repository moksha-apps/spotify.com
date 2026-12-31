package applet

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal enum class Account { Checking, Guest, Expired, Member }

/** The rows last read from one Spotify address, kept in memory for the account that loaded them. */
internal class Page(val path: String) {
    var rows by mutableStateOf<List<Item>?>(null)
    /** Spotify opened the page but drew nothing the applet can read. */
    var stuck by mutableStateOf(false)
    /** What an empty list calls itself, since it has no row to say it. */
    var name by mutableStateOf("")
    var byline by mutableStateOf("")
    var readAt = 0L
}

/** How one list is being looked at. It never leaves memory. */
internal class ListView {
    var term by mutableStateOf("")
    var place by mutableStateOf("")
    var date by mutableStateOf("")
    var kind by mutableStateOf("")
    var mine by mutableStateOf("")
    var order by mutableStateOf("")
    var layout by mutableStateOf("List")
    var searching by mutableStateOf(false); private set
    /** The search was just opened and still wants the keyboard. */
    var eager by mutableStateOf(false)
    val scroll = LazyListState()
    private var left: Pair<Int, Int>? = null

    /** Notes where the list stood before its rows go out of sight. */
    fun park() { if (left == null) left = scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
    fun unpark() { left?.let { (row, by) -> scroll.requestScrollToItem(row, by) }; left = null }

    fun seek() { searching = true; eager = true; term = "" }
    fun unseek() { searching = false; eager = false; term = "" }

    /** What was typed or chosen here can say as much as the rows themselves, so it goes with the person. */
    fun forget() { term = ""; place = ""; date = ""; kind = ""; mine = ""; unseek() }
}

/** Whose proof something was asked for under, nobody's for a guest. Each loss or change of a proof makes the next one another. */
internal data class Pass(val owner: String?, val seal: Int, val player: Int)

/**
 * Who is signed in and what their lists hold. All of it comes from the page beside the player, which
 * proves the account in Spotify's own account menu, so reading a list never disturbs what plays.
 */
internal class Site(private val client: Session, private val scope: CoroutineScope, private val catalog: Catalog, private val stage: Stage) {
    var account by mutableStateOf(Account.Checking); private set
    private var held by mutableStateOf<String?>(null)
    /** The proof ended. What was read stays out of sight until the same account is proven again. */
    private var veiled by mutableStateOf(false)
    /**
     * With the lists' own page closed for good, the page that plays can still prove the same account, as long as
     * no page has objected to it. What was read before stays readable then, and nothing on it can be changed.
     */
    private val covered get() = checking || veiled && !(shut && held != null && stage.owner == held)
    /**
     * The person was on Spotify's own page, where the account can change. Everything personal stays covered
     * until a new page has named the account, and the page that plays agrees wherever it can say so.
     */
    private enum class Check { None, Lists, Player }
    private var check by mutableStateOf(Check.None)
    val checking get() = check != Check.None || held != null && denied.isNotEmpty()
    /**
     * The pages that say nobody is signed in while somebody is. No clock ends this. The same page has to name
     * the same person, and so has the one with the lists, or the sign-in ends.
     */
    private var denied by mutableStateOf(emptySet<String>())
    private var denials = 0
    /** The last denial heard from each page, by its document and its number there. */
    private val heard = HashMap<String, Pair<String, Int>>()
    /** A page has spoken against the person who is signed in, or against whoever is named next. */
    private var opposed = false
    private var dispute: Job? = null
    /** Everything has been covered for so long that the person gets a say. */
    var disputed by mutableStateOf(false); private set
    /** One page says that nobody is signed in while somebody is. */
    val torn get() = denied.isNotEmpty()
    /** The page that plays objects, and it cannot name anybody before the person has opened it and answered Android. */
    val mute get() = "main" in denied && !stage.settled
    /** Counts the times the person asked to try again. */
    private var tries by mutableIntStateOf(0)
    private var asking: Job? = null
    private var renewing: Job? = null
    /** Says something to the person in one line. */
    var tell: (String) -> Unit = {}
    /** The proof ended, and nothing of the account's shows or acts until it is back. */
    var lapsed by mutableStateOf(false); private set
    /** The account whose proof holds right now. */
    val owner get() = held.takeUnless { covered }
    /** Whose lists these are, also while their page is closed and they are out of sight. */
    val holder get() = held.takeUnless { check == Check.Lists }
    /** Goes up whenever a proof ends or an account begins, so what was asked for before counts no more. */
    private var seal by mutableIntStateOf(0)
    /** The proof that holds right now. Null while nobody has said who is here, or the pages don't agree. */
    val pass: Pass? get() = when {
        clash -> null
        held != null -> owner?.let { Pass(it, seal, stage.proofs) }
        guest -> Pass(null, seal, stage.proofs)
        else -> null
    }
    /** Who was signed in when last asked, also while that is being checked again. */
    val tenant get() = held
    /** Spotify said that nobody is signed in. Until it has said anything, this is not known. */
    val guest get() = account == Account.Guest || account == Account.Expired
    /** Nobody is signed in as far as anyone can tell. A sign-in that ran out, or two that disagree, says no such thing. */
    val anonymous get() = account == Account.Guest && held == null && !clash
    /**
     * Spotify replaced the page that holds the lists with its error page. It does that once protected
     * audio is refused there, which happens after Android's question has been answered for the player.
     * Only a restart opens the lists again. What plays, and everything public, goes on.
     */
    var shut by mutableStateOf(false); private set
    /** The page that plays belongs to somebody else. */
    var clash by mutableStateOf(false); private set
    val notice get() = stage.notice
    var offline by mutableStateOf(false); private set
    var broken by mutableStateOf(false); private set
    /** The page with the lists couldn't be loaded, so there is nothing to read yet. The activity sees the SDK's notice. */
    var unreached by mutableStateOf(false)
    /** Spotify has been asked several times and has not said who is signed in. */
    var unsure by mutableStateOf(false); private set
    private var offlineRows by mutableStateOf(emptyList<Item>())
    /** Rows Spotify had drawn when the connection went, to read only. */
    val kept get() = if (covered) emptyList() else offlineRows
    private var person by mutableStateOf("")
    val profile get() = if (covered) "" else person
    /** The player's song, once its page has proven the same account. */
    val track get() = stage.track.takeIf { agreed }
    /** Both pages name the same account right now. What plays shows, and takes commands, only then. */
    val agreed get() = owner.let { it != null && stage.owner == it }
    val album get() = stage.album
    private val pages = mutableStateMapOf<String, Page>()
    private val views = LinkedHashMap<String, ListView>(16, .75f, true)
    /** Addresses a screen can still come back to. They stay when older ones are dropped. */
    var needed: () -> Set<String> = { emptySet() }
    private var wanted by mutableStateOf<String?>(null)
    private var round by mutableIntStateOf(0)
    /** The document whose Home Spotify itself gave up on. Nothing more comes there, so it isn't waited for. */
    private var failed = -1
    val homeless get() = failed == catalog.document
    /** The list a person asked for again while there was no connection. It loads once there is one. */
    var awaited by mutableStateOf<String?>(null); private set
    /** The address of the screen in front. What was asked for again is dropped once the person has gone elsewhere. */
    var facing: () -> String? = { wanted }
    /** Counts the rounds a person asked for. Each of them gets every try again. */
    private var asked = 0
    private var move: Job? = null
    private var doubt: Job? = null
    /** Counts the accounts that have come and gone. Nothing on the screen outlasts one of them. */
    var tenure by mutableIntStateOf(0); private set
    /** Rows of the queue that were drawn before this visit to it. They may name what has already played. */
    private var past = false
    /** Somebody was signed in since the applet opened. */
    private var known = false
    /** Somebody else used the applet since the last account was proven, signed in or not. */
    private var met = false
    /** A page said that nobody is signed in while somebody was, and a new one has been asked since. */
    private var doubted = false
    /** Runs when private content has to go: out of sight, or for good when true. */
    var left: (Boolean) -> Unit = {}
    /** Runs when an account is proven where none was. True when what was typed before may be somebody else's. */
    var adopted: (Boolean) -> Unit = {}
    /** Runs when nobody seems to be signed in. */
    var absent: () -> Unit = {}
    /** Runs when somebody turns out to be signed in after all. */
    var present: () -> Unit = {}
    val moving get() = catalog.moving

    init {
        catalog.steady = { !shut && (account == Account.Member || account == Account.Checking) }
        catalog.closed = { if (held != null) lost() }
    }

    /**
     * What was read from [path], or a blank page while there is nothing yet or it is out of sight. Looking
     * stores nothing, so a screen or a flow may watch this, and it notices when the page arrives or goes.
     */
    fun page(path: String): Page = pages[path].takeUnless { covered } ?: Page(path)

    /** Where the rows themselves go, also while they are out of sight. Only what loads or files them asks for this. */
    private fun own(path: String) = pages[path] ?: Page(path).also { pages[path] = it; trim(path) }

    fun view(path: String): ListView = views[path] ?: ListView().also {
        views[path] = it
        if (views.size > 80) (views.keys - needed() - path).take(views.size - 80).forEach(views::remove)
    }

    /**
     * Holds at most 40 lists. Those no screen can come back to go first, then the ones read longest ago,
     * which load again when they are next opened.
     */
    private fun trim(fresh: String) {
        if (pages.size <= 40) return
        val stay = listOfNotNull(fresh, wanted, catalog.at)
        val screens = needed()
        pages.values.filter { it.path !in stay }.sortedWith(compareBy({ it.path in screens }, { it.readAt }))
            .take(pages.size - 40).forEach { pages.remove(it.path) }
    }

    private fun veil() {
        seal++
        lapsed = true
        veiled = true
        park()
    }

    /** What was typed and chosen in the lists waits out of sight for the same person. No field takes the keyboard for it. */
    private fun park() = views.values.forEach { it.park(); it.eager = false }

    private fun adopt() {
        seal++
        if (met) views.values.forEach { it.forget() }
        adopted(met)
        met = false
    }

    /** The same account is proven again, so its lists come back where they stood. */
    private fun unveil() {
        views.values.forEach { it.unpark() }
        veiled = false
        lapsed = false
        waking = false
    }

    /** The last cover has gone without a new proof, so where the lists stood under it is no longer worth keeping. */
    private fun freed() { if (!checking && !veiled) views.values.forEach { it.unpark() } }

    /** Back in sight a moment ago. The proof usually returns before a placeholder would be worth drawing. */
    var waking by mutableStateOf(false); private set
    private var asleep by mutableStateOf(false)
    private var halfway = false

    /** The applet is out of sight. Nothing asks for a proof there, and the next look at a list needs a new one. */
    fun sleep() {
        asleep = true
        doubt?.cancel()
        dispute?.cancel()
        asking?.cancel()
        halfway = move?.isActive == true
        move?.cancel()
        if (held != null) { veil(); waking = !shut }
    }

    /**
     * Each move of the page makes it prove its account again, which takes a moment. The lists go out of
     * sight at once, and come back only for the same account.
     */
    private fun lost() {
        if (shut || check == Check.Lists) return
        veil()
        // Whoever was looking for a name before this may have found one that is over now.
        doubt?.cancel()
        rested = rested || catalog.resting
        if (asleep) return
        left(false)
        doubt = scope.launch {
            var state = ""
            catalog.awake()
            val name = withTimeoutOrNull(if (rested) 45_000L else 20_000L) {
                var name = named()
                var turn = 0
                while (name == null) {
                    delay(150)
                    if (++turn % 5 == 0) { state = answer(); if (state == "broken" || blank(state)) break }
                    name = named()
                }
                name
            }
            // The page that plays may stand in for the lists only while nothing has spoken against the person.
            if (state == "broken" && !opposed) { shut = true; left(false); catalog.renew(); return@launch }
            // A page that cannot name its account any more is not asked again. The next one starts fresh.
            // One that shows only a notice is looked at first, since that decides how often it opens again.
            if (name == null) return@launch recheck(anew = !blank(state) && catalog.spend())
            if (source != catalog.standing) return@launch recheck(anew = false)
            if (name != held) return@launch leave()
            unveil()
            round++
            // A page that was closed opens at Home again. Take it back to the list on the screen, so what
            // is shown and what can be changed stay the same thing.
            if (rested) wanted?.let { wanted = null; want(it) }
            rested = false
        }
    }
    /** The page was closed for a while since the proof ended. */
    private var rested = false

    /**
     * Whether [given] has held without a break until now, and the page that is about to be sent somewhere says the
     * same itself. That is the page that plays with [player], and the one with the lists otherwise, also when it was
     * closed for good and another stands in its place. No name is not a guest: that page has to say so too.
     */
    suspend fun honors(given: Pass, player: Boolean = false): Boolean {
        val page = if (player) "main" else "browse"
        val main = player || shut
        fun same() = pass.let { it != null && it.owner == given.owner && it.seal == given.seal && (!main || it.player == given.player) }
        if (!same()) return false
        val name = try { withTimeoutOrNull(2_000) { client.accountScope(page) ?: "" } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        return name == given.owner.orEmpty() && (given.owner != null || word(page) == "guest") && same()
    }

    /**
     * Sends the page that searches, or with [player] the one that plays, to the search [path] for [given]. What the page
     * says of itself is read first and whose it is after that, and the page then goes only if both are still the same.
     * False when nothing went out, null when nothing says whether it did.
     */
    suspend fun send(given: Pass, path: String, player: Boolean, wanted: suspend () -> Boolean): Boolean? {
        val page = if (player) "main" else "browse"
        val word = says(page) ?: return false
        if ((given.owner == null) != (word.claim == 0) || !honors(given, player) || !wanted()) return false
        // Asking took a moment, and nothing may come between this look and the request.
        if (pass.let { it?.owner != given.owner || it?.seal != given.seal }) return false
        return client.depart(page, path, word)
    }

    /** Whether the page that searches says right now that nobody is signed in, and no page names anyone. [going] is for the step that is about to move it. */
    suspend fun nobody(going: Boolean): Boolean {
        val before = round
        val named = try { withTimeoutOrNull(2_000) { client.accountScope("browse") ?: client.accountScope("main") ?: "" } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        // What the page says of itself comes last, so nothing it was asked before is older than that.
        return named == "" && word("browse") == "guest" && anonymous && (going || !catalog.moving) && round == before
    }

    /** What [page] says about its account right now, or null when it doesn't answer. */
    private suspend fun word(page: String): String? = says(page)?.state

    private suspend fun says(page: String): Word? = try { withTimeoutOrNull(2_000) { client.standing(page) } }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        // An answer can be the first to bring a denial that the page has already taken back.
        ?.also { if (it.count > 0 && heard[page] != it.page to it.count) told(page, it) }

    /** Whose [page] is right now. One with the lists that is about to go, or has gone since it was asked, names nobody. */
    private suspend fun named(page: String = "browse"): String? {
        val asked = catalog.standing
        if (page == "browse" && asked == null) return null
        val name = try { client.accountScope(page) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        if (page != "browse") return name
        if (catalog.standing != asked) return null
        source = asked
        return name
    }
    /** The document that gave the last answer to that. A name counts only while the same one stands. */
    private var source: Int? = null

    /** What the page with the lists says when it is asked. "broken" is Spotify's error page. */
    private suspend fun answer() = withTimeoutOrNull(1500) { client.ask("browse") }.orEmpty()

    /** The page holds nothing but a notice, and "used" means that a person has touched it. That names nobody and denies nobody. */
    private fun blank(state: String?) = state == "notice" || state == "used"

    private fun leave(next: Account = Account.Checking) {
        doubt?.cancel()
        dispute?.cancel()
        disputed = false
        move?.cancel()
        tenure++
        seal++
        met = true
        doubted = false
        left(true)
        pages.clear(); views.clear()
        offlineRows = emptyList(); person = ""
        offline = false; awaited = null
        shut = false
        opposed = denied.isNotEmpty()
        held = null
        veiled = false
        lapsed = false
        waking = false
        if (next == Account.Expired) check = Check.None
        wanted = null
        account = next
        round++
    }

    /** The page with the lists says that a sign-in ran out, which is not the same as nobody being signed in. */
    private var expired = false

    /**
     * What a page says about its account by itself. One without it covers everything personal before anything else
     * happens. Taking it back is not enough while nobody is named: whoever is named next has to be named there too.
     * A denial counts once, also when it was over before anybody heard of it.
     */
    fun told(page: String, word: Word) {
        if (page == "browse") expired = word.kind == "expired"
        val now = word.page to word.count
        val fresh = word.count > 0 && heard[page] != now
        heard[page] = now
        if (fresh || word.against) objects(page)
    }

    /** [page] speaks against whoever is signed in. Nothing but its own fresh answer takes that back. */
    fun objects(page: String) {
        denials++
        opposed = true
        if (page == "main") stage.objected()
        if (page in denied) return
        denied = denied + page
        if (held != null) deny()
    }

    /**
     * What the pages held against anybody being signed in counts against [member] as well. The page with the lists
     * has just named them, so its own doubt is over once it says so itself. The page that plays is asked now, in
     * case it objected before a new visit to it.
     */
    private suspend fun weigh(member: String) {
        if ("browse" in denied) {
            val before = denials
            if (word("browse") == "clear" && named() == member && denials == before) denied = denied - "browse"
        }
        if (stage.here) word("main")?.let { if (it == "guest" || it == "expired") objects("main") }
        currentCoroutineContext().ensureActive()
    }

    /** Somebody is named after nobody seemed to be here, as on a slow start. So the question is asked again. */
    private fun reopen() {
        if (held != null || !guest || clash || shut) return
        account = Account.Checking
        wanted = null
        round++
    }

    private fun deny() {
        seal++
        move?.cancel()
        wanted = null
        park()
        left(false)
        // The page with the lists has to answer too, so a new one takes the place of one that was closed for good.
        if (shut) recheck(catalog.spend())
        settle()
    }

    /**
     * Asks the pages until they agree again. Only a new page for the lists waits a moment, since a header can
     * be wrong for that long. That page then names the same person, another one, or nobody.
     */
    private fun settle() {
        if (held == null || denied.isEmpty() || asleep || dispute?.isActive == true) return
        dispute = scope.launch {
            val since = SystemClock.elapsedRealtime()
            var again = check == Check.Lists
            while (true) {
                delay(500)
                for (page in denied) if (agrees(page)) denied = denied - page else ensureActive()
                if (denied.isEmpty()) break
                // The person may be logging out on that page right now. Closing it asks everything anew.
                if (!again && SystemClock.elapsedRealtime() - since >= 2_500 && check != Check.Lists && !stage.visible) {
                    again = true
                    val anew = catalog.spend()
                    doubted = doubted || anew
                    recheck(anew)
                }
            }
            freed()
        }
    }

    /**
     * A cover lasts as long as it has to. This counts the time it takes while somebody can look at it, from the
     * moment the proof was lost and whatever the pages do meanwhile.
     */
    private suspend fun clock() = snapshotFlow { (held != null && !asleep && (checking || veiled && !shut)) to tries }.collectLatest { (covering) ->
        disputed = false
        if (covering) { delay(12_000); disputed = true }
    }

    /**
     * The page takes back what it said and names the same person itself, and the lists prove them right now. An
     * account area without a name takes nothing back. Somebody else's name ends what was open here.
     */
    private suspend fun agrees(page: String): Boolean {
        val before = denials
        if (word(page) != "clear") return false
        val says = withTimeoutOrNull(2_000) { named(page) }
        // Neither page answers for the other.
        val lists = withTimeoutOrNull(2_000) { named() }
        currentCoroutineContext().ensureActive()
        val member = held ?: return false
        if (lists != null && lists != member) { leave(); catalog.renew(); return false }
        if (says != null && says != member) { conflict(); return false }
        // The page that plays is asked anew after each objection, wherever it can be asked at all.
        val asked = page != "main" || !stage.settled || stage.owner == member
        return says == member && lists == member && asked && denials == before
    }

    /** Two accounts are open at once. Nothing shows or plays until the person settles it. */
    fun conflict() {
        clash = true
        seal++
        leave(Account.Expired)
        catalog.renew()
    }

    fun reload(anew: Boolean = false) {
        // The page has had its chance. While the phone is offline another one could only lose what is still drawn.
        val done = anew || broken || !offline && (unreached || wanted?.let { page(it).stuck } == true)
        // A Home that Spotify gave up on needs a new page, and that one waits for the connection.
        if (offline && homeless && wanted == "/") awaited = "/"
        broken = false
        catalog.refill()
        if (held != null && (checking || disputed || done)) {
            // The screen goes back to asking at once, and the page with the lists opens anew in any case. What was
            // on the screen is asked for again once the new page and the one that plays have named the same person.
            tries++
            disputed = false
            dispute?.cancel()
            unsure = false
            asked++
            pages.values.forEach { it.stuck = false }
            recheck(true)
            settle()
            if (renewing?.isActive != true) renewing = scope.launch { renew() }
            return
        }
        if (unsure || unreached && !offline) { unsure = false; wanted = null; catalog.renew() }
        clash = false
        if (shut) { shut = false; catalog.renew() }
        pages.values.forEach { it.stuck = false }
        if (done) wanted?.let { want(it, true) }
        asked++
        round++
    }

    /**
     * Home looks as if Spotify gave up on it. That is said at once, and only the person decides about another page.
     * The lists beside it, the search and the account may still work in this one.
     */
    private fun fell() { own("/").let { if (it.rows == null) it.stuck = true } }

    /**
     * Opens the page that plays again when it is the one that objects. It asks first when something may be left
     * unfinished there. By now nothing else lies over the lists that would have to go and take the question along.
     */
    private suspend fun renew() = coroutineScope {
        if ("main" !in denied) return@coroutineScope
        var agreed: Int? = null
        val question = launch { agreed = stage.consent() }
        asking = question
        // There is nothing left to ask once the page takes its word back or the account goes.
        val watch = launch { snapshotFlow { held != null && "main" in denied }.first { !it }; question.cancel() }
        question.join()
        watch.cancel()
        if (question.isCancelled) return@coroutineScope
        val visit = agreed ?: return@coroutineScope tell("Spotify’s page stays as you left it")
        if (!stage.renew(visit)) tell("Spotify’s page didn’t load again")
    }

    /**
     * The person closed Spotify's page, where they may have logged in or out, or done nothing at all. If the page that
     * plays said that nobody is here, that stands until it names the same person as the lists do.
     */
    fun moved() {
        move?.cancel()
        clash = false
        doubted = false
        catalog.refill()
        asked++
        if (account == Account.Member) { tries++; return recheck(true) }
        account = Account.Checking
        wanted = null
        catalog.renew()
        round++
    }

    /**
     * A new page has to name the account. Everything personal goes out of sight before the old one does, whatever was
     * still being asked there ends, and only the new page's answer brings it back. Without [anew] the open page is
     * asked again instead. Whoever isn't sent by the person passes what is left of the reopenings, and at the end of
     * them the cover stays and offers Try again.
     */
    private fun recheck(anew: Boolean) {
        doubt?.cancel()
        move?.cancel()
        rested = false
        seal++
        check = Check.Lists
        park()
        left(false)
        if (anew) { shut = false; offline = false; awaited = null; catalog.renew() }
        round++
    }

    /** Reads [path] next. Nothing loads for a page Spotify is already showing. */
    fun want(path: String, force: Boolean = false) {
        if (shut || checking || account == Account.Checking || (path == wanted && !force && !page(path).stuck && path != "/queue")) return
        // What waits in the queue changes while it is out of sight, so every visit reads it anew.
        past = path == "/queue" && catalog.at == path
        if (path == "/queue") own(path).rows = null
        wanted = path
        move?.cancel()
        // Loading anything without a connection would only lose the page that is there.
        awaited = path.takeIf { force && offline }
        if (awaited == null) move = scope.launch { go(path, force) }
    }

    private suspend fun go(path: String, force: Boolean = false) {
        val page = own(path)
        val again = force || page.stuck
        // Asking the same document once more for a Home it gave up on would only take time.
        if (path == "/" && homeless && catalog.at == "/" && account == Account.Member) return fell()
        page.stuck = false
        // Leaving the queue's page and coming back makes Spotify draw it again, without costing the page its proof.
        if (past) { if (catalog.travel("/", false)) past = false }
        val there = try {
            when {
                account == Account.Checking -> return
                account != Account.Member -> stage.alone { !again && stage.slide(path) || stage.load(path) }
                // The library stands beside every page, so a fixed one brings it back. The page may stand at a search now, and
                // those words go nowhere again by themselves.
                path == "/collection" -> if (force) catalog.travel("/", true, anew = true) else true
                !force && catalog.at == path && page.rows != null -> true
                // The page opens at Home by itself. Sending it there would only cost it the proof it has just given.
                !again && path == "/" && catalog.fresh -> true
                // Home changes slowly. Coming back to it need not cost the page its proof, and the rows with it.
                !force && path == "/" && page.rows != null && SystemClock.elapsedRealtime() - page.readAt < 600_000 -> true
                else -> catalog.travel(path, force || past).also { past = false }
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
        if (there) delay(9000)
        own(path).let { if (it.rows == null) it.stuck = true }
    }

    suspend fun run(): Unit = coroutineScope {
        launch { clock() }
        rounds()
    }

    private suspend fun rounds() {
        var failures = 0
        var heard = asked
        while (currentCoroutineContext().isActive) {
            val turn = round
            if (asked != heard) { heard = asked; failures = 0 }
            broken = false
            coroutineScope {
                val work = launch { read() }
                val watch = launch { snapshotFlow { round }.collectLatest { if (it != turn) work.cancel() } }
                work.join()
                watch.cancel()
            }
            if (round != turn) { failures = 0; continue }
            // The list ended by itself. Try a few times, then wait for the person.
            broken = doubt?.isActive != true
            withTimeoutOrNull(if (++failures <= 3) 3000L * failures else Long.MAX_VALUE) { snapshotFlow { round }.first { it != turn } }
        }
    }

    /** Reads until something ends it. What fails in any part of it ends up here, and [run] decides about trying again. */
    private suspend fun read() {
        // A part that fails is thrown again when the whole scope ends, so it can only be caught out here.
        try { reading() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
    }

    private suspend fun reading(): Unit = coroutineScope {
        var epoch: String? = null
        var waiting = false
        asleep = false
        if (waking) launch { delay(300); waking = false }
        settle()
        if (clash || shut) awaitCancellation()
        // Its rows are read as soon as it says whose they are. If it never opens, this reading ends with it.
        launch { catalog.mount(asked = false) }
        catalog.mount(drawn = false, asked = false)
        launch {
            var look: Job? = null
            client.standings("browse", "signedOutLists") { word ->
                told("browse", word)
                look?.cancel()
                // The offer to log in is gone. That alone names nobody, but a name may follow it.
                if (word.state == "clear" && held == null) look = launch { repeat(20) { if (guest && named() != null) return@launch reopen(); delay(500) } }
            }
        }
        client.onSignal { event ->
            if (event is SessionSignal.Account && event.context == "browse") {
                // A new proof follows each lost one. One that comes unannounced is checked like a loss.
                val news = !event.verified || (!waiting && epoch != null && epoch != event.epoch)
                waiting = !event.verified
                epoch = event.epoch
                if (held != null && news) lost() else if (event.verified) reopen()
            }
        }.use {
            val known = withTimeoutOrNull(5000) { named() }
            ensureActive()
            if (known == null && held != null && check != Check.Lists) { lost(); awaitCancellation() }
            val member = known ?: identify() ?: awaitCancellation()
            if (source != catalog.standing) { round++; awaitCancellation() }
            catalog.answered()
            if (held != null && member != held) leave()
            val first = held == null
            if (first) {
                weigh(member)
                // Asking took a moment, in which nobody was here to notice a loss.
                if (named() != member) { round++; awaitCancellation() }
                opposed = denied.isNotEmpty()
            }
            held = member
            doubted = false
            unveil()
            // What was queued before may have been played, so only a fresh reading counts.
            pages["/queue"]?.rows = null
            this@Site.known = true
            account = Account.Member
            unsure = false
            if (first) { adopt(); if (denied.isNotEmpty()) deny() }
            if (check != Check.None) launch { compare(member) }
            // The applet left the front while this was loading.
            else if (halfway) wanted?.let { wanted = null; want(it) }
            halfway = false
            present()
            launch { library(member) }
            val query = Query("browse", "collection", mapOf("feedKey" to "current"), "account", emptyList(), "private")
            client.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    if (state is FeedState.Closed || state is FeedState.Failed) {
                        // The list ends with the old proof. The new one starts it again.
                        if (catalog.moving || doubt?.isActive == true) { delay(4000); if (held != member) return@collect }
                        throw IllegalStateException("The list ended")
                    }
                    if (state is FeedState.Rows && !state.cached && held == member) take(state.items.map { it.value }) { held == member }
                }
            }
        }
    }

    /**
     * The page that plays names its account too, unless that would first make Android ask about protected
     * audio. Nothing plays to find out. If it cannot say, all it reports keeps counting as nobody's.
     */
    private suspend fun compare(member: String) {
        check = Check.Player
        withTimeoutOrNull(30_000) { snapshotFlow { stage.owner == member || !stage.settled }.first { it } }
        if (held != member || check != Check.Player) return
        // The new page stands at Home, so the list on the screen is asked for again.
        wanted = null
        check = Check.None
        freed()
    }

    /** Your Library stays beside every page in the desktop layout, so reading it moves nothing. */
    private suspend fun library(member: String) {
        val query = Query("browse", "library", mapOf("feedKey" to "current"), "account", emptyList(), "private")
        while (true) {
            try {
                client.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collect { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) throw IllegalStateException()
                        if (state is FeedState.Rows && !state.cached && held == member) take(state.items.map { it.value }, false) { held == member }
                    }
                }
            } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
            delay(3000)
        }
    }

    /**
     * Waits until Spotify's page names its account and gives that. Null once it says long enough that nobody is
     * signed in, or when only the page that plays can still say it. A slow page draws an offer to log in before it
     * knows better, so while somebody was signed in a second, new page has to say the same.
     */
    private suspend fun identify(): String? {
        val start = SystemClock.elapsedRealtime()
        var nobody = 0
        while (true) {
            catalog.awake()
            // The page answers this by itself the moment it knows.
            var state = withTimeoutOrNull(6000) { client.news("browse") }
            if (blank(state)) {
                // Loading the page again brings it back, as a rule. It does so by itself twice, and then the person decides.
                if (state == "notice" && catalog.spend()) {
                    catalog.renew()
                    round++
                    return null
                }
                unsure = true
                // Whoever waits for this page to show something would open yet another one.
                catalog.answered()
                if (answer() == "broken") state = "broken"
            }
            if (state == "member") present()
            if (state == "member") named()?.let { return it }
            // Nobody asked for the page that plays here, so it opens like for a guest, once the person rests.
            if (state == "broken") if (!stage.here) absent() else if (!opposed) stage.who()?.let { name ->
                word("main")
                if (opposed) return@let
                // The page that plays can still say whose it is.
                if (held != null && held != name) leave()
                check = Check.None
                val first = held == null
                held = name
                doubted = false
                veiled = true
                shut = true
                known = true
                account = Account.Member
                if (first) adopt()
                catalog.renew()
                return null
            }
            nobody = if (state == "guest") nobody + 1 else 0
            if (nobody > 0) {
                catalog.answered()
                // Guests get their public rows from the page that plays, so it opens while this is made sure of.
                absent()
            }
            if (nobody >= if (held == null) 2 else 4) {
                if (held != null && !doubted) {
                    // Without another page to ask, one alone doesn't end a sign-in. The person can still have it asked.
                    if (!catalog.spend()) { delay(2_000); continue }
                    doubted = true
                    recheck(true)
                    return null
                }
                unsure = false
                check = Check.None
                if (held != null) leave(Account.Expired)
                account = if (known || expired) Account.Expired else Account.Guest
                met = true
                return null
            }
            if (SystemClock.elapsedRealtime() - start > 25_000) unsure = true
            delay(if (state == "waiting") 0 else if (blank(state)) 2_000 else if (nobody > 0) 700 else 250)
        }
    }

    /** Files the rows under the address they came from, as long as they still belong to whoever [ours] means. */
    suspend fun take(rows: List<JSONObject>, moves: Boolean = true, ours: () -> Boolean) {
        val top = rows.firstOrNull() ?: return
        offline = top.optBoolean("offline")
        if (offline) {
            val drawn = withContext(Dispatchers.Default) { rows.mapNotNull(::readKept) }
            if (ours()) offlineRows = drawn
            return
        }
        // The same document has no Home left to give, so asking for that again opens a new page, as it does online.
        awaited?.let {
            awaited = null
            if (it != wanted || it != facing()) return@let
            if (it == "/" && homeless) return reload(true)
            want(it, true)
        }
        val path = top.optString("page")
        if (path.isEmpty()) return
        if (moves && account == Account.Member && !catalog.moving) catalog.at = path
        if (top.optBoolean("failed")) {
            if (!moves || account != Account.Member || catalog.at != path) return
            failed = catalog.document
            return fell()
        }
        if (moves) failed = -1
        if (moves && path != "/queue") pages["/queue"]?.rows = null
        if (past && path == "/queue") return
        if (top.optBoolean("empty")) {
            own(path).apply { this.rows = emptyList(); name = top.optString("heading"); byline = top.optString("byline"); readAt = SystemClock.elapsedRealtime(); stuck = false }
            return
        }
        val items = withContext(Dispatchers.Default) { rows.mapNotNull(::readItem) }
        // Rows that change under a moving list cost it frames. They wait until it rests, but not for long.
        if (pages[path]?.rows != null) views[path]?.scroll?.let { list ->
            withTimeoutOrNull(1_500) { snapshotFlow { list.isScrollInProgress }.first { !it } }
        }
        if (!ours()) return
        items.firstNotNullOfOrNull { it.profile.takeIf(collectionPath::matches) }?.let { person = it }
        if (items.isEmpty()) return
        val page = own(path)
        page.rows = items
        page.readAt = SystemClock.elapsedRealtime()
        page.stuck = false
    }

    val queue by derivedStateOf { if (covered) emptyList() else pages["/queue"]?.rows.orEmpty().filter { it.queueGroup.isNotEmpty() } }
}
