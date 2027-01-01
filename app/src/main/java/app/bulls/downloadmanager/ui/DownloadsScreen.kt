package app.bulls.downloadmanager.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.TaskStatus
import app.bulls.downloadmanager.download.FileCategory
import app.bulls.downloadmanager.download.TypeFilter
import app.bulls.downloadmanager.download.formatSpeed
import app.bulls.downloadmanager.download.progressText
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.player.PlayOption
import app.bulls.downloadmanager.subtitle.SubtitleProgress
import app.bulls.downloadmanager.subtitle.SubtitleSource
import app.bulls.downloadmanager.subtitle.playSubtitles
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.util.withoutCounts
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(settings: AppSettings, filter: TypeFilter, onFilter: (TypeFilter) -> Unit, askPermission: () -> Unit, onDownload: (DownloadRequest) -> Unit) {
    val all by remember { Graph.downloads.all }.collectAsState(initial = emptyList())
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<DownloadTask?>(null) }
    val haptics = rememberHaptics()
    val (completed, active) = remember(all, filter) { all.filter(filter::shows).partition { it.status == TaskStatus.COMPLETED } }
    // Read once for the whole list, so a row is drawn again only when something about its own file changes.
    val subtitleJobs by Graph.subtitleMaker.jobs.collectAsState()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Downloads", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            // Of everything, also of what the filter hides.
            val running = all.filter { it.status == TaskStatus.RUNNING }
            if (running.isNotEmpty()) SpeedPill(running.sumOf { it.speed })
            AppIconButton(R.drawable.ic_lock, "Private Vault") { Graph.vaultLock.open() }
        }
        if (filter != TypeFilter.EVERYTHING) {
            InputChip(
                selected = true,
                onClick = { onFilter(TypeFilter.EVERYTHING) },
                label = { Text("Filter: ${filter.label}") },
                modifier = Modifier.padding(horizontal = 16.dp),
                leadingIcon = { AppIcon(filter.icon, null, size = 18.dp) },
                trailingIcon = { AppIcon(R.drawable.ic_close, "Show everything", size = 18.dp) },
            )
        }
        PrimaryTabRow(pager.currentPage) {
            Tab(pager.currentPage == 0, { scope.launch { pager.animateScrollToPage(0) } }, text = { Text("Active (${active.size})") })
            Tab(pager.currentPage == 1, { scope.launch { pager.animateScrollToPage(1) } }, text = { Text("Completed (${completed.size})") })
        }
        // Swiping anywhere below the tabs changes the list. Each list keeps its own place.
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val shown = if (page == 0) active else completed
            if (shown.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.id }, contentType = { "task" }) { task ->
                        TaskRow(task, subtitleJobs.firstOrNull { it.job.source == SubtitleSource.Download(task.id) }, askPermission, { onDownload(DownloadRequest(it)) }, { listenTo(completed, task) }) { deleting = task }
                        HorizontalDivider()
                    }
                }
            } else if (filter != TypeFilter.EVERYTHING) {
                EmptyState(filter.icon, "Nothing here for ${filter.label}", "Tap × beside \"Filter: ${filter.label}\" to see all downloads.")
            } else if (page == 0) {
                EmptyState(R.drawable.ic_download, "No active downloads", "Paste a link in the Link tab, or tap the download button while browsing.")
            } else {
                EmptyState(R.drawable.ic_file, "Nothing downloaded yet", "Finished files are saved in ${Graph.storage.folderLabel(settings)}.")
            }
        }
    }

    deleting?.let { task ->
        val finished = task.status == TaskStatus.COMPLETED
        val finish = { deleteFile: Boolean ->
            haptics.confirm()
            if (deleteFile) task.outputUri?.let(Graph.player::fileGone)
            Graph.downloads.remove(task.id, deleteFile)
            deleting = null
        }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (finished) "Delete this file?" else "Cancel this download?") },
            text = { Text(if (finished) "${task.fileName} will be deleted from the phone." else "The part downloaded so far will be deleted.") },
            confirmButton = { TextButton(onClick = { finish(finished) }) { Text(if (finished) "Delete file" else "Cancel download") } },
            dismissButton = {
                if (finished) TextButton(onClick = { finish(false) }) { Text("Remove from list only") }
                TextButton(onClick = { deleting = null }) { Text("Keep") }
            },
        )
    }
}

private val DownloadTask.isSound get() = mimeType?.startsWith("audio") == true || audioOnly

private fun DownloadTask.playItem(address: String) = PlayItem(
    title,
    listOf(PlayOption("Original", address)),
    positionKey = if (isPrivate) null else "file:$address",
    isAudio = isSound,
    subtitles = playSubtitles(),
    source = SubtitleSource.Download(id),
)

/** Plays [task]. All other audio files of the same list come after it, in the order of the list. */
private fun listenTo(shown: List<DownloadTask>, task: DownloadTask) {
    val songs = shown.filter { it.isSound && it.outputUri != null && !it.toVault }
    Graph.tabs.pauseMedia()
    Graph.player.listen(songs.map { it.playItem(it.outputUri.orEmpty()) }, songs.indexOfFirst { it.id == task.id })
}

/** What goes into the vault must not go on playing under its name. */
private fun hide(task: DownloadTask) {
    task.outputUri?.let(Graph.player::fileGone)
    Graph.vault.hide(task)
}

private val ROW_PICTURE = 44.dp

/** What a row says about its file. The groups are those of the filter in the menu, and apps. */
private enum class FileKind(val label: String, @DrawableRes val icon: Int) {
    VIDEO("Video", R.drawable.ic_movie),
    AUDIO("Audio", R.drawable.ic_music),
    SUBTITLE("Subtitle", R.drawable.ic_subtitles),
    DOCUMENT("Document", R.drawable.ic_document),
    PHOTO("Photo", R.drawable.ic_photo),
    ARCHIVE("Archive", R.drawable.ic_archive),
    APP("App", R.drawable.ic_apps),
    OTHER("File", R.drawable.ic_file);

    companion object {
        fun of(task: DownloadTask): FileKind = when (TypeFilter.of(task)) {
            TypeFilter.VIDEOS -> VIDEO
            TypeFilter.MUSIC -> AUDIO
            TypeFilter.SUBTITLES -> SUBTITLE
            TypeFilter.DOCUMENTS -> DOCUMENT
            TypeFilter.PHOTOS -> PHOTO
            TypeFilter.COMPRESSED -> ARCHIVE
            TypeFilter.EVERYTHING, null -> if (FileCategory.of(task.fileName, task.mimeType) == FileCategory.APKS || task.mimeType == "application/vnd.android.package-archive") APP else OTHER
        }
    }
}

/** The speed of all running downloads together. */
@Composable
private fun SpeedPill(speed: Long) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_download, "Total speed", size = 16.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(formatSpeed(speed), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun TaskRow(task: DownloadTask, subtitleJob: SubtitleProgress?, askPermission: () -> Unit, onAgain: (DownloadTask) -> Unit, onListen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val downloads = Graph.downloads
    val publisher = downloads.publisher
    var menu by remember { mutableStateOf(false) }
    var choosingPin by remember { mutableStateOf(false) }
    var makingSubtitles by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var showsInfo by remember { mutableStateOf(false) }
    val uri = task.outputUri
    val isAudio = task.isSound
    val kind = remember(task.fileName, task.mimeType, task.audioOnly) { FileKind.of(task) }
    val isVideo = task.mimeType?.startsWith("video") == true

    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Graph.tabs.message = "No app on this phone can open this file."
        }
    }

    fun open(address: String, asAudio: Boolean = false) {
        if (!isVideo && !isAudio) {
            launch(publisher.openIntent(address, task.mimeType))
            return
        }
        if (isAudio) return onListen()
        Graph.tabs.pauseMedia()
        Graph.player.open(task.playItem(address), asAudio = asAudio)
    }

    if (makingSubtitles) SubtitleMakerSheet(SubtitleSource.Download(task.id), task.title, task.isPrivate, askPermission) { makingSubtitles = false }
    if (renaming) RenameFileDialog(task) { renaming = false }
    if (showsInfo) FileInfoSheet(task) { showsInfo = false }
    if (choosingPin) {
        PinSetupDialog({ choosingPin = false }) {
            choosingPin = false
            hide(task)
        }
    }

    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = uri != null) { if (uri != null) open(uri) }
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A download on its way to the vault must not show its name or picture here.
        if (task.toVault) {
            FileThumbnail(null, R.drawable.ic_lock, size = ROW_PICTURE)
        } else {
            // A finished video without a picture from its site shows a frame of itself, and a photo shows itself.
            FileThumbnail(task.thumbnail ?: uri.takeIf { isVideo || kind == FileKind.PHOTO }, kind.icon, task.isPrivate, ROW_PICTURE)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (task.toVault) "Private download" else withoutCounts(if (task.status == TaskStatus.COMPLETED) task.fileName else task.title),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (task.status) {
                TaskStatus.RUNNING, TaskStatus.PAUSED -> if (task.totalBytes > 0) {
                    LinearProgressIndicator({ (task.downloadedBytes.toFloat() / task.totalBytes).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                } else if (task.status == TaskStatus.RUNNING) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                TaskStatus.PROCESSING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                // The picture of a video or a song does not tell what kind of file it is.
                if (!task.toVault) AppIcon(kind.icon, kind.label, size = 16.dp, tint = MaterialTheme.colorScheme.primary)
                Text(
                    if (task.status == TaskStatus.COMPLETED && !task.toVault) "${kind.label} • ${statusText(task)}" else statusText(task),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (task.status == TaskStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (subtitleJob != null) {
                Text(subtitleStatus(subtitleJob), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                SubtitleBar(subtitleJob)
            }
            if (task.status == TaskStatus.FAILED && task.canRefreshLink) {
                FilledTonalButton(onClick = { Graph.linkRefresh.asking = task }) { Text("Refresh link") }
            }
        }
        when (task.status) {
            TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.PROCESSING -> AppIconButton(R.drawable.ic_pause, "Pause") { downloads.pause(task.id) }
            TaskStatus.PAUSED -> AppIconButton(R.drawable.ic_play, "Resume") {
                askPermission()
                downloads.resume(task.id)
            }
            TaskStatus.FAILED -> AppIconButton(R.drawable.ic_refresh, "Retry") {
                askPermission()
                downloads.resume(task.id)
            }
            TaskStatus.COMPLETED -> Unit
        }
        val stopped = task.status == TaskStatus.PAUSED || task.status == TaskStatus.FAILED
        if (stopped && task.canRefreshLink) {
            Box {
                AppIconButton(R.drawable.ic_more, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Refresh link") }, {
                        menu = false
                        askPermission()
                        Graph.linkRefresh.asking = task
                    }, leadingIcon = { AppIcon(R.drawable.ic_link, null) })
                    DropdownMenuItem({ Text("Cancel download") }, {
                        menu = false
                        onDelete()
                    }, leadingIcon = { AppIcon(R.drawable.ic_close, null) })
                }
            }
        } else if (task.status != TaskStatus.COMPLETED || uri == null) {
            AppIconButton(R.drawable.ic_close, "Cancel download", onClick = onDelete)
        } else {
            Box {
                AppIconButton(R.drawable.ic_more, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Share") }, {
                        menu = false
                        launch(publisher.shareIntent(uri, task.mimeType))
                    }, leadingIcon = { AppIcon(R.drawable.ic_share, null) })
                    DropdownMenuItem({ Text("Rename") }, {
                        menu = false
                        renaming = true
                    }, leadingIcon = { AppIcon(R.drawable.ic_edit, null) })
                    DropdownMenuItem({ Text("File Info") }, {
                        menu = false
                        showsInfo = true
                    }, leadingIcon = { AppIcon(R.drawable.ic_info, null) })
                    if (isVideo || isAudio) {
                        DropdownMenuItem({ Text("Open in another app") }, {
                            menu = false
                            launch(publisher.openIntent(uri, task.mimeType))
                        }, leadingIcon = { AppIcon(R.drawable.ic_play, null) })
                    }
                    if (isVideo) {
                        DropdownMenuItem({ Text("Play as Audio") }, {
                            menu = false
                            open(uri, asAudio = true)
                        }, leadingIcon = { AppIcon(R.drawable.ic_headphones, null) })
                        DropdownMenuItem({ Text("Generate Subtitles (.srt)") }, {
                            menu = false
                            makingSubtitles = true
                        }, leadingIcon = { AppIcon(R.drawable.ic_subtitles, null) })
                        listOf(128, 192, 320).forEach { kbps ->
                            DropdownMenuItem({ Text("Convert to MP3, $kbps kbps") }, {
                                menu = false
                                downloads.convertToMp3(task, kbps)
                            }, leadingIcon = { AppIcon(R.drawable.ic_music, null) })
                        }
                    }
                    if (task.url.startsWith("http")) {
                        DropdownMenuItem({ Text("Download again") }, {
                            menu = false
                            onAgain(freshCopy(task))
                        }, leadingIcon = { AppIcon(R.drawable.ic_refresh, null) })
                    }
                    DropdownMenuItem({ Text("Move to Private Vault") }, {
                        menu = false
                        if (Graph.vaultLock.isSetUp) hide(task) else choosingPin = true
                    }, leadingIcon = { AppIcon(R.drawable.ic_lock, null) })
                    DropdownMenuItem({ Text("Delete") }, {
                        menu = false
                        onDelete()
                    }, leadingIcon = { AppIcon(R.drawable.ic_delete, null) })
                }
            }
        }
    }
}

/** The same download as if it was just picked. */
private fun freshCopy(task: DownloadTask) = task.copy(
    id = 0, status = TaskStatus.QUEUED, downloadedBytes = 0, speed = 0, etaSeconds = -1, validator = null, outputUri = null, subtitleUri = null, madeSubtitles = null,
    error = null, createdAt = System.currentTimeMillis(), finishedAt = 0,
)

private fun statusText(task: DownloadTask): String = when (task.status) {
    TaskStatus.QUEUED -> task.error ?: "Waiting"
    TaskStatus.RUNNING -> progressText(task.downloadedBytes, task.totalBytes, task.speed)
    TaskStatus.PROCESSING -> "Finishing the file"
    TaskStatus.PAUSED -> "Paused • " + progressText(task.downloadedBytes, task.totalBytes, 0)
    TaskStatus.COMPLETED -> formatBytes(task.totalBytes) + if (task.subtitleUri != null || task.madeSubtitles != null) " • with subtitles" else ""
    TaskStatus.FAILED -> task.error ?: "Failed"
}
