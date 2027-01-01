package app.bulls.downloadmanager.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import app.bulls.downloadmanager.browser.PageBars
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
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

/**
 * The address bar and the page. Both reach to the lower edge of the screen, and [bottomBar] says how much of that the
 * bottom bar covers, together with the phone's own navigation. [staying] is the part of it that does not leave: the small
 * player. With [atBottom] the address bar stands on the bottom bar, else above the page. [back] is the glass behind it.
 */
@Composable
fun BrowserFrame(bars: HidingBars, bottomBar: Dp, staying: Dp, navigation: WindowInsets, keyboard: WindowInsets, atBottom: Boolean, back: Modifier, reflection: BarReflection, page: @Composable () -> Unit, address: @Composable () -> Unit) {
    Layout(
        content = {
            Box(Modifier.fillMaxSize()) { page() }
            Box(Modifier.fillMaxWidth().then(back)) { address() }
        },
        // The address bar leaves below the clock and the battery. Their strip keeps its plain colour.
        modifier = Modifier.fillMaxSize().clipToBounds().onGloballyPositioned { reflection.top = it.positionInWindow().y.roundToInt() },
    ) { (pageItem, addressItem), limits ->
        val width = limits.maxWidth
        val height = limits.maxHeight
        val isExpanded = bars.isExpanded
        val bar = addressItem.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
        val covered = bottomBar.roundToPx()
        val phone = navigation.getBottom(this).coerceAtMost(covered)
        bars.above = bar.height
        // What stays at the lower edge when the bars are gone.
        val rest = (phone + staying.roundToPx()).coerceAtMost(covered)
        bars.below = covered - rest
        // The keyboard changes the height once, not with every step of its movement.
        val under = maxOf(if (isExpanded) rest else covered, keyboard.getBottom(this))
        val taken = if (isExpanded) 0 else bar.height
        val pagePart = pageItem.measure(Constraints.fixed(width, (height - taken - under).coerceAtLeast(0)))
        layout(width, height) {
            if (atBottom) {
                pagePart.place(0, 0)
                val y = height - maxOf(covered, keyboard.getBottom(this@Layout)) - bar.height
                reflection.below = y
                // Behind the bottom bar and out of the screen.
                bar.placeWithLayer(0, y) { translationY = (height - y) * bars.hidden }
            } else {
                pagePart.placeWithLayer(0, taken) { translationY = if (isExpanded) bar.height * (1f - bars.hidden) else 0f }
                bar.placeWithLayer(0, 0) { translationY = -bar.height * bars.hidden }
            }
        }
    }
}

/** For buttons at the lower edge of the page. They stay above the bottom bar, and go down together with it. */
fun Modifier.aboveBottomBar(bars: HidingBars): Modifier = graphicsLayer { translationY = if (bars.isExpanded) -bars.gain * (1f - bars.hidden) else 0f }

