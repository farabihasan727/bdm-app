package app.bulls.downloadmanager.capture

import kotlin.math.abs
import androidx.compose.runtime.Immutable

/** What the finger took hold of: a corner, a side or all of it. */
enum class Grip(val x: Int, val y: Int) {
    TOP_LEFT(-1, -1), TOP_RIGHT(1, -1), BOTTOM_LEFT(-1, 1), BOTTOM_RIGHT(1, 1), TOP(0, -1), BOTTOM(0, 1), LEFT(-1, 0), RIGHT(1, 0), WHOLE(0, 0)
}

/** The part of a picture that stays, in pixels of the picture. */
@Immutable
data class CropBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    /** Null when the finger is outside. [reach] is how far from a line it may be. */
    fun gripAt(x: Float, y: Float, reach: Float): Grip? {
        val across = near(x, left, right, reach) ?: return null
        val down = near(y, top, bottom, reach) ?: return null
        return Grip.entries.first { it.x == across && it.y == down }
    }

    /** -1 at the first line, 1 at the last one, 0 between them and null outside. */
    private fun near(at: Float, first: Float, last: Float, reach: Float): Int? = when {
        abs(at - first) <= reach && abs(at - first) <= abs(at - last) -> -1
        abs(at - last) <= reach -> 1
        at > first && at < last -> 0
        else -> null
    }

    /** Stays inside a picture of [pictureWidth] and [pictureHeight], and never gets smaller than [least]. */
    fun drag(grip: Grip, dx: Float, dy: Float, pictureWidth: Float, pictureHeight: Float, least: Float): CropBox {
        if (grip == Grip.WHOLE) {
            val x = dx.coerceIn(-left, maxOf(-left, pictureWidth - right))
            val y = dy.coerceIn(-top, maxOf(-top, pictureHeight - bottom))
            return CropBox(left + x, top + y, right + x, bottom + y)
        }
        return CropBox(
            if (grip.x < 0) (left + dx).coerceIn(0f, maxOf(0f, right - least)) else left,
            if (grip.y < 0) (top + dy).coerceIn(0f, maxOf(0f, bottom - least)) else top,
            if (grip.x > 0) (right + dx).coerceIn(minOf(pictureWidth, left + least), pictureWidth) else right,
            if (grip.y > 0) (bottom + dy).coerceIn(minOf(pictureHeight, top + least), pictureHeight) else bottom,
        )
    }
}
