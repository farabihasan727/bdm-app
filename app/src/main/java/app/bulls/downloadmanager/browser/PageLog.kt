package app.bulls.downloadmanager.browser

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class LineKind { INFO, WARNING, ERROR, TYPED, ANSWER }

/** [place] is the file and the line that wrote it. */
data class ConsoleLine(val kind: LineKind, val text: String, val place: String = "")

enum class RequestKind(val label: String) {
    PAGE("Page"), SCRIPT("Script"), STYLE("Style"), PICTURE("Picture"), FONT("Font"), MEDIA("Media"), DATA("Other");

    companion object {
        private val PICTURES = setOf("png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico")
        private val FONTS = setOf("woff", "woff2", "ttf", "otf")
        private val FILMS = setOf("mp4", "webm", "m3u8", "mpd", "ts", "m4s", "mp3", "m4a", "ogg")

        fun of(address: String, accept: String?): RequestKind {
            val wants = accept.orEmpty()
            val name = address.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return when {
                wants.startsWith("image/") -> PICTURE
                wants.startsWith("text/css") -> STYLE
                wants.startsWith("text/html") -> PAGE
                name == "js" || name == "mjs" -> SCRIPT
                name == "css" -> STYLE
                name in PICTURES -> PICTURE
                name in FONTS -> FONT
                name in FILMS -> MEDIA
                else -> DATA
            }
        }
    }
}

data class PageRequest(val address: String, val method: String, val kind: RequestKind, val isBlocked: Boolean)

/** What a page says and what it loads. Only kept while the page tools are on. */
class PageLog {
    private val lines = MutableStateFlow<List<ConsoleLine>>(emptyList())
    private val loaded = MutableStateFlow<List<PageRequest>>(emptyList())
    val console: StateFlow<List<ConsoleLine>> = lines
    val requests: StateFlow<List<PageRequest>> = loaded

    /** Another page: what belonged to the last one goes. */
    fun startPage(request: PageRequest) {
        lines.value = emptyList()
        loaded.value = listOf(request)
    }

    fun add(line: ConsoleLine) = lines.update { (it + line).takeLast(MOST) }

    fun add(request: PageRequest) = loaded.update { (it + request).takeLast(MOST) }

    fun clearConsole() {
        lines.value = emptyList()
    }

    companion object {
        const val MOST = 500
    }
}
