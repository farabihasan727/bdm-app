package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.graphics.Path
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
import app.bulls.downloadmanager.data.GestureAction
import app.bulls.downloadmanager.data.OwnGesture
import app.bulls.downloadmanager.data.Way

/** All gestures in one place: those on the bar, and those that the user draws on a page. */
@Composable
fun GesturesScreen(saved: Controls, onBack: () -> Unit) {
    val editor = Graph.controlsEditor
    val controls = editor.current(saved)
    fun keep(next: Controls) = editor.keep(saved, next)
    // The shape that is being changed. Empty for a new one.
    var editing by remember { mutableStateOf<OwnGesture?>(null) }
    val usual = Controls()
    val reset = controls.copy(swipeTabs = usual.swipeTabs, swipeIn = usual.swipeIn, swipeOut = usual.swipeOut, holdTabs = usual.holdTabs, gestures = usual.gestures)

    BackHandler { onBack() }
    DisposableEffect(Unit) { onDispose { editor.forgetSteps() } }

    SettingsPage("Gestures", onBack, actions = {
        TextButton(onClick = editor::undo, enabled = editor.canUndo) { Text("Undo") }
        TextButton(onClick = { keep(reset) }, enabled = controls != reset) { Text("Reset") }
    }) {
        Group("Draw on a page with two fingers") {
            Note("Move two fingers together in the shape. Scrolling with one finger and zooming stay as they are.")
            Column(Modifier.animateContentSize(Motion.lively())) {
                controls.gestures.forEach { one ->
                    key(one.ways) { OwnGestureRow(one, onChange = { editing = one }) { keep(controls.withoutGesture(one.ways)) } }
                }
            }
            FilledTonalButton(onClick = { editing = OwnGesture(emptyList(), GestureAction.NOTHING) }, modifier = Modifier.fillMaxWidth()) {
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
        GestureMaker(start, controls, close = { editing = null }) { made ->
            editing = null
            val others = if (start.ways.isNotEmpty() && start.ways != made.ways) controls.withoutGesture(start.ways) else controls
            keep(others.with(made))
        }
    }
}

@Composable
private fun OwnGestureRow(gesture: OwnGesture, onChange: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change", role = Role.Button, onClick = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) { GestureShape(gesture.ways, 40.dp) }
        Text(gesture.action.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        SlimIconButton(R.drawable.ic_close, "Remove ${gesture.action.label}", onClick = onRemove)
    }
}

/** A field to draw in with one finger, and below it what the gesture shall do. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GestureMaker(start: OwnGesture, controls: Controls, close: () -> Unit, onDone: (OwnGesture) -> Unit) {
    var ways by remember { mutableStateOf(start.ways) }
    var isTooLong by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf(start.action) }
    val haptics = rememberHaptics()
    val other = controls.actionFor(ways)?.takeIf { ways != start.ways }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // A finger that draws must never pull the sheet away.
        sheetGesturesEnabled = false,
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(if (start.ways.isEmpty()) "Make a gesture" else "Change this gesture", style = MaterialTheme.typography.titleLarge)
            DrawingField(ways, onStep = haptics::tick) { drawn, isLong ->
                ways = if (isLong) emptyList() else drawn
                isTooLong = isLong
            }
            Note(
                when {
                    isTooLong -> "That has too many turns. Up to ${StrokeReader.MOST} straight lines are possible."
                    ways.isEmpty() -> "Draw here with one finger. On a page you use two, so the page does not move."
                    other != null -> "This shape does \"${other.label}\" now. Saving replaces it."
                    else -> "To change the shape, draw again."
                },
            )
            ActionRow("What it does", action, mustChoose = true) { action = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = close, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { onDone(OwnGesture(ways, action)) }, modifier = Modifier.weight(1f), enabled = ways.isNotEmpty() && action != GestureAction.NOTHING) { Text("Save") }
            }
        }
    }
}

@Composable
private fun DrawingField(ways: List<Way>, onStep: () -> Unit, onDrawn: (List<Way>, Boolean) -> Unit) {
    val trace = remember { mutableStateListOf<Offset>() }
    val done = rememberUpdatedState(onDrawn)
    val tick = rememberUpdatedState(onStep)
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
                        trace += finger.position
                        if (reader.add(finger.position.x, finger.position.y)) tick.value()
                        finger = awaitPointerEvent().changes.firstOrNull { it.id == finger.id && it.pressed } ?: break
                    }
                    trace.clear()
                    // A tap is no drawing. It must not throw away the one that is there.
                    if (reader.ways.isNotEmpty()) done.value(reader.ways, reader.isTooLong)
                }
            }
            .drawBehind {
                if (trace.size > 1) {
                    val path = Path().apply {
                        moveTo(trace[0].x, trace[0].y)
                        for (i in 1 until trace.size) lineTo(trace[i].x, trace[i].y)
                    }
                    drawPath(path, color, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (trace.isEmpty()) { if (ways.isEmpty()) AppIcon(R.drawable.ic_gesture, null, size = 44.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant) else GestureShape(ways, 120.dp) }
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
