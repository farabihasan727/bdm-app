package app.bulls.downloadmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DataSaver
import app.bulls.downloadmanager.data.LightTime
import app.bulls.downloadmanager.data.SaverTime
import app.bulls.downloadmanager.data.SearchEngine
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.update.AutoUpdate
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.formatBytes
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The pages of the settings. Each one has its own subject, so nobody has to search one long list. */
enum class SettingsPlace(val label: String, @DrawableRes val icon: Int) {
    APPEARANCE("Appearance", R.drawable.ic_palette),
    GESTURES("Gestures", R.drawable.ic_gesture),
    BROWSING("Browsing", R.drawable.ic_globe),
    EXTENSIONS("Extensions", R.drawable.ic_extension),
    PRIVACY("Privacy and ads", R.drawable.ic_shield),
    SAVING("Data and battery", R.drawable.ic_battery),
    DOWNLOADS("Downloads", R.drawable.ic_download),
    NOTIFICATIONS("Notifications", R.drawable.ic_notifications),
    HELP("Updates and help", R.drawable.ic_info),
    DEVELOPER("Developer options", R.drawable.ic_code),
}

@Composable
fun SettingsScreen(settings: AppSettings, onAbout: () -> Unit, onUpdate: () -> Unit, onShare: () -> Unit, onOpen: (String) -> Unit, onBack: () -> Unit) {
    var place by rememberSaveable { mutableStateOf<SettingsPlace?>(null) }
    val overview = rememberScrollState()
    val leave: () -> Unit = { place = null }
    AnimatedContent(
        place,
        Modifier.fillMaxSize(),
        transitionSpec = {
            // Deeper comes from the right, and the way back goes there.
            val way = if (targetState != null) 1 else -1
            (fadeIn(tween(Motion.MEDIUM)) + slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.arrive)) { way * it / 8 }) togetherWith fadeOut(tween(Motion.LEAVE))
        },
        label = "settings",
    ) { shown ->
        when (shown) {
            null -> Overview(settings, overview, onBack) { place = it }
            SettingsPlace.APPEARANCE -> AppearanceScreen(settings.look, settings.controls, settings.pageMode, leave)
            SettingsPlace.GESTURES -> GesturesScreen(settings.controls, leave)
            SettingsPlace.BROWSING -> BrowsingSettings(settings, leave)
            SettingsPlace.EXTENSIONS -> ExtensionsScreen(onOpen, leave)
            SettingsPlace.PRIVACY -> PrivacySettings(settings, leave)
            SettingsPlace.SAVING -> SavingSettings(settings, leave)
            SettingsPlace.DOWNLOADS -> DownloadSettings(settings, leave)
            SettingsPlace.NOTIFICATIONS -> {
                BackHandler(onBack = leave)
                SettingsPage(SettingsPlace.NOTIFICATIONS.label, leave) { NotificationOptions(settings.notifications) }
            }
            SettingsPlace.DEVELOPER -> DeveloperScreen(settings.developer, leave)
            SettingsPlace.HELP -> HelpSettings(settings, onAbout, onUpdate, onShare, leave)
        }
    }
}

@Composable
private fun Overview(settings: AppSettings, scroll: ScrollState, onBack: () -> Unit, onOpen: (SettingsPlace) -> Unit) {
    BackHandler(onBack = onBack)
    val look = Graph.lookEditor.current(settings.look)
    val controls = Graph.controlsEditor.current(settings.controls)
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Settings", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 8.dp)) {
            SettingsPlace.entries.forEach { place ->
                val now = when (place) {
                    SettingsPlace.APPEARANCE -> "${look.mode.label}, ${describe(look)}. Colours, bar, text and shapes"
                    SettingsPlace.GESTURES -> if (controls.gestures.size == 1) "1 drawn on pages, and swipes on the bar" else "${controls.gestures.size} drawn on pages, and swipes on the bar"
                    SettingsPlace.BROWSING -> "${settings.searchEngine.label}, tabs, sound and scrolling"
                    SettingsPlace.EXTENSIONS -> if (settings.extensionsOn.isEmpty()) "Small programs that change websites" else "${settings.extensionsOn.size} on"
                    SettingsPlace.PRIVACY -> "Ad blocker ${if (settings.adBlock) "on" else "off"}, pop-ups, Secure DNS, clear data"
                    SettingsPlace.SAVING -> "Data saver: ${settings.dataSaver.time.label.lowercase()}. Light mode: ${settings.light.label.lowercase()}"
                    SettingsPlace.DOWNLOADS -> "${settings.parallelDownloads} at the same time, location, subtitles"
                    SettingsPlace.NOTIFICATIONS -> if (settings.notifications.isOn) "On" else "Off"
                    SettingsPlace.DEVELOPER -> "Console, network, page source and identity"
                    SettingsPlace.HELP -> "Version ${BuildConfig.VERSION_NAME}, error report, licences"
                }
                PlaceRow(place, now) { onOpen(place) }
            }
        }
    }
}

@Composable
private fun PlaceRow(place: SettingsPlace, now: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
            AppIcon(place.icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(place.label, style = MaterialTheme.typography.titleMedium)
            Text(now, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BrowsingSettings(settings: AppSettings, onBack: () -> Unit) {
    val store = Graph.settings
    val editor = Graph.controlsEditor
    val controls = editor.current(settings.controls)
    BackHandler(onBack = onBack)
    SettingsPage(SettingsPlace.BROWSING.label, onBack) {
        var choosing by remember { mutableStateOf(false) }
        ButtonSetting("Search engine", "${settings.searchEngine.label}. Holding the address in the bar asks for it too.", "Change") { choosing = true }
        if (choosing) EngineSheet(settings.searchEngine) { choosing = false }
        SwitchSetting("Stack tabs of the same website", "In the tab overview they become one stack. A tap opens it.", controls.groupTabs) { editor.keep(settings.controls, controls.copy(groupTabs = it)) }
        SwitchSetting("Background sound", "Music and speech go on when the screen is off or another app is open.", settings.backgroundPlay) { save { store.setBackgroundPlay(it) } }
        SwitchSetting("Smoothest scrolling", "Uses the highest speed of a 90 or 120 Hz screen. Costs some battery, and rests while a video or battery saver is on.", settings.smoothScrolling) {
            save { store.setSmoothScrolling(it) }
        }
    }
}

@Composable
private fun PrivacySettings(settings: AppSettings, onBack: () -> Unit) {
    val store = Graph.settings
    BackHandler(onBack = onBack)
    SettingsPage(SettingsPlace.PRIVACY.label, onBack) {
        Group("Ads") {
            SwitchSetting("Ad blocker", "Filters ads and trackers, and removes ads from YouTube. Open pages change when you reload them. For one site only, tap the small sliders in the address field.", settings.adBlock) {
                save { store.setAdBlock(it) }
            }
            val rules by Graph.adBlocker.ruleCount.collectAsState()
            val youTubeScript by Graph.adBlocker.youTube.script.collectAsState()
            UpdateRow("Filter list", "$rules rules from EasyList. YouTube script ${youTubeScript?.version ?: "not ready"}. Update both if YouTube stops playing.") {
                Graph.adBlocker.update()
                try {
                    "Filter list updated. YouTube script ${Graph.adBlocker.youTube.updateFromGitHub()}"
                } catch (e: IOException) {
                    "Filter list updated. YouTube script not changed: ${e.message}"
                }
            }
            SwitchSetting("Block pop-ups", "Stops pages from opening ad windows. You can still open a blocked one.", settings.blockPopups) { save { store.setBlockPopups(it) } }
        }
        HorizontalDivider()
        Group("Privacy") {
            var choosingDns by remember { mutableStateOf(false) }
            ButtonSetting(
                "Secure DNS (DoH)",
                "${settings.doh.provider.label}${if (settings.doh.isOn && settings.doh.stronger) ", stronger mode" else ""}. Gets past blocks of your internet provider without slowing down.",
                "Change",
            ) { choosingDns = true }
            if (choosingDns) SecureDnsSheet(settings.doh) { choosingDns = false }
            SwitchSetting("Block screenshots in incognito", "Also hides incognito pages in the recent apps list.", settings.blockIncognitoScreenshots) { save { store.setBlockIncognitoScreenshots(it) } }
            var clearing by remember { mutableStateOf(false) }
            ButtonSetting("Clear browsing data", "History, cookies, and saved files of pages. You choose what goes.", "Clear") { clearing = true }
            if (clearing) ClearDataDialog { clearing = false }
        }
    }
}

@Composable
private fun SavingSettings(settings: AppSettings, onBack: () -> Unit) {
    val store = Graph.settings
    val saver = settings.dataSaver
    val now by Graph.saving.state.collectAsState()
    fun change(next: DataSaver) = save { store.setDataSaver(next) }
    BackHandler(onBack = onBack)
    SettingsPage(SettingsPlace.SAVING.label, onBack) {
        Group("Data saver") {
            Options(SaverTime.entries, saver.time, { it.label }) { change(saver.copy(time = it)) }
            Note(
                when {
                    saver.time == SaverTime.OFF -> "Pages load everything."
                    now.data != null -> "On now. Pages change when they load again. In compatibility mode a site still gets everything."
                    else -> "Resting, because you are on Wi-Fi."
                },
            )
            val isUsed = saver.time != SaverTime.OFF
            SwitchSetting("Videos wait for a tap", "Nothing plays or loads by itself.", saver.noAutoplay, isUsed) { change(saver.copy(noAutoplay = it)) }
            SwitchSetting("Letters of the phone", "Leaves out the fonts that pages bring along.", saver.noFonts, isUsed) { change(saver.copy(noFonts = it)) }
            SwitchSetting("No pictures", "Saves the most. \"Show pictures\" in the menu loads them for one tab.", saver.noPictures, isUsed) { change(saver.copy(noPictures = it)) }
        }
        HorizontalDivider()
        Group("Light mode") {
            Options(LightTime.entries, settings.light, { it.label }) { save { store.setLight(it) } }
            Note(
                (if (now.isLight) "On now. " else "") +
                    "Only the open page stays in memory, the bar stops mirroring the page, scrolling uses the usual speed, and the qualities of a video are not looked up before it plays.",
            )
        }
    }
}

@Composable
private fun DownloadSettings(settings: AppSettings, onBack: () -> Unit) {
    val store = Graph.settings
    BackHandler(onBack = onBack)
    SettingsPage(SettingsPlace.DOWNLOADS.label, onBack) {
        Group("Files") {
            val context = LocalContext.current
            val pickFolder = rememberFolderPicker()
            val path = remember(settings.saveFolder) { Graph.storage.fullPath(settings) }
            ButtonSetting("Download location", "$path. On an SD card, make or choose a folder: Android does not allow the card itself.", "Change", onClick = pickFolder)
            Row {
                TextButton(onClick = { openFolder(context, settings) }) { Text("Open folder") }
                if (settings.saveFolder != null) TextButton(onClick = { save { store.setSaveFolder(null) } }) { Text("Use the usual folder") }
            }
            SwitchSetting("Sort files into folders", "Puts new files into Videos, Music, Documents, APKs, Compressed, Images or Others.", settings.sortByType) { save { store.setSortByType(it) } }
        }
        HorizontalDivider()
        Group("Speed") {
            NumberSetting("Downloads at the same time", null, settings.parallelDownloads, 1, SettingsStore.MAX_PARALLEL) { save { store.setParallelDownloads(it) } }
            NumberSetting("Parts for each file", "More parts can be faster. Some servers allow only a few.", settings.threads, 1, SettingsStore.MAX_PARTS) { save { store.setThreads(it) } }
            SwitchSetting("Turbo for social links", "Uses aria2c for YouTube and similar links. Turn it off if downloads fail.", settings.turbo) { save { store.setTurbo(it) } }
            SwitchSetting("Wi-Fi only", "Downloads wait when only mobile data is available.", settings.wifiOnly) { save { store.setWifiOnly(it) } }
            SleepSetting()
        }
        HorizontalDivider()
        Group("Videos and links") {
            SwitchSetting("Find qualities automatically", "Starts as soon as a video opens or plays, so its downloads are ready when you want them.", settings.autoQualities) { save { store.setAutoQualities(it) } }
            SwitchSetting("Save subtitles with videos", "In the language you used last, else Bangla or English. You can change it before each download.", settings.autoSubtitles) { save { store.setAutoSubtitles(it) } }
            SubtitleModels()
            SwitchSetting("Offer copied links", "Asks once to download a link you copied, when you open the app.", settings.clipboardLinks) { save { store.setClipboardLinks(it) } }
        }
    }
}

@Composable
private fun SubtitleModels() {
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf(0L) }
    val jobs by Graph.subtitleMaker.jobs.collectAsState()
    LaunchedEffect(jobs.isEmpty()) { bytes = Graph.subtitleModels.usedBytes() }
    if (bytes > 0) {
        ButtonSetting("AI subtitle maker", "Its models use ${formatBytes(bytes)}. Deleted ones are downloaded again when you need them. Your subtitles stay.", "Delete", isEnabled = jobs.isEmpty()) {
            scope.launch {
                Graph.subtitleModels.deleteAll()
                bytes = Graph.subtitleModels.usedBytes()
            }
        }
    }
}

/** Whether Android lets the app run while the phone sleeps. Only the phone's own page can change that. */
@Composable
private fun SleepSetting() {
    val context = LocalContext.current
    val inFront = LocalWindowInfo.current.isWindowFocused
    var runsFreely by remember { mutableStateOf(Graph.device.mayRunFreely) }
    var isAsked by remember { mutableStateOf(false) }
    var isIgnored by remember { mutableStateOf(false) }
    LaunchedEffect(inFront) {
        if (!inFront) return@LaunchedEffect
        // Back from the phone's settings. Some phones need a moment until the change counts.
        repeat(6) {
            runsFreely = Graph.device.mayRunFreely
            if (runsFreely) isAsked = false
            if (!isAsked) return@LaunchedEffect
            delay(500)
        }
        isAsked = false
        isIgnored = true
    }
    val askPhone = {
        isAsked = true
        openBatteryQuestion(context)
    }
    if (isIgnored) {
        AlertDialog(
            onDismissRequest = { isIgnored = false },
            title = { Text("Not active yet") },
            text = { Text("The phone still limits Bull Browser Beta in the background. On some phones, such as vivo and iQOO, \"Allow background power usage\" can look selected without being active.\n\nOpen the page again, tap \"Background power smart control\" first, and then \"Allow background power usage\".") },
            confirmButton = {
                TextButton(onClick = {
                    isIgnored = false
                    askPhone()
                }) { Text("Open again") }
            },
            dismissButton = { TextButton(onClick = { isIgnored = false }) { Text("Close") } },
        )
    }
    ButtonSetting(
        "Downloads with the screen off",
        if (runsFreely) "Allowed. Long downloads can finish while the phone sleeps." else "Android may stop long downloads. Allow Bull Browser Beta to keep running.",
        if (runsFreely) "Settings" else "Allow",
    ) { if (runsFreely) context.startActivity(Graph.device.appSettings()) else askPhone() }
}

@Composable
private fun HelpSettings(settings: AppSettings, onAbout: () -> Unit, onUpdate: () -> Unit, onShare: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    SettingsPage(SettingsPlace.HELP.label, onBack) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(56.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                Note("Version ${BuildConfig.VERSION_NAME}")
            }
        }
        ButtonSetting("New versions", "Looks for a newer Bull Browser Beta.", "Check", onClick = onUpdate)
        var version by remember { mutableStateOf("") }
        LaunchedEffect(settings.lastYtDlpUpdate) { version = Graph.ytDlp.version() ?: "Not ready" }
        SwitchSetting("Automatic updates", "Keeps the filter list and yt-dlp fresh while you use the app. When it is off, websites can stop working until you tap Update.", settings.autoUpdate) { save { Graph.settings.setAutoUpdate(it) } }
        UpdateRow("Video sites", "yt-dlp ${version.ifEmpty { "is being checked" }}. Updated ${AutoUpdate.dayOf(settings.lastYtDlpUpdate)}. Update it when a video site stops working.") {
            Graph.ytDlp.update()
            "yt-dlp is up to date"
        }
        HorizontalDivider()
        ButtonSetting("Error report", "Copies recent errors as text. It can include links you opened, but never incognito links.", "Copy") {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(ShareAndClipboardHandler.OWN_LABEL, "Bull Browser Beta ${BuildConfig.VERSION_NAME}, yt-dlp $version\n\n${ErrorLog.text()}"))
            Graph.tabs.message = "Error report copied"
        }
        ButtonSetting("Share Bull Browser Beta", "Sends the app itself to a friend.", "Share", onClick = onShare)
        ButtonSetting("About and licences", "Who made it, and the free software inside.", "Open", onClick = onAbout)
        Note("Download only videos you have permission to save.")
    }
}

/** The choice is saved even when the page closes in the same moment. */
private fun save(change: suspend () -> Unit) {
    Graph.scope.launch { change() }
}
