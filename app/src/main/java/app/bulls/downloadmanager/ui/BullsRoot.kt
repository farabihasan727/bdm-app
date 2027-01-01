package app.bulls.downloadmanager.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.download.TypeFilter
import app.bulls.downloadmanager.extractor.DownloadRequest
import app.bulls.downloadmanager.util.AppSharing
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The screens of the app. Settings and the tab switcher fill the whole screen, without the bottom bar. */
enum class Section(val hasBottomBar: Boolean) { BROWSER(true), LINK(true), DOWNLOADS(true), SETTINGS(false), TABS(false) }

/** Tells the activity whether a video may float over other apps, and its shape. */
data class VideoState(val canFloat: Boolean = false, val isWide: Boolean = true, val isOpen: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BullsRoot(
    section: Section,
    onSection: (Section) -> Unit,
    askPermission: () -> Unit,
    inPip: Boolean,
    onVideoState: (VideoState) -> Unit,
) {
    // The first frame waits for the saved theme, so the screen does not flash white.
    val saved by remember { Graph.settings.flow }.collectAsState(initial = null)
    val settings: AppSettings = saved ?: return
    val tabs = Graph.tabs
    // Which list the tab switcher shows. It starts with the kind of tab that is open.
    var incognitoList by remember { mutableStateOf(false) }
    val incognito = when (section) {
        Section.BROWSER -> tabs.current?.incognito == true
        Section.TABS -> incognitoList
        else -> false
    }

    val player = Graph.player
    val videoState = when {
        player.item != null && !player.isListening -> VideoState(player.isPlaying && player.item?.isSecret == false, player.isWide != false, isOpen = true)
        tabs.fullscreenView != null -> VideoState(tabs.current?.isPlaying == true, tabs.current?.isWideVideo != false, isOpen = true)
        else -> VideoState()
    }
    LaunchedEffect(videoState) { onVideoState(videoState) }
    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos {} } // The first screen comes first.
        tabs.warmUp()
    }
    val browserInFront = section == Section.BROWSER && (player.item == null || (player.isListening && !player.isExpanded)) && !Graph.vaultLock.isOpen && !Graph.passwordLock.isOpen
    LaunchedEffect(browserInFront) { tabs.setBrowserInFront(browserInFront) }

    BullsTheme(settings.theme, incognito) {
        // Private sound that goes on outside the vault shows no name, so there is nothing to hide.
        val vaultOpen = Graph.vaultLock.isOpen || (player.item?.isSecret == true && !player.isListening)
        SecureWindow(vaultOpen || Graph.passwordLock.isOpen || (incognito && settings.blockIncognitoScreenshots))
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
                if (answer == SnackbarResult.ActionPerformed) tabs.newTab(popup.url, popup.incognito)
            }
        }
        val closed = tabs.closedTab
        LaunchedEffect(closed) {
            if (closed != null) {
                val answer = snackbar.showSnackbar("Tab closed", "Undo", duration = SnackbarDuration.Short)
                if (answer == SnackbarResult.ActionPerformed) tabs.undoClose() else tabs.forgetClosed(closed)
            }
        }
        var askBattery by remember { mutableStateOf(false) }
        // Only the number: this screen must not be drawn again for every step of a running download.
        val activeCount by remember { Graph.downloads.active.map { it.size }.distinctUntilChanged() }.collectAsState(initial = 0)
        val add: (List<DownloadTask>) -> Unit = { list ->
            askPermission()
            Graph.downloads.addAll(list)
            if (!settings.batteryAsked && !Graph.device.mayRunFreely) askBattery = true
            tabs.message = if (list.size == 1) "Added to Downloads" else "${list.size} videos added to Downloads"
        }

        // Every single download passes through one question. While a link is being refreshed, the choice is its answer.
        var asked by remember { mutableStateOf<DownloadRequest?>(null) }
        val refresh = Graph.linkRefresh
        val ask: (DownloadRequest) -> Unit = { request ->
            val old = refresh.waiting
            if (old != null) refresh.submit(old, request.task) else asked = request
        }
        // A new screen must not repeat what an older one already showed.
        val seen = remember { refresh.continued }
        LaunchedEffect(refresh.continued) {
            if (refresh.continued > seen) {
                tabs.message = "The download continues with the new link"
                onSection(Section.DOWNLOADS)
            }
        }
        val linkFile = Graph.links.state.collectAsState().value.file
        LaunchedEffect(linkFile) {
            if (linkFile != null) {
                asked = linkFile
                Graph.links.fileTaken()
            }
        }

        val catcher = Graph.linkCatcher
        val inFront = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(inFront, settings.clipboardLinks) { if (inFront) catcher.onWindowFocused(settings.clipboardLinks) }
        val copied = catcher.offered
        LaunchedEffect(copied) {
            if (copied != null) {
                val answer = snackbar.showSnackbar("Link detected in clipboard — Download?", "Download", withDismissAction = true, duration = SnackbarDuration.Long)
                catcher.offered = null
                if (answer == SnackbarResult.ActionPerformed) {
                    onSection(Section.LINK)
                    Graph.links.fetch(copied, null, null)
                }
            }
        }

        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val activity = LocalActivity.current
        val bars = remember { HidingBars(scope, context.getSystemService(AccessibilityManager::class.java)) }
        val needsBars = !browserInFront || drawer.targetValue == DrawerValue.Open
        LaunchedEffect(needsBars) { bars.isInFront = !needsBars }
        var filter by rememberSaveable { mutableStateOf(TypeFilter.EVERYTHING) }
        var askExit by remember { mutableStateOf(false) }
        var showAbout by rememberSaveable { mutableStateOf(false) }
        var offered by remember { mutableIntStateOf(0) }
        var showUpdate by remember { mutableStateOf(false) }
        var isMenuOpen by remember { mutableStateOf(false) }
        var panel by remember { mutableStateOf(MenuPanel.NONE) }
        // Asks once about each new version, and never over a video, the vault or an open menu.
        val update = Graph.updater.found
        val mayAsk = browserInFront && tabs.fullscreenView == null && !drawer.isOpen && !showAbout && !isMenuOpen && panel == MenuPanel.NONE
        LaunchedEffect(update?.code, mayAsk) {
            if (update != null && mayAsk && update.code != settings.toldUpdate && update.code != offered) {
                offered = update.code
                showUpdate = true
                // Now and not when it is closed: whatever the user does with the window, it was the only time.
                Graph.scope.launch { Graph.settings.setToldUpdate(update.code) }
            }
        }
        val openUpdate: () -> Unit = {
            showUpdate = true
            if (Graph.updater.found == null) scope.launch { Graph.updater.check(quiet = false) }
        }
        val notice = Graph.updateNotice
        LaunchedEffect(notice.isWanted) {
            if (notice.isWanted) {
                notice.isWanted = false
                openUpdate()
            }
        }
        val showsMini = player.isListening && !(section == Section.BROWSER && tabs.current?.reader != null)
        val miniHeight = if (showsMini) miniPlayerHeight() else 0.dp
        val menu = MenuActions(isMenuOpen, { isMenuOpen = it }, onSection) { panel = it }
        val focus = LocalFocusManager.current
        val haptics = rememberHaptics()
        val goHome: () -> Unit = {
            // From another screen it leads back to the open page. Only on the page itself it leads to the start page.
            if (section == Section.BROWSER) {
                focus.clearFocus()
                tabs.goHome()
            } else {
                onSection(Section.BROWSER)
            }
        }
        val addTab: () -> Unit = {
            haptics.tick()
            focus.clearFocus()
            // An incognito tab leads only to incognito tabs, and a normal one only to normal ones.
            tabs.newTab(private = tabs.current?.incognito == true)
            onSection(Section.BROWSER)
        }
        val closeDrawer: () -> Unit = { scope.launch { drawer.close() } }

        ModalNavigationDrawer(
            drawerContent = {
                AppDrawer(
                    settings,
                    filter,
                    onFilter = {
                        filter = it
                        closeDrawer()
                        onSection(Section.DOWNLOADS)
                    },
                    onShare = {
                        closeDrawer()
                        tabs.message = "Preparing BDM.apk"
                        scope.launch { shareApp(context) }
                    },
                    onPasswords = {
                        closeDrawer()
                        Graph.passwordLock.open()
                    },
                    newVersion = Graph.updater.found?.version,
                    onUpdate = {
                        closeDrawer()
                        openUpdate()
                    },
                    onAbout = {
                        closeDrawer()
                        showAbout = true
                    },
                    onExit = {
                        closeDrawer()
                        if (activeCount > 0) askExit = true else leaveApp(activity)
                    },
                )
            },
            drawerState = drawer,
            // Only for closing. A swipe from the edge belongs to Android's Back gesture and to the web page.
            gesturesEnabled = drawer.isOpen,
        ) { Scaffold(
            // The browser lays itself out behind the bottom bar, because that goes away while a page is scrolled.
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (section.hasBottomBar) Column {
                    if (showsMini) MiniPlayer(Modifier.sinksIntoBottomBar(bars))
                    BottomBar(section, settings, activeCount, menu, goHome, addTab, Modifier.leavesDownwards(bars))
                }
            },
        ) { padding ->
            val direction = LocalLayoutDirection.current
            val bottom = padding.calculateBottomPadding()
            val around = PaddingValues(padding.calculateStartPadding(direction), padding.calculateTopPadding(), padding.calculateEndPadding(direction), 0.dp)
            Box(Modifier.fillMaxSize().padding(around).consumeWindowInsets(padding)) {
                AnimatedContent(
                    targetState = section,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = { sectionChange() },
                    label = "section",
                ) { shown -> if (shown == Section.BROWSER) {
                    BrowserScreen(
                        settings,
                        bars,
                        bottom,
                        miniHeight,
                        isMenuOpen || panel != MenuPanel.NONE,
                        onDownload = ask,
                        onBatch = add,
                        onTabs = {
                            // While the page is still on the screen: later there is nothing to take a picture of.
                            tabs.current?.let { tabs.thumbnails.capture(it) }
                            incognitoList = tabs.current?.incognito == true
                            onSection(Section.TABS)
                        },
                        onDrawer = { scope.launch { drawer.open() } },
                    )
                } else Box(Modifier.fillMaxSize().padding(bottom = bottom).windowInsetsPadding(WindowInsets.imeAnimationTarget)) { when (shown) {
                    Section.BROWSER -> Unit
                    Section.LINK -> LinkScreen(ask)
                    Section.DOWNLOADS -> DownloadsScreen(settings, filter, { filter = it }, askPermission, ask)
                    Section.SETTINGS -> SettingsScreen(settings) { onSection(Section.BROWSER) }
                    Section.TABS -> TabSwitcher(incognitoList, { incognitoList = it }) { onSection(Section.BROWSER) }
                } } }
            }
        } }
        // Settings and the tab switcher take care of Back themselves. Always there, so that it stays behind the handlers of
        // whatever lies over the screen, like the music player.
        BackHandler(enabled = section == Section.LINK || section == Section.DOWNLOADS) { onSection(Section.BROWSER) }
        val closePanel = { panel = MenuPanel.NONE }
        when (panel) {
            MenuPanel.NONE -> Unit
            MenuPanel.BOOKMARKS -> BookmarksSheet({ onSection(Section.BROWSER) }, closePanel)
            MenuPanel.HISTORY -> HistorySheet({ onSection(Section.BROWSER) }, closePanel)
            MenuPanel.CLEAR -> ClearDataDialog(closePanel)
        }
        // Made when the menu opens, so it comes before the Back of the page behind it.
        if (drawer.targetValue == DrawerValue.Open) BackHandler { closeDrawer() }
        tabs.fullscreenView?.let { FullscreenVideo(it, inPip) { tabs.exitFullscreen() } }
        if (showAbout) {
            AboutScreen(
                settings.checkUpdates,
                onOpen = { address ->
                    showAbout = false
                    onSection(Section.BROWSER)
                    tabs.newTab(address)
                },
            ) { showAbout = false }
        }
        if (Graph.vaultLock.isOpen) VaultScreen()
        if (Graph.passwordLock.isOpen) PasswordScreen(settings)
        if (player.item != null && !player.isListening) PlayerScreen(inPip, settings.subtitleSize)
        if (player.item != null && player.isListening && player.isExpanded) AudioPlayerScreen(askPermission)
        if (askExit) ExitDialog(activeCount) { askExit = false }
        if (showUpdate) UpdateDialog { showUpdate = false }
        if (askBattery) BatteryDialog { askBattery = false }
        asked?.let { request -> PreDownloadSheet(request, settings, { add(listOf(it)) }) { asked = null } }
        RefreshLinkDialogs { onSection(Section.BROWSER) }
        tabs.appLink?.let { AppLinkDialog(it) }
    }
}

private suspend fun shareApp(context: Context) {
    val share = AppSharing.intent(context)
    try {
        context.startActivity(share)
    } catch (_: ActivityNotFoundException) {
        Graph.tabs.message = "No app on this phone can share it."
    }
}

/**
 * The old screen is gone almost at once and the new one arrives quickly. The tab switcher grows out of the page and
 * shrinks back into it. A page itself only fades: it is drawn by Chrome, and changing its size would cost time.
 */
private fun AnimatedContentTransitionScope<Section>.sectionChange(): ContentTransform {
    val fade = fadeIn(tween(Motion.MEDIUM, easing = Motion.arrive))
    val enter = when (targetState) {
        Section.BROWSER -> fade
        Section.TABS -> fade + scaleIn(tween(Motion.MEDIUM, easing = Motion.arrive), initialScale = 1.06f)
        else -> fade + scaleIn(tween(Motion.MEDIUM, easing = Motion.arrive), initialScale = 0.97f)
    }
    val gone = fadeOut(tween(Motion.LEAVE))
    val exit = if (initialState == Section.TABS) gone + scaleOut(tween(Motion.SHORT), targetScale = 1.06f) else gone
    return enter togetherWith exit using null
}

/** Hides private pages from screenshots and the recent-apps preview. */
@Composable
private fun SecureWindow(enabled: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(enabled) {
        if (enabled) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (enabled) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
private fun BatteryDialog(close: () -> Unit) {
    val context = LocalContext.current
    val finish = {
        Graph.scope.launch { Graph.settings.setBatteryAsked() }
        close()
    }
    AlertDialog(
        onDismissRequest = finish,
        title = { Text("Keep downloading with the screen off?") },
        text = { Text("Android cuts the internet of sleeping apps to save battery. Allow BULL DOWNLOAD MANAGER to keep running, so long downloads do not stop. It uses power only while something is downloading.") },
        confirmButton = {
            TextButton(onClick = {
                finish()
                openBatteryQuestion(context)
            }) { Text("Allow") }
        },
        dismissButton = { TextButton(onClick = finish) { Text("Not now") } },
    )
}

fun openBatteryQuestion(context: Context) {
    try {
        context.startActivity(Graph.device.askToRunFreely())
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Graph.device.appSettings())
    }
}

@Composable
private fun AppLinkDialog(link: Uri) {
    val tabs = Graph.tabs
    AlertDialog(
        onDismissRequest = { tabs.appLink = null },
        title = { Text("Open another app?") },
        text = { Text("This page wants to leave the browser. If you did not ask for it, choose Stay.\n\n${link.toString().take(120)}") },
        confirmButton = {
            TextButton(onClick = {
                tabs.appLink = null
                tabs.openAppLink(link)
            }) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = { tabs.appLink = null }) { Text("Stay") } },
    )
}
