package app.bulls.downloadmanager.ui

import android.content.ClipboardManager
import android.webkit.CookieManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.ProbeResult
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.util.findUrl
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.util.hostOf

/** yt-dlp reads its links again at every try, so only these two kinds can go stale. */
val DownloadTask.canRefreshLink: Boolean get() = engine == EngineKind.HTTP || engine == EngineKind.HLS

/** Everything the link refresh wants to ask. [onBrowser] shows the Browser tab. */
@Composable
fun RefreshLinkDialogs(onBrowser: () -> Unit) {
    val refresh = Graph.linkRefresh
    val restart = refresh.restart
    val asking = refresh.asking
    if (restart != null) {
        AlertDialog(
            onDismissRequest = { refresh.restart = null },
            title = { Text("Start again from 0%?") },
            text = {
                Text("${restart.reason} The ${formatBytes(restart.task.downloadedBytes)} already here cannot be used. Continuing with them would damage the file.")
            },
            confirmButton = { TextButton(onClick = { refresh.restartFromZero() }) { Text("Restart from 0%") } },
            dismissButton = { TextButton(onClick = { refresh.restart = null }) { Text("Cancel") } },
        )
    } else if (asking != null) {
        AskForLink(asking, onBrowser)
    }
}

@Composable
private fun AskForLink(task: DownloadTask, onBrowser: () -> Unit) {
    val refresh = Graph.linkRefresh
    val context = LocalContext.current
    var text by remember(task) { mutableStateOf("") }
    val page = task.pageUrl ?: task.sourcePage
    AlertDialog(
        onDismissRequest = refresh::close,
        title = { Text("Refresh link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Give this download a new link. The part that is already here is kept when it is the same file.")
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text("New download link") }, maxLines = 3,
                    trailingIcon = {
                        AppIconButton(R.drawable.ic_paste, "Paste") {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { text = it.toString() }
                        }
                    },
                )
                if (page != null) {
                    FilledTonalButton(onClick = {
                        refresh.waitFor(task)
                        onBrowser()
                        Graph.tabs.newTab(page, task.isPrivate)
                    }, Modifier.fillMaxWidth()) { Text("Open source page in Browser") }
                }
                if (refresh.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                refresh.refusal?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val url = findUrl(text)
                    if (url == null) refresh.refusal = "Paste a full link that starts with http." else refresh.submit(task, withLink(task, url))
                },
                enabled = text.isNotBlank() && !refresh.checking,
            ) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = refresh::close) { Text("Cancel") } },
    )
}

/** Cookies belong to one site and are never sent to another. */
private fun withLink(task: DownloadTask, url: String): DownloadTask {
    val cookies = when {
        hostOf(url) == hostOf(task.url) -> task.cookies
        task.isPrivate -> null
        else -> CookieManager.getInstance().getCookie(url)
    }
    return task.copy(url = url, cookies = cookies)
}

/** Shown over the page while a download waits for its new link. A file with exactly the same size is taken by itself. */
@Composable
fun RefreshBanner(tab: BrowserTab, modifier: Modifier = Modifier) {
    val refresh = Graph.linkRefresh
    val task = refresh.waiting ?: return
    val media = tab.media.toList()
    LaunchedEffect(media, task) {
        if (task.engine != EngineKind.HTTP || task.totalBytes <= 0) return@LaunchedEffect
        val same = media.firstOrNull { (it.result as? ProbeResult.File)?.bytes == task.totalBytes && it.url != task.url } ?: return@LaunchedEffect
        refresh.submit(task, Graph.tabs.mediaTask(tab, same, same.url, EngineKind.HTTP, 0, null))
    }
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val text = when {
                refresh.checking -> "Checking the new link"
                refresh.refusal != null -> refresh.refusal.orEmpty()
                else -> "Play the video or tap its download link. The new link goes to \"${task.title}\"."
            }
            Text(
                text, Modifier.weight(1f).padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            AppIconButton(R.drawable.ic_close, "Stop waiting for a link", onClick = refresh::close)
        }
    }
}
