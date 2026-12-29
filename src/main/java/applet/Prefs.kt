package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Settings that Spotify keeps on its own page. They are chosen here first and changed there. */
internal const val PREFS = "prefs/"

private class Pref(val name: String, val options: List<String>, val note: String = "")

private val switch = listOf("On", "Off")
private val languages = listOf("English", "Afrikaans", "العربية", "বাংলা", "Български", "Català", "简体中文", "繁體中文", "Hrvatski", "Čeština", "Dansk",
    "Nederlands", "Eesti", "Filipino", "Suomi", "Français", "Deutsch", "Ελληνικά", "ગુજરાતી", "עברית", "हिन्दी", "Magyar", "Íslenska", "Bahasa Indonesia",
    "Italiano", "日本語", "ಕನ್ನಡ", "한국어", "Latviešu", "Lietuvių", "Melayu", "മലയാളം", "मराठी", "नेपाली", "Norsk", "Polski", "Português", "ਪੰਜਾਬੀ",
    "Română", "Русский", "Српски", "Slovenčina", "Slovenščina", "Español", "Kiswahili", "Svenska", "தமிழ்", "తెలుగు", "ไทย", "Türkçe", "Українська", "اردو", "Tiếng Việt", "IsiZulu")

private val sheets = mapOf(
    "sound" to ("Audio quality" to listOf(
        Pref("Streaming quality", listOf("Automatic", "Low", "Normal", "High", "Very high"), "Very high needs a paid plan."),
        Pref("Keep volume even", switch, "Quiet and loud songs play at the same level."))),
    "playback" to ("Playback" to listOf(Pref("Moving covers", switch, "Short looping pictures while a song plays."))),
    "content" to ("Content" to listOf(Pref("Explicit content", listOf("Allow", "Don’t play"), "Songs and episodes marked E."))),
    "language" to ("Language" to listOf(Pref("Language", languages))),
)

/** What only Spotify's phone app changes, so nobody looks for it on the page that opens. */
private val elsewhere = mapOf(
    "sound" to "Volume level and mobile data quality are set in Spotify’s phone app.",
    "playback" to "If Spotify’s page has no switch for this, use Spotify’s own app. Fading between songs, skipping silence and what happens during calls are set in Spotify’s phone app.",
    "content" to "If Spotify’s page has no switch for this, use Spotify’s own app. The list of people you blocked is in Spotify’s phone app.",
)

@Composable internal fun PrefScreen(app: App, place: Place) {
    val key = place.id
    val (title, prefs) = sheets[key] ?: return
    val chosen = app.plans
    var term by remember { mutableStateOf("") }
    val ready = prefs.filter { it.name in chosen }
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, { app.back() })
        if (key == "language") Field(term, "Find a language", Modifier.padding(horizontal = Gutter, vertical = 8.dp)) { term = it }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Choose what you want here. Spotify’s own page shows what is set now.", Modifier.padding(horizontal = Gutter, vertical = 10.dp), small())
            for (pref in prefs) {
                if (prefs.size > 1 || pref.name != title) Label(pref.name, Modifier.padding(start = Gutter, top = 18.dp, bottom = 4.dp))
                if (pref.note.isNotEmpty()) Text(pref.note, Modifier.padding(horizontal = Gutter, vertical = 2.dp), small())
                val shown = pref.options.filter { it.contains(term.trim(), true) }
                for (option in shown) RadioRow(option, chosen[pref.name] == option) {
                    if (chosen[pref.name] == option) chosen.remove(pref.name) else chosen[pref.name] = option
                }
                if (shown.isEmpty()) Text("No language matches “${term.trim()}”.", Modifier.padding(Gutter), small())
            }
            elsewhere[key]?.let { Text(it, Modifier.padding(horizontal = Gutter, vertical = 18.dp), small()) }
        }
        Column(Modifier.hairline(colors.hairline, top = true).padding(horizontal = Gutter, vertical = 10.dp)) {
            Button("Next", Modifier.fillMaxWidth(), enabled = ready.isNotEmpty()) {
                if (!app.member) app.needAccount("Log in to change this", "These settings belong to your Spotify account.")
                else app.handOff("Change on Spotify", ready.map { "Set ${it.name.replaceFirstChar(Char::lowercase)} to “${chosen[it.name]}”." }, SETTINGS, "Settings")
            }
        }
    }
}
