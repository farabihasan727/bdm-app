package app.bulls.downloadmanager.browser

/**
 * Decides whether a finger pulls the page down to reload it, or does something else.
 *
 * Being at the top is not enough. Many sites stand still and scroll a box inside, and maps and games move with the finger.
 * There the page is always "at the top". So a pull starts only after WebView itself has said that nothing in the page
 * used the movement ([onNothingScrolled]).
 */
class PullGesture(private val slop: Float) {
    private var startX = 0f
    private var startY = 0f
    private var pullFrom = 0f
    private var down = 0f
    private var mayPull = false
    private var nothingScrolled = false
    var isPulling = false
        private set

    /** How far the finger has pulled, in pixels. */
    var distance = 0f
        private set

    fun onDown(x: Float, y: Float, isAtTop: Boolean) {
        startX = x
        startY = y
        down = 0f
        mayPull = isAtTop
        nothingScrolled = false
        isPulling = false
        distance = 0f
    }

    fun onNothingScrolled() {
        // When it comes late, a box in the page has scrolled first and has now reached its top. That was reading, not a pull.
        if (down <= slop * EARLY) nothingScrolled = true
    }

    /** True when this movement starts a pull. */
    fun onMove(x: Float, y: Float, fingers: Int, isAtTop: Boolean): Boolean {
        if (fingers > 1) {
            onSecondFinger()
            return false
        }
        if (isPulling) {
            distance = (y - pullFrom).coerceAtLeast(0f)
            return false
        }
        if (!mayPull) return false
        down = y - startY
        val aside = kotlin.math.abs(x - startX)
        // The first clear direction counts for the whole touch.
        if (down < -slop || (aside > slop && aside >= down)) mayPull = false
        if (!mayPull || !nothingScrolled || !isAtTop || down <= aside + slop) return false
        isPulling = true
        pullFrom = y
        distance = 0f
        return true
    }

    /** Two fingers zoom. That never reloads the page, not even after one of them has left. */
    fun onSecondFinger() {
        mayPull = false
        isPulling = false
        distance = 0f
    }

    fun onEnd() {
        mayPull = false
        isPulling = false
    }

    private companion object {
        /** A quick finger is some way ahead before the answer from the page arrives. */
        const val EARLY = 8
    }
}

/** Follows the finger on the page. */
interface PullListener {
    val isAllowed: Boolean
    fun onPull(pixels: Float)

    /** The finger has left the screen. [isCancelled] is true when something else took over. */
    fun onRelease(isCancelled: Boolean)
}
