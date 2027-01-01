package app.bulls.downloadmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.PageSearch
import app.bulls.downloadmanager.browser.TranslateProxy
import app.bulls.downloadmanager.data.Bookmark
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.util.Room
import kotlinx.coroutines.launch

internal class Tool(val label: String, val icon: Int, val isOn: Boolean = false, val badge: Int = 0, val use: () -> Unit)

/** What can be done with the open page, as buttons with their names. Everything else is in the side menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuPanel(tab: BrowserTab, hasPageTools: Boolean, activeDownloads: Int, hasSideMenu: Boolean, onAct: (GestureAction) -> Unit, onMedia: () -> Unit, onAddApp: () -> Unit, onPageTools: () -> Unit, onSettings: () -> Unit, onDrawer: () -> Unit, close: () -> Unit) {
    val tabs = Graph.tabs
    val dao = Graph.database.browser()
    val bookmarks by remember { dao.bookmarks() }.collectAsState(initial = emptyList())
    val saving by Graph.saving.state.collectAsState()
    val isSaved = bookmarks.any { it.url == tab.url }
    val page = if (tab.url.isEmpty()) emptyList() else buildList {
        if (tab.media.isNotEmpty() || tab.pageSearch is PageSearch.Found) add(Tool("Download from page", R.drawable.ic_download, use = onMedia))
        add(Tool(if (isSaved) "Bookmarked" else "Bookmark", if (isSaved) R.drawable.ic_star_filled else R.drawable.ic_star, isSaved) {
            val mark = Bookmark(url = tab.url, title = tab.title.ifEmpty { tab.url })
            val saved = bookmarks.firstOrNull { it.url == tab.url }
            Graph.scope.launch { if (saved != null) dao.removeBookmark(mark.url) else dao.addBookmark(mark) }
            if (saved != null) Graph.undo.offer("Bookmark removed") { dao.addBookmark(saved) } else Graph.undo.offer("Bookmark saved") { dao.removeBookmark(mark.url) }
        })
        if (saving.data?.noPictures == true && !tab.wantsPictures) add(Tool("Show pictures", R.drawable.ic_photo) { tabs.showPictures(tab) })
        add(Tool("Share", R.drawable.ic_share) { onAct(GestureAction.SHARE) })
        add(Tool("Find in page", R.drawable.ic_search) { onAct(GestureAction.FIND) })
        if (!tab.incognito) add(Tool("Screenshot", R.drawable.ic_screenshot) { onAct(GestureAction.SCREENSHOT) })
        add(Tool("Reload", R.drawable.ic_refresh) { onAct(GestureAction.RELOAD) })
        if (!tab.incognito && tab.webView != null && tab.problem == null) add(Tool("Add to home", R.drawable.ic_web_app, use = onAddApp))
        add(Tool("Reading mode", R.drawable.ic_book, tab.reader != null) { onAct(GestureAction.READER) })
        val isTranslated = TranslateProxy.isTranslated(tab.url)
        add(Tool(if (isTranslated) "Show original" else "To Bangla", R.drawable.ic_translate, isTranslated) { if (isTranslated) tabs.showOriginal(tab) else tabs.translatePage(tab) })
        add(Tool("Immersive", R.drawable.ic_fullscreen) { onAct(GestureAction.IMMERSIVE) })
        add(Tool("Desktop site", R.drawable.ic_desktop, tab.desktopMode) { tabs.setDesktopMode(tab, !tab.desktopMode) })
        if (hasPageTools) add(Tool("Page tools", R.drawable.ic_code, use = onPageTools))
        add(Tool("This site", R.drawable.ic_tune, !Graph.sites.of(tab.incognito).isUsual(tab.pageHost)) { onAct(GestureAction.SITE) })
    }
    val browser = buildList {
        add(if (tab.incognito) Tool("Exit incognito", R.drawable.ic_exit) { tabs.exitIncognito() } else Tool("Incognito tab", R.drawable.ic_incognito) { onAct(GestureAction.INCOGNITO) })
        add(Tool("Downloads", R.drawable.ic_download, badge = activeDownloads) { onAct(GestureAction.DOWNLOADS) })
        add(Tool("Settings", R.drawable.ic_settings, use = onSettings))
        // The side menu only if the bar has no button for it.
        add(if (hasSideMenu) Tool("Bookmarks", R.drawable.ic_star) { onAct(GestureAction.BOOKMARKS) } else Tool("Side menu", R.drawable.ic_menu, use = onDrawer))
    }

    DockTheme(tab.incognito) {
        ModalBottomSheet(
            onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
                if (page.isNotEmpty()) {
                    Text(tab.title.ifBlank { tab.pageHost }, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Tools(page, page + browser, close)
                    HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
                Tools(browser, page + browser, close)
            }
        }
    }
}

@Composable
internal fun Tools(tools: List<Tool>, close: () -> Unit) = Tools(tools, tools, close)

/** Rows of round buttons. [all] are the tools of the whole sheet, so that its groups stand in the same columns. */
@Composable
private fun Tools(tools: List<Tool>, all: List<Tool>, close: () -> Unit) = BoxWithConstraints {
    val widest = widestOf(all.flatMap { it.label.split(' ') }, MaterialTheme.typography.labelMedium) + with(LocalDensity.current) { 4.dp.roundToPx() }
    val columns = Room.columns(constraints.maxWidth, widest, most = 4)
    Column { tools.chunked(columns).forEach { ToolRow(it, columns, close) } }
}

@Composable
private fun ToolRow(row: List<Tool>, columns: Int, close: () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        row.forEach { tool ->
            val colors = MaterialTheme.colorScheme
            val touch = remember { MutableInteractionSource() }
            Column(
                Modifier.weight(1f).clickable(touch, indication = null, role = Role.Button) {
                    close()
                    tool.use()
                }.semantics { if (tool.isOn) stateDescription = "On" }.padding(vertical = 8.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BadgedBox({ if (tool.badge > 0) Badge { Text("${tool.badge}") } }) {
                    val style = LocalGlass.current
                    val color = if (tool.isOn) colors.primary else colors.surfaceContainerHigh
                    Box(
                        Modifier.givesWay(touch).size(58.dp, 46.dp).then(if (style != null) Modifier.glassPane(barShape(), GlassStyle(style.glass.copy(clear = 0), style.base), color) else Modifier.background(color, barShape())),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(tool.icon, null, size = 22.dp, tint = if (tool.isOn) colors.onPrimary else colors.onSurface) }
                }
                Text(tool.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}
