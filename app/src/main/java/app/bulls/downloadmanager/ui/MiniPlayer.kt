package app.bulls.downloadmanager.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R

/** Two lines of text and some air. It grows with the letters that the user has chosen for the phone. */
@Composable
fun miniPlayerHeight(): Dp {
    val lines = textSize(38)
    return with(LocalDensity.current) { maxOf(60.dp, lines.toDp() + 16.dp) }
}

/** The small bar at the lower edge while something plays. A tap opens the whole player. */
@Composable
fun MiniPlayer(modifier: Modifier) {
    val manager = Graph.player
    val item = manager.item ?: return
    val playing = nowPlaying(item)
    val progress = rememberProgress(500)
    // Its place is there at once, so the page is laid out once. Only the picture of the bar moves in.
    val arrival = remember { Animatable(1f) }
    LaunchedEffect(Unit) { arrival.animateTo(0f, tween(Motion.MEDIUM, easing = Motion.arrive)) }
    val track = MaterialTheme.colorScheme.outlineVariant
    val done = MaterialTheme.colorScheme.primary

    Surface(modifier.fillMaxWidth().height(miniPlayerHeight()), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    alpha = 1f - arrival.value
                    translationY = arrival.value * size.height / 2
                }
                .drawBehind {
                    val line = 2.dp.toPx()
                    drawRect(track, size = Size(size.width, line))
                    drawRect(done, size = Size(size.width * progress.part, line))
                }
                .clickable(onClickLabel = "Open the player") { manager.expand() }
                .padding(start = 10.dp, end = 2.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(playing, MaterialTheme.shapes.small, 22.dp, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
                Text(playing.title, Modifier.basicMarquee(), style = MaterialTheme.typography.titleSmall, lineHeight = textSize(20), maxLines = 1)
                val status = when {
                    manager.error != null -> "This file could not be played"
                    playing.artist.isNotEmpty() -> playing.artist
                    manager.willPlay -> "Playing"
                    else -> "Paused"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = textSize(16),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SlimIconButton(if (manager.willPlay) R.drawable.ic_pause else R.drawable.ic_play, if (manager.willPlay) "Pause" else "Play", width = 46.dp) { manager.togglePlay() }
            if (manager.queue.entries.size > 1) SlimIconButton(R.drawable.ic_next, "Next", width = 46.dp) { manager.next() }
            SlimIconButton(R.drawable.ic_close, "Stop and close", width = 46.dp) { manager.close() }
        }
    }
}
