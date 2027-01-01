package app.bulls.downloadmanager.capture

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import app.bulls.downloadmanager.BuildConfig
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Puts pictures into the gallery, and hands files to other apps. */
class PictureSaver(private val context: Context) {
    private val shared = File(context.cacheDir, "shared_pages")

    /** The names of the phone's folders, as the gallery shows them. */
    suspend fun save(picture: Bitmap, name: String) = withContext(Dispatchers.IO) {
        val (type, ending) = formatOf(picture)
        val file = fileName(name) + ending
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER)
            if (!folder.exists() && !folder.mkdirs()) throw IOException("The phone does not let Bull Browser Beta save pictures. Allow storage for it in the phone's settings.")
            val target = File(folder, file)
            target.outputStream().use { write(picture, it) }
            MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(type), null)
            return@withContext
        }
        val table = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val row = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(table, row) ?: throw IOException("The picture could not be saved.")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("The picture could not be saved.")).use { write(picture, it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null) // Half a picture helps nobody.
            throw e
        }
        Unit
    }

    /** What Android's share menu gets. */
    suspend fun share(picture: Bitmap, name: String): Intent {
        val (type, ending) = formatOf(picture)
        return share(fileName(name) + ending, type) { write(picture, it) }
    }

    suspend fun share(file: String, type: String, fill: (OutputStream) -> Unit): Intent = withContext(Dispatchers.IO) {
        // Only the last one is kept. The other app has read the one before long ago.
        shared.deleteRecursively()
        if (!shared.mkdirs()) throw IOException("The phone's storage could not be written.")
        val target = File(shared, file)
        target.outputStream().use(fill)
        val uri: Uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", target)
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
    }

    /** Letters stay sharp in a PNG. For a very long picture it would take ages and a lot of room. */
    private fun formatOf(picture: Bitmap) = if (picture.height <= LONG) "image/png" to ".png" else "image/jpeg" to ".jpg"

    private fun write(picture: Bitmap, out: OutputStream) {
        val format = if (picture.height <= LONG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        if (!picture.compress(format, 92, out)) throw IOException("The picture could not be saved.")
    }

    private fun fileName(name: String) = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { "Page" } + " " + System.currentTimeMillis() / 1000

    private companion object {
        const val FOLDER = "Bull Browser"
        const val LONG = 5_000
    }
}
