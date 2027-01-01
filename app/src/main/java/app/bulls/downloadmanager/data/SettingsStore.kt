package app.bulls.downloadmanager.data

import app.bulls.downloadmanager.browser.DeveloperOptions
import app.bulls.downloadmanager.browser.PageMode
import app.bulls.downloadmanager.webapp.WebApps
import app.bulls.downloadmanager.webapp.WebApp
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.bulls.downloadmanager.net.DoHConfig
import app.bulls.downloadmanager.net.DoHProvider
import app.bulls.downloadmanager.player.AudioSettings
import app.bulls.downloadmanager.player.SoundPreset
import app.bulls.downloadmanager.player.SoundSettings
import app.bulls.downloadmanager.reader.ReaderFont
import app.bulls.downloadmanager.reader.ReaderLook
import app.bulls.downloadmanager.reader.ReaderSpacing
import app.bulls.downloadmanager.reader.ReaderTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class SearchEngine(val label: String, val queryUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/search?q="),
    BAIDU("Baidu", "https://www.baidu.com/s?wd="),
}

/** Letters of the subtitles in the app's own player, in sp. */
enum class SubtitleSize(val label: String, val sp: Float) { SMALL("Small", 15f), MEDIUM("Medium", 19f), LARGE("Large", 25f) }

/** What the user wants to notice about downloads. */
@Immutable
data class NotificationChoice(
    val isOn: Boolean = true,
    val sound: Boolean = false,
    val vibrate: Boolean = false,
    /** A window that slides in from the top when a download ends, and the progress in the status bar. */
    val window: Boolean = true,
)

@Immutable
data class AppSettings(
    /** Colours, text and shapes of the app. */
    val look: Look = Look(),
    /** The bar of the browser and its gestures. */
    val controls: Controls = Controls(),
    val threads: Int = 8,
    val parallelDownloads: Int = 3,
    val turbo: Boolean = false,
    val adBlock: Boolean = true,
    /** What was chosen for single sites. */
    val sites: SiteRules = SiteRules(),
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    /** Reads qualities as soon as a video page opens on YouTube and similar sites. */
    val autoQualities: Boolean = true,
    val blockIncognitoScreenshots: Boolean = false,
    val blockPopups: Boolean = true,
    /** Keeps the sound of a video going when the screen is off. */
    val backgroundPlay: Boolean = true,
    val dataSaver: DataSaver = DataSaver(),
    val webApps: List<WebApp> = emptyList(),
    /** The numbers of the user scripts that are on. */
    val extensionsOn: Set<String> = emptySet(),
    val pageMode: PageMode = PageMode.APP,
    val developer: DeveloperOptions = DeveloperOptions(),
    /** Fewer open pages and no extras, to save battery and memory. */
    val light: LightTime = LightTime.BATTERY,
    /** The screen's highest speed, on phones that have 90 Hz or more. */
    val smoothScrolling: Boolean = true,
    val wifiOnly: Boolean = false,
    /** Videos, Music and so on get their own folders. */
    val sortByType: Boolean = true,
    /** A folder the user picked, as Android's address for it. Null means Download/BDM. */
    val saveFolder: String? = null,
    /** Since when new files go to Download/BDM. Older ones are in Download/BULLS. 0 before the first start with it. */
    val newFolderSince: Long = 0,
    val clipboardLinks: Boolean = true,
    /** Chooses subtitles by itself when a video has them. */
    val autoSubtitles: Boolean = true,
    /** Language code of the subtitles that were chosen last. */
    val subtitleLanguage: String = "",
    val subtitleSize: SubtitleSize = SubtitleSize.MEDIUM,
    /** Reading mode in the browser. */
    val reader: ReaderLook = ReaderLook(),
    /** The audio player: speed, silence and equalizer. */
    val audio: AudioSettings = AudioSettings(),
    /** True once the battery question has been shown. */
    val batteryAsked: Boolean = false,
    val doh: DoHConfig = DoHConfig(),
    val notifications: NotificationChoice = NotificationChoice(),
    /** The password manager asks after a sign-in, and offers saved ones. Never in incognito. */
    val offerPasswords: Boolean = true,
    val fillPasswords: Boolean = true,
    val lastYtDlpUpdate: Long = 0,
    val lastFilterUpdate: Long = 0,
    /** Looks for a new version of the app once a day. */
    val checkUpdates: Boolean = true,
    /** The ad filters and yt-dlp, not the app itself. */
    val autoUpdate: Boolean = true,
    val lastUpdateCheck: Long = 0,
    /** The new version that the user has been told about. The app does not bring it up again by itself. */
    val toldUpdate: Int = 0,
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val lookSeed = intPreferencesKey("look_seed")
        val lookWallpaper = booleanPreferencesKey("look_wallpaper")
        val lookLight = stringPreferencesKey("look_light")
        val lookDark = stringPreferencesKey("look_dark")
        val lookText = intPreferencesKey("look_text")
        val lookFont = stringPreferencesKey("look_font")
        val lookCorners = intPreferencesKey("look_corners")
        val lookMotion = stringPreferencesKey("look_motion")
        val addressAtBottom = booleanPreferencesKey("address_at_bottom")
        val barItems = stringPreferencesKey("bar_items")
        val swipeTabs = booleanPreferencesKey("swipe_tabs")
        val swipeIn = stringPreferencesKey("swipe_in")
        val swipeOut = stringPreferencesKey("swipe_out")
        val holdTabs = stringPreferencesKey("hold_tabs")
        val oneRow = booleanPreferencesKey("bar_in_one_row")
        val ownGestures = stringPreferencesKey("own_gestures")
        val lookGlass = stringPreferencesKey("look_glass")
        val dataSaver = stringPreferencesKey("data_saver")
        val webApps = stringPreferencesKey("web_apps")
        val extensionsOn = stringSetPreferencesKey("extensions_on")
        val pageMode = stringPreferencesKey("page_mode")
        val pageTools = booleanPreferencesKey("page_tools")
        val remoteInspect = booleanPreferencesKey("remote_inspect")
        val userAgent = stringPreferencesKey("user_agent")
        val light = stringPreferencesKey("light_mode_time")
        val groupTabs = booleanPreferencesKey("group_tabs")
        val threads = intPreferencesKey("threads")
        val parallel = intPreferencesKey("parallel")
        val turbo = booleanPreferencesKey("turbo")
        val adBlock = booleanPreferencesKey("adblock")
        val adBlockOffHosts = stringSetPreferencesKey("adblock_off_hosts")
        val compatibleHosts = stringSetPreferencesKey("compatible_hosts")
        val copyHosts = stringSetPreferencesKey("copy_hosts")
        val searchEngine = stringPreferencesKey("search_engine")
        val autoQualities = booleanPreferencesKey("auto_qualities")
        val blockScreenshots = booleanPreferencesKey("block_incognito_screenshots")
        val blockPopups = booleanPreferencesKey("block_popups")
        val backgroundPlay = booleanPreferencesKey("background_play")
        val smoothScrolling = booleanPreferencesKey("smooth_scrolling")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val sortByType = booleanPreferencesKey("sort_by_type")
        val saveFolder = stringPreferencesKey("save_folder")
        val newFolderSince = longPreferencesKey("new_folder_since")
        val clipboardLinks = booleanPreferencesKey("clipboard_links")
        val autoSubtitles = booleanPreferencesKey("auto_subtitles")
        val subtitleLanguage = stringPreferencesKey("subtitle_language")
        val subtitleSize = stringPreferencesKey("subtitle_size")
        val readerTheme = stringPreferencesKey("reader_theme")
        val readerFont = stringPreferencesKey("reader_font")
        val readerSize = intPreferencesKey("reader_size")
        val readerSpacing = stringPreferencesKey("reader_spacing")
        val readerSpeed = floatPreferencesKey("reader_speed")
        val audioSpeed = floatPreferencesKey("audio_speed")
        val audioSkipSilence = booleanPreferencesKey("audio_skip_silence")
        val equalizer = booleanPreferencesKey("equalizer")
        val equalizerPreset = stringPreferencesKey("equalizer_preset")
        val equalizerCurve = stringPreferencesKey("equalizer_curve")
        val bassBoost = intPreferencesKey("bass_boost")
        val volumeBoost = intPreferencesKey("volume_boost")
        val dohProvider = stringPreferencesKey("doh_provider")
        val dohCustomUrl = stringPreferencesKey("doh_custom_url")
        val dohStronger = booleanPreferencesKey("doh_stronger")
        val notifications = booleanPreferencesKey("notifications")
        val notificationSound = booleanPreferencesKey("notification_sound")
        val notificationVibrate = booleanPreferencesKey("notification_vibrate")
        val notificationWindow = booleanPreferencesKey("notification_window")
        val offerPasswords = booleanPreferencesKey("offer_passwords")
        val fillPasswords = booleanPreferencesKey("fill_passwords")
        val batteryAsked = booleanPreferencesKey("battery_asked")
        val lastYtDlpUpdate = longPreferencesKey("last_ytdlp_update")
        val lastFilterUpdate = longPreferencesKey("last_filter_update")
        val checkUpdates = booleanPreferencesKey("check_updates")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val lastUpdateCheck = longPreferencesKey("last_update_check")
        // The name is from the time when only "Later" was remembered. It means the same, so nobody is asked again.
        val toldUpdate = intPreferencesKey("skipped_update")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    private fun Preferences.toSettings() = AppSettings(
        look = Look(
            ThemeMode.entries.firstOrNull { it.name == this[Keys.theme] } ?: ThemeMode.SYSTEM,
            this[Keys.lookSeed],
            this[Keys.lookWallpaper] ?: false,
            Look.readColors(this[Keys.lookLight]),
            Look.readColors(this[Keys.lookDark]),
            (this[Keys.lookText] ?: 100).coerceIn(Look.textRange),
            AppFont.entries.firstOrNull { it.name == this[Keys.lookFont] } ?: AppFont.SANS,
            (this[Keys.lookCorners] ?: 100).coerceIn(Look.cornerRange),
            MotionStyle.entries.firstOrNull { it.name == this[Keys.lookMotion] } ?: MotionStyle.PLAYFUL,
            Glass.read(this[Keys.lookGlass]),
        ),
        controls = Controls().let { usual ->
            fun action(name: String?, usually: GestureAction) = GestureAction.entries.firstOrNull { it.name == name } ?: usually
            Controls(
                this[Keys.addressAtBottom] ?: usual.addressAtBottom,
                Controls.readBar(this[Keys.barItems]),
                this[Keys.swipeTabs] ?: usual.swipeTabs,
                action(this[Keys.swipeIn], usual.swipeIn),
                action(this[Keys.swipeOut], usual.swipeOut),
                action(this[Keys.holdTabs], usual.holdTabs),
                this[Keys.groupTabs] ?: usual.groupTabs,
                this[Keys.oneRow] ?: usual.isCompact,
                OwnGestures.read(this[Keys.ownGestures]),
            )
        },
        threads = (this[Keys.threads] ?: 8).coerceIn(1, MAX_PARTS),
        parallelDownloads = (this[Keys.parallel] ?: 3).coerceIn(1, MAX_PARALLEL),
        turbo = this[Keys.turbo] ?: false,
        adBlock = this[Keys.adBlock] ?: true,
        sites = readSites(),
        searchEngine = SearchEngine.entries.firstOrNull { it.name == this[Keys.searchEngine] } ?: SearchEngine.GOOGLE,
        autoQualities = this[Keys.autoQualities] ?: true,
        blockIncognitoScreenshots = this[Keys.blockScreenshots] ?: false,
        blockPopups = this[Keys.blockPopups] ?: true,
        backgroundPlay = this[Keys.backgroundPlay] ?: true,
        dataSaver = DataSaver.read(this[Keys.dataSaver]),
        webApps = WebApps.read(this[Keys.webApps]),
        extensionsOn = this[Keys.extensionsOn] ?: emptySet(),
        developer = DeveloperOptions(this[Keys.pageTools] ?: false, this[Keys.remoteInspect] ?: false, this[Keys.userAgent].orEmpty()),
        pageMode = PageMode.entries.firstOrNull { it.name == this[Keys.pageMode] } ?: PageMode.APP,
        light = LightTime.entries.firstOrNull { it.name == this[Keys.light] } ?: LightTime.BATTERY,
        smoothScrolling = this[Keys.smoothScrolling] ?: true,
        wifiOnly = this[Keys.wifiOnly] ?: false,
        sortByType = this[Keys.sortByType] ?: true,
        saveFolder = this[Keys.saveFolder],
        newFolderSince = this[Keys.newFolderSince] ?: 0L,
        clipboardLinks = this[Keys.clipboardLinks] ?: true,
        autoSubtitles = this[Keys.autoSubtitles] ?: true,
        subtitleLanguage = this[Keys.subtitleLanguage].orEmpty(),
        subtitleSize = SubtitleSize.entries.firstOrNull { it.name == this[Keys.subtitleSize] } ?: SubtitleSize.MEDIUM,
        reader = ReaderLook(
            ReaderTheme.entries.firstOrNull { it.name == this[Keys.readerTheme] },
            ReaderFont.entries.firstOrNull { it.name == this[Keys.readerFont] } ?: ReaderFont.SANS,
            (this[Keys.readerSize] ?: 18).coerceIn(ReaderLook.SMALLEST, ReaderLook.LARGEST),
            ReaderSpacing.entries.firstOrNull { it.name == this[Keys.readerSpacing] } ?: ReaderSpacing.COMFORTABLE,
            this[Keys.readerSpeed]?.takeIf { it in ReaderLook.speeds } ?: 1f,
        ),
        audio = AudioSettings(
            AudioSettings.tidy(this[Keys.audioSpeed] ?: 1f),
            this[Keys.audioSkipSilence] ?: false,
            SoundSettings(
                this[Keys.equalizer] ?: false,
                SoundPreset.entries.firstOrNull { it.name == this[Keys.equalizerPreset] } ?: SoundPreset.NORMAL,
                SoundSettings.read(this[Keys.equalizerCurve]),
                (this[Keys.bassBoost] ?: 0).coerceIn(0, SoundSettings.MOST),
                (this[Keys.volumeBoost] ?: 0).coerceIn(0, SoundSettings.MOST),
            ),
        ),
        batteryAsked = this[Keys.batteryAsked] ?: false,
        doh = DoHConfig(
            DoHProvider.entries.firstOrNull { it.name == this[Keys.dohProvider] } ?: DoHProvider.OFF,
            this[Keys.dohCustomUrl].orEmpty(),
            this[Keys.dohStronger] ?: false,
        ),
        notifications = NotificationChoice(
            this[Keys.notifications] ?: true,
            this[Keys.notificationSound] ?: false,
            this[Keys.notificationVibrate] ?: false,
            this[Keys.notificationWindow] ?: true,
        ),
        offerPasswords = this[Keys.offerPasswords] ?: true,
        fillPasswords = this[Keys.fillPasswords] ?: true,
        lastYtDlpUpdate = this[Keys.lastYtDlpUpdate] ?: 0L,
        lastFilterUpdate = this[Keys.lastFilterUpdate] ?: 0L,
        checkUpdates = this[Keys.checkUpdates] ?: true,
        autoUpdate = this[Keys.autoUpdate] ?: true,
        lastUpdateCheck = this[Keys.lastUpdateCheck] ?: 0L,
        toldUpdate = this[Keys.toldUpdate] ?: 0,
    )

    /** [latest] is asked only when it is written, so of two quick changes the second one always wins. */
    suspend fun setLook(latest: () -> Look) = save {
        val value = latest()
        it[Keys.theme] = value.mode.name
        if (value.seed == null) it.remove(Keys.lookSeed) else it[Keys.lookSeed] = value.seed
        it[Keys.lookWallpaper] = value.wallpaper
        it[Keys.lookLight] = Look.writeColors(value.light)
        it[Keys.lookDark] = Look.writeColors(value.dark)
        it[Keys.lookText] = value.textPercent
        it[Keys.lookFont] = value.font.name
        it[Keys.lookCorners] = value.cornerPercent
        it[Keys.lookMotion] = value.motion.name
        it[Keys.lookGlass] = Glass.write(value.glass)
    }
    suspend fun setControls(latest: () -> Controls) = save {
        val value = latest()
        it[Keys.addressAtBottom] = value.addressAtBottom
        it[Keys.barItems] = Controls.writeBar(value.bar)
        it[Keys.swipeTabs] = value.swipeTabs
        it[Keys.swipeIn] = value.swipeIn.name
        it[Keys.swipeOut] = value.swipeOut.name
        it[Keys.holdTabs] = value.holdTabs.name
        it[Keys.oneRow] = value.isCompact
        it[Keys.ownGestures] = OwnGestures.write(value.gestures)
        it[Keys.groupTabs] = value.groupTabs
    }
    suspend fun setThreads(value: Int) = save { it[Keys.threads] = value }
    suspend fun setParallelDownloads(value: Int) = save { it[Keys.parallel] = value }
    suspend fun setTurbo(value: Boolean) = save { it[Keys.turbo] = value }
    suspend fun setAdBlock(value: Boolean) = save { it[Keys.adBlock] = value }
    suspend fun setAutoQualities(value: Boolean) = save { it[Keys.autoQualities] = value }
    suspend fun setBlockIncognitoScreenshots(value: Boolean) = save { it[Keys.blockScreenshots] = value }
    suspend fun setBlockPopups(value: Boolean) = save { it[Keys.blockPopups] = value }
    suspend fun setBackgroundPlay(value: Boolean) = save { it[Keys.backgroundPlay] = value }
    suspend fun setSmoothScrolling(value: Boolean) = save { it[Keys.smoothScrolling] = value }
    suspend fun setWifiOnly(value: Boolean) = save { it[Keys.wifiOnly] = value }
    suspend fun setSortByType(value: Boolean) = save { it[Keys.sortByType] = value }
    /** Both in one step, so that it cannot happen twice. */
    suspend fun startNewFolder(now: Long, forgetsChosen: Boolean) = save {
        it[Keys.newFolderSince] = now
        if (forgetsChosen) it.remove(Keys.saveFolder)
    }
    suspend fun setSaveFolder(value: String?) = save { if (value == null) it.remove(Keys.saveFolder) else it[Keys.saveFolder] = value }
    suspend fun setClipboardLinks(value: Boolean) = save { it[Keys.clipboardLinks] = value }
    suspend fun setAutoSubtitles(value: Boolean) = save { it[Keys.autoSubtitles] = value }
    suspend fun setSubtitleLanguage(value: String) = save { it[Keys.subtitleLanguage] = value }
    suspend fun setSubtitleSize(value: SubtitleSize) = save { it[Keys.subtitleSize] = value.name }
    suspend fun setReader(value: ReaderLook) = save {
        if (value.theme == null) it.remove(Keys.readerTheme) else it[Keys.readerTheme] = value.theme.name
        it[Keys.readerFont] = value.font.name
        it[Keys.readerSize] = value.size
        it[Keys.readerSpacing] = value.spacing.name
        it[Keys.readerSpeed] = value.speed
    }
    suspend fun setAudio(value: AudioSettings) = save {
        it[Keys.audioSpeed] = value.speed
        it[Keys.audioSkipSilence] = value.skipSilence
        it[Keys.equalizer] = value.sound.isOn
        it[Keys.equalizerPreset] = value.sound.preset.name
        it[Keys.equalizerCurve] = SoundSettings.write(value.sound.custom)
        it[Keys.bassBoost] = value.sound.bass
        it[Keys.volumeBoost] = value.sound.boost
    }
    suspend fun setDoh(value: DoHConfig) = save {
        it[Keys.dohProvider] = value.provider.name
        it[Keys.dohCustomUrl] = value.customUrl
        it[Keys.dohStronger] = value.stronger
    }
    suspend fun setNotifications(value: NotificationChoice) = save {
        it[Keys.notifications] = value.isOn
        it[Keys.notificationSound] = value.sound
        it[Keys.notificationVibrate] = value.vibrate
        it[Keys.notificationWindow] = value.window
    }
    suspend fun setOfferPasswords(value: Boolean) = save { it[Keys.offerPasswords] = value }
    suspend fun setFillPasswords(value: Boolean) = save { it[Keys.fillPasswords] = value }
    suspend fun setBatteryAsked() = save { it[Keys.batteryAsked] = true }
    suspend fun setSearchEngine(value: SearchEngine) = save { it[Keys.searchEngine] = value.name }
    suspend fun setLastYtDlpUpdate(value: Long) = save { it[Keys.lastYtDlpUpdate] = value }
    suspend fun setLastFilterUpdate(value: Long) = save { it[Keys.lastFilterUpdate] = value }
    suspend fun setAutoUpdate(value: Boolean) = save { it[Keys.autoUpdate] = value }
    suspend fun setCheckUpdates(value: Boolean) = save { it[Keys.checkUpdates] = value }
    suspend fun setLastUpdateCheck(value: Long) = save { it[Keys.lastUpdateCheck] = value }
    suspend fun setToldUpdate(value: Int) = save { it[Keys.toldUpdate] = value }

    suspend fun setDataSaver(value: DataSaver) = save { it[Keys.dataSaver] = DataSaver.write(value) }
    suspend fun setWebApps(edit: (List<WebApp>) -> List<WebApp>) = save { it[Keys.webApps] = WebApps.write(edit(WebApps.read(it[Keys.webApps]))) }
    suspend fun setExtensionsOn(edit: (Set<String>) -> Set<String>) = save { it[Keys.extensionsOn] = edit(it[Keys.extensionsOn] ?: emptySet()) }
    suspend fun setPageMode(value: PageMode) = save { it[Keys.pageMode] = value.name }
    suspend fun setDeveloper(value: DeveloperOptions) = save {
        it[Keys.pageTools] = value.pageTools
        it[Keys.remoteInspect] = value.remote
        it[Keys.userAgent] = value.agent
    }
    suspend fun setLight(value: LightTime) = save { it[Keys.light] = value.name }

    suspend fun setSites(edit: (SiteRules) -> SiteRules) = save {
        val rules = edit(it.readSites())
        it[Keys.adBlockOffHosts] = rules.adsAllowed
        it[Keys.compatibleHosts] = rules.compatible
        it[Keys.copyHosts] = rules.copyFree
    }

    private fun Preferences.readSites() =
        SiteRules(this[Keys.adBlockOffHosts] ?: emptySet(), this[Keys.compatibleHosts] ?: emptySet(), this[Keys.copyHosts] ?: emptySet())

    private suspend fun save(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { change(it) }
    }

    companion object {
        const val MAX_PARTS = 16
        const val MAX_PARALLEL = 8
    }
}
