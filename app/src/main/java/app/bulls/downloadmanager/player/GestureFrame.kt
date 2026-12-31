package app.bulls.downloadmanager.player

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Moving through the video with a finger. Only the app's own player offers it. */
interface SeekGestures {
    fun startScrub(): Boolean
    fun scrub(part: Float)
    fun endScrub(isCancelled: Boolean)
    fun startHold(forward: Boolean): Boolean
    fun endHold()

    /** The finger made the phone louder, so the user wants to hear something. */
    fun onLouder()
}

/**
 * Adds swipes, holds and double taps on top of any video. Single taps still reach the player underneath, so a site's
 * own buttons keep working. PlayerGestureController decides what each touch means.
 */
class GestureFrame(
    context: Context,
    private val activity: Activity?,
    private val onSeek: (seconds: Int) -> Unit,
    private val onHint: (String) -> Unit,
    private val onTap: () -> Unit,
    private val seeking: SeekGestures? = null,
    /** A control such as the progress bar that needs the finger itself while it can be seen. */
    private val control: () -> View? = { null },
    /** Set for the app's own player: two fingers change the size of the picture. */
    private val zoom: VideoZoom? = null,
) : FrameLayout(context) {
    var gesturesEnabled = true
        set(value) {
            if (field && !value) stop()
            field = value
        }

    /** Off for a song, which has no picture. */
    var zoomEnabled = false
        set(value) {
            field = value
            controller.canZoom = value && zoom != null
        }

    private val audio = context.getSystemService(AudioManager::class.java)
    private var startLevel = 0f

    /** Where the fingers are: the middle of them, and how far apart. */
    private var fingersX = 0f
    private var fingersY = 0f
    private var fingersSpan = 0f
    private var hadOwnBrightness = false
    private val area = Rect()

    private val controller = PlayerGestureController(
        ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
        object : PlayerGestureController.Actions {
            override fun onSeekStart() = seeking?.startScrub() == true
            override fun onSeekMove(part: Float) {
                seeking?.scrub(part)
            }

            override fun onSeekEnd(isCancelled: Boolean) {
                seeking?.endScrub(isCancelled)
            }

            override fun onHoldStart(forward: Boolean): Boolean {
                val started = seeking?.startHold(forward) == true
                if (started) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                return started
            }

            override fun onHoldEnd() {
                seeking?.endHold()
            }

            override fun onLevelStart(isBrightness: Boolean) {
                startLevel = if (isBrightness) brightness() else volume()
                hadOwnBrightness = brightnessOf(activity) != null
            }

            override fun onLevelMove(isBrightness: Boolean, part: Float) = adjust(isBrightness, part / 0.7f)

            override fun onDoubleTap(side: Int) {
                onSeek(side * 10)
                onHint(if (side < 0) "10 seconds back" else "10 seconds forward")
            }

            override fun onTap() = this@GestureFrame.onTap()

            override fun onLevelCancel(isBrightness: Boolean) = restoreLevel(isBrightness)

            override fun onZoomStart() {
                zoom?.begin()
            }

            override fun onPinchStart() {
                zoom?.beginPinch()
            }

            override fun onZoom(factor: Float, x: Float, y: Float, panX: Float, panY: Float) {
                zoom?.change(factor, x, y, panX, panY)
            }

            override fun onZoomEnd() {
                zoom?.end()
            }
        },
    ).also { it.seekAndHold = seeking != null }

    private val holdTimer = Runnable {
        // The finger is still down, so whatever is below must not take it for a tap later.
        if (controller.hold() == PlayerGestureController.Answer.TAKE) cancelChildren()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!gesturesEnabled) return super.dispatchTouchEvent(event)
        val answer = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> controller.down(event.x, event.y, event.eventTime, width, height, !isOnControl(event))
            MotionEvent.ACTION_MOVE ->
                if (controller.mode == PlayerGestureController.Mode.ZOOMING && event.pointerCount >= 2) {
                    measureFingers(event, without = -1)
                    controller.pinch(fingersX, fingersY, fingersSpan)
                } else {
                    controller.move(event.x, event.y, event.pointerCount)
                }
            MotionEvent.ACTION_POINTER_DOWN -> {
                measureFingers(event, without = -1)
                controller.secondFinger(fingersX, fingersY, fingersSpan)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                measureFingers(event, without = event.actionIndex)
                controller.fingerUp(event.pointerCount - 1, fingersX, fingersY, fingersSpan)
            }
            MotionEvent.ACTION_UP -> controller.up(event.x, event.eventTime)
            MotionEvent.ACTION_CANCEL -> {
                controller.cancel()
                PlayerGestureController.Answer.PASS
            }
            else -> PlayerGestureController.Answer.PASS
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            removeCallbacks(holdTimer)
            if (controller.awaitsHold) postDelayed(holdTimer, PlayerGestureController.HOLD_MS)
        } else if (!controller.awaitsHold) {
            removeCallbacks(holdTimer)
        }
        return when (answer) {
            PlayerGestureController.Answer.PASS -> super.dispatchTouchEvent(event) || event.actionMasked == MotionEvent.ACTION_DOWN
            PlayerGestureController.Answer.TAKE -> {
                cancelChildren()
                true
            }
            PlayerGestureController.Answer.KEEP -> true
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun stop() {
        removeCallbacks(holdTimer)
        controller.cancel()
    }

    /** The finger that is just being lifted is still part of the event, so it can be left out. */
    private fun measureFingers(event: MotionEvent, without: Int) {
        var x = 0f
        var y = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == without) continue
            x += event.getX(i)
            y += event.getY(i)
            count++
        }
        fingersX = x / count.coerceAtLeast(1)
        fingersY = y / count.coerceAtLeast(1)
        var distance = 0f
        for (i in 0 until event.pointerCount) {
            if (i != without) distance += hypot(event.getX(i) - fingersX, event.getY(i) - fingersY)
        }
        // For two fingers this is exactly the distance between them.
        fingersSpan = distance / count.coerceAtLeast(1) * 2
    }

    private fun isOnControl(event: MotionEvent): Boolean {
        val view = control()?.takeIf { it.isShown } ?: return false
        area.set(0, 0, view.width, view.height)
        offsetDescendantRectToMyCoords(view, area)
        // Everything below the progress bar belongs to the controls too.
        return event.y >= area.top
    }

    private fun cancelChildren() {
        val time = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun brightness(): Float = brightnessOf(activity) ?: 0.5f

    private fun volume(): Float =
        audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun adjust(isBrightness: Boolean, change: Float) {
        val level = (startLevel + change).coerceIn(0f, 1f)
        if (isBrightness) {
            setBrightness(activity, level.coerceAtLeast(0.01f))
            onHint("Brightness ${(level * 100).roundToInt()}%")
        } else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val steps = (level * max).roundToInt()
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, steps, 0)
            } catch (_: SecurityException) {
                // Do Not Disturb can forbid volume changes.
            }
            if (steps > before) seeking?.onLouder()
            onHint("Volume ${(level * 100).roundToInt()}%")
        }
    }

    private fun restoreLevel(isBrightness: Boolean) {
        if (isBrightness) {
            setBrightness(activity, if (hadOwnBrightness) startLevel else -1f)
        } else {
            try {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (startLevel * max).roundToInt(), 0)
            } catch (_: SecurityException) {
                // Do Not Disturb can forbid volume changes.
            }
        }
    }

    companion object {
        /** Null while the phone decides the brightness itself. */
        fun brightnessOf(activity: Activity?): Float? = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 }

        /** A negative level gives the brightness back to Android. */
        fun setBrightness(activity: Activity?, level: Float) {
            val window = activity?.window ?: return
            val attributes: WindowManager.LayoutParams = window.attributes
            attributes.screenBrightness = level
            window.attributes = attributes
        }
    }
}
