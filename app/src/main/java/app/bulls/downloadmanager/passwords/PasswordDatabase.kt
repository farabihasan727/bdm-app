package app.bulls.downloadmanager.passwords

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** One saved sign-in. The password is here only in encrypted form. */
@Entity(tableName = "logins", indices = [Index(value = ["domain", "username"], unique = true)])
data class SavedLogin(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Written by LoginSite. A password is filled only on a page with exactly this name. */
    val domain: String,
    val originUrl: String,
    val siteTitle: String,
    val username: String,
    val encryptedPassword: String,
    val iv: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** So that no part of it can end up in an error report by accident. */
    override fun toString() = "SavedLogin $id"
}

/** A site where the user does not want to be asked. */
@Entity(tableName = "never_saved")
data class NeverSaved(@PrimaryKey val domain: String, val createdAt: Long)

@Dao
interface PasswordDao {
    @Query("SELECT * FROM logins ORDER BY domain, username")
    fun observe(): Flow<List<SavedLogin>>

    @Query("SELECT * FROM logins WHERE domain = :domain ORDER BY updatedAt DESC")
    suspend fun of(domain: String): List<SavedLogin>

    @Insert
    suspend fun insert(login: SavedLogin): Long

    @Update
    suspend fun update(login: SavedLogin)

    @Query("DELETE FROM logins WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM never_saved ORDER BY domain")
    fun observeNever(): Flow<List<NeverSaved>>

    @Query("SELECT COUNT(*) FROM never_saved WHERE domain = :domain")
    suspend fun isNever(domain: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addNever(site: NeverSaved)

    @Query("DELETE FROM never_saved WHERE domain = :domain")
    suspend fun removeNever(domain: String)
}

/** A database of its own, so nothing that happens to the downloads or the browser can touch the passwords. */
@Database(entities = [SavedLogin::class, NeverSaved::class], version = 1, exportSchema = false)
abstract class PasswordDatabase : RoomDatabase() {
    abstract fun passwords(): PasswordDao
}
