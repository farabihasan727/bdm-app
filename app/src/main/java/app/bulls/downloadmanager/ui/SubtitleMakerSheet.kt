package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.subtitle.MissingParts
import app.bulls.downloadmanager.subtitle.SpeechModel
import app.bulls.downloadmanager.subtitle.SpokenLanguage
import app.bulls.downloadmanager.subtitle.SubtitleJob
import app.bulls.downloadmanager.subtitle.SubtitleProgress
import app.bulls.downloadmanager.subtitle.SubtitleSource
import app.bulls.downloadmanager.subtitle.TargetLanguage
import app.bulls.downloadmanager.util.formatBytes
import java.io.IOException

/** What was chosen last time. Series often have the same language in every episode. */
private object LastChoice {
    var spoken: SpokenLanguage? = null
    var target = TargetLanguage.AS_SPOKEN
}

/** Asks for the languages and starts the subtitle maker, or shows how far it is with this video. */
@Composable
fun SubtitleMakerSheet(source: SubtitleSource, title: String, isSecret: Boolean, askPermission: () -> Unit, isSound: Boolean = false, close: () -> Unit) {
    val maker = Graph.subtitleMaker
    val jobs by maker.jobs.collectAsState()
    val current = jobs.firstOrNull { it.job.source == source }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text(if (isSound) "Generate transcript (.srt)" else "Generate subtitles (.srt)", style = MaterialTheme.typography.titleLarge)
            if (current != null) {
                Progress(current, isSound)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { maker.cancel(source) }, modifier = Modifier.weight(1f)) { Text("Stop") }
                    Button(onClick = close, modifier = Modifier.weight(1f)) { Text("Hide") }
                }
            } else {
                Languages(title, isSound) { spoken, target ->
                    askPermission()
                    maker.add(SubtitleJob(source, title, isSecret, spoken, target))
                }
            }
        }
    }
}

@Composable
private fun Progress(progress: SubtitleProgress, isSound: Boolean) {
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(subtitleStatus(progress))
        SubtitleBar(progress)
        Text(
            if (isSound) "You can hide this, listen to something or switch the screen off. The text appears in the player when it is ready."
            else "You can hide this, watch something or switch the screen off. The subtitles are turned on by themselves when they are ready.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

fun subtitleStatus(progress: SubtitleProgress): String =
    "Subtitles: ${progress.step.label.lowercase()}${if (progress.percent >= 0) " ${progress.percent}%" else ""}"

@Composable
fun SubtitleBar(progress: SubtitleProgress) {
    if (progress.percent >= 0) LinearProgressIndicator({ progress.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun ColumnScope.Languages(title: String, isSound: Boolean, start: (SpokenLanguage, TargetLanguage) -> Unit) {
    var spoken by remember { mutableStateOf(LastChoice.spoken) }
    var target by remember { mutableStateOf(LastChoice.target) }
    var missing by remember { mutableStateOf<MissingParts?>(null) }
    LaunchedEffect(spoken, target) {
        missing = null
        val chosen = spoken ?: return@LaunchedEffect
        missing = try {
            Graph.subtitleModels.missing(target.modelFor(chosen))
        } catch (_: IOException) {
            null // The size is only a preview. The work itself checks again and explains what is wrong.
        }
    }

    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (isSound) "Spoken in the recording" else "Spoken in the video", style = MaterialTheme.typography.titleMedium)
        Chips(SpokenLanguage.entries, spoken, { it.label }) { spoken = it }
        val hint = when {
            spoken?.let(target::modelFor) == SpeechModel.WHISPER_ENGLISH -> "Translated into English while listening. This takes longer, and the meaning can be wrong in places."
            spoken == SpokenLanguage.AUTO -> "Choose the language if you know it. Japanese, Korean, Chinese and English then use a better model. Bengali speech is not understood well."
            spoken?.model == SpeechModel.WHISPER -> "For this language the text is less exact than for Japanese, Korean, Chinese and English."
            else -> null
        }
        if (hint != null) Hint(hint)
        Text(if (isSound) "Language of the text" else "Subtitle language", style = MaterialTheme.typography.titleMedium)
        Chips(TargetLanguage.entries, target, { it.label }) { target = it }
        missing?.takeIf { !it.isEmpty }?.let { Hint("Only once: downloads the AI model (${formatBytes(it.remaining)}).") }
        Hint("Made by AI on this phone, free and without sending the sound anywhere. Names, songs and fast talk can be wrong.")
    }
    val needsDownload = missing?.isEmpty == false
    Button(
        onClick = {
            val chosen = spoken ?: return@Button
            LastChoice.spoken = chosen
            LastChoice.target = target
            start(chosen, target)
        },
        enabled = spoken != null,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) { Text(if (spoken == null) "Choose the spoken language" else if (needsDownload) "Download and start" else "Start") }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun <T> Chips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) }) }
    }
}
