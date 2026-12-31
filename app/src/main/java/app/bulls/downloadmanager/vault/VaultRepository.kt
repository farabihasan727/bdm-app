package app.bulls.downloadmanager.vault

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.MadeSubtitles
import app.bulls.downloadmanager.data.TaskDao
import app.bulls.downloadmanager.data.TaskStatus
import app.bulls.downloadmanager.download.FileCategory
import app.bulls.downloadmanager.download.StorageAndCategoryManager
import app.bulls.downloadmanager.extractor.SubtitleChoice
import app.bulls.downloadmanager.util.FileNames
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Entity(tableName = "vault")
data class VaultItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The name people see. The file itself has a random name. */
    val name: String,
    val storedName: String,
    val mimeType: String,
    val bytes: Long,
    val addedAt: Long = System.currentTimeMillis(),
)

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault ORDER BY addedAt DESC")
    fun observe(): Flow<List<VaultItem>>

    @Query("SELECT * FROM vault WHERE id = :id")
    suspend fun get(id: Long): VaultItem?

    @Query("SELECT storedName FROM vault")
    suspend fun storedNames(): List<String>

    @Insert
    suspend fun insert(item: VaultItem): Long

    @Query("UPDATE vault SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM vault WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [VaultItem::class], version = 1, exportSchema = false)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun items(): VaultDao
}

/**
 * Hidden videos. They live in the app's private folder, which other apps, the gallery and file managers cannot open.
 * Uninstalling the app or clearing its data deletes them.
 */
class VaultRepository(
    context: Context,
    private val dao: VaultDao,
    private val tasks: TaskDao,
    private val publisher: StorageAndCategoryManager,
    private val scope: CoroutineScope,
    private val tell: (String) -> Unit,
) {
    private val resolver = context.contentResolver
    private val folder = File(context.filesDir, "private_vault")
    private val lock = Mutex()
    private val busy = MutableStateFlow(false)

    val items: Flow<List<VaultItem>> = dao.observe()
    val isBusy: StateFlow<Boolean> = busy

    fun fileOf(item: VaultItem) = File(folder, item.storedName)

    suspend fun item(id: Long): VaultItem? = dao.get(id)

    /** [language] is set for subtitles that this app made itself. */
    class HiddenSubtitle(val file: File, val language: String?)

    /**
     * The subtitles of a hidden video, stored under its random name plus their own ending: "<name>.srt" came with the
     * video and "<name>.bn.srt" was made here. The newest of those comes first.
     */
    fun subtitlesOf(item: VaultItem): List<HiddenSubtitle> =
        folder.listFiles().orEmpty().filter { it.extension in SUBTITLES && it.name.startsWith("${item.storedName}.") }
            .map { HiddenSubtitle(it, it.nameWithoutExtension.removePrefix(item.storedName).removePrefix(".").ifEmpty { null }) }
            .sortedWith(compareBy<HiddenSubtitle> { it.language == null }.thenByDescending { it.file.lastModified() })

    suspend fun addSubtitle(item: VaultItem, language: String, text: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            // Moved out or deleted while the subtitles were being made.
            if (!fileOf(item).exists()) throw IOException("The video is no longer in the vault.")
            val part = File(folder, "${item.storedName}$PART")
            part.writeText(text)
            if (!part.renameTo(madeFile(item.storedName, language))) throw IOException("The phone's storage could not be written.")
        }
    }

    private fun madeFile(storedName: String, language: String) = File(folder, "$storedName.$language.srt")

    /** Moves a finished download straight into the vault, so it never touches public storage. */
    suspend fun store(file: File, name: String, mimeType: String, subtitle: File?) = withContext(Dispatchers.IO) {
        lock.withLock {
            prepareFolder()
            val target = newFile(name)
            if (!file.renameTo(target)) {
                file.copyTo(target)
                file.delete()
            }
            subtitle?.copyTo(File(folder, "${target.name}.${subtitle.extension}"), overwrite = true)
            dao.insert(VaultItem(name = name, storedName = target.name, mimeType = mimeType, bytes = target.length()))
        }
    }

    /** Moves a file from the public Download folder into the vault. */
    fun hide(task: DownloadTask) = work("The file could not be moved.") {
        val uri = task.outputUri ?: return@work
        prepareFolder()
        val target = newFile(task.fileName)
        val part = File(folder, target.name + PART)
        try {
            val input = resolver.openInputStream(Uri.parse(uri)) ?: throw IOException("The file is no longer in the Download folder.")
            input.use { from -> part.outputStream().use { from.copyTo(it, 256 * 1024) } }
            if (task.totalBytes > 0 && part.length() != task.totalBytes) throw IOException("The file could not be copied completely.")
            if (!part.renameTo(target)) throw IOException("The phone's storage could not be written.")
        } finally {
            part.delete()
        }
        val mimeType = task.mimeType ?: FileNames.mimeOf(task.fileName)
        dao.insert(VaultItem(name = task.fileName, storedName = target.name, mimeType = mimeType, bytes = target.length()))
        task.subtitleUri?.let { address ->
            val ending = SubtitleChoice.decode(task.subtitle)?.format?.name?.lowercase() ?: "srt"
            val text = try {
                resolver.openInputStream(Uri.parse(address))?.use { it.readBytes() }
            } catch (_: IOException) {
                null // Deleted by the user. The video matters more.
            }
            if (text != null) File(folder, "${target.name}.$ending").writeBytes(text)
            publisher.delete(address)
        }
        // The oldest first, so that the newest is also the newest file here.
        MadeSubtitles.decode(task.madeSubtitles).entries.reversed().forEach { (language, address) ->
            try {
                resolver.openInputStream(Uri.parse(address))?.use { from -> madeFile(target.name, language).outputStream().use { from.copyTo(it) } }
            } catch (_: IOException) {
                // Deleted by the user.
            }
            publisher.delete(address)
        }
        // The original goes only after the hidden copy is safe.
        val removed = publisher.delete(uri)
        tasks.delete(task.id)
        tell(if (removed) "Moved to Private Vault" else "Hidden, but Android kept the original. Delete it from your gallery.")
    }

    /** Moves a file back to the download folder, where the gallery can see it. */
    fun unhide(item: VaultItem) = work("The file could not be moved.") {
        val subtitles = subtitlesOf(item)
        val saved = publisher.publish(fileOf(item), item.name, item.mimeType, canDownloadAgain = false)
        val published = subtitles.map { subtitle ->
            val name = listOfNotNull(saved.name.substringBeforeLast('.'), subtitle.language, subtitle.file.extension).joinToString(".")
            subtitle.language to publisher.publish(subtitle.file, name, FileNames.mimeOf(name), category = FileCategory.of(saved.name, item.mimeType), canDownloadAgain = false).uri
        }
        dao.delete(item.id)
        tasks.insert(
            DownloadTask(
                url = "",
                title = saved.name.substringBeforeLast('.'),
                fileName = saved.name,
                engine = EngineKind.HTTP,
                status = TaskStatus.COMPLETED,
                totalBytes = item.bytes,
                downloadedBytes = item.bytes,
                outputUri = saved.uri,
                subtitleUri = published.firstOrNull { it.first == null }?.second,
                madeSubtitles = MadeSubtitles.encode(published.mapNotNull { (language, uri) -> language?.let { it to uri } }.toMap()),
                mimeType = item.mimeType,
                // Not now: the file is as old as it was before.
                finishedAt = item.addedAt,
            ),
        )
        tell(saved.note ?: "Moved back to your downloads")
    }

    /** Keeps the file type, whatever name is typed. */
    fun rename(item: VaultItem, title: String) = work("The name could not be changed.") {
        val extension = item.name.substringAfterLast('.', "")
        val base = title.trim().removeSuffix(".$extension")
        if (base.isNotEmpty()) dao.rename(item.id, FileNames.sanitize(if (extension.isEmpty()) base else "${base.replace('.', ' ')}.$extension"))
    }

    fun delete(item: VaultItem) = work("The file could not be deleted.") {
        val file = fileOf(item)
        if (file.exists() && !file.delete()) throw IOException("The file could not be deleted.")
        subtitlesOf(item).forEach { it.file.delete() }
        dao.delete(item.id)
    }

    /** If the phone switched off in the middle of a move, the file is listed again instead of being lost. */
    fun recover() = work(null) {
        val known = dao.storedNames().toSet()
        folder.listFiles().orEmpty().filter { it.isFile && it.name != NO_MEDIA && it.name !in known }.forEach { file ->
            if (file.name.endsWith(PART)) {
                file.delete()
            } else if (file.extension in SUBTITLES) {
                if (known.none { file.name.startsWith("$it.") }) file.delete()
            } else {
                val name = "Recovered video.${file.extension}"
                dao.insert(VaultItem(name = name, storedName = file.name, mimeType = FileNames.mimeOf(name), bytes = file.length()))
            }
        }
    }

    private fun work(failure: String?, action: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                busy.value = true
                try {
                    action()
                } catch (e: IOException) {
                    if (failure != null) tell(e.message ?: failure)
                } catch (_: SecurityException) {
                    if (failure != null) tell(failure)
                } finally {
                    busy.value = false
                }
            }
        }
    }

    private fun prepareFolder() {
        if (!folder.exists() && !folder.mkdirs()) throw IOException("The phone's storage could not be written.")
        File(folder, NO_MEDIA).createNewFile()
    }

    private fun newFile(name: String): File {
        val extension = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 } ?: "mp4"
        return File(folder, "${UUID.randomUUID()}.$extension")
    }

    private companion object {
        const val PART = ".part"
        const val NO_MEDIA = ".nomedia"
        val SUBTITLES = listOf("srt", "vtt")
    }
}
