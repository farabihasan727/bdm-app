package app.bulls.downloadmanager.ui

import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.BrowserWebView
import app.bulls.downloadmanager.browser.PageBars
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The address bar, which goes away while the user scrolls down a page.
 *
 * While it moves, only a picture on the graphics chip moves. The page gets its new height exactly once: before the bar
 * leaves, behind it, or after it has come back. So the page is not laid out again with every step, and no empty strip
 * appears where the bar was.
 */
@Stable
class HidingBars(private val scope: CoroutineScope, private val accessibility: AccessibilityManager?) : PageBars {
    /** 0 when both bars are there, 1 when both are gone. */
    var hidden by mutableFloatStateOf(0f)
        private set

    /** True while the page has the room of the bars, also when they still cover it in part. */
    var isExpanded by mutableStateOf(false)
        private set

    /** Whether the browser is what the user looks at. */
    var isInFront = false
        set(value) {
            field = value
            if (!value) leaveImmersive()
        }

    /** Something in the browser needs the bars, or there is no page to scroll. */
    var isPinned = true
        set(value) {
            field = value
            if (value) show()
        }

    /** Nothing but the page, until the user leaves this mode. */
    var isImmersive by mutableStateOf(false)
        private set

    // Written while the page is measured.
    internal var above = 0
    internal var below = 0
    internal var lastFree = 0
    internal var fullHeight = 0

    /** Height of the address bar with its buttons. */
    internal var barHeight by mutableIntStateOf(0)

    /** Height of a message above the bar. Buttons move out of its way. */
    var message by mutableIntStateOf(0)

    /** How far the bars reach over the page while they are there, and what of it stays covered when they are gone. */
    var covers by mutableIntStateOf(0)
        internal set
    var staysCovered by mutableIntStateOf(0)
        internal set
    var pageHeight by mutableIntStateOf(0)
        internal set

    private var wantsHidden by mutableStateOf(false)
    private var moving: Job? = null

    // Someone who explores the screen by touch could not find bars that are gone.
    override val mayHide: Boolean get() = isInFront && !isPinned && accessibility?.isTouchExplorationEnabled != true
    override val gain: Int get() = above + below
    override val gained: Int get() = if (isExpanded) gain else 0
    override val areAway: Boolean get() = wantsHidden

    override fun hide() {
        if (wantsHidden || !mayHide) return
        wantsHidden = true
        isExpanded = true
        move(1f)
    }

    fun enterImmersive() {
        isImmersive = true
        wantsHidden = true
        isExpanded = true
        move(1f)
    }

    fun leaveImmersive() {
        isImmersive = false
        show()
    }

    override fun show() {
        if (!wantsHidden || isImmersive) return
        wantsHidden = false
        move(0f)
    }

    /** Without a movement, for a page that was not there before. */
    fun showAtOnce() {
        moving?.cancel()
        isImmersive = false
        wantsHidden = false
        hidden = 0f
        isExpanded = false
    }

    private fun move(target: Float) {
        moving?.cancel()
        moving = scope.launch {
            animate(hidden, target, animationSpec = tween(Motion.time(MOVE), easing = Motion.arrive)) { value, _ -> hidden = value }
            if (target == 0f) isExpanded = false
        }
    }

    private companion object {
        const val MOVE = 200
    }
}

/** What [BrowserFrame] has to know about the lower end of the screen. */
@Immutable
class FrameFoot(
    /** Height of the small player and the phone's own navigation. */
    val bottomBar: Dp,
    /** The part of it that is the small player. */
    val miniPlayer: Dp,
    /** The bar floats there, and only its pieces of glass cover something. Else it stands above the page. */
    val hasBar: Boolean,
    /** The page goes on behind the floating bar. Else it ends above it. */
    val isBehindBar: Boolean,
    /** The page goes on to the very edge of the screen, behind the line for swiping. */
    val reachesEdge: Boolean,
    /** Behind a floating bar where no page is. */
    val paper: Color,
)

/**
 * The address bar and the page. At the top the bar stands on [back], and the page begins below it. At the bottom it floats.
 * [over] covers the page while an address is typed, and alone makes room for the keyboard.
 */
@Composable
fun BrowserFrame(bars: HidingBars, foot: FrameFoot, navigation: WindowInsets, keyboard: WindowInsets, back: Modifier, reflection: BarReflection, page: @Composable () -> Unit, over: (@Composable () -> Unit)?, address: @Composable () -> Unit) {
    // The page keeps its height while something lies over it. It would only move behind it, and move back again.
    var keepsPage by remember { mutableStateOf(false) }
    LaunchedEffect(over != null) {
        if (over == null) delay(500) // The keyboard is still on its way out.
        keepsPage = over != null
    }
    val color = MaterialTheme.colorScheme.background
    val outside = LocalAround.current?.background ?: color
    val atBottom = foot.hasBar
    Layout(
        content = {
            Box(Modifier.fillMaxSize()) { page() }
            Box(Modifier.fillMaxWidth().then(back)) { address() }
            // Its colour also lies behind the bar, its content does not.
            if (over != null) Box(
                Modifier.fillMaxSize().background(outside).layout { content, room ->
                    val part = content.measure(Constraints.fixed(room.maxWidth, (room.maxHeight - bars.barHeight).coerceAtLeast(0)))
                    layout(room.maxWidth, room.maxHeight) { part.place(0, if (atBottom) 0 else bars.barHeight) }
                },
            ) { over() }
        },
        // The address bar leaves below the clock and the battery. Their strip keeps its plain colour.
        modifier = Modifier.fillMaxSize().clipToBounds().drawBehind { if (atBottom) drawRect(foot.paper) }.onGloballyPositioned { reflection.top = it.positionInWindow().y.roundToInt() },
    ) { items, limits ->
        val width = limits.maxWidth
        val height = limits.maxHeight
        val isExpanded = bars.isExpanded
        val bar = items[1].measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
        bars.barHeight = bar.height
        val covered = foot.bottomBar.roundToPx()
        val phone = navigation.getBottom(this).coerceAtMost(covered)
        // What stays at the lower edge when the bars are gone.
        val rest = if (foot.reachesEdge) 0 else (phone + foot.miniPlayer.roundToPx()).coerceAtMost(covered)
        // The keyboard changes the height once, not with every step of its movement.
        val typing = keyboard.getBottom(this)
        val barFoot = maxOf(covered, typing)
        val isCovered = over != null || keepsPage
        val isBehind = atBottom && foot.isBehindBar
        val free = when {
            isCovered -> bars.lastFree
            atBottom -> if (typing == 0 && (isBehind || isExpanded)) rest else barFoot + bar.height
            else -> maxOf(if (isExpanded) rest else covered, typing) + if (isExpanded) 0 else bar.height
        }
        bars.lastFree = free
        bars.fullHeight = height - rest
        // A page that is there already, behind the bar, wins nothing when the bar leaves.
        bars.above = if (isBehind) 0 else bar.height
        bars.below = if (isBehind) 0 else covered - rest
        bars.pageHeight = (height - free).coerceAtLeast(0)
        bars.covers = if (atBottom) (barFoot + bar.height - free).coerceAtLeast(0) else if (isExpanded) bar.height + covered - rest else 0
        bars.staysCovered = if (atBottom) (covered - free).coerceAtLeast(0) else 0
        val pagePart = items[0].measure(Constraints.fixed(width, bars.pageHeight))
        val overPart = items.getOrNull(2)?.measure(Constraints.fixed(width, (height - barFoot).coerceAtLeast(0)))
        layout(width, height) {
            if (atBottom) {
                pagePart.place(0, 0)
                overPart?.place(0, 0)
                val y = height - barFoot - bar.height
                reflection.below = y
                // Out of the screen.
                bar.placeWithLayer(0, y) { translationY = (height - y) * bars.hidden }
            } else {
                pagePart.placeWithLayer(0, if (isExpanded) 0 else bar.height) { translationY = if (isExpanded) bar.height * (1f - bars.hidden) else 0f }
                overPart?.place(0, 0)
                bar.placeWithLayer(0, 0) { translationY = -bar.height * bars.hidden }
            }
        }
    }
}

/**
 * Looks now and then whether the open page has anything to scroll, and lifts what the site has fixed at its lower end.
 * Both only as long as the bar floats over the page.
 */
@Composable
fun WatchPageEnd(tab: BrowserTab, bars: HidingBars, foot: FrameFoot, reflection: BarReflection) {
    val tabs = Graph.tabs
    val view = tab.webView
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    LaunchedEffect(tab, view, foot.hasBar) {
        if (view !is BrowserWebView || !foot.hasBar) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var seen: Any? = null
            while (true) {
                // With the whole height, also while the page does not have it. Else it would go back and forth.
                val fits = view.fitsInto(bars.fullHeight)
                if (!fits) tab.isShort = false else if (tab.progress == 100) tab.isShort = true
                val state = listOf(tab.url, tab.progress, tab.isShort, tab.webView?.scrollY)
                if (tab.isShort && state == seen && bars.hidden == 0f) activity?.window?.let { colorAbove(it, reflection.edge) }?.let { tab.paper = it }
                seen = state
                delay(400)
            }
        }
    }
    val isLoaded = tab.progress == 100
    val height = bars.pageHeight
    val covered = if (bars.areAway) bars.staysCovered else bars.covers
    val part = if (!foot.hasBar || !foot.isBehindBar || height == 0) 0f else covered.toFloat() / height
    LaunchedEffect(view, tab.pageStarts, isLoaded, part) { if (view != null) tabs.lift(tab, part) }
}

/** For buttons at the lower edge of the page. They stay above the bars, and go down together with them. */
fun Modifier.aboveBottomBar(bars: HidingBars): Modifier = graphicsLayer { translationY = -bars.covers * (1f - bars.hidden) - bars.staysCovered * bars.hidden }

