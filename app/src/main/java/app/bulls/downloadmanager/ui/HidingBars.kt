package app.bulls.downloadmanager.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.browser.PageBars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Without the space for the phone's own navigation below it. */
internal val BOTTOM_BAR = 47.dp

/**
 * The address bar and the bottom bar, which go away while the user scrolls down a page.
 *
 * While they move, only pictures on the graphics chip move. The page gets its new height exactly once: before the bars
 * leave, behind them, or after they have come back. So the page is not laid out again with every step, and no empty strip
 * appears where a bar was.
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
            if (!value) show()
        }

    /** Something in the browser needs the bars, or there is no page to scroll. */
    var isPinned = true
        set(value) {
            field = value
            if (value) show()
        }

    // Written while the page is measured.
    internal var above = 0
    internal var below = 0

    private var wantsHidden = false
    private var moving: Job? = null

    // Someone who explores the screen by touch could not find bars that are gone.
    override val mayHide: Boolean get() = isInFront && !isPinned && accessibility?.isTouchExplorationEnabled != true
    override val gain: Int get() = above + below
    override val gained: Int get() = if (isExpanded) gain else 0

    override fun hide() {
        if (wantsHidden || !mayHide) return
        wantsHidden = true
        isExpanded = true
        move(1f)
    }

    override fun show() {
        if (!wantsHidden) return
        wantsHidden = false
        move(0f)
    }

    /** Without a movement, for a page that was not there before. */
    fun showAtOnce() {
        moving?.cancel()
        wantsHidden = false
        hidden = 0f
        isExpanded = false
    }

    private fun move(target: Float) {
        moving?.cancel()
        moving = scope.launch {
            animate(hidden, target, animationSpec = tween(MOVE, easing = Motion.arrive)) { value, _ -> hidden = value }
            if (target == 0f) isExpanded = false
        }
    }

    private companion object {
        const val MOVE = 200
    }
}

/**
 * The address bar above and the page below it. Both reach to the lower edge of the screen, and [bottomBar] says how much
 * of that the bottom bar covers, together with the phone's own navigation. [staying] is the part of it that does not
 * leave: the small player. [over] covers the page, and alone makes room for the keyboard.
 */
@Composable
fun BrowserFrame(bars: HidingBars, bottomBar: Dp, staying: Dp, navigation: WindowInsets, keyboard: WindowInsets, page: @Composable () -> Unit, over: (@Composable () -> Unit)?, top: @Composable () -> Unit) {
    // The page keeps its height while something lies over it. It would only move behind it, and move back again.
    var keepsPage by remember { mutableStateOf(false) }
    LaunchedEffect(over != null) {
        if (over == null) delay(500) // The keyboard is still on its way out.
        keepsPage = over != null
    }
    val color = MaterialTheme.colorScheme.background
    Layout(
        content = {
            Box(Modifier.fillMaxSize()) { page() }
            Box(Modifier.fillMaxWidth().background(color)) { top() }
            if (over != null) Box(Modifier.fillMaxSize()) { over() }
        },
        // The address bar leaves below the clock and the battery. Their strip keeps its plain colour.
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) { items, limits ->
        val (pageItem, topItem) = items
        val width = limits.maxWidth
        val height = limits.maxHeight
        val isExpanded = bars.isExpanded
        val topPart = topItem.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
        val covered = bottomBar.roundToPx()
        val phone = navigation.getBottom(this).coerceAtMost(covered)
        bars.above = topPart.height
        // What stays at the lower edge when the bars are gone.
        val rest = (phone + staying.roundToPx()).coerceAtMost(covered)
        bars.below = covered - rest
        // The keyboard changes the height once, not with every step of its movement.
        val typing = keyboard.getBottom(this)
        val under = maxOf(if (isExpanded) rest else covered, if (over != null || keepsPage) 0 else typing)
        val above = if (isExpanded) 0 else topPart.height
        val pagePart = pageItem.measure(Constraints.fixed(width, (height - above - under).coerceAtLeast(0)))
        // Between the address bar and the keyboard, or the bottom bar without one.
        val overPart = items.getOrNull(2)?.measure(Constraints.fixed(width, (height - topPart.height - maxOf(covered, typing)).coerceAtLeast(0)))
        layout(width, height) {
            pagePart.placeWithLayer(0, above) { translationY = if (isExpanded) topPart.height * (1f - bars.hidden) else 0f }
            overPart?.place(0, topPart.height)
            topPart.placeWithLayer(0, 0) { translationY = -topPart.height * bars.hidden }
        }
    }
}

/** For buttons at the lower edge of the page. They stay above the bottom bar, and go down together with it. */
fun Modifier.aboveBottomBar(bars: HidingBars): Modifier = graphicsLayer { translationY = if (bars.isExpanded) -bars.gain * (1f - bars.hidden) else 0f }

/** For the small player above the bottom bar. It goes down into the place of the bar and stays there. */
fun Modifier.sinksIntoBottomBar(bars: HidingBars): Modifier = graphicsLayer { translationY = BOTTOM_BAR.toPx() * bars.hidden }

/** For the bottom bar itself. */
fun Modifier.leavesDownwards(bars: HidingBars): Modifier = graphicsLayer { translationY = size.height * bars.hidden }
