package app.bulls.downloadmanager.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.data.Look

/** Hue from 0 to 360, strength and brightness from 0 to 1. Kept as it is, so the hue is not lost when a colour becomes grey. */
private data class Picked(val hue: Float, val strength: Float, val brightness: Float) {
    val color: Int get() = Color.hsv(hue, strength, brightness).toArgb()

    companion object {
        fun of(color: Int): Picked {
            val parts = FloatArray(3)
            android.graphics.Color.colorToHSV(color, parts)
            return Picked(parts[0].coerceIn(0f, 360f), parts[1], parts[2])
        }
    }
}

/** The page behind it is not darkened, so every step of the finger can be seen in the whole app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(title: String, start: Int, onTry: (Int) -> Unit, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    var picked by remember { mutableStateOf(Picked.of(start)) }
    var typed by remember { mutableStateOf(Look.toHex(start)) }
    fun pick(value: Picked) {
        picked = value
        typed = Look.toHex(value.color)
        onTry(value.color)
    }

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // A finger in the colour field must never pull the sheet away.
        sheetGesturesEnabled = false,
        scrimColor = Color.Transparent,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            ColorField(picked) { strength, brightness -> pick(picked.copy(strength = strength, brightness = brightness)) }
            HueBar(picked.hue) { pick(picked.copy(hue = it)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Swatch(picked.color, 48)
                val isWrong = Look.parseHex(typed) == null
                OutlinedTextField(
                    value = typed,
                    onValueChange = { text ->
                        typed = text.take(7)
                        Look.parseHex(typed)?.let {
                            picked = Picked.of(it)
                            onTry(it)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("Colour code") },
                    supportingText = if (isWrong) ({ Text("Six letters or digits, such as #0B6BCB") }) else null,
                    isError = isWrong,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { onDone(Look.parseHex(typed) ?: picked.color) }, modifier = Modifier.weight(1f)) { Text("Use colour") }
            }
        }
    }
}

@Composable
fun Swatch(color: Int, size: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(size.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

/** Calls [onMove] with the place of the finger, from 0 to 1 in both directions, from the first touch on. */
@Composable
private fun Modifier.followFinger(onMove: (Float, Float) -> Unit): Modifier {
    val move by rememberUpdatedState(onMove)
    return pointerInput(Unit) {
        awaitEachGesture {
            var finger = awaitFirstDown()
            while (true) {
                finger.consume()
                move((finger.position.x / size.width).coerceIn(0f, 1f), (finger.position.y / size.height).coerceIn(0f, 1f))
                finger = awaitPointerEvent().changes.firstOrNull { it.id == finger.id && it.pressed } ?: break
            }
        }
    }
}

private fun DrawScope.ring(at: Offset) {
    drawCircle(Color.Black, 11.dp.toPx(), at, style = Stroke(4.dp.toPx()))
    drawCircle(Color.White, 11.dp.toPx(), at, style = Stroke(2.dp.toPx()))
}

@Composable
private fun ColorField(picked: Picked, onPick: (Float, Float) -> Unit) {
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).clip(MaterialTheme.shapes.small)
            .semantics { contentDescription = "Strength and brightness. You can also type a colour code below." }
            .followFinger { x, y -> onPick(x, 1f - y) },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(picked.hue, 1f, 1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        ring(Offset(picked.strength * size.width, (1f - picked.brightness) * size.height))
    }
}

private val rainbow = (0..360 step 60).map { Color.hsv(it.toFloat(), 1f, 1f) }

@Composable
private fun HueBar(hue: Float, onPick: (Float) -> Unit) {
    Canvas(
        Modifier.fillMaxWidth().height(32.dp).clip(MaterialTheme.shapes.small)
            .semantics { contentDescription = "Hue" }
            .followFinger { x, _ -> onPick(x * 360f) },
    ) {
        drawRect(Brush.horizontalGradient(rainbow))
        ring(Offset(hue / 360f * size.width, size.height / 2))
    }
}
