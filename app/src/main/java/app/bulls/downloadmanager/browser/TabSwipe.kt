package app.bulls.downloadmanager.browser

import kotlin.math.abs

/** The rules for changing the tab with a swipe over the address. Lengths in pixels, speed in pixels a second. */
object TabSwipe {
    enum class Direction { UNKNOWN, SIDEWAYS, OTHER }

    private const val CLEARLY = 1.3f
    private const val STIFF = 0.25f

    /** Until the finger has clearly chosen a direction, everything else still gets the touch. */
    fun direction(dx: Float, dy: Float, slop: Float): Direction = when {
        abs(dx) > slop && abs(dx) > abs(dy) * CLEARLY -> Direction.SIDEWAYS
        abs(dy) > slop -> Direction.OTHER
        else -> Direction.UNKNOWN
    }

    /** The tab that comes in from the side: the next one from the right, the one before from the left. Null at the end of the row. */
    fun neighbour(tabs: List<BrowserTab>, current: BrowserTab, dx: Float): BrowserTab? {
        // Normal and incognito tabs never mix.
        val row = tabs.filter { it.incognito == current.incognito }
        val at = row.indexOf(current)
        if (at < 0 || dx == 0f) return null
        return row.getOrNull(if (dx < 0) at + 1 else at - 1)
    }

    /** How far the address moves with the finger. Without a tab on that side it gives way only a little. */
    fun shift(dx: Float, hasNeighbour: Boolean, longest: Float): Float = if (hasNeighbour) dx.coerceIn(-longest, longest) else dx * STIFF

    /** A long way is enough, and so is a quick flick. A flick back takes it back. */
    fun isMeant(dx: Float, speed: Float, far: Float, quick: Float): Boolean = when {
        abs(speed) >= quick -> (speed > 0) == (dx > 0)
        else -> abs(dx) >= far
    }
}
