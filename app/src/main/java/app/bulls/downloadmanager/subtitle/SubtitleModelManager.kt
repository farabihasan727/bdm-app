package app.bulls.downloadmanager.subtitle

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What still has to be downloaded for one job. [remaining] is how many bytes that is. */
data class MissingParts(val files: List<ModelFile>, val remaining: Long) {
    val isEmpty: Boolean get() = files.isEmpty()
}

/** Downloads the speech models once into filesDir/ai_models and checks them. */
class SubtitleModelManager(private val folder: File, private val downloader: CheckedDownloader, private val freeBytes: () -> Long) {
    constructor(context: Context, downloader: CheckedDownloader) : this(File(context.filesDir, "ai_models"), downloader, { context.filesDir.usableSpace })

    val location: File get() = folder

    private fun isReady(file: ModelFile) = File(folder, file.name).length() == file.bytes

    suspend fun missing(model: SpeechModel): MissingParts = withContext(Dispatchers.IO) {
        val files = (model.files + SpeechModel.VOICE_DETECTOR).filterNot(::isReady)
        val begun = files.sumOf { File(folder, it.name + CheckedDownloader.PART).length().coerceAtMost(it.bytes) }
        MissingParts(files, files.sumOf { it.bytes } - begun)
    }

    /** Continues a download that stopped. [onProgress] gets a value from 0 to 1. */
    suspend fun download(parts: MissingParts, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (!folder.exists() && !folder.mkdirs()) throw IOException("The phone's storage could not be written.")
        val needed = parts.remaining + SPARE
        if (freeBytes() < needed) throw IOException("Not enough free space. The subtitle maker needs ${needed / 1_000_000} MB.")
        val total = parts.files.sumOf { it.bytes }.coerceAtLeast(1)
        var finished = 0L
        for (file in parts.files) {
            downloader.fetch(file, folder) { onProgress((finished + it).toFloat() / total) }
            finished += file.bytes
        }
    }

    suspend fun usedBytes(): Long = withContext(Dispatchers.IO) { folder.walk().filter { it.isFile }.sumOf { it.length() } }

    /** Frees the space. Everything is downloaded again when it is needed. */
    suspend fun deleteAll() {
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
    }

    private companion object {
        const val SPARE = 150L * 1024 * 1024
    }
}
