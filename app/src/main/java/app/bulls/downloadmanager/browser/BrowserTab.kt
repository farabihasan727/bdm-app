package app.bulls.downloadmanager.browser

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import app.bulls.downloadmanager.extractor.MediaInfo
import app.bulls.downloadmanager.extractor.SubtitleTrack
import kotlinx.coroutines.Job

/** What "Clear browsing data" can delete. */
enum class BrowsingData(val label: String, val detail: String) {
    HISTORY("Browsing history", "Visited pages, and where you stopped in online videos"),
    CACHE("Cache and temporary files", "Pages may load a little slower the first time"),
    COOKIES("Cookies and site data", "Signs you out of websites"),
    FORMS("Form data", "Text you typed into pages. The password manager keeps its passwords"),
}

/** Everything the screen shows about one tab. Changed on the main thread only, except [pageHost]. */
class BrowserTab(val id: Long, val incognito: Boolean, initialUrl: String, initialTitle: String = "") {
    /** Empty means the start page. */
    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf(initialTitle)
    var progress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var desktopMode by mutableStateOf(false)
    var blockedAds by mutableIntStateOf(0)
    var webView by mutableStateOf<BrowserWebView?>(null)
    var icon by mutableStateOf<Bitmap?>(null)

    /** Goes up with every new picture, so the tab switcher knows when to show it. */
    var pictureNumber by mutableIntStateOf(0)

    /** Files and streams found on this page, already checked with the server. */
    val media = mutableStateListOf<FoundMedia>()

    /** Qualities yt-dlp read from the page link. */
    var pageSearch by mutableStateOf<PageSearch>(PageSearch.Idle)

    /** Subtitle files that players on this page use. */
    val subtitles = mutableStateListOf<SubtitleTrack>()

    /** Height of the video that is playing now, used when a file does not name its quality. */
    var playingQuality by mutableIntStateOf(0)

    /** True while a video or song on this page is playing. */
    var isPlaying by mutableStateOf(false)
    var isWideVideo by mutableStateOf(true)

    /** Read by WebView's network thread. */
    @Volatile
    var pageHost: String = ""

    // Bookkeeping for TabManager.
    internal var player: JavaScriptReplyProxy? = null
    internal var youTubeScript: ScriptHandler? = null
    internal var widePageScript: ScriptHandler? = null

    /** The page that was translated, in case its address cannot be worked out from the translated one. */
    internal var untranslatedUrl = ""
    internal var tappedLink: String? = null
    internal var tappedAt = 0L
    internal var resumedKey = ""
    internal var lastUsed = 0L

    /** Set while a new window waits for the pop-up check. */
    internal var opener: BrowserTab? = null

    /** Lets a sleeping tab come back with its history. */
    internal var savedState: Bundle? = null

    // Bookkeeping for MediaFinder.
    internal val seenMedia = HashSet<String>()
    internal val seenSubtitles = HashSet<String>()
    internal val subtitleNames = HashMap<String, Triple<String, String, String>>()
    internal val skipped = HashSet<String>()
    internal val hints = HashMap<String, MediaHint>()
    internal val streamParts = HashSet<String>()
    internal var pageNumber = 0
    internal var searchJob: Job? = null
    internal var searchedUrl = ""
}

/** Web pages stop their video when the window is hidden. [keepPlaying] hides that from the page. */
class BrowserWebView(context: Context) : WebView(context) {
    var keepPlaying = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepPlaying) View.VISIBLE else visibility)
    }
}

/** The tab the user closed last, kept for a moment so it can come back. */
class ClosedTab(val tab: BrowserTab, val index: Int, val wasCurrent: Boolean, val picture: Bitmap?, val replacement: BrowserTab?)

/** An address a page tried to open by itself. */
data class BlockedPopup(val url: String, val incognito: Boolean)

/** Finds [text] in the title or the address. */
fun BrowserTab.matches(text: String): Boolean {
    val wanted = text.trim()
    return wanted.isEmpty() || title.contains(wanted, ignoreCase = true) || url.contains(wanted, ignoreCase = true)
}

data class FoundMedia(
    val url: String,
    internal val key: String,
    val name: String,
    val quality: Int,
    /** The page or player frame that loaded the file. Many servers refuse a download without it. */
    val referer: String,
    val result: ProbeResult,
    val title: String = "",
    /** Files with the same group are one video in several qualities. */
    val group: String = "",
)

/** What the page said about an address, kept because it can arrive before or after the file itself. */
data class MediaHint(val quality: Int = 0, val title: String = "", val group: String = "")

sealed interface PageSearch {
    data object Idle : PageSearch
    data object Loading : PageSearch
    data class Found(val items: List<MediaInfo>) : PageSearch
    data class Failed(val message: String) : PageSearch
}

/** A file the page wants to download, or a link or picture the user held down. */
data class PageDownload(val url: String, val fileName: String, val bytes: Long, val userAgent: String?)

data class LongPress(val linkUrl: String?, val imageUrl: String?)
