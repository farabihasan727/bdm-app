package app.bulls.downloadmanager.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.PageBars
import app.bulls.downloadmanager.browser.PageTheme
import app.bulls.downloadmanager.browser.PopupGuard
import app.bulls.downloadmanager.browser.TabManager
import app.bulls.downloadmanager.capture.PageShooter
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.util.hostOf
import app.bulls.downloadmanager.webapp.WebApp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private class ButtonHider : PageBars {
    var isHidden by mutableStateOf(false)
        private set
    override val mayHide get() = true
    // The button takes no room from the page. The tracker only wants to know whether something is hidden.
    override val gain get() = 1
    override val gained get() = if (isHidden) 1 else 0
    override val areAway get() = isHidden
    override fun hide() {
        isHidden = true
    }

    override fun show() {
        isHidden = false
    }
}

/** A web app: its page, and a small button that goes away while the user scrolls down. No bars of the browser. */
@Composable
fun WebAppScreen(app: WebApp, tabs: TabManager, onOpenInBrowser: (String, Boolean) -> Unit, onLeave: () -> Unit) {
    val saved by remember { Graph.settings.flow }.collectAsState(initial = null)
    val settings = saved ?: return
    val tab = tabs.current
    // The page closed itself.
    LaunchedEffect(tab, tab?.url, tab?.webView) { if (tab == null || (tab.url.isEmpty() && tab.webView == null && tab.pageStarts > 0)) onLeave() }
    if (tab == null) return

    CompositionLocalProvider(LocalTabs provides tabs) { BullsTheme(settings.look, false) {
        val snackbar = remember { SnackbarHostState() }
        val message = tabs.message
        LaunchedEffect(message) {
            if (message != null) {
                snackbar.showSnackbar(message)
                tabs.message = null
            }
        }
        val popup = tabs.blockedPopup
        LaunchedEffect(popup) {
            if (popup != null) {
                val answer = snackbar.showSnackbar("Pop-up blocked: ${hostOf(popup.url)}", "Open")
                tabs.blockedPopup = null
                if (answer == SnackbarResult.ActionPerformed) onOpenInBrowser(popup.url, false)
            }
        }
        LaunchedEffect(tab, tab.webView, tab.problem) {
            Graph.secureDns.awaitReady()
            Graph.extensions.awaitReady()
            tabs.ensureLoaded(tab)
        }

        val isDark = isDark(settings.look.mode)
        LaunchedEffect(settings.developer) { tabs.setDeveloper(settings.developer) }
        val scope = rememberCoroutineScope()
        val shooter = remember { PageShooter(scope, { Graph.shotScript }) { tabs.message = it } }
        var showShot by remember { mutableStateOf(false) }
        if (showShot) ScreenshotSheet(tab, shooter) { showShot = false }
        ShotHost(shooter)
        LaunchedEffect(isDark, settings.pageMode) { tabs.setPageTheme(PageTheme.of(settings.pageMode, isDark)) }
        var showMenu by remember { mutableStateOf(false) }
        var showSite by remember { mutableStateOf(false) }
        var isImmersive by rememberSaveable { mutableStateOf(false) }
        var asked by remember { mutableStateOf<DownloadRequest?>(null) }
        val context = LocalContext.current
        val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        val hider = remember(tab) { ButtonHider() }
        // A window that the page has opened, such as a sign-in, closes before the app does.
        val isExtra = tabs.tabs.size > 1
        BackHandler(isImmersive) { isImmersive = false }
        BackHandler(tab.canGoBack || isExtra || tabs.fullscreenView != null) { if (!tabs.stepBack() && isExtra) tabs.close(tab, canUndo = false) }
        HidePhoneBars(isImmersive, tabs.fullscreenView != null)

        val strip = if (app.color != 0) Color(app.color) else MaterialTheme.colorScheme.background
        val pageColor = MaterialTheme.colorScheme.background
        val activity = LocalActivity.current
        LaunchedEffect(strip, pageColor) {
            val window = activity?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = needsDarkSymbols(strip)
                isAppearanceLightNavigationBars = needsDarkSymbols(pageColor)
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = pageColor,
        ) { padding ->
            Column(Modifier.fillMaxSize().consumeWindowInsets(padding).padding(bottom = padding.calculateBottomPadding()).imePadding()) {
                Spacer(Modifier.fillMaxWidth().height(padding.calculateTopPadding()).background(strip))
                val isAway = tab.pageHost.isNotEmpty() && !PopupGuard.sameSite(tab.pageHost, hostOf(app.url))
                AnimatedVisibility(isAway || isExtra) {
                    AwayBar(tab, { if (isExtra) tabs.close(tab, canUndo = false) else tabs.load(app.url) }) { tabs.shareAddress(tab)?.let { onOpenInBrowser(it, false) } }
                }
                tab.find?.let { find -> Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) { FindBar(tab, find) } }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(tab.id) { PageView(tab, hider) }
                    tab.problem?.let { PageProblemScreen(tab, it) }
                    PageProgress(tab, Modifier.align(Alignment.TopCenter))
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { LoginPrompts(tab) }
                    FloatingMenuButton(app, hider.isHidden && !showMenu) { showMenu = true }
                }
            }
        }

        if (showMenu) WebAppMenu(
            app.name,
            listOf(
                Tool("Start", R.drawable.ic_home) { tabs.load(app.url) },
                Tool("Reload", R.drawable.ic_refresh) { tabs.reload(tab) },
                Tool("Forward", R.drawable.ic_forward) { if (tab.canGoForward) tab.webView?.goForward() else tabs.message = "There is no next page" },
                Tool("Find in page", R.drawable.ic_search) { tabs.startFind(tab) },
                Tool("Screenshot", R.drawable.ic_screenshot) { showShot = true },
                Tool("Share", R.drawable.ic_share) { sharePage(context, tab, tabs) },
                Tool("Immersive", R.drawable.ic_fullscreen, isImmersive) { isImmersive = !isImmersive },
                Tool("Desktop site", R.drawable.ic_desktop, tab.desktopMode) { tabs.setDesktopMode(tab, !tab.desktopMode) },
                Tool("This site", R.drawable.ic_tune, !Graph.sites.of(false).isUsual(tab.pageHost)) { showSite = true },
                Tool("In browser", R.drawable.ic_globe) { tabs.shareAddress(tab)?.let { onOpenInBrowser(it, false) } },
            ),
        ) { showMenu = false }
        if (showSite) SiteSheet(tab, settings.adBlock, null) { showSite = false }
        PageDialogs(tab) { asked = DownloadRequest(it, null) }
        asked?.let { request ->
            PreDownloadSheet(request, settings, {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                Graph.downloads.addAll(listOf(it))
                tabs.message = "Added to the downloads of Bull Browser Beta"
            }) { asked = null }
        }
        tabs.appLink?.let { AppLinkDialog(it) }
        tabs.fullscreenView?.let { FullscreenVideo(it, false) { tabs.exitFullscreen() } }
    } }
}

/** Shown while the window is on another site, so nobody takes that for the app. */
@Composable
private fun AwayBar(tab: BrowserTab, onClose: () -> Unit, onOpen: () -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIconButton(R.drawable.ic_close, "Back to the app", onClick = onClose)
        Text(tab.pageHost.removePrefix("www."), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        AppIconButton(R.drawable.ic_globe, "Open in Bull Browser Beta", onClick = onOpen)
    }
}

/** Can be dragged along both edges, out of the way of the buttons of the site. Where it is left, it stays. */
@Composable
private fun BoxScope.FloatingMenuButton(app: WebApp, isHidden: Boolean, onClick: () -> Unit) = BoxWithConstraints(Modifier.matchParentSize()) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val side = with(density) { 48.dp.toPx() }
    val margin = with(density) { 8.dp.toPx() }
    val right = constraints.maxWidth - side - margin
    val lowest = (constraints.maxHeight - side - margin).coerceAtLeast(margin)
    val x = remember { Animatable(if (app.buttonLeft) margin else right) }
    val y = remember { Animatable((lowest * app.buttonHeight / 100f).coerceIn(margin, lowest)) }
    LaunchedEffect(right, lowest) {
        x.snapTo(if (x.value < right / 2) margin else right)
        y.snapTo(y.value.coerceIn(margin, lowest))
    }
    val seen by animateFloatAsState(if (isHidden) 0f else 1f, tween(Motion.time(Motion.MEDIUM)), label = "button")
    val limits = rememberUpdatedState(right to lowest)
    if (seen > 0f) Surface(
        onClick = onClick,
        modifier = Modifier.graphicsLayer {
            translationX = x.value
            translationY = y.value
            alpha = seen
            scaleX = 0.7f + 0.3f * seen
            scaleY = scaleX
        }.size(48.dp).padding(4.dp).pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = {
                    val (edge, low) = limits.value
                    val isLeft = x.value < edge / 2
                    haptics.tick()
                    scope.launch { x.animateTo(if (isLeft) margin else edge, Motion.lively()) }
                    val moved = app.copy(buttonLeft = isLeft, buttonHeight = (y.value * 100 / low).roundToInt().coerceIn(0, 100))
                    // Only if it is still in the list: moving the button must not bring a removed app back.
                    Graph.scope.launch { Graph.settings.setWebApps { all -> all.map { if (it.id == app.id) it.copy(buttonLeft = moved.buttonLeft, buttonHeight = moved.buttonHeight) else it } } }
                },
            ) { change, by ->
                change.consume()
                val (edge, low) = limits.value
                scope.launch {
                    x.snapTo((x.value + by.x).coerceIn(margin, edge))
                    y.snapTo((y.value + by.y).coerceIn(margin, low))
                }
            }
        },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 3.dp,
    ) { Box(contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_more, "Menu of ${app.name}", size = 20.dp) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebAppMenu(title: String, tools: List<Tool>, close: () -> Unit) = DockTheme(false) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            Text(title, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tools(tools, close)
        }
    }
}
