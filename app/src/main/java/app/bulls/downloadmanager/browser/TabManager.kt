package app.bulls.downloadmanager.browser

import android.webkit.ConsoleMessage
import app.bulls.downloadmanager.extension.PageProgram
import app.bulls.downloadmanager.extension.StoreLink
import app.bulls.downloadmanager.extension.UserScriptStore
import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.bulls.downloadmanager.data.BrowserDao
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.HistoryEntry
import app.bulls.downloadmanager.data.SavedTab
import app.bulls.downloadmanager.data.SiteRules
import app.bulls.downloadmanager.extractor.LinkTaskBuilder
import app.bulls.downloadmanager.extractor.MediaInfo
import app.bulls.downloadmanager.extractor.SubtitleMatcher
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.extractor.formatUpTo
import app.bulls.downloadmanager.passwords.LoginAssistant
import app.bulls.downloadmanager.passwords.LoginScript
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.player.PlayOption
import app.bulls.downloadmanager.player.PositionDao
import app.bulls.downloadmanager.player.SavedPosition
import app.bulls.downloadmanager.player.WebAudioService
import app.bulls.downloadmanager.reader.ReadAloud
import app.bulls.downloadmanager.reader.ReaderMode
import app.bulls.downloadmanager.reader.ReaderScript
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.formatDuration
import app.bulls.downloadmanager.util.hostOf
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How many tabs stay loaded when Android sends [level]. Leaving the app is no reason to forget pages on a phone with
 * enough memory: they would all load again a moment later.
 */
fun tabsToKeep(level: Int, usual: Int): Int = when {
    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> if (usual > 4) usual / 2 else 1
    level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> if (usual > 4) usual else (usual / 2 + 1).coerceAtMost(usual)
    level >= RUNNING_CRITICAL -> 1
    level >= RUNNING_LOW -> (usual / 2).coerceAtLeast(1)
    else -> usual
}

// Android 14 and later no longer send these two. Older phones do, while the app is on the screen.
private const val RUNNING_LOW = 10
private const val RUNNING_CRITICAL = 15

private const val MOST_CLOSED = 8

/** Owns the browser tabs and their WebViews. All functions run on the main thread. */
class TabManager(
    private val appContext: Context,
    private val dao: BrowserDao,
    private val adBlocker: AdBlocker,
    private val sites: SiteControls,
    private val savedSites: suspend () -> SiteRules,
    private val finder: MediaFinder,
    private val scripts: ProtectedAssetLoader,
    val thumbnails: TabThumbnailManager,
    private val positions: PositionDao,
    private val scope: CoroutineScope,
    private val isNetworkReady: () -> Boolean = { true },
    private val logins: LoginAssistant? = null,
    private val saving: SavingMode? = null,
    private val extensions: UserScriptStore? = null,
    private val timers: PageTimers = PageTimers(),
    /** Every tab of the whole app has its own number, also in the windows of web apps. */
    private var nextId: Long = 1L,
    /** Set for the window of a web app, which has no tabs of its own. Gets the address and whether it is private. */
    private val openElsewhere: ((String, Boolean) -> Unit)? = null,
    /** Tabs that stay loaded, counting the one on screen. More on phones with more memory. */
    private val mostAwake: Int = 4,
    private val isOnline: () -> Boolean = { true },
    /** Stops the app's own player. */
    private val pausePlayer: () -> Unit = {},
) {
    val tabs = mutableStateListOf<BrowserTab>()
    var current by mutableStateOf<BrowserTab?>(null)
        private set
    var fullscreenView by mutableStateOf<View?>(null)
        private set
    var pageDownload by mutableStateOf<PageDownload?>(null)
    var longPress by mutableStateOf<LongPress?>(null)
    var message by mutableStateOf<String?>(null)
    var blockedPopup by mutableStateOf<BlockedPopup?>(null)
    /** What was just closed, as long as the question "Undo" is on the screen. */
    var closedTab by mutableStateOf<ClosedTabs?>(null)
        private set

    /** What can still be opened again after that. The last one is the newest. */
    private val closedBefore = ArrayDeque<ClosedTabs>()

    /** In light mode only the open page stays in memory. */
    private val maxAwake: Int get() = if (saving?.now?.isLight == true) 1 else mostAwake

    val readAloud = ReadAloud(appContext, beforeSpeaking = { silence() }, onQuiet = { if (!browserVisible) WebAudioService.stop(appContext, this) })
    val readerMode = ReaderMode(
        scope,
        script = { ReaderScript.join(appContext.assets.open(ReaderScript.MOZILLA).use { it.readBytes().decodeToString() }, scripts.text(ReaderScript.FILE)) },
        newView = ::newReaderView,
        block = { request, page -> if (adBlocker.shouldBlock(request.url.toString(), TranslateProxy.realHost(page), request.requestHeaders["Accept"])) emptyResponse() else null },
        openLink = { tab, address ->
            // Not from inside the view's own callback, because the view goes away with it.
            mainThread.post { if (tab === current) load(address) }
        },
        sayUnavailable = { Toast.makeText(appContext, "Reading mode isn't available for this page", Toast.LENGTH_SHORT).show() },
        say = { message = it },
        onClosed = { readAloud.forget(it) },
    )

    /** The user asked for a new tab and already has one: the cursor goes into the address. */
    var wantsTyping by mutableStateOf(false)

    /** The address of a user script that a page leads to. The user decides. */
    var scriptOffer by mutableStateOf<String?>(null)

    /** A link that wants to open another app. The user decides. */
    var appLink by mutableStateOf<Uri?>(null)

    /** Set by the activity, which can open Android's file picker. */
    var openFilePicker: ((Intent, ValueCallback<Array<Uri>>) -> Boolean)? = null

    private val mainThread = Handler(Looper.getMainLooper())
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var incognito: IncognitoSession? = null
    private var activityContext: Context? = null
    private var browserInFront = true
    private var browserVisible = true
    private var keepsSound = true

    private var restoreStarted = false
    private var restored = false
    private var saveJob: Job? = null
    private val mobileAgent: String by lazy {
        WebSettings.getDefaultUserAgent(appContext).replace("; wv", "").replace(Regex("Version/\\S+ "), "")
    }

    @Volatile
    private var developer = DeveloperOptions()
    private val agent: String get() = developer.agent.ifEmpty { mobileAgent }

    /** Open pages use another identity from the next time they load. */
    fun setDeveloper(options: DeveloperOptions) {
        val old = developer
        if (options == old) return
        developer = options
        if (options.remote != old.remote) WebView.setWebContentsDebuggingEnabled(options.remote)
        if (options.agent != old.agent) tabs.forEach { tab -> tab.webView?.let { applyAgent(it, tab) } }
    }

    // region Tabs

    suspend fun restore() {
        if (restoreStarted) return
        restoreStarted = true
        val saved = dao.savedTabs()
        withContext(Dispatchers.Main) {
            // A link opened from another app may already have created a tab.
            val opened = current
            val old = saved.map { BrowserTab(nextId++, false, it.url, it.title) }
            val last = old.getOrNull(saved.indexOfFirst { it.selected }) ?: old.lastOrNull()
            tabs.addAll(0, TabGroups.withOneEmpty(old, last) { it.isEmpty })
            if (opened == null) {
                current = last
                if (current == null) newTab()
            }
            restored = true
            saveTabs()
        }
    }

    /** The one page of a web app. */
    fun openFirst(url: String) {
        val tab = BrowserTab(nextId++, false, "")
        tabs.add(tab)
        show(tab)
        load(url)
    }

    /** The window of a web app is gone. */
    fun closeWindow() {
        exitFullscreen()
        timers.rest(this)
        val all = tabs.toList()
        current = null
        tabs.clear()
        discard(all)
    }

    fun newTab(url: String = "", private: Boolean = false): BrowserTab? {
        if (openElsewhere != null) {
            if (url.isNotEmpty()) openElsewhere.invoke(url, private)
            return null
        }
        if (private && incognito == null) {
            incognito = IncognitoSession.start()
            if (incognito == null) {
                message = "Incognito needs a newer Android System WebView. Update it in the Play Store."
                return null
            }
        }
        // An empty tab that is already there is as good as a new one.
        val empty = tabs.firstOrNull { it.incognito == private && it.isEmpty }
        if (empty != null && empty == current && url.isEmpty()) wantsTyping = true
        val tab = empty ?: BrowserTab(nextId++, private, "")
        tabs.remove(tab)
        tabs.add(tab)
        show(tab)
        if (url.isNotEmpty()) load(url)
        saveTabs()
        return tab
    }

    fun select(tab: BrowserTab) {
        show(tab)
        saveTabs()
    }

    private fun show(tab: BrowserTab) {
        exitFullscreen()
        val previous = current
        if (previous != null && previous != tab) {
            thumbnails.capture(previous)
            previous.isRefreshing = false
            // Its buttons are not on the screen any more.
            readAloud.pause()
        }
        current = tab
        // Also the one that is left: after closing the incognito tabs, the way leads back to it.
        previous?.lastUsed = SystemClock.elapsedRealtime()
        tab.lastUsed = SystemClock.elapsedRealtime()
        if (previous != null && previous != tab && !previous.isPlaying) previous.webView?.onPause()
        tab.webView?.onResume()
        sleepOldTabs(maxAwake)
    }

    /** Pages in the background cost memory and battery. Only the most recent ones stay loaded. */
    fun sleepOldTabs(keep: Int) {
        tabs.filter { it.webView != null && it != current && !it.isPlaying }
            .sortedByDescending { it.lastUsed }
            .drop((keep - 1).coerceAtLeast(0))
            .forEach { tab ->
                rememberState(tab)
                destroyWebView(tab)
            }
    }

    /** Android asks for memory. [level] is one of its TRIM_MEMORY numbers. */
    fun onMemoryNeeded(level: Int) {
        val keep = tabsToKeep(level, maxAwake)
        if (keep < maxAwake) sleepOldTabs(keep)
    }

    private fun rememberState(tab: BrowserTab) {
        val state = Bundle()
        if (tab.webView?.saveState(state) != null) tab.savedState = state
    }

    /** A normal page can be brought back with [undoClose]. An incognito tab is gone at once. */
    fun close(tab: BrowserTab, canUndo: Boolean = true) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        val wasCurrent = tab == current
        if (wasCurrent) exitFullscreen()
        val keep = canUndo && !tab.incognito && tab.url.isNotEmpty()
        if (keep) rememberState(tab)
        val picture = thumbnails.inMemory(tab)
        tabs.remove(tab)
        discard(listOf(tab))
        var replacement: BrowserTab? = null
        if (wasCurrent) {
            // The nearest tab of the same kind, so closing a private tab does not jump between the two lists.
            val next = tabs.filter { it.incognito == tab.incognito }.minByOrNull { abs(tabs.indexOf(it) - index) }
                ?: tabs.lastOrNull { !it.incognito }
            if (next != null) show(next) else replacement = newTab()
        }
        if (keep) remember(ClosedTabs(listOf(ClosedTabs.Item(tab, index, picture)), tab.takeIf { wasCurrent }, replacement))
        saveTabs()
    }

    fun undoClose() {
        val closed = closedBefore.removeLastOrNull()
        closedTab = null
        if (closed == null) {
            message = "No closed tab to bring back"
            return
        }
        // In the old order, so each one finds its old place.
        closed.items.forEach { item ->
            tabs.add(item.index.coerceAtMost(tabs.size), item.tab)
            item.picture?.let { thumbnails.remember(item.tab, it) }
        }
        (closed.shown ?: closed.items.singleOrNull()?.tab)?.let(::show)
        // The empty tab that took the place of the last one is not needed now.
        closed.replacement?.let { if (it != current && it.url.isEmpty() && it.webView == null) tabs.remove(it) }
        saveTabs()
    }

    /** The time to undo is over. [closed] makes sure that a tab closed in the meantime is not forgotten too early. */
    fun forgetClosed(closed: ClosedTabs) {
        // The picture is also on the phone's storage. In memory it is only for a quick change of mind.
        closed.items.forEach { it.picture = null }
        if (closedTab !== closed) return
        closedTab = null
        saveTabs()
    }

    /** Closes the normal tabs or the incognito tabs. The other kind stays open. */
    fun closeAll(private: Boolean) = closeTogether(tabs.filter { it.incognito == private })

    /** Closes all of [closing], such as the tabs of one website. */
    fun closeTogether(closing: List<BrowserTab>) {
        exitFullscreen()
        val kept = closing.filter { !it.incognito && it.url.isNotEmpty() }.onEach(::rememberState)
        val items = tabs.withIndex().filter { it.value in kept }.map { ClosedTabs.Item(it.value, it.index, thumbnails.inMemory(it.value)) }
        val shown = current.takeIf { it in kept }
        closedTab = null
        val isPrivate = closing.any { it.incognito }
        tabs.removeAll(closing)
        discard(closing)
        if (current !in tabs) {
            // After a restart none may have been used yet. Then it is the newest one.
            val next = tabs.filter { it.incognito == isPrivate }.ifEmpty { tabs.filter { !it.incognito } }.asReversed().maxByOrNull { it.lastUsed }
            if (next != null) show(next) else newTab()
        }
        if (items.isNotEmpty()) remember(ClosedTabs(items, shown, current.takeIf { it?.url?.isEmpty() == true }))
        saveTabs()
    }

    private fun remember(closed: ClosedTabs) {
        closedBefore += closed
        if (closedBefore.size > MOST_CLOSED) closedBefore.removeFirst()
        closedTab = closed
    }

    /** Closes all incognito tabs, deletes their cookies and pages, and shows the normal tab that was used last. */
    fun exitIncognito() {
        closeAll(private = true)
        message = "Exited Incognito mode"
    }

    /** Frees everything that belonged to tabs that are no longer in the list. */
    private fun discard(closed: List<BrowserTab>) {
        closed.forEach {
            readerMode.close(it)
            finder.onClosed(it)
            destroyWebView(it)
            thumbnails.forget(it)
            logins?.forget(it.id)
        }
        if (closed.any { it.incognito } && tabs.none { it.incognito }) {
            incognito?.wipe()
            incognito = null
            sites.forgetIncognito()
        }
    }

    private fun saveTabs() {
        if (!restored) return // Do not overwrite the saved tabs before they have been read.
        saveJob?.cancel()
        // Incognito tabs are never written to storage.
        val rows = tabs.filter { !it.incognito }.mapIndexed { i, tab -> SavedTab(i, tab.url, tab.title, tab == current) }
        val pictures = rows.map { it.url } + closedBefore.flatMap { one -> one.items.map { it.tab.url } }
        saveJob = scope.launch {
            delay(500)
            dao.replaceTabs(rows)
            thumbnails.deleteAllExcept(pictures, dao.knownUrls())
        }
    }

    // endregion

    // region Page actions

    fun load(url: String) {
        if (UserScriptStore.isScript(url)) {
            scriptOffer = url
            return
        }
        val tab = current ?: return
        readerMode.close(tab)
        tab.isRefreshing = false
        tab.url = url
        tab.problem = null
        // Right after the start, the browser screen loads the page as soon as the DNS setting is in place.
        if (isNetworkReady() || tab.webView != null) webViewFor(tab).open(url)
    }

    private fun fitToStore(tab: BrowserTab) {
        val wants = StoreLink.wantsComputer(tab.url)
        if (if (wants) tab.desktopMode else !tab.isDesktopForStore) return
        tab.desktopMode = wants
        tab.isDesktopForStore = wants
        tab.webView?.let { applyAgent(it, tab) }
    }

    fun goHome() {
        val tab = current ?: return
        readerMode.close(tab)
        destroyWebView(tab)
        tab.url = ""
        tab.title = ""
        tab.pageHost = ""
        finder.onPageChanged(tab, identityOf(tab))
        tab.savedState = null
        tab.problem = null
        tab.canGoBack = false
        tab.canGoForward = false
        saveTabs()
    }

    fun reload(tab: BrowserTab) {
        readerMode.close(tab)
        tab.problem = null
        // After a crash there is no page. The browser screen makes a new one as soon as the problem is gone.
        tab.webView?.reload()
    }

    /** The user pulled the page down. The circle never stays longer than [LONGEST_REFRESH], however slow the site is. */
    fun refreshByPull(tab: BrowserTab) {
        if (tab.webView == null) return
        val number = ++tab.pullNumber
        tab.isRefreshing = true
        reload(tab)
        mainThread.postDelayed({ if (tab.pullNumber == number) tab.isRefreshing = false }, LONGEST_REFRESH)
    }

    fun stopLoading(tab: BrowserTab) {
        tab.isRefreshing = false
        tab.webView?.stopLoading()
        tab.progress = 100
    }

    /** Returns false when there is nothing to go back to. */
    fun goBack(): Boolean {
        if (stepBack()) return true
        if (current?.url.isNullOrEmpty()) return false
        goHome()
        return true
    }

    /** Like [goBack], but for a place without a start page. */
    fun stepBack(): Boolean {
        if (fullscreenView != null) {
            exitFullscreen()
            return true
        }
        val tab = current ?: return false
        if (tab.reader != null) {
            readerMode.close(tab)
            return true
        }
        tab.isRefreshing = false
        val view = tab.webView
        if (view != null && view.canGoBack()) {
            tab.problem = null
            view.goBack()
            return true
        }
        return false
    }

    fun setDesktopMode(tab: BrowserTab, enabled: Boolean) {
        readerMode.close(tab)
        tab.isDesktopForStore = false
        tab.desktopMode = enabled
        // The small version of a site has its own address, which would show it to a computer as well.
        val computerUrl = if (enabled) computerAddress(tab.url) else null
        val view = tab.webView
        if (view == null) {
            if (computerUrl != null) tab.url = computerUrl
            tab.savedState = null
            return
        }
        applyAgent(view, tab)
        if (computerUrl != null) view.open(computerUrl) else if (tab.url.isNotEmpty()) view.reload()
    }

    private fun computerAddress(url: String): String? {
        val changed = DesktopSite.withoutMobilePart(TranslateProxy.original(url)) ?: return null
        return if (TranslateProxy.isTranslated(url)) TranslateProxy.translate(changed, TRANSLATE_TO) else changed
    }

    /** Shows the page in Bangla through Google Translate. */
    fun translatePage(tab: BrowserTab) {
        val translated = TranslateProxy.translate(tab.url, TRANSLATE_TO)
        if (translated == null) {
            message = "This page cannot be translated"
            return
        }
        readerMode.close(tab)
        tab.untranslatedUrl = tab.url
        webViewFor(tab).open(translated)
    }

    fun showOriginal(tab: BrowserTab) {
        val original = TranslateProxy.original(tab.url).takeIf { it != tab.url } ?: tab.untranslatedUrl
        if (original.isEmpty()) return goHome()
        readerMode.close(tab)
        webViewFor(tab).open(original)
    }

    /** The address to give to other people and apps. Null when there is no page. */
    fun shareAddress(tab: BrowserTab): String? = TranslateProxy.original(tab.url).takeIf { it.startsWith("http", ignoreCase = true) }

    /**
     * Deletes only what the browser itself collected. Downloads and their list, the vault, bookmarks, the ad filters and
     * the settings are stored elsewhere and are never touched. Open incognito tabs keep their own data until they close.
     */
    suspend fun clearData(chosen: Set<BrowsingData>) {
        withContext(Dispatchers.Main) {
            if (BrowsingData.COOKIES in chosen) {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
            if (BrowsingData.CACHE in chosen) clearCache()
            if (BrowsingData.FORMS in chosen) clearForms()
            if (BrowsingData.HISTORY in chosen) {
                closedTab = null
                closedBefore.clear()
                tabs.forEach { tab ->
                    tab.webView?.clearHistory()
                    // A sleeping tab opens its page again, but without the way back.
                    tab.savedState = null
                    tab.canGoBack = false
                    tab.canGoForward = false
                }
                saveTabs()
            }
        }
        if (BrowsingData.HISTORY in chosen) {
            dao.clearHistory()
            dao.clearSearches()
            positions.clearWebsites()
        }
        withContext(Dispatchers.Main) { message = "Browsing data cleared" }
    }

    /** One WebView clears the cache for all normal tabs. */
    private fun clearCache() {
        val open = tabs.firstOrNull { !it.incognito && it.webView != null }?.webView
        if (open != null) {
            open.clearCache(true)
        } else {
            val helper = WebView(appContext)
            helper.clearCache(true)
            helper.destroy()
        }
    }

    @Suppress("DEPRECATION") // Android's own autofill keeps forms today. This is for older phones.
    private fun clearForms() {
        tabs.forEach { it.webView?.clearFormData() }
        val database = WebViewDatabase.getInstance(appContext)
        database.clearFormData()
        database.clearHttpAuthUsernamePassword()
    }

    fun attach(activity: Context) {
        activityContext = activity
        dressPages()
    }

    private fun dressPages() {
        val context = pageTheme.dress(activityContext ?: return)
        tabs.forEach { tab -> listOfNotNull(tab.webView, tab.reader?.view).forEach { (it.context as? MutableContextWrapper)?.setBaseContext(context) } }
    }

    private var pageTheme = PageTheme(isDark = false, isForced = false)

    /** Light or dark pages. Open ones change at once where Chrome can do that. */
    fun setPageTheme(theme: PageTheme) {
        if (theme == pageTheme) return
        pageTheme = theme
        dressPages()
        tabs.forEach { tab ->
            tab.webView?.let { view ->
                theme.apply(view.settings)
                view.dispatchConfigurationChanged(view.resources.configuration)
            }
        }
    }

    fun detach(activity: Context) {
        if (activityContext !== activity) return
        exitFullscreen()
        activityContext = null
        openFilePicker = null
        tabs.forEach { tab ->
            listOfNotNull(tab.webView, tab.reader?.view).forEach {
                (it.parent as? ViewGroup)?.removeView(it)
                (it.context as? MutableContextWrapper)?.setBaseContext(appContext)
            }
        }
    }

    fun exitFullscreen() {
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        fullscreenView = null
    }

    fun cookiesFor(url: String, private: Boolean): String? =
        (if (private) incognito?.cookies else CookieManager.getInstance())?.getCookie(url)

    fun userAgentOf(tab: BrowserTab): String = tab.webView?.settings?.userAgentString ?: agent

    private fun identityOf(tab: BrowserTab) = PageIdentity(userAgentOf(tab)) { cookiesFor(it, tab.incognito) }

    /** Reads all qualities from the page link, when the user asks for it. */
    fun searchPage(tab: BrowserTab) = finder.searchPage(tab, identityOf(tab))

    fun linkTasks(tab: BrowserTab, info: MediaInfo) =
        LinkTaskBuilder(info, finder.linkCookies(info.pageUrl, identityOf(tab)), userAgentOf(tab), tab.incognito)

    /** Builds the download for a video or sound file the page's player uses. [title] replaces the page's name for it. */
    fun mediaTask(
        tab: BrowserTab,
        media: FoundMedia,
        url: String,
        engine: EngineKind,
        quality: Int,
        audioUrl: String?,
        title: String? = null,
    ): DownloadTask {
        val pageName = media.title.ifBlank { tab.title }.ifBlank { media.name }
        val audio = (media.result as? ProbeResult.File)?.isAudio == true
        val extension = media.name.substringAfterLast('.', "").takeIf { it.length in 2..4 && engine == EngineKind.HTTP } ?: if (audio) "mp3" else "mp4"
        val name = title ?: if (quality > 0) "$pageName (${quality}p)" else pageName
        // Embedded players are read by their own link, where this page's cookies mean nothing.
        val embedded = media.result is ProbeResult.Embed
        return DownloadTask(
            url = url,
            title = name,
            fileName = FileNames.sanitize("${name.replace('.', ' ')}.$extension"),
            engine = engine,
            formatSpec = audioUrl ?: if (engine == EngineKind.YTDLP) formatUpTo(quality) else "",
            container = extension,
            totalBytes = (media.result as? ProbeResult.File)?.bytes ?: -1,
            sourcePage = media.referer.takeIf { it.isNotEmpty() },
            pageUrl = TranslateProxy.original(tab.url).takeIf { it.isNotEmpty() },
            userAgent = if (embedded) null else userAgentOf(tab),
            cookies = if (embedded) null else cookiesFor(url, tab.incognito),
            isPrivate = tab.incognito,
        )
    }

    /** The subtitles that go with one video on this page. */
    fun subtitlesFor(tab: BrowserTab, media: FoundMedia): SubtitleMatcher.Match {
        val inStream = (media.result as? ProbeResult.Stream)?.subtitles.orEmpty()
        val onPage = SubtitleMatcher.forVideo(tab.subtitles.toList(), media.url, media.group)
        return if (inStream.isEmpty()) onPage else SubtitleMatcher.Match(inStream + if (onPage.isSure) onPage.tracks else emptyList(), true)
    }

    /** The subtitles for one row of the batch list, picked without asking. Null when there are none. */
    fun batchSubtitle(tab: BrowserTab, video: BatchVideo, option: BatchOption, lastLanguage: String): SubtitleTrack? = when (val source = option.source) {
        is BatchSource.Link -> SubtitleMatcher.pick(source.info.subtitles, lastLanguage)
        is BatchSource.Limited -> SubtitleTrack.BEST
        else -> video.files.map { subtitlesFor(tab, it) }.filter { it.isSure }.firstNotNullOfOrNull { SubtitleMatcher.pick(it.tracks, lastLanguage) }
    }

    /** Builds the download for one row of the batch list. */
    fun batchTask(tab: BrowserTab, option: BatchOption, title: String): DownloadTask = when (val source = option.source) {
        is BatchSource.File -> mediaTask(tab, source.media, source.media.url, EngineKind.HTTP, option.quality, null, title)
        is BatchSource.Stream ->
            mediaTask(tab, source.media, source.variant?.url ?: source.media.url, EngineKind.HLS, option.quality, source.variant?.audioUrl, title)
        is BatchSource.Limited -> mediaTask(tab, source.media, source.media.url, EngineKind.YTDLP, source.quality, null, title)
        is BatchSource.Link -> linkTasks(tab, source.info).video(source.option).copy(title = title, fileName = FileNames.sanitize("$title.mp4"))
    }

    /** Builds the download for a direct file on this page, with the sign-in the page itself uses. */
    fun directTask(tab: BrowserTab, address: String, fileName: String, totalBytes: Long = -1, title: String = fileName): DownloadTask {
        // Google Translate passes on pages, not files.
        val url = TranslateProxy.original(address)
        val page = TranslateProxy.original(tab.url).takeIf { it.isNotEmpty() }
        return DownloadTask(
            url = url,
            title = title,
            fileName = fileName,
            engine = EngineKind.HTTP,
            totalBytes = totalBytes,
            sourcePage = page,
            pageUrl = page,
            userAgent = userAgentOf(tab),
            cookies = cookiesFor(url, tab.incognito),
            isPrivate = tab.incognito,
        )
    }

    // endregion

    // region Playing

    private fun onPageMessage(tab: BrowserTab, message: PageMessage, reply: JavaScriptReplyProxy) {
        when (message.type) {
            "link" -> {
                tab.tappedLink = message.url
                tab.tappedAt = SystemClock.elapsedRealtime()
            }
            "playing" -> {
                tab.played.onPlaying(tab.url)
                tab.player = reply
                tab.isPlaying = true
                if (message.width > 0 && message.height > 0) tab.isWideVideo = message.width >= message.height
                continueWhereStopped(tab, message)
            }
            "time" -> {
                // Also here: some sites change the address while the next video already plays.
                tab.played.onPlaying(tab.url)
                tab.isPlaying = true
                rememberPosition(tab, message)
            }
            "paused" -> {
                tab.isPlaying = false
                rememberPosition(tab, message)
                if (!browserVisible) WebAudioService.stop(appContext, this)
            }
        }
        finder.onMessage(tab, message, identityOf(tab))
    }

    fun tellPlayer(tab: BrowserTab, command: String) {
        try {
            tab.player?.postMessage(command)
        } catch (_: IllegalStateException) {
            tab.player = null // The page that owned this player is gone.
        }
    }

    fun pauseMedia() {
        readAloud.pause()
        tabs.filter { it.isPlaying }.forEach { tellPlayer(it, PageScript.PAUSE) }
    }

    /** Before an article is read aloud: videos on pages and in the app's own player stop. */
    private fun silence() {
        tabs.filter { it.isPlaying }.forEach { tellPlayer(it, PageScript.PAUSE) }
        pausePlayer()
    }

    /** The user leaves with "Exit". Nothing may play on, and incognito ends, as it does when Android closes the app. */
    fun beforeExit() {
        exitFullscreen()
        pauseMedia()
        tabs.forEach { tab ->
            tab.isPlaying = false
            tab.webView?.onPause()
        }
        if (tabs.any { it.incognito }) closeAll(private = true)
    }

    fun playingTitle(): String {
        val tab = tabs.firstOrNull { it.isPlaying || (readAloud.isSpeaking && it.reader === readAloud.page) } ?: return ""
        return if (tab.incognito) "Private tab" else tab.title
    }

    private fun positionKey(tab: BrowserTab) = "web:" + tab.url.substringBefore('#')

    private fun rememberPosition(tab: BrowserTab, message: PageMessage) {
        if (tab.incognito || message.duration < MIN_RESUME_SECONDS || message.seconds <= 0) return
        val position = SavedPosition(positionKey(tab), (message.seconds * 1000).toLong(), (message.duration * 1000).toLong())
        scope.launch { positions.save(position) }
    }

    private fun continueWhereStopped(tab: BrowserTab, message: PageMessage) {
        val key = positionKey(tab)
        if (tab.incognito || message.duration < MIN_RESUME_SECONDS || tab.resumedKey == key) return
        tab.resumedKey = key
        if (message.seconds > 15) return // The site already continued by itself.
        scope.launch {
            val saved = positions.get(key)?.takeIf { it.worthResuming } ?: return@launch
            // A different length means this is an ad or another video on the same page.
            if (abs(saved.durationMs / 1000.0 - message.duration) > 2) return@launch
            withContext(Dispatchers.Main) {
                tellPlayer(tab, PageScript.jumpTo(saved.positionMs / 1000.0))
                this@TabManager.message = "Continuing from ${formatDuration(saved.positionMs / 1000)}"
            }
        }
    }

    /** What the built-in player needs to show a file or stream found on this page. Null when it cannot play it. */
    fun playItem(tab: BrowserTab, media: FoundMedia, quality: Int): PlayItem? {
        val options = when (val result = media.result) {
            is ProbeResult.File -> listOf(PlayOption(if (quality > 0) "${quality}p" else "Original", media.url))
            is ProbeResult.Stream -> listOf(PlayOption("Auto", media.url, isHls = true)) +
                result.variants.filter { it.quality > 0 }.map { PlayOption("${it.quality}p", media.url, isHls = true, maxQuality = it.quality) }
            else -> return null
        }
        val headers = buildMap {
            put("User-Agent", userAgentOf(tab))
            if (media.referer.isNotEmpty()) put("Referer", media.referer)
            cookiesFor(media.url, tab.incognito)?.let { put("Cookie", it) }
        }
        return PlayItem(media.title.ifBlank { tab.title }.ifBlank { media.name }, options, headers, if (tab.incognito) null else "${positionKey(tab)}#${media.key}")
    }

    fun playItem(tab: BrowserTab, info: MediaInfo): PlayItem? {
        val options = info.videos.filter { it.container == "mp4" && it.playUrl != null }
            .map { PlayOption(it.label, it.playUrl!!, it.playAudioUrl, it.isHls) }
        if (options.isEmpty()) return null
        return PlayItem(info.title, options, info.playHeaders, if (tab.incognito) null else "link:${info.pageUrl}#${info.playlistItem}")
    }

    // endregion

    // region Saving battery

    /** Called while the app is leaving the screen, before pages notice it. */
    fun beforeHidden(keepSound: Boolean) {
        keepsSound = keepSound
        val tab = current ?: return
        tab.webView?.keepPlaying = keepSound && tab.isPlaying
    }

    fun onHidden() {
        browserVisible = false
        current?.let {
            thumbnails.capture(it, isOnScreen = false)
            // Android may close the page's process while the app is away. Then the tab comes back with its history.
            if (!it.incognito) rememberState(it)
        }
        val playing = current?.takeIf { it.webView?.keepPlaying == true }
        tabs.forEach { if (it != playing) it.webView?.onPause() }
        // Only here, when the whole app leaves the screen in silence. Never when switching tabs: it would stop the open one too.
        if (!keepsSound) readAloud.pause()
        if (playing != null || readAloud.isSpeaking) WebAudioService.start(appContext, this)
        if (playing == null && timers.rest(this)) {
            tabs.firstNotNullOfOrNull { it.webView }?.let {
                it.pauseTimers()
                timers.areStopped = true
            }
        }
    }

    fun onVisible() {
        browserVisible = true
        timers.wake(this)
        WebAudioService.stop(appContext, this)
        tabs.forEach { it.webView?.keepPlaying = false }
        tabs.firstNotNullOfOrNull { it.webView }?.let(::resumeTimers)
        tabs.forEach { if (it.webView != null) it.savedState = null }
        if (browserInFront) current?.webView?.onResume()
    }

    /** Android may have closed every page in the background. Then the first new one starts the timers again. */
    private fun resumeTimers(view: WebView) {
        if (!timers.areStopped || timers.isResting) return
        timers.areStopped = false
        view.resumeTimers()
    }

    /** The page rests while another section of the app is open, unless it is playing something. */
    fun setBrowserInFront(inFront: Boolean) {
        browserInFront = inFront
        val tab = current ?: return
        if (inFront) tab.webView?.onResume() else if (!tab.isPlaying) tab.webView?.onPause()
    }

    // endregion

    // region WebView

    /** Creates the WebView the first time a tab is shown, so restored tabs cost nothing until opened. */
    fun webViewFor(tab: BrowserTab): BrowserWebView {
        tab.webView?.let { return it }
        val view = createWebView(tab)
        tab.webView = view
        return view
    }

    fun ensureLoaded(tab: BrowserTab) {
        if (tab.webView != null || tab.url.isEmpty() || tab.problem != null) return
        val view = webViewFor(tab)
        val state = tab.savedState
        tab.savedState = null
        if (state == null || view.restoreState(state) == null) view.open(tab.url)
    }

    /** With the data saver, sites are asked for their smaller pages. */
    private fun WebView.open(url: String) {
        tabs.firstOrNull { it.webView === this }?.let(::fitToStore)
        if (saving?.now?.data != null) loadUrl(url, mapOf("Save-Data" to "on")) else loadUrl(url)
    }

    /** What the data saver leaves out in [tab]. A change counts for the next page, pictures at once. */
    private fun applySaver(view: WebView, tab: BrowserTab) {
        val saver = saving?.now?.data
        view.settings.blockNetworkImage = saver?.noPictures == true && !tab.wantsPictures
        if (!startsWithPage) return
        tab.saverScript?.remove()
        tab.saverScript = if (saver?.noAutoplay != true) null else {
            val skipped = sites.of(tab.incognito).compatible.joinToString(",") { "'" + it.filter { c -> c.isLetterOrDigit() || c == '.' || c == '-' } + "'" }
            WebViewCompat.addDocumentStartJavaScript(view, "var bullsSkip=[$skipped];\n" + scripts.text(SiteScript.SAVER), setOf("*"))
        }
    }

    fun showPictures(tab: BrowserTab) {
        tab.wantsPictures = true
        tab.webView?.let { applySaver(it, tab) }
    }

    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    private fun createWebView(tab: BrowserTab): BrowserWebView {
        blockServiceWorkerAds()
        val view = BrowserWebView(MutableContextWrapper(pageTheme.dress(activityContext ?: appContext)))
        if (tab.incognito) incognito?.attach(view)
        resumeTimers(view)
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        pageTheme.apply(view.settings)
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
            if (tab.incognito) {
                cacheMode = WebSettings.LOAD_NO_CACHE
                saveFormData = false
            }
        }
        // On a phone with little memory, Android may close the page's process while the page is hidden. With more memory
        // the page stays, so it does not load again each time the user comes back.
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, maxAwake <= 4)
        applyAgent(view, tab)
        if (tab.incognito) view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (!tab.incognito) CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webViewClient = PageClient(tab)
        watchPlayers(view, tab)
        watchLogins(view, tab)
        addYouTubeScript(view, tab)
        addCopyScript(view, tab)
        applySaver(view, tab)
        addExtensions(view, tab)
        view.setFindListener { place, count, _ ->
            tab.find?.let { find ->
                find.count = count
                find.number = if (count == 0) 0 else place + 1
            }
        }
        view.webChromeClient = ChromeClient(tab)
        view.setDownloadListener { url, agent, disposition, mime, length ->
            val addOn = if (url.substringBefore('?').endsWith(".xpi")) StoreLink.of(tab.url) else null
            if (addOn != null) scriptOffer = addOn.page else if (url.startsWith("http")) {
                val name = FileNames.withExtension(FileNames.fromContentDisposition(disposition) ?: FileNames.fromUrl(url), mime)
                pageDownload = PageDownload(url, name, length, agent)
            } else {
                message = "This page builds the file itself, so it cannot be downloaded here."
            }
        }
        view.setOnLongClickListener {
            val pressed = LongPress.of(view.hitTestResult.type, view.hitTestResult.extra)
            if (pressed != null) longPress = pressed
            // Plain text belongs to Android, which selects it.
            pressed != null
        }
        return view
    }

    /** A second, quiet WebView that only shows the text of an article. An incognito tab keeps to its own session. */
    private fun newReaderView(tab: BrowserTab): WebView {
        val view = BrowserWebView(MutableContextWrapper(activityContext ?: appContext))
        if (tab.incognito) incognito?.attach(view)
        resumeTimers(view)
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        view.settings.userAgentString = userAgentOf(tab)
        view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        if (tab.incognito) {
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        return view
    }

    /** Lets every player on the page, including those in embedded frames, say what it is playing. */
    private fun watchPlayers(view: WebView, tab: BrowserTab) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val everywhere = setOf("*")
        WebViewCompat.addWebMessageListener(view, PageScript.BRIDGE, everywhere) { _, message, _, _, reply ->
            PageScript.parse(message.data)?.let { onPageMessage(tab, it, reply) }
        }
        if (startsWithPage) WebViewCompat.addDocumentStartJavaScript(view, scripts.text(PageScript.FILE), everywhere)
    }

    /**
     * Connects a normal tab to the password manager. An incognito tab never gets this connection, so nothing in there can
     * be saved or filled. The address and the kind of frame come from the browser, not from the page.
     */
    private fun watchLogins(view: WebView, tab: BrowserTab) {
        val assistant = logins ?: return
        if (tab.incognito || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(view, LoginScript.BRIDGE, setOf("*")) { _, message, origin, isMainFrame, reply ->
            if (!isMainFrame) return@addWebMessageListener
            assistant.onMessage(tab.id, origin.toString(), message.data) { answer ->
                try {
                    reply.postMessage(answer)
                } catch (_: IllegalStateException) {
                    // The page that asked is gone.
                }
            }
        }
    }

    /** The script makes sure itself that it runs only once in a page. */
    private fun runLoginScript(view: WebView, tab: BrowserTab, url: String) {
        if (tab.incognito || logins?.isNeeded != true || !url.startsWith("https://")) return
        view.evaluateJavascript(scripts.text(LoginScript.FILE), null)
    }

    /** Older WebViews cannot start the script with the page, so it is added when the page has finished loading. */
    private val startsWithPage: Boolean by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }

    private var youTubeScript: YouTubeScript? = null

    init {
        // Leaving the Wi-Fi, or a change in the settings.
        if (saving != null) scope.launch {
            saving.state.drop(1).collect {
                withContext(Dispatchers.Main) {
                    tabs.forEach { tab -> tab.webView?.let { view -> applySaver(view, tab) } }
                    sleepOldTabs(maxAwake)
                }
            }
        }
        if (extensions != null) scope.launch {
            extensions.all.drop(1).collect {
                withContext(Dispatchers.Main) { tabs.forEach { tab -> tab.webView?.let { view -> addExtensions(view, tab) } } }
            }
        }
        // Follows the "Ad blocker" setting, "Allow ads on this site" and script updates. Open pages change on reload.
        scope.launch {
            val rules = savedSites()
            withContext(Dispatchers.Main) {
                sites.load(rules)
                tabs.forEach { tab -> tab.webView?.let { addCopyScript(it, tab) } }
            }
            adBlocker.youTubeScript.collect { script ->
                withContext(Dispatchers.Main) {
                    val isFirst = youTubeScript == null
                    youTubeScript = script
                    tabs.forEach { tab ->
                        val view = tab.webView ?: return@forEach
                        addYouTubeScript(view, tab)
                        // A page that opened before the script was ready would otherwise show ads until it is reloaded.
                        if (isFirst) runYouTubeScriptNow(view, tab, tab.url)
                    }
                }
            }
        }
    }

    /** Puts the current YouTube script in place of the old one, before the next page loads. */
    private fun addYouTubeScript(view: WebView, tab: BrowserTab) {
        if (!startsWithPage) return
        tab.youTubeScript?.remove()
        tab.youTubeScript = youTubeScript?.takeIf { adBlocker.mayChangeYouTube(tab.incognito) }?.let {
            WebViewCompat.addDocumentStartJavaScript(view, it.code, YouTubeAdBlockScriptManager.YOUTUBE_ORIGINS)
        }
    }

    /** For older WebViews: later than ideal, but the script itself makes sure that it runs only once per page. */
    private fun runYouTubeScriptLate(view: WebView, tab: BrowserTab, url: String) {
        if (!startsWithPage) runYouTubeScriptNow(view, tab, url)
    }

    private fun runYouTubeScriptNow(view: WebView, tab: BrowserTab, url: String) {
        if (!adBlocker.mayChangeYouTube(tab.incognito)) return
        if (YouTubeAdBlockScriptManager.YOUTUBE_ORIGINS.none { url == it || url.startsWith("$it/") }) return
        youTubeScript?.let { view.evaluateJavascript(it.code, null) }
    }

    /** Runs before the scripts of the page, so the page cannot forbid anything first. [runCopyScript] covers what this misses. */
    private fun addCopyScript(view: WebView, tab: BrowserTab) {
        if (!startsWithPage) return
        tab.copyScript?.remove()
        val origins = sites.of(tab.incognito).copyOrigins
        tab.copyScript = if (origins.isEmpty()) null else try {
            WebViewCompat.addDocumentStartJavaScript(view, scripts.text(SiteScript.COPY), origins)
        } catch (_: IllegalArgumentException) {
            null // One of the names is too unusual for Chrome.
        }
    }

    /** Also for old WebViews, unusual ports and translated pages. The script makes sure itself that it runs only once. */
    private fun runCopyScript(view: WebView, tab: BrowserTab) {
        if (sites.of(tab.incognito).freesCopy(tab.pageHost)) view.evaluateJavascript(scripts.text(SiteScript.COPY), null)
    }

    /** Scripts never run in an incognito tab, where nobody expects a third party to read along. */
    private fun addExtensions(view: WebView, tab: BrowserTab) {
        if (!startsWithPage) return
        tab.extensionScripts.forEach { it.remove() }
        tab.extensionScripts = programsFor(tab).map { program ->
            try {
                WebViewCompat.addDocumentStartJavaScript(view, program.code, program.origins)
            } catch (_: IllegalArgumentException) {
                WebViewCompat.addDocumentStartJavaScript(view, program.code, setOf("*")) // One of the names is too unusual for Chrome.
            }
        }
    }

    private fun programsFor(tab: BrowserTab): List<PageProgram> = if (tab.incognito) emptyList() else extensions?.programs(sites.of(false).compatible).orEmpty()

    fun startFind(tab: BrowserTab) {
        endEdit(tab)
        readerMode.close(tab)
        if (tab.find == null && tab.webView != null) tab.find = FindInPage()
    }

    fun find(tab: BrowserTab, text: String) {
        val find = tab.find ?: return
        find.text = text
        if (text.isNotEmpty()) tab.webView?.findAllAsync(text) else {
            tab.webView?.clearMatches()
            find.count = 0
            find.number = 0
        }
    }

    fun findNext(tab: BrowserTab, forward: Boolean) {
        if ((tab.find?.count ?: 0) > 0) tab.webView?.findNext(forward)
    }

    fun endFind(tab: BrowserTab) {
        tab.find = null
        tab.webView?.clearMatches()
    }

    /** Changes the rules for the site that [tab] shows. The page loads again where nothing else would show the change. */
    fun changeSite(tab: BrowserTab, edit: (SiteRules, String) -> SiteRules) {
        val host = tab.pageHost
        if (host.isEmpty()) return
        val before = sites.of(tab.incognito)
        sites.change(tab.incognito) { edit(it, host) }
        val after = sites.of(tab.incognito)
        tabs.forEach { one ->
            val view = one.webView ?: return@forEach
            addYouTubeScript(view, one)
            addCopyScript(view, one)
            addExtensions(view, one)
        }
        val view = tab.webView ?: return
        if (before.blocksAds(host) != after.blocksAds(host) || before.isCompatible(host) != after.isCompatible(host)) reload(tab)
        else if (after.freesCopy(host)) runCopyScript(view, tab)
        else view.evaluateJavascript(SiteScript.STOP_COPY, null)
    }

    /** Makes room below for the bar that floats over the page. [part] is how much of the height it covers. */
    fun lift(tab: BrowserTab, part: Float) {
        tab.webView?.evaluateJavascript(scripts.text("lift.js") + ";window.__bullsLift&&window.__bullsLift($part)", null)
    }

    /** The text of the page can be changed like in a letter. Only on this phone, and only until the page loads again. */
    fun editPage(tab: BrowserTab) {
        readerMode.close(tab)
        val view = tab.webView ?: return
        view.evaluateJavascript(scripts.text(SiteScript.EDIT) + SiteScript.START_EDIT) { answer ->
            if (tab.webView !== view) return@evaluateJavascript
            if (answer == "1") {
                tab.isEditing = true
                view.requestFocus()
            } else message = "The text of this page cannot be changed"
        }
    }

    fun undoEdit(tab: BrowserTab) = stepEdit(tab, "undo", "Nothing to undo")
    fun redoEdit(tab: BrowserTab) = stepEdit(tab, "redo", "Nothing to redo")

    private fun stepEdit(tab: BrowserTab, step: String, nothing: String) {
        tab.webView?.evaluateJavascript(SiteScript.step(step)) { if (it != "1") message = nothing }
    }

    fun endEdit(tab: BrowserTab) {
        if (!tab.isEditing) return
        tab.isEditing = false
        tab.webView?.evaluateJavascript(SiteScript.STOP_EDIT, null)
    }

    private val hints = DesktopSite.Hints()

    private fun applyAgent(view: WebView, tab: BrowserTab) {
        // Before the user agent changes: the hints of the phone itself are read here the first time.
        hints.apply(view.settings, tab.desktopMode)
        val chrome = Regex("Chrome/\\S+").find(mobileAgent)?.value ?: "Chrome/140.0.0.0"
        view.settings.userAgentString = if (tab.desktopMode) DesktopSite.userAgent(chrome) else agent
        view.settings.useWideViewPort = true
        view.settings.loadWithOverviewMode = true
        tab.widePageScript?.remove()
        tab.widePageScript = if (tab.desktopMode && startsWithPage) WebViewCompat.addDocumentStartJavaScript(view, DesktopSite.WIDE_PAGE, setOf("*")) else null
    }

    private fun destroyWebView(tab: BrowserTab) {
        tab.isRefreshing = false
        tab.reader?.let(readerMode::freeView)
        val view = tab.webView ?: return
        tab.webView = null
        tab.player = null
        tab.youTubeScript = null
        tab.widePageScript = null
        tab.copyScript = null
        tab.saverScript = null
        tab.extensionScripts = emptyList()
        tab.find = null
        tab.isEditing = false
        tab.isPlaying = false
        tab.progress = 100
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        // From here on the page can no longer change the tab, which may only be asleep and still has its address.
        view.webViewClient = WebViewClient()
        view.webChromeClient = null
        view.setDownloadListener(null)
        if (tab.incognito) {
            view.clearHistory()
            view.clearCache(true)
            view.clearFormData()
        }
        // Lets go of the page's own memory before the view itself goes.
        view.loadUrl("about:blank")
        view.removeAllViews()
        view.destroy()
    }

    /**
     * Loads Chrome's part of the app while the phone has nothing else to do. The first screen does not wait for it, and
     * the first page opens faster because it is ready by then.
     */
    fun warmUp() {
        Looper.myQueue().addIdleHandler {
            mobileAgent
            blockServiceWorkerAds()
            false
        }
    }

    private var isWatchingWorkers = false

    private fun blockServiceWorkerAds() {
        if (isWatchingWorkers) return
        isWatchingWorkers = true
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    val page = request.requestHeaders["Referer"].orEmpty()
                    return if (adBlocker.shouldBlock(request.url.toString(), TranslateProxy.realHost(page), request.requestHeaders["Accept"])) emptyResponse() else null
                }
            })
        } catch (_: Exception) {
            // Old WebView versions do not support this. Normal page requests are still filtered.
        }
    }

    private fun admitPopup(popup: BrowserTab, address: String): Boolean {
        val opener = popup.opener ?: return true
        popup.opener = null
        val link = opener.tappedLink.takeIf { SystemClock.elapsedRealtime() - opener.tappedAt < 2_000 }
        val unwanted = adBlocker.isAdPage(address, opener.pageHost, opener.incognito) ||
            (adBlocker.blocksPopups(opener.pageHost, opener.incognito) && !PopupGuard.allowsWindow(TranslateProxy.original(address), TranslateProxy.original(opener.url), link?.let(TranslateProxy::original)))
        if (unwanted) {
            blockedPopup = BlockedPopup(address, popup.incognito)
            dropPopup(popup)
            return false
        }
        tabs.add(popup)
        show(popup)
        return true
    }

    private fun dropPopup(popup: BrowserTab) {
        popup.opener = null
        // A WebView must not be destroyed from inside its own callback.
        mainThread.post {
            finder.onClosed(popup)
            destroyWebView(popup)
        }
    }

    fun openAppLink(uri: Uri) {
        try {
            appContext.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            message = "No app on this phone can open that link."
        } catch (_: SecurityException) {
            message = "Android did not allow that link."
        }
    }

    private fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private inner class PageClient(private val tab: BrowserTab) : WebViewClient() {

        // Runs on a WebView network thread for every file the page asks for.
        private fun note(request: WebResourceRequest, isBlocked: Boolean) {
            if (!developer.pageTools) return
            val address = request.url.toString()
            tab.log.add(PageRequest(address, request.method, RequestKind.of(address, request.requestHeaders["Accept"]), isBlocked))
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) {
                if (developer.pageTools) tab.log.startPage(PageRequest(request.url.toString(), request.method, RequestKind.PAGE, false))
                return null
            }
            val url = request.url.toString()
            if (adBlocker.shouldBlock(url, tab.pageHost, request.requestHeaders["Accept"], tab.incognito)) {
                mainThread.post { tab.blockedAds++ }
                note(request, isBlocked = true)
                return emptyResponse()
            }
            note(request, isBlocked = false)
            if (saving?.now?.data?.leavesOut(url, request.requestHeaders["Accept"]) == true && !sites.of(tab.incognito).isCompatible(tab.pageHost)) return emptyResponse()
            if (MediaDetector.isSubtitle(url) && !MediaDetector.isLinkSite(tab.url)) {
                val referer = request.requestHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                mainThread.post { if (tab.webView === view) finder.addSubtitle(tab, url, "", "", "", referer ?: tab.url, identityOf(tab)) }
                return null
            }
            val kind = MediaDetector.kindOf(url)
            if (kind != null || MediaDetector.mayBeMedia(url, request.requestHeaders)) {
                val referer = request.requestHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                mainThread.post {
                    if (tab.webView === view) finder.addCandidate(tab, url, kind, referer ?: tab.url, MediaHint(), identityOf(tab))
                }
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val address = uri.toString()
            if (request.isForMainFrame && UserScriptStore.isScript(address)) {
                if (openElsewhere != null) openElsewhere.invoke(address, false) else scriptOffer = address
                if (tab.opener != null) dropPopup(tab)
                return true
            }
            if (tab.opener != null && uri.scheme != "about") {
                if (!admitPopup(tab, address)) return true
            }
            when (uri.scheme) {
                "http", "https" -> {
                    val leaving = request.isForMainFrame && !PopupGuard.sameSite(TranslateProxy.realHost(address), tab.pageHost)
                    if (leaving && adBlocker.isAdPage(address, tab.pageHost, tab.incognito)) {
                        blockedPopup = BlockedPopup(address, tab.incognito)
                        return true
                    }
                    return false
                }
                "about", "data", "blob" -> return false
                "intent" -> {
                    val fallback = Regex("S\\.browser_fallback_url=([^;]+)").find(uri.toString())?.groupValues?.get(1)?.let { Uri.decode(it) }
                    if (fallback != null && fallback.startsWith("http")) view.loadUrl(fallback)
                }
                else -> if (request.hasGesture()) {
                    appLink = uri
                }
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (tab.opener != null) {
                if (url == "about:blank") return
                if (!admitPopup(tab, url)) {
                    view.stopLoading()
                    return
                }
            }
            // For a page that failed, some WebViews call this only after the error.
            if (url != tab.problemUrl || SystemClock.elapsedRealtime() - tab.problemAt > 1_000) tab.problem = null
            changePage(view, url)
            tab.pageStarts++
            tab.find = null
            tab.isEditing = false
            logins?.onPageStarted(tab.id)
            tab.blockedAds = 0
            runYouTubeScriptLate(view, tab, url)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            // Sites like YouTube change page without a normal page load.
            if (url.substringBefore('#') != tab.url.substringBefore('#')) changePage(view, url)
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
        }

        /** The page is on the screen, but large pictures may still be loading. Early enough for a quick sign-in. */
        override fun onPageCommitVisible(view: WebView, url: String) {
            runLoginScript(view, tab, url)
            runCopyScript(view, tab)
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.isRefreshing = false
            runLoginScript(view, tab, url)
            if (!tab.incognito) logins?.onPageFinished(tab.id)
            if (!startsWithPage) {
                view.evaluateJavascript(scripts.text(PageScript.FILE), null)
                if (tab.desktopMode) view.evaluateJavascript(DesktopSite.WIDE_PAGE, null)
                programsFor(tab).filter { it.script.isFor(url) }.forEach { view.evaluateJavascript(it.code, null) }
            }
            runYouTubeScriptLate(view, tab, url)
            tab.title = if (tab.problem == null) view.title.orEmpty() else hostOf(url)
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
            if (!tab.incognito && tab.problem == null && url.startsWith("http")) {
                val entry = HistoryEntry(url = url, title = tab.title.ifEmpty { url })
                scope.launch { dao.addHistory(entry) }
                saveTabs()
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Without this, one heavy page would close the whole app.
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            if (tab.webView !== view) return true
            tab.isRefreshing = false
            // Everything that belonged to the page is gone with it.
            if (tab === current) {
                fullscreenCallback = null
                fullscreenView = null
            }
            tab.player = null
            tab.youTubeScript = null
            tab.widePageScript = null
            tab.copyScript = null
            tab.saverScript = null
            tab.extensionScripts = emptyList()
            tab.find = null
            tab.isEditing = false
            tab.isPlaying = false
            tab.progress = 100
            // Android closing a page that nobody looked at is normal. It simply opens again.
            if (detail.didCrash() && tab === current) {
                val now = SystemClock.elapsedRealtime()
                // The second time in a minute, opening it again would only go round in circles.
                if (tab.crashedAt > 0 && now - tab.crashedAt < 60_000) tab.problem = PageProblem.CRASHED else message = "The page stopped working and was opened again."
                tab.crashedAt = now
            }
            tab.webView = null
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || tab.webView !== view) return
            tab.isRefreshing = false
            val problem = PageProblem.of(error.errorCode, error.description?.toString().orEmpty(), isOnline()) ?: return
            tab.problemUrl = request.url.toString()
            tab.problemAt = SystemClock.elapsedRealtime()
            tab.problem = problem
        }

        /** Such a page still has something to show, but the circle has nothing more to wait for. */
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame && tab.webView === view) tab.isRefreshing = false
        }

        private fun changePage(view: WebView, url: String) {
            readerMode.onAddress(tab, url)
            tab.isPlaying = false
            tab.player = null
            if (hostOf(url) != hostOf(tab.url)) tab.icon = null
            tab.url = if (url == "about:blank") "" else url
            tab.pageHost = TranslateProxy.realHost(url)
            finder.onPageChanged(tab, identityOf(tab))
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
        }
    }

    private inner class ChromeClient(private val tab: BrowserTab) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            if (!developer.pageTools) return super.onConsoleMessage(message)
            val kind = when (message.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> LineKind.ERROR
                ConsoleMessage.MessageLevel.WARNING -> LineKind.WARNING
                else -> LineKind.INFO
            }
            val file = message.sourceId().orEmpty().substringBefore('?').substringAfterLast('/')
            tab.log.add(ConsoleLine(kind, message.message().orEmpty(), if (file.isEmpty()) "" else "$file:${message.lineNumber()}"))
            return true
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
            val url = view.url ?: return
            if (!tab.incognito && tab.problem == null && !title.isNullOrBlank() && title != url && url.startsWith("http")) scope.launch { dao.nameHistory(url, title) }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon != null) thumbnails.setIcon(tab, icon)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullscreenView != null) {
                callback.onCustomViewHidden()
                return
            }
            fullscreenCallback = callback
            fullscreenView = view
        }

        override fun onHideCustomView() {
            fullscreenCallback = null
            fullscreenView = null
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            // Pop-ups the user did not tap for are almost always ads.
            if (!isUserGesture) return false
            // The new window stays hidden until its address has passed the pop-up check.
            val popup = BrowserTab(nextId++, tab.incognito, "")
            popup.desktopMode = tab.desktopMode
            popup.opener = tab
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = webViewFor(popup)
            resultMsg.sendToTarget()
            mainThread.postDelayed({ if (popup.opener != null) dropPopup(popup) }, 10_000)
            return true
        }

        override fun onCloseWindow(window: WebView) {
            tabs.firstOrNull { it.webView === window }?.let { close(it, canUndo = false) }
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = openFilePicker?.invoke(fileChooserParams.createIntent(), filePathCallback) ?: false

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }
    }

    // endregion

    private companion object {
        const val MIN_RESUME_SECONDS = 120.0
        const val TRANSLATE_TO = "bn"
        const val LONGEST_REFRESH = 12_000L
    }
}
