package app.bulls.downloadmanager.browser

import android.content.Context
import app.bulls.downloadmanager.BuildConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A checked script. It can only be created from text that passed every test in [ScriptCheck]. */
class YouTubeScript internal constructor(val version: String, val code: String)

/** Decides whether a downloaded file may run inside YouTube pages. */
object ScriptCheck {
    const val HEADER = "// BULL_YT_ADBLOCK_VERSION:"
    private const val MIN_BYTES = 500
    private const val MAX_BYTES = 200 * 1024

    /** Throws an [IOException] that says what is wrong with the file. */
    fun read(bytes: ByteArray): YouTubeScript {
        if (bytes.size < MIN_BYTES) throw IOException("The YouTube script is too small.")
        if (bytes.size > MAX_BYTES) throw IOException("The YouTube script is too large.")
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        if (!text.startsWith(HEADER)) throw IOException("The YouTube script has no version line.")
        val version = text.lineSequence().first().removePrefix(HEADER).trim()
        if (!Regex("[0-9]+([.-][0-9]+)*").matches(version)) throw IOException("The YouTube script has an unreadable version.")
        return YouTubeScript(version, text)
    }

    /** Compares versions number by number, so 2026.12.9 is older than 2026.12.10. */
    fun compare(first: String, second: String): Int {
        val a = first.split('.', '-').map { it.toLongOrNull() ?: 0 }
        val b = second.split('.', '-').map { it.toLongOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (difference != 0) return difference
        }
        return 0
    }
}

/** Keeps the YouTube script: the copy inside the app always works, and a newer one can come from GitHub. */
class YouTubeAdBlockScriptManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val scripts: ProtectedAssetLoader,
    scope: CoroutineScope,
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val store = context.getSharedPreferences("yt_adblock", Context.MODE_PRIVATE)
    private val current = MutableStateFlow<YouTubeScript?>(null)

    /** Null only for the first moment after the app starts. */
    val script: StateFlow<YouTubeScript?> = current

    init {
        scope.launch { current.value = load() }
    }

    private suspend fun load(): YouTubeScript = withContext(Dispatchers.IO) {
        val builtIn = ScriptCheck.read(scripts.bytes(FILE_NAME))
        val saved = try {
            if (file.exists()) ScriptCheck.read(file.readBytes()) else null
        } catch (_: IOException) {
            file.delete()
            null
        }
        // After an app update the built-in copy can be newer than the one downloaded long ago.
        if (saved != null && ScriptCheck.compare(saved.version, builtIn.version) >= 0) saved else builtIn
    }

    /** Fetches the script from GitHub and returns its version. The old one stays in use if anything is wrong. */
    suspend fun updateFromGitHub(): String = withContext(Dispatchers.IO) {
        val bytes = http.newCall(Request.Builder().url(YT_ADBLOCK_SCRIPT_URL).header("Cache-Control", "no-cache").build()).execute().use { response ->
            if (response.code == 404) throw IOException("No YouTube script was found on GitHub yet.")
            if (response.code != 200) throw IOException("GitHub answered with error ${response.code}.")
            response.peekBody(READ_LIMIT).bytes()
        }
        val fresh = ScriptCheck.read(bytes)
        val old = current.value ?: load()
        if (ScriptCheck.compare(fresh.version, old.version) < 0) return@withContext old.version

        val temporary = File(context.filesDir, "$FILE_NAME.tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("The phone's storage could not be written.")
        }
        store.edit().putString("version", fresh.version).apply()
        current.value = fresh
        fresh.version
    }

    companion object {
        /** The newest script in this app's own public repository. */
        const val YT_ADBLOCK_SCRIPT_URL = "https://raw.githubusercontent.com/${BuildConfig.REPOSITORY}/HEAD/app/src/main/scripts/yt_adblock.js"

        /** The script runs only on these sites. */
        val YOUTUBE_ORIGINS = setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com")
        private const val FILE_NAME = "yt_adblock.js"

        /** One byte more than allowed, so a file that is too large is noticed. */
        private const val READ_LIMIT = 200L * 1024 + 1
    }
}
