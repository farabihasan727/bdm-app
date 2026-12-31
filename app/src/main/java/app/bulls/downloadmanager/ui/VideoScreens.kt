package app.bulls.downloadmanager.ui

import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.PlayerView
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.PageScript
import app.bulls.downloadmanager.data.SubtitleSize
import app.bulls.downloadmanager.player.GestureFrame
import app.bulls.downloadmanager.player.PictureShape
import app.bulls.downloadmanager.player.SeekGestures
import app.bulls.downloadmanager.player.VideoView
import app.bulls.downloadmanager.player.VideoZoom
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/** Hides the system bars and turns the phone to fit the video, then puts everything back. */
@Composable
private fun VideoWindow(isWide: Boolean?) {
    val activity = LocalActivity.current
    LaunchedEffect(isWide) {
        activity?.requestedOrientation = when (isWide) {
            true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            false -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(Unit) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        // When a swipe brings the clock back for a moment, it is over the video and has to be white.
        val lightStatus = controller?.isAppearanceLightStatusBars == true
        val lightNavigation = controller?.isAppearanceLightNavigationBars == true
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = lightStatus
            controller?.isAppearanceLightNavigationBars = lightNavigation
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            GestureFrame.setBrightness(activity, -1f)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** A short message in the middle of the video, such as "Volume 40%". */
private class Hint {
    var text by mutableStateOf("")
    var number by mutableIntStateOf(0)

    fun show(message: String) {
        text = message
        number++
    }
}

@Composable
private fun HintText(hint: Hint, modifier: Modifier) {
    LaunchedEffect(hint.number) {
        delay(900)
        hint.text = ""
    }
    if (hint.text.isNotEmpty()) {
        Surface(modifier, shape = MaterialTheme.shapes.large, color = OverVideo.message) {
            Text(hint.text, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = OverVideo.content)
        }
    }
}

@Composable
private fun BarButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { AppIcon(icon, description, tint = OverVideo.content) }
}

/** "175%" while two fingers change the size of the picture, and a moment longer. No Surface: that would catch a finger. */
@Composable
private fun ZoomBadge(zoom: VideoZoom, isShown: Boolean, modifier: Modifier) {
    val alpha by animateFloatAsState(if (isShown) 1f else 0f, tween(if (isShown) 80 else 250), label = "zoom")
    if (alpha == 0f) return
    Text(
        "${zoom.percent}%",
        modifier.graphicsLayer { this.alpha = alpha }
            .background(OverVideo.message, MaterialTheme.shapes.large)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        color = OverVideo.content,
        style = MaterialTheme.typography.headlineSmall,
    )
}

/** Shown while the finger is held: "2x >>" or "<< 2x" and the place in the video. */
@Composable
private fun HoldPill(forward: Boolean, target: Long?, modifier: Modifier) {
    Surface(modifier.safeDrawingPadding().padding(top = 12.dp), shape = CircleShape, color = OverVideo.message) {
        val text = if (forward) "2x >>" else "<< 2x" + if (target != null) "   ${clock(target)}" else ""
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = OverVideo.content, style = MaterialTheme.typography.titleSmall)
    }
}

/** Shown while the finger moves sideways: how far, and where the video will go on. */
@Composable
private fun SeekPreview(target: Long, from: Long, duration: Long, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = OverVideo.message) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text((if (target < from) "-" else "+") + clock(abs(target - from)), color = OverVideo.content, style = MaterialTheme.typography.headlineSmall)
            Text("${clock(target)} / ${clock(duration)}", color = OverVideo.content)
        }
    }
}

/** 02:05, or 1:02:05 for long videos. */
private fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val short = "%02d:%02d".format(Locale.US, seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$short" else short
}

@Composable
private fun SpeedButton(speed: Float, onSelect: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(speedLabel(speed), color = OverVideo.content) }
        DropdownMenu(open, { open = false }) {
            playbackSpeeds.forEach { value ->
                DropdownMenuItem({ Text(speedLabel(value)) }, {
                    open = false
                    onSelect(value)
                })
            }
        }
    }
}

/** A website's own player in full screen, with swipes, double taps and speed added. */
@Composable
fun FullscreenVideo(view: View, inPip: Boolean, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val activity = LocalActivity.current
    val tabs = Graph.tabs
    val tab = tabs.current ?: return
    val hint = remember { Hint() }
    var controls by remember { mutableStateOf(true) }
    var tapNumber by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    VideoWindow(tab.isWideVideo)
    LaunchedEffect(tapNumber) {
        delay(3_000)
        controls = false
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { (view.parent as? ViewGroup)?.removeView(view) }
    }
    Box(Modifier.fillMaxSize().background(OverVideo.background)) {
        AndroidView(
            factory = { context ->
                GestureFrame(
                    context,
                    activity,
                    onSeek = { tabs.tellPlayer(tab, PageScript.seek(it)) },
                    onHint = hint::show,
                    onTap = {
                        controls = true
                        tapNumber++
                    },
                ).apply {
                    (view.parent as? ViewGroup)?.removeView(view)
                    addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }
            },
            update = { it.gesturesEnabled = !inPip },
            modifier = Modifier.fillMaxSize(),
        )
        if (!inPip) {
            HintText(hint, Modifier.align(Alignment.Center))
            if (controls) {
                Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding()) {
                    SpeedButton(speed) {
                        speed = it
                        tabs.tellPlayer(tab, PageScript.speed(it))
                    }
                }
            }
        }
    }
}

/** The app's own player: no ads, a choice of quality, and it remembers where you stopped. */
@Composable
fun PlayerScreen(inPip: Boolean, subtitleSize: SubtitleSize) {
    val manager = Graph.player
    val item = manager.item ?: return
    val player = manager.player ?: return
    val motion = manager.motion
    val activity = LocalActivity.current
    val hint = remember { Hint() }
    var controls by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(false) }
    var makingSubtitles by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(PictureShape.FIT) }
    // Which way the video runs at twice the speed: 1, -1 or 0.
    var held by remember { mutableIntStateOf(0) }
    val zoom = remember { VideoZoom() }
    var zoomBadge by remember { mutableStateOf(false) }
    LaunchedEffect(zoom.isPinching) {
        if (!zoom.isPinching) delay(800)
        zoomBadge = zoom.isPinching
    }
    BackHandler { manager.close() }
    VideoWindow(manager.isWide)

    val seeking = remember {
        object : SeekGestures {
            override fun startScrub() = motion.startScrub()
            override fun scrub(part: Float) = motion.scrub(part)
            override fun endScrub(isCancelled: Boolean) = motion.endScrub(isCancelled)
            override fun startHold(forward: Boolean): Boolean {
                val started = if (forward) motion.startForward() else motion.startRewind()
                if (started) held = if (forward) 1 else -1
                return started
            }

            override fun endHold() {
                held = 0
                motion.endHold()
            }

            override fun onLouder() {
                if (motion.isMuted) motion.mute(false)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(OverVideo.background)) {
        AndroidView(
            factory = { context ->
                val video = VideoView.create(context)
                video.zoom = zoom
                video.setShowSubtitleButton(true)
                video.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controls = it == View.VISIBLE })
                val progressBar = { video.findViewById<View>(androidx.media3.ui.R.id.exo_progress) }
                GestureFrame(context, activity, onSeek = manager::seekBy, onHint = hint::show, onTap = {}, seeking, progressBar, zoom).apply {
                    addView(video, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }
            },
            update = { frame ->
                frame.gesturesEnabled = !inPip
                frame.zoomEnabled = !item.isAudio
                frame.keepScreenOn = manager.isPlaying || motion.target != null
                val video = frame.getChildAt(0) as VideoView
                if (video.player !== player) {
                    // Every video gets a new player. Another quality or new subtitles do not, so they keep the zoom.
                    video.player = player
                    zoom.reset(smoothly = false)
                }
                if (inPip) zoom.reset(smoothly = false)
                video.useController = !inPip
                video.shape = if (inPip) PictureShape.FIT else shape
                video.setSubtitleSize(subtitleSize.sp, inPip)
            },
            onRelease = { frame ->
                val video = frame.getChildAt(0) as VideoView
                video.player = null
                video.zoom = null
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (inPip) return@Box
        val target = motion.target
        if (held != 0) {
            HoldPill(held > 0, target, Modifier.align(Alignment.TopCenter))
        } else if (target != null) {
            SeekPreview(target, motion.startedAt, player.duration, Modifier.align(Alignment.Center))
        } else {
            // Two messages in the same place could not be read.
            if (!zoomBadge) HintText(hint, Modifier.align(Alignment.Center))
            ZoomBadge(zoom, zoomBadge, Modifier.align(Alignment.Center))
        }
        if (controls && held == 0) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(OverVideo.bar).safeDrawingPadding(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarButton(R.drawable.ic_back, "Close player") { manager.close() }
                Text(item.title, Modifier.weight(1f), color = OverVideo.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (zoom.isZoomed) {
                    Surface(onClick = { zoom.reset(smoothly = true) }, shape = CircleShape, color = OverVideo.button) {
                        Text(
                            "100%",
                            Modifier.semantics { contentDescription = "Reset zoom to 100%" }.padding(horizontal = 14.dp, vertical = 8.dp),
                            color = OverVideo.content,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                if (item.source != null && !item.isAudio) BarButton(R.drawable.ic_subtitles, "Generate subtitles") { makingSubtitles = true }
                BarButton(if (motion.isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up, if (motion.isMuted) "Unmute" else "Mute") {
                    motion.mute(!motion.isMuted)
                    hint.show(if (motion.isMuted) "Muted" else "Unmuted")
                }
                BarButton(R.drawable.ic_tune, "Quality, sound, subtitles and picture") { panel = true }
            }
        }
        if (panel) PlayerPanel(shape, { shape = it }, subtitleSize) { panel = false }
        val source = item.source
        if (makingSubtitles && source != null) SubtitleMakerSheet(source, item.title, item.isSecret || item.positionKey == null, askPermission = {}) { makingSubtitles = false }
        manager.error?.let { message ->
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(message, color = OverVideo.content, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { manager.retry() }) { Text("Try again") }
                    FilledTonalButton(onClick = { manager.close() }) { Text("Close") }
                }
            }
        }
    }
}
