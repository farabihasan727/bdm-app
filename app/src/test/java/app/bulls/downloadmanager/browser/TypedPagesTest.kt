package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedPagesTest {
    private val news = SavedPage("https://example.com/news", "All about YouTube")
    private val tube = SavedPage("https://m.youtube.com/watch?v=1", "A song")
    private val bull = SavedPage("https://en.wikipedia.org/wiki/Bull", "Bull - Wikipedia")
    private val pages = listOf(news, tube, bull)

    @Test fun `nothing typed means no pages`() = assertEquals(emptyList<SavedPage>(), TypedPages.suggest(pages, "  "))

    @Test fun `a site that begins with the word comes first`() = assertEquals(listOf(tube, news), TypedPages.suggest(pages, "youT"))

    @Test fun `all words have to be there, in the title or the address`() = assertEquals(listOf(bull), TypedPages.suggest(pages, "bull wiki"))

    @Test fun `the same page is there once, and never more than four`() {
        assertEquals(1, TypedPages.suggest(listOf(bull, bull.copy(url = bull.url + "#History")), "bull").size)
        assertEquals(4, TypedPages.suggest((1..9).map { SavedPage("https://a.com/$it", "a") }, "a").size)
    }
}
