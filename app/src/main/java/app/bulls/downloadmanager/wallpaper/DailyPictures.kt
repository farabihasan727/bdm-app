package app.bulls.downloadmanager.wallpaper

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** One photo for the start page. [credit] says what it shows and whose it is. [page] tells more about it. */
@Immutable
data class DailyPicture(val file: File, val credit: String, val page: String)

/**
 * The photos behind the start page: those of the last days from Bing. Each one is loaded once, from Bing itself, and kept
 * in [folder] until Bing takes it out of its list. Without internet the last ones stay. An incognito tab never shows them.
 */
class DailyPictures(
    private val folder: File,
    private val http: OkHttpClient,
    private val isOnline: () -> Boolean,
    private val site: String = "https://www.bing.com",
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Newest first. */
    var pictures by mutableStateOf(emptyList<DailyPicture>())
        private set

    private val list = File(folder, "list.json")
    private val working = Mutex()
    private var failedAt = 0L
    private var turn = 0

    /** Called whenever the app comes to the screen. Asks Bing only when the list is some hours old. */
    suspend fun look(isOn: Boolean) = withContext(Dispatchers.IO) {
        working.withLock {
            if (!isOn) {
                pictures = emptyList()
                folder.deleteRecursively()
                return@withLock
            }
            if (pictures.isEmpty()) pictures = onPhone(saved())
            val isDue = isOld(list.lastModified(), FRESH_MS) || saved().any { !fileOf(it).exists() }
            if (!isDue || !isOld(failedAt, PAUSE_MS) || !isOnline()) return@withLock
            try {
                load()
                failedAt = 0
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                // The photos on the phone stay. Not again at once, because the user may come and go often.
                failedAt = now()
            }
        }
    }

    /** The newest one first, then the others in turn, each time a start page opens. */
    fun next(): DailyPicture? = pictures.takeIf { it.isNotEmpty() }?.let { it[turn++ % it.size] }

    private suspend fun load() {
        val text = fetch("$site/HPImageArchive.aspx?format=js&idx=0&n=$COUNT&mkt=en-US", LIST_BYTES).decodeToString()
        val entries = read(text)
        if (entries.isEmpty()) throw IOException("No pictures in the list")
        folder.mkdirs()
        var failed: Exception? = null
        for (entry in entries) {
            val file = fileOf(entry)
            if (file.exists()) continue
            try {
                val picture = try {
                    fetch("$site${entry.address}_1080x1920.jpg", PICTURE_BYTES)
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    fetch("$site${entry.address}_1920x1080.jpg", PICTURE_BYTES) // Not every photo has an upright version.
                }
                if (!isJpeg(picture)) throw IOException("Not a picture")
                replace(file, picture)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failed = e
                continue
            }
            // The first photo shows at once, and does not wait for the others.
            if (pictures.isEmpty()) pictures = onPhone(entries)
        }
        val ready = onPhone(entries)
        if (ready.isEmpty()) throw failed ?: IOException("No picture could be loaded")
        replace(list, text.encodeToByteArray())
        if (ready != pictures) {
            // A new day starts with its own photo.
            if (ready.first() != pictures.firstOrNull()) turn = 0
            pictures = ready
        }
        val kept = entries.mapTo(HashSet()) { fileOf(it).name } + list.name
        folder.listFiles()?.forEach { if (it.name !in kept) it.delete() }
        failed?.let { throw it }
    }

    private fun saved(): List<Entry> = try {
        read(list.readText())
    } catch (_: Exception) {
        emptyList()
    }

    private fun onPhone(entries: List<Entry>) = entries.map { DailyPicture(fileOf(it), it.credit, it.page) }.filter { it.file.exists() }

    private fun fileOf(entry: Entry) = File(folder, entry.address.substringAfter("OHR.") + ".jpg")

    /** So that half a file never stays behind when the app is closed in the middle. */
    private fun replace(file: File, content: ByteArray) {
        val part = File(folder, "part")
        part.writeBytes(content)
        if (!part.renameTo(file)) throw IOException("Cannot save ${file.name}")
    }

    private fun fetch(address: String, limit: Long): ByteArray = http.newCall(Request.Builder().url(address).build()).execute().use { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        response.peekBody(limit + 1).bytes().also { if (it.size > limit) throw IOException("Too big") }
    }

    // A time in the future comes from a clock that was wrong.
    private fun isOld(time: Long, afterMs: Long) = now() - time !in 0 until afterMs

    internal class Entry(val address: String, val credit: String, val page: String)

    companion object {
        private const val HOUR = 60 * 60 * 1000L
        private const val FRESH_MS = 6 * HOUR
        private const val PAUSE_MS = HOUR / 6
        private const val COUNT = 8
        private const val LIST_BYTES = 200_000L
        private const val PICTURE_BYTES = 6_000_000L
        private val ADDRESS = Regex("""/th\?id=OHR\.[A-Za-z0-9_-]{1,120}""")

        private fun isJpeg(bytes: ByteArray) = bytes.size > 1000 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

        /** Leaves out what Bing does not give as a wallpaper, and everything that does not look as it should. */
        internal fun read(text: String): List<Entry> {
            val images = (Json.parseToJsonElement(text) as? JsonObject)?.get("images") as? JsonArray ?: return emptyList()
            return images.mapNotNull { image ->
                fun field(name: String) = ((image as? JsonObject)?.get(name) as? JsonPrimitive)?.content.orEmpty()
                val address = field("urlbase")
                val credit = field("copyright").trim()
                if (field("wp") != "true" || !ADDRESS.matches(address) || credit.isEmpty()) return@mapNotNull null
                Entry(address, credit, field("copyrightlink").takeIf { it.startsWith("https://www.bing.com/") } ?: "https://www.bing.com/")
            }.distinctBy { it.address }
        }
    }
}
