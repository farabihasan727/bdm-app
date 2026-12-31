package app.bulls.downloadmanager.download

import app.bulls.downloadmanager.data.Segment
import app.bulls.downloadmanager.util.FileNames
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Where segment progress is kept, so a paused download continues after a restart. */
interface SegmentStore {
    suspend fun load(taskId: Long): List<Segment>
    suspend fun replace(taskId: Long, segments: List<Segment>)
    suspend fun save(segments: List<Segment>)
}

class HttpSource(val url: String, val headers: Map<String, String>)

data class FileInfo(
    val totalBytes: Long,
    val acceptsRanges: Boolean,
    val validator: String?,
    val mimeType: String?,
    val fileName: String?,
)

class HttpStatusException(val code: Int) : IOException(
    when (code) {
        401, 403 -> "The site refused this file (error $code). Open the page again and retry."
        404, 410 -> "The file is no longer there (error $code)."
        else -> "The server answered with error $code."
    },
) {
    val canRetry: Boolean get() = code == 408 || code == 429 || code >= 500
}

object SegmentPlanner {
    private const val MIN_SEGMENT = 1024L * 1024
    private const val PIECE = 4 * MIN_SEGMENT
    private const val PIECES_EACH = 4

    /**
     * A large file is cut into more pieces than there are connections. A fast connection then takes the next piece when it
     * is done, so nobody waits at the end for the slowest one.
     */
    fun plan(taskId: Long, info: FileInfo, threads: Int): List<Segment> {
        val total = info.totalBytes
        if (!info.acceptsRanges || total <= 0) return listOf(Segment(taskId, 0, 0, if (total > 0) total - 1 else -1))
        val connections = (total / MIN_SEGMENT).coerceIn(1, threads.toLong())
        val count = (if (connections == 1L) 1 else (total / PIECE).coerceIn(connections, connections * PIECES_EACH)).toInt()
        val size = total / count
        return List(count) { i ->
            Segment(taskId, i, i * size, if (i == count - 1) total - 1 else (i + 1) * size - 1)
        }
    }
}

/** Downloads one direct file with several connections. Cancelling the coroutine pauses it. */
class HttpEngine(
    private val client: OkHttpClient,
    private val store: SegmentStore,
    private val reportEvery: () -> Long = { 700 },
) {

    suspend fun probe(source: HttpSource): FileInfo = withContext(Dispatchers.IO) {
        // Some servers dislike a one-byte request, so an open-ended one is tried before giving up.
        try {
            probe(source, "bytes=0-0")
        } catch (e: HttpStatusException) {
            if (e.code == 404 || e.code == 410) throw e
            probe(source, "bytes=0-")
        }
    }

    private fun probe(source: HttpSource, range: String): FileInfo {
        val call = client.newCall(request(source, range))
        return call.execute().use { response ->
            if (response.code != 206 && response.code != 200) throw HttpStatusException(response.code)
            val ranged = response.code == 206
            val total = if (ranged) {
                response.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
            } else {
                response.header("Content-Length")?.toLongOrNull() ?: -1L
            }
            val info = FileInfo(
                totalBytes = total,
                acceptsRanges = ranged && total > 0,
                validator = response.header("ETag") ?: response.header("Last-Modified"),
                mimeType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(),
                fileName = FileNames.fromContentDisposition(response.header("Content-Disposition")),
            )
            call.cancel() // The body is not needed here.
            info
        }
    }

    /** Reads a few bytes from the middle of a file. Null when the server ignores the range or sends something else. */
    suspend fun readRange(source: HttpSource, from: Long, count: Int): ByteArray? = withContext(Dispatchers.IO) {
        client.newCall(request(source, "bytes=$from-${from + count - 1}")).execute().use { response ->
            if (response.code != 206) return@use null
            if (response.header("Content-Range")?.contains("bytes $from-") != true) return@use null
            response.peekBody(count.toLong()).bytes().takeIf { it.size == count }
        }
    }

    suspend fun download(
        taskId: Long,
        source: HttpSource,
        target: File,
        threads: Int,
        previousValidator: String?,
        onInfo: suspend (FileInfo) -> Unit,
        onProgress: suspend (done: Long, total: Long) -> Unit,
    ) {
        val info = probe(source)
        val segments = prepare(taskId, info, target, threads, previousValidator)
        onInfo(info)
        val done = segments.map { AtomicLong(it.doneBytes) }
        val calls = CallGroup()
        val gate = ConnectionGate(threads)

        val written = LongArray(segments.size) { segments[it].doneBytes }

        // Only the pieces that moved since the last time.
        suspend fun saveProgress() {
            val now = LongArray(segments.size) { done[it].get() }
            val moved = segments.indices.filter { now[it] != written[it] }
            if (moved.isEmpty()) return
            store.save(moved.map { segments[it].copy(doneBytes = now[it]) })
            moved.forEach { written[it] = now[it] }
        }

        try {
            coroutineScope {
                val closer = calls.closeOnCancel(this)
                val reporter = launch {
                    while (true) {
                        delay(reportEvery())
                        saveProgress()
                        onProgress(done.sumOf { it.get() }, info.totalBytes)
                    }
                }
                val next = AtomicInteger()
                List(minOf(threads.coerceAtLeast(1), segments.size)) {
                    async(Dispatchers.IO) {
                        while (true) {
                            val i = next.getAndIncrement()
                            if (i >= segments.size) break
                            fetch(source, segments[i], done[i], target, info.acceptsRanges, calls, gate)
                        }
                    }
                }.awaitAll()
                reporter.cancel()
                closer.cancel()
            }
        } finally {
            withContext(NonCancellable) { saveProgress() }
        }
        val size = done.sumOf { it.get() }
        if (info.totalBytes > 0 && size != info.totalBytes) throw IOException("The download ended early. Tap retry.")
        onProgress(size, size)
    }

    private suspend fun prepare(
        taskId: Long,
        info: FileInfo,
        target: File,
        threads: Int,
        previousValidator: String?,
    ): List<Segment> = withContext(Dispatchers.IO) {
        val saved = store.load(taskId)
        val sameFile = saved.isNotEmpty() && target.exists() && info.acceptsRanges &&
            saved.last().endByte + 1 == info.totalBytes && previousValidator == info.validator
        if (sameFile) return@withContext saved

        val planned = SegmentPlanner.plan(taskId, info, threads)
        target.parentFile?.mkdirs()
        target.delete()
        val folder = target.parentFile
        if (info.totalBytes > 0 && folder != null && folder.usableSpace < info.totalBytes) {
            throw IOException("Not enough free space on this phone.")
        }
        RandomAccessFile(target, "rw").use { if (info.totalBytes > 0) it.setLength(info.totalBytes) }
        store.replace(taskId, planned)
        planned
    }

    private suspend fun fetch(
        source: HttpSource,
        segment: Segment,
        done: AtomicLong,
        target: File,
        ranged: Boolean,
        calls: CallGroup,
        gate: ConnectionGate,
    ) {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val before = done.get()
            gate.enter()
            try {
                transfer(source, segment, done, target, ranged, calls)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (e is HttpStatusException) {
                    // The first request worked, so a refusal now means too many connections. Continue with one.
                    val tooMany = !gate.isSingle && e.code != 404 && e.code != 410
                    if (tooMany) gate.useSingle() else if (!e.canRetry && failures >= 2) throw e
                    if (e.code == 404 || e.code == 410) throw e
                }
                if (done.get() > before) failures = 0
                failures++
                if (failures > MAX_FAILURES) throw e
                if (!ranged) done.set(0)
            } finally {
                gate.leave()
            }
            delay((500L shl failures).coerceAtMost(15_000L))
        }
    }

    private suspend fun transfer(
        source: HttpSource,
        segment: Segment,
        done: AtomicLong,
        target: File,
        ranged: Boolean,
        calls: CallGroup,
    ) {
        val from = segment.startByte + done.get()
        if (segment.endByte >= 0 && from > segment.endByte) return
        val call = client.newCall(request(source, if (ranged) "bytes=$from-${segment.endByte}" else null))
        calls.add(call)
        try {
            call.execute().use { response ->
                if (ranged && response.code != 206) throw HttpStatusException(if (response.code == 200) 503 else response.code)
                if (!ranged && response.code != 200 && response.code != 206) throw HttpStatusException(response.code)
                val input = response.body.byteStream()
                RandomAccessFile(target, "rw").use { file ->
                    file.seek(from)
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val left = if (segment.endByte >= 0) segment.endByte - segment.startByte + 1 - done.get() else Long.MAX_VALUE
                        if (left <= 0) break
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                        if (read < 0) break
                        file.write(buffer, 0, read)
                        done.addAndGet(read.toLong())
                    }
                }
            }
        } finally {
            calls.remove(call)
        }
        if (segment.endByte >= 0 && done.get() < segment.endByte - segment.startByte + 1) {
            throw IOException("The connection closed early.")
        }
    }

    private fun request(source: HttpSource, range: String?): Request {
        val builder = Request.Builder().url(source.url).header("Accept", "*/*").header("Accept-Encoding", "identity")
        source.headers.forEach { (name, value) -> builder.header(name, value) }
        if (range != null) builder.header("Range", range)
        return builder.build()
    }

    private companion object {
        const val MAX_FAILURES = 6
    }
}
