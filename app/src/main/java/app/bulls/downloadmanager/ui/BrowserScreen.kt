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
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BatchBuilder
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.BrowserWebView
import app.bulls.downloadmanager.browser.FoundMedia
import app.bulls.downloadmanager.browser.MediaDetector
import app.bulls.downloadmanager.browser.PageBars
import app.bulls.downloadmanager.browser.PageProblem
import app.bulls.downloadmanager.browser.PageSearch
import app.bulls.downloadmanager.browser.ProbeResult
import app.bulls.downloadmanager.browser.TabGroups
import app.bulls.downloadmanager.browser.TabManager
import app.bulls.downloadmanager.browser.TabSwipe
import app.bulls.downloadmanager.capture.PageShooter
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.BarItem
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.download.FileCategory
import app.bulls.downloadmanager.extension.StoreLink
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
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class Panel { NONE, BOOKMARKS, HISTORY, WEB_APPS, ADD_WEB_APP, MEDIA, BATCH, SITE, ENGINE, MENU, SCREENSHOT, PAGE_TOOLS }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(
    settings: AppSettings,
    controls: Controls,
    bars: HidingBars,
    /** Height of the small player and the phone's own navigation below it. */
    bottomBar: Dp,
    /** The part of it that is the small player. */
    miniPlayer: Dp,
    activeDownloads: Int,
    onDownload: (DownloadRequest) -> Unit,
    onBatch: (List<DownloadTask>) -> Unit,
    onTabs: () -> Unit,
    onDownloads: () -> Unit,
    onDrawer: () -> Unit,
    /** Something that was chosen outside, such as in the side menu. */
    asked: GestureAction?,
    onAsked: () -> Unit,
) {
    val tabs = Graph.tabs
    val tab = tabs.current ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf(Panel.NONE) }
    val shooter = remember { PageShooter(scope, { Graph.shotScript }) { tabs.message = it } }

    BackHandler(enabled = panel == Panel.NONE && (tab.url.isNotEmpty() || tab.webView != null)) { tabs.goBack() }
    BackHandler(enabled = bars.isImmersive && panel == Panel.NONE) { bars.leaveImmersive() }
    HidePhoneBars(bars.isImmersive, tabs.fullscreenView != null)
    val slide = remember { TabSlide(scope) }
    val act: (GestureAction) -> Unit = { action ->
        val open = tabs.current
        if (open != null) when (action) {
            GestureAction.NOTHING -> Unit
            GestureAction.ALL_TABS -> onTabs()
            GestureAction.NEW_TAB -> tabs.newTab(private = open.incognito)
            GestureAction.CLOSE_TAB -> tabs.close(open)
            GestureAction.REOPEN -> tabs.undoClose()
            GestureAction.RELOAD -> if (open.url.isNotEmpty()) tabs.reload(open)
            GestureAction.HOME -> tabs.goHome()
            GestureAction.IMMERSIVE -> if (open.url.isEmpty()) tabs.message = "Open a page first. Immersive mode then hides everything around it." else {
                tabs.endEdit(open)
                bars.enterImmersive()
                tabs.message = "Press Back or tap the small button to leave immersive mode"
            }
            GestureAction.READER -> if (open.reader != null) tabs.readerMode.close(open) else if (open.url.isNotEmpty()) {
                tabs.endEdit(open)
                tabs.readerMode.open(open)
            }
            GestureAction.FIND -> if (open.url.isNotEmpty()) tabs.startFind(open)
            GestureAction.SCREENSHOT -> if (open.incognito) tabs.message = "Incognito pages are private, so they can't be captured." else if (open.webView == null || open.problem != null) tabs.message = "Open a page first." else panel = Panel.SCREENSHOT
            GestureAction.SITE -> if (open.pageHost.isNotEmpty() && open.url.isNotEmpty()) panel = Panel.SITE else tabs.message = "Open a page first. Then you can change how its site behaves."
            GestureAction.BACK -> if (open.url.isNotEmpty()) tabs.goBack()
            GestureAction.FORWARD -> if (open.canGoForward) open.webView?.goForward()
            GestureAction.NEXT_TAB, GestureAction.PREVIOUS_TAB -> {
                val way = if (action == GestureAction.NEXT_TAB) -1f else 1f
                val next = TabSwipe.neighbour(TabGroups.inOrder(tabs.tabs, controls.groupTabs), open, way)
                if (next != null) slide.jump(open, next, way, tabs::select) else tabs.message = if (way < 0) "This is the last tab" else "This is the first tab"
            }
            GestureAction.INCOGNITO -> tabs.newTab(private = true)
            GestureAction.TOP -> (open.reader?.view ?: open.webView)?.pageUp(true)
            GestureAction.BOTTOM -> (open.reader?.view ?: open.webView)?.pageDown(true)
            GestureAction.BOOKMARKS -> panel = Panel.BOOKMARKS
            GestureAction.HISTORY -> panel = Panel.HISTORY
            GestureAction.WEB_APPS -> panel = Panel.WEB_APPS
            GestureAction.DOWNLOADS -> onDownloads()
            GestureAction.SHARE -> sharePage(context, open, tabs)
            // Without a page, everything that can be done is in the side menu.
            GestureAction.MENU -> if (open.url.isEmpty()) onDrawer() else panel = Panel.MENU
        }
    }
    LaunchedEffect(asked) {
        if (asked != null) {
            onAsked()
            act(asked)
        }
    }
    LaunchedEffect(tab, tab.webView, tab.problem) {
        Graph.secureDns.awaitReady()
        Graph.extensions.awaitReady()
        tabs.ensureLoaded(tab)
    }

    var isBusy by remember { mutableStateOf(false) }
    val typing = remember { AddressTyping() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val search: (String, Boolean) -> Unit = { input, isSearch ->
        // Closes the keyboard and the list as well.
        focus.clearFocus()
        if (input.isNotBlank()) {
            // Asked here and not later: nothing from an incognito tab may be written down.
            if (isSearch && !tab.incognito) Graph.scope.launch { Graph.searches.save(input) }
            tabs.load(toBrowserUrl(input, settings.searchEngine.queryUrl))
        }
    }
    val isPinned = isBusy || panel != Panel.NONE || tab.isEditing || tab.find != null || shooter.progress != null || tab.url.isEmpty() || tab.problem != null || tabs.fullscreenView != null ||
        Graph.linkRefresh.waiting != null || WindowInsets.isImeVisible
    LaunchedEffect(isPinned) { bars.isPinned = isPinned }
    // Without a page there is nothing to sink into, and the way on is in the bars.
    val hasPage = tab.url.isNotEmpty() && tab.problem == null
    LaunchedEffect(hasPage) { if (!hasPage) bars.leaveImmersive() }
    LaunchedEffect(tab) { bars.showAtOnce() }
    LaunchedEffect(tab.pageStarts, tab.reader) { bars.show() }
    DisposableEffect(bars) { onDispose { bars.showAtOnce() } }

    val look = LocalLook.current
    val saving by Graph.saving.state.collectAsState()
    val reflection = rememberBarReflection(tab, bars, look.glass.clear > 0 && !saving.isLight && controls.addressAtBottom && panel == Panel.NONE, look.glass.blur)
    val drawn = remember { DrawnGesture() }
    val haptics = rememberHaptics()
    val now = rememberUpdatedState(controls)
    val acting = rememberUpdatedState(act)
    val mayDraw = rememberUpdatedState(tab.url.isNotEmpty() && !tab.isEditing && tab.problem == null && tabs.fullscreenView == null)
    val isStart = tab.url.isEmpty()
    val background = MaterialTheme.colorScheme.background
    val foot = FrameFoot(
        bottomBar,
        miniPlayer,
        hasBar = controls.addressAtBottom,
        // In compatibility mode nothing may change on a page, so nothing of it can be lifted above the bar either.
        isBehindBar = isStart || tab.reader != null || tab.problem != null || (!tab.isShort && !Graph.sites.of(tab.incognito).isCompatible(tab.pageHost)),
        reachesEdge = controls.addressAtBottom && miniPlayer == 0.dp && !hasNavigationButtons(),
        paper = if (isStart || tab.paper == 0) background else Color(tab.paper),
    )
    WatchPageEnd(tab, bars, foot, reflection)
    DockTheme(tab.incognito) { val back = if (controls.addressAtBottom) Modifier else LocalGlass.current?.let { Modifier.barBack(it, null, false) } ?: Modifier
    CompositionLocalProvider(LocalBehindBar provides reflection.takeIf { controls.addressAtBottom && !typing.isOpen }) { BrowserFrame(
        bars,
        foot,
        WindowInsets.navigationBars,
        WindowInsets.imeAnimationTarget,
        back,
        reflection,
        page = {
            OutsideBar { Box(Modifier.fillMaxSize().drawGestures(drawn, { mayDraw.value }, { now.value }, haptics::tick) { acting.value(it) }) {
                // For a moment after a swipe there are two: the one that goes, and the one that comes.
                val leaving = slide.leaving?.takeIf { it !== tab && it in tabs.tabs }
                listOfNotNull(leaving, tab).forEach { one ->
                    key(one.id) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = slide.pageShift(one === tabs.current) * size.width }) { OpenPage(one, settings, bars, if (controls.addressAtBottom) barHeight(controls) + bottomBar else 0.dp) { panel = Panel.HISTORY } }
                    }
                }
                // The password question lies below the download buttons, so neither covers the other.
                val message by animateFloatAsState(bars.message.toFloat(), Motion.lively())
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().aboveBottomBar(bars).graphicsLayer { translationY = -message }) {
                    if (tab.url.isNotEmpty() && tab.problem == null && tab.reader == null) {
                        // Nobody asked for a download on a page that only shows something. The menu has it as well.
                        val isWanted = tab.played.isOn(tab.url) || Graph.linkRefresh.waiting != null || remember(tab.url) { StoreLink.of(tab.url) } != null
                        AnimatedVisibility(
                            isWanted,
                            Modifier.align(Alignment.End),
                            enter = scaleIn(Motion.lively(), 0.6f, TransformOrigin(1f, 1f)) + fadeIn(tween(Motion.SHORT)),
                            exit = scaleOut(tween(Motion.SHORT), 0.8f, TransformOrigin(1f, 1f)) + fadeOut(tween(Motion.LEAVE)),
                        ) {
                            val videos = rememberBatch(tab).size
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.End) {
                                if (videos > 1) BatchButton(videos) { panel = Panel.BATCH }
                                AddOnButton(tab)
                                MediaButton(tab, Modifier) { panel = Panel.MEDIA }
                            }
                        }
                    }
                    if (!tab.incognito && tab.reader == null) LoginPrompts(tab)
                }
                AnimatedVisibility(bars.isImmersive, Modifier.align(Alignment.BottomStart).padding(16.dp), fadeIn(tween(Motion.MEDIUM)), fadeOut(tween(Motion.LEAVE))) {
                    Surface(onClick = bars::leaveImmersive, modifier = Modifier.size(48.dp), shape = CircleShape, color = OverVideo.bar, contentColor = OverVideo.content) {
                        Box(contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_close, "Leave immersive mode", size = 20.dp) }
                    }
                }
                GestureHint(drawn, Modifier.fillMaxSize())
            } }
        },
        over = if (typing.isOpen) ({ OutsideBar { SearchSuggestions(typing, tab.incognito, controls.addressAtBottom, { search(it, true) }, { search(it, false) }) { focus.clearFocus() } } }) else null,
    ) {
        Column {
            if (controls.addressAtBottom) RefreshBanner(tab)
            AnimatedContent(if (tab.isEditing) 1 else if (tab.find != null) 2 else 0, transitionSpec = { fadeIn(tween(Motion.SHORT)) togetherWith fadeOut(tween(Motion.LEAVE)) }, label = "bar") { kind ->
                val find = tab.find
                val piece = if (controls.addressAtBottom) Modifier.padding(start = 10.dp, end = 10.dp, bottom = 6.dp).floatingPane(barShape()) else Modifier
                if (kind == 1) Box(piece) { EditBar(tab) }
                else if (kind == 2 && find != null) Box(piece) { FindBar(tab, find) }
                else BrowserBar(tab, typing, controls, slide, activeDownloads, { isBusy = it }, act, onDrawer, { search(it, typing.isTyped) }) { panel = Panel.ENGINE }
            }
            if (!controls.addressAtBottom) RefreshBanner(tab)
        }
    } } }

    typing.removing?.let { entry ->
        RemoveSearchDialog(entry) {
            typing.removing = null
            if (typing.isOpen) keyboard?.show()
        }
    }

    val close = { panel = Panel.NONE }
    when (panel) {
        Panel.NONE -> Unit
        Panel.BOOKMARKS -> BookmarksSheet(close)
        Panel.HISTORY -> HistorySheet({ search(it, true) }, close)
        Panel.WEB_APPS -> WebAppsSheet(settings.webApps, close)
        Panel.ADD_WEB_APP -> AddWebAppSheet(tab, close)
        Panel.MEDIA -> MediaSheet(tab, onDownload, close)
        Panel.BATCH -> BatchSheet(tab, settings, onBatch, close)
        Panel.MENU -> MenuPanel(tab, settings.developer.pageTools, activeDownloads, if (hasOneRow(controls)) controls.compactRow else controls.bar, act, { panel = Panel.MEDIA }, { panel = Panel.ADD_WEB_APP }, { panel = Panel.PAGE_TOOLS }, onDrawer, close)
        Panel.SITE -> SiteSheet(tab, settings.adBlock, { act(GestureAction.IMMERSIVE) }, close)
        Panel.ENGINE -> EngineSheet(settings.searchEngine, close)
        Panel.SCREENSHOT -> ScreenshotSheet(tab, shooter, close)
        Panel.PAGE_TOOLS -> PageToolsSheet(tab, close)
    }
    ShotHost(shooter)
    PageDialogs(tab) { onDownload(DownloadRequest(it, linkedSubtitles(tab, it))) }
}

/** Everything that one tab shows: the start page or its web page, and what lies over that. */
@Composable
private fun OpenPage(tab: BrowserTab, settings: AppSettings, bars: HidingBars, /** What the bar covers at the lower end. */ covered: Dp, onHistory: () -> Unit) {
    val view = tab.webView
    val reader = tab.reader
    Box(Modifier.fillMaxSize()) {
        if (view == null && tab.url.isEmpty()) {
            StartPage(tab, covered, onHistory)
        } else {
            PageView(tab, bars)
        }
        tab.problem?.let { PageProblemScreen(tab, it) }
        if (reader != null) key(reader) { ReaderScreen(tab, reader, settings.reader, bars) }
        PageProgress(tab, Modifier.align(Alignment.TopCenter))
        if (tab.isPreparingReader) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(3.dp))
    }
}

/** The web page itself. Pulling it down loads it again. */
@Composable
internal fun PageView(tab: BrowserTab, bars: PageBars) {
    val view = tab.webView
    val isCovered = tab.reader != null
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
                    if (isCovered) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            },
            onRelease = { it.removeAllViews() },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Lets the bars go and come with the scrolling of [view], as long as it is on the screen. */
@Composable
fun FollowScrolling(view: WebView?, bars: PageBars) {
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
internal fun PageProgress(tab: BrowserTab, modifier: Modifier) {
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
internal fun PageProblemScreen(tab: BrowserTab, problem: PageProblem) {
    val tabs = LocalTabs.current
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

internal fun sharePage(context: Context, tab: BrowserTab, tabs: TabManager) {
    val address = tabs.shareAddress(tab)
    if (address == null) {
        tabs.message = "Nothing to share"
        return
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, tab.title).putExtra(Intent.EXTRA_TEXT, address)
    context.startActivity(Intent.createChooser(send, null))
}

/** Three buttons need a strip of their own. The thin line for swiping does not: a page may go on behind it. */
@Composable
fun hasNavigationButtons(): Boolean = WindowInsets.tappableElement.getBottom(LocalDensity.current) > 0

/** Hides the clock and the navigation of the phone as long as [isHidden]. A video in full screen does the same and shows them again. */
@Composable
internal fun HidePhoneBars(isHidden: Boolean, isVideo: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(isHidden, isVideo) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (isHidden && !isVideo) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (isHidden && !isVideo) controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun BookmarksSheet(close: () -> Unit) {
    val dao = Graph.database.browser()
    val bookmarks by remember { dao.bookmarks() }.collectAsState(initial = emptyList())
    PageListSheet("Bookmarks", bookmarks.map { Triple(it.id, it.title, it.url) }, "Open a page and choose \"Bookmark\" in the menu.", close, null) { id, url ->
        val removed = bookmarks.firstOrNull { it.id == id }
        Graph.scope.launch { dao.removeBookmark(url) }
        if (removed != null) Graph.undo.offer("Bookmark removed") { dao.addBookmark(removed) }
    }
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
        UndoRow()
        if (pages.isEmpty()) Text(emptyText, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            items(pages, key = { it.first }, contentType = { "page" }) { (id, name, url) ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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

/** On the page of an add-on, where the store's own button only works in its own browser. */
@Composable
private fun AddOnButton(tab: BrowserTab) {
    val link = remember(tab.url) { StoreLink.of(tab.url) } ?: return
    val all by Graph.extensions.all.collectAsState()
    val isThere = all.orEmpty().any { it.script.source == link.page }
    ExtendedFloatingActionButton({ Graph.tabs.scriptOffer = link.page }) {
        AppIcon(if (isThere) R.drawable.ic_refresh else R.drawable.ic_extension, null)
        Text(if (isThere) "Update this add-on" else "Add to Bull Browser Beta", Modifier.padding(start = 12.dp))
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
    // Whoever opens this wants to see qualities, and should not have to ask a second time.
    LaunchedEffect(tab.url) { if (tab.pageSearch == PageSearch.Idle && (MediaDetector.isVideoPage(tab.url) || tab.media.isEmpty())) Graph.tabs.searchPage(tab) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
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
                if (tab.media.isEmpty() && MediaDetector.isLinkSite(tab.url) && !MediaDetector.isVideoPage(tab.url)) Text("Open the video on its own page. Its qualities appear then.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        val films = info.videos.filter { it.container == "mp4" }
        if (films.isNotEmpty() && info.sounds.isNotEmpty()) SheetTitle("Video")
        films.forEach { option ->
            QualityRow(option.label, sizeText(option.bytes, "MP4"), R.drawable.ic_movie) { start(tasks.video(option)) }
        }
        if (films.isNotEmpty() && info.sounds.isNotEmpty()) SheetTitle("Sound only")
        info.sounds.forEach { option ->
            QualityRow(option.label, sizeText(option.bytes, option.detail), R.drawable.ic_music) { start(tasks.sound(option)) }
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
private fun SheetTitle(text: String) =
    Text(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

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
internal fun PageDialogs(tab: BrowserTab, onDownload: (DownloadTask) -> Unit) {
    val tabs = LocalTabs.current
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
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
