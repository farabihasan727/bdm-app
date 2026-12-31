package app.bulls.downloadmanager.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.NameConflict
import app.bulls.downloadmanager.download.FreeSpace
import app.bulls.downloadmanager.download.SpaceCheck
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.extractor.SubtitleChoice
import app.bulls.downloadmanager.extractor.SubtitleFormat
import app.bulls.downloadmanager.extractor.SubtitleMatcher
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.formatBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The last question before a download starts: its name, subtitles, and whether it fits. */
@Composable
fun PreDownloadSheet(request: DownloadRequest, settings: AppSettings, onDownload: (DownloadTask) -> Unit, close: () -> Unit) {
    val storage = Graph.storage
    val active by remember { Graph.downloads.active }.collectAsState(initial = emptyList())
    var task by remember(request) { mutableStateOf(request.task) }
    // Only a direct file can have an unknown type or size here. The others are made by this app.
    val isFile = task.engine == EngineKind.HTTP
    val extension = if (isFile) FileNames.extensionOf(task.fileName) else task.container.ifEmpty { "mp4" }
    val suggestion = if (isFile) task.fileName.removeSuffix(".$extension") else FileNames.join(task.title, "")
    var typed by remember(request) { mutableStateOf<String?>(null) }
    val base = typed ?: suggestion
    val fileName = FileNames.join(base, extension)

    var asking by remember(request) { mutableStateOf(isFile && (task.totalBytes <= 0 || extension.isEmpty())) }
    LaunchedEffect(request) {
        if (asking) {
            Graph.describeFile(request.task)?.let { task = it }
            asking = false
        }
    }

    var free by remember { mutableStateOf<FreeSpace?>(null) }
    LaunchedEffect(settings.saveFolder, task.toVault) { free = storage.freeSpace(task.toVault) }
    val reserved = active.sumOf { if (it.totalBytes > 0) (it.totalBytes - it.downloadedBytes).coerceAtLeast(0) else 0 }
    val space = free?.let { SpaceCheck.of(it, task.totalBytes, joined = !isFile, reserved = reserved) }

    // Null means the name is free.
    var otherName by remember(request) { mutableStateOf<String?>(null) }
    var conflict by remember(request) { mutableStateOf(NameConflict.RENAME) }
    LaunchedEffect(fileName, settings.saveFolder, settings.sortByType, task.toVault) {
        delay(150) // Waits for the next letter instead of searching the folder for each one.
        otherName = if (!task.toVault && storage.isTaken(fileName)) storage.freeName(fileName) else null
    }

    // The first part is true once the user touched the list. Until then the best match is used, also when it appears late.
    var ownChoice by remember(request) { mutableStateOf<Pair<Boolean, SubtitleTrack?>>(false to null) }
    var format by remember { mutableStateOf(SubtitleFormat.SRT) }
    val source = request.subtitles.takeIf { !task.audioOnly }
    var fromYtDlp by remember(request) { mutableStateOf<List<SubtitleTrack>?>(null) }
    LaunchedEffect(request) { if (source?.askYtDlp == true) fromYtDlp = Graph.subtitlesOf(request.task) }
    val match = source?.find?.invoke()
    val tracks = match?.tracks.orEmpty() + fromYtDlp.orEmpty()
    val searching = source?.askYtDlp == true && fromYtDlp == null
    val suggested = when {
        !settings.autoSubtitles || source == null -> null
        searching && tracks.isEmpty() -> SubtitleTrack.BEST
        match?.isSure == false && fromYtDlp.isNullOrEmpty() -> null
        else -> SubtitleMatcher.pick(tracks, settings.subtitleLanguage)
    }
    val track = if (ownChoice.first) ownChoice.second else suggested

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Download", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = base,
                onValueChange = { typed = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("File name") },
                // Outside the text, so it cannot be deleted by accident.
                suffix = if (extension.isEmpty()) null else { { Text(".$extension") } },
                maxLines = 3,
            )
            if (extension.equals("apk", ignoreCase = true)) {
                Warning("This is an app, not a video. Fake apps from pop-ups can harm the phone. Download it only if you were looking for it.")
            }

            if (otherName != null) {
                Column {
                    Text("A file with this name is already there", style = MaterialTheme.typography.titleSmall)
                    Choice("Save as $otherName", conflict == NameConflict.RENAME) { conflict = NameConflict.RENAME }
                    Choice("Overwrite the old file", conflict == NameConflict.OVERWRITE) { conflict = NameConflict.OVERWRITE }
                }
            }

            if (source != null) {
                if (tracks.isNotEmpty()) SubtitlePicker(tracks, track, format, { ownChoice = true to it }, { format = it })
                val note = when {
                    searching -> "Looking for subtitles. If there are any, they are saved too."
                    tracks.isEmpty() && source.onPage -> "No subtitles found yet. If the video has a CC button, play it and turn CC on. They then appear here."
                    tracks.isEmpty() -> "This video has no subtitles."
                    match?.isSure == false && track == null -> "These files are on the same page. Choose one if it belongs to this video."
                    else -> null
                }
                if (note != null) Quiet(note)
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val size = when {
                    asking -> "Checking"
                    task.totalBytes > 0 -> formatBytes(task.totalBytes)
                    else -> "Not known"
                }
                Quiet("File size: $size")
                if (space != null && space.available >= 0) Quiet("Available space: ${formatBytes(space.available)}")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pickFolder = rememberFolderPicker()
                Quiet(if (task.toVault) "Goes to the Private Vault" else "Folder: ${storage.folderLabel(settings)}", Modifier.weight(1f))
                if (!task.toVault) TextButton(onClick = pickFolder) { Text("Change") }
            }
            when (space?.short) {
                SpaceCheck.Shortage.TARGET -> Warning("Not enough storage space. Delete something, or choose another folder or an SD card.")
                SpaceCheck.Shortage.WORKING -> Warning(
                    if (isFile) "Not enough storage space on the phone. Files are put together there before they go to the SD card."
                    else "Not enough storage space on the phone. Joining picture and sound needs room for the video twice for a moment.",
                )
                null -> Unit
            }
        }
        // The keyboard pushes the buttons up together with the text field.
        Row(Modifier.fillMaxWidth().imePadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = close, modifier = Modifier.weight(1f)) { Text(if (otherName != null) "Skip" else "Cancel") }
            Button(
                onClick = {
                    val chosen = ownChoice.second?.language.orEmpty()
                    if (chosen.isNotEmpty()) Graph.scope.launch { Graph.settings.setSubtitleLanguage(chosen) }
                    onDownload(
                        task.copy(
                            title = FileNames.join(base, ""),
                            fileName = fileName,
                            conflict = if (otherName != null) conflict else NameConflict.RENAME,
                            subtitle = track?.let { SubtitleChoice(it, format).encode() },
                        ),
                    )
                    close()
                },
                enabled = base.isNotBlank() && space?.short == null,
                modifier = Modifier.weight(1f),
            ) { Text("Download") }
        }
    }
}

@Composable
private fun SubtitlePicker(
    tracks: List<SubtitleTrack>,
    chosen: SubtitleTrack?,
    format: SubtitleFormat,
    onTrack: (SubtitleTrack?) -> Unit,
    onFormat: (SubtitleFormat) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Subtitles", style = MaterialTheme.typography.titleSmall)
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { open = true }) { Text("${chosen?.label ?: "None"}  ▾") }
            DropdownMenu(open, { open = false }) {
                (listOf<SubtitleTrack?>(null) + tracks).forEach { track ->
                    DropdownMenuItem({ Text(track?.label ?: "None") }, {
                        open = false
                        onTrack(track)
                    })
                }
            }
        }
        if (chosen != null) {
            SubtitleFormat.entries.forEach { FilterChip(it == format, { onFormat(it) }, { Text(".${it.name.lowercase()}") }) }
        }
    }
}

/** One line of a list where a single thing can be chosen. */
@Composable
fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        // The whole row reacts, so the button itself has nothing to do.
        RadioButton(selected, null, Modifier.padding(12.dp))
        Text(label, Modifier.weight(1f))
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A red box for things that stop or endanger a download. */
@Composable
fun Warning(text: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
        Text(text, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Opens Android's folder picker and remembers the choice for all new downloads. */
@Composable
fun rememberFolderPicker(): () -> Unit {
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) {
            scope.launch {
                if (!Graph.storage.chooseFolder(folder)) Graph.tabs.message = "Choose a folder on the phone or on an SD card."
            }
        }
    }
    return {
        try {
            picker.launch(null)
        } catch (_: ActivityNotFoundException) {
            Graph.tabs.message = "This phone has no folder picker."
        }
    }
}
