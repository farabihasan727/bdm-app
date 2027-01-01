package app.bulls.downloadmanager.download

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.TaskStatus
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.util.formatDuration
import app.bulls.downloadmanager.vault.VaultItem
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything "File info" shows at once. What is inside the file comes later, see [FileInspector.content]. */
data class FileDetails(
    val name: String,
    /** Such as "Video • MP4". */
    val kind: String,
    val mimeType: String,
    val bytes: Long,
    val timeTitle: String,
    val time: Long,
    /** "Internal storage", "SD card" or "Private Vault". */
    val place: String,
    /** Null for the vault, whose files have no path that anyone else could open. */
    val path: String?,
    val exists: Boolean,
    val source: String?,
)

/** Looks at finished files for "File info". Nothing here runs on the thread that draws the screen. */
class FileInspector(private val context: Context, private val storage: StorageAndCategoryManager) {

    suspend fun details(task: DownloadTask): FileDetails = withContext(Dispatchers.IO) {
        val location = storage.locate(task.outputUri.orEmpty(), task.fileName, task.finishedAt)
        FileDetails(
            name = task.fileName,
            kind = FileFacts.kind(task),
            mimeType = task.mimeType ?: FileNames.mimeOf(task.fileName),
            bytes = if (location.bytes >= 0) location.bytes else task.totalBytes,
            timeTitle = "Downloaded on",
            time = if (task.finishedAt > 0) task.finishedAt else task.createdAt,
            place = if (location.isOnCard) "SD card" else "Internal storage",
            path = location.path,
            exists = location.exists,
            source = FileFacts.source(task),
        )
    }

    suspend fun details(item: VaultItem, file: File): FileDetails = withContext(Dispatchers.IO) {
        FileDetails(
            name = item.name,
            kind = FileFacts.kind(asTask(item)),
            mimeType = item.mimeType,
            bytes = if (file.exists()) file.length() else item.bytes,
            timeTitle = "In the vault since",
            time = item.addedAt,
            place = "Private Vault",
            path = null,
            exists = file.exists(),
            source = null,
        )
    }

    /** What is in the file, as pairs of title and value. Empty when there is nothing to tell or it cannot be read. */
    suspend fun content(task: DownloadTask): List<Pair<String, String>> = read(TypeFilter.of(task), Uri.parse(task.outputUri.orEmpty()))

    suspend fun content(item: VaultItem, file: File): List<Pair<String, String>> = read(TypeFilter.of(asTask(item)), Uri.fromFile(file))

    private fun asTask(item: VaultItem) = DownloadTask(
        url = "", title = item.name, fileName = item.name, engine = EngineKind.HTTP, status = TaskStatus.COMPLETED, mimeType = item.mimeType,
    )

    private suspend fun read(type: TypeFilter?, uri: Uri): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            when (type) {
                TypeFilter.VIDEOS -> media(uri, isVideo = true)
                TypeFilter.MUSIC -> media(uri, isVideo = false)
                TypeFilter.PHOTOS -> photo(uri)
                TypeFilter.SUBTITLES -> context.contentResolver.openInputStream(uri)?.use { FileFacts.subtitles(firstPart(it)) }.orEmpty()
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList() // Damaged, unusual or gone. The rest of the information is still right.
        }
    }

    private fun media(uri: Uri, isVideo: Boolean): List<Pair<String, String>> {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            fun number(key: Int) = reader.extractMetadata(key)?.toLongOrNull() ?: 0L
            val seconds = number(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000
            val size = if (isVideo) {
                FileFacts.resolution(
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                )
            } else {
                null
            }
            val bitrate = number(MediaMetadataRetriever.METADATA_KEY_BITRATE) / 1000
            return listOfNotNull(
                size?.let { "Resolution" to it },
                if (seconds > 0) "Duration" to formatDuration(seconds) else null,
                if (!isVideo && bitrate > 0) "Bitrate" to "$bitrate kbps" else null,
            )
        } finally {
            reader.release()
        }
    }

    private fun photo(uri: Uri): List<Pair<String, String>> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        return listOfNotNull(FileFacts.resolution(options.outWidth.toLong(), options.outHeight.toLong(), 0)?.let { "Resolution" to it })
    }

    /** Subtitles are small. Something much larger is no subtitle, and must not fill the memory. */
    private fun firstPart(input: InputStream): ByteArray {
        val buffer = ByteArray(FileFacts.LARGEST_TEXT)
        var size = 0
        while (size < buffer.size) {
            val count = input.read(buffer, size, buffer.size - size)
            if (count < 0) break
            size += count
        }
        return buffer.copyOf(size)
    }
}

/** The parts that only work with numbers and text. */
object FileFacts {
    const val LARGEST_TEXT = 4 * 1024 * 1024

    fun kind(task: DownloadTask): String {
        val extension = FileNames.extensionOf(task.fileName).uppercase()
        val label = when (TypeFilter.of(task)) {
            TypeFilter.COMPRESSED -> "Compressed"
            TypeFilter.DOCUMENTS -> "Document"
            TypeFilter.MUSIC -> "Audio"
            TypeFilter.VIDEOS -> "Video"
            TypeFilter.SUBTITLES -> "Subtitle"
            TypeFilter.PHOTOS -> "Photo"
            else -> if (extension in setOf("APK", "XAPK", "APKS", "APKM")) "App" else "File"
        }
        return if (extension.isEmpty()) label else "$label • $extension"
    }

    /** The page is more useful than the address of the file, which often works only once. Never for incognito. */
    fun source(task: DownloadTask): String? =
        if (task.isPrivate) null else listOfNotNull(task.pageUrl, task.url).firstOrNull { it.startsWith("http://") || it.startsWith("https://") }

    /** "124.8 MB (130,862,284 bytes)" */
    fun size(bytes: Long): String = when {
        bytes < 0 -> "Unknown"
        bytes < 1024 -> "$bytes bytes"
        else -> "${precise(bytes)} (${String.format(Locale.US, "%,d", bytes)} bytes)"
    }

    /** One digit after the point, also for sizes that the list shows without it. */
    private fun precise(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024)
        return if (mb in 1.0..<1024.0) String.format(Locale.US, "%.1f MB", mb) else formatBytes(bytes)
    }

    /** "30 Dec 2026, 10:54 PM", in the time zone of the phone. */
    fun time(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH).format(Instant.ofEpochMilli(millis).atZone(zone))

    /** Phones film upright by turning a wide picture, so the two numbers change places. */
    fun resolution(width: Long, height: Long, rotation: Long): String? = when {
        width <= 0 || height <= 0 -> null
        rotation % 180 == 90L -> "$height × $width"
        else -> "$width × $height"
    }

    fun subtitles(bytes: ByteArray): List<Pair<String, String>> {
        if (bytes.isEmpty()) return emptyList()
        val (encoding, text) = decode(bytes)
        val more = if (bytes.size >= LARGEST_TEXT) "more than " else ""
        val cues = text.lineSequence().count { "-->" in it }
        return listOfNotNull(
            "Encoding" to encoding,
            if (cues > 0) "Subtitles" to "$more$cues" else null,
            "Lines of text" to "$more${text.trimEnd().lines().size}",
        )
    }

    private fun decode(bytes: ByteArray): Pair<String, String> {
        fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
        if (starts(0xFF, 0xFE)) return "UTF-16" to String(bytes, Charsets.UTF_16LE)
        if (starts(0xFE, 0xFF)) return "UTF-16" to String(bytes, Charsets.UTF_16BE)
        // A cut in the middle of a letter at the very end is no mistake of the file.
        val whole = if (bytes.size < LARGEST_TEXT) bytes.size else bytes.size - 4
        val strict = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        return try {
            "UTF-8" to strict.decode(ByteBuffer.wrap(bytes, 0, whole)).toString()
        } catch (_: CharacterCodingException) {
            "Older encoding, not UTF-8" to String(bytes, Charsets.ISO_8859_1)
        }
    }
}
