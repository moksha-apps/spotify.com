package applet

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private const val SITE = "https://open.spotify.com"
private val embeddable = setOf("album", "track", "artist", "episode", "show", "playlist")

internal fun shareable(path: String) = collectionPath.matches(path) && path.count { it == '/' } == 2 &&
    path.removePrefix("/").substringBefore('/').let { it in embeddable || it == "user" }

/** The player that Spotify lets other sites place on a page. Songs and episodes use the short one. */
private fun embed(path: String): String {
    val tall = if (path.startsWith("/track/") || path.startsWith("/episode/")) 152 else 352
    return "<iframe src=\"$SITE/embed$path\" width=\"100%\" height=\"$tall\" frameborder=\"0\" " +
        "allow=\"autoplay; clipboard-write; encrypted-media; fullscreen; picture-in-picture\" loading=\"lazy\"></iframe>"
}

/** Only the plain link leaves the applet: no name, no account and no tracking code. */
internal fun App.share(path: String, title: String) = over.open("Share “$title”") {
    val app = this@share
    MenuRow("Copy link", icon = Icon.Link) { app.copy(SITE + path, "Link copied") }
    MenuRow("Send with another app", icon = Icon.Share, line = path.substring(1).substringBefore('/') in embeddable) {
        over.close()
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SITE + path)
        try { host.activity.startActivity(Intent.createChooser(send, null)) }
        catch (_: ActivityNotFoundException) { over.say("Sharing is unavailable") }
    }
    if (path.substring(1).substringBefore('/') in embeddable)
        MenuRow("Copy embed code", icon = Icon.Code, note = "For a blog or website", line = false) { app.copy(embed(path), "Embed code copied") }
}

/** Where this item stands on Spotify, for items that can be named by an address. */
internal fun address(path: String) = (SITE + path).takeIf { shareable(path) }

internal fun App.copyLink(path: String) = copy(SITE + path, "Link copied")

internal fun App.copy(text: String, done: String) {
    over.close()
    if (clip(text)) over.say(done)
}

internal fun App.clip(text: String): Boolean {
    val board = host.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return try { board.setPrimaryClip(ClipData.newPlainText("Spotify", text)); true }
    catch (_: RuntimeException) { over.say("Couldn’t copy that"); false }
}

@Composable internal fun ShareButton(kind: String, id: String, title: String, tint: Color = colors.ink) {
    val app = LocalApp.current
    if (shareable("/$kind/$id")) IconButton(Icon.Share, "Share $title", tint = tint) { app.share("/$kind/$id", title) }
}
