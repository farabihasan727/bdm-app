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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.NotificationChoice
import app.bulls.downloadmanager.download.DownloadNotifications
import kotlinx.coroutines.launch

fun openFolder(context: Context, settings: AppSettings) {
    try {
        context.startActivity(Graph.storage.openFolderIntent(settings))
    } catch (_: ActivityNotFoundException) {
        Graph.tabs.message = "This phone has no file manager that can open a folder directly."
    } catch (_: SecurityException) {
        Graph.tabs.message = "The file manager did not allow it."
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
    LaunchedEffect(inFront) { if (inFront) isAllowed = DownloadNotifications.mayPost(context) }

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
    SwitchSetting("Notifications", "About running and finished downloads.", isOn) { wanted ->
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
    SwitchSetting("Play sound", "When a download is finished.", choice.sound, isOn) { save(choice.copy(sound = it)) }
    SwitchSetting("Vibrate", "A short one, also when the phone is silent.", choice.vibrate, isOn) { save(choice.copy(vibrate = it)) }
    SwitchSetting("Show notification window", "Comes in at the top of the screen for a moment.", choice.window, isOn) { save(choice.copy(window = it)) }
}

private fun mayAskAgain(activity: Activity?): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true

private fun openNotificationSettings(context: Context) {
    Graph.tabs.message = "Allow notifications for Bull Browser Beta here"
    try {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Graph.device.appSettings())
    }
}
