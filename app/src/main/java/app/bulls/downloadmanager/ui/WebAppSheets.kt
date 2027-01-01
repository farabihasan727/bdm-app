package app.bulls.downloadmanager.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.TranslateProxy
import app.bulls.downloadmanager.util.hostOf
import app.bulls.downloadmanager.webapp.SiteLook
import app.bulls.downloadmanager.webapp.WebApp
import app.bulls.downloadmanager.webapp.WebAppActivity
import app.bulls.downloadmanager.webapp.WebApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Makes an app out of the open page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWebAppSheet(tab: BrowserTab, close: () -> Unit) {
    val maker = Graph.webAppMaker
    val look by produceState<SiteLook?>(null, tab) {
        val view = tab.webView
        if (view != null) value = maker.look(view, TranslateProxy.original(tab.url))
    }
    var typed by remember { mutableStateOf<String?>(null) }
    var hasWindow by remember { mutableStateOf(true) }
    val name = typed ?: look?.name.orEmpty()
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            Text("Add to home screen", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                AppTile(look?.icon)
                OutlinedTextField(name, { typed = it.take(40) }, Modifier.weight(1f), label = { Text("Name") }, singleLine = true)
            }
            Options(listOf(true, false), hasWindow, { if (it) "Own window" else "Browser tab" }) { hasWindow = it }
            Text(
                if (hasWindow) "Opens like an app: no browser bars, and its own place in the recent apps. You stay signed in." else "The icon opens a new tab in Bull Browser Beta.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    val found = look ?: return@Button
                    Graph.scope.launch {
                        val old = Graph.settings.flow.first().webApps.firstOrNull { it.url == found.url }
                        addApp(WebApp(old?.id ?: System.currentTimeMillis().toString(36), name.trim(), found.url, found.color, hasWindow, old?.buttonLeft ?: false, old?.buttonHeight ?: 72), found.icon)
                    }
                    close()
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = look != null && name.isNotBlank(),
            ) { Text(if (look == null) "Reading the site" else "Add") }
        }
    }
}

private suspend fun addApp(app: WebApp, icon: Bitmap) {
    Graph.webAppMaker.keepIcon(app.id, icon)
    Graph.settings.setWebApps { WebApps.with(it, app) }
    putOnHomeScreen(app, icon)
}

private suspend fun putOnHomeScreen(app: WebApp, icon: Bitmap) = withContext(Dispatchers.Main) {
    if (!Graph.webAppMaker.putOnHomeScreen(app, icon)) Graph.tabs.message = "This home screen takes no icons from apps. ${app.name} is under \"Web apps\" in the side menu."
}

@Composable
private fun AppTile(icon: Bitmap?) = Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
    // The home screen shows the middle two thirds as well.
    if (icon != null) Image(remember(icon) { icon.asImageBitmap() }, null, Modifier.fillMaxSize().scale(1.5f)) else AppIcon(R.drawable.ic_globe, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Every web app the user has made, also for a home screen that takes no icons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebAppsSheet(apps: List<WebApp>, close: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = close) {
        Text("Web apps", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
        UndoRow()
        if (apps.isEmpty()) Text("Open a website and choose \"Add to home\" in the ⋮ menu. It then opens like an app.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            items(apps, key = { it.id }) { app ->
                val icon by produceState<Bitmap?>(null, app.id) { value = Graph.webAppMaker.iconOf(app.id) }
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(hostOf(app.url).removePrefix("www."), maxLines = 1) },
                    leadingContent = { AppTile(icon) },
                    trailingContent = {
                        Row {
                            AppIconButton(R.drawable.ic_add, "Put ${app.name} on the home screen") { icon?.let { picture -> Graph.scope.launch { putOnHomeScreen(app, picture) } } }
                            AppIconButton(R.drawable.ic_delete, "Remove ${app.name}") {
                                Graph.scope.launch { Graph.settings.setWebApps { all -> all.filter { it.id != app.id } } }
                                Graph.undo.offer("${app.name} removed. Its icon on the home screen stays until you delete it there.") { Graph.settings.setWebApps { WebApps.with(it, app) } }
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        context.startActivity(WebAppActivity.intent(context, app))
                        close()
                    },
                )
            }
        }
    }
}

/** The question at the bottom of the screen is behind a sheet, so the sheet asks as well. */
@Composable
internal fun UndoRow() {
    val offer = Graph.undo.offered ?: return
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(offer.text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            Graph.undo.isOver(offer)
            Graph.scope.launch { offer.undo() }
        }) { Text("Undo") }
    }
}
