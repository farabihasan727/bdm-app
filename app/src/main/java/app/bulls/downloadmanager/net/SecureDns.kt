package app.bulls.downloadmanager.net

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.util.DeviceState
import app.bulls.downloadmanager.util.ErrorLog
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Switches the whole app to the chosen DNS and back, without a restart. */
class SecureDns(private val settings: SettingsStore, private val device: DeviceState, private val scope: CoroutineScope) {
    val resolver = DoHResolver()

    @Volatile
    private var proxy: LocalDohProxyServer? = null

    @Volatile
    private var stronger = false
    private val ready = CompletableDeferred<Unit>()
    private val systemProxies: ProxySelector? = ProxySelector.getDefault()

    /** For the app's player, small pictures and the yt-dlp updater, which cannot be given another DNS directly. */
    private val everything = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = throughProxy(uri) ?: systemProxies?.select(uri) ?: listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, address: SocketAddress?, problem: IOException?) = Unit
    }

    /**
     * For the downloader. It uses [resolver] itself and connects straight to the server, which is the fastest way. Only
     * the stronger mode needs the proxy.
     */
    val downloads = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = (if (stronger) throughProxy(uri) else null) ?: listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, address: SocketAddress?, problem: IOException?) = Unit
    }

    /** False when this phone's WebView is too old. Downloads still use the chosen DNS then. */
    val worksInBrowser: Boolean by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) }
    val isReady: Boolean get() = ready.isCompleted

    /** For yt-dlp. Null while DoH is off. */
    fun proxyUrl(): String? = proxy?.let { "http://127.0.0.1:${it.port}" }

    fun start() {
        ProxySelector.setDefault(everything)
        scope.launch {
            settings.flow.map { it.doh }.distinctUntilChanged().collect {
                try {
                    apply(it)
                } catch (e: IOException) {
                    ErrorLog.add("Secure DNS", e)
                } finally {
                    ready.complete(Unit)
                }
            }
        }
        scope.launch {
            device.network.drop(1).collect {
                resolver.forgetAnswers()
                // Android puts its own rules back when the network changes.
                ProxySelector.setDefault(everything)
            }
        }
    }

    /** The first page waits for this, so it is not looked up with the wrong DNS. */
    suspend fun awaitReady() {
        withTimeoutOrNull(2_000) { ready.await() }
    }

    private suspend fun apply(config: DoHConfig) {
        resolver.use(config)
        stronger = config.isOn && config.stronger
        val running = proxy
        if (config.isOn && running == null) {
            val started = withContext(Dispatchers.IO) { LocalDohProxyServer(resolver) { stronger }.also { it.start() } }
            proxy = started
            setBrowserProxy(started.port)
        } else if (!config.isOn && running != null) {
            proxy = null
            setBrowserProxy(null)
            running.close()
        }
    }

    /** Pages, video requests and web sockets all follow this. The ad blocker sees the same requests as before. */
    private suspend fun setBrowserProxy(port: Int?) = withContext(Dispatchers.Main) {
        if (!worksInBrowser) return@withContext
        val done = CompletableDeferred<Unit>()
        val finished = Runnable { done.complete(Unit) }
        val now = { task: Runnable -> task.run() }
        if (port == null) {
            ProxyController.getInstance().clearProxyOverride(now, finished)
        } else {
            // If the proxy ever fails, pages load the normal way instead of not at all.
            val rules = ProxyConfig.Builder().addProxyRule("http://127.0.0.1:$port").addDirect().build()
            ProxyController.getInstance().setProxyOverride(rules, now, finished)
        }
        withTimeoutOrNull(1_500) { done.await() }
        Unit
    }

    private fun throughProxy(uri: URI?): List<Proxy>? {
        val port = proxy?.port ?: return null
        if (uri?.scheme != "http" && uri?.scheme != "https") return null
        if (uri.host == "127.0.0.1" || uri.host == "localhost") return null
        return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)), Proxy.NO_PROXY)
    }
}
