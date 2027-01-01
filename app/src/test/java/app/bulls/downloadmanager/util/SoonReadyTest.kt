package app.bulls.downloadmanager.util

import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test

class SoonReadyTest {
    @Test fun `who asks too early gets the value as soon as it is there`() {
        val value = SoonReady("nothing")
        thread {
            Thread.sleep(50)
            value.set("filter")
        }
        assertEquals("filter", value.await(5_000))
    }

    @Test fun `nobody waits for ever`() = assertEquals("nothing", SoonReady("nothing").await(20))

    @Test fun `a newer value counts at once`() {
        val value = SoonReady("nothing")
        value.set("one")
        value.set("two")
        assertEquals("two", value.now)
        assertEquals("two", value.await(0))
    }
}
