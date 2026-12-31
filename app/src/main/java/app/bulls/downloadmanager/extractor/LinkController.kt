package app.bulls.downloadmanager.extractor

import app.bulls.downloadmanager.browser.MediaDetector
import app.bulls.downloadmanager.browser.MediaKind
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.download.FileInfo
import app.bulls.downloadmanager.download.HttpSource
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.FileNames
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class LinkState(
    val url: String = "",
    val loading: Boolean = false,
    val useSignIn: Boolean = false,
    /** True when the link came from an incognito tab. */
    val isPrivate: Boolean = false,
    val cookies: String? = null,
    val userAgent: String? = null,
    val items: List<MediaInfo> = emptyList(),
    val error: String? = null,
    /** Set when the link was a plain file. The app then asks how to save it. */
    val file: DownloadRequest? = null,
)

/** State of the Link Downloader tab. It outlives the screen, so switching tabs does not lose a result. */
class LinkController(private val ytDlp: YtDlp, private val probe: suspend (HttpSource) -> FileInfo, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = mutable
    private var job: Job? = null

    fun setUrl(url: String) = mutable.update { it.copy(url = url, error = null, isPrivate = false) }
    fun setUseSignIn(value: Boolean) = mutable.update { it.copy(useSignIn = value) }
    fun showError(message: String) = mutable.update { it.copy(error = message, loading = false) }

    fun fileTaken() = mutable.update { it.copy(file = null) }

    fun stop() {
        job?.cancel()
        mutable.update { it.copy(loading = false) }
    }

    fun fetch(url: String, cookies: String?, userAgent: String?, isPrivate: Boolean = false) {
        val previous = job
        previous?.cancel()
        mutable.update {
            it.copy(url = url, loading = true, error = null, items = emptyList(), file = null, cookies = cookies, userAgent = userAgent, isPrivate = isPrivate)
        }
        job = scope.launch {
            previous?.join()
            try {
                val file = directFile(url, cookies, userAgent, isPrivate)
                if (file != null) {
                    mutable.update { it.copy(loading = false, file = DownloadRequest(file)) }
                    return@launch
                }
                val items = ytDlp.fetch(url, cookies, userAgent, "link")
                mutable.update { it.copy(loading = false, items = items) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLog.add("Reading $url", e, isPrivate)
                mutable.update { it.copy(loading = false, error = friendlyError(e.message)) }
            }
        }
    }

    /** Asks the server what a link is. Pages, streams and social sites are for yt-dlp, so the answer for them is null. */
    private suspend fun directFile(url: String, cookies: String?, userAgent: String?, isPrivate: Boolean): DownloadTask? {
        if (MediaDetector.isLinkSite(url) || MediaDetector.kindOf(url) == MediaKind.STREAM) return null
        val headers = buildMap {
            userAgent?.let { put("User-Agent", it) }
            cookies?.let { put("Cookie", it) }
        }
        val info = try {
            withTimeoutOrNull(15_000) { probe(HttpSource(url, headers)) } ?: return null
        } catch (_: IOException) {
            return null // yt-dlp may still know a way.
        } catch (_: IllegalArgumentException) {
            return null
        }
        val mime = info.mimeType ?: return null
        if (mime.startsWith("text/html") || NOT_A_FILE.any { it in mime }) return null
        val name = FileNames.withExtension(info.fileName ?: FileNames.fromUrl(url), mime)
        return DownloadTask(
            url = url, title = name, fileName = name, engine = EngineKind.HTTP, totalBytes = info.totalBytes, mimeType = mime,
            userAgent = userAgent, cookies = cookies, isPrivate = isPrivate,
        )
    }

    private companion object {
        val NOT_A_FILE = listOf("mpegurl", "dash+xml", "xhtml", "application/json")
    }
}
