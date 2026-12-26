package applet

import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private data class Hit(val id: String, val title: String, val byline: String)

internal class Browse(private val session: Session, private val host: FrameLayout, private val scope: CoroutineScope) {
    private var mounted = false
    private var request: Job? = null
    private var query by mutableStateOf("")
    private var submitted by mutableStateOf("")
    private var detail by mutableStateOf<Hit?>(null)
    private var album by mutableStateOf<Album?>(null)
    private var hits by mutableStateOf(emptyList<Hit>())
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var scroll = LazyListState()
    private var filter = AlbumViewState()

    fun back(): Boolean {
        request?.cancel()
        loading = false
        failed = false
        if (detail == null) return false
        detail = null
        album = null
        return true
    }

    private fun load(hit: Hit? = null) {
        val term = query.trim()
        if (hit == null && (term.isEmpty() || term == "." || term == "..")) return
        request?.cancel()
        failed = false
        loading = true
        detail = hit
        album = null
        if (hit == null) {
            submitted = term
            hits = emptyList()
            scroll = LazyListState()
        } else filter = AlbumViewState()
        request = scope.launch {
            try {
                if (!mounted) {
                    session.mount("browse", host, View(host.context).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }, android.graphics.Color.BLACK) { }
                    mounted = true
                }
                ensureActive()
                val path = if (hit == null) "/search/album/" + Uri.encode(term) else "/album/" + hit.id
                check(session.loadPath("browse", path))
                val spec = Query("browse", "results", emptyMap(), "memory", listOf("payload"), "memory")
                val data = withTimeoutOrNull(25_000) {
                    session.observe(spec, Bounds(0, 1), { json ->
                        Bindings.Row_results(json).field_payload.takeIf { it.isNotEmpty() }?.let(::JSONObject)
                    }).use { sub ->
                        val result = sub.states.first { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val row = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@first false
                            if (hit == null) row.optString("term") == term
                            else row.optString("id") == hit.id && row.optString("title") == hit.title
                        }
                        (result as FeedState.Rows).items.first().value
                    }
                } ?: error("No verified result")
                ensureActive()
                if (hit == null) {
                    val rows = data.getJSONArray("hits")
                    hits = List(rows.length()) { index ->
                        val item = rows.getJSONObject(index)
                        val id = item.getString("id")
                        require(id.matches(Regex("[A-Za-z0-9]{22}")))
                        Hit(id, item.getString("title"), item.getString("byline"))
                    }
                } else album = parseAlbum(data)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                if (isActive) loading = false
            }
        }
    }

    @Composable fun Screen(exit: () -> Unit, player: () -> Unit) {
        val focus = LocalFocusManager.current
        val green = Color(0xff50e79a)
        val quiet = Color(0xffb7c1bb)
        val current = detail
        fun search() {
            focus.clearFocus(force = true)
            load()
        }
        Column(Modifier.fillMaxSize().background(Color(0xff101312)).safeDrawingPadding()
            .imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(if (current != null) "Results" else "Back", exit)
                Spacer(Modifier.weight(1f))
                Action("Player") { focus.clearFocus(force = true); player() }
            }
            if (current == null) {
                BasicText("Search albums", Modifier.semantics { heading() }.padding(vertical = 14.dp),
                    TextStyle(Color.White, 30.sp, FontWeight.Bold))
                Row(Modifier.fillMaxWidth().background(Color(0xff252c29), RoundedCornerShape(16.dp)),
                    verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(query, { next ->
                        if (next != query) {
                            request?.cancel()
                            loading = false
                            failed = false
                            hits = emptyList()
                            submitted = ""
                            query = next.take(90)
                        }
                    }, Modifier.weight(1f).semantics { contentDescription = "Album or artist" }
                        .padding(14.dp), singleLine = true, textStyle = TextStyle(Color.White, 16.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        cursorBrush = SolidColor(green), decorationBox = { field ->
                            Box {
                                if (query.isEmpty()) BasicText("Album or artist", style = TextStyle(quiet, 16.sp))
                                field()
                            }
                        })
                    Action("Search", ::search)
                }
            }
            Spacer(Modifier.height(14.dp))
            when {
                loading -> BasicText("Looking up ${current?.title ?: submitted}…", style = TextStyle(quiet, 16.sp))
                failed -> {
                    BasicText("No confirmed results. Try another search or open the player.", style = TextStyle(quiet, 16.sp))
                    Action("Retry") { load(current) }
                }
                current != null -> album?.let { AlbumDetails(it, filter, Modifier.weight(1f)) }
                else -> LazyColumn(state = scroll, modifier = Modifier.weight(1f)) {
                    items(hits, key = { it.id }) { hit ->
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { load(hit) }
                            .padding(vertical = 14.dp)) {
                            BasicText(hit.title, style = TextStyle(Color.White, 17.sp, FontWeight.Medium))
                            BasicText(hit.byline, Modifier.padding(top = 4.dp), TextStyle(quiet, 14.sp))
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Action(text: String, run: () -> Unit) {
        Box(Modifier.clickable(role = Role.Button, onClick = run).heightIn(min = 48.dp)
            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            BasicText(text, style = TextStyle(Color(0xff50e79a), 16.sp, FontWeight.Bold))
        }
    }
}
