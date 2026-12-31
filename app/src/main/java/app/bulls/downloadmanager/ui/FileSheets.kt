package app.bulls.downloadmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.download.DownloadManager
import app.bulls.downloadmanager.download.FileDetails
import app.bulls.downloadmanager.download.FileFacts
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.vault.VaultItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A new name for a finished file. The file type stands beside the field, where it cannot be deleted by accident. */
@Composable
fun RenameFileDialog(task: DownloadTask, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val extension = remember(task.id) { FileNames.extensionOf(task.fileName) }
    val old = remember(task.id) { if (extension.isEmpty()) task.fileName else task.fileName.dropLast(extension.length + 1) }
    var name by remember(task.id) { mutableStateOf(old) }
    var isTaken by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val base = FileNames.baseOf(name, extension)
    val wrong = FileNames.problemOf(base, extension)
    LaunchedEffect(name) {
        isTaken = false
        refusal = null
        if (wrong != null || base == old) return@LaunchedEffect
        delay(200) // Waits for the next letter instead of searching the folder for each one.
        isTaken = Graph.storage.isNameTaken(task.outputUri.orEmpty(), if (extension.isEmpty()) base else "$base.$extension")
    }
    val problem = wrong ?: refusal ?: if (isTaken) "A file with this name is already there." else null

    AlertDialog(
        onDismissRequest = { if (!working) close() },
        title = { Text("Rename") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !working,
                    label = { Text("File name") },
                    suffix = if (extension.isEmpty()) null else { { Text(".$extension") } },
                    supportingText = { Text(problem ?: if (extension.isEmpty()) "" else "The file type .$extension stays as it is.") },
                    isError = problem != null,
                    maxLines = 3,
                )
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    working = true
                    scope.launch {
                        when (val result = Graph.downloads.rename(task.id, base)) {
                            is DownloadManager.RenameResult.Done -> {
                                Graph.player.fileMoved(result.oldUri, result.newUri)
                                haptics.confirm()
                                Graph.tabs.message = "File renamed"
                                close()
                            }
                            is DownloadManager.RenameResult.Refused -> refusal = result.reason
                        }
                        working = false
                    }
                },
                enabled = !working && problem == null && base != old,
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = close, enabled = !working) { Text("Cancel") } },
    )
}

@Composable
fun FileInfoSheet(task: DownloadTask, close: () -> Unit) {
    val inspector = Graph.inspector
    FileInfo(task, { inspector.details(task) }, { inspector.content(task) }, close)
}

@Composable
fun FileInfoSheet(item: VaultItem, close: () -> Unit) {
    val inspector = Graph.inspector
    val file = Graph.vault.fileOf(item)
    FileInfo(item, { inspector.details(item, file) }, { inspector.content(item, file) }, close)
}

@Composable
private fun FileInfo(key: Any, load: suspend () -> FileDetails, loadContent: suspend () -> List<Pair<String, String>>, close: () -> Unit) {
    var details by remember(key) { mutableStateOf<FileDetails?>(null) }
    // Null while the file is still being read.
    var content by remember(key) { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(key) {
        val found = load()
        details = found
        content = if (found.exists) loadContent() else emptyList()
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("File Info", style = MaterialTheme.typography.titleLarge)
            val info = details
            if (info == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else Facts(info, content)
        }
    }
}

@Composable
private fun Facts(info: FileDetails, content: List<Pair<String, String>>?) {
    val context = LocalContext.current
    Fact("File name", info.name)
    Fact("Type", info.kind, info.mimeType)
    Fact("Size", FileFacts.size(info.bytes))
    Fact(info.timeTitle, FileFacts.time(info.time))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact("Location", info.path ?: "Hidden inside the app", info.place + if (info.path == null) ". No other app and no gallery can see it." else "")
            if (!info.exists) NotFound()
        }
        if (info.path != null) AppIconButton(R.drawable.ic_copy, "Copy path") { copyText(context, info.path, "Path copied") }
    }
    if (content == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    content.orEmpty().forEach { (title, value) -> Fact(title, value) }
    if (info.source != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Fact("Source", info.source, maxLines = 1) }
            AppIconButton(R.drawable.ic_copy, "Copy source link") { copyText(context, info.source, "Link copied") }
        }
    }
}

@Composable
private fun Fact(title: String, value: String, note: String? = null, maxLines: Int = Int.MAX_VALUE) {
    Column {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NotFound() {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_warning, null, size = 16.dp, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text("File not found at this location", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

private fun copyText(context: Context, text: String, message: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(ShareAndClipboardHandler.OWN_LABEL, text))
    Graph.tabs.message = message
}
