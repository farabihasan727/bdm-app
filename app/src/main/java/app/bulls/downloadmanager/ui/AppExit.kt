package app.bulls.downloadmanager.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Closes the app: sound stops, incognito tabs are deleted, normal tabs are there again next time. */
fun leaveApp(activity: Activity?) {
    Graph.player.close()
    Graph.tabs.beforeExit()
    activity?.finishAffinity()
}

/** Asked only while something is being downloaded or waits for its turn. */
@Composable
fun ExitDialog(count: Int, close: () -> Unit) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    // While pausing, the number falls to zero.
    val unfinished = remember { count }
    var pausing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!pausing) close() },
        title = { Text("Active downloads are in progress") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (unfinished == 1) "1 download is not finished." else "$unfinished downloads are not finished.")
                if (pausing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        pausing = true
                        scope.launch {
                            Graph.downloads.pauseAll()
                            // The parts are written to the end first. After that the download service stops by itself.
                            withTimeoutOrNull(8_000) {
                                Graph.downloads.active.first { it.isEmpty() }
                                while (!Graph.downloads.isIdle) delay(50)
                            }
                            close()
                            leaveApp(activity)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !pausing,
                ) { Text(if (pausing) "Pausing" else "Pause & Exit") }
                FilledTonalButton(
                    onClick = {
                        close()
                        activity?.moveTaskToBack(true)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !pausing,
                ) { Text("Keep in Background") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = close, enabled = !pausing) { Text("Cancel") } },
    )
}
