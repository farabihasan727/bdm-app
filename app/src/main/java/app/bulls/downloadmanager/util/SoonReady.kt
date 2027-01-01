package app.bulls.downloadmanager.util

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Something that takes a moment to prepare after the app has started, such as the ad filter. [before] stands in until then. */
class SoonReady<T : Any>(before: T) {
    private val isThere = CountDownLatch(1)

    @Volatile
    var now: T = before
        private set

    fun set(value: T) {
        now = value
        isThere.countDown()
    }

    /** Only for threads that may wait. After [milliseconds] it goes on without. */
    fun await(milliseconds: Long): T {
        if (isThere.count > 0) isThere.await(milliseconds, TimeUnit.MILLISECONDS)
        return now
    }
}
