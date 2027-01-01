package app.bulls.downloadmanager.ui

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.bulls.downloadmanager.browser.BrowserTab
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** A very small, soft picture of what is right above the bar. */
@Stable
class BarReflection {
    var now by mutableStateOf<ImageBitmap?>(null)
        private set
    var before by mutableStateOf<ImageBitmap?>(null)
        private set
    private val change = Animatable(1f)
    val part: Float get() = change.value

    // Written while the page is measured: where the browser begins in the window, and how far below that the bar begins.
    internal var top = 0
    internal var below = 0
    internal val edge: Int get() = top + below

    fun showAtOnce(picture: ImageBitmap) {
        now = picture
    }

    suspend fun show(picture: ImageBitmap) {
        before = now
        now = picture
        change.snapTo(0f)
        change.animateTo(1f, tween(Motion.time(220)))
        before = null
    }

    companion object {
        private const val CLEAR_WIDTH = 320
        private const val SOFT_WIDTH = 24

        /** Fewer points make it softer, and cheaper as well. */
        fun widthFor(blur: Int): Int = CLEAR_WIDTH - (CLEAR_WIDTH - SOFT_WIDTH) * blur.coerceIn(0, 100) / 100

        /** Takes the hard steps out of a picture of a few points. */
        fun soften(picture: Bitmap, blur: Int): ImageBitmap {
            if (blur == 0) return picture.asImageBitmap()
            val width = picture.width
            val height = picture.height
            var from = IntArray(width * height).also { picture.getPixels(it, 0, width, 0, 0, width, height) }
            repeat(2) {
                val to = IntArray(from.size)
                for (y in 0 until height) for (x in 0 until width) {
                    var red = 0; var green = 0; var blue = 0; var count = 0
                    for (v in maxOf(0, y - 1)..minOf(height - 1, y + 1)) for (u in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                        val color = from[v * width + u]
                        red += color shr 16 and 255; green += color shr 8 and 255; blue += color and 255; count++
                    }
                    to[y * width + x] = (255 shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
                }
                from = to
            }
            return Bitmap.createBitmap(from, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}

/**
 * Keeps the reflection fresh. It looks three times a second whether the page has moved, which costs next to nothing, and
 * takes a new picture of a few points only when it has. Nothing happens while the bar is away or the app is not in front.
 */
@Composable
fun rememberBarReflection(tab: BrowserTab, bars: HidingBars, isWanted: Boolean, blur: Int): BarReflection {
    val reflection = remember { BarReflection() }
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val strip = with(LocalDensity.current) { 110.dp.roundToPx() }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(tab, isWanted, blur, colors) {
        if (!isWanted) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last: Any? = null
            // Once more a little later, when pictures have arrived and movements have come to rest.
            var more = 0
            while (true) {
                if (bars.hidden == 0f && reflection.edge > strip) {
                    val state = listOf(tab.webView?.scrollY, tab.progress, tab.url, tab.reader == null)
                    if (state != last) more = 3
                    last = state
                    if (more > 0) {
                        more--
                        val picture = activity?.window?.let { copy(it, reflection.edge, strip, BarReflection.widthFor(blur)) }
                        if (picture != null) reflection.show(withContext(Dispatchers.Default) { BarReflection.soften(picture, blur) })
                    }
                }
                delay(330)
            }
        }
    }
    return reflection
}

private suspend fun copy(window: Window, edge: Int, strip: Int, width: Int): Bitmap? {
    val whole = window.decorView.width
    if (whole == 0) return null
    val picture = Bitmap.createBitmap(width, (width * strip / whole).coerceAtLeast(4), Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { wait ->
        try {
            PixelCopy.request(window, Rect(0, edge - strip, whole, edge), picture, { result -> wait.resume(picture.takeIf { result == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            wait.resume(null) // The window has nothing to copy yet.
        }
    }
}

/** The colour of most points right above [edge]. Null when nothing can be copied. */
internal suspend fun colorAbove(window: Window, edge: Int): Int? {
    val strip = 6
    if (edge < strip) return null
    val picture = copy(window, edge, strip, 48) ?: return null
    return (0 until picture.width).map { picture.getPixel(it, picture.height - 1) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}
