package app.bulls.downloadmanager.browser

import kotlin.math.abs

/**
 * Decides from the scrolling of a page whether the bars of the app should be there. All lengths are in pixels.
 *
 * Only what the user scrolls counts, and only up and down. A page that moves itself, a finger that goes sideways through
 * a row of pictures, and two fingers that zoom change nothing.
 */
class ScrollTracker(private val slop: Float, private val hideAfter: Float, private val showAfter: Float) {
    enum class Wish { NOTHING, HIDE, SHOW }

    private var startX = 0f
    private var startY = 0f
    private var isDown = false
    private var isDecided = false

    /** True while the page moves because of the finger, and for a while after it has let go with a swing. */
    private var follows = false
    private var upAt = 0L

    /** How far the page has gone in one direction. Turning round starts again from zero, so a trembling finger adds up to nothing. */
    private var way = 0
    private var quietUntil = 0L

    fun onDown(x: Float, y: Float) {
        startX = x
        startY = y
        isDown = true
        isDecided = false
        follows = false
        way = 0
    }

    fun onMove(x: Float, y: Float, fingers: Int) {
        if (fingers > 1) return onSecondFinger()
        if (isDecided) return
        val aside = abs(x - startX)
        val along = abs(y - startY)
        if (aside <= slop && along <= slop) return
        isDecided = true
        follows = along > aside
    }

    /** Counts for the whole touch, also after one of the two has left. */
    fun onSecondFinger() {
        isDecided = true
        follows = false
        way = 0
    }

    fun onUp(now: Long) {
        isDown = false
        upAt = now
    }

    /** The page is now at [top] and has moved by [by], which is positive on the way down. */
    fun onScroll(top: Int, by: Int, now: Long): Wish {
        // Whatever the reason: at the very top the bars belong to the page.
        if (top <= 0) {
            way = 0
            return Wish.SHOW
        }
        if (!follows || (!isDown && now - upAt > LONGEST_SWING)) return Wish.NOTHING
        if (now < quietUntil) {
            way = 0
            return Wish.NOTHING
        }
        way = if ((by > 0) == (way > 0)) way + by else by
        return when {
            way >= hideAfter -> Wish.HIDE
            way <= -showAfter -> Wish.SHOW
            else -> Wish.NOTHING
        }
    }

    /**
     * The bars have begun to move. At the end of a page, the new height pushes the page back a little, which is no
     * scrolling up. Without this pause the bars would come and go without end.
     */
    fun onBarsMove(now: Long) {
        way = 0
        quietUntil = now + QUIET
    }

    companion object {
        private const val LONGEST_SWING = 3_000L
        private const val QUIET = 350L

        /**
         * A page that scrolls by [scrollable] now is worth hiding the bars only if there is still something to scroll
         * with [gain] more room, of which it has [gained] already.
         */
        fun isLongEnough(scrollable: Int, gain: Int, gained: Int, margin: Float): Boolean = scrollable + gained > gain + margin
    }
}

/** The bars around a page. */
interface PageBars {
    /** False while something needs them, such as an open menu or the keyboard. */
    val mayHide: Boolean

    /** What the page wins when they are gone, and what of it it has now. */
    val gain: Int
    val gained: Int

    /** True from the moment they begin to leave. */
    val areAway: Boolean
    fun hide()
    fun show()
}
