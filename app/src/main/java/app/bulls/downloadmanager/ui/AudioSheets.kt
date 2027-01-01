package app.bulls.downloadmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.player.AudioSettings
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.player.SleepMode
import app.bulls.downloadmanager.player.SleepTimer
import app.bulls.downloadmanager.player.SoundPreset
import app.bulls.downloadmanager.player.SoundSettings
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun SheetFrame(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(isOn, null)
    }
}

/** A name, a slider and its value in one line. */
@Composable
private fun SliderRow(name: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(72.dp), style = MaterialTheme.typography.labelLarge, maxLines = 2)
        Slider(value, onChange, Modifier.weight(1f).semantics { contentDescription = name }, enabled, range)
        Text(shown, Modifier.width(60.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SpeedSheet(item: PlayItem, close: () -> Unit) {
    val manager = Graph.player
    val audio = manager.audio
    val choose: (Float) -> Unit = { manager.changeAudio(manager.audio.copy(speed = AudioSettings.tidy(it))) }
    SheetFrame("Playback speed", close) {
        Chips(AudioSettings.speeds, manager.speed, ::speedLabel, choose)
        SliderRow("Fine", manager.speed, AudioSettings.SLOWEST..AudioSettings.FASTEST, speedLabel(manager.speed), true, choose)
        SwitchRow("Skip silence", "Jumps over pauses. Good for lectures, podcasts and voice notes.", audio.skipSilence) { manager.changeAudio(manager.audio.copy(skipSilence = it)) }
        if (item.options.size > 1) {
            Text("Quality", style = MaterialTheme.typography.titleMedium)
            Chips(item.options, manager.option, { it.label }) { manager.choose(it) }
        }
        val sounds = manager.sounds
        if (sounds.size > 1) {
            Text("Sound", style = MaterialTheme.typography.titleMedium)
            Chips(sounds, sounds.firstOrNull { it.isSelected }, { it.label }) { it.select() }
        }
    }
}

@Composable
fun EqualizerSheet(close: () -> Unit) {
    val manager = Graph.player
    val sound = manager.audio.sound
    val bands = manager.effects.bands
    val change: (SoundSettings) -> Unit = { manager.changeAudio(manager.audio.copy(sound = it)) }
    DisposableEffect(Unit) {
        manager.effects.show(true)
        onDispose { manager.effects.show(false) }
    }
    SheetFrame("Equalizer", close) {
        SwitchRow("Use the equalizer", if (sound.isOn) "On for everything in the audio player" else "The sound is played as it is", sound.isOn) { change(sound.copy(isOn = it)) }
        // Who taps a preset wants to hear it.
        Chips(SoundPreset.entries, sound.preset, { it.label }) { change(sound.copy(isOn = true, preset = it)) }
        if (bands != null) {
            val levels = sound.levels(bands)
            bands.hertz.forEachIndexed { index, hertz ->
                SliderRow(hertzLabel(hertz), levels[index].toFloat(), bands.lowest.toFloat()..bands.highest.toFloat(), decibels(levels[index]), sound.isOn) {
                    change(manager.audio.sound.withBand(bands, index, (it / 50).roundToInt() * 50))
                }
            }
        } else {
            Text("This phone has no equalizer that apps can use.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SliderRow("Bass boost", sound.bass.toFloat(), 0f..SoundSettings.MOST.toFloat(), "${sound.bass / 10}%", sound.isOn) { change(manager.audio.sound.copy(bass = (it / 10).roundToInt() * 10)) }
        SliderRow("Volume boost", sound.boost.toFloat(), 0f..SoundSettings.MOST.toFloat(), decibels(sound.boost), sound.isOn) { change(manager.audio.sound.copy(boost = (it / 50).roundToInt() * 50)) }
        if (sound.isOn && sound.boost > SoundSettings.LOUD) {
            Text("Above +6 dB the sound can rattle, and for a long time it is hard on small speakers and on your ears.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun hertzLabel(hertz: Int) = when {
    hertz < 1_000 -> "$hertz Hz"
    hertz % 1_000 == 0 -> "${hertz / 1_000} kHz"
    else -> "%.1f kHz".format(Locale.US, hertz / 1_000f)
}

private fun decibels(level: Int) = if (level == 0) "0 dB" else "%+.1f dB".format(Locale.US, level / 100f)

@Composable
fun SleepSheet(close: () -> Unit) {
    val sleep = Graph.player.sleep
    var custom by remember { mutableStateOf("") }
    val minutes = custom.toIntOrNull()?.takeIf { it in 1..SleepTimer.LONGEST_MINUTES }
    val start: (Int) -> Unit = {
        sleep.start(it)
        close()
    }
    SheetFrame("Sleep timer", close) {
        Text(
            when (sleep.mode) {
                SleepMode.OFF -> "The sound becomes quiet in the last seconds and then stops."
                SleepMode.TIME -> "Stops in ${clock(sleep.leftMs + 999)}"
                SleepMode.TRACK -> "Stops at the end of this track"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Chips(listOf(0, 10, 15, 30, 45, 60), 0.takeIf { sleep.mode == SleepMode.OFF }, { if (it == 0) "Off" else "$it min" }) {
            if (it > 0) return@Chips start(it)
            sleep.cancel()
            close()
        }
        Chips(listOf(SleepMode.TRACK), sleep.mode, { "End of current track" }) {
            sleep.startAtTrackEnd()
            close()
        }
        if (sleep.mode == SleepMode.TIME) FilledTonalButton(onClick = { start(((sleep.leftMs + 59_999) / 60_000).toInt() + 10) }) { Text("10 minutes more") }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            OutlinedTextField(
                value = custom,
                onValueChange = { text -> custom = text.filter { it in '0'..'9' }.take(3) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Custom minutes") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (minutes != null) start(minutes) }),
            )
            Button(onClick = { if (minutes != null) start(minutes) }, enabled = minutes != null) { Text("Start") }
        }
    }
}

@Composable
fun QueueSheet(close: () -> Unit) {
    val manager = Graph.player
    val order = manager.queue.inOrder
    val current = order.indexOfFirst { it.id == manager.currentId }
    val list = rememberLazyListState((current - 1).coerceAtLeast(0))
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Up next", style = MaterialTheme.typography.titleLarge)
                Text("${current + 1} of ${order.size}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (current in 0 until order.lastIndex) TextButton(onClick = { manager.clearUpcoming() }) { Text("Clear upcoming") }
        }
        LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), list) {
            items(order, key = { it.id }, contentType = { "track" }) { entry ->
                val place = order.indexOf(entry)
                val isCurrent = place == current
                val ink = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurface
                Row(
                    Modifier.animateItem().fillMaxWidth()
                        .background(if (isCurrent) scheme.secondaryContainer else Color.Transparent)
                        .clickable(onClickLabel = "Play") { manager.jumpTo(entry.id) }
                        .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(if (isCurrent) R.drawable.ic_volume_up else R.drawable.ic_music, if (isCurrent) "Plays now" else null, size = 20.dp, tint = if (isCurrent) ink else scheme.onSurfaceVariant)
                    Text(
                        entry.item.title,
                        Modifier.weight(1f).padding(horizontal = 12.dp),
                        color = ink,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (place > 0) SlimIconButton(R.drawable.ic_up, "Move up", ink, 40.dp) { manager.move(entry.id, place - 1) }
                    if (place < order.lastIndex) SlimIconButton(R.drawable.ic_down, "Move down", ink, 40.dp) { manager.move(entry.id, place + 1) }
                    SlimIconButton(R.drawable.ic_close, "Remove from the queue", ink, 44.dp) { manager.remove(entry.id) }
                }
            }
        }
    }
}
