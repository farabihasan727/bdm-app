package app.bulls.downloadmanager.browser

import android.content.Context
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.util.hostOf
import java.io.File
import java.io.IOException
import app.bulls.downloadmanager.util.SoonReady
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Loads the filter lists and answers "is this an ad?" for every request a page makes. */
class AdBlocker(
    private val context: Context,
    private val http: OkHttpClient,
    private val settings: SettingsStore,
    val youTube: YouTubeAdBlockScriptManager,
    private val sites: SiteControls,
    private val scope: CoroutineScope,
) {
    private val filter = SoonReady(FilterEngine(emptySequence()))

    @Volatile
    private var config = AppSettings()

    /** The script for YouTube pages, or null while the ad blocker is off. [mayChangeYouTube] says whether a tab gets it. */
    val youTubeScript: Flow<YouTubeScript?> = combine(settings.flow, youTube.script) { current, script -> script.takeIf { current.adBlock } }.distinctUntilChanged()

    fun mayChangeYouTube(isIncognito: Boolean): Boolean = YOUTUBE_NAMES.all { sites.of(isIncognito).blocksAds(it) }
    val ruleCount = MutableStateFlow(0)
    private val folder = File(context.filesDir, "filters")

    fun start() {
        scope.launch { settings.flow.collect { config = it } }
        scope.launch {
            loadEngine()
            val last = settings.flow.first().lastFilterUpdate
            if (System.currentTimeMillis() - last > 4 * 24 * 60 * 60 * 1000L) {
                try {
                    update()
                } catch (_: IOException) {
                    // Offline. The built-in list keeps working and the next start tries again.
                }
                try {
                    youTube.updateFromGitHub()
                } catch (_: IOException) {
                    // The script on the phone stays in use.
                }
            }
        }
    }

    private fun isOffFor(pageHost: String, isIncognito: Boolean) = !config.adBlock || !sites.of(isIncognito).blocksAds(pageHost)

    fun blocksPopups(pageHost: String, isIncognito: Boolean): Boolean = config.blockPopups && !sites.of(isIncognito).isCompatible(pageHost)

    /** True when a whole page belongs to an ad network. */
    fun isAdPage(address: String, pageHost: String, isIncognito: Boolean): Boolean {
        if (isOffFor(pageHost, isIncognito)) return false
        val url = TranslateProxy.original(address)
        val host = hostOf(url)
        return host.isNotEmpty() && filter.now.shouldBlock(url, host, pageHost, ResourceType.SUBDOCUMENT)
    }

    /**
     * [pageHost] is the real site, also while Google Translate shows it. Not for the main thread: the first page after the
     * start of the app waits here until the filter is read, or its ads would slip through.
     */
    fun shouldBlock(address: String, pageHost: String, accept: String?, isIncognito: Boolean = false): Boolean {
        if (isOffFor(pageHost, isIncognito)) return false
        val url = TranslateProxy.original(address)
        val host = hostOf(url)
        if (host.isEmpty()) return false
        when (YouTubeNetworkRules.check(url, pageHost)) {
            YouTubeVerdict.ALLOW -> return false
            YouTubeVerdict.BLOCK -> return true
            YouTubeVerdict.NOT_YOUTUBE -> Unit
        }
        return filter.await(START_MILLISECONDS).shouldBlock(url, host, pageHost, FilterEngine.guessType(url, accept))
    }

    suspend fun update() {
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            LISTS.forEach { (name, url) ->
                http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("The filter list server answered with error ${response.code}.")
                    val temporary = File(folder, "$name.tmp")
                    temporary.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    if (temporary.length() < 10_000) throw IOException("The filter list was incomplete.")
                    val target = File(folder, name)
                    target.delete()
                    temporary.renameTo(target)
                }
            }
        }
        settings.setLastFilterUpdate(System.currentTimeMillis())
        loadEngine()
    }

    private suspend fun loadEngine() = withContext(Dispatchers.Default) {
        val saved = folder.listFiles().orEmpty().filter { it.extension == "txt" }
        val lines = sequence {
            BUILT_IN.forEach { yield("||$it^") }
            for (file in saved) file.bufferedReader().use { reader -> yieldAll(reader.lineSequence()) }
        }
        filter.set(FilterEngine(lines).also { ruleCount.value = it.ruleCount })
    }

    private companion object {
        const val START_MILLISECONDS = 2_500L
        val YOUTUBE_NAMES = setOf("youtube.com", "m.youtube.com")

        val LISTS = mapOf(
            "easylist.txt" to "https://easylist.to/easylist/easylist.txt",
            "easyprivacy.txt" to "https://easylist.to/easylist/easyprivacy.txt",
        )

        /** Works from the first launch, before EasyList has been downloaded. */
        val BUILT_IN = listOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
            "googletagservices.com", "adservice.google.com", "adnxs.com", "adsrvr.org", "criteo.com", "criteo.net",
            "taboola.com", "outbrain.com", "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com",
            "smartadserver.com", "amazon-adsystem.com", "advertising.com", "moatads.com", "scorecardresearch.com",
            "quantserve.com", "popads.net", "popcash.net", "propellerads.com", "adsterra.com", "exoclick.com",
            "juicyads.com", "mgid.com", "revcontent.com", "zedo.com", "hotjar.com", "mixpanel.com", "adcolony.com",
            "applovin.com", "unityads.unity3d.com", "inmobi.com", "media.net", "teads.tv", "sharethrough.com",
            "33across.com", "bidswitch.net", "onclickads.net", "adform.net", "yieldmo.com", "gumgum.com",
        )
    }
}
