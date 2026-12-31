package app.bulls.downloadmanager.download

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs the FFmpeg that ships inside youtubedl-android. [prepare] unpacks it on first use. */
class Ffmpeg(private val context: Context, private val prepare: suspend () -> Unit) {

    suspend fun run(arguments: List<String>) {
        prepare()
        withContext(Dispatchers.IO) { execute(arguments) }
    }

    suspend fun toMp3(source: Uri, folder: File, kbps: Int): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val input = File(folder, "input")
        val output = File(folder, "output.mp3")
        val stream = context.contentResolver.openInputStream(source) ?: throw IOException("The video file is missing.")
        stream.use { from -> input.outputStream().use { from.copyTo(it, 256 * 1024) } }
        try {
            run(listOf("-y", "-i", input.absolutePath, "-vn", "-c:a", "libmp3lame", "-b:a", "${kbps}k", output.absolutePath))
        } finally {
            input.delete()
        }
        output
    }

    /** The sound as raw 16-bit mono samples, for videos that Android itself cannot read. */
    suspend fun toPcm(source: Uri, folder: File, rate: Int): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val direct = source.takeIf { it.scheme == "file" }?.path?.let(::File)
        val input = direct ?: File(folder, "input")
        val output = File(folder, "sound.pcm")
        try {
            if (direct == null) {
                val stream = context.contentResolver.openInputStream(source) ?: throw IOException("The video file is missing.")
                stream.use { from -> input.outputStream().use { from.copyTo(it, 256 * 1024) } }
            }
            // The filter keeps the sound in step with the picture when the file has gaps.
            run(listOf("-y", "-i", input.absolutePath, "-vn", "-af", "aresample=async=1:first_pts=0", "-ac", "1", "-ar", "$rate", "-f", "s16le", output.absolutePath))
        } finally {
            if (direct == null) input.delete()
        }
        output
    }

    private suspend fun execute(arguments: List<String>) = coroutineScope {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages").listFiles().orEmpty()
        val builder = ProcessBuilder(listOf(binary.absolutePath) + arguments).redirectErrorStream(true)
        builder.environment()["LD_LIBRARY_PATH"] = packages.joinToString(":") { File(it, "usr/lib").absolutePath }
        builder.environment()["TMPDIR"] = context.cacheDir.absolutePath
        val process = builder.start()
        process.outputStream.close()
        val killer = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                process.destroy()
            }
        }
        val log = process.inputStream.bufferedReader().use { it.readText() }
        val code = process.waitFor()
        killer.cancel()
        currentCoroutineContext().ensureActive()
        if (code != 0) {
            val noSound = "does not contain any stream" in log || "matches no streams" in log
            val cause = IOException("ffmpeg code $code: ${log.takeLast(1500)}")
            throw IOException(if (noSound) "This video has no sound." else "The video could not be processed (code $code).", cause)
        }
    }
}
