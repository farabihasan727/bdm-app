package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTimersTest {
    private val timers = PageTimers()

    @Test fun `the only window lets the scripts rest when it goes, until it comes back`() {
        timers.wake("browser")
        assertEquals(false, timers.isResting)
        assertEquals(true, timers.rest("browser"))
        assertEquals(true, timers.isResting)
        timers.wake("browser")
        assertEquals(false, timers.isResting)
    }

    @Test fun `a web app that is open keeps its scripts when the browser goes`() {
        timers.wake("browser")
        // Android shows the new window before it tells the old one that it is gone.
        timers.wake("app")
        assertEquals(false, timers.rest("browser"))
        assertEquals(true, timers.rest("app"))
    }

    @Test fun `being told twice changes nothing`() {
        timers.wake("browser")
        timers.wake("browser")
        assertEquals(true, timers.rest("browser"))
        assertEquals(false, timers.rest("browser"))
    }
}
