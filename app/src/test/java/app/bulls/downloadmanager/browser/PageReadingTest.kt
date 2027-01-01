package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.browser.PageReading.Cause
import app.bulls.downloadmanager.browser.PageReading.Moment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PageReadingTest {
    private val youTube = "https://m.youtube.com/watch?v=abcdefghijk"
    private fun ask(cause: Cause, url: String = youTube, isRead: Boolean = false, isWanted: Boolean = true, mayPrepare: Boolean = true) =
        PageReading.momentFor(cause, url, isRead, isWanted, mayPrepare)

    @Test fun `a video page is read soon after it opens`() = assertEquals(Moment.SOON, ask(Cause.OPENED))

    @Test fun `while battery or data is saved nothing is read only because a page opened`() = assertEquals(Moment.NEVER, ask(Cause.OPENED, mayPrepare = false))

    @Test fun `a video that plays is read at once, also while battery or data is saved`() {
        assertEquals(Moment.NOW, ask(Cause.PLAYING))
        assertEquals(Moment.NOW, ask(Cause.PLAYING, mayPrepare = false))
    }

    @Test fun `nothing is read twice, and nothing if the user does not want it`() {
        assertEquals(Moment.NEVER, ask(Cause.PLAYING, isRead = true))
        assertEquals(Moment.NEVER, ask(Cause.PLAYING, isWanted = false))
    }

    @Test fun `on an unknown site the page link is the second choice, and only for what plays`() {
        assertEquals(Moment.IF_NOTHING_IS_FOUND, ask(Cause.PLAYING, "https://example.com/film"))
        assertEquals(Moment.NEVER, ask(Cause.OPENED, "https://example.com/film"))
    }

    @Test fun `a preview that plays in a feed is no video page`() = assertEquals(Moment.NEVER, ask(Cause.PLAYING, "https://m.youtube.com/"))

    @Test fun `the same video keeps its name when only the rest of the address changes`() {
        assertEquals(PageReading.nameOf(youTube), PageReading.nameOf("https://www.youtube.com/watch?pp=xyz&v=abcdefghijk&t=30s#more"))
        assertEquals(PageReading.nameOf(youTube), PageReading.nameOf("https://youtu.be/abcdefghijk?si=1"))
        assertEquals(PageReading.nameOf("https://example.com/a?id=1"), PageReading.nameOf("https://example.com/a?id=1#part"))
        assertNotEquals(PageReading.nameOf("https://example.com/a?id=1"), PageReading.nameOf("https://example.com/a?id=2"))
        assertNotEquals(PageReading.nameOf(youTube), PageReading.nameOf("https://m.youtube.com/watch?v=zzzzzzzzzzz"))
    }
}
