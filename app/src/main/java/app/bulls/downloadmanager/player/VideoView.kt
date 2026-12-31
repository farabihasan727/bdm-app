package app.bulls.downloadmanager.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import app.bulls.downloadmanager.R

/** How the picture fills the screen. */
enum class PictureShape(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    CROP("Fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    WIDE("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIT),
}

/**
 * Media3's player view with a choice of picture shapes, a picture that can be zoomed, and clear subtitles.
 *
 * It draws on a TextureView, chosen in res/layout/video_view.xml. A SurfaceView would need a little less battery, but it
 * is a window of its own, which can flicker or lag behind while its size changes with the fingers.
 */
class VideoView(context: Context, attrs: AttributeSet?) : PlayerView(context, attrs), ZoomedPicture {
    private var frame: AspectRatioFrameLayout? = null
    private var videoRatio = 0f
    private var bottomSpace = -1f
    private var gliding: ValueAnimator? = null

    var zoom: VideoZoom? = null
        set(value) {
            if (field === value) return
            field?.picture = null
            field = value
            value?.picture = this
        }

    var shape = PictureShape.FIT
        set(value) {
            if (field == value) return
            field = value
            resizeMode = value.resizeMode
            showRatio()
        }

    init {
        // Without this the enlarged picture would be cut off at the edges of its usual place, and the black bars would stay.
        clipChildren = false
        subtitleView?.run {
            // The phone's own font draws Bengali letters with all their joined forms. Fonts named in a file may not.
            setApplyEmbeddedStyles(false)
            setStyle(CaptionStyleCompat(Color.WHITE, BACKGROUND, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, Typeface.DEFAULT))
        }
    }

    /** [sp] is the size of the letters. In the small floating window they shrink with the picture instead. */
    fun setSubtitleSize(sp: Float, isFloating: Boolean) {
        subtitleView?.run { if (isFloating) setFractionalTextSize(0.07f) else setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, sp) }
    }

    override fun onContentAspectRatioChanged(contentFrame: AspectRatioFrameLayout?, aspectRatio: Float) {
        frame = contentFrame
        contentFrame?.clipChildren = false
        videoRatio = aspectRatio
        showRatio()
    }

    private fun showRatio() {
        frame?.setAspectRatio(if (shape == PictureShape.WIDE && videoRatio > 0) 16f / 9f else videoRatio)
    }

    override fun place(scale: Float, x: Float, y: Float) {
        // The black cover before the first picture belongs to the picture. Subtitles and buttons are not touched.
        for (view in arrayOf(videoSurfaceView, findViewById<View>(androidx.media3.ui.R.id.exo_shutter))) {
            view?.scaleX = scale
            view?.scaleY = scale
            view?.translationX = x
            view?.translationY = y
        }
    }

    override fun glide(toScale: Float) {
        stopGliding()
        val target = zoom ?: return
        val fromScale = target.scale
        val fromX = target.x
        val fromY = target.y
        gliding = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 180
            addUpdateListener {
                val left = it.animatedValue as Float
                target.moveTo(toScale + (fromScale - toScale) * left, fromX * left, fromY * left)
            }
            start()
        }
    }

    override fun stopGliding() {
        gliding?.cancel()
        gliding = null
    }

    override fun onDetachedFromWindow() {
        stopGliding()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        val isTurned = oldWidth > 0 && oldHeight > 0 && (width > height) != (oldWidth > oldHeight)
        if (isTurned) zoom?.reset(smoothly = false)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // "Fill" cuts off the top and bottom of the picture. The subtitles move up, so they are not cut off with it.
        val picture = frame?.height ?: return
        zoom?.setSizes(width, height, frame?.width ?: 0, picture)
        val hidden = if (picture > height) (picture - height) / 2f / picture else 0f
        val space = hidden + 0.06f
        if (space != bottomSpace) {
            bottomSpace = space
            subtitleView?.setBottomPaddingFraction(space)
        }
    }

    companion object {
        private const val BACKGROUND = 0xB3000000.toInt()

        fun create(context: Context): VideoView =
            LayoutInflater.from(context).inflate(R.layout.video_view, FrameLayout(context), false) as VideoView
    }
}
