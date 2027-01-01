package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabGroupsTest {
    private fun group(vararg urls: String) = TabGroups.of(urls.toList()) { it }

    @Test fun `tabs of one website become one stack at the place of the first`() {
        val groups = group("https://a.com/1", "https://b.com/", "https://a.com/2")
        assertEquals(listOf("a.com", "b.com"), groups.map { it.site })
        assertEquals(listOf("https://a.com/1", "https://a.com/2"), groups[0].tabs)
        assertTrue(groups[0].isStack)
        assertFalse(groups[1].isStack)
    }

    @Test fun `the phone page and the computer page are the same website`() {
        assertEquals(1, group("https://m.youtube.com/watch?v=1", "https://www.youtube.com/").size)
        assertEquals("bbc.co.uk", TabGroups.siteOf("https://news.bbc.co.uk/x"))
    }

    @Test fun `empty tabs are never stacked`() {
        assertEquals(listOf("", ""), group("", "").map { it.site })
    }

    @Test fun `two machines in the home network are two websites`() {
        assertEquals("192.168.0.1", TabGroups.siteOf("http://192.168.0.1:8080/"))
        assertEquals(2, group("http://10.0.0.1/", "http://192.168.0.1/").size)
    }

    @Test fun `no tab is lost`() {
        val urls = arrayOf("https://a.com", "", "https://b.com", "https://a.com/x", "about:blank", "")
        assertEquals(urls.sorted(), group(*urls).flatMap { it.tabs }.sorted())
    }

    @Test fun `one empty tab is enough`() {
        fun tidy(selected: String?, vararg tabs: String) = TabGroups.withOneEmpty(tabs.toList(), selected) { it.startsWith("empty") }
        assertEquals(listOf("a", "b", "empty2"), tidy("a", "a", "empty1", "b", "empty2"))
        // The one on the screen is the one that stays.
        assertEquals(listOf("a", "empty1", "b"), tidy("empty1", "a", "empty1", "b", "empty2"))
        assertEquals(listOf("a", "b"), tidy(null, "a", "b"))
    }
}
