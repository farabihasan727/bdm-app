package app.bulls.downloadmanager.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
import app.bulls.downloadmanager.reader.ReaderPage
import kotlin.math.abs
import kotlinx.coroutines.Job

/** What the user reads instead of WebView's own error page. */
enum class PageProblem(val title: String, val advice: String) {
    OFFLINE("No internet", "The page opens by itself when the connection is back."),
    NOT_FOUND("This site was not found", "Check the address. If it is right, the site may be blocked by your internet provider. Secure DNS in the settings can help."),
    SLOW("The site takes too long", "It may be busy, or the connection is weak."),
    UNSAFE("No secure connection", "The site could not prove that it is the real one, so the page was not opened."),
    REFUSED("The site did not answer", "It may be down for a moment."),
    CRASHED("The page stopped working", "It needed more memory than this phone could give. Closing other tabs can help.");

    companion object {
        /** [code] is one of WebViewClient's ERROR numbers, [text] Chrome's own name for the error. Null when nothing is wrong. */
        fun of(code: Int, text: String, isOnline: Boolean): PageProblem? = when {
            // A download took over, or the user went elsewhere.
            "ERR_ABORTED" in text -> null
            !isOnline || "ERR_INTERNET_DISCONNECTED" in text -> OFFLINE
            "ERR_NAME" in text || code == HOST_LOOKUP -> NOT_FOUND
            "TIMED_OUT" in text || code == TIMEOUT -> SLOW
            "ERR_CERT" in text || "ERR_SSL" in text || code == SSL_HANDSHAKE -> UNSAFE
            else -> REFUSED
        }

        private const val HOST_LOOKUP = -2
        private const val TIMEOUT = -8
        private const val SSL_HANDSHAKE = -11
    }
}

/** What "Clear browsing data" can delete. */
enum class BrowsingData(val label: String, val detail: String) {
    HISTORY("Browsing history", "Visited pages, your searches, and where you stopped in online videos"),
    CACHE("Cache and temporary files", "Pages may load a little slower the first time"),
    COOKIES("Cookies and site data", "Signs you out of websites"),
    FORMS("Form data", "Text you typed into pages. The password manager keeps its passwords"),
}

/** Everything the screen shows about one tab. Changed on the main thread only, except [pageHost]. */
class BrowserTab(val id: Long, val incognito: Boolean, initialUrl: String, initialTitle: String = "") {
    /** Empty means the start page. */
    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf(initialTitle)

    /** Only the start page, and nothing to go back to. */
    val isEmpty: Boolean get() = url.isEmpty() && webView == null && savedState == null
    var progress by mutableIntStateOf(100)

    /** Why there is no page to show. Null when all is well. */
    var problem by mutableStateOf<PageProblem?>(null)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var desktopMode by mutableStateOf(false)

    /** The user did not ask for it: it ends with the next address. */
    var isDesktopForStore = false
    var blockedAds by mutableIntStateOf(0)
    var webView by mutableStateOf<BrowserWebView?>(null)
    var icon by mutableStateOf<Bitmap?>(null)

    /** The reading view that lies over this page. Null when the page itself is shown. */
    var reader by mutableStateOf<ReaderPage?>(null)
    var isPreparingReader by mutableStateOf(false)

    /** True while the user changes the text of this page. */
    var isEditing by mutableStateOf(false)

    /** Goes up with every page that begins to load. */
    var pageStarts by mutableIntStateOf(0)

    /** The page has nothing to scroll. Then the bars may not lie over it, or what is below them could never be reached. */
    var isShort by mutableStateOf(false)

    /** The colour at the lower end of a short page, which goes on behind the bar. 0 as long as it is not known. */
    var paper by mutableIntStateOf(0)

    /** True after the user pulled the page down, until it has loaded or failed. */
    var isRefreshing by mutableStateOf(false)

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

    val played = PlayedPage()

    /** Also read by WebView's network thread. The name of the site comes a moment after the address, and the screen must notice. */
    var pageHost by mutableStateOf("")

    // Bookkeeping for TabManager.
    internal var player: JavaScriptReplyProxy? = null
    internal var youTubeScript: ScriptHandler? = null
    internal var widePageScript: ScriptHandler? = null
    internal var copyScript: ScriptHandler? = null
    internal var saverScript: ScriptHandler? = null
    internal var extensionScripts: List<ScriptHandler> = emptyList()

    /** Stays empty unless the page tools are on. */
    val log = PageLog()

    /** Set while the user looks for words in the page. */
    var find by mutableStateOf<FindInPage?>(null)
        internal set

    /** The user wants the pictures of this page although the data saver leaves them out. */
    var wantsPictures by mutableStateOf(false)
        internal set

    /** The page that was translated, in case its address cannot be worked out from the translated one. */
    internal var untranslatedUrl = ""
    internal var tappedLink: String? = null
    internal var tappedAt = 0L
    internal var resumedKey = ""
    internal var lastUsed = 0L
    internal var problemUrl = ""
    internal var problemAt = 0L
    internal var crashedAt = 0L

    /** Counts the pulls, so an old time limit does not end a newer one. */
    internal var pullNumber = 0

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
    /** The video that was read last, as PageReading calls it. */
    internal var searchedName = ""
    internal var searchedWhilePlaying = false
    internal var waitsForPlayer = false
}

/** Web pages stop their video when the window is hidden. [keepPlaying] hides that from the page. */
class BrowserWebView(context: Context) : WebView(context) {
    var keepPlaying = false

    /** Of the page from its beginning to its end, in pixels of the screen. */
    val wholeHeight: Int get() = computeVerticalScrollRange()

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepPlaying) View.VISIBLE else visibility)
    }

    /** Set while the page is on the screen. */
    var pullListener: PullListener? = null
    private val pull = PullGesture(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
    private val isAtTop: Boolean get() = scrollY == 0 && !canScrollVertically(-1)

    /** Chrome calls this when the page and everything in it had no use for a movement of the finger. */
    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        if (clampedY && scrollY == 0) pull.onNothingScrolled()
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
    }

    /** Set while the bars of the app may follow the scrolling of this page. */
    var bars: PageBars? = null
    private val scroll: ScrollTracker
    private val margin: Float

    init {
        val dp = context.resources.displayMetrics.density
        scroll = ScrollTracker(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), HIDE_AFTER * dp, SHOW_AFTER * dp)
        margin = MARGIN * dp
    }

    /** Whether everything is on the screen at once, if the page gets [height]. */
    fun fitsInto(height: Int): Boolean = computeVerticalScrollRange() <= height + margin

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        val bars = bars ?: return
        when (scroll.onScroll(top, top - oldTop, SystemClock.uptimeMillis())) {
            ScrollTracker.Wish.NOTHING -> Unit
            ScrollTracker.Wish.SHOW -> showBars(bars)
            ScrollTracker.Wish.HIDE -> if (!bars.areAway && bars.mayHide && isLong(bars)) {
                scroll.onBarsMove(SystemClock.uptimeMillis())
                bars.hide()
            }
        }
    }

    private fun isLong(bars: PageBars) =
        ScrollTracker.isLongEnough(computeVerticalScrollRange() - computeVerticalScrollExtent(), bars.gain, bars.gained, margin)

    private fun showBars(bars: PageBars) {
        if (!bars.areAway) return
        scroll.onBarsMove(SystemClock.uptimeMillis())
        bars.show()
    }

    /** Where this view was on the screen when the finger came down. */
    private var touchOffset = 0f

    /**
     * The page moves a little while the bars come and go. A finger that rests on it would then seem to scroll, and that
     * would move the bars again. So the whole touch is counted from the place where the page was at its beginning.
     */
    private fun steady(event: MotionEvent): MotionEvent {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touchOffset = event.rawY - event.y
        val drift = event.rawY - touchOffset - event.y
        if (bars == null || abs(drift) < 1f) return event
        return MotionEvent.obtain(event).apply { offsetLocation(0f, drift) }
    }

    private fun track(event: MotionEvent, bars: PageBars) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroll.onDown(event.rawX, event.rawY)
                // The page has become short, or stands at its top without having been scrolled there.
                if (scrollY <= 0 || !isLong(bars)) showBars(bars)
            }
            MotionEvent.ACTION_POINTER_DOWN -> scroll.onSecondFinger()
            MotionEvent.ACTION_MOVE -> scroll.onMove(event.rawX, event.rawY, event.pointerCount)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scroll.onUp(event.eventTime)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        bars?.let { track(event, it) }
        val steady = steady(event)
        val isUsed = pullOrPass(steady)
        if (steady !== event) steady.recycle()
        return isUsed
    }

    @SuppressLint("ClickableViewAccessibility") // Taps go on to the page as before.
    private fun pullOrPass(event: MotionEvent): Boolean {
        val listener = pullListener ?: return super.onTouchEvent(event)
        val wasPulling = pull.isPulling
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTaken = false
                pull.onDown(event.x, event.y, listener.isAllowed && isAtTop)
            }
            MotionEvent.ACTION_POINTER_DOWN -> pull.onSecondFinger()
            MotionEvent.ACTION_MOVE -> if (pull.onMove(event.x, event.y, event.pointerCount, listener.isAllowed && isAtTop)) {
                // From here on the finger belongs to the pull. The page must not take the rest for a tap or a long press.
                isTaken = true
                val end = MotionEvent.obtain(event)
                end.action = MotionEvent.ACTION_CANCEL
                super.onTouchEvent(end)
                end.recycle()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pull.onEnd()
                if (wasPulling) listener.onRelease(event.actionMasked == MotionEvent.ACTION_CANCEL)
            }
        }
        if (pull.isPulling) listener.onPull(pull.distance)
        else if (wasPulling && event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL) listener.onRelease(isCancelled = true)
        return if (isTaken) true else super.onTouchEvent(event)
    }

    /** The rest of this touch is not for the page. */
    private var isTaken = false

    private companion object {
        // In dp.
        const val HIDE_AFTER = 28
        const val SHOW_AFTER = 20
        const val MARGIN = 48
    }
}

/** What the user closed together, kept so it can come back. [shown] was on the screen. */
class ClosedTabs(val items: List<Item>, val shown: BrowserTab?, val replacement: BrowserTab?) {
    class Item(val tab: BrowserTab, val index: Int, var picture: Bitmap?)
}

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

data class LongPress(val linkUrl: String?, val imageUrl: String?) {
    companion object {
        /** [type] is one of the numbers of WebView.HitTestResult. Null for everything that has no menu. */
        fun of(type: Int, address: String?): LongPress? = when {
            address == null -> null
            type == WebView.HitTestResult.SRC_ANCHOR_TYPE -> LongPress(address, null)
            type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> LongPress(null, address)
            else -> null
        }
    }
}
