package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class StartSitesTest {
    private val usual = listOf(StartSite("Google", "https://www.google.com"), StartSite("YouTube", "https://m.youtube.com"))
    private fun page(url: String, title: String = "") = SavedPage(url, title)
    private fun names(bookmarks: List<SavedPage>, history: List<SavedPage>) = StartSites.pick(bookmarks, history, usual).map { it.name }

    @Test fun `a new user sees the usual sites`() = assertEquals(usual, StartSites.pick(emptyList(), emptyList(), usual))

    @Test fun `bookmarks come first, then the sites with the most pages, then the usual ones`() {
        val history = listOf(page("https://once.org/1"), page("https://often.org/1"), page("https://often.org/2"))
        assertEquals(listOf("My bank", "Often", "Once", "Google", "YouTube"), names(listOf(page("https://bank.com/login", "My bank")), history))
    }

    @Test fun `each website stands there once, and a usual one keeps its name`() {
        assertEquals(listOf("YouTube", "Google"), names(emptyList(), listOf(page("https://www.youtube.com/watch?v=1"), page("https://m.youtube.com/2"))))
    }

    @Test fun `a site from the history opens its first page, a bookmark its own`() {
        val sites = StartSites.pick(listOf(page("https://bank.com/login", "Bank")), listOf(page("https://news.site.org/a/b?c")), usual)
        assertEquals(listOf("https://bank.com/login", "https://news.site.org/"), sites.take(2).map { it.url })
    }

    @Test fun `there are never more than fit`() {
        val history = (1..20).map { page("https://site$it.com/") }
        assertEquals(StartSites.MOST, StartSites.pick(emptyList(), history, usual).size)
    }

    @Test fun `the last pages are of different sites, so one site does not fill the list`() {
        val history = listOf(page("https://a.com/1"), page("https://a.com/2"), page("https://b.com/1"), page("https://c.com/1"), page("https://d.com/1"))
        assertEquals(listOf("https://a.com/1", "https://b.com/1", "https://c.com/1"), StartSites.lastPages(history).map { it.url })
    }
}
