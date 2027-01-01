package app.bulls.downloadmanager.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.browser.StrokeReader
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.data.Way
import kotlin.math.abs
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The shape that two fingers are drawing on the page right now. */
@Stable
class DrawnGesture {
    var ways by mutableStateOf<List<Way>>(emptyList())
        internal set
    var isTooLong by mutableStateOf(false)
        internal set
}

/**
 * Two fingers that move together draw a gesture. Everything else stays with the page: one finger, a pinch, three fingers,
 * and every direction in which no gesture of the user begins.
 */
fun Modifier.drawGestures(drawn: DrawnGesture, isEnabled: () -> Boolean, controls: () -> Controls, onStep: () -> Unit, onDone: (GestureAction) -> Unit): Modifier = pointerInput(drawn) {
    val step = GESTURE_STEP.toPx()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var reader: StrokeReader? = null
        var from = Offset.Zero
        var apart = 0f
        var isOurs = false
        var isOver = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.filter { it.pressed }
                // The page already heard that its touch was cancelled, so it must not see the rest either.
                if (isOurs) event.changes.forEach { it.consume() }
                if (fingers.isEmpty()) break
                if (isOver) continue
                if (fingers.size > 2 || !isEnabled()) {
                    isOver = true
                    isOurs = false
                    continue
                }
                if (fingers.size < 2) {
                    if (reader != null) isOver = true
                    continue
                }
                val middle = (fingers[0].position + fingers[1].position) / 2f
                val distance = (fingers[0].position - fingers[1].position).getDistance()
                val open = reader
                if (open == null) {
                    reader = StrokeReader(step).apply { add(middle.x, middle.y) }
                    from = middle
                    apart = distance
                    continue
                }
                if (!isOurs && abs(distance - apart) > maxOf((middle - from).getDistance(), viewConfiguration.touchSlop)) {
                    isOver = true // A pinch.
                    continue
                }
                if (!open.add(middle.x, middle.y) && !open.isTooLong) continue
                if (!isOurs) {
                    if (!controls().hasGestureFrom(open.ways.first())) {
                        isOver = true
                        continue
                    }
                    isOurs = true
                    event.changes.forEach { it.consume() }
                }
                if (open.ways != drawn.ways) onStep()
                drawn.ways = open.ways
                drawn.isTooLong = open.isTooLong
            }
            val action = if (isOurs && !drawn.isTooLong) controls().actionFor(drawn.ways) else null
            if (action != null) onDone(action)
        } finally {
            drawn.ways = emptyList()
            drawn.isTooLong = false
        }
    }
}

internal val GESTURE_STEP = 24.dp

/** In the middle of the page, while the fingers draw: the shape so far, and what letting go would do. */
@Composable
fun GestureHint(drawn: DrawnGesture, controls: Controls, modifier: Modifier) {
    // Stays readable while it fades away.
    var last by remember { mutableStateOf<List<Way>>(emptyList()) }
    if (drawn.ways.isNotEmpty()) last = drawn.ways
    AnimatedVisibility(drawn.ways.isNotEmpty(), modifier, fadeIn(tween(Motion.SHORT)) + scaleIn(Motion.lively(), 0.8f), fadeOut(tween(Motion.LEAVE))) {
        val action = if (drawn.isTooLong) null else controls.actionFor(last)
        Surface(shape = MaterialTheme.shapes.large, color = OverVideo.message, contentColor = OverVideo.content) {
            Column(Modifier.widthIn(min = 140.dp).padding(horizontal = 24.dp, vertical = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                GestureShape(last, 56.dp, if (action == null) OverVideo.content.copy(alpha = 0.55f) else OverVideo.content)
                Text(action?.label ?: "No gesture", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A drawing of a gesture: a dot where it begins, an arrow where it ends. */
@Composable
fun GestureShape(ways: List<Way>, size: Dp, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    val spoken = ways.joinToString(", then ") { it.name.lowercase() }
    Canvas(modifier.size(size).semantics { contentDescription = spoken }) {
        if (ways.isEmpty()) return@Canvas
        val points = pointsOf(ways)
        val left = points.minOf { it.x }
        val top = points.minOf { it.y }
        val wide = points.maxOf { it.x } - left
        val high = points.maxOf { it.y } - top
        val room = this.size.minDimension * 0.72f
        val unit = room / maxOf(wide, high, 1f)
        val shift = Offset((this.size.width - wide * unit) / 2, (this.size.height - high * unit) / 2)
        val line = points.map { Offset((it.x - left) * unit, (it.y - top) * unit) + shift }
        val stroke = this.size.minDimension * 0.075f
        val path = Path().apply {
            moveTo(line[0].x, line[0].y)
            line.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, stroke * 1.25f, line.first())
        val end = line.last()
        val back = (line[line.size - 2] - end).let { it / it.getDistance() } * (stroke * 2.7f)
        val beside = Offset(-back.y, back.x) * 0.8f
        val head = Path().apply {
            moveTo((end + back + beside).x, (end + back + beside).y)
            lineTo(end.x, end.y)
            lineTo((end + back - beside).x, (end + back - beside).y)
        }
        drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A way straight back is drawn a little beside the one before, or nobody could see it. */
private fun pointsOf(ways: List<Way>): List<Offset> {
    val points = mutableListOf(Offset.Zero)
    ways.forEachIndexed { index, way ->
        val step = when (way) {
            Way.UP -> Offset(0f, -1f)
            Way.DOWN -> Offset(0f, 1f)
            Way.LEFT -> Offset(-1f, 0f)
            Way.RIGHT -> Offset(1f, 0f)
        }
        val before = ways.getOrNull(index - 1)
        val isBack = before != null && before != way && (before in sideways) == (way in sideways)
        if (isBack) points += points.last() + if (way in sideways) Offset(0f, 0.3f) else Offset(0.3f, 0f)
        points += points.last() + step
    }
    return points
}

private val sideways = setOf(Way.LEFT, Way.RIGHT)
