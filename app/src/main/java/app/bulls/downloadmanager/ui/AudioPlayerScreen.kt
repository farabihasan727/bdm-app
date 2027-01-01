package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.player.RepeatChoice
import app.bulls.downloadmanager.player.SleepMode
import kotlinx.coroutines.launch

private enum class AudioSheet { NONE, SPEED, EQUALIZER, SLEEP, QUEUE }

/** The audio player in full size. Back or a swipe down makes it small again, and the sound goes on. */
@Composable
fun AudioPlayerScreen(askPermission: () -> Unit) {
    val manager = Graph.player
    val item = manager.item ?: return
    val playing = nowPlaying(item)
    val progress = rememberProgress(250)
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf(AudioSheet.NONE) }
    var wantsLyrics by rememberSaveable { mutableStateOf(false) }
    val showsLyrics = wantsLyrics && !playing.isMasked

    // 0 when it covers the screen, 1 when it is below the lower edge. Only the picture moves.
    val drop = remember { Animatable(1f) }
    var height by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) { drop.animateTo(0f, tween(Motion.MEDIUM, easing = Motion.arrive)) }
    val leave: () -> Unit = {
        scope.launch {
            drop.animateTo(1f, tween(Motion.MEDIUM))
            manager.collapse()
        }
    }
    BackHandler { leave() }

    Surface(
        Modifier.fillMaxSize()
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .graphicsLayer { translationY = drop.value * size.height }
            .draggable(
                rememberDraggableState { delta -> scope.launch { drop.snapTo((drop.value + delta / height).coerceIn(0f, 1f)) } },
                Orientation.Vertical,
                onDragStopped = { velocity -> if (drop.value > 0.25f || velocity > height * 1.5f) leave() else drop.animateTo(0f, tween(Motion.SHORT)) },
            ),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            TopRow(leave) { sheet = AudioSheet.SLEEP }
            val picture: @Composable (Modifier) -> Unit = { place ->
                if (showsLyrics) {
                    LyricsPanel(item, progress, askPermission, place)
                } else {
                    Box(place, contentAlignment = Alignment.Center) {
                        // As large as both directions allow, and always a square.
                        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Cover(playing, MaterialTheme.shapes.extraLarge, 72.dp, Modifier.size(minOf(maxWidth, maxHeight, 420.dp)))
                        }
                    }
                }
            }
            val controls: @Composable (Modifier) -> Unit = { place ->
                Column(place, horizontalAlignment = Alignment.CenterHorizontally) {
                    Titles(playing)
                    SeekBar(progress)
                    Buttons()
                    ActionStrip(item, playing.isMasked, showsLyrics, { wantsLyrics = !wantsLyrics }) { sheet = it }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                if (maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        picture(Modifier.weight(0.8f).fillMaxHeight().padding(bottom = 12.dp))
                        controls(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        picture(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (showsLyrics) 8.dp else 32.dp, vertical = 8.dp))
                        controls(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp))
                    }
                }
            }
        }
    }

    val close = { sheet = AudioSheet.NONE }
    when (sheet) {
        AudioSheet.NONE -> Unit
        AudioSheet.SPEED -> SpeedSheet(item, close)
        AudioSheet.EQUALIZER -> EqualizerSheet(close)
        AudioSheet.SLEEP -> SleepSheet(close)
        AudioSheet.QUEUE -> if (!playing.isMasked) QueueSheet(close)
    }
}

@Composable
private fun TopRow(leave: () -> Unit, onTimer: () -> Unit) {
    val sleep = Graph.player.sleep
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIconButton(R.drawable.ic_down, "Make the player small", onClick = leave)
        Box(Modifier.weight(1f))
        if (sleep.mode != SleepMode.OFF) {
            Surface(onClick = onTimer, shape = MaterialTheme.pill, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    val ink = MaterialTheme.colorScheme.onSecondaryContainer
                    AppIcon(R.drawable.ic_timer, "Sleep timer", size = 18.dp, tint = ink)
                    Text(if (sleep.mode == SleepMode.TRACK) "End of track" else clock(sleep.leftMs + 999), color = ink, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Box(Modifier.size(8.dp))
    }
}

@Composable
private fun Titles(playing: NowPlaying) {
    val manager = Graph.player
    Text(
        playing.title,
        Modifier.padding(horizontal = 8.dp).basicMarquee(iterations = Int.MAX_VALUE),
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
    )
    val people = listOf(playing.artist, playing.album).filter { it.isNotEmpty() }.joinToString(" – ")
    if (people.isNotEmpty()) {
        Text(
            people,
            Modifier.padding(horizontal = 8.dp).basicMarquee(iterations = Int.MAX_VALUE),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
    }
    val error = manager.error
    if (error != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { manager.retry() }) { Text("Try again") }
        }
    } else if (playing.details.isNotEmpty()) {
        Surface(Modifier.padding(top = 8.dp), shape = MaterialTheme.pill, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                playing.details,
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun SeekBar(progress: PlayProgress) {
    val manager = Graph.player
    // While the finger is on the bar, the bar and the time follow the finger and not the sound.
    var dragged by remember(manager.currentId) { mutableStateOf<Float?>(null) }
    Slider(
        value = dragged ?: progress.part,
        onValueChange = { dragged = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).semantics { contentDescription = "Position" },
        enabled = progress.durationMs > 0,
        onValueChangeFinished = {
            dragged?.let { manager.seekTo((it * progress.durationMs).toLong()) }
            progress.refresh()
            dragged = null
        },
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val shown = dragged?.let { (it * progress.durationMs).toLong() } ?: progress.positionMs
        Text(clock(shown), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppIconButton(R.drawable.ic_replay_10, "Back 10 seconds") {
            manager.seekBy(-10)
            progress.refresh()
        }
        Box(Modifier.size(16.dp))
        AppIconButton(R.drawable.ic_forward_10, "Forward 10 seconds") {
            manager.seekBy(10)
            progress.refresh()
        }
        Text(
            if (progress.durationMs > 0) clock(progress.durationMs) else "--:--",
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun Buttons() {
    val manager = Graph.player
    val haptics = rememberHaptics()
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        SlimIconButton(R.drawable.ic_shuffle, if (manager.isShuffled) "Shuffle is on" else "Shuffle is off", tint = if (manager.isShuffled) on else off) {
            haptics.tick()
            manager.shuffle(!manager.isShuffled)
        }
        RoundButton(R.drawable.ic_previous, "Previous", 56, 30, Color.Transparent, MaterialTheme.colorScheme.onSurface) { manager.previous() }
        RoundButton(
            if (manager.willPlay) R.drawable.ic_pause else R.drawable.ic_play,
            if (manager.willPlay) "Pause" else "Play",
            76,
            38,
            on,
            MaterialTheme.colorScheme.onPrimary,
        ) {
            haptics.tick()
            manager.togglePlay()
        }
        RoundButton(R.drawable.ic_next, "Next", 56, 30, Color.Transparent, MaterialTheme.colorScheme.onSurface) { manager.next() }
        val repeat = manager.repeat
        SlimIconButton(if (repeat == RepeatChoice.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat, repeat.label, tint = if (repeat == RepeatChoice.OFF) off else on) {
            haptics.tick()
            manager.repeat(repeat.next)
        }
    }
}

@Composable
private fun RoundButton(@DrawableRes icon: Int, description: String, size: Int, iconSize: Int, color: Color, ink: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.size(size.dp), shape = CircleShape, color = color) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppIcon(icon, description, size = iconSize.dp, tint = ink) }
    }
}

@Composable
private fun ActionStrip(item: PlayItem, isMasked: Boolean, showsLyrics: Boolean, onLyrics: () -> Unit, open: (AudioSheet) -> Unit) {
    val manager = Graph.player
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        val part = Modifier.weight(1f)
        Action(R.drawable.ic_speed, if (manager.speed == 1f) "Speed" else speedLabel(manager.speed), manager.speed != 1f || manager.audio.skipSilence, part) { open(AudioSheet.SPEED) }
        Action(R.drawable.ic_equalizer, "Equalizer", manager.audio.sound.isOn, part) { open(AudioSheet.EQUALIZER) }
        Action(R.drawable.ic_timer, "Timer", manager.sleep.mode != SleepMode.OFF, part) { open(AudioSheet.SLEEP) }
        // These would tell what is in the locked vault.
        if (!isMasked) Action(R.drawable.ic_lyrics, if (item.isAudio) "Lyrics" else "Text", showsLyrics, part, onClick = onLyrics)
        if (!isMasked) Action(R.drawable.ic_queue, "Queue", false, part) { open(AudioSheet.QUEUE) }
        if (!isMasked && manager.hasVideo) Action(R.drawable.ic_movie, "Video", false, part, "Switch to video") { manager.switchToVideo() }
    }
}

@Composable
private fun Action(@DrawableRes icon: Int, label: String, isOn: Boolean, modifier: Modifier, description: String? = null, onClick: () -> Unit) {
    val color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = description, role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AppIcon(icon, null, tint = color)
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
