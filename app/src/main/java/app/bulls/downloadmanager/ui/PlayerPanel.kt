package app.bulls.downloadmanager.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.data.SubtitleSize
import app.bulls.downloadmanager.player.GestureFrame
import app.bulls.downloadmanager.player.PictureShape
import app.bulls.downloadmanager.player.TrackChoice
import kotlinx.coroutines.launch

val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

fun speedLabel(speed: Float) = "${speed.toString().removeSuffix(".0")}x"

/** Everything about the video that is open: quality, sound, subtitles, shape, speed and brightness. */
@Composable
fun PlayerPanel(shape: PictureShape, onShape: (PictureShape) -> Unit, subtitleSize: SubtitleSize, close: () -> Unit) {
    val manager = Graph.player
    val item = manager.item ?: return
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    var brightness by remember { mutableStateOf(GestureFrame.brightnessOf(activity)) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.options.size > 1) {
                Title("Quality")
                Chips(item.options, manager.option, { it.label }) { manager.choose(it) }
            }
            Tracks("Quality", manager.qualities)
            // One sound is no choice.
            Tracks("Sound", manager.sounds.takeIf { it.size > 1 }.orEmpty())
            val subtitles = manager.subtitles
            Tracks("Subtitles", subtitles)
            if (subtitles.isNotEmpty()) {
                Title("Subtitle size")
                Chips(SubtitleSize.entries, subtitleSize, { it.label }) { scope.launch { Graph.settings.setSubtitleSize(it) } }
            }
            if (!item.isAudio) {
                Title("Picture")
                Chips(PictureShape.entries, shape, { it.label }, onShape)
            }
            Title("Speed")
            Chips(playbackSpeeds, manager.speed, ::speedLabel) { manager.chooseSpeed(it) }
            Title("Brightness")
            Slider(brightness ?: 0.5f, {
                brightness = it
                GestureFrame.setBrightness(activity, it.coerceAtLeast(0.01f))
            })
            if (brightness != null) {
                TextButton(onClick = {
                    brightness = null
                    GestureFrame.setBrightness(activity, -1f)
                }) { Text("Use the phone's brightness") }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Tracks(title: String, choices: List<TrackChoice>) {
    if (choices.isEmpty()) return
    Title(title)
    Chips(choices, choices.firstOrNull { it.isSelected }, { it.label }) { it.select() }
}
