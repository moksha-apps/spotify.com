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

/** Every setting that is chosen here first: its name, the screen it is on and that screen's title. */
internal val prefNames = sheets.flatMap { (key, sheet) -> sheet.second.map { Triple(it.name, PREFS + key, sheet.first) } }

/** What the screens below can only point to, by the words people look for. Each is found on the screen that says where it is. */
internal val pointers = listOf("Equalizer" to "sound", "Volume level" to "sound", "Mobile data quality" to "sound",
    "Fade between songs" to "playback", "Skip silence" to "playback", "During calls" to "playback",
    "Blocked people" to "content", "Hidden artists" to "content").map { (name, key) -> Triple(name, PREFS + key, sheets.getValue(key).first) }

/** What this applet has not seen on Spotify's page, so nobody hunts for it there in vain. */
private val elsewhere = mapOf(
    "sound" to "Look in Spotify’s own app for the equalizer, the volume level and mobile data quality if its page doesn’t show them.",
    "playback" to "Look in Spotify’s own app for fading between songs, skipping silence and what happens during calls.",
    "content" to "Look in Spotify’s own app for the people and artists you blocked.",
)

@Composable internal fun PrefScreen(app: App, place: Place) {
    val key = place.id
    val (title, prefs) = sheets[key] ?: return
    val chosen = app.plans
    val term = place.term
    val ready = prefs.filter { it.name in chosen }
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, { app.back() })
        if (key == "language") Field(term, "Find a language", Modifier.padding(horizontal = Gutter, vertical = 8.dp), covered = app.covered) { place.term = it }
        // What somebody means to change is theirs, and waits out of sight for them.
        if (app.covered) return@Column Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Waiting(app, SETTINGS) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Choose what you want here. Spotify’s own page shows what is set now.", Modifier.padding(horizontal = Gutter, vertical = 10.dp), small())
            for (pref in prefs) {
                if (prefs.size > 1 || pref.name != title) Label(pref.name, Modifier.padding(start = Gutter, top = 18.dp, bottom = 4.dp))
                if (pref.note.isNotEmpty()) Text(pref.note, Modifier.padding(horizontal = Gutter, vertical = 2.dp), small())
                val shown = pref.options.filter { it.contains(term.trim(), true) }
                for (option in shown) key(option) { RadioRow(option, chosen[pref.name] == option) {
                    if (chosen[pref.name] == option) chosen.remove(pref.name) else chosen[pref.name] = option
                } }
                if (shown.isEmpty()) Text("No language matches “${term.trim()}”.", Modifier.padding(Gutter), small())
            }
            elsewhere[key]?.let { Text(it, Modifier.padding(horizontal = Gutter, vertical = 18.dp), small()) }
        }
        Column(Modifier.hairline(colors.hairline, top = true).padding(horizontal = Gutter, vertical = 10.dp)) {
            Button("Next", Modifier.fillMaxWidth(), enabled = ready.isNotEmpty()) {
                if (!app.member) app.needAccount("Log in to change this", "These settings belong to your Spotify account.")
                else app.handOff("Change on Spotify", ready.map { "Set ${it.name.replaceFirstChar(Char::lowercase)} to “${chosen[it.name]}”." }, SETTINGS, "Settings", unseen = true)
            }
        }
    }
}
