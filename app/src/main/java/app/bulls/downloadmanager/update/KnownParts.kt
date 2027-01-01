package app.bulls.downloadmanager.update

import app.bulls.downloadmanager.subtitle.CheckedDownloader
import app.bulls.downloadmanager.subtitle.ModelFile
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

/** A large part of the new APK, as tools/apk-parts.py describes it. */
class ApkPart(val offset: Long, val bytes: Long, val sha256: String)

/** A part of the new APK that is also in the installed one, where it begins at [source]. */
class KnownPart(val offset: Long, val bytes: Long, val source: Long)

/** Finds what the phone has already. Most of this app never changes between versions, such as FFmpeg and Python. */
object InstalledApk {
    private const val END = 0x06054b50
    private const val ENTRY = 0x02014b50
    private const val START = 0x04034b50
    private const val LONGEST_COMMENT = 65_535

    /** Reads up to the whole APK, so not for the main thread. An APK that cannot be read has nothing in common. */
    fun find(apk: File, parts: List<ApkPart>): List<KnownPart> {
        if (parts.isEmpty()) return emptyList()
        return try {
            RandomAccessFile(apk, "r").use { file -> find(file, parts) }
        } catch (_: IOException) {
            emptyList()
        }
    }

    private fun find(file: RandomAccessFile, parts: List<ApkPart>): List<KnownPart> {
        val sizes = parts.mapTo(HashSet()) { it.bytes }
        // Only parts of the right size are worth a closer look.
        val sources = entries(file).filter { it.second in sizes }.associate { (offset, bytes) -> sha256(file, offset, bytes) to offset }
        return parts.mapNotNull { part -> sources[part.sha256]?.let { KnownPart(part.offset, part.bytes, it) } }
    }

    /** Begin and length of everything in the APK, still packed. */
    private fun entries(file: RandomAccessFile): List<Pair<Long, Long>> {
        val tail = ByteArray(minOf(file.length(), 22L + LONGEST_COMMENT).toInt())
        file.seek(file.length() - tail.size)
        file.readFully(tail)
        val end = (tail.size - 22 downTo 0).firstOrNull { tail.int(it) == END } ?: throw IOException("No APK")
        val list = ByteArray(tail.int(end + 12).also { if (it < 0 || it > file.length()) throw IOException("No APK") })
        file.seek(tail.int(end + 16).toLong() and 0xFFFFFFFFL)
        file.readFully(list)
        val result = ArrayList<Pair<Long, Long>>()
        val header = ByteArray(30)
        var at = 0
        while (at + 46 <= list.size && list.int(at) == ENTRY) {
            val bytes = list.int(at + 20).toLong() and 0xFFFFFFFFL
            val start = list.int(at + 42).toLong() and 0xFFFFFFFFL
            file.seek(start)
            file.readFully(header)
            if (header.int(0) != START) throw IOException("No APK")
            result.add(start + 30 + header.short(26) + header.short(28) to bytes)
            at += 46 + list.short(at + 28) + list.short(at + 30) + list.short(at + 32)
        }
        return result
    }

    private fun sha256(file: RandomAccessFile, offset: Long, bytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        file.seek(offset)
        var left = bytes
        while (left > 0) {
            val count = file.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (count < 0) throw IOException("The APK ends too early.")
            digest.update(buffer, 0, count)
            left -= count
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun ByteArray.short(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.int(at: Int): Int = short(at) or (short(at + 2) shl 16)
}

/** The server sends only whole files, or the installed APK has gone. Then the usual download has to do it. */
class NoPartsException(message: String) : IOException(message)

/**
 * Puts the new APK together from the installed one and from the server, from the first byte to the last. What is on the
 * disk is always the true beginning of the new file, so after a break this goes on, and the usual download can go on too.
 */
class PartDownloader(private val http: OkHttpClient) {
    /** Call it on a thread that may wait. [onBytes] gets how much has come from the server so far. The result is not checked yet. */
    suspend fun fetch(file: ModelFile, known: List<KnownPart>, installed: File, folder: File, onBytes: (Long) -> Unit) {
        val part = File(folder, file.name + CheckedDownloader.PART)
        if (part.length() > file.bytes) part.delete()
        // GitHub sends every question on to another server. That address is good for the next parts as well.
        var direct: String? = null
        RandomAccessFile(part, "rw").use { output ->
            var at = output.length()
            output.seek(at)
            while (at < file.bytes) {
                val here = known.firstOrNull { at in it.offset until it.offset + it.bytes }
                if (here != null) {
                    copy(installed, here.source + at - here.offset, here.offset + here.bytes - at, output)
                    at = here.offset + here.bytes
                } else {
                    val end = known.filter { it.offset > at }.minOfOrNull { it.offset } ?: file.bytes
                    val before = at - known.sumOf { (at - it.offset).coerceIn(0, it.bytes) }
                    val start = at
                    fun count(done: Long) = onBytes(before + done)
                    direct = try {
                        load(direct ?: file.addresses.first(), start, end, file.bytes, output, ::count)
                    } catch (e: IOException) {
                        currentCoroutineContext().ensureActive()
                        // The short address is valid for some minutes only. The public one gives a new one.
                        if (direct == null || e is NoPartsException) throw e
                        at = output.filePointer
                        direct = null
                        continue
                    }
                    at = end
                }
            }
        }
    }

    private suspend fun copy(installed: File, from: Long, bytes: Long, output: RandomAccessFile) {
        val buffer = ByteArray(256 * 1024)
        try {
            RandomAccessFile(installed, "r").use { input ->
                input.seek(from)
                var left = bytes
                while (left > 0) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (count < 0) throw NoPartsException("The installed app has changed.")
                    output.write(buffer, 0, count)
                    left -= count
                }
            }
        } catch (e: java.io.FileNotFoundException) {
            throw NoPartsException("The installed app could not be read: ${e.message}")
        }
    }

    /** Writes the bytes from [start] to just before [end]. Gives back the address that really had them. */
    private suspend fun load(address: String, start: Long, end: Long, size: Long, output: RandomAccessFile, onBytes: (Long) -> Unit): String {
        val request = Request.Builder().url(address).header("Accept-Encoding", "identity").header("Range", "bytes=$start-${end - 1}").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered with ${response.code}.")
            if (response.code != 206 || response.header("Content-Range") != "bytes $start-${end - 1}/$size") throw NoPartsException("The server sends only the whole file.")
            val input = response.body.byteStream()
            val buffer = ByteArray(128 * 1024)
            var at = start
            while (at < end) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer, 0, minOf(end - at, buffer.size.toLong()).toInt())
                if (count < 0) throw IOException("The connection closed early.")
                output.write(buffer, 0, count)
                at += count
                onBytes(at - start)
            }
            return response.request.url.toString()
        }
    }
}
