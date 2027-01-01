package app.bulls.downloadmanager.ui

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.TabGroups
import app.bulls.downloadmanager.browser.TabSwipe
import app.bulls.downloadmanager.data.BarItem
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.data.MotionStyle
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.launch

/** Also the height of what stands in the place of the bar for a moment. */
internal val ONE_ROW = 56.dp
private val TWO_ROWS = 110.dp

/** On narrower phones the name of the site needs the place of the reload button, if it shares its row with others. */
private val ROOM_FOR_RELOAD = 380.dp

/** A phone held sideways has no height to give away, so there the bar always has one row. */
@Composable
fun hasOneRow(controls: Controls): Boolean = controls.isCompact || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

@Composable
fun barHeight(controls: Controls): Dp = (if (hasOneRow(controls)) ONE_ROW else TWO_ROWS) * (LocalLook.current.glass.size / 100f)

/** The address of the page, and the buttons around it or below it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserBar(
    tab: BrowserTab,
    typing: AddressTyping,
    controls: Controls,
    slide: TabSlide,
    activeDownloads: Int,
    /** True while the address is being edited. */
    onBusy: (Boolean) -> Unit,
    onAct: (GestureAction) -> Unit,
    onDrawer: () -> Unit,
    onSearch: (String) -> Unit,
    /** Holding the address asks for another search engine. */
    onEngine: () -> Unit,
) {
    val tabs = Graph.tabs
    val focus = LocalFocusManager.current
    val editing = typing.isOpen
    // Changes twice for each page, not with every step of the progress.
    val isLoading by remember(tab) { derivedStateOf { tab.progress in 1..99 } }
    val shown = if (editing) typing.value else TextFieldValue(nameOf(tab))
    // Back ends the typing before it leaves the page. So does closing the keyboard, or the buttons would stay away.
    BackHandler(enabled = editing) { focus.clearFocus() }
    val hasKeyboard = WindowInsets.isImeVisible
    var hadKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(editing, hasKeyboard, typing.removing) {
        // A question on the screen sends the keyboard away too. That is not "Back".
        if (editing && hadKeyboard && !hasKeyboard && typing.removing == null) focus.clearFocus()
        hadKeyboard = editing && hasKeyboard
    }
    LaunchedEffect(editing) { onBusy(editing) }
    // What was typed for one tab has no business in another.
    LaunchedEffect(tab) { if (editing) focus.clearFocus() }
    val field = remember { FocusRequester() }
    LaunchedEffect(tabs.wantsTyping) {
        if (tabs.wantsTyping) field.requestFocus()
        tabs.wantsTyping = false
    }
    val haptics = rememberHaptics()
    val swipe = rememberUpdatedState(
        SwipeTabs(
            isEnabled = { !typing.isOpen && controls.swipeTabs },
            neighbour = { dx -> tabs.current?.let { TabSwipe.neighbour(TabGroups.inOrder(tabs.tabs, controls.groupTabs), it, dx) } },
            change = { next -> tabs.current?.let { slide.change(it, next, tabs::select) } },
            tick = haptics::tick,
        ),
    )

    val isWide = !hasOneRow(controls)
    val floats = controls.addressAtBottom
    val isAlone = floats && isWide
    val size = LocalLook.current.glass.size / 100f
    val hasSite = !editing && tab.url.isNotEmpty() && tab.pageHost.isNotEmpty()
    val window = LocalWindowInfo.current.containerSize
    val hasReload = BarItem.RELOAD !in controls.bar && (isWide || with(LocalDensity.current) { window.width.toDp() } >= ROOM_FOR_RELOAD)
    val scope = rememberCoroutineScope()
    val follow = remember { Animatable(0f) }
    val act = rememberUpdatedState(onAct)
    val now = rememberUpdatedState(controls)

    val address = @Composable { place: Modifier ->
        val letters = if (isWide) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Box(place.onSizeChanged { slide.width = it.width.toFloat() }.clip(barShape()).swipeTabs(slide) { swipe.value }) {
            slide.other?.let { OtherAddress(it, letters, isWide, isAlone, Modifier.graphicsLayer { translationX = slide.otherShift }) }
            BasicTextField(
                value = shown,
                onValueChange = typing::change,
                modifier = Modifier.fillMaxSize().graphicsLayer { translationX = slide.shift }.focusRequester(field)
                    .focusOnlyWhenTouched { typing.isOpen || tabs.wantsTyping }.onFocusChanged { state ->
                    if (!state.isFocused) typing.end() else if (!typing.isOpen) typing.begin(tab.url, nameOf(tab))
                },
                singleLine = true,
                textStyle = letters.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = if (isWide && !editing) TextAlign.Center else TextAlign.Start),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = {
                    onSearch(typing.value.text)
                }),
                decorationBox = { input ->
                    Row(Modifier.fillMaxSize().addressField(isAlone), verticalAlignment = Alignment.CenterVertically) {
                        // Both ends are equally wide, so the name of the site stands in the middle.
                        if (hasSite) SiteButton(tab) { onAct(GestureAction.SITE) }
                        else Box(Modifier.width(42.dp), contentAlignment = Alignment.Center) {
                            if (tab.incognito) AppIcon(R.drawable.ic_incognito, "Incognito tab", size = 20.dp, tint = quiet) else AppIcon(R.drawable.ic_search, null, size = 20.dp, tint = quiet)
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart, propagateMinConstraints = true) {
                            if (shown.text.isEmpty()) {
                                Text("Search or type a link", Modifier.fillMaxWidth(), style = letters, color = quiet, textAlign = if (isWide && !editing) TextAlign.Center else TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            input()
                        }
                        when {
                            editing -> SlimIconButton(R.drawable.ic_close, "Clear", width = 42.dp) { typing.clear() }
                            tab.url.isNotEmpty() && hasReload ->
                                if (isLoading) SlimIconButton(R.drawable.ic_close, "Stop loading", width = 42.dp) { tabs.stopLoading(tab) }
                                else SlimIconButton(R.drawable.ic_refresh, "Reload", width = 42.dp) { tabs.reload(tab) }
                            else -> Spacer(Modifier.width(if (isWide) 42.dp else 8.dp))
                        }
                    }
                },
            )
            // Between the two small buttons. Once the field is open, it has the touches for itself.
            if (!editing) Box(
                Modifier.matchParentSize().padding(start = 42.dp, end = if (isWide || hasReload) 42.dp else 8.dp)
                    .combinedClickable(
                        remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Search or type a link",
                        onLongClickLabel = "Choose the search engine",
                        onLongClick = {
                            haptics.confirm()
                            onEngine()
                        },
                    ) { tabs.wantsTyping = true },
            )
        }
    }

    val button = @Composable { item: BarItem ->
        val width = if (isWide) 48.dp else 40.dp
        val hasPage = tab.url.isNotEmpty()
        when (item) {
            BarItem.ADDRESS -> Unit
            BarItem.MENU -> BusyButton(item, activeDownloads, width) { onDrawer() }
            BarItem.HOME -> BarButton(item, width) { onAct(GestureAction.HOME) }
            BarItem.BACK -> BarButton(item, width, hasPage) { onAct(GestureAction.BACK) }
            BarItem.FORWARD -> BarButton(item, width, tab.canGoForward) { onAct(GestureAction.FORWARD) }
            BarItem.RELOAD ->
                if (isLoading && hasPage) SlimIconButton(R.drawable.ic_close, "Stop loading", width = width) { tabs.stopLoading(tab) }
                else BarButton(item, width, hasPage) { tabs.reload(tab) }
            BarItem.NEW_TAB -> if (isWide) NewTabOrb(size) { onAct(GestureAction.NEW_TAB) } else BarButton(item, width) { onAct(GestureAction.NEW_TAB) }
            BarItem.BOOKMARKS -> BarButton(item, width) { onAct(GestureAction.BOOKMARKS) }
            BarItem.READER -> BarButton(item, width, hasPage) { onAct(GestureAction.READER) }
            BarItem.IMMERSIVE -> BarButton(item, width, hasPage) { onAct(GestureAction.IMMERSIVE) }
            BarItem.FIND -> BarButton(item, width, hasPage) { onAct(GestureAction.FIND) }
            BarItem.SCREENSHOT -> BarButton(item, width, hasPage) { onAct(GestureAction.SCREENSHOT) }
            BarItem.SHARE -> BarButton(item, width, hasPage) { onAct(GestureAction.SHARE) }
            BarItem.TABS -> Box(
                Modifier.size(width, 48.dp).clip(CircleShape).combinedClickable(
                    onClickLabel = "Show tabs",
                    role = Role.Button,
                    onLongClickLabel = controls.holdTabs.label,
                    onLongClick = {
                        haptics.confirm()
                        onAct(controls.holdTabs)
                    },
                ) { onAct(GestureAction.ALL_TABS) },
                contentAlignment = Alignment.Center,
            ) { TabCount(tabs.tabs.size) }
            BarItem.MORE -> BusyButton(item, if (BarItem.MENU in (if (isWide) controls.bar else controls.compactRow)) 0 else activeDownloads, width) { onAct(GestureAction.MENU) }
        }
    }

    val swipes = Modifier.fillMaxWidth()
        .swipeUpOrDown(
            isEnabled = { !editing },
            onDrag = { way -> scope.launch { if (way == 0f) follow.animateTo(0f, Motion.lively()) else follow.snapTo((way / 5).coerceIn(-24f, 24f)) } },
            onSwipe = { way ->
                val action = now.value.actionFor(way)
                if (action != GestureAction.NOTHING) haptics.tick()
                act.value(action)
            },
        )
        .graphicsLayer { translationY = follow.value }

    if (isWide) Column(swipes.padding(horizontal = 12.dp).padding(top = if (floats) 4.dp else 8.dp, bottom = if (floats) 8.dp else 4.dp).wrapContentWidth().widthIn(max = 640.dp)) {
        address(Modifier.fillMaxWidth().height(42.dp * size))
        // While the address is being edited, the page needs the room of the buttons more. It gets it in one step, not in many.
        AnimatedVisibility(!editing, enter = fadeIn(tween(Motion.MEDIUM)), exit = ExitTransition.None) {
            val tray = if (floats) Modifier.floatingPane(barShape()) else LocalGlass.current?.let { Modifier.glassPane(barShape(), it, MaterialTheme.colorScheme.surfaceContainerHigh) } ?: Modifier
            Row(Modifier.padding(top = 6.dp).fillMaxWidth().height(48.dp * size).then(tray).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                controls.buttons.forEach { key(it) { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { button(it) } } }
            }
        }
    } else Row((if (floats) swipes.padding(start = 10.dp, end = 10.dp, bottom = 6.dp).wrapContentWidth().widthIn(max = 640.dp) else swipes).height(ONE_ROW * size - if (floats) 6.dp else 0.dp).then(if (floats) Modifier.floatingPane(barShape()) else Modifier).padding(horizontal = if (floats) 6.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) {
        controls.compactRow.forEach { item ->
            key(item) {
                if (item == BarItem.ADDRESS) address(Modifier.weight(1f).height(40.dp * size))
                else AnimatedVisibility(!editing, enter = fadeIn(tween(Motion.SHORT)) + expandHorizontally(tween(Motion.SHORT)), exit = fadeOut(tween(Motion.LEAVE)) + shrinkHorizontally(tween(Motion.SHORT))) { button(item) }
            }
        }
    }
}

@Composable
private fun BarButton(item: BarItem, width: Dp, isEnabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    IconButton(onClick, Modifier.size(width, 48.dp), isEnabled, interactionSource = touch) { AppIcon(item.icon, item.label, Modifier.givesWay(touch), 23.dp) }
}

/** The one button that stands out, in the colour of the user and with a little light around it. */
@Composable
internal fun NewTabOrb(size: Float, /** Null in a mere picture of the bar. */ onClick: (() -> Unit)?) {
    val touch = remember { MutableInteractionSource() }
    val color = MaterialTheme.colorScheme.primary
    val style = LocalGlass.current
    val shape = barShape()
    Box(Modifier.size(52.dp, 48.dp).then(if (onClick != null) Modifier.clickable(touch, indication = null, role = Role.Button, onClick = onClick) else Modifier), contentAlignment = Alignment.Center) {
        Box(
            Modifier.givesWay(touch).size(50.dp * size, 36.dp * size)
                .drawBehind {
                    val reach = this.size.width * 0.8f
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent), center, reach), reach)
                }
                .then(if (style != null) Modifier.glassPane(shape, GlassStyle(style.glass.copy(clear = 0), style.base), color) else Modifier.background(color, shape)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(R.drawable.ic_add, "New tab", size = 24.dp, tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

/** In an incognito tab it keeps the sign of incognito. In colour, something was chosen for this site. */
@Composable
private fun SiteButton(tab: BrowserTab, onClick: () -> Unit) {
    val isUsual = Graph.sites.of(tab.incognito).isUsual(tab.pageHost)
    SlimIconButton(
        if (tab.incognito) R.drawable.ic_incognito else R.drawable.ic_tune,
        if (tab.incognito) "Incognito tab, controls for this site" else "Controls for this site",
        tint = if (isUsual) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        width = 42.dp,
        onClick = onClick,
    )
}

/** The downloads are in the side menu, so its button shows how many run. A new one makes it hop, and the eye finds the place where it went. */
@Composable
private fun BusyButton(item: BarItem, activeDownloads: Int, width: Dp, onClick: () -> Unit) {
    val hop = remember { Animatable(0f) }
    var before by remember { mutableIntStateOf(activeDownloads) }
    LaunchedEffect(activeDownloads) {
        val isNew = activeDownloads > before
        before = activeDownloads
        if (isNew && Motion.style != MotionStyle.OFF) {
            hop.snapTo(-1f)
            hop.animateTo(0f, Motion.lively())
        }
    }
    Box(Modifier.graphicsLayer { translationY = hop.value * 14.dp.toPx() }) {
        BarButton(item, width, onClick = onClick)
        if (activeDownloads > 0) Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 2.dp), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary) { Text("$activeDownloads") }
    }
}

/** What the address bar says while nobody edits it. */
private fun nameOf(tab: BrowserTab): String = if (tab.url.isEmpty()) "" else hostOf(tab.url).removePrefix("www.")

/** The address of the neighbouring tab while it slides in or out. It looks like the real field, but cannot be used. */
@Composable
private fun OtherAddress(tab: BrowserTab, letters: TextStyle, isCentred: Boolean, isAlone: Boolean, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxSize().addressField(isAlone), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(42.dp), contentAlignment = Alignment.Center) {
            AppIcon(if (tab.incognito) R.drawable.ic_incognito else if (tab.url.isEmpty()) R.drawable.ic_search else R.drawable.ic_tune, null, size = 20.dp, tint = quiet)
        }
        Text(
            nameOf(tab).ifEmpty { "Search or type a link" },
            Modifier.weight(1f),
            style = letters,
            color = if (tab.url.isEmpty()) quiet else MaterialTheme.colorScheme.onSurface,
            textAlign = if (isCentred) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(42.dp))
    }
}
