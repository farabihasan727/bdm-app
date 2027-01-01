package app.bulls.downloadmanager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.player.LyricsParser
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.subtitle.SubtitleLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The words to the sound. The line that is heard lights up, and a tap on any line jumps there. */
@Composable
fun LyricsPanel(item: PlayItem, progress: PlayProgress, askPermission: () -> Unit, modifier: Modifier) {
    val manager = Graph.player
    val scope = rememberCoroutineScope()
    val address = item.options.first().url
    // Null while the phone is looking for them.
    var lines by remember(address) { mutableStateOf<List<SubtitleLine>?>(null) }
    LaunchedEffect(address, item.subtitles, manager.lyricsVersion) { lines = Graph.lyrics.find(item) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file == null) return@rememberLauncherForActivityResult
        scope.launch { if (Graph.lyrics.choose(item, file)) manager.lyricsChanged() else Graph.tabs.message = "This file has no lyrics with times in it." }
    }
    // Android knows no type for .lrc, so every file is offered. The vault would lock while the choice is open.
    val choose: (() -> Unit)? = if (item.isSecret) null else ({ picker.launch(arrayOf("*/*")) })

    val found = lines
    when {
        found == null -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        found.isEmpty() -> NoLyrics(item, choose, askPermission, modifier)
        else -> Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Lines(found, progress, Modifier.weight(1f))
            if (choose != null) TextButton(onClick = choose) { Text("Choose another file") }
        }
    }
}

@Composable
private fun Lines(lines: List<SubtitleLine>, progress: PlayProgress, modifier: Modifier) {
    val manager = Graph.player
    val list = rememberLazyListState()
    val active by remember(lines) { derivedStateOf { LyricsParser.activeIndex(lines, progress.positionMs) } }
    val isDragged by list.interactionSource.collectIsDraggedAsState()
    // Who reads ahead is left alone for a few seconds.
    var follows by remember { mutableStateOf(true) }
    LaunchedEffect(isDragged) {
        if (isDragged) {
            follows = false
        } else if (!follows) {
            delay(3_000)
            follows = true
        }
    }
    LaunchedEffect(lines, active, follows) {
        if (follows && active >= 0) list.animateScrollToItem(active, -list.layoutInfo.viewportSize.height / 3)
    }
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(vertical = 24.dp)) {
        itemsIndexed(lines) { index, line ->
            val isActive = index == active
            val color by animateColorAsState(if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, tween(Motion.SHORT), label = "line")
            Text(
                line.text,
                Modifier.fillMaxWidth().clickable(onClickLabel = "Play from here") {
                    manager.seekTo(line.startMs)
                    progress.refresh()
                    follows = true
                }.padding(horizontal = 16.dp, vertical = 8.dp),
                color = color,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun NoLyrics(item: PlayItem, choose: (() -> Unit)?, askPermission: () -> Unit, modifier: Modifier) {
    val source = item.source
    val jobs by Graph.subtitleMaker.jobs.collectAsState()
    val job = jobs.firstOrNull { it.job.source == source }
    var isMaking by remember { mutableStateOf(false) }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        AppIcon(R.drawable.ic_lyrics, null, size = 44.dp, tint = MaterialTheme.colorScheme.primary)
        Text("No lyrics or transcript yet", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (job != null) {
            Text(subtitleStatus(job), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            SubtitleBar(job)
            Text("The text appears here by itself when it is ready.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        } else if (source != null) {
            Text(
                "This phone can listen and write down what is said. It works best for speech, less well for songs.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = { isMaking = true }) { Text("Generate Transcript (.srt)") }
        }
        if (choose != null) TextButton(onClick = choose) { Text("Choose a .lrc or .srt file") }
    }
    if (isMaking && source != null) SubtitleMakerSheet(source, item.title, item.isSecret || item.positionKey == null, askPermission, isSound = true) { isMaking = false }
}
