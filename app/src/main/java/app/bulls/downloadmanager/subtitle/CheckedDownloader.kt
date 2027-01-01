package app.bulls.downloadmanager.subtitle

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

/** What has arrived is not the file that was wanted. It is deleted already, so there is nothing to continue. */
class DamagedFileException : IOException("The downloaded file was damaged.")

/** Downloads a file whose size and checksum are known. It continues where it stopped, and never leaves a damaged one. */
class CheckedDownloader(private val http: OkHttpClient) {
    /** Call it on a thread that may wait. [onBytes] gets how much is there so far. */
    suspend fun fetch(file: ModelFile, folder: File, onBytes: (Long) -> Unit) {
        var problem: IOException? = null
        for (address in file.addresses) {
            try {
                return fetchFrom(address, file, folder, onBytes)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                problem = e
            }
        }
        throw IOException("${file.label} could not be downloaded. Check the internet and try again. It continues where it stopped.", problem)
    }

    private suspend fun fetchFrom(address: String, file: ModelFile, folder: File, onBytes: (Long) -> Unit) {
        val part = File(folder, file.name + PART)
        if (part.length() > file.bytes) part.delete()
        val start = part.length()
        if (start < file.bytes) {
            val request = Request.Builder().url(address).header("Accept-Encoding", "identity")
            if (start > 0) request.header("Range", "bytes=$start-")
            val call = http.newCall(request.build())
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("The server answered with ${response.code}.")
                // Without 206 the server starts from the beginning again.
                val from = if (response.code == 206) start else 0L
                RandomAccessFile(part, "rw").use { output ->
                    output.setLength(from)
                    output.seek(from)
                    val input = response.body.byteStream()
                    val buffer = ByteArray(128 * 1024)
                    var done = from
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        done += count
                        if (done > file.bytes) throw damaged(part)
                        output.write(buffer, 0, count)
                        onBytes(done)
                    }
                }
            }
        }
        if (part.length() < file.bytes) throw IOException("The connection closed early.")
        // A damaged model would close the whole app when it is opened.
        if (file.sha256 != null && sha256(part) != file.sha256) throw damaged(part)
        if (!part.renameTo(File(folder, file.name))) throw IOException("The phone's storage could not be written.")
    }

    private fun damaged(part: File): IOException {
        part.delete()
        return DamagedFileException()
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PART = ".part"
    }
}
