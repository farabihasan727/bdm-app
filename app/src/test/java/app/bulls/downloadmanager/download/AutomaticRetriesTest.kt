package app.bulls.downloadmanager.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticRetriesTest {
    private val retries = AutomaticRetries(limit = 5)

    @Test
    fun `a download that moves forward between drops is never given up`() {
        for (drop in 1..50) assertTrue("drop $drop", retries.mayRetry(1, downloadedBytes = drop * 1_000L))
    }

    @Test
    fun `a download that is stuck gets five more tries`() {
        for (drop in 1..5) assertTrue("drop $drop", retries.mayRetry(1, downloadedBytes = 1_000))
        assertFalse(retries.mayRetry(1, downloadedBytes = 1_000))
    }

    @Test
    fun `moving forward gives all five tries back`() {
        repeat(5) { retries.mayRetry(1, downloadedBytes = 1_000) }
        for (drop in 1..5) assertTrue("drop $drop", retries.mayRetry(1, downloadedBytes = 2_000))
        assertFalse(retries.mayRetry(1, downloadedBytes = 2_000))
    }

    /** Some servers cannot continue a file. Getting to the same place again and again is not moving forward. */
    @Test
    fun `starting from zero again does not count as moving forward`() {
        assertTrue(retries.mayRetry(1, downloadedBytes = 9_000))
        for (bytes in listOf(0L, 5_000L, 8_000L, 9_000L)) assertTrue("$bytes bytes", retries.mayRetry(1, bytes))
        assertFalse(retries.mayRetry(1, downloadedBytes = 8_500))
    }

    @Test
    fun `one stuck download does not use up the tries of another`() {
        repeat(6) { retries.mayRetry(1, downloadedBytes = 0) }
        assertTrue(retries.mayRetry(2, downloadedBytes = 0))
    }

    @Test
    fun `starting it again by hand gives new tries`() {
        repeat(6) { retries.mayRetry(1, downloadedBytes = 1_000) }
        retries.forget(1)
        assertTrue(retries.mayRetry(1, downloadedBytes = 1_000))
    }
}
