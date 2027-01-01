package app.bulls.downloadmanager.webapp

import androidx.compose.runtime.Immutable
import java.net.URLDecoder
import java.net.URLEncoder

/** A website with its own icon and window. */
@Immutable
data class WebApp(
    val id: String,
    val name: String,
    val url: String,
    /** The colour of the site, for the strip behind the clock. 0 when it has none. */
    val color: Int = 0,
    /** False opens it as a tab of the browser. */
    val hasWindow: Boolean = true,
    /** Where the user put the small menu button: the side, and how far down, in percent. */
    val buttonLeft: Boolean = false,
    val buttonHeight: Int = 72,
)

object WebApps {
    fun write(apps: List<WebApp>): String = apps.joinToString("\n") { app ->
        listOf(app.id, app.name, app.url, app.color, app.hasWindow, app.buttonLeft, app.buttonHeight).joinToString(" ") { URLEncoder.encode("$it", "UTF-8") }
    }

    fun read(text: String?): List<WebApp> = text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split(" ")
        if (parts.size < 7) return@mapNotNull null
        try {
            val (id, name, url, color, hasWindow) = parts.map { URLDecoder.decode(it, "UTF-8") }
            WebApp(id, name, url, color.toInt(), hasWindow.toBooleanStrict(), parts[5].toBooleanStrict(), parts[6].toInt().coerceIn(0, 100))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** One address has one app. The newer one takes the place of the old one. */
    fun with(apps: List<WebApp>, app: WebApp): List<WebApp> {
        val at = apps.indexOfFirst { it.url == app.url || it.id == app.id }
        return if (at < 0) apps + app else apps.toMutableList().also { it[at] = app }
    }
}
