package app.bulls.downloadmanager.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.subtitle.CheckedDownloader
import app.bulls.downloadmanager.subtitle.DamagedFileException
import app.bulls.downloadmanager.util.ErrorLog
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface UpdateState {
    data object Unknown : UpdateState
    data object Checking : UpdateState
    data object Newest : UpdateState
    class Available(val update: AppUpdate) : UpdateState
    class Downloading(val update: AppUpdate, val percent: Int) : UpdateState
    /** Downloaded and checked. Only Android itself can install it, after asking. */
    class Ready(val update: AppUpdate) : UpdateState
    /** [update] is null when already the question about the newest version failed. */
    class Failed(val message: String, val update: AppUpdate?) : UpdateState
}

/** Finds, downloads and hands over new versions of the app itself. They come from its own GitHub releases. */
class AppUpdater(
    private val folder: File,
    private val currentCode: Int,
    private val scope: CoroutineScope,
    private val downloader: CheckedDownloader,
    private val partDownloader: PartDownloader,
    /** The APK that Android runs this app from. */
    private val installed: File,
    /** The text of update.json. */
    private val ask: suspend () -> String,
    private val read: (String) -> AppUpdate?,
    /** Whether the file really is this app in that version. */
    private val isGenuine: (File, AppUpdate) -> Boolean,
    private val retryDelay: Long = 3_000,
) {
    var state: UpdateState by mutableStateOf(UpdateState.Unknown)
        private set

    /** The new version that is known, whatever is happening to it. */
    val found: AppUpdate?
        get() = when (val now = state) {
            is UpdateState.Available -> now.update
            is UpdateState.Downloading -> now.update
            is UpdateState.Ready -> now.update
            is UpdateState.Failed -> now.update
            else -> null
        }

    private var work: Job? = null

    /** The screen and the download change [state] on different threads. */
    private val lock = Any()

    /** A finished download is waiting, for example because Android closed the app while it was given the permission. */
    fun hasDownload(): Boolean = folder.listFiles().orEmpty().any { (codeOf(it) ?: 0) > currentCode && it.name.endsWith(".apk") }

    /** Files that are installed by now, or that belong to no version. */
    fun deleteOld() {
        folder.listFiles().orEmpty().filter { (codeOf(it) ?: 0) <= currentCode }.forEach { it.delete() }
    }

    private fun codeOf(file: File): Int? = Regex("BDM-(\\d+)\\.apk(\\.part)?").matchEntire(file.name)?.groupValues?.get(1)?.toIntOrNull()

    /** Looks for a new version. A [quiet] look says nothing when it fails. Gives back whether there was an answer. */
    suspend fun check(quiet: Boolean): Boolean {
        if (state is UpdateState.Checking || state is UpdateState.Downloading) return false
        val before = state
        if (!quiet) state = UpdateState.Checking
        val result = try {
            val update = withContext(Dispatchers.IO) { read(ask())?.let { it.with(InstalledApk.find(installed, it.parts)) } }
            when {
                update == null -> UpdateState.Newest
                File(folder, update.file.name).length() == update.file.bytes -> UpdateState.Ready(update)
                else -> UpdateState.Available(update)
            }
        } catch (e: IOException) {
            if (quiet) before else UpdateState.Failed(e.message ?: NO_ANSWER, null)
        }
        // A download that was started in the meantime goes first.
        if (state !is UpdateState.Downloading) state = result
        return result !== before && result !is UpdateState.Failed
    }

    /** Gets the APK. It continues where it stopped, and tries again by itself when the connection breaks. */
    fun download() {
        val update = found ?: return
        if (state is UpdateState.Downloading) return
        state = UpdateState.Downloading(update, 0)
        val earlier = work
        work = scope.launch {
            // Two of them must never write into the same file.
            earlier?.cancelAndJoin()
            state = try {
                fetch(update)
                UpdateState.Ready(update)
            } catch (e: IOException) {
                ErrorLog.add("App update", e)
                UpdateState.Failed(e.message ?: NO_ANSWER, update)
            }
        }
    }

    private suspend fun fetch(update: AppUpdate) = withContext(Dispatchers.IO) {
        if (!folder.exists() && !folder.mkdirs()) throw IOException("The phone's storage could not be written.")
        val file = File(folder, update.file.name)
        folder.listFiles().orEmpty().filterNot { it.name.startsWith(file.name) }.forEach { it.delete() }
        // Android needs room for a second copy while it installs.
        if (folder.usableSpace < update.file.bytes * 2) throw IOException("There is not enough free space. The update needs ${update.file.bytes * 2 / 1_000_000} MB.")
        if (file.length() != update.file.bytes) {
            var tries = 0
            var known = update.known
            fun show(done: Long, all: Long) {
                val percent = if (all <= 0) 100 else (done * 100 / all).toInt()
                synchronized(lock) {
                    val now = state
                    if (now is UpdateState.Downloading && now.percent != percent) state = UpdateState.Downloading(update, percent)
                }
            }
            while (true) {
                try {
                    if (known.isNotEmpty()) partDownloader.fetch(update.file, known, installed, folder) { show(it, update.download) }
                    // After the parts, this only compares the checksum of the whole file.
                    downloader.fetch(update.file, folder) { show(it, update.file.bytes) }
                    break
                } catch (e: IOException) {
                    if (known.isNotEmpty() && (e is NoPartsException || e.cause is DamagedFileException)) {
                        // The short way did not work on this phone. The whole file always does.
                        ErrorLog.add("Small update", e)
                        known = emptyList()
                        continue
                    }
                    // Without a part there is nothing to continue: no internet at all, or the file was damaged.
                    if (++tries == TRIES || !File(folder, file.name + CheckedDownloader.PART).exists()) throw e
                    delay(retryDelay * tries)
                }
            }
        }
        if (!isGenuine(file, update)) {
            file.delete()
            throw IOException("The downloaded file is not this app, so it was deleted.")
        }
    }

    fun cancel() {
        val update = found ?: return
        work?.cancel()
        synchronized(lock) { state = UpdateState.Available(update) }
    }

    /** Opens Android's own question. Null when the file is gone, for example because the cache was cleared. */
    fun installer(context: Context): Intent? {
        val update = (state as? UpdateState.Ready)?.update ?: return null
        val file = File(folder, update.file.name)
        if (file.length() != update.file.bytes) {
            state = UpdateState.Available(update)
            return null
        }
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        private const val TRIES = 4
        private const val NO_ANSWER = "GitHub did not answer. Check the internet and try again."
        private const val DAY = 24L * 60 * 60 * 1000

        fun create(context: Context, http: OkHttpClient, scope: CoroutineScope): AppUpdater {
            val address = "https://github.com/${BuildConfig.REPOSITORY}/releases/latest/download/${UpdateFile.NAME}"
            return AppUpdater(
                // The name is also in res/xml/file_paths.xml.
                File(context.cacheDir, "app_update"),
                BuildConfig.VERSION_CODE,
                scope,
                CheckedDownloader(http),
                PartDownloader(http),
                File(context.applicationInfo.sourceDir),
                ask = {
                    http.newCall(Request.Builder().url(address).header("Cache-Control", "no-cache").build()).execute().use { response ->
                        // No release yet, or one from before there was an update.json.
                        if (response.code == 404) throw IOException("There is no information about new versions yet.")
                        if (!response.isSuccessful) throw IOException(NO_ANSWER)
                        response.peekBody(512 * 1024).string()
                    }
                },
                read = { UpdateFile.read(it, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS.toList(), BuildConfig.REPOSITORY, Locale.getDefault().language == "bn") },
                isGenuine = { file, update ->
                    // Android compares the signature with the installed app, and refuses every other one.
                    val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
                    @Suppress("DEPRECATION")
                    info != null && info.packageName == context.packageName && info.versionCode == update.code
                },
            )
        }

        /** Once a day, if the user wants it. A look without an answer counts as none, so the next start tries again. */
        suspend fun checkDaily(updater: AppUpdater, settings: SettingsStore) {
            withContext(Dispatchers.IO) { updater.deleteOld() }
            val now = System.currentTimeMillis()
            val saved = settings.flow.first()
            if (!saved.checkUpdates) return
            val isDue = now - saved.lastUpdateCheck !in 0..DAY
            if (!isDue && !withContext(Dispatchers.IO) { updater.hasDownload() }) return
            if (updater.check(quiet = true)) settings.setLastUpdateCheck(now)
        }
    }
}
