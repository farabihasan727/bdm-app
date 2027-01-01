package app.bulls.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PageStripsTest {
    @Test fun `a page that fits needs one picture`() {
        assertEquals(listOf(PageStrip(0, 0, 600, 0)), PageStrips.of(600, 1000, 9000))
    }

    @Test fun `the last part overlaps, because a page cannot scroll past its end`() {
        assertEquals(
            listOf(PageStrip(0, 0, 1000, 0), PageStrip(1000, 0, 1000, 1000), PageStrip(1300, 700, 300, 2000)),
            PageStrips.of(2300, 1000, 9000),
        )
    }

    @Test fun `a page without end is cut`() {
        val strips = PageStrips.of(1_000_000, 1000, 2500)
        assertEquals(PageStrip(2000, 0, 500, 2000), strips.last())
        assertEquals(2500, strips.sumOf { it.height })
    }

    @Test fun `nothing to see gives nothing`() {
        assertEquals(emptyList<PageStrip>(), PageStrips.of(0, 1000, 9000))
        assertEquals(emptyList<PageStrip>(), PageStrips.of(1000, 0, 9000))
    }
}
