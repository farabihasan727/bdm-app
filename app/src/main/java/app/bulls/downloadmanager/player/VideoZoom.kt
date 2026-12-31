package app.bulls.downloadmanager.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/** The view that shows the zoomed picture. */
interface ZoomedPicture {
    /** [x] and [y] move the middle of the picture away from the middle of the screen, in pixels. */
    fun place(scale: Float, x: Float, y: Float)

    /** Moves the picture back to the middle within a moment. */
    fun glide(toScale: Float)
    fun stopGliding()
}

/**
 * How large the picture is and where it stands. Only the picture: subtitles and buttons stay as they are.
 *
 * It knows nothing about views, so every rule can be tested. Main thread only.
 */
class VideoZoom {
    /** Set while the video can be seen. */
    var picture: ZoomedPicture? = null

    var scale = 1f
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    /** For the number on the screen. */
    var percent by mutableIntStateOf(100)
        private set
    var isZoomed by mutableStateOf(false)
        private set

    /** True while two fingers change the size. */
    var isPinching by mutableStateOf(false)
        private set

    private var screenWidth = 0
    private var screenHeight = 0
    private var pictureWidth = 0
    private var pictureHeight = 0

    /** The picture size is the one at 100%. */
    fun setSizes(screenWidth: Int, screenHeight: Int, pictureWidth: Int, pictureHeight: Int) {
        this.screenWidth = screenWidth
        this.screenHeight = screenHeight
        this.pictureWidth = pictureWidth
        this.pictureHeight = pictureHeight
        // The picture may be smaller now, so it could stand too far to one side.
        if (scale != 1f || x != 0f || y != 0f) moveTo(scale, x, y)
    }

    fun begin() {
        picture?.stopGliding()
    }

    fun beginPinch() {
        isPinching = true
    }

    /** Two fingers around [focusX], [focusY] became [factor] times as far apart and moved by [panX], [panY]. */
    fun change(factor: Float, focusX: Float, focusY: Float, panX: Float, panY: Float) {
        val next = (scale * factor).coerceIn(MIN, MAX)
        // Not the factor itself: at the smallest and largest size the picture does not grow any more.
        val real = next / scale
        val fromMiddleX = focusX - screenWidth / 2f
        val fromMiddleY = focusY - screenHeight / 2f
        // What is under the fingers stays under the fingers.
        moveTo(next, fromMiddleX - (fromMiddleX - x) * real + panX, fromMiddleY - (fromMiddleY - y) * real + panY)
    }

    fun end() {
        isPinching = false
        // Nobody hits 100% exactly with two fingers.
        val wanted = if (abs(scale - 1f) < 0.025f) 1f else scale
        if (wanted <= 1f && (wanted != scale || x != 0f || y != 0f)) picture?.glide(wanted)
    }

    /** Back to 100%. [smoothly] is for the button, not for a new video. */
    fun reset(smoothly: Boolean) {
        isPinching = false
        picture?.stopGliding()
        val view = picture
        if (smoothly && view != null) view.glide(1f) else if (scale != 1f || x != 0f || y != 0f) moveTo(1f, 0f, 0f)
    }

    /** Never further than the edge of the picture, so no black bar appears where the picture could be. */
    fun moveTo(scale: Float, x: Float, y: Float) {
        val limitX = ((pictureWidth * scale - screenWidth) / 2f).coerceAtLeast(0f)
        val limitY = ((pictureHeight * scale - screenHeight) / 2f).coerceAtLeast(0f)
        this.scale = scale
        this.x = x.coerceIn(-limitX, limitX)
        this.y = y.coerceIn(-limitY, limitY)
        percent = (scale * 100).roundToInt()
        isZoomed = scale != 1f
        picture?.place(this.scale, this.x, this.y)
    }

    companion object {
        const val MIN = 0.5f
        const val MAX = 4f
    }
}
