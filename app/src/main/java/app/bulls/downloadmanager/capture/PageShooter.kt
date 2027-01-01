package app.bulls.downloadmanager.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.browser.BrowserWebView
import app.bulls.downloadmanager.util.PageStrip
import app.bulls.downloadmanager.util.PageStrips
import kotlin.coroutines.resume

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** A picture in parts from top to bottom, because phones cannot show a very long one as a whole. */
class Shot(val name: String, val parts: List<Bitmap>) {
    val width: Int = parts.first().width
    val height: Int = parts.sumOf { it.height }
}

/** Takes pictures of pages. Each window has its own. */
@Stable
class PageShooter(private val scope: CoroutineScope, private val script: () -> String, private val onProblem: (String) -> Unit) {
    /** The picture that is open in the editor. */
    var shot by mutableStateOf<Shot?>(null)

    /** From 0 to 1 while a long picture is being made. */
    var progress by mutableStateOf<Float?>(null)
        private set
    private var work: Job? = null

    fun screen(view: WebView, name: String) = take {
        Shot(name, listOf(part(view, PageStrip(view.scrollY, 0, view.height, 0), Bitmap.Config.ARGB_8888)))
    }

    /** Scrolls through the page and puts the parts together. The page is where it was afterwards. */
    fun whole(view: WebView, name: String) = take {
        val before = view.scrollY
        val hadBar = view.isVerticalScrollBarEnabled
        progress = 0f
        view.isVerticalScrollBarEnabled = false
        try {
            view.evaluateJavascript(script(), null)
            settle(view)
            val strips = PageStrips.of((view as? BrowserWebView)?.wholeHeight ?: view.height, view.height, MOST)
            val parts = strips.mapIndexed { number, strip ->
                if (number == 1) view.evaluateJavascript("__bullsShot.rest()", null)
                view.scrollTo(0, strip.scrollTop)
                settle(view)
                progress = (number + 1f) / strips.size
                part(view, strip, if (strips.size > 3) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
            }
            if (strips.isNotEmpty() && strips.last().let { it.at + it.height } == MOST) onProblem("This page is very long, so the picture ends before it does.")
            Shot(name, parts)
        } finally {
            view.evaluateJavascript("window.__bullsShot&&__bullsShot.end()", null)
            view.scrollTo(0, before)
            view.isVerticalScrollBarEnabled = hadBar
            progress = null
        }
    }

    fun cancel() {
        work?.cancel()
    }

    private fun take(make: suspend () -> Shot) {
        if (work?.isActive == true) return
        work = scope.launch {
            try {
                shot = make()
            } catch (_: OutOfMemoryError) {
                onProblem("The phone has too little free memory for this picture.")
            } catch (_: NoSuchElementException) {
                onProblem("This page shows nothing yet.")
            } catch (_: IllegalArgumentException) {
                onProblem("This page shows nothing yet.")
            }
        }
    }

    private fun part(view: WebView, strip: PageStrip, colours: Bitmap.Config): Bitmap {
        val picture = Bitmap.createBitmap(view.width, strip.height, colours)
        val canvas = Canvas(picture)
        canvas.drawColor(Color.WHITE)
        canvas.translate(-view.scrollX.toFloat(), -(view.scrollY + strip.from).toFloat())
        view.draw(canvas)
        return picture
    }

    /** Until the page has drawn itself. Pictures that load only when they are seen get a moment as well. */
    private suspend fun settle(view: WebView) {
        withTimeoutOrNull(1_000) {
            suspendCancellableCoroutine { waiting ->
                view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        if (waiting.isActive) waiting.resume(Unit)
                    }
                })
            }
        }
        delay(220)
    }

    private companion object {
        /** About seven screens. More would not fit into the memory of a small phone. */
        const val MOST = 16_000
    }
}
