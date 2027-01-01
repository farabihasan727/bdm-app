package app.bulls.downloadmanager.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.NotificationChoice
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.download.DownloadNotifications
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Where downloads go, how many run together, and into how many parts each one is split. */
@Composable
fun DownloadOptions(settings: AppSettings) {
    val store = Graph.settings
    val pickFolder = rememberFolderPicker()
    val path = remember(settings.saveFolder) { Graph.storage.fullPath(settings) }
    var showsPath by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change", role = Role.Button, onClick = pickFolder).padding(start = 28.dp, end = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        AppIcon(R.drawable.ic_folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text("Download Location", style = MaterialTheme.typography.labelLarge)
            Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        AppIconButton(R.drawable.ic_eye, "Show the whole path") { showsPath = true }
    }
    // Graph.scope: the choice is saved even when the menu closes in the same moment.
    CountSlider("Number of downloads", settings.parallelDownloads, SettingsStore.MAX_PARALLEL) { Graph.scope.launch { store.setParallelDownloads(it) } }
    CountSlider("Number of parts", settings.threads, SettingsStore.MAX_PARTS) { Graph.scope.launch { store.setThreads(it) } }

    if (showsPath) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { showsPath = false },
            title = { Text("Download Location") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(path)
                    if (settings.sortByType) Text("Files are sorted into folders in there: Videos, Music, Documents and so on.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showsPath = false
                    openFolder(context, settings)
                }) { Text("Open folder") }
            },
            dismissButton = { TextButton(onClick = { showsPath = false }) { Text("Close") } },
        )
    }
}

private fun openFolder(context: Context, settings: AppSettings) {
    try {
        context.startActivity(Graph.storage.openFolderIntent(settings))
    } catch (_: ActivityNotFoundException) {
        Graph.tabs.message = "This phone has no file manager that can open a folder directly."
    } catch (_: SecurityException) {
        Graph.tabs.message = "The file manager did not allow it."
    }
}

@Composable
private fun CountSlider(title: String, value: Int, max: Int, onChange: (Int) -> Unit) {
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(top = 8.dp)) {
        Text("$title: ${position.roundToInt()}", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onChange(position.roundToInt()) },
            valueRange = 1f..max.toFloat(),
            steps = max - 2,
        )
    }
}

/** The four switches. The lower three belong to the first one. */
@Composable
fun NotificationOptions(choice: NotificationChoice) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val save: (NotificationChoice) -> Unit = { Graph.scope.launch { Graph.settings.setNotifications(it) } }

    // Android has the last word. It can change while the user is in the phone's settings, so it is read again after that.
    var isAllowed by remember { mutableStateOf(DownloadNotifications.mayPost(context)) }
    val inFront = LocalWindowInfo.current.isWindowFocused
    var silence by remember { mutableStateOf<DownloadNotifications.Silence?>(null) }
    LaunchedEffect(inFront, choice) {
        if (!inFront) return@LaunchedEffect
        isAllowed = DownloadNotifications.mayPost(context)
        silence = DownloadNotifications.whySilent(context, choice)
    }

    var couldExplain by remember { mutableStateOf(false) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        isAllowed = granted && DownloadNotifications.mayPost(context)
        when {
            isAllowed -> Unit
            // Android did not show its question any more, because it was refused twice before.
            !couldExplain && !mayAskAgain(activity) -> openNotificationSettings(context)
            else -> Graph.tabs.message = "Notifications stay off until you allow them."
        }
    }

    val isOn = choice.isOn && isAllowed
    SwitchRow("Notifications", isOn) { wanted ->
        save(choice.copy(isOn = wanted))
        if (wanted && !isAllowed) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                couldExplain = mayAskAgain(activity)
                question.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openNotificationSettings(context)
            }
        }
    }
    SwitchRow("Play sound", choice.sound, isOn) { save(choice.copy(sound = it)) }
    if (isOn && choice.sound) silence?.let { SilenceNote(it) { openChannelSettings(context, choice) } }
    SwitchRow("Vibrate", choice.vibrate, isOn) { save(choice.copy(vibrate = it)) }
    SwitchRow("Show notification window", choice.window, isOn) { save(choice.copy(window = it)) }
}

/** Says what on the phone keeps the sound away. The app cannot change any of it by itself. */
@Composable
private fun SilenceNote(silence: DownloadNotifications.Silence, onOpen: () -> Unit) {
    val text = when (silence) {
        DownloadNotifications.Silence.BLOCKED -> "Your phone has switched off the sound of BDM. Tap here and allow it."
        DownloadNotifications.Silence.PHONE -> "No sound now: the phone is on silent or vibrate, or its notification volume is at zero."
        DownloadNotifications.Silence.DO_NOT_DISTURB -> "No sound now: \"Do not disturb\" is on."
    }
    Text(
        text,
        Modifier.fillMaxWidth().clickable(enabled = silence == DownloadNotifications.Silence.BLOCKED, onClick = onOpen).padding(start = 28.dp, end = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

private fun openChannelSettings(context: Context, choice: NotificationChoice) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, DownloadNotifications.channelId(DownloadNotifications.Kind.DONE, choice)),
        )
    } catch (_: ActivityNotFoundException) {
        openNotificationSettings(context)
    }
}

private fun mayAskAgain(activity: Activity?): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true

private fun openNotificationSettings(context: Context) {
    Graph.tabs.message = "Allow notifications for BDM here"
    try {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Graph.device.appSettings())
    }
}

@Composable
private fun SwitchRow(title: String, isOn: Boolean, isEnabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(isOn, enabled = isEnabled, role = Role.Switch, onValueChange = onChange)
            .padding(start = 28.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 38% is how Material shows what cannot be used now.
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isEnabled) 1f else 0.38f))
        Switch(isOn, onCheckedChange = null, enabled = isEnabled)
    }
}
