package app.bulls.downloadmanager.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.TabSwipe
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Changing the tab with a swipe over the address: two addresses side by side, and after letting go also two pages. */
@Stable
class TabSlide(private val scope: CoroutineScope) {
    /** The tab whose address comes in or goes out beside the open one. */
    var other by mutableStateOf<BrowserTab?>(null)
        private set

    /** The tab whose page still goes out. It is a real page, not a picture. */
    var leaving by mutableStateOf<BrowserTab?>(null)
        private set

    /** Where the address of the open tab is, in pixels from its usual place. */
    var shift by mutableFloatStateOf(0f)
        private set
    private var part by mutableFloatStateOf(1f)

    /** On which side of the open tab the other one is: 1 is right. */
    private var side = 1
    private var direction = 1
    private var moving: Job? = null

    /** Width of the address and the space between two of them. */
    var width = 0f
    private val step: Float get() = width * 1.05f
    val otherShift: Float get() = shift + side * step
    val isMoving: Boolean get() = leaving != null

    /** Where a page is, in parts of its own width. */
    fun pageShift(isOpen: Boolean): Float = if (isOpen) direction * (1f - part) else -direction * part

    fun drag(dx: Float, neighbour: BrowserTab?) {
        moving?.cancel()
        if (neighbour !== other) other = neighbour
        side = if (dx < 0) 1 else -1
        shift = TabSwipe.shift(dx, neighbour != null, step)
    }

    fun goBack() {
        moving?.cancel()
        moving = scope.launch {
            animate(shift, 0f, animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { value, _ -> shift = value }
            other = null
        }
    }

    /** [select] is the same function that the tab switcher uses, so nothing of a tab can be forgotten. */
    fun change(from: BrowserTab, to: BrowserTab, select: (BrowserTab) -> Unit) {
        moving?.cancel()
        direction = side
        // From now on the new tab is the open one, at the place where its address is already.
        val start = otherShift
        side = -side
        shift = start
        part = 0f
        other = from
        leaving = from
        select(to)
        moving = scope.launch {
            try {
                animate(0f, 1f, animationSpec = tween(Motion.time(CHANGE), easing = Motion.arrive)) { value, _ ->
                    part = value
                    shift = start * (1f - value)
                }
            } finally {
                rest()
            }
        }
    }

    /** The same change without a finger on the address. */
    fun jump(from: BrowserTab, to: BrowserTab, way: Float, select: (BrowserTab) -> Unit) {
        if (isMoving) return
        drag(way, to)
        change(from, to, select)
    }

    fun rest() {
        leaving = null
        other = null
        shift = 0f
        part = 1f
    }

    private companion object {
        const val CHANGE = 190
    }
}

/** What [swipeTabs] needs to know. Read anew at every movement. */
class SwipeTabs(
    /** False while the address is being edited: there the finger moves the cursor. */
    val isEnabled: () -> Boolean,
    val neighbour: (Float) -> BrowserTab?,
    val change: (BrowserTab) -> Unit,
    val tick: () -> Unit,
)

/**
 * Sees every touch before the address field does, but takes it only once the finger clearly goes sideways. A tap still opens
 * the field, and everything up and down goes on as before.
 */
fun Modifier.swipeTabs(slide: TabSlide, tabs: () -> SwipeTabs): Modifier = pointerInput(slide) {
    val far = 64.dp.toPx()
    val quick = 600.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (slide.isMoving || !tabs().isEnabled()) return@awaitEachGesture
        val speed = VelocityTracker()
        speed.addPointerInputChange(down)
        var from = 0f
        var isSwiping = false
        var isFar = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.size > 1 || !tabs().isEnabled()) break
                speed.addPointerInputChange(finger)
                val at = finger.position
                if (!isSwiping) {
                    if (!finger.pressed) break
                    val way = TabSwipe.direction(at.x - down.position.x, at.y - down.position.y, viewConfiguration.touchSlop)
                    if (way == TabSwipe.Direction.OTHER) break
                    if (way == TabSwipe.Direction.UNKNOWN) continue
                    isSwiping = true
                    from = at.x
                }
                finger.consume()
                val dx = at.x - from
                val neighbour = tabs().neighbour(dx)
                if (!finger.pressed) {
                    if (neighbour != null && TabSwipe.isMeant(dx, speed.calculateVelocity().x, far, quick)) {
                        isSwiping = false
                        if (!isFar) tabs().tick()
                        tabs().change(neighbour)
                    }
                    break
                }
                slide.drag(dx, neighbour)
                val isPast = neighbour != null && abs(dx) >= far
                if (isPast && !isFar) tabs().tick()
                isFar = isPast
            }
        } finally {
            // Let go too early, a second finger, or the address bar is gone.
            if (isSwiping) slide.goBack()
        }
    }
}

/**
 * A swipe up or down that begins on the bar. [onDrag] gets the way of the finger, so the bar can follow it a little, and
 * [onSwipe] the way when it was meant. Like [swipeTabs] it takes the touch only once the direction is clear.
 */
fun Modifier.swipeUpOrDown(isEnabled: () -> Boolean, onDrag: (Float) -> Unit, onSwipe: (Float) -> Unit): Modifier = pointerInput(Unit) {
    val far = 36.dp.toPx()
    val quick = 400.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!isEnabled()) return@awaitEachGesture
        val speed = VelocityTracker()
        speed.addPointerInputChange(down)
        var isSwiping = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.size > 1) break
                speed.addPointerInputChange(finger)
                val way = finger.position - down.position
                if (!isSwiping) {
                    if (!finger.pressed) break
                    when (TabSwipe.direction(way.x, way.y, viewConfiguration.touchSlop)) {
                        TabSwipe.Direction.UNKNOWN -> continue
                        TabSwipe.Direction.SIDEWAYS -> break
                        TabSwipe.Direction.OTHER -> isSwiping = true
                    }
                }
                finger.consume()
                if (!finger.pressed) {
                    if (TabSwipe.isMeant(way.y, speed.calculateVelocity().y, far, quick)) onSwipe(way.y)
                    break
                }
                onDrag(way.y)
            }
        } finally {
            if (isSwiping) onDrag(0f)
        }
    }
}
