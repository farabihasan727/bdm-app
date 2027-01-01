package app.bulls.downloadmanager.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.update.UpdateState
import app.bulls.downloadmanager.util.formatBytes
import kotlinx.coroutines.launch

/** Everything about a new version of the app: what is new, the download, and the step to Android's own installer. */
@Composable
fun UpdateDialog(close: () -> Unit) {
    val updater = Graph.updater
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val install = {
        val installer = updater.installer(context)
        if (installer != null) {
            try {
                context.startActivity(installer)
            } catch (_: ActivityNotFoundException) {
                Graph.tabs.message = "This phone has no installer for apps."
            }
        }
    }
    val state = updater.state
    // Someone who watched the download wants to go on. Afterwards only the button opens the installer.
    var watched by remember { mutableStateOf(false) }
    LaunchedEffect(state is UpdateState.Downloading, state is UpdateState.Ready) {
        if (state is UpdateState.Downloading) watched = true
        if (state is UpdateState.Ready && watched) {
            watched = false
            // Android closes the app when it is given the permission to install. The window then comes back once more.
            Graph.scope.launch { Graph.settings.setToldUpdate(0) }
            install()
        }
    }
    val later = {
        updater.found?.let { update -> Graph.scope.launch { Graph.settings.setToldUpdate(update.code) } }
        close()
    }

    AlertDialog(
        // A tap beside the window must not end a download.
        onDismissRequest = { if (state !is UpdateState.Downloading) later() },
        title = {
            Text(
                when (state) {
                    is UpdateState.Unknown, is UpdateState.Checking -> "Looking for a new version"
                    is UpdateState.Newest -> "You have the newest version"
                    is UpdateState.Available -> "Version ${state.update.version} is here"
                    is UpdateState.Downloading -> "Downloading version ${state.update.version}"
                    is UpdateState.Ready -> "Version ${state.update.version} is ready to install"
                    is UpdateState.Failed -> "The update did not work"
                },
            )
        },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    is UpdateState.Unknown, is UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is UpdateState.Newest -> Text("Version ${BuildConfig.VERSION_NAME}")
                    is UpdateState.Available -> {
                        val update = state.update
                        update.news.forEach { news ->
                            Text(if (update.news.size > 1) "New in version ${news.version}" else "What's new", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            news.points.forEach { Text("• $it") }
                        }
                        Text(
                            if (update.known.isEmpty()) "Download: ${formatBytes(update.file.bytes)}. Your downloads, vault, passwords and settings stay."
                            else "Download: only ${formatBytes(update.download)}. The other ${formatBytes(update.file.bytes - update.download)} are on your phone already. Your downloads, vault, passwords and settings stay.",
                        )
                    }
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("${state.percent}% of ${formatBytes(state.update.download)}. Keep the app open.")
                    }
                    is UpdateState.Ready -> Text("Android asks before it installs. The first time it also asks you to allow Bull Browser Beta as a source of apps. Bull Browser Beta closes during the installation, and downloads continue when you open it again.")
                    is UpdateState.Failed -> Text(state.message)
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Available -> TextButton(onClick = updater::download) { Text("Update") }
                is UpdateState.Downloading -> TextButton(onClick = updater::cancel) { Text("Cancel") }
                is UpdateState.Ready -> TextButton(onClick = install) { Text("Install") }
                is UpdateState.Failed -> TextButton(onClick = {
                    if (state.update != null) updater.download() else scope.launch { updater.check(quiet = false) }
                }) { Text("Try again") }
                else -> TextButton(onClick = close) { Text("Close") }
            }
        },
        dismissButton = {
            if (state is UpdateState.Available || state is UpdateState.Ready || state is UpdateState.Failed) TextButton(onClick = later) { Text("Later") }
        },
    )
}
