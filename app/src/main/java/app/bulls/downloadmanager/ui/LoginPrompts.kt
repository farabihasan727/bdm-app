package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.passwords.LoginAssistant
import app.bulls.downloadmanager.passwords.SavedLogin
import kotlinx.coroutines.delay

/** What the password manager offers on this page. It lies at the bottom and never blocks the page. */
@Composable
fun LoginPrompts(tab: BrowserTab) {
    val logins = Graph.logins
    val save = logins.saveOffer?.takeIf { it.tabId == tab.id }
    val fill = logins.fillOffer?.takeIf { it.tabId == tab.id }
    if (save != null) SaveBanner(save) else if (fill != null) FillBar(fill)
}

@Composable
private fun SaveBanner(offer: LoginAssistant.SaveOffer) {
    val logins = Graph.logins
    LaunchedEffect(offer) {
        delay(60_000)
        logins.dismiss(offer)
    }
    Surface(
        Modifier.fillMaxWidth().padding(8.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(R.drawable.ic_key, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("${if (offer.isUpdate) "Update" else "Save"} password for ${offer.site}?", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(offer.username, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                // A saved password that changed is no reason to stop asking on this site.
                if (!offer.isUpdate) TextButton(onClick = { logins.start { logins.never(offer) } }) { Text("Never") }
                TextButton(onClick = { logins.dismiss(offer) }) { Text("Not now") }
                Button(onClick = { logins.start { logins.accept(offer)?.let { Graph.tabs.message = it } } }) {
                    Text(if (offer.isUpdate) "Update password" else "Save")
                }
            }
        }
    }
}

@Composable
private fun FillBar(offer: LoginAssistant.FillOffer) {
    val logins = Graph.logins
    var choosing by remember(offer) { mutableStateOf(false) }
    val use: (SavedLogin) -> Unit = { login ->
        choosing = false
        logins.start { logins.fill(offer, login)?.let { Graph.tabs.message = it } }
    }
    Surface(
        Modifier.fillMaxWidth().padding(8.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_key, null, size = 20.dp, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { if (offer.logins.size == 1) use(offer.logins[0]) else choosing = true }) {
                    Text("Fill saved login for ${offer.site}", color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(choosing, { choosing = false }) {
                    offer.logins.forEach { login -> DropdownMenuItem({ Text(login.username) }, { use(login) }, leadingIcon = { AppIcon(R.drawable.ic_key, null) }) }
                }
            }
            AppIconButton(R.drawable.ic_close, "Do not fill") { logins.dismiss(offer) }
        }
    }
}
