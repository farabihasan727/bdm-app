package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.StartSites
import app.bulls.downloadmanager.browser.TabGroup
import app.bulls.downloadmanager.browser.TabGroups
import app.bulls.downloadmanager.browser.matches
import app.bulls.downloadmanager.data.Controls
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/** All open tabs as pictures, two in a row on a phone. [incognito] says which of the two lists is shown. */
@Composable
fun TabSwitcher(incognito: Boolean, saved: Controls, onIncognito: (Boolean) -> Unit, onClose: () -> Unit) {
    val tabs = Graph.tabs
    val haptics = rememberHaptics()
    var search by remember { mutableStateOf("") }
    val listed = tabs.tabs.filter { it.incognito == incognito }
    val shown = listed.filter { it.matches(search) }
    val add: (Boolean) -> Unit = { private -> if (tabs.newTab(private = private) != null) onClose() }

    BackHandler { onClose() }
    Column(Modifier.fillMaxSize()) {
        SwitcherHeader(incognito, listed.size, saved, onIncognito, add)
        SearchField(search) { search = it }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        when {
            listed.isEmpty() && incognito -> EmptyState(
                R.drawable.ic_incognito,
                "No incognito tabs",
                "Pages you open in incognito are not kept in history. Press + to open one.",
            )
            listed.isEmpty() -> EmptyState(R.drawable.ic_globe, "No open tabs", "Press + to open one.")
            shown.isEmpty() -> EmptyState(R.drawable.ic_search, "No tab found", "No open tab has this text in its title or address.")
            // Each list keeps its own scroll position and starts at the tab that is open.
            else -> key(incognito) {
                // Found tabs are never hidden in a stack.
                val isGrouped = Graph.controlsEditor.current(saved).groupTabs && search.isBlank()
                // The stack of the open tab is open from the beginning, so that tab can be seen.
                var openSite by remember { mutableStateOf(tabs.current?.let { TabGroups.siteOf(it.url) }.orEmpty()) }
                var closing by remember { mutableStateOf<TabGroup<BrowserTab>?>(null) }
                // Normal tabs come back with "Undo", so nobody has to be asked. Incognito tabs are gone for good.
                val close: (TabGroup<BrowserTab>) -> Unit = { group ->
                    if (group.tabs.any { it.incognito }) closing = group else {
                        haptics.confirm()
                        tabs.closeTogether(group.tabs)
                    }
                }
                val groups = if (isGrouped) TabGroups.of(shown) { it.url } else shown.map { TabGroup("", listOf(it)) }
                val places = groups.flatMap { group ->
                    when {
                        !group.isStack -> listOf(Place.One(group.tabs[0]))
                        group.site != openSite -> listOf(Place.Stack(group))
                        else -> listOf(Place.Head(group)) + group.tabs.map { Place.One(it) } + Place.End(group.site)
                    }
                }
                val first = remember {
                    val open = places.indexOfFirst { (it as? Place.One)?.tab == tabs.current }.coerceAtLeast(0)
                    // With the name of its stack, unless the tab is too far below it.
                    val head = places.take(open).indexOfLast { it is Place.Head }
                    if (head >= 0 && open - head <= 2 && places.subList(head, open).none { it is Place.End }) head else open
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    modifier = Modifier.fillMaxSize(),
                    state = rememberLazyGridState(first),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        places,
                        key = { it.key },
                        span = { GridItemSpan(if (it is Place.Head || it is Place.End) maxLineSpan else 1) },
                        contentType = { it::class },
                    ) { place ->
                        val moves = Modifier.animateItem(tween(Motion.SHORT), tween(Motion.MEDIUM), tween(Motion.SHORT))
                        when (place) {
                            is Place.One -> TabCard(
                                place.tab,
                                isCurrent = place.tab == tabs.current,
                                onOpen = {
                                    tabs.select(place.tab)
                                    onClose()
                                },
                                onCloseTab = {
                                    haptics.tick()
                                    tabs.close(place.tab)
                                },
                                modifier = moves,
                            )
                            is Place.Stack -> StackCard(place.group, isCurrent = tabs.current in place.group.tabs, { openSite = place.group.site }, { close(place.group) }, moves)
                            is Place.Head -> StackHead(place.group, { openSite = "" }, { close(place.group) }, moves)
                            is Place.End -> HorizontalDivider(moves, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
                closing?.let { group ->
                    AlertDialog(
                        onDismissRequest = { closing = null },
                        title = { Text("Close ${group.tabs.size} tabs of ${group.site}?") },
                        text = { Text("Their pages and sign-ins are deleted. Your other tabs stay open.") },
                        confirmButton = {
                            TextButton(onClick = {
                                closing = null
                                haptics.confirm()
                                tabs.closeTogether(group.tabs)
                            }) { Text("Close") }
                        },
                        dismissButton = { TextButton(onClick = { closing = null }) { Text("Cancel") } },
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitcherHeader(incognito: Boolean, count: Int, saved: Controls, onIncognito: (Boolean) -> Unit, onNewTab: (Boolean) -> Unit) {
    val tabs = Graph.tabs
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()

    Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp)) {
        Surface(
            onClick = { onNewTab(incognito) },
            modifier = Modifier.align(Alignment.CenterStart).size(48.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primary,
        ) {
            Box(contentAlignment = Alignment.Center) {
                AppIcon(R.drawable.ic_add, if (incognito) "New incognito tab" else "New tab", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Row(
            Modifier.align(Alignment.Center)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.large)
                .padding(4.dp)
                .selectableGroup(),
        ) {
            val normalCount = tabs.tabs.count { !it.incognito }
            Segment("Normal tabs, $normalCount open", !incognito, { onIncognito(false) }) { TabCount(normalCount) }
            Segment("Incognito tabs, ${tabs.tabs.size - normalCount} open", incognito, { onIncognito(true) }) {
                AppIcon(R.drawable.ic_incognito, null, size = 22.dp)
            }
        }
        Box(Modifier.align(Alignment.CenterEnd)) {
            AppIconButton(R.drawable.ic_more, "Menu") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    text = { Text("New tab") },
                    onClick = {
                        menu = false
                        onNewTab(false)
                    },
                    leadingIcon = { AppIcon(R.drawable.ic_add, null) },
                )
                DropdownMenuItem(
                    text = { Text("New incognito tab") },
                    onClick = {
                        menu = false
                        onNewTab(true)
                    },
                    leadingIcon = { AppIcon(R.drawable.ic_incognito, null) },
                )
                val editor = Graph.controlsEditor
                val controls = editor.current(saved)
                DropdownMenuItem(
                    text = { Text("Stack by website") },
                    onClick = {
                        menu = false
                        editor.keep(saved, controls.copy(groupTabs = !controls.groupTabs))
                        editor.forgetSteps()
                    },
                    leadingIcon = { AppIcon(R.drawable.ic_apps, null) },
                    trailingIcon = { Checkbox(controls.groupTabs, onCheckedChange = null) },
                )
                DropdownMenuItem(
                    text = { Text(if (incognito) "Close incognito tabs" else "Close all tabs") },
                    onClick = {
                        menu = false
                        if (incognito) confirm = true else {
                            haptics.confirm()
                            tabs.closeAll(private = false)
                        }
                    },
                    leadingIcon = { AppIcon(R.drawable.ic_close, null) },
                    enabled = count > 0,
                )
            }
        }
    }

    if (confirm) {
        val kind = "incognito tab"
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (count == 1) "Close 1 $kind?" else "Close $count ${kind}s?") },
            text = { Text("Their pages and sign-ins are deleted. Your normal tabs stay open.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    haptics.confirm()
                    tabs.closeAll(private = true)
                }) { Text("Close") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        Modifier.size(width = 56.dp, height = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
private fun SearchField(text: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    BasicTextField(
        value = text,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp).height(48.dp),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.pill).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text("Search your tabs", style = MaterialTheme.typography.bodyLarge, color = quiet, maxLines = 1)
                    field()
                }
                if (text.isNotEmpty()) SlimIconButton(R.drawable.ic_close, "Clear search") { onChange("") }
            }
        },
    )
}

@Composable
private fun TabCard(tab: BrowserTab, isCurrent: Boolean, onOpen: () -> Unit, onCloseTab: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val frame = if (isCurrent) colors.primary else colors.surfaceContainerHighest
    val onFrame = if (isCurrent) colors.onPrimary else colors.onSurface
    val title = tab.title.ifBlank { tab.url }.ifBlank { "New tab" }

    // Swiping far enough, or flicking, to either side closes the tab.
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    val drag = rememberDraggableState { change -> scope.launch { offset.snapTo(offset.value + change) } }

    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.7f
            }
            .draggable(drag, Orientation.Horizontal, onDragStopped = { speed ->
                val flicked = abs(speed) > 1500 && sign(speed) == sign(offset.value)
                if (flicked || abs(offset.value) > width * 0.4f) {
                    offset.animateTo(width * 1.2f * sign(offset.value), tween(Motion.SHORT))
                    onCloseTab()
                } else {
                    offset.animateTo(0f)
                }
            })
            .clip(MaterialTheme.shapes.large)
            .background(frame)
            .selectable(selected = isCurrent, onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(tab, onFrame)
            Text(
                title,
                Modifier.weight(1f).padding(start = 8.dp),
                color = onFrame,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SlimIconButton(R.drawable.ic_close, "Close $title", tint = onFrame) { onCloseTab() }
        }
        Box(
            Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                .fillMaxWidth()
                .aspectRatio(0.86f)
                .clip(MaterialTheme.shapes.medium)
                .background(colors.surfaceContainerLow),
        ) { TabPreview(tab) }
    }
}

/** What can stand in the overview. */
private sealed interface Place {
    val key: Any

    class One(val tab: BrowserTab) : Place { override val key get() = tab.id }
    class Stack(val group: TabGroup<BrowserTab>) : Place { override val key get() = "stack ${group.site}" }
    class Head(val group: TabGroup<BrowserTab>) : Place { override val key get() = "head ${group.site}" }
    class End(site: String) : Place { override val key = "end $site" }
}

@Composable
private fun SiteIcon(tab: BrowserTab, tint: Color) {
    val icon by produceState(tab.icon, tab, tab.icon, tab.url) { value = Graph.tabs.thumbnails.loadIcon(tab) }
    val picture = icon
    if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.size(18.dp).clip(MaterialTheme.shapes.extraSmall))
    else AppIcon(if (tab.incognito) R.drawable.ic_incognito else R.drawable.ic_globe, null, size = 18.dp, tint = tint)
}

/** Several tabs of one website. The first four look out of it. */
@Composable
private fun StackCard(group: TabGroup<BrowserTab>, isCurrent: Boolean, onOpen: () -> Unit, onCloseAll: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val frame = if (isCurrent) colors.primary else colors.surfaceContainerHighest
    val onFrame = if (isCurrent) colors.onPrimary else colors.onSurface
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(frame)
            .clickable(onClickLabel = "Open the stack", role = Role.Button, onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(group.tabs[0], onFrame)
            Text(
                "${StartSites.nameOf(group.site)} (${group.tabs.size})",
                Modifier.weight(1f).padding(start = 8.dp),
                color = onFrame,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SlimIconButton(R.drawable.ic_close, "Close all tabs of ${group.site}", tint = onFrame, onClick = onCloseAll)
        }
        Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp).fillMaxWidth().aspectRatio(0.86f), Arrangement.spacedBy(4.dp)) {
            repeat(2) { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                    repeat(2) { column ->
                        val at = row * 2 + column
                        Box(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerLow), contentAlignment = Alignment.Center) {
                            val more = group.tabs.size - 3
                            if (at == 3 && more > 1) Text("+$more", style = MaterialTheme.typography.titleMedium)
                            else group.tabs.getOrNull(at)?.let { TabPreview(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StackHead(group: TabGroup<BrowserTab>, onFold: () -> Unit, onCloseAll: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Fold", role = Role.Button, onClick = onFold).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(group.tabs[0], MaterialTheme.colorScheme.onSurface)
        Text("${StartSites.nameOf(group.site)} (${group.tabs.size})", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SlimIconButton(R.drawable.ic_up, "Fold the tabs of ${group.site}", onClick = onFold)
        SlimIconButton(R.drawable.ic_close, "Close all tabs of ${group.site}", onClick = onCloseAll)
    }
}

@Composable
private fun TabPreview(tab: BrowserTab) {
    val thumbnails = Graph.tabs.thumbnails
    val picture by produceState(thumbnails.inMemory(tab), tab, tab.pictureNumber, tab.url) { value = thumbnails.load(tab) }
    val shown = picture
    when {
        // Pictures of private pages are never taken.
        tab.incognito -> Placeholder { AppIcon(R.drawable.ic_incognito, null, size = 48.dp, tint = MaterialTheme.colorScheme.primary) }
        tab.url.isEmpty() -> Placeholder { Image(painterResource(R.drawable.logo), null, Modifier.size(72.dp)) }
        shown != null -> Image(
            remember(shown) { shown.asImageBitmap() },
            null,
            Modifier.fillMaxSize(),
            alignment = Alignment.TopCenter,
            contentScale = ContentScale.Crop,
        )
        else -> Skeleton()
    }
}

@Composable
private fun Placeholder(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/** For a page that has not been on the screen since its picture was lost. */
@Composable
private fun Skeleton() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        val bar = MaterialTheme.colorScheme.surfaceContainerHighest
        repeat(2) { Box(Modifier.fillMaxWidth().height(22.dp).background(bar, MaterialTheme.shapes.extraSmall)) }
        Box(Modifier.width(72.dp).height(22.dp).background(bar, MaterialTheme.shapes.extraSmall))
    }
}
