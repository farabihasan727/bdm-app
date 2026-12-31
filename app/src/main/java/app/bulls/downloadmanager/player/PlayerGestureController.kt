package app.bulls.downloadmanager.player

import kotlin.math.abs

/**
 * Decides what a finger on the video means. Exactly one thing can be going on at a time: once a finger has started to
 * seek, hold, or change the volume, nothing else can begin before it is lifted.
 *
 * It knows nothing about Android, so every rule can be tested. GestureFrame feeds it.
 */
class PlayerGestureController(private val slop: Float, private val actions: Actions) {
    interface Actions {
        /** False when the video cannot be moved, for example a live stream. */
        fun onSeekStart(): Boolean = false

        /** [part] of the width of the screen, negative to the left. */
        fun onSeekMove(part: Float) = Unit
        fun onSeekEnd(isCancelled: Boolean) = Unit

        /** False when it cannot be done now. */
        fun onHoldStart(forward: Boolean): Boolean = false
        fun onHoldEnd() = Unit
        fun onLevelStart(isBrightness: Boolean)

        /** [part] of the height of the screen, positive upwards. */
        fun onLevelMove(isBrightness: Boolean, part: Float)

        /** -1 for the left third of the screen, 1 for the right third. */
        fun onDoubleTap(side: Int)
        fun onTap()

        /** A second finger came while the level was changing. It was meant for zooming, so the level goes back. */
        fun onLevelCancel(isBrightness: Boolean) = Unit
        fun onZoomStart() = Unit

        /** From now on the distance between the fingers counts too, not only where they are. */
        fun onPinchStart() = Unit

        /** Since the last time: the fingers around [x], [y] are [factor] times as far apart and moved by [panX], [panY]. */
        fun onZoom(factor: Float, x: Float, y: Float, panX: Float, panY: Float) = Unit
        fun onZoomEnd() = Unit
    }

    /** What GestureFrame does with the event. */
    enum class Answer {
        /** The player or page below gets it. */
        PASS,

        /** The gesture starts: whatever is below must forget the touch. */
        TAKE,

        /** Part of a gesture. Nobody else sees it. */
        KEEP,
    }

    enum class Mode { IDLE, TOUCHING, SEEKING, FORWARD_2X, REWIND_2X, BRIGHTNESS, VOLUME, ZOOMING, IGNORED }

    var mode = Mode.IDLE
        private set

    /** Off for a website's own player, which has its own rules for these touches. */
    var seekAndHold = false

    /** Two fingers change the size of the picture. Off for a website's own player, which gets both fingers itself. */
    var canZoom = false

    private var isZoomActive = false
    private var isPinching = false
    private var isPanning = false
    private var fingersX = 0f
    private var fingersY = 0f
    private var fingersSpan = 1f
    private var width = 1f
    private var height = 1f
    private var downX = 0f
    private var downY = 0f
    private var mayDrag = false
    private var hasMoved = false
    private var isSecondTap = false
    private var lastTapTime = Long.MIN_VALUE / 2
    private var lastTapSide = 0

    /** True while the timer for a long press should run. */
    val awaitsHold: Boolean get() = seekAndHold && mode == Mode.TOUCHING && !hasMoved && holdSide() != 0

    /** [isFree] is false on the progress bar and other controls that need the finger themselves. */
    fun down(x: Float, y: Float, time: Long, width: Int, height: Int, isFree: Boolean): Answer {
        end(isCancelled = true)
        this.width = width.coerceAtLeast(1).toFloat()
        this.height = height.coerceAtLeast(1).toFloat()
        downX = x
        downY = y
        hasMoved = false
        // Leaves room for Android's own swipes at the edges.
        // A website's progress bar is somewhere near the bottom, but nothing tells where.
        val bottom = if (seekAndHold) 0.92f else 0.85f
        mayDrag = isFree && y > this.height * 0.08f && y < this.height * bottom
        isSecondTap = isFree && side(x) != 0 && side(x) == lastTapSide && time - lastTapTime < DOUBLE_TAP_MS
        mode = if (isFree) Mode.TOUCHING else Mode.IGNORED
        return Answer.PASS
    }

    fun move(x: Float, y: Float, fingers: Int): Answer {
        val dx = x - downX
        val dy = y - downY
        when (mode) {
            Mode.IDLE, Mode.IGNORED -> return Answer.PASS
            Mode.TOUCHING -> Unit
            Mode.SEEKING -> actions.onSeekMove(dx / width)
            Mode.BRIGHTNESS, Mode.VOLUME -> actions.onLevelMove(mode == Mode.BRIGHTNESS, -dy / height)
            // The finger may tremble or wander while it is held.
            Mode.FORWARD_2X, Mode.REWIND_2X -> Unit
            // One finger alone never moves the picture. See pinch().
            Mode.ZOOMING -> Unit
        }
        if (mode != Mode.TOUCHING) return Answer.KEEP
        if (abs(dx) > slop || abs(dy) > slop) hasMoved = true
        if (!mayDrag || fingers != 1) return Answer.PASS
        if (abs(dy) > slop * 2 && abs(dy) > abs(dx) * 2) {
            mode = if (downX < width / 2) Mode.BRIGHTNESS else Mode.VOLUME
            downY = y
            actions.onLevelStart(mode == Mode.BRIGHTNESS)
            return Answer.TAKE
        }
        if (seekAndHold && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f) {
            if (!actions.onSeekStart()) {
                mode = Mode.IGNORED
                return Answer.TAKE
            }
            mode = Mode.SEEKING
            // From here, so that the picture does not jump at the start.
            downX = x
            return Answer.TAKE
        }
        return Answer.PASS
    }

    /** The finger stayed in one place for HOLD_MS. */
    fun hold(): Answer {
        if (!awaitsHold) return Answer.PASS
        val forward = holdSide() > 0
        if (!actions.onHoldStart(forward)) return Answer.PASS
        mode = if (forward) Mode.FORWARD_2X else Mode.REWIND_2X
        return Answer.TAKE
    }

    /**
     * A second finger ends everything. Zooming with two fingers is not a tap either.
     * [x], [y] is the middle of all fingers and [span] their distance.
     */
    fun secondFinger(x: Float = 0f, y: Float = 0f, span: Float = 0f): Answer {
        if (canZoom) {
            val isNew = mode != Mode.ZOOMING
            if (mode == Mode.BRIGHTNESS || mode == Mode.VOLUME) actions.onLevelCancel(mode == Mode.BRIGHTNESS)
            if (isNew) end(isCancelled = true)
            mode = Mode.ZOOMING
            // A tap before and a tap after are not a double tap.
            lastTapTime = Long.MIN_VALUE / 2
            holdFingers(x, y, span)
            if (!isZoomActive) {
                isZoomActive = true
                actions.onZoomStart()
            }
            return if (isNew) Answer.TAKE else Answer.KEEP
        }
        hasMoved = true
        val wasGesture = mode != Mode.TOUCHING && mode != Mode.IDLE && mode != Mode.IGNORED
        end(isCancelled = true)
        mode = Mode.IGNORED
        return if (wasGesture) Answer.KEEP else Answer.PASS
    }

    /** Two or more fingers moved. */
    fun pinch(x: Float, y: Float, span: Float): Answer {
        if (mode != Mode.ZOOMING || !isZoomActive) return Answer.KEEP
        // Fingers always tremble a little. Two fingers that only push the picture must not change its size.
        if (!isPinching && abs(span - fingersSpan) > slop) {
            isPinching = true
            fingersSpan = span
            actions.onPinchStart()
        }
        if (!isPanning && (isPinching || abs(x - fingersX) > slop || abs(y - fingersY) > slop)) {
            isPanning = true
            fingersX = x
            fingersY = y
        }
        if (!isPanning) return Answer.KEEP
        // Fingers that touch each other have no useful distance.
        val factor = if (isPinching) span.coerceAtLeast(slop) / fingersSpan.coerceAtLeast(slop) else 1f
        val panX = x - fingersX
        val panY = y - fingersY
        fingersX = x
        fingersY = y
        if (isPinching) fingersSpan = span
        // Around where the fingers were. Then the picture moves with them.
        if (factor != 1f || panX != 0f || panY != 0f) actions.onZoom(factor, x - panX, y - panY, panX, panY)
        return Answer.KEEP
    }

    /** One of several fingers was lifted. The values are those of the [left] fingers that stay. */
    fun fingerUp(left: Int, x: Float, y: Float, span: Float): Answer {
        if (mode != Mode.ZOOMING) return Answer.PASS
        // The middle of the fingers is somewhere else now. The picture must not jump there.
        if (left >= 2) holdFingers(x, y, span) else endZoom()
        return Answer.KEEP
    }

    private fun holdFingers(x: Float, y: Float, span: Float) {
        fingersX = x
        fingersY = y
        fingersSpan = span
    }

    private fun endZoom() {
        isPinching = false
        isPanning = false
        if (!isZoomActive) return
        isZoomActive = false
        actions.onZoomEnd()
    }

    fun up(x: Float, time: Long): Answer {
        if (mode != Mode.TOUCHING) {
            val answer = if (mode == Mode.IDLE || mode == Mode.IGNORED) Answer.PASS else Answer.KEEP
            end(isCancelled = false)
            return answer
        }
        mode = Mode.IDLE
        if (hasMoved) return Answer.PASS
        val side = side(x)
        lastTapTime = time
        if (isSecondTap) {
            actions.onDoubleTap(side)
            return Answer.TAKE
        }
        lastTapSide = side
        actions.onTap()
        return Answer.PASS
    }

    /** Android took the touch away, or the video disappeared. */
    fun cancel() = end(isCancelled = true)

    private fun end(isCancelled: Boolean) {
        val before = mode
        mode = Mode.IDLE
        when (before) {
            Mode.SEEKING -> actions.onSeekEnd(isCancelled)
            Mode.FORWARD_2X, Mode.REWIND_2X -> actions.onHoldEnd()
            Mode.ZOOMING -> endZoom()
            else -> Unit
        }
    }

    private fun side(x: Float): Int = if (x < width / 3) -1 else if (x > width * 2 / 3) 1 else 0
    private fun holdSide(): Int = if (downX < width * 0.4f) -1 else if (downX > width * 0.6f) 1 else 0

    companion object {
        const val HOLD_MS = 350L
        private const val DOUBLE_TAP_MS = 350L
    }
}
