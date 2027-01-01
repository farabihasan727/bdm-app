package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.Drawing
import app.bulls.downloadmanager.data.Spot
import kotlin.math.hypot

/** Collects the way of a finger. [step] is how far it must go before that counts as drawing. */
class StrokeReader(private val step: Float) {
    private val spots = mutableListOf<Spot>()

    /** From then on it is meant as a shape, even if the finger comes back to where it began. */
    var isMeant = false
        private set

    val wayX: Float get() = if (spots.isEmpty()) 0f else spots.last().x - spots[0].x
    val wayY: Float get() = if (spots.isEmpty()) 0f else spots.last().y - spots[0].y

    /** True when this place is far enough from the last one to be kept. */
    fun add(x: Float, y: Float): Boolean {
        val last = spots.lastOrNull()
        if (last != null && hypot(x - last.x, y - last.y) < step / FINE) return false
        spots += Spot(x, y)
        if (hypot(wayX, wayY) >= step) isMeant = true
        return true
    }

    fun drawing(): Drawing? = if (isMeant) Drawing.of(spots) else null

    private companion object {
        const val FINE = 4f
    }
}
