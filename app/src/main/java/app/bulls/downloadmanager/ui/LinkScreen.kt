package app.bulls.downloadmanager.ui

import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.extractor.LinkState
import app.bulls.downloadmanager.extractor.LinkTaskBuilder
import app.bulls.downloadmanager.extractor.MediaInfo
import app.bulls.downloadmanager.util.findUrl
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.util.formatDuration
import coil3.compose.AsyncImage

@Composable
fun LinkScreen(onDownload: (DownloadRequest) -> Unit) {
    val links = Graph.links
    val state by links.state.collectAsState()
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    fun fetch(text: String) {
        focus.clearFocus()
        val url = findUrl(text) ?: findUrl("https://${text.trim()}")?.takeIf { text.contains('.') && !text.trim().contains(' ') }
        if (url == null) {
            links.showError("Paste a full link, for example https://youtu.be/...")
            return
        }
        val cookies = if (state.useSignIn) CookieManager.getInstance().getCookie(url) else null
        links.fetch(url, cookies, if (cookies != null) Graph.tabs.current?.let { Graph.tabs.userAgentOf(it) } else null)
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Link Downloader", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = state.url,
                    onValueChange = links::setUrl,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Video, audio or file link") },
                    trailingIcon = if (state.url.isNotEmpty()) {
                        { AppIconButton(R.drawable.ic_close, "Clear") { links.setUrl("") } }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { fetch(state.url) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val copied = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (copied.isBlank()) links.showError("Nothing is copied yet. Copy a link first.") else fetch(copied)
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Paste & Fetch") }
                    FilledTonalButton(onClick = { fetch(state.url) }, enabled = state.url.isNotBlank() && !state.loading) { Text("Fetch") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use my sign-in")
                        Text(
                            "Sends your cookies for that site from the Browser tab. Needed for posts only you can see.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(state.useSignIn, links::setUseSignIn)
                }
                if (state.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Reading the link. The first time takes longer, because yt-dlp updates itself.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = links::stop) { Text("Stop") }
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        items(state.items, key = { it.playlistItem }, contentType = { "video" }) { info -> MediaCard(info, state, onDownload) }
        item { Text("", Modifier.padding(8.dp)) }
    }
}

@Composable
private fun MediaCard(info: MediaInfo, state: LinkState, onDownload: (DownloadRequest) -> Unit) {
    var audio by remember(info) { mutableStateOf(info.videos.isEmpty()) }
    var container by remember(info) { mutableStateOf("mp4") }
    var quality by remember(info) { mutableIntStateOf(info.videos.map { it.quality }.let { all -> all.firstOrNull { it in 1..1080 } ?: all.firstOrNull() ?: 0 }) }
    var audioFormat by remember(info) { mutableStateOf("mp3") }
    var kbps by remember(info) { mutableIntStateOf(192) }

    var toVault by remember(info) { mutableStateOf(false) }
    val tasks = LinkTaskBuilder(info, state.cookies, state.userAgent, state.isPrivate)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            info.thumbnail?.let {
                AsyncImage(it, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
            }
            Text(info.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(info.site.ifEmpty { null }, info.uploader, formatDuration(info.durationSeconds).ifEmpty { null })
            if (detail.isNotEmpty()) {
                Text(detail.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (info.videos.isNotEmpty() && info.hasAudio) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!audio, { audio = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Video") }
                    SegmentedButton(audio, { audio = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Audio only") }
                }
            }
            VaultCheckbox(toVault) { toVault = it }
            if (!audio) {
                Choices("Quality", info.videos.map { it.quality }.distinct(), quality, { if (it > 0) "${it}p" else "Best" }) { quality = it }
                val options = info.videos.filter { it.quality == quality }
                Choices("Format", options.map { it.container }, container, { it.uppercase() }) { container = it }
                val chosen = options.firstOrNull { it.container == container } ?: options.firstOrNull()
                Button(
                    onClick = { chosen?.let { onDownload(DownloadRequest(tasks.video(it).copy(toVault = toVault), listedSubtitles(info))) } },
                    enabled = chosen != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val size = chosen?.bytes?.takeIf { it > 0 }?.let { ", about ${formatBytes(it)}" }.orEmpty()
                    Text("Download ${chosen?.label.orEmpty()} ${chosen?.container?.uppercase().orEmpty()}$size")
                }
            } else {
                Choices("Format", listOf("mp3", "m4a"), audioFormat, { it.uppercase() }) { audioFormat = it }
                Choices("Bitrate", listOf(128, 192, 320), kbps, { "$it kbps" }) { kbps = it }
                Button(
                    onClick = { onDownload(DownloadRequest(tasks.audio(audioFormat, kbps).copy(toVault = toVault))) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Download ${audioFormat.uppercase()} $kbps kbps") }
            }
        }
    }
}

@Composable
private fun <T> Choices(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option -> FilterChip(option == selected, { onSelect(option) }, { Text(label(option)) }) }
        }
    }
}
