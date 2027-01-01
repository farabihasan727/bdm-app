package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on the way of a finger. */
@Immutable
data class Spot(val x: Float, val y: Float)

/**
 * Any line that can be drawn without letting go. Only its shape and its direction count: not its size, not its place, and
 * not how fast it was. It is kept as a few places at equal distances, from 0 to 100 along its longer side.
 */
@Immutable
data class Drawing(val spots: List<Spot>) {
    /** 1 for the same shape, 0 for one that has nothing in common with it, and -1 for its opposite. */
    fun likeness(other: Drawing): Float {
        // Nobody keeps the height and the width of a shape exactly. Only a mere line has no second side to stretch.
        val isStretched = hasTwoSides && other.hasTwoSides
        val a = centred(isStretched)
        val b = other.centred(isStretched)
        var both = 0f
        var mine = 0f
        var theirs = 0f
        for (i in a.indices) {
            both += a[i].x * b[i].x + a[i].y * b[i].y
            mine += a[i].x * a[i].x + a[i].y * a[i].y
            theirs += b[i].x * b[i].x + b[i].y * b[i].y
        }
        // A zigzag goes the same way as a line, but the finger has to travel much further.
        val detour = minOf(detour, other.detour) / maxOf(detour, other.detour)
        return both / sqrt(mine * theirs) * (detour / SAME_DETOUR).coerceAtMost(1f)
    }

    fun isLike(other: Drawing): Boolean = likeness(other) >= ALIKE

    /** Whether the line begins roughly in this direction. */
    fun beginsToward(dx: Float, dy: Float): Boolean {
        val x = spots[BEGINNING].x - spots[0].x
        val y = spots[BEGINNING].y - spots[0].y
        return x * dx + y * dy >= SAME_WAY * hypot(x, y) * hypot(dx, dy)
    }

    /** In words, for people who cannot see it. */
    val spoken: String
        get() = spots.zipWithNext { a, b ->
            val dx = b.x - a.x
            val dy = b.y - a.y
            if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) { if (dx > 0) "right" else "left" } else if (dy > 0) "down" else "up"
        }.fold(emptyList<String>()) { all, one -> if (all.lastOrNull() == one) all else all + one }.joinToString(", then ")

    private val wide: Float get() = spots.maxOf { it.x }
    private val high: Float get() = spots.maxOf { it.y }
    /** How much longer the way is than a straight one. */
    private val detour: Float get() = spots.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum() / hypot(wide, high)
    private val hasTwoSides: Boolean get() = minOf(wide, high) >= NOT_A_LINE

    private fun centred(isStretched: Boolean): List<Spot> {
        val toX = if (isStretched) 100f / wide else 1f
        val toY = if (isStretched) 100f / high else 1f
        val x = spots.sumOf { it.x.toDouble() }.toFloat() / SIZE
        val y = spots.sumOf { it.y.toDouble() }.toFloat() / SIZE
        return spots.map { Spot((it.x - x) * toX, (it.y - y) * toY) }
    }

    internal fun write(): String = spots.joinToString(",") { "${it.x.roundToInt()},${it.y.roundToInt()}" }

    companion object {
        private const val SIZE = 64
        private const val BEGINNING = 8

        /** Loose enough for a finger, and strict enough that a line is no corner. */
        private const val ALIKE = 0.87f

        private const val SAME_DETOUR = 0.75f

        /** How far a shape goes to its shorter side, if it is more than a crooked line. */
        private const val NOT_A_LINE = 40f

        /** The cosine of 55 degrees. */
        private const val SAME_WAY = 0.57f

        /** Null for a mere dot. */
        fun of(way: List<Spot>): Drawing? {
            val parts = way.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
            val length = parts.sum()
            if (length <= 0f) return null
            val step = length / (SIZE - 1)
            val even = mutableListOf(way[0])
            var gone = 0f
            parts.forEachIndexed { i, part ->
                while (part > 0f && even.size < SIZE && even.size * step <= gone + part) {
                    val share = (even.size * step - gone) / part
                    even += Spot(way[i].x + (way[i + 1].x - way[i].x) * share, way[i].y + (way[i + 1].y - way[i].y) * share)
                }
                gone += part
            }
            while (even.size < SIZE) even += way.last()
            val left = even.minOf { it.x }
            val top = even.minOf { it.y }
            val side = maxOf(even.maxOf { it.x } - left, even.maxOf { it.y } - top)
            // Whole numbers, so it stays the same when it is saved and read again.
            return Drawing(even.map { Spot(((it.x - left) * 100 / side).roundToInt().toFloat(), ((it.y - top) * 100 / side).roundToInt().toFloat()) })
        }

        /** From straight pieces: "DR" is down and then right. A way straight back goes a little beside the one before. */
        fun ofWays(ways: String): Drawing {
            val way = mutableListOf(Spot(0f, 0f))
            ways.forEachIndexed { i, mark ->
                val last = way.last()
                val isBack = i > 0 && (ways[i - 1].toString() + mark) in setOf("LR", "RL", "UD", "DU")
                val from = if (!isBack) last else if (mark in "LR") Spot(last.x, last.y + 0.2f) else Spot(last.x + 0.2f, last.y)
                if (isBack) way += from
                way += when (mark) {
                    'U' -> Spot(from.x, from.y - 1)
                    'D' -> Spot(from.x, from.y + 1)
                    'L' -> Spot(from.x - 1, from.y)
                    else -> Spot(from.x + 1, from.y)
                }
            }
            return requireNotNull(of(way))
        }

        private fun ofCorners(vararg corners: Pair<Float, Float>) = requireNotNull(of(corners.map { Spot(it.first, it.second) }))

        /** For everybody who would rather choose than draw. */
        val ready: List<Drawing> = listOf("L", "R", "U", "D", "DR", "DL", "UR", "UL", "RD", "LD", "RU", "LU").map(::ofWays) + listOf(
            ofCorners(0f to 0f, 0.5f to 1f, 1f to 0f),
            ofCorners(0f to 1f, 0.5f to 0f, 1f to 1f),
            ofCorners(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f),
            ofCorners(0f to 1f, 0f to 0f, 0.5f to 0.6f, 1f to 0f, 1f to 1f),
            requireNotNull(of((0..40).map { Spot(sin(it * PI / 20).toFloat(), -cos(it * PI / 20).toFloat()) })),
        )

        internal fun read(text: String): Drawing? {
            val numbers = text.split(",").map { it.toIntOrNull() ?: return null }
            if (numbers.size != SIZE * 2) return null
            return Drawing(numbers.chunked(2) { Spot(it[0].toFloat(), it[1].toFloat()) }).takeIf { it.spots.distinct().size > 1 }
        }
    }
}

/** A shape that the user draws on a page with two fingers, and what it does. */
@Immutable
data class OwnGesture(val drawing: Drawing, val action: GestureAction)

object OwnGestures {
    private val straight = Regex("[UDLR]+")
    val usual: List<OwnGesture> = listOf(OwnGesture(Drawing.ofWays("L"), GestureAction.NEXT_TAB), OwnGesture(Drawing.ofWays("R"), GestureAction.PREVIOUS_TAB))

    fun write(gestures: List<OwnGesture>): String = gestures.joinToString(";") { it.drawing.write() + ":" + it.action.name }

    /** Null means that nothing was ever saved. Skips what it does not know. Older versions wrote "DR:CLOSE_TAB;U:TOP". */
    fun read(text: String?): List<OwnGesture> {
        if (text == null) return usual
        return text.split(";").mapNotNull { entry ->
            val shape = entry.substringBefore(":")
            val drawing = if (straight.matches(shape)) Drawing.ofWays(shape) else Drawing.read(shape)
            val action = GestureAction.entries.firstOrNull { it.name == entry.substringAfter(":", "") }
            if (drawing == null || action == null || action == GestureAction.NOTHING) null else OwnGesture(drawing, action)
        }.distinctBy { it.drawing }
    }
}
