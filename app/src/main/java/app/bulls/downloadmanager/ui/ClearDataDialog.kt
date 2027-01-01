package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.browser.BrowsingData
import kotlinx.coroutines.launch

/** Asks what to delete. Everything is checked at first. */
@Composable
fun ClearDataDialog(close: () -> Unit) {
    val haptics = rememberHaptics()
    var chosen by remember { mutableStateOf(BrowsingData.entries.toSet()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Clear browsing data") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                BrowsingData.entries.forEach { data ->
                    val isChosen = data in chosen
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(isChosen, role = Role.Checkbox) { chosen = if (it) chosen + data else chosen - data }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(isChosen, onCheckedChange = null)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(data.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(data.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text(
                    "Downloads, Private Vault, saved passwords, bookmarks and settings stay as they are.",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    haptics.confirm()
                    close()
                    Graph.scope.launch { Graph.tabs.clearData(chosen) }
                },
                enabled = chosen.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text("Clear data") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
