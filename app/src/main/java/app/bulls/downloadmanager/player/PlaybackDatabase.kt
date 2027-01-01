package app.bulls.downloadmanager.player

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/** Where a video was stopped. Incognito videos are never written here. */
@Entity(tableName = "positions")
data class SavedPosition(
    @PrimaryKey val mediaKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /** False near the start and the end, where starting over is what people expect. */
    val worthResuming: Boolean get() = positionMs > 10_000 && positionMs < durationMs * 95 / 100
}

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions WHERE mediaKey = :key")
    suspend fun get(key: String): SavedPosition?

    @Query("SELECT * FROM positions WHERE mediaKey IN (:keys)")
    suspend fun find(keys: List<String>): List<SavedPosition>

    @Query("DELETE FROM positions WHERE mediaKey = :key")
    suspend fun forget(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(position: SavedPosition)

    @Query("UPDATE OR REPLACE positions SET mediaKey = :new WHERE mediaKey = :old")
    suspend fun move(old: String, new: String)

    @Query("DELETE FROM positions WHERE updatedAt < :before")
    suspend fun deleteOlderThan(before: Long)

    /** Videos on websites. Those of downloads and hidden videos stay. */
    @Query("DELETE FROM positions WHERE mediaKey LIKE 'web:%' OR mediaKey LIKE 'link:%'")
    suspend fun clearWebsites()

    @Query("DELETE FROM positions")
    suspend fun clear()
}

/** Kept apart from the downloads database, so neither can damage the other. */
@Database(entities = [SavedPosition::class], version = 1, exportSchema = false)
abstract class PlaybackDatabase : RoomDatabase() {
    abstract fun positions(): PositionDao
}
