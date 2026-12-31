package app.bulls.downloadmanager.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BatchBuilder
import app.bulls.downloadmanager.browser.BatchOption
import app.bulls.downloadmanager.browser.BatchVideo
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.download.FreeSpace
import app.bulls.downloadmanager.download.SpaceCheck
import app.bulls.downloadmanager.extractor.SubtitleChoice
import app.bulls.downloadmanager.extractor.SubtitleFormat
import app.bulls.downloadmanager.util.formatBytes

/** Every video on the page, one entry each. Recalculated only when something new is found. */
@Composable
fun rememberBatch(tab: BrowserTab): List<BatchVideo> {
    val media = tab.media.toList()
    val search = tab.pageSearch
    val title = tab.title
    return remember(media, search, title) { BatchBuilder.videos(media, search, title) }
}

/** Sits above the single-video button. The number is the count of videos on the page. */
@Composable
fun BatchButton(count: Int, onClick: () -> Unit) {
    BadgedBox(badge = { Badge { Text("$count") } }) {
        FloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) { AppIcon(R.drawable.ic_batch, "Download several of $count videos") }
    }
}

@Composable
fun BatchSheet(tab: BrowserTab, settings: AppSettings, onDownload: (List<DownloadTask>) -> Unit, close: () -> Unit) {
    val videos = rememberBatch(tab)
    // Only the user's own changes are kept here, so videos found later join with the defaults.
    val unchecked = remember { mutableStateMapOf<String, Boolean>() }
    val names = remember { mutableStateMapOf<String, String>() }
    val chosen = remember { mutableStateMapOf<String, Int>() }
    var qualityForAll by remember { mutableIntStateOf(0) }
    var toVault by remember { mutableStateOf(false) }
    var withSubtitles by remember { mutableStateOf(settings.autoSubtitles) }
    var renaming by remember { mutableStateOf<BatchVideo?>(null) }

    fun optionOf(video: BatchVideo): BatchOption =
        chosen[video.id]?.let { quality -> video.options.firstOrNull { it.quality == quality } } ?: BatchBuilder.pick(video.options, qualityForAll)

    val selected = videos.filter { unchecked[it.id] != true }

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Detected Videos (${videos.size})", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val all = selected.size == videos.size
            TextButton(onClick = { videos.forEach { unchecked[it.id] = all } }) { Text(if (all) "Deselect All" else "Select All") }
            Box(Modifier.weight(1f))
            QualityMenu(
                label = "Set Quality for All",
                options = listOf(0 to "Best available") + BatchBuilder.COMMON_QUALITIES.map { it to "Up to ${it}p" },
            ) {
                qualityForAll = it
                chosen.clear()
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(videos, key = { it.id }, contentType = { "video" }) { video ->
                BatchRow(
                    video = video,
                    title = names[video.id] ?: video.title,
                    checked = unchecked[video.id] != true,
                    option = optionOf(video),
                    onCheck = { unchecked[video.id] = !it },
                    onQuality = { chosen[video.id] = it },
                    onRename = { renaming = video },
                )
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VaultCheckbox(toVault) { toVault = it }
            Row(Modifier.fillMaxWidth().clickable { withSubtitles = !withSubtitles }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(withSubtitles, { withSubtitles = it })
                Text("Save subtitles too, when a video has them", Modifier.weight(1f))
            }
            val size = selected.map { optionOf(it).bytes }
            if (selected.isNotEmpty() && size.all { it > 0 }) {
                Text("About ${formatBytes(size.sum())} in total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            var free by remember { mutableStateOf<FreeSpace?>(null) }
            LaunchedEffect(settings.saveFolder, toVault) { free = Graph.storage.freeSpace(toVault) }
            val tooBig = free?.let { SpaceCheck.of(it, size.sumOf { bytes -> bytes.coerceAtLeast(0) }, joined = false).short } != null
            if (tooBig) Warning("Not enough storage space. Choose fewer videos or a lower quality.")
            Button(
                onClick = {
                    onDownload(
                        selected.map { video ->
                            val option = optionOf(video)
                            val track = if (withSubtitles) Graph.tabs.batchSubtitle(tab, video, option, settings.subtitleLanguage) else null
                            Graph.tabs.batchTask(tab, option, names[video.id] ?: video.title)
                                .copy(toVault = toVault, subtitle = track?.let { SubtitleChoice(it, SubtitleFormat.SRT).encode() })
                        },
                    )
                    close()
                },
                enabled = selected.isNotEmpty() && !tooBig,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Download Selected (${selected.size})") }
        }
    }

    renaming?.let { video ->
        RenameDialog(names[video.id] ?: video.title, { renaming = null }) { names[video.id] = it }
    }
}

@Composable
private fun BatchRow(
    video: BatchVideo,
    title: String,
    checked: Boolean,
    option: BatchOption,
    onCheck: (Boolean) -> Unit,
    onQuality: (Int) -> Unit,
    onRename: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onCheck(!checked) }.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheck)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        video.format,
                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                if (option.bytes > 0) {
                    Text(formatBytes(option.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (video.options.size > 1) {
            QualityMenu(option.label, video.options.map { it.quality to it.label }, onQuality)
        } else {
            Text(option.label, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppIconButton(R.drawable.ic_edit, "Rename", onClick = onRename)
    }
}

@Composable
private fun QualityMenu(label: String, options: List<Pair<Int, String>>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("$label  ▾") }
        DropdownMenu(open, { open = false }) {
            options.forEach { (quality, name) ->
                DropdownMenuItem({ Text(name) }, {
                    open = false
                    onSelect(quality)
                })
            }
        }
    }
}

@Composable
fun RenameDialog(current: String, close: () -> Unit, onRename: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Rename") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth()) },
        confirmButton = {
            TextButton(
                onClick = {
                    onRename(text.trim())
                    close()
                },
                enabled = text.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
