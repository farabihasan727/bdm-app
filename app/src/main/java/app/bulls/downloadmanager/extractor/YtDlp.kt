package app.bulls.downloadmanager.extractor

import android.content.Context
import android.os.SystemClock
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.download.YtDlpProgress
import app.bulls.downloadmanager.download.YtDlpProgressParser
import app.bulls.downloadmanager.util.hostOf
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The only class that talks to the yt-dlp library, so it can be replaced in one place. */
class YtDlp(private val context: Context, private val settings: SettingsStore, private val proxy: () -> String?) {
    private val setupLock = Mutex()
    private var ready = false
    private val gate = ToolGate(SystemClock::elapsedRealtime)

    private suspend fun ensureReady() = setupLock.withLock {
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                Aria2c.getInstance().init(context)
            } catch (e: Exception) {
                throw IOException("The download engine could not start on this phone. ${e.message.orEmpty()}", e)
            }
        }
        ready = true
    }

    suspend fun version(): String? = try {
        ensureReady()
        withContext(Dispatchers.IO) { YoutubeDL.getInstance().version(context) }
    } catch (_: IOException) {
        null
    }

    /** Downloads the newest yt-dlp. Sites change often, so an old copy soon stops working. */
    suspend fun update() {
        ensureReady()
        val isDone = gate.replace {
            withContext(Dispatchers.IO) { YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.NIGHTLY) }
            settings.setLastYtDlpUpdate(System.currentTimeMillis())
        }
        if (!isDone) throw IOException("yt-dlp is in use right now. Try again in a moment.")
    }

    /** AutoUpdate keeps it fresh in the background. Only a copy that is really old is worth letting the user wait. */
    private suspend fun updateIfVeryOld() {
        val saved = settings.flow.first()
        if (!saved.autoUpdate || System.currentTimeMillis() - saved.lastYtDlpUpdate < 7 * 24 * 60 * 60 * 1000L) return
        try {
            update()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // Offline or GitHub is busy. The copy already on the phone may still work.
        }
    }

    /** Unpacks yt-dlp and FFmpeg. Only the first call does any work. */
    suspend fun prepare() = ensureReady()

    /** [slot] names the caller, so two screens can read links at the same time without stopping each other. */
    suspend fun fetch(url: String, cookies: String?, userAgent: String?, slot: String): List<MediaInfo> {
        ensureReady()
        updateIfVeryOld()
        val folder = File(context.cacheDir, "fetch-$slot").apply { mkdirs() }
        return withClients(url) { client ->
            val request = YoutubeDLRequest(url)
                .addOption("--dump-single-json")
                .addOption("--no-playlist")
                .addOption("--playlist-end", 20)
                .addOption("--no-warnings")
                .addOption("--retries", 3)
                .addOption("--socket-timeout", 20)
            if (client != null) request.addOption("--extractor-args", "youtube:player_client=$client")
            val cookieFile = addIdentity(request, folder, url, cookies, userAgent)
            try {
                val output = run(request, "fetch-$slot") {}
                val items = withContext(Dispatchers.Default) { MediaInfoParser.parse(output, url) }
                // YouTube sometimes answers with preview pictures only.
                if (items.all { it.videos.isEmpty() && !it.hasAudio }) throw IOException("Requested format is not available")
                items
            } finally {
                cookieFile?.delete()
            }
        }
    }

    /**
     * YouTube switches parts of its service off for some players without warning. yt-dlp's own choice comes first,
     * then the others are tried.
     */
    private suspend fun <T> withClients(url: String, attempt: suspend (client: String?) -> T): T {
        val clients = if (isYouTube(url)) listOf(null, "web_embedded,default", "tv") else listOf(null)
        var first: IOException? = null
        for (client in clients) {
            try {
                return attempt(client)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (first == null) first = e
                val raw = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it.message }.joinToString(" ").lowercase()
                if (CLIENT_ERRORS.none { it in raw }) throw e
            }
        }
        throw first ?: IOException("Something went wrong.")
    }

    private fun isYouTube(url: String): Boolean {
        val host = hostOf(url)
        return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    }

    /** Downloads into [folder] and returns the finished file. Running it again continues the partial files. */
    suspend fun download(
        task: DownloadTask,
        folder: File,
        threads: Int,
        turbo: Boolean,
        onProgress: (YtDlpProgress) -> Unit,
        onProcessing: () -> Unit,
    ): File {
        ensureReady()
        folder.mkdirs()
        return withClients(task.url) { client -> download(task, folder, threads, turbo, client, onProgress, onProcessing) }
    }

    private suspend fun download(
        task: DownloadTask,
        folder: File,
        threads: Int,
        turbo: Boolean,
        client: String?,
        onProgress: (YtDlpProgress) -> Unit,
        onProcessing: () -> Unit,
    ): File {
        val request = YoutubeDLRequest(task.url)
            .addOption("-o", File(folder, "media.%(ext)s").absolutePath)
            .addOption("-f", task.formatSpec.ifEmpty { "bv*+ba/b" })
            .addOption("--no-mtime")
            .addOption("--continue")
            .addOption("--newline")
            .addOption("--no-warnings")
            .addOption("--retries", 10)
            .addOption("--fragment-retries", 10)
            .addOption("--socket-timeout", 30)
            .addOption("--concurrent-fragments", threads)
            .addOption("--progress-template", YtDlpProgressParser.TEMPLATE)
        if (task.playlistItem > 0) {
            request.addOption("--playlist-items", task.playlistItem)
        } else {
            request.addOption("--no-playlist")
        }
        if (task.audioOnly) {
            request.addOption("-x").addOption("--audio-format", task.container)
            if (task.audioKbps > 0) request.addOption("--audio-quality", "${task.audioKbps}K")
        } else {
            request.addOption("--merge-output-format", task.container).addOption("--remux-video", task.container)
        }
        if (turbo) {
            request.addOption("--downloader", "libaria2c.so")
            request.addOption("--downloader", "dash,m3u8:native")
        }
        if (client != null) request.addOption("--extractor-args", "youtube:player_client=$client")
        task.sourcePage?.takeIf { it != task.url }?.let { request.addOption("--referer", it) }
        val cookieFile = addIdentity(request, folder, task.url, task.cookies, task.userAgent)

        val parser = YtDlpProgressParser(task.totalBytes)
        try {
            run(request, "task-${task.id}") { line ->
                val progress = parser.parse(line)
                if (progress != null) {
                    onProgress(progress)
                } else if (PROCESSING_STEPS.any { line.startsWith(it) }) {
                    onProcessing()
                }
            }
        } finally {
            cookieFile?.delete()
        }
        return folder.listFiles().orEmpty()
            .filter { it.name.startsWith("media.") && it.extension !in setOf("part", "ytdl", "temp", "aria2") }
            .maxByOrNull { it.length() }
            ?: throw IOException("The download finished but no file was created.")
    }

    /**
     * Fetches only the subtitles. This is a step of its own, because sites limit subtitle requests often, and yt-dlp would
     * then give up on the whole video.
     */
    suspend fun subtitles(task: DownloadTask, choice: SubtitleChoice, folder: File): File? {
        ensureReady()
        folder.mkdirs()
        val wanted = choice.format.name.lowercase()
        val isBest = choice.track == SubtitleTrack.BEST
        val preferred = SubtitleMatcher.wanted(settings.flow.first().subtitleLanguage)
        val languages = if (isBest) preferred.map { "$it.*" } else listOf(choice.track.code)
        return withClients(task.url) { client ->
            val request = YoutubeDLRequest(task.url)
                .addOption("--skip-download")
                .addOption("-o", File(folder, "sub.%(ext)s").absolutePath)
                .addOption(if (choice.track.isAutomatic) "--write-auto-subs" else "--write-subs")
                .addOption("--sub-langs", languages.joinToString(","))
                .addOption("--sub-format", if (wanted == "srt") "srt/vtt/best" else "vtt/srt/best")
                .addOption("--convert-subs", wanted)
                .addOption("--no-warnings")
                .addOption("--socket-timeout", 20)
            if (task.playlistItem > 0) request.addOption("--playlist-items", task.playlistItem) else request.addOption("--no-playlist")
            if (client != null) request.addOption("--extractor-args", "youtube:player_client=$client")
            val cookieFile = addIdentity(request, folder, task.url, task.cookies, task.userAgent)
            try {
                run(request, "task-${task.id}") {}
            } finally {
                cookieFile?.delete()
            }
            val files = folder.listFiles().orEmpty().filter { it.name.startsWith("sub.") && it.extension == wanted }
            preferred.firstNotNullOfOrNull { code -> files.firstOrNull { isBest && it.name.startsWith("sub.$code") } } ?: files.firstOrNull()
        }
    }

    /** Makes yt-dlp look like the browser tab. YouTube is left out, because it works better without either. */
    private fun addIdentity(request: YoutubeDLRequest, folder: File, url: String, cookies: String?, userAgent: String?): File? {
        if (isYouTube(url) && cookies.isNullOrBlank()) return null
        if (userAgent != null) request.addOption("--user-agent", userAgent)
        if (cookies.isNullOrBlank()) return null
        val file = File(folder, "cookies.txt")
        file.writeText(CookieFile.build(url, cookies))
        request.addOption("--cookies", file.absolutePath)
        return file
    }

    private suspend fun run(request: YoutubeDLRequest, processId: String, onLine: (String) -> Unit): String = coroutineScope {
        proxy()?.let { request.addOption("--proxy", it) }
        val killer = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                YoutubeDL.getInstance().destroyProcessById(processId)
            }
        }
        try {
            gate.use {
                withContext(Dispatchers.IO) { YoutubeDL.getInstance().execute(request, processId) { _, _, line -> onLine(line) }.out }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw IOException(friendlyError(e.message), e)
        } finally {
            killer.cancel()
        }
    }

    private companion object {
        val CLIENT_ERRORS = listOf(
            "403", "requested format is not available", "only images", "needs to be reloaded", "no longer supported", "no video formats",
        )
        val PROCESSING_STEPS = listOf("[Merger]", "[ExtractAudio]", "[VideoRemuxer]", "[FixupM3u8]")
    }
}
