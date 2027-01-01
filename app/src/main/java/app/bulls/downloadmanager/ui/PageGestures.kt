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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import app.bulls.downloadmanager.data.Drawing
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.data.OwnGesture
import kotlin.math.abs
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The shape that two fingers are drawing on the page right now. */
@Stable
class DrawnGesture {
    val trace = mutableStateListOf<Offset>()

    /** What letting go would do. */
    var found by mutableStateOf<OwnGesture?>(null)
        internal set
    val isDrawing: Boolean get() = trace.isNotEmpty()
}

/**
 * Two fingers that move together draw a gesture. Everything else stays with the page: one finger, a pinch, three fingers,
 * and every direction in which no gesture of the user begins.
 */
fun Modifier.drawGestures(drawn: DrawnGesture, isEnabled: () -> Boolean, controls: () -> Controls, /** The shape so far has become a known one. */ onFound: () -> Unit, onDone: (GestureAction) -> Unit): Modifier = pointerInput(drawn) {
    val step = GESTURE_STEP.toPx()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var reader: StrokeReader? = null
        var from = Offset.Zero
        var apart = 0f
        var isOurs = false
        var isOver = false
        val way = mutableListOf<Offset>()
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
                    way.clear()
                    way += middle
                    from = middle
                    apart = distance
                    continue
                }
                if (!isOurs && abs(distance - apart) > maxOf((middle - from).getDistance(), viewConfiguration.touchSlop)) {
                    isOver = true // A pinch.
                    continue
                }
                if (!open.add(middle.x, middle.y)) continue
                way += middle
                if (!open.isMeant) continue
                if (!isOurs) {
                    if (!controls().hasGestureToward(open.wayX, open.wayY)) {
                        isOver = true
                        continue
                    }
                    isOurs = true
                    event.changes.forEach { it.consume() }
                    drawn.trace.addAll(way)
                } else drawn.trace += middle
                val now = open.drawing()?.let(controls()::gestureFor)
                if (now != null && now != drawn.found) onFound()
                drawn.found = now
            }
            if (isOurs) drawn.found?.let { onDone(it.action) }
        } finally {
            drawn.trace.clear()
            drawn.found = null
        }
    }
}

internal val GESTURE_STEP = 18.dp

/** While the fingers draw: their line on the page, and in the middle what letting go would do. */
@Composable
fun GestureHint(drawn: DrawnGesture, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    // Stays readable while it fades away.
    var last by remember { mutableStateOf<OwnGesture?>(null) }
    if (drawn.isDrawing) last = drawn.found
    Box(
        modifier.drawBehind {
            if (drawn.trace.size < 2) return@drawBehind
            drawPath(drawn.trace.toPath(), Color.Black.copy(alpha = 0.35f), style = Stroke(11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(drawn.trace.toPath(), color, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(drawn.isDrawing, enter = fadeIn(tween(Motion.SHORT)) + scaleIn(Motion.lively(), 0.8f), exit = fadeOut(tween(Motion.LEAVE))) {
            Surface(shape = MaterialTheme.shapes.large, color = OverVideo.message, contentColor = OverVideo.content) {
                Column(Modifier.widthIn(min = 140.dp).padding(horizontal = 24.dp, vertical = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                    val found = last
                    if (found != null) GestureShape(found.drawing, 52.dp, OverVideo.content)
                    Text(found?.action?.label ?: "Go on drawing", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

internal fun List<Offset>.toPath(): Path = Path().apply {
    moveTo(this@toPath[0].x, this@toPath[0].y)
    for (i in 1 until this@toPath.size) lineTo(this@toPath[i].x, this@toPath[i].y)
}

/** A drawing of a gesture: a dot where it begins, an arrow where it ends. */
@Composable
fun GestureShape(drawing: Drawing, size: Dp, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier, thickness: Float = 0.075f) {
    val spoken = remember(drawing) { drawing.spoken }
    Canvas(modifier.size(size).semantics { contentDescription = spoken }) {
        val unit = this.size.minDimension * 0.72f / 100f
        val wide = drawing.spots.maxOf { it.x } * unit
        val high = drawing.spots.maxOf { it.y } * unit
        val shift = Offset((this.size.width - wide) / 2, (this.size.height - high) / 2)
        val line = drawing.spots.map { Offset(it.x * unit, it.y * unit) + shift }
        val stroke = this.size.minDimension * thickness
        drawPath(line.toPath(), color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, stroke * 1.25f, line.first())
        val end = line.last()
        val before = line.lastOrNull { (it - end).getDistance() > stroke } ?: return@Canvas
        val back = (before - end).let { it / it.getDistance() } * (stroke * 2.7f)
        val beside = Offset(-back.y, back.x) * 0.8f
        drawPath(listOf(end + back + beside, end, end + back - beside).toPath(), color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
