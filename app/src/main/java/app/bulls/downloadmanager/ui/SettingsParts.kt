package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.extractor.friendlyError
import app.bulls.downloadmanager.util.Room
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The frame of every settings page: the way back, its name, and below that what can be chosen. */
@Composable
internal fun SettingsPage(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader(title, onBack, actions)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
}

@Composable
internal fun SettingsHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SlimIconButton(R.drawable.ic_back, "Back", onClick = onBack)
        OneLine(title, Modifier.weight(1f).padding(start = 8.dp).semantics { heading() }, MaterialTheme.typography.titleLarge)
        actions()
    }
}

/** Settings that belong together, below their name. */
@Composable
internal fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
internal fun Setting(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
internal fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun <T> Options(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val widest = widestOf(options.map(label), MaterialTheme.typography.labelLarge) + with(LocalDensity.current) { OPTION_EDGES.roundToPx() }
    var width by remember { mutableIntStateOf(0) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().onSizeChanged { width = it.width }) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                option == selected,
                { onSelect(option) },
                SegmentedButtonDefaults.itemShape(index, options.size, MaterialTheme.pill),
                // The check mark goes before a word gets smaller. The colour shows the choice as well.
                icon = { if (Room.fits(width, widest, options.size)) SegmentedButtonDefaults.Icon(option == selected) },
            ) {
                OneLine(label(option))
            }
        }
    }
}

/** The edges of a choice, the check mark, and the gap behind it. */
private val OPTION_EDGES = 50.dp

@Composable
internal fun SwitchSetting(title: String, note: String, value: Boolean, isEnabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        // The whole row answers, so nobody has to hit the small switch.
        Modifier.fillMaxWidth().toggleable(value, enabled = isEnabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f).graphicsLayer { alpha = if (isEnabled) 1f else 0.5f }) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(note)
        }
        Switch(value, onCheckedChange = null, enabled = isEnabled)
    }
}

/** A setting that opens something else, or does something at once. */
@Composable
internal fun ButtonSetting(title: String, note: String, button: String, isEnabled: Boolean = true, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note(note)
        }
        FilledTonalButton(onClick = onClick, enabled = isEnabled) { Text(button) }
    }
}

@Composable
internal fun NumberSetting(title: String, note: String?, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Setting("$title: ${position.roundToInt()}") {
        if (note != null) Note(note)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onChange(position.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = max - min - 1,
        )
    }
}

/** A slider in steps of [step] percent. The app follows while it moves. */
@Composable
internal fun Steps(title: String, value: Int, range: IntRange, step: Int, onTry: (Int) -> Unit, onDone: (Int) -> Unit) {
    fun snapped(position: Float) = ((position / step).roundToInt() * step).coerceIn(range)
    // A tap moves the slider and lets go before the page is drawn again. Then only this knows the new value.
    var latest by remember(value) { mutableIntStateOf(value) }
    Column {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text("$value%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = {
                if (snapped(it) != latest) {
                    latest = snapped(it)
                    onTry(latest)
                }
            },
            onValueChangeFinished = { onDone(latest) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
    }
}

/** A button that fetches something newer and then says how it went. */
@Composable
internal fun UpdateRow(title: String, detail: String, update: suspend () -> String) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ButtonSetting(title, detail, if (busy) "Updating" else "Update", isEnabled = !busy) {
        scope.launch {
            busy = true
            Graph.tabs.message = try {
                update()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                friendlyError(e.message)
            } finally {
                busy = false
            }
        }
    }
}
