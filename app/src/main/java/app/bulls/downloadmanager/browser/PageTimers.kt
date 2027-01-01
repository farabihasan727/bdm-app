package app.bulls.downloadmanager.browser

/**
 * Android can only stop the scripts of all pages of the app together, not those of one window. So they may stop only when
 * no window needs them any more.
 */
class PageTimers {
    private val awake = HashSet<Any>()

    /** Set while Android really has stopped them. */
    var areStopped = false

    val isResting: Boolean get() = awake.isEmpty()

    /** [window] is on the screen. */
    fun wake(window: Any) {
        awake += window
    }

    /** [window] is neither on the screen nor playing. True when it was the last one, so the scripts can stop. */
    fun rest(window: Any): Boolean = awake.remove(window) && awake.isEmpty()
}
