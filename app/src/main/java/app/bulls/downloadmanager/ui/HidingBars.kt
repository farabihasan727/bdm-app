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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import app.bulls.downloadmanager.browser.PageBars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
 * of that the bottom bar covers, together with the phone's own navigation.
 */
@Composable
fun BrowserFrame(bars: HidingBars, bottomBar: Dp, navigation: WindowInsets, keyboard: WindowInsets, page: @Composable () -> Unit, top: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.background
    Layout(
        content = {
            Box(Modifier.fillMaxSize()) { page() }
            Box(Modifier.fillMaxWidth().background(color)) { top() }
        },
        // The address bar leaves below the clock and the battery. Their strip keeps its plain colour.
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) { (pageItem, topItem), limits ->
        val width = limits.maxWidth
        val height = limits.maxHeight
        val isExpanded = bars.isExpanded
        val topPart = topItem.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
        val covered = bottomBar.roundToPx()
        val phone = navigation.getBottom(this).coerceAtMost(covered)
        bars.above = topPart.height
        bars.below = covered - phone
        // The keyboard changes the height once, not with every step of its movement.
        val under = maxOf(if (isExpanded) phone else covered, keyboard.getBottom(this))
        val above = if (isExpanded) 0 else topPart.height
        val pagePart = pageItem.measure(Constraints.fixed(width, (height - above - under).coerceAtLeast(0)))
        layout(width, height) {
            pagePart.placeWithLayer(0, above) { translationY = if (isExpanded) topPart.height * (1f - bars.hidden) else 0f }
            topPart.placeWithLayer(0, 0) { translationY = -topPart.height * bars.hidden }
        }
    }
}

/** For buttons at the lower edge of the page. They stay above the bottom bar, and go down together with it. */
fun Modifier.aboveBottomBar(bars: HidingBars): Modifier = graphicsLayer { translationY = if (bars.isExpanded) -bars.gain * (1f - bars.hidden) else 0f }

/** For the bottom bar itself. */
fun Modifier.leavesDownwards(bars: HidingBars): Modifier = graphicsLayer { translationY = size.height * bars.hidden }
