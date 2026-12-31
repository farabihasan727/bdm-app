package app.bulls.downloadmanager.download

import app.bulls.downloadmanager.extractor.SubtitleLanguage
import app.bulls.downloadmanager.extractor.SubtitleTrack
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One quality inside a stream. [audioUrl] is set when the sound is a separate playlist. */
data class StreamVariant(val url: String, val quality: Int, val bandwidth: Long, val audioUrl: String? = null)

/** One file a stream is made of. A negative [length] means the whole address. */
data class HlsPart(val url: String, val fileName: String, val start: Long = 0, val length: Long = -1)

/** A playlist rewritten to point at files on the phone, plus the list of files to fetch. */
class HlsPlaylist(val parts: List<HlsPart>, val localText: String)

object HlsParser {
    private val keptTags = listOf(
        "#EXTM3U", "#EXTINF", "#EXT-X-VERSION", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE",
        "#EXT-X-DISCONTINUITY", "#EXT-X-PLAYLIST-TYPE", "#EXT-X-ENDLIST",
    )

    fun isMaster(text: String) = text.contains("#EXT-X-STREAM-INF")

    fun isLive(text: String) = !isMaster(text) && !text.contains("#EXT-X-ENDLIST")

    fun isProtected(text: String): Boolean = text.contains("METHOD=SAMPLE-AES") || text.contains("com.widevine") ||
        text.contains("com.apple.streamingkeydelivery") || text.contains("com.microsoft.playready")

    fun durationSeconds(text: String): Long =
        Regex("#EXTINF:([\\d.]+)").findAll(text).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }.toLong()

    /** Lists the qualities in a master playlist, best first. Empty when the file is a single stream. */
    fun variants(text: String, url: String): List<StreamVariant> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val audio = HashMap<String, String>()
        for (line in lines.filter { it.startsWith("#EXT-X-MEDIA:") && it.contains("TYPE=AUDIO") }) {
            val group = attribute(line, "GROUP-ID") ?: continue
            val address = attribute(line, "URI") ?: continue
            if (group !in audio || line.contains("DEFAULT=YES")) audio[group] = resolve(url, address)
        }
        val result = mutableListOf<StreamVariant>()
        lines.forEachIndexed { index, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF")) return@forEachIndexed
            val next = lines.drop(index + 1).firstOrNull { !it.startsWith("#") } ?: return@forEachIndexed
            val size = Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)
            val quality = size?.let { minOf(it.groupValues[1].toInt(), it.groupValues[2].toInt()) } ?: 0
            val bandwidth = Regex("(?<!AVERAGE-)BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: 0L
            result += StreamVariant(resolve(url, next), quality, bandwidth, attribute(line, "AUDIO")?.let { audio[it] })
        }
        return result.sortedWith(compareByDescending<StreamVariant> { it.quality }.thenByDescending { it.bandwidth })
            .distinctBy { it.quality to if (it.quality == 0) it.bandwidth else 0L }
    }

    /** The subtitle languages a master playlist offers. */
    fun subtitles(text: String, url: String): List<SubtitleTrack> =
        text.lines().map { it.trim() }.filter { it.startsWith("#EXT-X-MEDIA:") && it.contains("TYPE=SUBTITLES") }.mapNotNull { line ->
            val address = attribute(line, "URI") ?: return@mapNotNull null
            val code = attribute(line, "LANGUAGE").orEmpty()
            SubtitleTrack(code, attribute(line, "NAME")?.ifBlank { null } ?: SubtitleLanguage.nameOf(code), url = resolve(url, address), referer = null)
        }.distinctBy { it.url }

    /** True for a playlist whose pieces are subtitles, not pictures. */
    fun isSubtitleList(text: String): Boolean =
        text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?.substringBefore('?')?.substringAfterLast('.')?.lowercase() in setOf("vtt", "webvtt", "srt")

    fun parse(text: String, url: String): HlsPlaylist {
        if (!text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")) throw IOException("The site did not send a video stream. Play the video again and retry.")
        if (isProtected(text)) throw IOException("This video is DRM-protected and cannot be downloaded.")
        if (isLive(text)) throw IOException("Live streams cannot be downloaded until they end.")
        val parts = mutableListOf<HlsPart>()
        val local = StringBuilder()
        val fragmented = text.contains("#EXT-X-MAP")
        var segment = 0
        var extras = 0
        var range: Pair<Long, Long>? = null // start, length
        val rangeEnds = HashMap<String, Long>()

        fun readRange(value: String, address: String): Pair<Long, Long> {
            val length = value.substringBefore('@').trim().toLong()
            val start = value.substringAfter('@', "").trim().toLongOrNull() ?: rangeEnds[address] ?: 0L
            rangeEnds[address] = start + length
            return start to length
        }

        var pendingRange: String? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-KEY") -> {
                    val method = Regex("METHOD=([\\w-]+)").find(line)?.groupValues?.get(1)
                    if (method == "NONE") {
                        local.append("#EXT-X-KEY:METHOD=NONE\n")
                    } else {
                        val address = attribute(line, "URI") ?: throw IOException("The stream has no key.")
                        val name = "key${extras++}.bin"
                        parts += HlsPart(resolve(url, address), name)
                        val iv = Regex("IV=(0[xX][0-9a-fA-F]+)").find(line)?.let { ",IV=${it.groupValues[1]}" }.orEmpty()
                        local.append("#EXT-X-KEY:METHOD=AES-128,URI=\"$name\"$iv\n")
                    }
                }
                line.startsWith("#EXT-X-MAP") -> {
                    val address = resolve(url, attribute(line, "URI") ?: throw IOException("The stream has no header."))
                    val name = "init${extras++}.mp4"
                    val bytes = attribute(line, "BYTERANGE")?.let { readRange(it, address) }
                    parts += HlsPart(address, name, bytes?.first ?: 0, bytes?.second ?: -1)
                    local.append("#EXT-X-MAP:URI=\"$name\"\n")
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> pendingRange = line.substringAfter(':')
                line.startsWith("#") -> if (keptTags.any { line.startsWith(it) }) local.append(line).append('\n')
                else -> {
                    val address = resolve(url, line)
                    range = pendingRange?.let { readRange(it, address) }
                    pendingRange = null
                    val name = "seg%05d.%s".format(java.util.Locale.US, segment++, if (fragmented) "m4s" else "ts")
                    parts += HlsPart(address, name, range?.first ?: 0, range?.second ?: -1)
                    local.append(name).append('\n')
                }
            }
        }
        if (segment == 0) throw IOException("The stream is empty.")
        return HlsPlaylist(parts, local.toString())
    }

    private fun attribute(line: String, name: String): String? =
        Regex("(?:^|[:,])$name=\"([^\"]*)\"").find(line)?.groupValues?.get(1)

    fun resolve(base: String, path: String): String = try {
        URI(base).resolve(path).toString()
    } catch (_: Exception) {
        when {
            path.startsWith("http") -> path
            path.startsWith("//") -> base.substringBefore("//") + path
            path.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + path
            else -> base.substringBefore('?').substringBeforeLast('/') + "/" + path
        }
    }
}

/** Downloads a stream piece by piece with the page's own headers, then joins the pieces into one MP4. */
class HlsEngine(
    private val client: OkHttpClient,
    private val reportEvery: () -> Long = { 700 },
    private val ffmpeg: suspend (List<String>) -> Unit,
) {

    suspend fun download(
        source: HttpSource,
        audioUrl: String?,
        folder: File,
        threads: Int,
        onProgress: suspend (done: Long, total: Long) -> Unit,
        onJoining: suspend () -> Unit,
    ): File {
        val tracks = mutableListOf<Pair<File, HlsPlaylist>>()
        tracks += File(folder, "video") to load(source, source.url)
        if (audioUrl != null) tracks += File(folder, "audio") to load(source, audioUrl)
        val jobs = tracks.flatMap { (target, playlist) -> playlist.parts.map { File(target, it.fileName) to it } }
        withContext(Dispatchers.IO) { tracks.forEach { (target, playlist) -> prepare(target, playlist) } }
        fetchAll(source, jobs, threads, onProgress)

        onJoining()
        val inputs = withContext(Dispatchers.IO) {
            tracks.flatMap { (target, playlist) ->
                val list = File(target, "index.m3u8").apply { writeText(playlist.localText) }
                listOf("-allowed_extensions", "ALL", "-protocol_whitelist", "file,crypto,data", "-i", list.absolutePath)
            }
        }
        val output = File(folder, "joined.mp4")
        val maps = if (audioUrl != null) listOf("-map", "0:v:0", "-map", "1:a:0") else listOf("-map", "0:v:0?", "-map", "0:a:0?")
        ffmpeg(listOf("-y", "-loglevel", "error") + inputs + maps + listOf("-c", "copy", "-movflags", "+faststart", output.absolutePath))
        if (output.length() == 0L) throw IOException("The pieces could not be joined into a video.")
        return output
    }

    /** Pieces from an earlier try are kept only when the stream is still cut in the same way. */
    private fun prepare(target: File, playlist: HlsPlaylist) {
        val plan = File(target, PLAN)
        if (plan.exists() && plan.readText() != playlist.localText) target.deleteRecursively()
        target.mkdirs()
        plan.writeText(playlist.localText)
    }

    /**
     * Looks for the stream that the pieces in [folder] came from behind a fresh link. Returns null when it is another
     * video, another quality, or cut differently.
     */
    suspend fun findSame(source: HttpSource, audioUrl: String?, folder: File): StreamVariant? {
        val videoPlan = withContext(Dispatchers.IO) { File(folder, "video/$PLAN").takeIf { it.exists() }?.readText() } ?: return null
        val hasAudio = File(folder, "audio/$PLAN").exists()
        val text = readText(source, source.url)
        val candidates = if (HlsParser.isMaster(text)) HlsParser.variants(text, source.url) else listOf(StreamVariant(source.url, 0, 0, audioUrl))
        return candidates.firstOrNull { variant ->
            if (hasAudio != (variant.audioUrl != null)) return@firstOrNull false
            val playlist = try {
                HlsParser.parse(if (variant.url == source.url) text else readText(source, variant.url), variant.url)
            } catch (_: IOException) {
                return@firstOrNull false
            }
            playlist.localText == videoPlan && samePiece(source, playlist, File(folder, "video"))
        }
    }

    /** Two videos can be cut alike, so one piece is fetched again and compared. */
    private suspend fun samePiece(source: HttpSource, playlist: HlsPlaylist, folder: File): Boolean = withContext(Dispatchers.IO) {
        val part = playlist.parts.filter { it.fileName.startsWith("seg") && File(folder, it.fileName).exists() }
            .minByOrNull { File(folder, it.fileName).length() } ?: return@withContext true
        val range = if (part.length >= 0) "bytes=${part.start}-${part.start + part.length - 1}" else null
        client.newCall(request(source, part.url, range)).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.body.byteStream().readBytes().contentEquals(File(folder, part.fileName).readBytes())
        }
    }

    suspend fun readText(source: HttpSource, url: String): String = withContext(Dispatchers.IO) {
        client.newCall(request(source, url, null)).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.peekBody(8L * 1024 * 1024).string()
        }
    }

    /** The whole text of a subtitle file, in pieces when it belongs to a stream. */
    suspend fun readSubtitles(source: HttpSource, url: String): List<String> {
        val text = readText(source, url)
        if (!text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")) return listOf(text)
        val parts = HlsParser.parse(text, url).parts.filter { it.fileName.startsWith("seg") }
        val limit = Semaphore(6)
        return coroutineScope {
            // Some players point many entries at one file with different ranges, but most often each is a file.
            parts.distinctBy { it.url to it.start }.map { part -> async { limit.withPermit { readPiece(source, part) } } }.awaitAll()
        }
    }

    private suspend fun readPiece(source: HttpSource, part: HlsPart): String = withContext(Dispatchers.IO) {
        val range = if (part.length >= 0) "bytes=${part.start}-${part.start + part.length - 1}" else null
        client.newCall(request(source, part.url, range)).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.peekBody(2L * 1024 * 1024).string()
        }
    }

    private suspend fun load(source: HttpSource, url: String): HlsPlaylist {
        val text = readText(source, url)
        if (!HlsParser.isMaster(text)) return HlsParser.parse(text, url)
        val best = HlsParser.variants(text, url).firstOrNull() ?: throw IOException("The stream is empty.")
        return HlsParser.parse(readText(source, best.url), best.url)
    }

    private suspend fun fetchAll(
        source: HttpSource,
        jobs: List<Pair<File, HlsPart>>,
        threads: Int,
        onProgress: suspend (Long, Long) -> Unit,
    ) = coroutineScope {
        val calls = CallGroup()
        val gate = ConnectionGate(threads)
        val bytes = AtomicLong()
        val finished = AtomicInteger()
        val next = AtomicInteger()
        val closer = calls.closeOnCancel(this)
        val reporter = launch {
            while (true) {
                delay(reportEvery())
                val count = finished.get()
                val done = bytes.get()
                // The size is not known ahead, so it is estimated from the pieces already here.
                if (count > 0) onProgress(done, if (count == jobs.size) done else maxOf(done, done / count * jobs.size))
            }
        }
        List(threads.coerceIn(1, 16)) {
            async(Dispatchers.IO) {
                while (true) {
                    val (file, part) = jobs.getOrNull(next.getAndIncrement()) ?: break
                    if (!file.exists()) fetchPart(source, part, file, calls, gate)
                    bytes.addAndGet(file.length())
                    finished.incrementAndGet()
                }
            }
        }.awaitAll()
        reporter.cancel()
        closer.cancel()
        onProgress(bytes.get(), bytes.get())
    }

    private suspend fun fetchPart(source: HttpSource, part: HlsPart, file: File, calls: CallGroup, gate: ConnectionGate) {
        var failures = 0
        while (true) {
            gate.enter()
            try {
                currentCoroutineContext().ensureActive()
                val range = if (part.length >= 0) "bytes=${part.start}-${part.start + part.length - 1}" else null
                val call = client.newCall(request(source, part.url, range))
                calls.add(call)
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw HttpStatusException(response.code)
                        val temporary = File(file.path + ".tmp")
                        val expected = response.header("Content-Length")?.toLongOrNull() ?: -1L
                        val copied = temporary.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                        if (expected in 0..Long.MAX_VALUE && copied != expected) throw IOException("The connection closed early.")
                        if (!temporary.renameTo(file)) throw IOException("The phone's storage could not be written.")
                    }
                } finally {
                    calls.remove(call)
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failures++
                if (e is HttpStatusException && !gate.isSingle && failures >= 2) gate.useSingle()
                if (failures > 5) throw e
            } finally {
                gate.leave()
            }
            delay((400L shl failures).coerceAtMost(10_000L))
        }
    }

    private fun request(source: HttpSource, url: String, range: String?): Request {
        val builder = Request.Builder().url(url).header("Accept", "*/*")
        // Cookies belong to the playlist's own site and must not be sent to other servers.
        val sameHost = hostPart(url) == hostPart(source.url)
        source.headers.forEach { (name, value) -> if (name != "Cookie" || sameHost) builder.header(name, value) }
        if (range != null) builder.header("Range", range).header("Accept-Encoding", "identity")
        return builder.build()
    }

    private fun hostPart(url: String) = url.substringAfter("://").substringBefore('/')

    private companion object {
        /** The playlist the saved pieces belong to. */
        const val PLAN = "plan.m3u8"
    }
}
