package app.bulls.downloadmanager.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.Segment
import app.bulls.downloadmanager.util.formatBytes
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a fresh link turned out to be. [task] is the old download with the new link in it. */
sealed interface LinkCheck {
    /** The same file. The download goes on where it stopped. */
    data class CanContinue(val task: DownloadTask) : LinkCheck

    /** It works, but the part that is already here cannot be used. The user decides. */
    data class MustRestart(val task: DownloadTask, val reason: String) : LinkCheck
    data class Refused(val reason: String) : LinkCheck
}

/** Proves that a link leads to the same file before a single byte is added to it. */
class LinkVerifier(private val segments: SegmentStore, private val http: HttpEngine, private val hls: HlsEngine) {

    /** [folder] holds the unfinished file of [old]. [fresh] carries the new link and what belongs to it. */
    suspend fun check(old: DownloadTask, fresh: DownloadTask, folder: File): LinkCheck = try {
        val task = old.copy(
            url = fresh.url, engine = fresh.engine, formatSpec = fresh.formatSpec, container = fresh.container,
            userAgent = fresh.userAgent, cookies = fresh.cookies, sourcePage = fresh.sourcePage, pageUrl = fresh.pageUrl ?: old.pageUrl,
        )
        when {
            old.engine != fresh.engine -> LinkCheck.MustRestart(task, "The new link is another kind of video.")
            old.engine == EngineKind.HLS -> checkStream(task, folder)
            else -> checkFile(task, folder)
        }
    } catch (e: IOException) {
        LinkCheck.Refused(e.message ?: "The link could not be opened.")
    } catch (_: IllegalArgumentException) {
        LinkCheck.Refused("This is not a valid link.")
    }

    private suspend fun checkFile(task: DownloadTask, folder: File): LinkCheck {
        val source = task.toSource()
        val info = http.probe(source)
        if (info.mimeType == "text/html" && !task.fileName.endsWith(".html", ignoreCase = true)) {
            return LinkCheck.Refused("This link opens a web page, not the file. Copy the link of the file itself.")
        }
        val fresh = task.copy(validator = info.validator)
        val saved = segments.load(task.id)
        val file = File(folder, "data")
        val done = saved.sumOf { it.doneBytes }
        if (done == 0L || !file.exists()) return LinkCheck.CanContinue(fresh)
        val total = saved.last().endByte + 1
        return when {
            total <= 0 -> LinkCheck.MustRestart(fresh, "The size of the old file is not known, so the two cannot be compared.")
            !info.acceptsRanges -> LinkCheck.MustRestart(fresh, "The new link does not support resuming.")
            info.totalBytes != total ->
                LinkCheck.MustRestart(fresh, "The new file has a different size: ${formatBytes(info.totalBytes)} instead of ${formatBytes(total)}.")
            !sameBytes(source, saved, file) -> LinkCheck.MustRestart(fresh, "The new link leads to a different file.")
            else -> LinkCheck.CanContinue(fresh)
        }
    }

    /** The size alone proves little. The last bytes received are fetched again and compared with the ones on the phone. */
    private suspend fun sameBytes(source: HttpSource, saved: List<Segment>, file: File): Boolean {
        val part = saved.maxBy { it.doneBytes }
        val count = part.doneBytes.coerceAtMost(SAMPLE).toInt()
        val from = part.startByte + part.doneBytes - count
        val remote = http.readRange(source, from, count) ?: return false
        val local = withContext(Dispatchers.IO) {
            RandomAccessFile(file, "r").use {
                it.seek(from)
                ByteArray(count).also(it::readFully)
            }
        }
        return remote.contentEquals(local)
    }

    private suspend fun checkStream(task: DownloadTask, folder: File): LinkCheck {
        val source = task.toSource()
        val text = hls.readText(source, task.url)
        if (!text.contains("#EXTM3U")) return LinkCheck.Refused("This link is not a video stream.")
        if (withContext(Dispatchers.IO) { !File(folder, "video").exists() }) return LinkCheck.CanContinue(task)
        val same = hls.findSame(source, task.formatSpec.ifEmpty { null }, folder)
            ?: return LinkCheck.MustRestart(task, "The new link leads to another video or quality.")
        return LinkCheck.CanContinue(task.copy(url = same.url, formatSpec = same.audioUrl.orEmpty()))
    }

    private companion object {
        const val SAMPLE = 64L * 1024
    }
}

/** Follows one "Refresh link" from the question to the running download. Its state is shown by the screens. */
class ExpiredLinkRefreshManager(private val verifier: LinkVerifier, private val downloads: DownloadManager, private val scope: CoroutineScope) {
    /** The download whose dialog is open. */
    var asking by mutableStateOf<DownloadTask?>(null)

    /** The download that waits for a video the user plays in the browser. */
    var waiting by mutableStateOf<DownloadTask?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var refusal by mutableStateOf<String?>(null)
    var restart by mutableStateOf<LinkCheck.MustRestart?>(null)

    /** Goes up each time a download continues, so the app can show the Downloads tab. */
    var continued by mutableStateOf(0)
        private set
    private var job: Job? = null

    fun waitFor(task: DownloadTask) {
        close()
        waiting = task
    }

    fun submit(old: DownloadTask, fresh: DownloadTask) {
        if (checking) return
        checking = true
        refusal = null
        job = scope.launch {
            try {
                when (val result = verifier.check(old, fresh, downloads.folderOf(old.id))) {
                    is LinkCheck.CanContinue -> goOn(result.task, fromStart = false)
                    is LinkCheck.MustRestart -> restart = result
                    is LinkCheck.Refused -> refusal = result.reason
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                checking = false
            }
        }
    }

    fun restartFromZero() = restart?.let { goOn(it.task, fromStart = true) }

    private fun goOn(task: DownloadTask, fromStart: Boolean) {
        downloads.useFreshLink(task, fromStart)
        asking = null
        waiting = null
        restart = null
        refusal = null
        continued++
    }

    /** Stops everything. The download stays as it was. */
    fun close() {
        job?.cancel()
        checking = false
        asking = null
        waiting = null
        restart = null
        refusal = null
    }
}
