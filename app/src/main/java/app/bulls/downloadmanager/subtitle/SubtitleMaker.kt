package app.bulls.downloadmanager.subtitle

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import androidx.core.content.ContextCompat
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.MadeSubtitles
import app.bulls.downloadmanager.data.NameConflict
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.data.TaskDao
import app.bulls.downloadmanager.download.FileCategory
import app.bulls.downloadmanager.download.StorageAndCategoryManager
import app.bulls.downloadmanager.extractor.SubtitleChoice
import app.bulls.downloadmanager.extractor.SubtitleFormat
import app.bulls.downloadmanager.extractor.SubtitleLanguage
import app.bulls.downloadmanager.extractor.SubtitleText
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.player.PlaySubtitle
import app.bulls.downloadmanager.player.PlayerManager
import app.bulls.downloadmanager.util.DeviceState
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.vault.VaultItem
import app.bulls.downloadmanager.vault.VaultRepository
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** A video on the phone that can get subtitles. */
sealed interface SubtitleSource {
    data class Download(val taskId: Long) : SubtitleSource
    data class Hidden(val itemId: Long) : SubtitleSource
}

/** [isSecret] keeps the title out of notifications and error reports. */
data class SubtitleJob(
    val source: SubtitleSource,
    val title: String,
    val isSecret: Boolean,
    val spoken: SpokenLanguage,
    val target: TargetLanguage,
)

enum class SubtitleStep(val label: String) {
    WAITING("Waiting"),
    DOWNLOADING("Downloading the AI model"),
    PREPARING("Preparing"),
    LISTENING("Listening"),
    SAVING("Saving"),
}

/** [percent] is -1 when nothing can be measured. */
data class SubtitleProgress(val job: SubtitleJob, val step: SubtitleStep = SubtitleStep.WAITING, val percent: Int = -1)

/** Writes subtitles for videos on the phone, one after the other. SubtitleGenerationService keeps it running. */
class SubtitleMaker(
    private val context: Context,
    private val models: SubtitleModelManager,
    private val extractor: AudioPcmExtractor,
    private val tasks: TaskDao,
    private val vault: VaultRepository,
    private val storage: StorageAndCategoryManager,
    private val settings: SettingsStore,
    private val device: DeviceState,
    private val player: PlayerManager,
) {
    private val waiting = MutableStateFlow<List<SubtitleProgress>>(emptyList())

    /** The first one is being worked on. */
    val jobs: StateFlow<List<SubtitleProgress>> = waiting

    // One thread that steps back when the video player or anything else needs the processor. The threads of the
    // speech library are started from it and get the same priority.
    private val worker = Executors.newSingleThreadExecutor { action ->
        Thread({
            Process.setThreadPriority(PRIORITY)
            action.run()
        }, "subtitles")
    }.asCoroutineDispatcher()

    private val work = File(context.cacheDir, "subtitles")

    /** False when this video is already in the list. */
    fun add(job: SubtitleJob): Boolean {
        if (waiting.value.any { it.job.source == job.source }) return false
        waiting.update { it + SubtitleProgress(job) }
        ContextCompat.startForegroundService(context, Intent(context, SubtitleGenerationService::class.java))
        return true
    }

    fun cancel(source: SubtitleSource) = waiting.update { list -> list.filterNot { it.job.source == source } }

    fun cancelAll() {
        waiting.value = emptyList()
    }

    /** Works until the list is empty. [onDone] gets the result of each job: null when it worked, else the reason. */
    suspend fun run(onDone: (SubtitleJob, String?) -> Unit) {
        while (true) {
            val job = waiting.value.firstOrNull()?.job ?: return
            try {
                withContext(worker) {
                    make(job) { step, percent ->
                        val known = waiting.value.firstOrNull()
                        // The user cancelled it: the job is no longer the first one.
                        if (known?.job !== job) throw CancellationException("Cancelled")
                        if (known.step != step || known.percent != percent) {
                            waiting.update { list -> list.map { if (it.job === job) SubtitleProgress(job, step, percent) else it } }
                        }
                    }
                }
                onDone(job, null)
            } catch (_: CancellationException) {
                // Either only this job was cancelled, or the whole service ends.
                currentCoroutineContext().ensureActive()
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive() // A result nobody waits for any more.
                ErrorLog.add("Subtitle maker", e, job.isSecret)
                onDone(job, e.message ?: "The subtitles could not be made.")
            } catch (e: Exception) {
                ErrorLog.add("Subtitle maker", e, job.isSecret)
                onDone(job, "The subtitles could not be made.")
            } catch (e: LinkageError) {
                // The speech library is missing or does not fit this phone.
                ErrorLog.add("Subtitle maker", e, job.isSecret)
                onDone(job, "The speech library does not work on this phone.")
            } finally {
                work.deleteRecursively()
                waiting.update { list -> list.filterNot { it.job === job } }
            }
        }
    }

    private suspend fun make(job: SubtitleJob, report: (SubtitleStep, Int) -> Unit) {
        report(SubtitleStep.PREPARING, -1)
        val video = addressOf(job.source) ?: throw IOException("The video is no longer in the list.")
        val missing = models.missing(job.target.modelFor(job.spoken))
        if (!missing.isEmpty) {
            checkWifi()
            models.download(missing) { report(SubtitleStep.DOWNLOADING, percent(it)) }
        }
        report(SubtitleStep.PREPARING, -1)
        val speech = listen(job, video, report)
        // The last chance to cancel. From here on the file is saved and remembered in one go.
        report(SubtitleStep.SAVING, 100)
        withContext(NonCancellable) { save(job, SpokenText.mainLanguage(speech), SubtitleText.srt(SubtitleLines.of(speech))) }
        heard = null
    }

    private class Heard(val source: SubtitleSource, val spoken: SpokenLanguage, val model: SpeechModel, val speech: List<Speech>)

    /** Listening takes the longest. When something goes wrong after it, the next try starts from here. */
    private var heard: Heard? = null

    private suspend fun listen(job: SubtitleJob, video: Uri, report: (SubtitleStep, Int) -> Unit): List<Speech> {
        val model = job.target.modelFor(job.spoken)
        heard?.takeIf { it.source == job.source && it.spoken == job.spoken && it.model == model }?.let { return it.speech }
        checkMemory(model)
        val speech = mutableListOf<Speech>()
        SpeechToText(model, models.location, job.spoken, threads()).use { ears ->
            extractor.read(video, job.spoken.code, work, { report(if (it < 0) SubtitleStep.PREPARING else SubtitleStep.LISTENING, percent(it)) }) { samples, count ->
                ears.listen(samples, count) { speech += it }
            }
            ears.finish { speech += it }
        }
        if (speech.isEmpty()) throw IOException("No speech was found in this video.")
        heard = Heard(job.source, job.spoken, model, speech)
        return speech
    }

    private suspend fun save(job: SubtitleJob, language: String, text: String) {
        when (val source = job.source) {
            is SubtitleSource.Hidden -> {
                val item = vault.item(source.itemId) ?: throw IOException("The video is no longer in the vault.")
                vault.addSubtitle(item, language, text)
                player.replaceSubtitles(source, vault.playSubtitles(item))
            }
            is SubtitleSource.Download -> {
                val task = tasks.get(source.taskId)?.takeIf { it.outputUri != null } ?: throw IOException("The video is no longer in the list.")
                work.mkdirs()
                val file = File(work, "made.srt").apply { writeText(text) }
                val name = "${task.fileName.removeSuffix("." + FileNames.extensionOf(task.fileName))}.$language.srt"
                val made = MadeSubtitles.decode(task.madeSubtitles)
                // The one this app made before gives up its name. A file from anywhere else is never overwritten.
                made[language]?.let { storage.delete(it) }
                val saved = storage.publish(file, name, FileNames.mimeOf(name), NameConflict.RENAME, FileCategory.of(task.fileName, task.mimeType), beside = task.outputUri)
                val all = MadeSubtitles.encode(linkedMapOf(language to saved.uri) + (made - language))
                tasks.setMadeSubtitles(task.id, all)
                player.replaceSubtitles(source, task.copy(madeSubtitles = all).playSubtitles())
            }
        }
    }

    private suspend fun addressOf(source: SubtitleSource): Uri? = when (source) {
        is SubtitleSource.Download -> tasks.get(source.taskId)?.outputUri?.let(Uri::parse)
        is SubtitleSource.Hidden -> vault.item(source.itemId)?.let { Uri.fromFile(vault.fileOf(it)) }
    }

    private suspend fun checkWifi() {
        val network = device.network.value
        if (!network.online) throw IOException("Connect to the internet once, to download the AI model.")
        if (network.metered && settings.flow.first().wifiOnly) throw IOException("\"Wi-Fi only\" is on. Connect to Wi-Fi to download the AI model.")
    }

    /** The model has to fit into memory. Without this check Android would close the app in the middle. */
    private fun checkMemory(model: SpeechModel) {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val needed = model.files.sumOf { it.bytes } * 3 / 2
        if (memory.lowMemory || memory.availMem - memory.threshold < needed) {
            throw IOException("The phone has too little free memory right now. Close other apps and try again.")
        }
    }

    private fun threads() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    private fun percent(value: Float) = if (value < 0) -1 else (value * 100).roundToInt().coerceIn(0, 100)

    private companion object {
        /** Lower than the player and the screen, but not so low that Android moves it to the slowest cores. */
        const val PRIORITY = 4
    }
}

/** All subtitles of a finished download, the ones made last first. */
fun DownloadTask.playSubtitles(): List<PlaySubtitle> {
    val made = MadeSubtitles.decode(madeSubtitles).map { (code, uri) -> PlaySubtitle(uri, false, code, madeLabel(code)) }
    val address = subtitleUri ?: return made
    val choice = SubtitleChoice.decode(subtitle)
    val code = choice?.track?.takeIf { it != SubtitleTrack.BEST }?.code?.removeSuffix("-orig")
    return made + PlaySubtitle(address, choice?.format == SubtitleFormat.VTT, code, choice?.track?.label ?: "Downloaded subtitles")
}

fun VaultRepository.playSubtitles(item: VaultItem): List<PlaySubtitle> = subtitlesOf(item).map { subtitle ->
    PlaySubtitle(
        Uri.fromFile(subtitle.file).toString(),
        subtitle.file.extension == "vtt",
        subtitle.language,
        subtitle.language?.let(::madeLabel) ?: "Downloaded subtitles",
    )
}

private fun madeLabel(code: String) = "${SubtitleLanguage.nameOf(code)} (made by AI)"
