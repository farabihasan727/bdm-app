package app.bulls.downloadmanager

import app.bulls.downloadmanager.capture.PictureSaver
import app.bulls.downloadmanager.extension.UserScriptStore
import app.bulls.downloadmanager.webapp.WebAppMaker
import app.bulls.downloadmanager.browser.PageTimers
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import app.bulls.downloadmanager.browser.Saving
import app.bulls.downloadmanager.browser.SavingMode
import app.bulls.downloadmanager.browser.AdBlocker
import app.bulls.downloadmanager.browser.IncognitoSession
import app.bulls.downloadmanager.browser.MediaFinder
import app.bulls.downloadmanager.browser.MediaProbe
import app.bulls.downloadmanager.browser.PageScript
import app.bulls.downloadmanager.browser.ProtectedAssetLoader
import app.bulls.downloadmanager.browser.SiteControls
import app.bulls.downloadmanager.browser.SubtitleCache
import app.bulls.downloadmanager.browser.TabManager
import app.bulls.downloadmanager.browser.TabThumbnailManager
import app.bulls.downloadmanager.browser.YouTubeAdBlockScriptManager
import app.bulls.downloadmanager.data.AppDatabase
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.Look
import app.bulls.downloadmanager.data.SearchHistory
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.download.DownloadManager
import app.bulls.downloadmanager.download.DownloadNotifications
import app.bulls.downloadmanager.download.ExpiredLinkRefreshManager
import app.bulls.downloadmanager.download.Ffmpeg
import app.bulls.downloadmanager.download.FileInspector
import app.bulls.downloadmanager.download.HlsEngine
import app.bulls.downloadmanager.download.HttpEngine
import app.bulls.downloadmanager.download.LinkVerifier
import app.bulls.downloadmanager.download.StorageAndCategoryManager
import app.bulls.downloadmanager.download.toSource
import app.bulls.downloadmanager.extractor.LinkController
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.extractor.YtDlp
import app.bulls.downloadmanager.net.SecureDns
import app.bulls.downloadmanager.passwords.LoginAssistant
import app.bulls.downloadmanager.passwords.LoginScript
import app.bulls.downloadmanager.passwords.PasswordCipher
import app.bulls.downloadmanager.passwords.PasswordDatabase
import app.bulls.downloadmanager.passwords.PasswordLock
import app.bulls.downloadmanager.passwords.PasswordRepository
import app.bulls.downloadmanager.player.LyricsFinder
import app.bulls.downloadmanager.player.PlaybackDatabase
import app.bulls.downloadmanager.player.PlayerManager
import app.bulls.downloadmanager.player.TrackLibrary
import app.bulls.downloadmanager.subtitle.AudioPcmExtractor
import app.bulls.downloadmanager.subtitle.CheckedDownloader
import app.bulls.downloadmanager.subtitle.SubtitleMaker
import app.bulls.downloadmanager.subtitle.SubtitleModelManager
import app.bulls.downloadmanager.ui.LiveEditor
import app.bulls.downloadmanager.ui.Motion
import app.bulls.downloadmanager.update.AppUpdater
import app.bulls.downloadmanager.update.AutoUpdate
import app.bulls.downloadmanager.update.UpdateNotice
import app.bulls.downloadmanager.util.UndoDesk
import app.bulls.downloadmanager.util.AppSharing
import app.bulls.downloadmanager.util.DeviceState
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.vault.VaultDatabase
import app.bulls.downloadmanager.vault.VaultLock
import app.bulls.downloadmanager.vault.VaultRepository
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol

class BullsApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Graph.start(this)
    }

    /** Loads every picture in the lists: in the background, in the size it is shown in, and kept in memory. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(VideoFrameDecoder.Factory()) }
        // Reading a frame of a video is heavy. More than three at once would slow down scrolling.
        .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(3))
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .crossfade(Motion.SHORT)
        .build()

    /** Android asks for memory back. Sleeping tabs reload when they are opened again. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Graph.tabs.onMemoryNeeded(level)
    }
}

/** Builds each part of the app once and hands it to whoever needs it. */
@SuppressLint("StaticFieldLeak") // Holds the application context only.
object Graph {
    lateinit var context: Context
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "bulls.db").addMigrations(AppDatabase.ADD_VAULT, AppDatabase.ADD_DOWNLOAD_CHOICES, AppDatabase.ADD_MADE_SUBTITLES, AppDatabase.ADD_SEARCHES).build()
    }
    val searches: SearchHistory by lazy { SearchHistory(database.browser()) }
    val settings: SettingsStore by lazy { SettingsStore(context) }

    @Volatile private var newestLook = Look()

    /** Colours, text and shapes while the user changes them. */
    val lookEditor: LiveEditor<Look> by lazy {
        LiveEditor {
            newestLook = it
            scope.launch { settings.setLook { newestLook } }
        }
    }

    @Volatile private var newestControls = Controls()

    /** The bar of the browser and its gestures while the user changes them. */
    val controlsEditor: LiveEditor<Controls> by lazy {
        LiveEditor {
            newestControls = it
            scope.launch { settings.setControls { newestControls } }
        }
    }

    /** What the user has chosen for single sites. */
    val sites: SiteControls by lazy { SiteControls { edit -> scope.launch { settings.setSites(edit) } } }
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // HTTP/2 would squeeze all parts into one connection, which removes the speed gain.
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .dns(secureDns.resolver)
            .proxySelector(secureDns.downloads)
            .build()
    }
    val secureDns: SecureDns by lazy { SecureDns(settings, device, scope) }
    val device: DeviceState by lazy { DeviceState(context) }
    private val playbackDatabase by lazy { Room.databaseBuilder(context, PlaybackDatabase::class.java, "playback.db").build() }
    val player: PlayerManager by lazy { PlayerManager(context, playbackDatabase.positions(), settings, TrackLibrary(context)) }
    val lyrics: LyricsFinder by lazy { LyricsFinder(context) }
    val ytDlp: YtDlp by lazy { YtDlp(context, settings, secureDns::proxyUrl) }
    private val segmentStore by lazy { DownloadManager.RoomSegmentStore(database.segments()) }
    private val httpEngine by lazy { HttpEngine(http, segmentStore, device::progressInterval) }
    private val ffmpeg by lazy { Ffmpeg(context) { ytDlp.prepare() } }
    private val hlsEngine by lazy { HlsEngine(http, device::progressInterval, ffmpeg::run) }
    val storage: StorageAndCategoryManager by lazy { StorageAndCategoryManager(context, settings) }
    val inspector: FileInspector by lazy { FileInspector(context, storage) }
    val vaultLock: VaultLock by lazy { VaultLock(context) }
    val vault: VaultRepository by lazy {
        val items = Room.databaseBuilder(context, VaultDatabase::class.java, "vault.db").build().items()
        VaultRepository(context, items, database.tasks(), storage, scope) { tabs.message = it }
    }
    val downloads: DownloadManager by lazy {
        DownloadManager(context, storage, vault, database.tasks(), segmentStore, settings, httpEngine, hlsEngine, ffmpeg, ytDlp, device, subtitleTexts, scope)
    }
    private val subtitleTexts by lazy { SubtitleCache() }
    private val mediaFinder by lazy { MediaFinder(MediaProbe(httpEngine, hlsEngine), ytDlp, settings, subtitleTexts) { saving.now == Saving() } }
    private val modelDownloader by lazy { CheckedDownloader(http) }
    val subtitleModels: SubtitleModelManager by lazy { SubtitleModelManager(context, modelDownloader) }
    val subtitleMaker: SubtitleMaker by lazy {
        SubtitleMaker(context, subtitleModels, AudioPcmExtractor(context, ffmpeg), database.tasks(), vault, storage, settings, device, player)
    }
    val links: LinkController by lazy { LinkController(ytDlp, httpEngine::probe, scope) }
    val linkRefresh: ExpiredLinkRefreshManager by lazy { ExpiredLinkRefreshManager(LinkVerifier(segmentStore, httpEngine, hlsEngine), downloads, scope) }
    val linkCatcher: ShareAndClipboardHandler by lazy { ShareAndClipboardHandler(context) }
    private val scripts by lazy { ProtectedAssetLoader(context.assets, BuildConfig.SCRIPT_KEY) }
    val adBlocker: AdBlocker by lazy { AdBlocker(context, http, settings, YouTubeAdBlockScriptManager(context, http, scripts, scope), sites, scope) }
    val updater: AppUpdater by lazy { AppUpdater.create(context, http, scope) }
    val autoUpdate: AutoUpdate by lazy {
        AutoUpdate(
            settings,
            { device.network.value.online },
            listOf(
                AutoUpdate.Part(AutoUpdate.YT_DLP_MS, { it.lastYtDlpUpdate }, ytDlp::update),
                AutoUpdate.Part(AutoUpdate.FILTERS_MS, { it.lastFilterUpdate }, adBlocker::updateAll),
            ),
        )
    }
    val updateNotice: UpdateNotice by lazy { UpdateNotice(updater, settings) { DownloadNotifications.showUpdate(context, it) } }
    val passwordLock by lazy { PasswordLock() }
    val passwords: PasswordRepository by lazy {
        PasswordRepository(Room.databaseBuilder(context, PasswordDatabase::class.java, "passwords.db").build().passwords(), PasswordCipher { PasswordCipher.phoneKey() })
    }
    val logins: LoginAssistant by lazy {
        LoginAssistant(passwords, settings.flow, CoroutineScope(SupervisorJob() + Dispatchers.Main), SystemClock::elapsedRealtime)
    }
    val undo = UndoDesk()
    val saving: SavingMode by lazy { SavingMode(settings.flow, device.network, device.powerSaving, scope) }
    val extensions: UserScriptStore by lazy { UserScriptStore(File(context.filesDir, "userscripts"), http, settings, scripts::text, scope) }
    val pictures: PictureSaver by lazy { PictureSaver(context) }
    val shotScript: String get() = scripts.text("shot.js")
    private val pageTimers = PageTimers()
    private var windows = 0
    val webAppMaker: WebAppMaker by lazy { WebAppMaker(context, http) { scripts.text("webapp.js") } }

    /** Pages for the window of a web app. They end with [windowScope]. */
    fun newWindow(windowScope: CoroutineScope, openElsewhere: (String, Boolean) -> Unit): TabManager = TabManager(
        context, database.browser(), adBlocker, sites, { settings.flow.first().sites }, mediaFinder, scripts, tabs.thumbnails, playbackDatabase.positions(), windowScope,
        secureDns::isReady, logins, saving, extensions, pageTimers, ++windows * 1_000_000L, openElsewhere, 2, { device.network.value.online }, { player.pause() },
    )
    val tabs: TabManager by lazy { TabManager(context, database.browser(), adBlocker, sites, { settings.flow.first().sites }, mediaFinder, scripts, TabThumbnailManager(context.cacheDir, scope), playbackDatabase.positions(), scope, secureDns::isReady, logins, saving, extensions, pageTimers, 1L, null, device.tabsAwake, { device.network.value.online }, { player.pause() }) }

    /** Asks yt-dlp which subtitles a video has. Empty when it has none or the site does not answer. */
    suspend fun subtitlesOf(task: DownloadTask): List<SubtitleTrack> = try {
        ytDlp.fetch(task.url, task.cookies, task.userAgent, "subtitles").firstOrNull()?.subtitles.orEmpty()
    } catch (_: IOException) {
        emptyList()
    } catch (_: IllegalStateException) {
        emptyList()
    }

    /** Fills in the name, type and size of a direct file. Null when the server does not answer. */
    suspend fun describeFile(task: DownloadTask): DownloadTask? = try {
        val info = withTimeoutOrNull(15_000) { httpEngine.probe(task.toSource()) }
        info?.let {
            // A title that was chosen or typed wins over the server's file name.
            val name = FileNames.withExtension(if (task.title == task.fileName) it.fileName ?: task.fileName else task.fileName, it.mimeType)
            task.copy(fileName = name, title = if (task.title == task.fileName) name else task.title, totalBytes = it.totalBytes, mimeType = it.mimeType)
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null // Not a valid web address.
    }

    fun start(app: Context) {
        context = app.applicationContext
        // Small files that the first screens ask for. Read here, so the screen does not wait for the phone's storage.
        scope.launch(Dispatchers.IO) {
            ErrorLog.open(File(context.filesDir, "errors.txt"))
            vaultLock.isSetUp
            AppSharing.deleteCopy(context)
            // Versions before 2.7 kept the packs of another translator here, often more than 100 MB.
            File(context.noBackupFilesDir, "com.google.mlkit.translate.models").deleteRecursively()
        }
        IncognitoSession.deleteLeftovers()
        scope.launch { settings.flow.collect { DownloadNotifications.choice = it.notifications } }
        // Before anything else uses the internet.
        secureDns.start()
        adBlocker.start()
        extensions.start()
        // Opened before the first page needs it, so the page does not have to wait.
        scope.launch {
            scripts.bytes(PageScript.FILE)
            scripts.bytes(LoginScript.FILE)
        }
        scope.launch {
            // Before a download can go on, because it has to know its folder.
            storage.leaveOldFolder()
            downloads.requeueInterrupted()
            vault.recover()
            database.browser().trimHistory()
            playbackDatabase.positions().deleteOlderThan(System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000)
        }
    }
}
