package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab

/** Everything that counts only for the site in [tab]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteSheet(tab: BrowserTab, hasAdBlocker: Boolean, close: () -> Unit) {
    val tabs = LocalTabs.current
    val host = tab.pageHost
    val rules = Graph.sites.of(tab.incognito)
    val isCompatible = rules.isCompatible(host)

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(host.removePrefix("www."), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!rules.isUsual(host)) TextButton(onClick = { tabs.changeSite(tab) { all, site -> all.without(site) } }) { Text("Reset") }
            }
            SwitchSetting(
                "Compatibility mode",
                "For a site that looks broken or does not work. Bull Browser then blocks nothing and changes nothing here.",
                isCompatible,
            ) { isOn -> tabs.changeSite(tab) { all, site -> all.withCompatible(site, isOn) } }
            SwitchSetting(
                "Block ads",
                when {
                    !hasAdBlocker -> "The ad blocker is off in the settings."
                    isCompatible -> "Rests in compatibility mode."
                    tab.blockedAds > 0 -> "${tab.blockedAds} blocked on this page."
                    else -> "Ads and trackers on this site."
                },
                hasAdBlocker && rules.blocksAds(host),
                isEnabled = hasAdBlocker && !isCompatible,
            ) { isOn -> tabs.changeSite(tab) { all, site -> all.withAds(site, areBlocked = isOn) } }
            SwitchSetting(
                "Always allow copy and paste",
                if (isCompatible) "Rests in compatibility mode." else "For a site that stops you from selecting, copying or pasting text.",
                rules.freesCopy(host),
                isEnabled = !isCompatible,
            ) { isOn -> tabs.changeSite(tab) { all, site -> all.withCopy(site, isFree = isOn) } }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    close()
                    tabs.editPage(tab)
                }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(R.drawable.ic_edit, null)
                Column(Modifier.weight(1f)) {
                    Text("Edit the text of this page", style = MaterialTheme.typography.titleMedium)
                    Note("Only you see the changes. They are gone when the page loads again.")
                }
            }
            if (tab.incognito) Note("This is an incognito tab. Your choices here are forgotten when the last one closes.")
        }
    }
}

/** Stands in the place of the address bar while the user changes the text of a page. */
@Composable
fun EditBar(tab: BrowserTab) {
    val tabs = LocalTabs.current
    BackHandler { tabs.endEdit(tab) }
    Row(Modifier.fillMaxWidth().height(ONE_ROW).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Tap the text to change it", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SlimIconButton(R.drawable.ic_undo, "Undo") { tabs.undoEdit(tab) }
        SlimIconButton(R.drawable.ic_redo, "Redo") { tabs.redoEdit(tab) }
        TextButton(onClick = { tabs.endEdit(tab) }) { Text("Done") }
    }
}
