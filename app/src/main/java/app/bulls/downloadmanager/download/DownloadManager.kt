package app.bulls.downloadmanager.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import app.bulls.downloadmanager.browser.SubtitleCache
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.MadeSubtitles
import app.bulls.downloadmanager.data.NameConflict
import app.bulls.downloadmanager.data.Segment
import app.bulls.downloadmanager.data.SegmentDao
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.data.TaskDao
import app.bulls.downloadmanager.data.TaskStatus
import app.bulls.downloadmanager.extractor.SubtitleChoice
import app.bulls.downloadmanager.extractor.SubtitleText
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.extractor.YtDlp
import app.bulls.downloadmanager.extractor.friendlyError
import app.bulls.downloadmanager.util.DeviceState
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.hostOf
import app.bulls.downloadmanager.vault.VaultRepository
import java.io.File
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The same details the page's own player sends. Without them many servers refuse the file. */
fun DownloadTask.toSource() = HttpSource(
    url,
    buildMap {
        userAgent?.let { put("User-Agent", it) }
        sourcePage?.let { put("Referer", it) }
        cookies?.let { put("Cookie", it) }
    },
)

/** The one queue every download goes through. Screens add tasks here and never touch an engine. */
class DownloadManager(
    private val context: Context,
    val publisher: StorageAndCategoryManager,
    private val vault: VaultRepository,
    private val tasks: TaskDao,
    private val segments: SegmentStore,
    private val settings: SettingsStore,
    private val http: HttpEngine,
    private val hls: HlsEngine,
    private val ffmpeg: Ffmpeg,
    private val ytDlp: YtDlp,
    private val device: DeviceState,
    private val subtitleTexts: SubtitleCache,
    private val scope: CoroutineScope,
) {
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val automaticRetries = ConcurrentHashMap<Long, Int>()

    /** Changes when a job ends, so the service looks for the next task. */
    val jobEnded = MutableStateFlow(0)
    // A slow screen skips to the newest list instead of drawing every one in between.
    val all: Flow<List<DownloadTask>> = tasks.observeAll().distinctUntilChanged().conflate()
    val active: Flow<List<DownloadTask>> = tasks.observeActive().distinctUntilChanged().conflate()
    val isIdle: Boolean get() = jobs.isEmpty()

    fun add(task: DownloadTask) {
        scope.launch {
            tasks.insert(task)
            startService()
        }
    }

    /** Queues many downloads at once. The service still runs only a few at a time. */
    fun addAll(list: List<DownloadTask>) {
        scope.launch {
            val now = System.currentTimeMillis()
            list.forEachIndexed { index, task -> tasks.insert(task.copy(createdAt = now + index)) }
            startService()
        }
    }

    fun resume(id: Long) {
        scope.launch {
            automaticRetries.remove(id)
            tasks.setStatus(id, TaskStatus.QUEUED, null)
            startService()
        }
    }

    fun pause(id: Long) {
        scope.launch {
            // At once, because yt-dlp and FFmpeg can need a few seconds to stop.
            if (tasks.get(id)?.status?.isWaitingOrRunning == true) tasks.setStatus(id, TaskStatus.PAUSED, null)
            jobs[id]?.cancelAndJoin()
            // The download may have written its own state in between. A task without a note was resumed by the user.
            val now = tasks.get(id) ?: return@launch
            val isResumed = now.status == TaskStatus.QUEUED && now.error == null
            if (now.status.isWaitingOrRunning && !isResumed) tasks.setStatus(id, TaskStatus.PAUSED, null)
        }
    }

    private val TaskStatus.isWaitingOrRunning: Boolean
        get() = this == TaskStatus.QUEUED || this == TaskStatus.RUNNING || this == TaskStatus.PROCESSING

    fun pauseAll() {
        scope.launch {
            tasks.pauseAllActive()
            jobs.values.toList().forEach { it.cancelAndJoin() }
            tasks.pauseAllActive()
        }
    }

    /** Stops running downloads but keeps them in the queue, for example while there is no Wi-Fi. */
    fun hold(reason: String) {
        jobs.forEach { (id, job) ->
            scope.launch {
                job.cancelAndJoin()
                val status = tasks.get(id)?.status
                if (status == TaskStatus.RUNNING || status == TaskStatus.PROCESSING) tasks.setStatus(id, TaskStatus.QUEUED, reason)
            }
        }
    }

    /** Continues a stopped download with a link that was checked by LinkVerifier. */
    fun useFreshLink(task: DownloadTask, fromStart: Boolean) {
        scope.launch {
            jobs[task.id]?.cancelAndJoin()
            tasks.replaceLink(
                task.id, task.url, task.engine, task.formatSpec, task.container, task.userAgent, task.cookies, task.sourcePage, task.pageUrl, task.validator,
            )
            if (fromStart) {
                segments.replace(task.id, emptyList())
                deleteParts(task.id)
                tasks.setProgress(task.id, 0, -1, 0, -1)
            }
            resume(task.id)
        }
    }

    /** Cancels a running task, or removes a finished one from the list. */
    fun remove(id: Long, deleteFile: Boolean) {
        scope.launch {
            val task = tasks.get(id)
            jobs[id]?.cancelAndJoin()
            tasks.delete(id)
            segments.replace(id, emptyList())
            deleteParts(id)
            if (deleteFile && task != null) {
                withContext(Dispatchers.IO) {
                    (listOfNotNull(task.outputUri, task.subtitleUri) + MadeSubtitles.decode(task.madeSubtitles).values).forEach { publisher.delete(it) }
                }
            }
        }
    }

    sealed interface RenameResult {
        class Done(val oldUri: String, val newUri: String) : RenameResult
        class Refused(val reason: String) : RenameResult
    }

    /**
     * Renames a finished file and everything that belongs to it. [base] is the new name without the file type, which stays
     * as it is. Once started it runs to the end, so the list can never point to a name that is gone.
     */
    suspend fun rename(id: Long, base: String): RenameResult = withContext(NonCancellable + Dispatchers.IO) {
        val task = tasks.get(id)?.takeIf { it.status == TaskStatus.COMPLETED }
        val uri = task?.outputUri ?: return@withContext RenameResult.Refused("This file is no longer in the list.")
        val extension = FileNames.extensionOf(task.fileName)
        val wanted = FileNames.baseOf(base, extension)
        FileNames.problemOf(wanted, extension)?.let { return@withContext RenameResult.Refused(it) }
        fun full(name: String) = if (extension.isEmpty()) name else "$name.$extension"
        val name = full(wanted)
        if (name == task.fileName) return@withContext RenameResult.Done(uri, uri)
        val saved = try {
            publisher.rename(uri, name)
        } catch (e: IOException) {
            return@withContext RenameResult.Refused(e.message ?: "The file could not be renamed.")
        }
        // Other players find subtitles by their name, so Movie.en.srt goes along with Movie.mp4.
        val before = task.fileName.removeSuffix(".$extension")
        val after = saved.name.removeSuffix(".$extension")
        val subtitle = task.subtitleUri?.let { renameBeside(it, before, after) }
        val made = MadeSubtitles.decode(task.madeSubtitles).mapValues { renameBeside(it.value, before, after) }
        tasks.rename(id, saved.name, after, saved.uri, subtitle, MadeSubtitles.encode(made))
        RenameResult.Done(uri, saved.uri)
    }

    /** When a subtitle cannot be renamed it keeps its name. The app itself still finds it by its address. */
    private suspend fun renameBeside(uri: String, before: String, after: String): String = try {
        val old = publisher.nameOf(uri)
        if (old == null || !old.startsWith("$before.")) uri else publisher.rename(uri, after + old.removePrefix(before)).uri
    } catch (_: IOException) {
        uri
    }

    fun convertToMp3(task: DownloadTask, kbps: Int) {
        val uri = task.outputUri ?: return
        add(
            DownloadTask(
                url = uri,
                title = task.title,
                fileName = task.fileName.substringBeforeLast('.') + ".mp3",
                engine = EngineKind.CONVERT,
                container = "mp3",
                audioOnly = true,
                audioKbps = kbps,
                thumbnail = task.thumbnail,
                isPrivate = task.isPrivate,
            ),
        )
    }

    suspend fun requeueInterrupted() = tasks.requeueInterrupted()

    suspend fun startServiceIfNeeded() {
        if (tasks.queuedCount() > 0) startService()
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        } catch (_: IllegalStateException) {
            // Android blocks this while the app is in the background. Opening the app starts the queue again.
        }
    }

    /** Starts waiting tasks while there is room. Called by the service each time something changes. */
    fun pump(active: List<DownloadTask>, limit: Int) {
        val room = limit - jobs.size
        if (room <= 0) return
        active.filter { it.status == TaskStatus.QUEUED && !jobs.containsKey(it.id) }.take(room).forEach { task ->
            val job = scope.launch(start = CoroutineStart.LAZY) { run(task.id) }
            jobs[task.id] = job
            job.invokeOnCompletion {
                jobs.remove(task.id, job)
                jobEnded.update { it + 1 }
            }
            job.start()
        }
    }

    private suspend fun run(id: Long) {
        val task = tasks.get(id) ?: return
        if (task.status != TaskStatus.QUEUED) return
        tasks.setStatus(id, TaskStatus.RUNNING, null)
        // Left behind when the phone switched off in the middle of a move. It is incomplete.
        File(folderOf(id), StorageAndCategoryManager.MOVING).delete()
        try {
            val choice = SubtitleChoice.decode(task.subtitle)
            // First, because links to subtitles often stop working long before a big video is finished.
            if (choice?.track?.url != null) subtitleFile(task, choice)
            val file = when (task.engine) {
                EngineKind.HTTP -> runHttp(task)
                EngineKind.HLS -> runHls(task)
                EngineKind.YTDLP -> runYtDlp(task)
                EngineKind.CONVERT -> {
                    tasks.setStatus(id, TaskStatus.PROCESSING, null)
                    ffmpeg.toMp3(Uri.parse(task.url), folderOf(id), task.audioKbps)
                }
            }
            tasks.setStatus(id, TaskStatus.PROCESSING, null)
            val fileName = finalName(tasks.get(id) ?: return, file)
            val mimeType = FileNames.mimeOf(fileName).takeIf { it != "application/octet-stream" }
                ?: tasks.get(id)?.mimeType ?: "application/octet-stream"
            val size = file.length()
            val subtitle = choice?.let { subtitleFile(task, it) }
            val note: String?
            var shownName = fileName
            if (task.toVault) {
                vault.store(file, fileName, mimeType, subtitle)
                tasks.delete(id)
                note = null
            } else {
                val saved = publisher.publish(file, fileName, mimeType, task.conflict)
                shownName = saved.name
                saved.replaced?.let { tasks.deleteOverwritten(it, id) }
                val subtitleUri = if (subtitle != null) saveSubtitle(subtitle, saved.name, mimeType, choice, task.conflict) else null
                tasks.complete(id, saved.name, mimeType, saved.uri, subtitleUri, size, System.currentTimeMillis())
                note = saved.note
            }
            segments.replace(id, emptyList())
            deleteParts(id)
            automaticRetries.remove(id)
            DownloadNotifications.showFinished(context, id, listOfNotNull(
                if (task.toVault) "Saved in the Private Vault" else shownName,
                note,
                if (choice != null && choice.track != SubtitleTrack.BEST && subtitle == null) "The site did not give the subtitles" else null,
            ).joinToString(". "))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val hidden = task.isPrivate || task.toVault
            ErrorLog.add("${task.engine} ${if (hidden) hostOf(task.url) else task.url}", e, hidden)
            if (isConnectionProblem(e) && (!device.network.value.online || automaticRetries.merge(id, 1, Int::plus)!! <= 5)) {
                // The connection dropped. The task stays in the queue and continues where it stopped.
                tasks.setStatus(id, TaskStatus.RUNNING, "Waiting for the connection")
                delay(if (device.network.value.online) 8_000 else 1_000)
                tasks.setStatus(id, TaskStatus.QUEUED, "Waiting for the connection")
                return
            }
            val message = when {
                e is HttpStatusException && e.code in EXPIRED_CODES -> "The link has expired (error ${e.code}). Tap Refresh link."
                e is HttpStatusException -> e.message.orEmpty()
                else -> friendlyError(e.message)
            }
            tasks.setStatus(id, TaskStatus.FAILED, message)
            DownloadNotifications.showFailed(context, id, if (hidden) "Private download" else task.title, message)
        }
    }

    /** Subtitles are an extra. When they fail, the video is still saved. */
    private suspend fun subtitleFile(task: DownloadTask, choice: SubtitleChoice): File? = try {
        val address = choice.track.url
        val target = File(folderOf(task.id), "sub.${choice.format.name.lowercase()}")
        when {
            address == null -> ytDlp.subtitles(task, choice, folderOf(task.id))
            target.length() > 0 -> target
            else -> {
                val headers = task.toSource().headers + listOfNotNull(choice.track.referer?.let { "Referer" to it })
                val pieces = subtitleTexts.get(address)?.let { listOf(it) } ?: hls.readSubtitles(HttpSource(task.url, headers), address)
                SubtitleText.convert(pieces, choice.format)?.let { text ->
                    target.parentFile?.mkdirs()
                    target.apply { writeText(text) }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ErrorLog.add("Subtitles", e, task.isPrivate || task.toVault)
        null
    }

    /** Next to the video and with the same name, so every player finds it: Movie.mp4 and Movie.en.srt. */
    private suspend fun saveSubtitle(file: File, videoName: String, videoType: String, choice: SubtitleChoice?, conflict: NameConflict): String? = try {
        val name = "${videoName.removeSuffix("." + FileNames.extensionOf(videoName))}.${choice?.suffix(file.name.removePrefix("sub.").substringBeforeLast('.', ""))}"
        publisher.publish(file, name, FileNames.mimeOf(name), conflict, FileCategory.of(videoName, videoType)).uri
    } catch (e: IOException) {
        ErrorLog.add("Saving subtitles", e, isPrivate = true)
        null
    }

    private fun isConnectionProblem(error: Throwable): Boolean {
        if (error is HttpStatusException || error !is IOException) return false
        return generateSequence<Throwable>(error) { it.cause }.any {
            it is SocketException || it is SocketTimeoutException || it is UnknownHostException || it is SSLException ||
                it.message.orEmpty().startsWith("No internet connection") || it.message.orEmpty().startsWith("The connection closed early")
        }
    }

    private suspend fun runHttp(task: DownloadTask): File {
        val target = File(folderOf(task.id), "data")
        val meter = DownloadSpeedTracker()
        http.download(
            taskId = task.id,
            source = task.toSource(),
            target = target,
            threads = settings.flow.first().threads,
            previousValidator = task.validator,
            onInfo = { info ->
                val expected = FileNames.mimeOf(task.fileName)
                if (info.mimeType == "text/html" && (expected.startsWith("video") || expected.startsWith("audio"))) {
                    throw IOException("The site sent a web page instead of the file. Play the video again, then download it.")
                }
                val name = FileNames.withExtension(
                    // A title that was chosen or typed wins over the server's file name.
                    if (task.title == task.fileName) info.fileName ?: task.fileName else task.fileName,
                    info.mimeType,
                )
                tasks.setFileInfo(task.id, name, info.mimeType, info.totalBytes, info.validator)
            },
            onProgress = { done, total ->
                val speed = meter.update(done)
                tasks.setProgress(task.id, done, total, speed, etaSeconds(done, total, speed))
            },
        )
        return target
    }

    private suspend fun runHls(task: DownloadTask): File {
        val meter = DownloadSpeedTracker()
        return hls.download(
            source = task.toSource(),
            audioUrl = task.formatSpec.ifEmpty { null },
            folder = folderOf(task.id),
            threads = settings.flow.first().threads,
            onProgress = { done, total ->
                val speed = meter.update(done)
                tasks.setProgress(task.id, done, total, speed, etaSeconds(done, total, speed))
            },
            onJoining = { tasks.setStatus(task.id, TaskStatus.PROCESSING, null) },
        )
    }

    private suspend fun runYtDlp(task: DownloadTask): File = coroutineScope {
        val config = settings.flow.first()
        val latest = MutableStateFlow<YtDlpProgress?>(null)
        val processing = MutableStateFlow(false)
        val reporter = launch {
            // The new state does not wait for the next round of numbers.
            launch {
                processing.first { it }
                tasks.setStatus(task.id, TaskStatus.PROCESSING, null)
            }
            val meter = DownloadSpeedTracker()
            var shown: Pair<Long, Long>? = null
            while (true) {
                delay(device.progressInterval())
                val progress = latest.value
                if (!processing.value && progress != null) {
                    // Measured here for every kind of download: yt-dlp's own number jumps with each small piece.
                    val speed = meter.update(progress.done)
                    if (shown != progress.done to speed) {
                        shown = progress.done to speed
                        tasks.setProgress(task.id, progress.done, progress.total, speed, etaSeconds(progress.done, progress.total, speed))
                    }
                }
            }
        }
        val file = ytDlp.download(
            task = task,
            folder = folderOf(task.id),
            threads = config.threads,
            turbo = config.turbo,
            onProgress = { latest.value = it },
            onProcessing = { processing.value = true },
        )
        reporter.cancelAndJoin()
        file
    }

    private fun finalName(task: DownloadTask, file: File): String = when (task.engine) {
        EngineKind.HTTP -> task.fileName
        EngineKind.HLS -> FileNames.join(task.title, "mp4")
        EngineKind.CONVERT -> FileNames.sanitize(task.fileName)
        EngineKind.YTDLP -> FileNames.join(task.title, file.extension.ifEmpty { task.container })
    }

    private suspend fun deleteParts(id: Long) = withContext(Dispatchers.IO) { folderOf(id).deleteRecursively() }

    fun folderOf(id: Long) = File(context.filesDir, "downloads/$id")

    private companion object {
        val EXPIRED_CODES = setOf(401, 403, 404, 410)
    }

    class RoomSegmentStore(private val dao: SegmentDao) : SegmentStore {
        override suspend fun load(taskId: Long) = dao.load(taskId)
        override suspend fun save(segments: List<Segment>) = dao.save(segments)
        override suspend fun replace(taskId: Long, segments: List<Segment>) {
            dao.clear(taskId)
            dao.save(segments)
        }
    }
}
