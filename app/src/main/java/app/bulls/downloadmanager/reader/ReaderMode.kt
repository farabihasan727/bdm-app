package app.bulls.downloadmanager.reader

import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.browser.BrowserTab
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The reading view of one tab. It lies over the page, which stays open below it. */
class ReaderPage(val article: Article) {
    /** Made when the article is shown, and again after Android has freed it. */
    var view by mutableStateOf<WebView?>(null)
        internal set

    /** False while the user scrolls down and wants to see only text. */
    var showTools by mutableStateOf(true)

    internal var shown = ""
    internal var wanted = ""
    internal var paper = 0L
    internal var isChanging = false

    /** How far the user has read, from 0 to 1. Used when the view has to be made again. */
    internal var progress = 0f
    internal var toRestore = 0f
}

/** Opens and closes reading views. Main thread only. */
class ReaderMode(
    private val scope: CoroutineScope,
    /** Both scripts, joined. Read from the phone's storage. */
    private val script: () -> String,
    private val newView: (BrowserTab) -> WebView,
    private val block: (WebResourceRequest, String) -> WebResourceResponse?,
    private val openLink: (BrowserTab, String) -> Unit,
    private val sayUnavailable: () -> Unit,
    private val say: (String) -> Unit,
    private val onClosed: (ReaderPage) -> Unit,
) {
    fun open(tab: BrowserTab) {
        if (tab.reader != null || tab.isPreparingReader) return
        val page = tab.webView
        val address = tab.url
        if (page == null || tab.problem != null || !ArticleReader.mayBeArticle(address)) return sayUnavailable()
        tab.isPreparingReader = true
        scope.launch(Dispatchers.Main) {
            val article = try {
                withTimeoutOrNull(LONGEST_WAIT) {
                    val code = withContext(Dispatchers.IO) { script() }
                    if (tab.webView !== page) return@withTimeoutOrNull null
                    val answer = suspendCancellableCoroutine { waiting ->
                        page.evaluateJavascript(code) { if (waiting.isActive) waiting.resume(it) }
                    }
                    withContext(Dispatchers.Default) { ArticleReader.read(answer, address) }
                }
            } finally {
                tab.isPreparingReader = false
            }
            // The user may have gone on in the meantime. Then there is nothing to say.
            if (tab.webView !== page || !samePage(tab.url, address)) return@launch
            if (article == null) return@launch sayUnavailable()
            tab.reader = ReaderPage(article)
            if (ArticleReader.isHalfTranslated(article)) say("Some parts are not translated yet. Scroll through the page once, then open reading mode again.")
        }
    }

    /** The page below was never touched, so it is there at once. */
    fun close(tab: BrowserTab) {
        val reader = tab.reader ?: return
        tab.reader = null
        freeView(reader)
        onClosed(reader)
    }

    /** Called when the page below changes its address. A new page has another text. */
    fun onAddress(tab: BrowserTab, address: String) {
        if (tab.reader?.article?.address?.let { samePage(it, address) } == false) close(tab)
    }

    /** Android needs memory. The text stays, and the view is made again when the tab is opened. */
    fun freeView(reader: ReaderPage) {
        val view = reader.view ?: return
        reader.toRestore = reader.progress
        reader.view = null
        reader.shown = ""
        reader.isChanging = false
        (view.parent as? ViewGroup)?.removeView(view)
        view.setOnScrollChangeListener(null)
        view.webViewClient = WebViewClient()
        view.stopLoading()
        view.destroy()
    }

    /** Shows the article, or changes the look of it. [variables] comes from [ReaderHtml.variables]. */
    fun show(tab: BrowserTab, reader: ReaderPage, variables: String, paper: Long) {
        if (tab.reader !== reader) return
        reader.wanted = variables
        reader.paper = paper
        val view = reader.view
        if (view == null) {
            val made = newView(tab)
            prepare(made, tab, reader)
            reader.view = made
            write(made, reader)
        } else if (reader.shown != variables && !reader.isChanging) {
            change(view, reader)
        }
    }

    private fun prepare(view: WebView, tab: BrowserTab, reader: ReaderPage) {
        with(view.settings) {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            // The page says how wide it is. Without this, Android would not ask it.
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        view.webViewClient = Client(tab, reader)
        view.setOnScrollChangeListener { _, _, y, _, before ->
            val height = view.contentHeight * view.resources.displayMetrics.density
            if (height > 0) reader.progress = (y / height).coerceIn(0f, 1f)
            // Small movements of a resting finger do not count.
            if (y <= 0 || y < before - 6) reader.showTools = true else if (y > before + 6) reader.showTools = false
        }
    }

    private fun write(view: WebView, reader: ReaderPage) {
        reader.shown = reader.wanted
        view.setBackgroundColor(reader.paper.toInt())
        val address = reader.article.address
        view.loadDataWithBaseURL(address, ReaderHtml.page(reader.article, reader.wanted), "text/html", "utf-8", address)
    }

    /**
     * Changes the CSS variables of the open article. Scripts are off in this view, and they are on only for this one line.
     * The article has no scripts of its own, and its security policy would not let one run. If the view does not answer,
     * the article is written again at the same place.
     */
    private fun change(view: WebView, reader: ReaderPage) {
        val next = reader.wanted
        reader.isChanging = true
        view.setBackgroundColor(reader.paper.toInt())
        var isAnswered = false
        fun finish(worked: Boolean) {
            if (isAnswered) return
            isAnswered = true
            if (reader.view !== view) return
            view.settings.javaScriptEnabled = false
            reader.isChanging = false
            if (worked) {
                reader.shown = next
                // The slider has moved on in the meantime.
                if (reader.wanted != next) change(view, reader)
            } else {
                reader.toRestore = reader.progress
                write(view, reader)
            }
        }
        view.settings.javaScriptEnabled = true
        view.evaluateJavascript(ReaderHtml.change(next)) { finish(it == "1") }
        view.postDelayed({ finish(false) }, 700)
    }

    private inner class Client(private val tab: BrowserTab, private val reader: ReaderPage) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = block(request, reader.article.address)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val address = request.url.toString()
            // Never opened in here: this view is only for the article.
            if (address.startsWith("http", ignoreCase = true)) openLink(tab, address)
            return true
        }

        override fun onPageCommitVisible(view: WebView, url: String) = restore(view)

        override fun onPageFinished(view: WebView, url: String) {
            // Pictures have moved the text since the first try.
            restore(view)
            reader.toRestore = 0f
        }

        private fun restore(view: WebView) {
            if (reader.toRestore <= 0f) return
            view.scrollTo(0, (reader.toRestore * view.contentHeight * view.resources.displayMetrics.density).toInt())
            reader.showTools = true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Without this, the whole app would close. The page below opens again by itself.
            if (reader.view === view) close(tab) else view.destroy()
            return true
        }
    }

    companion object {
        private const val LONGEST_WAIT = 10_000L

        internal fun samePage(one: String, other: String) = one.substringBefore('#') == other.substringBefore('#')
    }
}
