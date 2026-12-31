package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.net.DoHConfig
import app.bulls.downloadmanager.net.DoHProvider
import app.bulls.downloadmanager.net.DoHResolver
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where to look up site names. Nothing changes before "Save". */
@Composable
fun SecureDnsSheet(current: DoHConfig, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(current) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val badAddress = chosen.provider == DoHProvider.CUSTOM && DoHConfig.checkedUrl(chosen.customUrl) == null

    fun change(value: DoHConfig) {
        chosen = value
        result = null
    }

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text("Secure DNS (DoH)", style = MaterialTheme.typography.titleLarge)
            Text(
                "Opens sites that are blocked only by the phone company's DNS. It is not a VPN: it does not hide which servers you connect to.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DoHProvider.entries.forEach { provider ->
                val label = if (provider == DoHProvider.CLOUDFLARE) "${provider.label}, recommended" else provider.label
                Choice(label, provider == chosen.provider) { change(chosen.copy(provider = provider)) }
            }
            if (chosen.provider == DoHProvider.CUSTOM) {
                OutlinedTextField(
                    value = chosen.customUrl,
                    onValueChange = { change(chosen.copy(customUrl = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("https://.../dns-query") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (badAddress && chosen.customUrl.isNotBlank()) Text("Enter a full address that starts with https://", color = MaterialTheme.colorScheme.error)
            }
            if (chosen.provider != DoHProvider.OFF) {
                Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Stronger mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Try it when a site still does not open. It also splits the site's name in the first packet. A few sites may not work with it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(chosen.stronger, { change(chosen.copy(stronger = it)) })
                }
                if (!Graph.secureDns.worksInBrowser) Warning("Update Android System WebView in the Play Store. Until then this works for downloads only.")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(enabled = !testing && !badAddress, onClick = {
                        val tested = chosen
                        scope.launch {
                            testing = true
                            val answer = try {
                                "Connected • ${withContext(Dispatchers.IO) { DoHResolver.measure(tested) }} ms"
                            } catch (_: IOException) {
                                "No answer. Try another provider."
                            } finally {
                                testing = false
                            }
                            if (tested == chosen) result = answer
                        }
                    }) { Text(if (testing) "Testing" else "Test connection") }
                    result?.let { Text(it, Modifier.weight(1f)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().imePadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = close, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(
                onClick = {
                    Graph.scope.launch { Graph.settings.setDoh(chosen.copy(customUrl = chosen.customUrl.trim())) }
                    Graph.tabs.message = "Reload open pages to use the change"
                    close()
                },
                enabled = !badAddress,
                modifier = Modifier.weight(1f),
            ) { Text("Save") }
        }
    }
}
