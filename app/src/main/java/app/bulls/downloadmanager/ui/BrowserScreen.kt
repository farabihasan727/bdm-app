package app.bulls.downloadmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BatchBuilder
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.BrowserWebView
import app.bulls.downloadmanager.browser.FoundMedia
import app.bulls.downloadmanager.browser.MediaDetector
import app.bulls.downloadmanager.browser.PageProblem
import app.bulls.downloadmanager.browser.PageSearch
import app.bulls.downloadmanager.browser.ProbeResult
import app.bulls.downloadmanager.browser.TabSwipe
import app.bulls.downloadmanager.browser.TranslateProxy
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.Bookmark
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.SearchEngine
import app.bulls.downloadmanager.download.FileCategory
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.extractor.MediaInfo
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.extractor.SubtitleMatcher
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.util.formatDuration
import app.bulls.downloadmanager.util.hostOf
import app.bulls.downloadmanager.util.toBrowserUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class Panel { NONE, BOOKMARKS, HISTORY, MEDIA, BATCH, CLEAR }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(
    settings: AppSettings,
    bars: HidingBars,
    /** Height of the bottom bar, with the phone's own navigation below it. */
    bottomBar: Dp,
    /** The part of it that is the small player. */
    miniPlayer: Dp,
    onDownload: (DownloadRequest) -> Unit,
    onBatch: (List<DownloadTask>) -> Unit,
    onTabs: () -> Unit,
    onSettings: () -> Unit,
    onDrawer: () -> Unit,
) {
    val tabs = Graph.tabs
    val tab = tabs.current ?: return
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf(Panel.NONE) }

    BackHandler(enabled = panel == Panel.NONE && (tab.url.isNotEmpty() || tab.webView != null)) { tabs.goBack() }
    LaunchedEffect(tab, tab.webView, tab.problem) {
        Graph.secureDns.awaitReady()
        tabs.ensureLoaded(tab)
    }

    var isBusy by remember { mutableStateOf(false) }
    val field = remember { SearchField() }
    val focus = LocalFocusManager.current
    val search: (String, Boolean) -> Unit = { input, isSearch ->
        val engine = if (field.isFromStart) SearchEngine.GOOGLE else settings.searchEngine
        // Closes the keyboard and the list as well.
        focus.clearFocus()
        if (input.isNotBlank()) {
            // Asked here and not later: nothing from an incognito tab may be written down.
            if (isSearch && !tab.incognito) Graph.scope.launch { Graph.searches.save(input) }
            tabs.load(toBrowserUrl(input, engine.queryUrl))
        }
    }
    // Words that were meant for one tab must not stay open over another.
    LaunchedEffect(tab) { if (field.isOpen) focus.clearFocus() }
    val slide = remember { TabSlide(scope) }
    val isPinned = isBusy || panel != Panel.NONE || tab.url.isEmpty() || tab.problem != null || tabs.fullscreenView != null ||
        Graph.linkRefresh.waiting != null || WindowInsets.isImeVisible
    LaunchedEffect(isPinned) { bars.isPinned = isPinned }
    LaunchedEffect(tab) { bars.showAtOnce() }
    LaunchedEffect(tab.pageStarts, tab.reader) { bars.show() }
    DisposableEffect(bars) { onDispose { bars.showAtOnce() } }

    BrowserFrame(
        bars,
        bottomBar,
        miniPlayer,
        WindowInsets.navigationBars,
        WindowInsets.imeAnimationTarget,
        page = {
            Box(Modifier.fillMaxSize()) {
                // For a moment after a swipe there are two: the one that goes, and the one that comes.
                val leaving = slide.leaving?.takeIf { it !== tab && it in tabs.tabs }
                listOfNotNull(leaving, tab).forEach { one ->
                    key(one.id) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = slide.pageShift(one === tabs.current) * size.width }) { OpenPage(one, settings, bars, field::openFromStart) }
                    }
                }
                // The password question lies below the download buttons, so neither covers the other.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().aboveBottomBar(bars)) {
                    if (tab.url.isNotEmpty() && tab.problem == null && tab.reader == null) {
                        val videos = rememberBatch(tab).size
                        Column(
                            Modifier.align(Alignment.End).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            if (videos > 1) BatchButton(videos) { panel = Panel.BATCH }
                            MediaButton(tab, Modifier) { panel = Panel.MEDIA }
                        }
                    }
                    if (!tab.incognito && tab.reader == null) LoginPrompts(tab)
                }
            }
        },
        over = if (field.isOpen) ({ SearchSuggestions(field, tab.incognito, { search(it, true) }) { focus.clearFocus() } }) else null,
    ) {
        Column {
            AddressBar(tab, settings, field, slide, { search(field.text.text, field.isTyped) }, { isBusy = it }, onPanel = { panel = it }, onTabs = onTabs, onSettings = onSettings, onDrawer = onDrawer)
            RefreshBanner(tab)
        }
    }

    CloseWithKeyboard(field)

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.BOOKMARKS -> BookmarksSheet(close)
        Panel.HISTORY -> HistorySheet(close)
        Panel.MEDIA -> MediaSheet(tab, onDownload, close)
        Panel.BATCH -> BatchSheet(tab, settings, onBatch, close)
        Panel.CLEAR -> ClearDataDialog(close)
    }
    PageDialogs(tab) { onDownload(DownloadRequest(it, linkedSubtitles(tab, it))) }
}

/** "Back" first takes the keyboard away, without telling the app. The list goes together with it, and the page stays. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloseWithKeyboard(field: SearchField) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val isVisible = WindowInsets.isImeVisible
    var wasVisible by remember { mutableStateOf(false) }
    // With a keyboard that is plugged in or floats, there is nothing to take away first.
    BackHandler(enabled = field.isOpen) { focus.clearFocus() }
    LaunchedEffect(field.isOpen, isVisible, field.removing) {
        when {
            !field.isOpen -> wasVisible = false
            // A question on the screen sends the keyboard away too. That is not "Back".
            field.removing != null -> wasVisible = false
            isVisible -> wasVisible = true
            wasVisible -> focus.clearFocus()
        }
    }
    field.removing?.let { entry ->
        RemoveSearchDialog(entry) {
            field.removing = null
            if (field.isOpen) keyboard?.show()
        }
    }
}

/** Everything that one tab shows: the start page or its web page, and what lies over that. */
@Composable
private fun OpenPage(tab: BrowserTab, settings: AppSettings, bars: HidingBars, onSearch: () -> Unit) {
    val view = tab.webView
    val reader = tab.reader
    Box(Modifier.fillMaxSize()) {
        if (view == null && tab.url.isEmpty()) {
            StartPage(tab, onSearch)
        } else {
            FollowScrolling(view, bars)
            RefreshablePage(tab) {
                AndroidView(
                    factory = { FrameLayout(it) },
                    update = { frame ->
                        if (view != null && view.parent !== frame) {
                            frame.removeAllViews()
                            (view.parent as? ViewGroup)?.removeView(view)
                            frame.addView(view)
                        } else if (view == null) {
                            frame.removeAllViews()
                        }
                        // Below an open article, a screen reader must not read the page as well.
                        frame.importantForAccessibility =
                            if (reader != null) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    },
                    onRelease = { it.removeAllViews() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        tab.problem?.let { PageProblemScreen(tab, it) }
        if (reader != null) key(reader) { ReaderScreen(tab, reader, settings.reader, bars) }
        PageProgress(tab, Modifier.align(Alignment.TopCenter))
        if (tab.isPreparingReader) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(3.dp))
    }
}

/** Lets the bars go and come with the scrolling of [view], as long as it is on the screen. */
@Composable
fun FollowScrolling(view: WebView?, bars: HidingBars) {
    DisposableEffect(view, bars) {
        val page = view as? BrowserWebView
        page?.bars = bars
        onDispose { page?.bars = null }
    }
}

/**
 * A thin line over the top of the page. It lies on the page and takes no room, so the page is not laid out again when the
 * line comes and goes. Only the line itself is drawn anew while it grows.
 */
@Composable
private fun PageProgress(tab: BrowserTab, modifier: Modifier) {
    val part = remember(tab) { Animatable(1f) }
    val color = MaterialTheme.colorScheme.primary
    LaunchedEffect(tab) {
        snapshotFlow { tab.progress / 100f }.collectLatest { next ->
            if (next < part.value) part.snapTo(0f)
            part.animateTo(next, tween(Motion.MEDIUM, easing = Motion.arrive))
        }
    }
    Box(modifier.fillMaxWidth().height(3.dp).drawBehind { if (part.value < 1f) drawRect(color, size = Size(size.width * part.value, size.height)) })
}

/** Covers WebView's own error page, which is in small English print and offers nothing to do. */
@Composable
private fun PageProblemScreen(tab: BrowserTab, problem: PageProblem) {
    val tabs = Graph.tabs
    if (problem == PageProblem.OFFLINE) {
        LaunchedEffect(tab, problem) {
            Graph.device.network.first { it.online }
            delay(800) // A new connection needs a moment before it carries anything.
            tabs.reload(tab)
        }
    }
    Column(
        // Takes the touches, so nothing behind it can be tapped.
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) {}.verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        AppIcon(R.drawable.ic_warning, null, size = 56.dp, tint = MaterialTheme.colorScheme.primary)
        Text(problem.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(hostOf(tab.url).removePrefix("www."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Text(problem.advice, textAlign = TextAlign.Center)
        FilledTonalButton(onClick = { tabs.reload(tab) }) { Text("Try again") }
    }
}

/** Four of these stand in the bar. A little narrower than high, so the address keeps enough room on small phones. */
private val BAR_BUTTON = 44.dp

@Composable
private fun AddressBar(
    tab: BrowserTab,
    settings: AppSettings,
    edit: SearchField,
    slide: TabSlide,
    onGo: () -> Unit,
    /** True while the address is being edited or the menu is open. */
    onBusy: (Boolean) -> Unit,
    onPanel: (Panel) -> Unit,
    onTabs: () -> Unit,
    onSettings: () -> Unit,
    onDrawer: () -> Unit,
) {
    val tabs = Graph.tabs
    val focus = LocalFocusManager.current
    val editing = edit.isOpen
    var menu by remember { mutableStateOf(false) }
    // Changes twice for each page, not with every step of the progress.
    val isLoading by remember(tab) { derivedStateOf { tab.progress in 1..99 } }
    val shown = if (editing) edit.text else TextFieldValue(nameOf(tab))
    LaunchedEffect(editing || menu) { onBusy(editing || menu) }
    val haptics = rememberHaptics()
    val swipe = rememberUpdatedState(
        SwipeTabs(
            isEnabled = { !edit.isOpen },
            neighbour = { dx -> tabs.current?.let { TabSwipe.neighbour(tabs.tabs, it, dx) } },
            change = { next -> tabs.current?.let { slide.change(it, next, tabs::select) } },
            tick = haptics::tick,
        ),
    )

    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        SlimIconButton(R.drawable.ic_menu, "Open menu", width = BAR_BUTTON) {
            // Closes the keyboard, which would cover half of the menu.
            focus.clearFocus()
            onDrawer()
        }
        SlimIconButton(R.drawable.ic_home, "Start page", width = BAR_BUTTON) {
            focus.clearFocus()
            tabs.goHome()
        }
        Box(Modifier.weight(1f).height(36.dp).onSizeChanged { slide.width = it.width.toFloat() }.clipToBounds().swipeTabs(slide) { swipe.value }) {
            slide.other?.let { OtherAddress(it, Modifier.graphicsLayer { translationX = slide.otherShift }) }
            BasicTextField(
                value = shown,
                onValueChange = edit::onChange,
                modifier = Modifier.fillMaxSize().graphicsLayer { translationX = slide.shift }.focusRequester(edit.focus)
                    .onFocusChanged { edit.onFocus(it.isFocused, tab.url) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                decorationBox = { field ->
                    Row(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                        if (tab.incognito) AppIcon(R.drawable.ic_incognito, "Incognito tab", size = 20.dp, tint = quiet)
                        // While a page is open, its name needs the room more.
                        else if (editing || tab.url.isEmpty()) AppIcon(R.drawable.ic_search, null, size = 20.dp, tint = quiet)
                        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                            if (shown.text.isEmpty()) {
                                Text(if (edit.isFromStart) "Search Google or type a URL" else "Search or type a link", style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            field()
                        }
                        if (editing) SlimIconButton(R.drawable.ic_close, "Clear") { edit.clear() }
                        else if (tab.url.isNotEmpty()) {
                            if (isLoading) SlimIconButton(R.drawable.ic_close, "Stop loading") { tabs.stopLoading(tab) }
                            else SlimIconButton(R.drawable.ic_refresh, "Reload") { tabs.reload(tab) }
                        }
                    }
                },
            )
        }
        Box(
            Modifier.size(BAR_BUTTON, 48.dp).clip(CircleShape).clickable(onClickLabel = "Show tabs", role = Role.Button) { onTabs() },
            contentAlignment = Alignment.Center,
        ) {
            TabCount(tabs.tabs.size)
        }
        Box {
            SlimIconButton(R.drawable.ic_more, "Menu", width = BAR_BUTTON) { menu = true }
            DropdownMenu(menu, { menu = false }) { BrowserMenu(tab, settings, onPanel, onSettings) { menu = false } }
        }
    }
}

/** What the address bar says while nobody edits it. */
private fun nameOf(tab: BrowserTab): String = if (tab.url.isEmpty()) "" else hostOf(tab.url).removePrefix("www.")

/** The address of the neighbouring tab while it slides in or out. It looks like the real field, but cannot be used. */
@Composable
private fun OtherAddress(tab: BrowserTab, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab.incognito) AppIcon(R.drawable.ic_incognito, null, size = 20.dp, tint = quiet)
        else if (tab.url.isEmpty()) AppIcon(R.drawable.ic_search, null, size = 20.dp, tint = quiet)
        Text(
            nameOf(tab).ifEmpty { "Search or type a link" },
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (tab.url.isEmpty()) quiet else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BrowserMenu(tab: BrowserTab, settings: AppSettings, onPanel: (Panel) -> Unit, onSettings: () -> Unit, close: () -> Unit) {
    val tabs = Graph.tabs
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasPage = tab.url.isNotEmpty()

    @Composable
    fun item(label: String, icon: Int, enabled: Boolean = true, isChecked: Boolean? = null, action: () -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        onClick = {
            close()
            action()
        },
        leadingIcon = { AppIcon(icon, null) },
        trailingIcon = isChecked?.let { { Checkbox(it, onCheckedChange = null) } },
        enabled = enabled,
    )

    item("New tab", R.drawable.ic_add) { tabs.newTab() }
    item("New incognito tab", R.drawable.ic_incognito) { tabs.newTab(private = true) }
    if (tab.incognito) item("Exit from Incognito", R.drawable.ic_exit) { tabs.exitIncognito() }
    HorizontalDivider()
    item("Forward", R.drawable.ic_forward, tab.canGoForward) { tab.webView?.goForward() }
    item("Bookmarks", R.drawable.ic_star) { onPanel(Panel.BOOKMARKS) }
    item("History", R.drawable.ic_history) { onPanel(Panel.HISTORY) }
    HorizontalDivider()
    if (hasPage) {
        item("Add to bookmarks", R.drawable.ic_star_filled) {
            val bookmark = Bookmark(url = tab.url, title = tab.title.ifEmpty { tab.url })
            scope.launch { Graph.database.browser().addBookmark(bookmark) }
            tabs.message = "Bookmark saved"
        }
    }
    item("Share", R.drawable.ic_share) {
        val address = tabs.shareAddress(tab)
        if (address == null) {
            tabs.message = "Nothing to share"
        } else {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, tab.title).putExtra(Intent.EXTRA_TEXT, address)
            context.startActivity(Intent.createChooser(send, null))
        }
    }
    if (TranslateProxy.isTranslated(tab.url)) {
        item("Show Original", R.drawable.ic_translate) { tabs.showOriginal(tab) }
    } else {
        item("Translate to Bangla", R.drawable.ic_translate) { tabs.translatePage(tab) }
    }
    if (tab.reader != null) item("Exit Reading Mode", R.drawable.ic_book) { tabs.readerMode.close(tab) }
    else item("Reading Mode", R.drawable.ic_book) { tabs.readerMode.open(tab) }
    item("Desktop Site", R.drawable.ic_desktop, isChecked = tab.desktopMode) { tabs.setDesktopMode(tab, !tab.desktopMode) }
    if (hasPage) {
        if (settings.adBlock) {
            val host = TranslateProxy.realHost(tab.url).removePrefix("www.")
            val off = host in settings.adBlockOffHosts
            item(if (off) "Block ads on this site" else "Allow ads on this site (${tab.blockedAds} blocked)", R.drawable.ic_shield) {
                Graph.scope.launch { Graph.settings.setAdBlockForHost(host, enabled = off) }
                tabs.message = "Reload the page to see the change"
            }
        }
    }
    HorizontalDivider()
    item("Clear browsing data", R.drawable.ic_clear_data) { onPanel(Panel.CLEAR) }
    item("Settings", R.drawable.ic_settings) { onSettings() }
}

private val quickLinks = listOf(
    "Google" to "https://www.google.com", "YouTube" to "https://m.youtube.com", "Facebook" to "https://m.facebook.com",
    "Instagram" to "https://www.instagram.com", "TikTok" to "https://www.tiktok.com", "Dailymotion" to "https://www.dailymotion.com",
)

@Composable
private fun StartPage(tab: BrowserTab, onSearch: () -> Unit) {
    val tabs = Graph.tabs
    val incognito = tab.incognito
    val bookmarks by remember { Graph.database.browser().bookmarks() }.collectAsState(initial = emptyList())
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (incognito) {
            AppIcon(R.drawable.ic_incognito, null, Modifier.padding(top = 32.dp), 72.dp, MaterialTheme.colorScheme.primary)
            Text("Incognito tab", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Pages, cookies and forms from this tab are deleted when you close your incognito tabs. Files you download stay on the phone.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Image(painterResource(R.drawable.logo), null, Modifier.padding(top = 16.dp).size(120.dp))
            Text("BULL DOWNLOAD MANAGER", style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        }
        GoogleSearch(onSearch)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), maxItemsInEachRow = 3) {
            quickLinks.forEach { (name, url) -> FilledTonalButton(onClick = { tabs.load(url) }) { Text(name) } }
        }
        if (!incognito && bookmarks.isNotEmpty()) {
            Text("Bookmarks", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
            bookmarks.take(8).forEach { bookmark ->
                Surface(onClick = { tabs.load(bookmark.url) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text(bookmark.title, Modifier.fillMaxWidth().padding(16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Looks like a field, and opens the one at the top, where the recent searches have room above the keyboard. */
@Composable
private fun GoogleSearch(open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = "Search", role = Role.Button, onClick = open).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(R.drawable.ic_search, null, size = 22.dp, tint = MaterialTheme.colorScheme.primary)
        Text(
            "Search Google or type a URL",
            Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BookmarksSheet(close: () -> Unit) {
    val dao = Graph.database.browser()
    val scope = rememberCoroutineScope()
    val bookmarks by remember { dao.bookmarks() }.collectAsState(initial = emptyList())
    PageListSheet("Bookmarks", bookmarks.map { Triple(it.id, it.title, it.url) }, "Open a page and choose \"Add to bookmarks\" in the menu.", close, null) { _, url ->
        scope.launch { dao.removeBookmark(url) }
    }
}

@Composable
private fun HistorySheet(close: () -> Unit) {
    val dao = Graph.database.browser()
    val scope = rememberCoroutineScope()
    val history by remember { dao.history() }.collectAsState(initial = emptyList())
    PageListSheet(
        "History",
        remember(history) { history.map { Triple(it.id, it.title, it.url) } },
        "Pages you visit appear here. Incognito pages never do.",
        close,
        clearAll = {
            Graph.scope.launch {
                dao.clearHistory()
                Graph.searches.clear()
            }
        },
    ) { id, _ -> scope.launch { dao.removeHistory(id) } }
}

@Composable
private fun PageListSheet(
    title: String,
    pages: List<Triple<Long, String, String>>,
    emptyText: String,
    close: () -> Unit,
    clearAll: (() -> Unit)?,
    remove: (Long, String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (clearAll != null && pages.isNotEmpty()) TextButton(onClick = clearAll) { Text("Clear all") }
        }
        if (pages.isEmpty()) Text(emptyText, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            items(pages, key = { it.first }, contentType = { "page" }) { (id, name, url) ->
                ListItem(
                    headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(hostOf(url), maxLines = 1) },
                    trailingContent = { AppIconButton(R.drawable.ic_delete, "Remove") { remove(id, url) } },
                    modifier = Modifier.clickable {
                        Graph.tabs.load(url)
                        close()
                    },
                )
            }
        }
    }
}

/** Floats over the page. It appears by itself and lists the qualities as soon as they are known. */
@Composable
private fun MediaButton(tab: BrowserTab, modifier: Modifier, onClick: () -> Unit) {
    val search = tab.pageSearch
    val found = (search as? PageSearch.Found)?.items.orEmpty().flatMap { info -> info.videos.map { it.quality } }
    val inPage = tab.media.flatMap { media ->
        val variants = (media.result as? ProbeResult.Stream)?.variants.orEmpty()
        variants.map { it.quality }.ifEmpty { listOf(qualityOf(media, tab)) }
    }
    val qualities = (found + inPage).filter { it > 0 }.distinct().sortedDescending()
    val searching = search == PageSearch.Loading
    if (!searching && qualities.isEmpty() && tab.media.isEmpty() && search !is PageSearch.Found && !MediaDetector.isLinkSite(tab.url)) return

    ExtendedFloatingActionButton(onClick, modifier) {
        if (searching) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            AppIcon(R.drawable.ic_download, null)
        }
        val text = when {
            qualities.isNotEmpty() -> qualities.take(3).joinToString("  ") { "${it}p" }
            searching -> "Finding qualities"
            tab.media.isNotEmpty() -> "${tab.media.size} found"
            else -> "Download"
        }
        Text(text, Modifier.padding(start = 8.dp))
    }
}

private fun qualityOf(media: FoundMedia, tab: BrowserTab): Int =
    if (media.quality > 0) media.quality else if ((media.result as? ProbeResult.File)?.isAudio == true) 0 else tab.playingQuality

@Composable
private fun MediaSheet(tab: BrowserTab, onDownload: (DownloadRequest) -> Unit, close: () -> Unit) {
    var toVault by remember { mutableStateOf(false) }
    val start: (DownloadRequest) -> Unit = {
        onDownload(DownloadRequest(it.task.copy(toVault = toVault), it.subtitles))
        close()
    }
    val play: (PlayItem) -> Unit = {
        Graph.tabs.pauseMedia()
        Graph.player.open(it)
        close()
    }
    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            item {
                Text("Download from this page", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.padding(horizontal = 4.dp)) { VaultCheckbox(toVault) { toVault = it } }
            }
            items(tab.media.toList(), key = { it.url }, contentType = { "file" }) { media -> FoundMediaRows(tab, media, { start(DownloadRequest(it, pageSubtitles(tab, media))) }, play) }
            val search = tab.pageSearch
            if (search is PageSearch.Found) {
                items(search.items, key = { "link-${it.playlistItem}" }, contentType = { "link" }) { info -> LinkRows(tab, info, { start(DownloadRequest(it, listedSubtitles(info))) }, play) }
            }
            item { PageSearchRow(tab) }
        }
    }
}

@Composable
private fun PageSearchRow(tab: BrowserTab) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val search = tab.pageSearch) {
            is PageSearch.Found -> Unit
            PageSearch.Loading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Reading all qualities from the page link", style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                if (search is PageSearch.Failed) Text(search.message, color = MaterialTheme.colorScheme.error)
                if (tab.media.isEmpty()) Text("Play the video first. Its qualities appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = { Graph.tabs.searchPage(tab) }, Modifier.fillMaxWidth()) {
                    Text(if (search is PageSearch.Failed) "Try the page link again" else "Search the page link")
                }
            }
        }
    }
}

/** Every quality of one video that yt-dlp read from the page link. */
@Composable
private fun LinkRows(tab: BrowserTab, info: MediaInfo, start: (DownloadTask) -> Unit, play: (PlayItem) -> Unit) {
    val tasks = Graph.tabs.linkTasks(tab, info)
    val playable = Graph.tabs.playItem(tab, info)
    Column {
        MediaTitle(info.title, formatDuration(info.durationSeconds), playable?.let { { play(it) } })
        info.videos.filter { it.container == "mp4" }.forEach { option ->
            QualityRow(option.label, sizeText(option.bytes, "MP4"), R.drawable.ic_movie) { start(tasks.video(option)) }
        }
        if (info.hasAudio) {
            QualityRow("MP3", "192 kbps, sound only", R.drawable.ic_music) { start(tasks.audio("mp3", 192)) }
        }
    }
}

@Composable
private fun FoundMediaRows(tab: BrowserTab, media: FoundMedia, start: (DownloadTask) -> Unit, play: (PlayItem) -> Unit) {
    val tabs = Graph.tabs
    val playable = tabs.playItem(tab, media, qualityOf(media, tab))
    Column {
        MediaTitle(media.title.ifBlank { tab.title }.ifBlank { media.name }, hostOf(media.url), playable?.let { { play(it) } })
        when (val result = media.result) {
            is ProbeResult.File -> {
                val quality = qualityOf(media, tab)
                val label = if (result.isAudio) "Audio" else if (quality > 0) "${quality}p" else "Video"
                QualityRow(label, formatBytes(result.bytes), if (result.isAudio) R.drawable.ic_music else R.drawable.ic_movie) {
                    start(tabs.mediaTask(tab, media, media.url, EngineKind.HTTP, if (result.isAudio) 0 else quality, null))
                }
            }
            is ProbeResult.Stream -> {
                val quality = qualityOf(media, tab)
                if (result.variants.isEmpty()) {
                    QualityRow(if (quality > 0) "${quality}p" else "Video", "MP4, ${formatDuration(result.seconds)}", R.drawable.ic_movie) {
                        start(tabs.mediaTask(tab, media, media.url, EngineKind.HLS, quality, null))
                    }
                }
                result.variants.forEach { variant ->
                    val bytes = if (result.seconds > 0 && variant.bandwidth > 0) variant.bandwidth / 8 * result.seconds else -1L
                    val label = if (variant.quality > 0) "${variant.quality}p" else "${variant.bandwidth / 1000} kbps"
                    QualityRow(label, sizeText(bytes, "MP4"), R.drawable.ic_movie) {
                        start(tabs.mediaTask(tab, media, variant.url, EngineKind.HLS, variant.quality, variant.audioUrl))
                    }
                }
            }
            is ProbeResult.Dash -> result.qualities.ifEmpty { listOf(0) }.forEach { quality ->
                QualityRow(if (quality > 0) "${quality}p" else "Best quality", "MP4", R.drawable.ic_movie) {
                    start(tabs.mediaTask(tab, media, media.url, EngineKind.YTDLP, quality, null))
                }
            }
            ProbeResult.Embed -> BatchBuilder.COMMON_QUALITIES.forEach { quality ->
                QualityRow("Up to ${quality}p", "MP4", R.drawable.ic_movie) {
                    start(tabs.mediaTask(tab, media, media.url, EngineKind.YTDLP, quality, null))
                }
            }
            ProbeResult.Live -> MediaNote("This is a live stream. It can be downloaded after it ends.")
            ProbeResult.Protected -> MediaNote("This video is DRM-protected and cannot be downloaded.")
            is ProbeResult.Failed -> MediaNote("The site refused to describe this file. ${result.error.message.orEmpty()}")
            ProbeResult.NotMedia -> Unit
        }
    }
}

/** Read again while the question is open: turning on CC in the player makes new subtitles appear. */
private fun pageSubtitles(tab: BrowserTab, media: FoundMedia): DownloadRequest.Subtitles? {
    if ((media.result as? ProbeResult.File)?.isAudio == true) return null
    val byYtDlp = media.result is ProbeResult.Embed || media.result is ProbeResult.Dash
    return DownloadRequest.Subtitles(onPage = !byYtDlp, askYtDlp = byYtDlp) { Graph.tabs.subtitlesFor(tab, media) }
}

/** The subtitles yt-dlp listed together with the qualities. */
fun listedSubtitles(info: MediaInfo) = DownloadRequest.Subtitles(onPage = false) { SubtitleMatcher.Match(info.subtitles, true) }

/** For a file the user tapped: subtitles with the same name can be right next to it. */
private fun linkedSubtitles(tab: BrowserTab, task: DownloadTask): DownloadRequest.Subtitles? {
    if (FileCategory.of(task.fileName, task.mimeType) != FileCategory.VIDEOS) return null
    val seen = tab.subtitles.toList()
    return DownloadRequest.Subtitles(onPage = false) { SubtitleMatcher.forVideo(seen, task.url) }
}

private fun sizeText(bytes: Long, format: String) = if (bytes > 0) "$format, about ${formatBytes(bytes)}" else format

@Composable
private fun MediaTitle(title: String, detail: String, onPlay: (() -> Unit)?) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onPlay != null) FilledTonalButton(onClick = onPlay) { Text("Play without ads") }
    }
}

@Composable
private fun MediaNote(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun QualityRow(label: String, detail: String, icon: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(icon, null)
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(detail, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppIcon(R.drawable.ic_download, "Download $label", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PageDialogs(tab: BrowserTab, onDownload: (DownloadTask) -> Unit) {
    val tabs = Graph.tabs
    val context = LocalContext.current

    // A file the page offers by itself. The same question as for every other download follows.
    val offered = tabs.pageDownload
    LaunchedEffect(offered) {
        if (offered != null) {
            tabs.pageDownload = null
            onDownload(tabs.directTask(tab, offered.url, offered.fileName, if (offered.bytes > 0) offered.bytes else -1))
        }
    }

    tabs.longPress?.let { pressed ->
        val link = pressed.linkUrl ?: pressed.imageUrl ?: return@let
        val done = { tabs.longPress = null }
        ModalBottomSheet(onDismissRequest = done) {
            Text(link, Modifier.padding(16.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)

            @Composable
            fun action(label: String, icon: Int, run: () -> Unit) = ListItem(
                headlineContent = { Text(label) },
                leadingContent = { AppIcon(icon, null) },
                modifier = Modifier.clickable {
                    done()
                    run()
                },
            )
            if (link.startsWith("http")) {
                action("Open in new tab", R.drawable.ic_add) { tabs.newTab(link, tab.incognito) }
                if (!tab.incognito) action("Open in incognito tab", R.drawable.ic_incognito) { tabs.newTab(link, private = true) }
                action(if (pressed.imageUrl != null) "Download picture" else "Download linked file", R.drawable.ic_download) {
                    onDownload(tabs.directTask(tab, link, FileNames.fromUrl(link)))
                }
            }
            action("Copy link", R.drawable.ic_paste) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(ShareAndClipboardHandler.OWN_LABEL, link))
            }
        }
    }
}
