package app.bulls.downloadmanager.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

enum class TaskStatus { QUEUED, RUNNING, PROCESSING, PAUSED, COMPLETED, FAILED }

/** HTTP = direct file, HLS = video stream, YTDLP = social link, CONVERT = saved video to MP3. */
enum class EngineKind { HTTP, HLS, YTDLP, CONVERT }

/** What to do when the folder already has a file with this name. */
enum class NameConflict { RENAME, OVERWRITE }

@Entity(tableName = "tasks")
data class DownloadTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val fileName: String,
    val engine: EngineKind,
    val status: TaskStatus = TaskStatus.QUEUED,
    /** yt-dlp format selector. For HLS, the address of a separate sound playlist or empty. */
    val formatSpec: String = "",
    /** mp4, mkv, webm, mp3 or m4a. */
    val container: String = "",
    val audioOnly: Boolean = false,
    val audioKbps: Int = 0,
    val playlistItem: Int = 0,
    val totalBytes: Long = -1,
    val downloadedBytes: Long = 0,
    val speed: Long = 0,
    val etaSeconds: Long = -1,
    val thumbnail: String? = null,
    /** The page or player that loaded the file, sent as the Referer. */
    val sourcePage: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val isPrivate: Boolean = false,
    val validator: String? = null,
    val outputUri: String? = null,
    val mimeType: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0,
    /** Goes into the Private Vault instead of the public Download folder. */
    @ColumnInfo(defaultValue = "0") val toVault: Boolean = false,
    /** The page the user was on, to open again when the link expires. [sourcePage] can be a player inside that page. */
    val pageUrl: String? = null,
    @ColumnInfo(defaultValue = "RENAME") val conflict: NameConflict = NameConflict.RENAME,
    /** The chosen subtitles, written by SubtitleChoice. Null for none. */
    val subtitle: String? = null,
    val subtitleUri: String? = null,
    /** Subtitles that this app made itself, written by MadeSubtitles. */
    val madeSubtitles: String? = null,
)

/** Language codes and file addresses, the newest first. One line each, such as "bn content://...". */
object MadeSubtitles {
    fun encode(files: Map<String, String>): String? = files.entries.joinToString("\n") { "${it.key} ${it.value}" }.ifEmpty { null }

    fun decode(text: String?): Map<String, String> =
        text.orEmpty().lines().filter { ' ' in it }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
}

@Entity(tableName = "segments", primaryKeys = ["taskId", "position"])
data class Segment(
    val taskId: Long,
    val position: Int,
    val startByte: Long,
    /** Inclusive. -1 when the server did not report a size. */
    val endByte: Long,
    val doneBytes: Long = 0,
)

@Entity(tableName = "bookmarks", indices = [Index(value = ["url"], unique = true)])
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "history", indices = [Index(value = ["url"], unique = true)])
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

/** [folded] is [query] in small letters, so the same words are there only once. */
@Entity(tableName = "searches")
data class SearchEntry(
    @PrimaryKey val folded: String,
    val query: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "saved_tabs")
data class SavedTab(
    @PrimaryKey val position: Int,
    val url: String,
    val title: String,
    val selected: Boolean,
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM tasks WHERE status IN ('QUEUED', 'RUNNING', 'PROCESSING') ORDER BY createdAt")
    fun observeActive(): Flow<List<DownloadTask>>

    @Query("SELECT COUNT(*) FROM tasks WHERE status = 'QUEUED'")
    suspend fun queuedCount(): Int

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): DownloadTask?

    @Insert
    suspend fun insert(task: DownloadTask): Long

    @Query("UPDATE tasks SET status = :status, error = :error, speed = 0, etaSeconds = -1 WHERE id = :id")
    suspend fun setStatus(id: Long, status: TaskStatus, error: String?)

    @Query("UPDATE tasks SET status = 'PAUSED', speed = 0, etaSeconds = -1 WHERE status IN ('QUEUED', 'RUNNING', 'PROCESSING')")
    suspend fun pauseAllActive()

    @Query("UPDATE tasks SET status = 'QUEUED', speed = 0, etaSeconds = -1 WHERE status IN ('RUNNING', 'PROCESSING')")
    suspend fun requeueInterrupted()

    @Query("UPDATE tasks SET downloadedBytes = :done, totalBytes = :total, speed = :speed, etaSeconds = :eta WHERE id = :id")
    suspend fun setProgress(id: Long, done: Long, total: Long, speed: Long, eta: Long)

    @Query("UPDATE tasks SET fileName = :fileName, mimeType = :mimeType, totalBytes = :total, validator = :validator WHERE id = :id")
    suspend fun setFileInfo(id: Long, fileName: String, mimeType: String?, total: Long, validator: String?)

    @Query(
        "UPDATE tasks SET status = 'COMPLETED', fileName = :fileName, mimeType = :mimeType, outputUri = :uri, " +
            "totalBytes = :size, downloadedBytes = :size, speed = 0, etaSeconds = -1, error = NULL, cookies = NULL, " +
            "finishedAt = :finishedAt, url = CASE WHEN isPrivate THEN '' ELSE url END, " +
            "sourcePage = CASE WHEN isPrivate THEN NULL ELSE sourcePage END, " +
            "pageUrl = CASE WHEN isPrivate THEN NULL ELSE pageUrl END, " +
            "subtitle = CASE WHEN isPrivate THEN NULL ELSE subtitle END, subtitleUri = :subtitleUri WHERE id = :id",
    )
    suspend fun complete(id: Long, fileName: String, mimeType: String, uri: String, subtitleUri: String?, size: Long, finishedAt: Long)

    /** A finished file got a new name. Its address, and those of its subtitles, can change with it. */
    @Query(
        "UPDATE tasks SET fileName = :fileName, title = :title, outputUri = :uri, subtitleUri = :subtitleUri, " +
            "madeSubtitles = :madeSubtitles WHERE id = :id",
    )
    suspend fun rename(id: Long, fileName: String, title: String, uri: String, subtitleUri: String?, madeSubtitles: String?)

    @Query("UPDATE tasks SET madeSubtitles = :files WHERE id = :id")
    suspend fun setMadeSubtitles(id: Long, files: String?)

    /** Puts a fresh link into a download whose old one stopped working. */
    @Query(
        "UPDATE tasks SET url = :url, engine = :engine, formatSpec = :formatSpec, container = :container, userAgent = :userAgent, " +
            "cookies = :cookies, sourcePage = :sourcePage, pageUrl = :pageUrl, validator = :validator WHERE id = :id",
    )
    suspend fun replaceLink(
        id: Long,
        url: String,
        engine: EngineKind,
        formatSpec: String,
        container: String,
        userAgent: String?,
        cookies: String?,
        sourcePage: String?,
        pageUrl: String?,
        validator: String?,
    )

    /** Removes list entries whose file was overwritten by a newer download. */
    @Query("DELETE FROM tasks WHERE outputUri = :uri AND id != :newId")
    suspend fun deleteOverwritten(uri: String, newId: Long)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SegmentDao {
    @Query("SELECT * FROM segments WHERE taskId = :taskId ORDER BY position")
    suspend fun load(taskId: Long): List<Segment>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(segments: List<Segment>)

    @Query("DELETE FROM segments WHERE taskId = :taskId")
    suspend fun clear(taskId: Long)

    @Transaction
    suspend fun replace(taskId: Long, segments: List<Segment>) {
        clear(taskId)
        save(segments)
    }
}

@Dao
interface BrowserDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun bookmarks(): Flow<List<Bookmark>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addBookmark(bookmark: Bookmark)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun removeBookmark(url: String)

    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 500")
    fun history(): Flow<List<HistoryEntry>>

    /** Every address of which the start page may show the icon. */
    @Query("SELECT url FROM history UNION SELECT url FROM bookmarks")
    suspend fun knownUrls(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addHistory(entry: HistoryEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addHistory(entries: List<HistoryEntry>)

    /** Some sites give a page its real name only after it has loaded. */
    @Query("UPDATE history SET title = :title WHERE url = :url")
    suspend fun nameHistory(url: String, title: String)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun removeHistory(id: Long)

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    /** 100 are kept. Older ones go when a new one comes. */
    @Query("SELECT * FROM searches ORDER BY timestamp DESC LIMIT 100")
    fun searches(): Flow<List<SearchEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSearch(entry: SearchEntry)

    @Query("DELETE FROM searches WHERE folded NOT IN (SELECT folded FROM searches ORDER BY timestamp DESC LIMIT 100)")
    suspend fun trimSearches()

    @Transaction
    suspend fun saveSearch(entry: SearchEntry) {
        addSearch(entry)
        trimSearches()
    }

    @Query("DELETE FROM searches WHERE folded = :folded")
    suspend fun removeSearch(folded: String)

    @Query("DELETE FROM searches")
    suspend fun clearSearches()

    @Query("SELECT * FROM saved_tabs ORDER BY position")
    suspend fun savedTabs(): List<SavedTab>

    @Query("DELETE FROM saved_tabs")
    suspend fun clearTabs()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTabs(tabs: List<SavedTab>)

    /** Both or none: when Android closes the app in between, the old list is still there. */
    @Transaction
    suspend fun replaceTabs(tabs: List<SavedTab>) {
        clearTabs()
        saveTabs(tabs)
    }

    /** The list shows 500 pages. Older ones only made every look into the history slower. */
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY visitedAt DESC LIMIT 500)")
    suspend fun trimHistory()
}

@Database(
    entities = [DownloadTask::class, Segment::class, Bookmark::class, HistoryEntry::class, SavedTab::class, SearchEntry::class],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun segments(): SegmentDao
    abstract fun browser(): BrowserDao

    companion object {
        /** Version 1 had no vault. Existing downloads stay as they are. */
        val ADD_VAULT = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN toVault INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Version 2 had no subtitles, link refresh or choice about equal names. */
        val ADD_DOWNLOAD_CHOICES = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN pageUrl TEXT")
                db.execSQL("ALTER TABLE tasks ADD COLUMN conflict TEXT NOT NULL DEFAULT 'RENAME'")
                db.execSQL("ALTER TABLE tasks ADD COLUMN subtitle TEXT")
                db.execSQL("ALTER TABLE tasks ADD COLUMN subtitleUri TEXT")
            }
        }

        /** Version 3 could not make subtitles itself. */
        val ADD_MADE_SUBTITLES = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN madeSubtitles TEXT")
            }
        }

        /** Version 4 did not remember searches. */
        val ADD_SEARCHES = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `searches` (`folded` TEXT NOT NULL, `query` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`folded`))")
            }
        }
    }
}
