package app.bulls.downloadmanager.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayedPageTest {
    private val page = PlayedPage()

    @Test fun `nothing was played on a page that only opened`() {
        assertFalse(page.isOn("https://a.com/video"))
        assertFalse(page.isOn(""))
    }

    @Test fun `after playing, the page counts, also when the video stops or the page jumps to a place in itself`() {
        page.onPlaying("https://a.com/video")
        assertTrue(page.isOn("https://a.com/video"))
        assertTrue(page.isOn("https://a.com/video#comments"))
    }

    @Test fun `the next page begins without it`() {
        page.onPlaying("https://a.com/video")
        assertFalse(page.isOn("https://a.com/other"))
    }

    @Test fun `the start page never counts`() {
        page.onPlaying("")
        assertFalse(page.isOn(""))
    }
}
