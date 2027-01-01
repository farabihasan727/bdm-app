package app.bulls.downloadmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.SearchEngine
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.data.ThemeMode
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.extractor.friendlyError
import app.bulls.downloadmanager.update.AutoUpdate
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.formatBytes
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: AppSettings, onBack: () -> Unit) {
    BackHandler { onBack() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SlimIconButton(R.drawable.ic_back, "Back") { onBack() }
            Text("Settings", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        }
        SettingsList(settings, Modifier.weight(1f))
    }
}

@Composable
private fun SettingsList(settings: AppSettings, modifier: Modifier) {
    val store = Graph.settings
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Setting("Theme") {
            Options(ThemeMode.entries, settings.theme, { it.label }) { scope.launch { store.setTheme(it) } }
        }
        HorizontalDivider()
        NumberSetting("Downloads at the same time", null, settings.parallelDownloads, 1, SettingsStore.MAX_PARALLEL) { scope.launch { store.setParallelDownloads(it) } }
        SwitchSetting("Wi-Fi only", "Downloads wait when only mobile data is available.", settings.wifiOnly) {
            scope.launch { store.setWifiOnly(it) }
        }
        val pickFolder = rememberFolderPicker()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Download location", style = MaterialTheme.typography.titleMedium)
                Note("${Graph.storage.folderLabel(settings)}. On an SD card, make or choose a folder: Android does not allow the card itself.")
            }
            if (settings.saveFolder != null) TextButton(onClick = { scope.launch { store.setSaveFolder(null) } }) { Text("Reset") }
            FilledTonalButton(onClick = pickFolder) { Text("Change") }
        }
        SwitchSetting(
            "Auto-categorize downloads by file type",
            "Puts new files into Videos, Music, Documents, APKs, Compressed, Images or Others.",
            settings.sortByType,
        ) { scope.launch { store.setSortByType(it) } }
        SwitchSetting(
            "Save subtitles with videos",
            "Chooses subtitles by itself when a video has them, in the language you used last, else Bangla or English. You can change it before each download.",
            settings.autoSubtitles,
        ) { scope.launch { store.setAutoSubtitles(it) } }
        var modelBytes by remember { mutableStateOf(0L) }
        val subtitleJobs by Graph.subtitleMaker.jobs.collectAsState()
        LaunchedEffect(subtitleJobs.isEmpty()) { modelBytes = Graph.subtitleModels.usedBytes() }
        if (modelBytes > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("AI subtitle maker", style = MaterialTheme.typography.titleMedium)
                    Note("Its models use ${formatBytes(modelBytes)}. Deleted ones are downloaded again when you need them. Your subtitles stay.")
                }
                FilledTonalButton(enabled = subtitleJobs.isEmpty(), onClick = {
                    scope.launch {
                        Graph.subtitleModels.deleteAll()
                        modelBytes = Graph.subtitleModels.usedBytes()
                    }
                }) { Text("Delete") }
            }
        }
        SwitchSetting(
            "Auto-detect clipboard links",
            "Offers to download a link you copied when you open the app. Each link is offered once.",
            settings.clipboardLinks,
        ) { scope.launch { store.setClipboardLinks(it) } }
        val screen = LocalContext.current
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
            openBatteryQuestion(screen)
        }
        if (isIgnored) {
            AlertDialog(
                onDismissRequest = { isIgnored = false },
                title = { Text("Not active yet") },
                text = { Text("The phone still limits BULL DOWNLOAD MANAGER in the background. On some phones, such as vivo and iQOO, \"Allow background power usage\" can look selected without being active.\n\nOpen the page again, tap \"Background power smart control\" first, and then \"Allow background power usage\".") },
                confirmButton = {
                    TextButton(onClick = {
                        isIgnored = false
                        askPhone()
                    }) { Text("Open again") }
                },
                dismissButton = { TextButton(onClick = { isIgnored = false }) { Text("Close") } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Downloads with the screen off", style = MaterialTheme.typography.titleMedium)
                Note(if (runsFreely) "Allowed. Long downloads can finish while the phone sleeps." else "Android may stop long downloads. Allow BULL DOWNLOAD MANAGER to keep running.")
            }
            FilledTonalButton(onClick = { if (runsFreely) screen.startActivity(Graph.device.appSettings()) else askPhone() }) {
                Text(if (runsFreely) "Settings" else "Allow")
            }
        }
        SwitchSetting(
            "Find qualities automatically",
            "Starts reading as soon as a video opens on YouTube, Facebook and similar sites. Uses some battery.",
            settings.autoQualities,
        ) { scope.launch { store.setAutoQualities(it) } }
        SwitchSetting(
            "Turbo for social links",
            "Uses aria2c for YouTube and similar links. Turn it off if downloads fail.",
            settings.turbo,
        ) { scope.launch { store.setTurbo(it) } }
        HorizontalDivider()
        var choosingDns by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Secure DNS (DoH)", style = MaterialTheme.typography.titleMedium)
                Note("${settings.doh.provider.label}${if (settings.doh.isOn && settings.doh.stronger) ", stronger mode" else ""}. Bypasses ISP DNS blocks without slowing down speed.")
            }
            FilledTonalButton(onClick = { choosingDns = true }) { Text("Change") }
        }
        if (choosingDns) SecureDnsSheet(settings.doh) { choosingDns = false }
        SwitchSetting("Block ads", "Filters ads and trackers with EasyList, and removes ads from YouTube. If YouTube stops playing, update the filter list or allow ads there from the browser menu.", settings.adBlock) {
            scope.launch { store.setAdBlock(it) }
        }
        val rules by Graph.adBlocker.ruleCount.collectAsState()
        val youTubeScript by Graph.adBlocker.youTube.script.collectAsState()
        UpdateRow("Filter list", "$rules rules. YouTube script ${youTubeScript?.version ?: "not ready"}.\nLast update: ${AutoUpdate.dayOf(settings.lastFilterUpdate)}") {
            Graph.adBlocker.update()
            try {
                "Filter list updated. YouTube script ${Graph.adBlocker.youTube.updateFromGitHub()}"
            } catch (e: IOException) {
                "Filter list updated. YouTube script not changed: ${e.message}"
            }
        }
        SwitchSetting("Block pop-ups", "Stops pages from opening ad windows. You can still open a blocked one.", settings.blockPopups) {
            scope.launch { store.setBlockPopups(it) }
        }
        SwitchSetting("Background sound", "Music and speech go on when the screen is off or another app is open.", settings.backgroundPlay) {
            scope.launch { store.setBackgroundPlay(it) }
        }
        SwitchSetting("Smoothest scrolling", "Uses the highest speed of a 90 or 120 Hz screen. Costs some battery, and rests while a video or battery saver is on.", settings.smoothScrolling) {
            scope.launch { store.setSmoothScrolling(it) }
        }
        SwitchSetting("Block screenshots in incognito", "Also hides incognito pages in the recent apps list.", settings.blockIncognitoScreenshots) {
            scope.launch { store.setBlockIncognitoScreenshots(it) }
        }
        Setting("Search engine") {
            Options(SearchEngine.entries, settings.searchEngine, { it.label }) { scope.launch { store.setSearchEngine(it) } }
        }
        HorizontalDivider()
        var version by remember { mutableStateOf("") }
        LaunchedEffect(settings.lastYtDlpUpdate) { version = Graph.ytDlp.version() ?: "Not ready" }
        SwitchSetting("Automatic updates", "Keeps the filter list and yt-dlp fresh while you use the app. When it is off, websites can stop working until you tap Update.", settings.autoUpdate) {
            scope.launch { store.setAutoUpdate(it) }
        }
        UpdateRow("yt-dlp", "${version.ifEmpty { "Checking" }}\nLast update: ${AutoUpdate.dayOf(settings.lastYtDlpUpdate)}") {
            Graph.ytDlp.update()
            "yt-dlp is up to date"
        }
        val context = LocalContext.current
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Error report", style = MaterialTheme.typography.titleMedium)
                Note("Copies recent errors as text. It can include links you opened, but never incognito links.")
            }
            FilledTonalButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(ShareAndClipboardHandler.OWN_LABEL, "BULL DOWNLOAD MANAGER ${BuildConfig.VERSION_NAME}, yt-dlp $version\n\n${ErrorLog.text()}"))
                Graph.tabs.message = "Error report copied"
            }) { Text("Copy") }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(56.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall)
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(
            "Download only videos you have permission to save.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Setting(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun <T> Options(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(option == selected, { onSelect(option) }, SegmentedButtonDefaults.itemShape(index, options.size)) {
                Text(label(option), maxLines = 1)
            }
        }
    }
}

@Composable
private fun NumberSetting(title: String, note: String?, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Setting("$title: ${position.roundToInt()}") {
        if (note != null) Note(note)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onChange(position.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = max - min - 1,
        )
    }
}

@Composable
private fun SwitchSetting(title: String, note: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(note)
        }
        Switch(value, onChange)
    }
}

@Composable
private fun UpdateRow(title: String, detail: String, update: suspend () -> String) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(detail)
        }
        FilledTonalButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                Graph.tabs.message = try {
                    update()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    friendlyError(e.message)
                } catch (e: Exception) {
                    friendlyError(e.message)
                } finally {
                    busy = false
                }
            }
        }) { Text(if (busy) "Updating" else "Update") }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
