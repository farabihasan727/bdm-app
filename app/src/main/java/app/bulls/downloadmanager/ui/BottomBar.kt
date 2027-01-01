package app.bulls.downloadmanager.ui

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.TranslateProxy
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.Bookmark
import kotlinx.coroutines.launch

/** What the menu opens over the current screen. */
enum class MenuPanel { NONE, BOOKMARKS, HISTORY, CLEAR }

/** The menu in the bottom bar and what its entries do. */
class MenuActions(
    val isOpen: Boolean,
    val show: (Boolean) -> Unit,
    val openSection: (Section) -> Unit,
    val openPanel: (MenuPanel) -> Unit,
)

/** [BOTTOM_BAR] high, plus only the space that the phone's own navigation needs. */
@Composable
fun BottomBar(
    section: Section,
    settings: AppSettings,
    activeDownloads: Int,
    menu: MenuActions,
    onHome: () -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(BOTTOM_BAR).selectableGroup()) {
            val place = Modifier.weight(1f).fillMaxHeight()
            BarItem("Home", R.drawable.ic_home, section == Section.BROWSER, place.selectable(section == Section.BROWSER, role = Role.Tab, onClick = onHome))
            // A button and not a place to be, so it is never marked as open. It has a quiet shape of its own instead.
            BarItem("New tab", R.drawable.ic_add, false, place.clickable(role = Role.Button, onClick = onNewTab), MaterialTheme.colorScheme.surfaceContainerHighest)
            BarItem("Link", R.drawable.ic_link, section == Section.LINK, place.selectable(section == Section.LINK, role = Role.Tab) { menu.openSection(Section.LINK) })
            Box(place) {
                BarItem(
                    "Menu",
                    R.drawable.ic_more,
                    false,
                    Modifier.fillMaxWidth().fillMaxHeight()
                        .clickable(onClickLabel = if (activeDownloads > 0) "Open the menu. Downloads are running" else "Open the menu", role = Role.Button) { menu.show(true) },
                    hasDot = activeDownloads > 0,
                )
                if (menu.isOpen) MenuAboveBar({ menu.show(false) }) { MenuEntries(section, settings, activeDownloads, menu) }
            }
        }
    }
}

/**
 * The menu always stands directly on the bar and grows upwards. When there is more in it than fits between the bar and the
 * clock, for example with the phone on its side, it scrolls. Material's own menu would leave a gap here: it keeps its
 * distance to the edge of the screen, and does not count the clock.
 */
@Composable
private fun MenuAboveBar(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val edges = WindowInsets.safeDrawing
    val room = with(density) { (LocalWindowInfo.current.containerSize.height - edges.getTop(this) - edges.getBottom(this)).toDp() } - BOTTOM_BAR - MENU_GAP * 2
    val place = remember(density) { AboveAnchor(with(density) { MENU_GAP.roundToPx() }) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(Motion.SHORT, easing = Motion.arrive)) }
    Popup(place, close, PopupProperties(focusable = true)) {
        Surface(
            Modifier.graphicsLayer {
                alpha = shown.value
                scaleX = 0.9f + 0.1f * shown.value
                scaleY = scaleX
                transformOrigin = TransformOrigin(1f, 1f)
            },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.heightIn(max = room).width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = 4.dp), content = content)
        }
    }
}

private val MENU_GAP = 6.dp

/** Ends [gap] above its button, at the right edge of the screen. */
private class AboveAnchor(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset(
        (anchorBounds.right - gap - popupContentSize.width).coerceAtLeast(0),
        (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0),
    )
}

@Composable
private fun BarItem(label: String, @DrawableRes icon: Int, isSelected: Boolean, modifier: Modifier, shape: Color = Color.Transparent, hasDot: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val color = if (isSelected) scheme.primary else scheme.onSurfaceVariant
    val pill by animateFloatAsState(if (isSelected) 1f else 0f, tween(Motion.MEDIUM, easing = Motion.arrive), label = "pill")
    val pillColor = scheme.secondaryContainer
    Column(modifier, Arrangement.spacedBy(1.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        BadgedBox(badge = { if (hasDot) Badge(containerColor = scheme.primary) }) {
            // Material's mark for the open section. It is only drawn, so nothing is measured again while it grows.
            Box(
                Modifier.size(width = 48.dp, height = 24.dp).drawBehind {
                    val round = CornerRadius(size.height / 2)
                    val resting = size.width * 0.75f
                    drawRoundRect(shape, Offset((size.width - resting) / 2, 0f), Size(resting, size.height), round)
                    val width = size.width * (0.5f + 0.5f * pill)
                    drawRoundRect(pillColor.copy(alpha = pill), Offset((size.width - width) / 2, 0f), Size(width, size.height), round)
                },
                contentAlignment = Alignment.Center,
            ) { AppIcon(icon, null, size = 20.dp, tint = if (isSelected) scheme.onSecondaryContainer else color) }
        }
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, lineHeight = 13.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/** The same menu everywhere. What belongs to a web page is only there while one is on the screen. */
@Composable
private fun MenuEntries(section: Section, settings: AppSettings, activeDownloads: Int, menu: MenuActions) {
    val tabs = Graph.tabs
    val tab = tabs.current

    @Composable
    fun item(label: String, icon: Int, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, action: () -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        onClick = {
            menu.show(false)
            action()
        },
        leadingIcon = { AppIcon(icon, null) },
        trailingIcon = trailing,
        enabled = enabled,
    )

    item(
        "Downloads",
        R.drawable.ic_download,
        trailing = if (activeDownloads > 0) ({ Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text("$activeDownloads active") } }) else null,
    ) { menu.openSection(Section.DOWNLOADS) }
    HorizontalDivider()
    // "New tab" in the bar stays in the kind of browsing that is open. The menu leads to the other kind.
    if (tab?.incognito == true) {
        item("New normal tab", R.drawable.ic_add) {
            tabs.newTab()
            menu.openSection(Section.BROWSER)
        }
        item("Exit from Incognito", R.drawable.ic_exit) { tabs.exitIncognito() }
    } else {
        item("New incognito tab", R.drawable.ic_incognito) { if (tabs.newTab(private = true) != null) menu.openSection(Section.BROWSER) }
    }
    item("Bookmarks", R.drawable.ic_star) { menu.openPanel(MenuPanel.BOOKMARKS) }
    item("History", R.drawable.ic_history) { menu.openPanel(MenuPanel.HISTORY) }
    if (section == Section.BROWSER && tab != null && tab.url.isNotEmpty()) {
        HorizontalDivider()
        PageEntries(tab, settings) { label, icon, enabled, trailing, action -> item(label, icon, enabled, trailing, action) }
    }
    HorizontalDivider()
    item("Clear browsing data", R.drawable.ic_clear_data) { menu.openPanel(MenuPanel.CLEAR) }
    item("Settings", R.drawable.ic_settings) { menu.openSection(Section.SETTINGS) }
}

@Composable
private fun PageEntries(
    tab: BrowserTab,
    settings: AppSettings,
    item: @Composable (label: String, icon: Int, enabled: Boolean, trailing: (@Composable () -> Unit)?, action: () -> Unit) -> Unit,
) {
    val tabs = Graph.tabs
    val context = LocalContext.current
    item("Forward", R.drawable.ic_forward, tab.canGoForward, null) { tab.webView?.goForward() }
    if (tab.problem != null) return // There is no page to share or to read.
    item("Add to bookmarks", R.drawable.ic_star_filled, true, null) {
        val bookmark = Bookmark(url = tab.url, title = tab.title.ifEmpty { tab.url })
        Graph.scope.launch { Graph.database.browser().addBookmark(bookmark) }
        tabs.message = "Bookmark saved"
    }
    item("Share", R.drawable.ic_share, true, null) {
        val address = tabs.shareAddress(tab)
        if (address == null) {
            tabs.message = "Nothing to share"
        } else {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, tab.title).putExtra(Intent.EXTRA_TEXT, address)
            context.startActivity(Intent.createChooser(send, null))
        }
    }
    if (TranslateProxy.isTranslated(tab.url)) {
        item("Show Original", R.drawable.ic_translate, true, null) { tabs.showOriginal(tab) }
    } else {
        item("Translate to Bangla", R.drawable.ic_translate, true, null) { tabs.translatePage(tab) }
    }
    if (tab.reader != null) item("Exit Reading Mode", R.drawable.ic_book, true, null) { tabs.readerMode.close(tab) }
    else item("Reading Mode", R.drawable.ic_book, true, null) { tabs.readerMode.open(tab) }
    item("Desktop Site", R.drawable.ic_desktop, true, { Checkbox(tab.desktopMode, onCheckedChange = null) }) { tabs.setDesktopMode(tab, !tab.desktopMode) }
    if (settings.adBlock) {
        val host = TranslateProxy.realHost(tab.url).removePrefix("www.")
        val off = host in settings.adBlockOffHosts
        item(if (off) "Block ads on this site" else "Allow ads on this site (${tab.blockedAds} blocked)", R.drawable.ic_shield, true, null) {
            Graph.scope.launch { Graph.settings.setAdBlockForHost(host, enabled = off) }
            tabs.message = "Reload the page to see the change"
        }
    }
}
