package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.Way
import kotlin.math.abs

/** Turns the way of a finger into straight pieces. [step] is how far it must go before that counts. */
class StrokeReader(private val step: Float) {
    private val read = mutableListOf<Way>()
    private var fromX = Float.NaN
    private var fromY = Float.NaN

    val ways: List<Way> get() = read.toList()

    /** Nobody remembers such a shape, so it is probably none. */
    var isTooLong = false
        private set

    /** True when a new piece has begun. */
    fun add(x: Float, y: Float): Boolean {
        if (fromX.isNaN()) {
            fromX = x
            fromY = y
            return false
        }
        val dx = x - fromX
        val dy = y - fromY
        val isSideways = abs(dx) > abs(dy)
        val far = if (isSideways) abs(dx) else abs(dy)
        val beside = if (isSideways) abs(dy) else abs(dx)
        if (far < step) return false
        // Always from the last place that was read, so a long slanting line never turns into pieces by and by.
        if (far < beside * CLEARLY) return false
        fromX = x
        fromY = y
        val way = if (isSideways) { if (dx > 0) Way.RIGHT else Way.LEFT } else if (dy > 0) Way.DOWN else Way.UP
        if (way == read.lastOrNull()) return false
        if (read.size == MOST) {
            isTooLong = true
            return false
        }
        read += way
        return true
    }

    companion object {
        const val MOST = 4
        private const val CLEARLY = 1.5f
    }
}
