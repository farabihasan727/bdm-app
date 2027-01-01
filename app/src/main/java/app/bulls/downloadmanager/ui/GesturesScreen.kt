package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.StrokeReader
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.Drawing
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.data.OwnGesture

/** All gestures in one place: those on the bar, and those that the user draws on a page. */
@Composable
fun GesturesScreen(saved: Controls, onBack: () -> Unit) {
    val editor = Graph.controlsEditor
    val controls = editor.current(saved)
    fun keep(next: Controls) = editor.keep(saved, next)
    // The shape that is being changed. Empty for a new one.
    var editing by remember { mutableStateOf<Draft?>(null) }
    val usual = Controls()
    val reset = controls.copy(swipeTabs = usual.swipeTabs, swipeIn = usual.swipeIn, swipeOut = usual.swipeOut, holdTabs = usual.holdTabs, gestures = usual.gestures)

    BackHandler { onBack() }
    DisposableEffect(Unit) { onDispose { editor.forgetSteps() } }

    SettingsPage("Gestures", onBack, actions = {
        TextButton(onClick = editor::undo, enabled = editor.canUndo) { Text("Undo") }
        TextButton(onClick = { keep(reset) }, enabled = controls != reset) { Text("Reset") }
    }) {
        Group("Draw on a page with two fingers") {
            Note("Move two fingers together in the shape. Any shape works: a corner, a circle, a letter. Size and speed do not matter, and scrolling and zooming stay as they are.")
            Column(Modifier.animateContentSize(Motion.lively())) {
                controls.gestures.forEach { one ->
                    key(one.drawing) { OwnGestureRow(one, onChange = { editing = Draft(one) }) { keep(controls.withoutGesture(one)) } }
                }
            }
            FilledTonalButton(onClick = { editing = Draft(null) }, modifier = Modifier.fillMaxWidth()) {
                AppIcon(R.drawable.ic_add, null, size = 20.dp)
                Text("Make a gesture", Modifier.padding(start = 8.dp))
            }
        }
        HorizontalDivider()
        Group("On the bar") {
            val inward = if (controls.addressAtBottom) "up" else "down"
            val outward = if (controls.addressAtBottom) "down" else "up"
            SwitchSetting("Swipe the address sideways", "Goes to the next or previous tab.", controls.swipeTabs) { keep(controls.copy(swipeTabs = it)) }
            ActionRow("Swipe the bar $inward", controls.swipeIn) { keep(controls.copy(swipeIn = it)) }
            ActionRow("Swipe the bar $outward", controls.swipeOut) { keep(controls.copy(swipeOut = it)) }
            ActionRow("Hold the tabs button", controls.holdTabs) { keep(controls.copy(holdTabs = it)) }
        }
    }

    editing?.let { start ->
        GestureMaker(start.old, controls, close = { editing = null }) { made ->
            editing = null
            keep((start.old?.let(controls::withoutGesture) ?: controls).with(made))
        }
    }
}

/** [old] is null for a new one. */
private class Draft(val old: OwnGesture?)

@Composable
private fun OwnGestureRow(gesture: OwnGesture, onChange: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change", role = Role.Button, onClick = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) { GestureShape(gesture.drawing, 40.dp) }
        Text(gesture.action.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        SlimIconButton(R.drawable.ic_close, "Remove ${gesture.action.label}", onClick = onRemove)
    }
}

/** A field to draw in with one finger, ready shapes for a tap, and what the gesture shall do. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GestureMaker(old: OwnGesture?, controls: Controls, close: () -> Unit, onDone: (OwnGesture) -> Unit) {
    var drawing by remember { mutableStateOf(old?.drawing) }
    var action by remember { mutableStateOf(old?.action ?: GestureAction.NOTHING) }
    val haptics = rememberHaptics()
    val others = remember(old, controls) { old?.let(controls::withoutGesture) ?: controls }
    val other = drawing?.let(others::actionFor)

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // A finger that draws must never pull the sheet away.
        sheetGesturesEnabled = false,
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(if (old == null) "Make a gesture" else "Change this gesture", style = MaterialTheme.typography.titleLarge)
            DrawingField(drawing) {
                haptics.tick()
                drawing = it
            }
            Note(
                when {
                    drawing == null -> "Draw any shape here with one finger, or take a ready one. On a page you use two fingers."
                    other != null -> "This is very close to the shape for \"${other.label}\". Saving replaces it."
                    else -> "To change the shape, just draw again."
                },
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Drawing.ready.forEach { one ->
                    val isChosen = drawing?.isLike(one) == true
                    val colors = MaterialTheme.colorScheme
                    Box(
                        Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(if (isChosen) colors.secondaryContainer else colors.surfaceContainerHighest)
                            .selectable(isChosen, role = Role.RadioButton) { drawing = one },
                        contentAlignment = Alignment.Center,
                    ) { GestureShape(one, 38.dp, if (others.actionFor(one) != null) colors.outline else colors.primary) }
                }
            }
            ActionRow("What it does", action, mustChoose = true) { action = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = close, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { drawing?.let { onDone(OwnGesture(it, action)) } }, modifier = Modifier.weight(1f), enabled = drawing != null && action != GestureAction.NOTHING) { Text("Save") }
            }
        }
    }
}

@Composable
private fun DrawingField(drawing: Drawing?, onDrawn: (Drawing) -> Unit) {
    val trace = remember { mutableStateListOf<Offset>() }
    val done = rememberUpdatedState(onDrawn)
    val color = MaterialTheme.colorScheme.primary
    Box(
        Modifier.fillMaxWidth().height(210.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .pointerInput(Unit) {
                awaitEachGesture {
                    var finger = awaitFirstDown()
                    val reader = StrokeReader(GESTURE_STEP.toPx())
                    trace.clear()
                    while (true) {
                        finger.consume()
                        if (reader.add(finger.position.x, finger.position.y)) trace += finger.position
                        finger = awaitPointerEvent().changes.firstOrNull { it.id == finger.id && it.pressed } ?: break
                    }
                    trace.clear()
                    // A tap is no drawing. It must not throw away the one that is there.
                    reader.drawing()?.let { done.value(it) }
                }
            }
            .drawBehind { if (trace.size > 1) drawPath(trace.toPath(), color, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) },
        contentAlignment = Alignment.Center,
    ) {
        if (trace.isEmpty()) { if (drawing == null) AppIcon(R.drawable.ic_gesture, null, size = 44.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant) else GestureShape(drawing, 200.dp, thickness = 0.035f) }
    }
}

/** A row that opens the list of everything a gesture can do. */
@Composable
internal fun ActionRow(title: String, chosen: GestureAction, mustChoose: Boolean = false, onChoose: (GestureAction) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change", role = Role.Button) { isOpen = true }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(if (mustChoose && chosen == GestureAction.NOTHING) "Choose" else chosen.label)
        }
        Box {
            AppIcon(R.drawable.ic_expand, null)
            DropdownMenu(isOpen, { isOpen = false }, Modifier.heightIn(max = 420.dp)) {
                GestureAction.entries.filterNot { mustChoose && it == GestureAction.NOTHING }.forEach { action ->
                    DropdownMenuItem(
                        { Text(action.label) },
                        {
                            isOpen = false
                            onChoose(action)
                        },
                        trailingIcon = { if (action == chosen) AppIcon(R.drawable.ic_check, "Chosen", size = 20.dp) },
                    )
                }
            }
        }
    }
}
