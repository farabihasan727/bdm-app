package app.bulls.downloadmanager.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.media3.common.C
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.player.PlayItem
import java.util.Locale
import kotlinx.coroutines.delay

/** What may be shown about the sound that plays. */
@Immutable
data class NowPlaying(val title: String, val artist: String, val album: String, val details: String, val cover: Bitmap?, val isMasked: Boolean)

/** Sound from the vault goes on while the vault is locked, but then nobody can read here what it is. */
fun isMasked(item: PlayItem): Boolean = item.isSecret && !Graph.vaultLock.isUnlocked

@Composable
fun nowPlaying(item: PlayItem): NowPlaying {
    val info = Graph.player.info
    if (isMasked(item)) return NowPlaying("Private audio", "", "", "", null, isMasked = true)
    val details = listOfNotNull(info?.badge, info?.sampling).filter { it.isNotEmpty() }.joinToString("   ")
    return NowPlaying(info?.title.orEmpty().ifEmpty { item.title }, info?.artist.orEmpty(), info?.album.orEmpty(), details, info?.cover, isMasked = false)
}

/** Where the sound is. Read a few times a second, and not at all while the screen is off. */
@Stable
class PlayProgress {
    var positionMs by mutableLongStateOf(0L)
        private set

    /** 0 until it is known. */
    var durationMs by mutableLongStateOf(0L)
        private set
    val part: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    fun refresh() {
        val active = Graph.player.player
        positionMs = active?.currentPosition?.coerceAtLeast(0) ?: 0
        durationMs = active?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    }
}

@Composable
fun rememberProgress(everyMs: Long): PlayProgress {
    val progress = remember { PlayProgress() }
    val id = Graph.player.currentId
    LaunchedEffect(progress, id) {
        while (true) {
            // No pictures are drawn while the app is not visible, so this waits until it is.
            withFrameNanos {}
            progress.refresh()
            delay(everyMs)
        }
    }
    return progress
}

/** 02:05, or 1:02:05 for long ones. */
fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val short = "%02d:%02d".format(Locale.US, seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$short" else short
}

/** The cover from the file. Without one: the grooves of a record in the app's own warm colours. */
@Composable
fun Cover(playing: NowPlaying, shape: Shape, iconSize: Dp, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
        val cover = playing.cover
        if (cover != null) {
            Image(remember(cover) { cover.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val groove = scheme.onPrimaryContainer
            val label = scheme.primary
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val radius = size.minDimension / 2
                    // From the outside to the inside each ring lies on the one before, so the colour grows deeper.
                    for (ring in listOf(1.2f, 0.95f, 0.72f, 0.5f)) drawCircle(groove.copy(alpha = 0.06f), radius * ring)
                    drawCircle(label.copy(alpha = 0.22f), radius * 0.34f)
                },
            )
            AppIcon(if (playing.isMasked) R.drawable.ic_lock else R.drawable.ic_music, null, size = iconSize, tint = scheme.onPrimaryContainer)
        }
    }
}
