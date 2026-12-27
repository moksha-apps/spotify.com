package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

private data class Entry(val title: String, val kind: String, val path: String)
internal val collectionPath = Regex("/(?:(?:album|artist|track|episode|show|playlist)/[a-zA-Z0-9]{22}|collection/(?:tracks|episodes))")

// Keep filters in memory across the website sheet. Never restore a pending open.
internal class CollectionFilters {
    var owner: String? = null
    var term = ""
    var category = ""
    var alphabetical = false

    fun bind(next: String?) {
        if (owner != next) {
            term = ""
            category = ""
            alphabetical = false
            owner = next
        }
    }
}

// Only the current player document is observed. The website owns navigation
// and any changes to the library. Never reuse a cached or unverified list.
@Composable internal fun CollectionScreen(
    session: Session, filters: CollectionFilters, back: () -> Unit, open: (PlayerPage?) -> Unit, controls: @Composable () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var entries by remember(attempt) { mutableStateOf(emptyList<Entry>()) }
    var section by remember(attempt) { mutableStateOf("From Spotify") }
    var status by remember(attempt) { mutableStateOf("Checking your account…") }
    var term by remember(attempt) { mutableStateOf("") }
    var category by remember(attempt) { mutableStateOf("") }
    var alphabetical by remember(attempt) { mutableStateOf(false) }
    var selected by remember(attempt) { mutableStateOf<Entry?>(null) }
    var verified by remember(attempt) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(session, attempt) {
        val work = coroutineContext.job
        var epoch: String? = null
        fun clear() {
            filters.bind(null)
            category = ""
            alphabetical = false
            entries = emptyList()
            term = ""
            selected = null
            verified = null
            section = "From Spotify"
            status = "This page has no verified account link. Some mobile layouts only support Home and Library in Spotify."
        }
        try {
            session.onSignal { event ->
                if (event is SessionSignal.Account && event.context == "main") {
                    if (!event.verified || (epoch != null && epoch != event.epoch)) {
                        clear()
                        work.cancel()
                    } else epoch = event.epoch
                }
            }.use {
                val owner = withTimeoutOrNull(5000) { session.accountScope("main") }
                if (owner == null) { clear(); return@LaunchedEffect }
                filters.bind(owner)
                term = filters.term
                category = filters.category
                alphabetical = filters.alphabetical
                verified = owner
                status = "Choose a collection in Spotify, then return here."
                val query = Query("main", "collection", mapOf("feedKey" to "current"), "account", emptyList(), "private")
                session.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collect { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) {
                            clear()
                        } else if (state is FeedState.Rows && !state.cached && verified == owner) {
                            val next = state.items.mapNotNull { item ->
                                val row = item.value
                                val path = row.getString("destination")
                                if (!collectionPath.matches(path)) null
                                else Entry(row.getString("title"), row.getString("kind"), path)
                            }
                            ensureActive()
                            entries = next
                            selected = selected?.takeIf { it in next }
                            section = state.items.firstOrNull()?.value?.optString("section") ?: "From Spotify"
                        } else {
                            entries = emptyList()
                            selected = null
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { clear() }
    }
    val green = Color(0xff50e79a)
    val secondary = Color(0xffb7c1bb)
    @Composable fun action(label: String, run: () -> Unit) {
        BasicText(label, Modifier.clickable(role = Role.Button, onClick = run)
            .heightIn(min = 48.dp).padding(12.dp), TextStyle(green, 16.sp))
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            action("Back", back)
            action("Open Spotify") { open(null) }
        }
        BasicText(section, style = TextStyle(Color.White, 26.sp, FontWeight.Bold))
        if (entries.isEmpty()) {
            BasicText(status, Modifier.padding(vertical = 16.dp), TextStyle(secondary, 16.sp))
            action("Retry") { attempt++ }
            Spacer(Modifier.weight(1f))
        } else {
            BasicTextField(term, {
                term = it.take(100)
                filters.term = term
                selected = null
            }, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = "Filter loaded items" }.padding(vertical = 12.dp),
                singleLine = true, textStyle = TextStyle(Color.White, 17.sp), cursorBrush = SolidColor(green),
                decorationBox = { input ->
                    Box {
                        if (term.isEmpty()) BasicText("Filter loaded items", style = TextStyle(secondary, 17.sp))
                        input()
                    }
                })
            val kinds = remember(entries) { entries.map { it.kind }.distinct() }
            val active = category.takeIf { it in kinds }.orEmpty()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                for (kind in listOf("") + kinds) {
                    val label = kind.ifBlank { "All" }.replaceFirstChar { it.uppercase() }
                    action(if (active == kind) "✓ $label" else label) {
                        selected = null
                        category = kind
                        filters.category = kind
                    }
                }
                action(if (alphabetical) "Site order" else "Sort A–Z") {
                    alphabetical = !alphabetical
                    filters.alphabetical = alphabetical
                    selected = null
                }
            }
            val target = selected
            if (target != null) {
                BasicText("Opening this item reloads Spotify and can stop playback.", style = TextStyle(secondary, 16.sp))
                Row {
                    action("Cancel") { selected = null }
                    action("Open item") {
                        val expected = verified ?: return@action
                        selected = null
                        scope.launch {
                            val actual = try { session.accountScope("main") }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { null }
                            ensureActive()
                            if (expected == actual && verified == expected && target in entries) open(PlayerPage.Entry(target.path))
                            else attempt++
                        }
                    }
                }
            }
            val matches = remember(entries, term, active, alphabetical) {
                val rows = entries.filter { (active.isEmpty() || it.kind == active) && it.title.contains(term.trim(), true) }
                if (alphabetical) rows.sortedBy { it.title.lowercase() } else rows
            }
            LazyColumn(Modifier.weight(1f)) {
                if (matches.isEmpty()) item { BasicText("No matches here", style = TextStyle(secondary, 15.sp)) }
                itemsIndexed(matches) { _, item ->
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { selected = item }
                        .padding(vertical = 12.dp)) {
                        BasicText(item.title, style = TextStyle(Color.White, 17.sp, FontWeight.Medium))
                        BasicText(item.kind, style = TextStyle(secondary, 14.sp))
                    }
                }
                item { action("See more in Spotify") { open(null) } }
            }
        }
        controls()
    }
}
