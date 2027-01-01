package app.bulls.downloadmanager.download

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.NameConflict
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.util.FileNames
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The folder a file belongs in, judged by its type. */
enum class FileCategory(val folder: String, private val extensions: Set<String>) {
    VIDEOS("Videos", setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "flv", "ts")),
    MUSIC("Music", setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")),
    DOCUMENTS("Documents", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv")),
    APKS("APKs", setOf("apk", "xapk", "apks", "apkm")),
    COMPRESSED("Compressed", setOf("zip", "rar", "7z", "tar", "gz")),
    IMAGES("Images", setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "avif")),
    OTHERS("Others", emptySet());

    companion object {
        fun of(fileName: String, mimeType: String?): FileCategory {
            val extension = FileNames.extensionOf(fileName).lowercase()
            entries.firstOrNull { extension in it.extensions }?.let { return it }
            return when (mimeType?.substringBefore('/')) {
                "video" -> VIDEOS
                "audio" -> MUSIC
                "image" -> IMAGES
                else -> OTHERS
            }
        }
    }
}

/** A finished file. [replaced] is the address of the file it overwrote, [note] tells the user about a detour. */
data class SavedFile(val uri: String, val name: String, val replaced: String? = null, val note: String? = null)

/** Free space in bytes where files are saved and where they are put together first. -1 when Android does not say. */
data class FreeSpace(val target: Long, val working: Long)

/** Compares a download with the free space. [short] is null when it fits. */
data class SpaceCheck(val available: Long, val short: Shortage?) {
    enum class Shortage { TARGET, WORKING }

    companion object {
        const val SPARE = 100L * 1024 * 1024

        /**
         * [reserved] is what running downloads still need. [joined] files need room twice for a moment, because picture
         * and sound are merged into a new file before the parts are deleted.
         */
        fun of(free: FreeSpace, size: Long, joined: Boolean, reserved: Long = 0): SpaceCheck {
            val short = when {
                size <= 0 -> null
                free.target in 0 until size + reserved + SPARE -> Shortage.TARGET
                free.working in 0 until size * (if (joined) 2 else 1) + reserved + SPARE -> Shortage.WORKING
                else -> null
            }
            return SpaceCheck(free.target, short)
        }
    }
}

/**
 * Decides where finished files go and puts them there: Download/BDM through MediaStore, or a folder the user picked,
 * which can be on an SD card.
 */
class StorageAndCategoryManager(private val context: Context, private val settings: SettingsStore) {
    private val resolver: ContentResolver = context.contentResolver

    /** A file to publish. When space is tight, one that can be downloaded again is moved in pieces instead of copied. */
    private class Original(val file: File, val mayMoveInPieces: Boolean)

    /** One folder that can hold files. */
    private interface Place {
        /** On the phone's own storage, where the working copy also is. */
        val onPhone: Boolean
        fun taken(name: String): Boolean
        fun put(file: Original, name: String, mimeType: String, overwrite: Boolean): SavedFile
    }

    /** The working copy is already partly gone, so trying another folder is no use. */
    private class MoveFailed(cause: Exception) : IOException("The file could not be moved. There was too little free space. Retry after making room.", cause)

    /**
     * Moves [file] to the chosen folder. [category] overrides the type folder, so subtitles land next to their video.
     * [beside] is the address of that video: one from before version 3.3 is still in the old folder.
     */
    suspend fun publish(
        file: File,
        fileName: String,
        mimeType: String,
        conflict: NameConflict = NameConflict.RENAME,
        category: FileCategory = FileCategory.of(fileName, mimeType),
        canDownloadAgain: Boolean = true,
        beside: String? = null,
    ): SavedFile = withContext(Dispatchers.IO) {
        val config = settings.flow.first()
        val source = Original(file, canDownloadAgain)
        val chosen = config.saveFolder
        val saved = if (chosen == null) {
            val folder = if (beside != null && isInOldFolder(Uri.parse(beside))) OLD_FOLDER else FOLDER
            put(publicPlace(config, category, folder), source, fileName, mimeType, conflict)
        } else {
            try {
                put(treePlace(Uri.parse(chosen), config, category), source, fileName, mimeType, conflict)
            } catch (e: MoveFailed) {
                throw e
            } catch (_: Exception) {
                // The SD card is out, full, or the folder is gone. The finished file must not be lost.
                put(publicPlace(config, category), source, fileName, mimeType, conflict)
                    .copy(note = "Your folder could not be used, so this was saved in $DEFAULT_FOLDER")
            }
        }
        file.delete()
        saved
    }

    /** True when the folder for this kind of file already has one with the same name. */
    suspend fun isTaken(fileName: String): Boolean = withPlace(fileName) { it.taken(fileName) } ?: false

    /** The first free name: video.mp4, video (1).mp4, video (2).mp4 and so on. */
    suspend fun freeName(fileName: String): String = withPlace(fileName) { freeName(it, fileName) } ?: fileName

    private suspend fun <T> withPlace(fileName: String, action: (Place) -> T): T? = withContext(Dispatchers.IO) {
        val config = settings.flow.first()
        val category = FileCategory.of(fileName, FileNames.mimeOf(fileName))
        try {
            action(config.saveFolder?.let { treePlace(Uri.parse(it), config, category) } ?: publicPlace(config, category))
        } catch (_: Exception) {
            null // Only a preview. Saving checks again and has its own way out.
        }
    }

    private fun freeName(place: Place, name: String): String {
        if (!place.taken(name)) return name
        return generateSequence(1) { it + 1 }.map { FileNames.numbered(name, it) }.first { !place.taken(it) }
    }

    private fun put(place: Place, file: Original, name: String, mimeType: String, conflict: NameConflict): SavedFile {
        val overwrite = conflict == NameConflict.OVERWRITE
        return place.put(file, if (overwrite) name else freeName(place, name), mimeType, overwrite)
    }

    // region Free space

    suspend fun freeSpace(toVault: Boolean = false): FreeSpace = withContext(Dispatchers.IO) {
        val working = freeOn(context.filesDir)
        val tree = settings.flow.first().saveFolder?.takeIf { !toVault }?.let(Uri::parse)
        FreeSpace(if (tree == null || isOnPhone(tree)) working else freeOn(File("/storage/${volumeOf(tree)}")), working)
    }

    private fun freeOn(folder: File): Long = try {
        StatFs(folder.path).availableBytes
    } catch (_: IllegalArgumentException) {
        -1L
    }

    // endregion

    // region The folder the user picked

    /** Remembers a folder from Android's picker. Returns false when it is not on the phone or an SD card. */
    suspend fun chooseFolder(tree: Uri): Boolean {
        if (tree.authority != PHONE_FILES) return false
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(tree, access)
        } catch (_: SecurityException) {
            return false
        }
        // The permission for the old folder is kept: files that were saved there can still be opened from the list.
        settings.setSaveFolder(tree.toString())
        return true
    }

    /**
     * Versions before 3.3 saved in Download/BULLS. Once, whoever still has that folder gets Download/BDM for new files.
     * A folder that the user picked anywhere else stays. No file is moved, and every old file keeps its address.
     */
    suspend fun leaveOldFolder() = withContext(Dispatchers.IO) {
        val config = settings.flow.first()
        if (config.newFolderSince > 0) return@withContext
        val isOld = config.saveFolder?.let { isOldFolder(Uri.parse(it)) } == true
        // The permission for it is kept, because its files are still in the list.
        settings.startNewFolder(System.currentTimeMillis(), forgetsChosen = isOld)
        if (config.saveFolder != null && !isOld) return@withContext
        try {
            // Only so that "Open folder" has something to show. The first download makes it too, if this is not allowed.
            @Suppress("DEPRECATION")
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER).mkdirs()
        } catch (_: RuntimeException) {
            // Some phones refuse it loudly.
        }
    }

    private fun isOldFolder(tree: Uri): Boolean = try {
        DocumentsContract.getTreeDocumentId(tree).trimEnd('/').equals("$PRIMARY:$OLD_DEFAULT_FOLDER", ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun isInOldFolder(file: Uri): Boolean = try {
        (ownFile(file)?.path ?: mediaPath(file))?.contains("/$OLD_DEFAULT_FOLDER/", ignoreCase = true) == true
    } catch (_: Exception) {
        false
    }

    fun folderLabel(config: AppSettings): String {
        val id = config.saveFolder?.let { DocumentsContract.getTreeDocumentId(Uri.parse(it)) } ?: return DEFAULT_FOLDER
        val path = id.substringAfter(':')
        return listOf(if (id.substringBefore(':') == PRIMARY) "Phone" else "SD card", path).filter { it.isNotEmpty() }.joinToString("/")
    }

    /** The folder as file managers write it, such as /storage/emulated/0/Download/BDM. */
    fun fullPath(config: AppSettings): String = pathOf(folderId(config))

    /** "primary:Download/a.mp4" becomes /storage/emulated/0/Download/a.mp4, and "1A2B-3C4D:a.mp4" /storage/1A2B-3C4D/a.mp4. */
    @Suppress("DEPRECATION")
    private fun pathOf(id: String): String {
        val volume = id.substringBefore(':')
        val path = id.substringAfter(':', "")
        val root = if (volume == PRIMARY) Environment.getExternalStorageDirectory().path else "/storage/$volume"
        return if (path.isEmpty()) root else "$root/$path"
    }

    /** Asks the phone's file manager to show the folder. Not every phone has one that can. */
    fun openFolderIntent(config: AppSettings): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(DocumentsContract.buildDocumentUri(PHONE_FILES, folderId(config)), DocumentsContract.Document.MIME_TYPE_DIR)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The volume and the path in it, such as "primary:Download/BDM". */
    private fun folderId(config: AppSettings): String =
        config.saveFolder?.let { DocumentsContract.getTreeDocumentId(Uri.parse(it)) } ?: "$PRIMARY:$DEFAULT_FOLDER"

    private fun volumeOf(tree: Uri) = DocumentsContract.getTreeDocumentId(tree).substringBefore(':')
    private fun isOnPhone(tree: Uri) = volumeOf(tree) == PRIMARY

    private fun treePlace(tree: Uri, config: AppSettings, category: FileCategory): Place {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return object : Place {
            override val onPhone = isOnPhone(tree)
            // Looked up only: the folder is made when the first file arrives.
            private var folder: Uri? = if (config.sortByType) child(tree, root, category.folder) else root

            override fun taken(name: String) = folder?.let { child(tree, it, name) } != null

            override fun put(file: Original, name: String, mimeType: String, overwrite: Boolean): SavedFile {
                val target = folder ?: create(root, DocumentsContract.Document.MIME_TYPE_DIR, category.folder).also { folder = it }
                val old = if (overwrite) child(tree, target, name) else null
                // The neutral type stops Android from adding a second ending to the name.
                val created = create(target, UNKNOWN_TYPE, if (old == null) name else "$name.part")
                try {
                    write(file, created, onPhone)
                } catch (e: Exception) {
                    deleteQuietly(created)
                    throw e
                }
                if (old == null) return SavedFile(created.toString(), nameOf(created) ?: name)
                DocumentsContract.deleteDocument(resolver, old)
                val renamed = DocumentsContract.renameDocument(resolver, created, name) ?: created
                return SavedFile(renamed.toString(), nameOf(renamed) ?: name, replaced = old.toString())
            }
        }
    }

    private fun create(parent: Uri, type: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, parent, type, name) ?: throw IOException("The chosen folder did not accept the file.")

    /** Finds a file or folder by name. SD cards treat capital and small letters as equal. */
    private fun child(tree: Uri, parent: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        resolver.query(children, columns, null, null, null)?.use { rows ->
            while (rows.moveToNext()) {
                if (rows.getString(1).equals(name, ignoreCase = true)) return DocumentsContract.buildDocumentUriUsingTree(tree, rows.getString(0))
            }
        }
        return null
    }

    // endregion

    // region Download/BDM

    private fun publicPlace(config: AppSettings, category: FileCategory, base: String = FOLDER): Place {
        val folder = if (config.sortByType) "$base/${category.folder}" else base
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStorePlace(folder) else FolderPlace(folder)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private inner class MediaStorePlace(folder: String) : Place {
        override val onPhone = true
        private val path = "${Environment.DIRECTORY_DOWNLOADS}/$folder/"

        private fun find(name: String): Uri? {
            val table = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val filter = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
            return resolver.query(table, arrayOf(MediaStore.MediaColumns._ID), filter, arrayOf(name, path), null)?.use { rows ->
                if (rows.moveToFirst()) Uri.withAppendedPath(table, rows.getLong(0).toString()) else null
            }
        }

        override fun taken(name: String) = find(name) != null

        override fun put(file: Original, name: String, mimeType: String, overwrite: Boolean): SavedFile {
            val old = if (overwrite) find(name) else null
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, path)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Android did not allow saving to the Download folder.")
            try {
                write(file, uri, onPhone)
                // The old file goes only when the new one is complete.
                if (old != null) resolver.delete(old, null, null)
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            // Android picks another name itself when a file that this app cannot see has the same one.
            return SavedFile(uri.toString(), nameOf(uri) ?: name, replaced = old?.toString())
        }
    }

    /** Android 8 and 9. */
    @Suppress("DEPRECATION")
    private inner class FolderPlace(path: String) : Place {
        override val onPhone = true
        private val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), path)

        override fun taken(name: String) = File(folder, name).exists()

        override fun put(file: Original, name: String, mimeType: String, overwrite: Boolean): SavedFile {
            if (!folder.exists() && !folder.mkdirs()) {
                throw IOException("Allow storage access for this app in Android settings, then retry.")
            }
            val target = File(folder, name)
            val part = File(folder, "$name.part")
            val replaces = overwrite && target.exists()
            try {
                if (mustCopy(file, true)) {
                    file.file.copyTo(part, overwrite = true)
                } else {
                    moveInPieces(file.file) { RandomAccessFile(part, "rw").channel }
                }
                if (replaces) target.delete()
                if (!part.renameTo(target)) throw IOException("The phone's storage could not be written.")
            } catch (e: Exception) {
                part.delete()
                throw e
            }
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", target).toString()
            return SavedFile(uri, name, replaced = uri.takeIf { replaces })
        }
    }

    // endregion

    // region Writing

    /** The normal way. Moving in pieces is only for a phone that is almost full, because it cannot be undone. */
    private fun mustCopy(original: Original, onPhone: Boolean) = !onPhone || !original.mayMoveInPieces ||
        freeOn(context.filesDir).let { it < 0 || it >= original.file.length() + SpaceCheck.SPARE / 2 }

    private fun write(original: Original, target: Uri, onPhone: Boolean) {
        if (mustCopy(original, onPhone)) {
            val output = resolver.openOutputStream(target) ?: throw IOException("The folder could not be opened.")
            output.use { out -> original.file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            return
        }
        moveInPieces(original.file) {
            val descriptor = resolver.openFileDescriptor(target, "rw") ?: throw IOException("The folder could not be opened.")
            ParcelFileDescriptor.AutoCloseOutputStream(descriptor).channel
        }
    }

    private fun moveInPieces(file: File, open: () -> FileChannel) {
        val channel = open()
        // Under this name a half-moved file is never mistaken for a finished one after a restart.
        val moving = File(file.parentFile, MOVING)
        if (!file.renameTo(moving)) throw IOException("The phone's storage could not be written.")
        try {
            channel.use { PieceMover.move(moving, it) }
        } catch (e: IOException) {
            moving.delete()
            throw MoveFailed(e)
        }
    }

    // endregion

    // region Finished files

    suspend fun nameOf(uri: String): String? = withContext(Dispatchers.IO) { nameOf(Uri.parse(uri)) }

    private fun nameOf(uri: Uri): String? = try {
        // MediaStore and document providers use the same column name.
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    /** Returns false when Android did not allow it or the file was already gone. */
    fun delete(uri: String): Boolean = deleteQuietly(Uri.parse(uri))

    private fun deleteQuietly(uri: Uri): Boolean = try {
        if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(resolver, uri) else resolver.delete(uri, null, null) > 0
    } catch (_: Exception) {
        false
    }

    // region Renaming and looking up finished files

    /** Another file in the same folder already has the name. */
    class NameTaken : IOException("A file with this name is already there.")

    /** True when renaming [uri] to [newName] would meet another file. */
    suspend fun isNameTaken(uri: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        try {
            hasTwin(Uri.parse(uri), newName)
        } catch (_: Exception) {
            false // Only a preview. Renaming checks again.
        }
    }

    /** Gives a finished file a new name in its folder. Never overwrites another one. [SavedFile.uri] can be a new address. */
    suspend fun rename(uri: String, newName: String): SavedFile = withContext(Dispatchers.IO) {
        val source = Uri.parse(uri)
        try {
            if (hasTwin(source, newName)) throw NameTaken()
            val file = ownFile(source)
            when {
                file != null -> renameFile(file, newName)
                DocumentsContract.isDocumentUri(context, source) -> {
                    val renamed = DocumentsContract.renameDocument(resolver, source, newName) ?: source
                    SavedFile(renamed.toString(), nameOf(renamed) ?: newName)
                }
                else -> {
                    val change = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
                    if (resolver.update(source, change, null, null) == 0) throw IOException(GONE)
                    // Android picks another name itself when a file that this app cannot see has the same one.
                    SavedFile(uri, nameOf(source) ?: newName)
                }
            }
        } catch (e: IOException) {
            throw if (e is java.io.FileNotFoundException) IOException(GONE, e) else e
        } catch (e: SecurityException) {
            throw IOException("Android did not allow renaming this file. It may have been saved before the app was installed again.", e)
        } catch (e: RuntimeException) {
            throw IOException("The file could not be renamed.", e)
        }
    }

    private fun renameFile(file: File, newName: String): SavedFile {
        if (!file.exists()) throw IOException(GONE)
        val target = File(file.parentFile, newName)
        if (!file.renameTo(target)) throw IOException("The file could not be renamed. Allow storage access for this app in Android settings.")
        // The gallery forgets the old name and learns the new one.
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath, target.absolutePath), null, null)
        return SavedFile(FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", target).toString(), newName)
    }

    private fun hasTwin(uri: Uri, name: String): Boolean {
        val file = ownFile(uri)
        if (file != null) return isOther(file, name)
        if (DocumentsContract.isDocumentUri(context, uri)) {
            val id = DocumentsContract.getDocumentId(uri)
            val parent = if ('/' in id) id.substringBeforeLast('/') else id.substringBefore(':') + ":"
            val twin = child(uri, DocumentsContract.buildDocumentUriUsingTree(uri, parent), name) ?: return false
            return DocumentsContract.getDocumentId(twin) != id
        }
        // MediaStore, from Android 10 on.
        val folder = resolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (folder != null) {
            val filter = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns._ID} != ?"
            val others = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID), filter, arrayOf(name, folder, uri.lastPathSegment.orEmpty()), null)
            if (others?.use { it.moveToFirst() } == true) return true
        }
        return mediaPath(uri)?.let { isOther(File(it), name) } ?: false
    }

    /** The phone's storage sees capital and small letters as equal, so "A.mp4" and "a.mp4" can be the file itself. */
    private fun isOther(file: File, name: String) = !file.name.equals(name, ignoreCase = true) && File(file.parentFile, name).exists()

    /** The file behind an address that this app made itself, on Android 8 and 9. */
    @Suppress("DEPRECATION")
    private fun ownFile(uri: Uri): File? {
        if (uri.scheme == "file") return uri.path?.let(::File)
        if (uri.authority != "${BuildConfig.APPLICATION_ID}.files") return null
        // The first part is the name from res/xml/file_paths.xml, which stands for the Download folder.
        return File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), uri.pathSegments.drop(1).joinToString("/"))
    }

    @Suppress("DEPRECATION") // Still filled in on every Android version, and the only exact answer.
    private fun mediaPath(uri: Uri): String? = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Where a finished file is, as people read it. [exists] is false when another app has deleted or moved it. */
    data class Location(val path: String, val exists: Boolean, val bytes: Long) {
        val isOnCard: Boolean get() = path.startsWith("/storage/") && !path.startsWith("/storage/emulated/") && !path.startsWith("/storage/self/")
    }

    /** [savedAt] is when the download ended. It only matters for a file that Android no longer knows. */
    suspend fun locate(uri: String, fileName: String, savedAt: Long): Location = withContext(Dispatchers.IO) {
        val source = Uri.parse(uri)
        val path = try {
            ownFile(source)?.absolutePath
                ?: if (DocumentsContract.isDocumentUri(context, source)) pathOf(DocumentsContract.getDocumentId(source)) else mediaPath(source)
        } catch (_: Exception) {
            null
        }
        val bytes = try {
            // Opening is the only sure test: Android can still list a file that is gone.
            resolver.openAssetFileDescriptor(source, "r")?.use { it.length }
        } catch (_: Exception) {
            null
        }
        // Android has forgotten the file. It was in this folder.
        val lastKnown = path ?: run {
            val folder = if (savedAt in 1 until settings.flow.first().newFolderSince) OLD_DEFAULT_FOLDER else DEFAULT_FOLDER
            "${pathOf("$PRIMARY:$folder")}/$fileName"
        }
        Location(lastKnown, bytes != null, bytes ?: -1L)
    }

    // endregion

    fun openIntent(uri: String, mimeType: String?): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(uri), mimeType ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun shareIntent(uri: String, mimeType: String?): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType ?: "*/*")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    // endregion

    companion object {
        const val DEFAULT_FOLDER = "Download/BDM"

        /** Where versions before 3.3 saved. What is in there stays there and keeps working through its own address. */
        private const val OLD_DEFAULT_FOLDER = "Download/BULLS"

        /** Name of a file while it is moved. Leftovers with this name are incomplete. */
        const val MOVING = "moving"
        private const val FOLDER = "BDM"
        private const val OLD_FOLDER = "BULLS"
        private const val PRIMARY = "primary"
        private const val GONE = "The file is no longer there. It was deleted or moved."
        private const val PHONE_FILES = "com.android.externalstorage.documents"
        private const val UNKNOWN_TYPE = "application/octet-stream"
    }
}

/**
 * Moves a large file without needing room for a second copy: the last piece is copied and then cut off the original,
 * again and again until nothing is left.
 */
object PieceMover {
    fun move(source: File, target: FileChannel, piece: Long = 32L * 1024 * 1024) {
        RandomAccessFile(source, "rw").use { from ->
            var end = from.length()
            while (end > 0) {
                val start = (end - piece).coerceAtLeast(0)
                target.position(start)
                var copied = 0L
                while (copied < end - start) {
                    val count = from.channel.transferTo(start + copied, end - start - copied, target)
                    if (count <= 0) throw IOException("The file could not be copied.")
                    copied += count
                }
                target.force(false)
                from.setLength(start)
                end = start
            }
        }
        source.delete()
    }
}
