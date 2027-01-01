package app.bulls.downloadmanager.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import app.bulls.downloadmanager.subtitle.SubtitleLine
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Looks for the words that belong to an audio file. Everything here runs away from the main thread. */
class LyricsFinder(private val context: Context) {
    private val resolver = context.contentResolver
    private val chosen = File(context.filesDir, "lyrics")

    /** Empty when there are none. What the user picked wins, then the file's own subtitles, then a file with the same name. */
    suspend fun find(item: PlayItem): List<SubtitleLine> = withContext(Dispatchers.IO) {
        val address = item.options.first().url
        val own = fileFor(address)
        if (own.exists()) read(Uri.fromFile(own)).let { if (it.isNotEmpty()) return@withContext it }
        for (subtitle in item.subtitles) read(Uri.parse(subtitle.uri)).let { if (it.isNotEmpty()) return@withContext it }
        for (neighbour in neighbours(Uri.parse(address))) read(neighbour).let { if (it.isNotEmpty()) return@withContext it }
        emptyList()
    }

    /** The user picked [file]. False when it holds no timed text. */
    suspend fun choose(item: PlayItem, file: Uri): Boolean = withContext(Dispatchers.IO) {
        val text = textOf(file) ?: return@withContext false
        if (LyricsParser.parse(text).isEmpty()) return@withContext false
        // A copy, because Android can take back the right to read the picked file.
        try {
            chosen.mkdirs()
            fileFor(item.options.first().url).writeText(text)
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun fileFor(address: String) =
        File(chosen, MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).take(16).joinToString("") { "%02x".format(it) } + ".txt")

    private fun read(address: Uri?): List<SubtitleLine> = address?.let(::textOf)?.let(LyricsParser::parse).orEmpty()

    private fun textOf(address: Uri): String? = try {
        resolver.openInputStream(address)?.use { input ->
            val bytes = ByteArray(LARGEST + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            // A picked film is no text. Reading all of it would fill the memory.
            if (size > LARGEST) null else decode(bytes, size)
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun decode(bytes: ByteArray, size: Int): String = when {
        size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, size - 2, Charsets.UTF_16LE)
        size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, size - 2, Charsets.UTF_16BE)
        else -> String(bytes, 0, size, Charsets.UTF_8)
    }

    /** Files with the same name and another ending. */
    private fun neighbours(audio: Uri): List<Uri> = try {
        when {
            audio.scheme == "file" -> audio.path?.let(::File)?.let { file -> ENDINGS.map { File(file.parentFile, "${file.nameWithoutExtension}.$it") }.filter { it.exists() }.map(Uri::fromFile) }.orEmpty()
            audio.scheme != "content" -> emptyList()
            DocumentsContract.isDocumentUri(context, audio) -> {
                // In a folder that the user opened for the app, the address holds the path.
                val path = DocumentsContract.getDocumentId(audio).substringBeforeLast('.')
                ENDINGS.map { DocumentsContract.buildDocumentUriUsingTree(audio, "$path.$it") }
            }
            else -> inMediaStore(audio)
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }

    /** Android shows an app only the text files that it has saved itself. Those are the ones that were downloaded here. */
    private fun inMediaStore(audio: Uri): List<Uri> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val columns = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
        val (name, folder) = resolver.query(audio, columns, null, null, null)?.use { rows ->
            if (rows.moveToFirst()) rows.getString(0) to rows.getString(1) else null
        } ?: return emptyList()
        val base = name?.substringBeforeLast('.') ?: return emptyList()
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val found = ArrayList<Pair<Uri, Boolean>>()
        for (ending in ENDINGS) {
            val filter = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            resolver.query(files, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH), filter, arrayOf("$base.$ending"), null)?.use { rows ->
                while (rows.moveToNext()) found.add(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL, rows.getLong(0)) to (rows.getString(1) == folder))
            }
        }
        // Lyrics that were downloaded alone can be in another folder, because this app sorts by type.
        return found.sortedByDescending { it.second }.map { it.first }
    }

    private companion object {
        val ENDINGS = listOf("lrc", "srt", "vtt")
        const val LARGEST = 2_000_000
    }
}
