package app.bulls.downloadmanager.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteRulesTest {
    private val usual = SiteRules()

    @Test fun `a site that nobody changed blocks ads and nothing else`() {
        assertTrue(usual.blocksAds("example.com"))
        assertFalse(usual.isCompatible("example.com"))
        assertFalse(usual.freesCopy("example.com"))
        assertTrue(usual.isUsual("example.com"))
    }

    @Test fun `a site is the same with and without www, in any letters`() {
        val rules = usual.withAds("www.Example.com", areBlocked = false).withCopy("example.com", isFree = true)
        assertFalse(rules.blocksAds("example.com"))
        assertFalse(rules.blocksAds("WWW.example.com"))
        assertTrue(rules.freesCopy("www.example.com"))
        assertEquals(usual, rules.withAds("example.com", areBlocked = true).withCopy("www.example.com", isFree = false))
    }

    @Test fun `other sites and subdomains keep their own rules`() {
        val rules = usual.withAds("example.com", areBlocked = false)
        assertTrue(rules.blocksAds("shop.example.com"))
        assertTrue(rules.blocksAds("notexample.com"))
    }

    @Test fun `compatibility mode rests everything, and the earlier choices come back`() {
        val own = usual.withCopy("example.com", isFree = true)
        val resting = own.withCompatible("example.com", isOn = true)
        assertTrue(resting.isCompatible("example.com"))
        assertFalse(resting.blocksAds("example.com"))
        assertFalse(resting.freesCopy("example.com"))
        assertTrue("example.com" !in resting.copyOrigins.joinToString())
        assertEquals(own, resting.withCompatible("example.com", isOn = false))
    }

    @Test fun `a site can go back to usual at once`() {
        val other = usual.withCopy("other.org", isFree = true)
        val rules = other.withAds("example.com", false).withCompatible("example.com", true).withCopy("example.com", true)
        assertFalse(rules.isUsual("www.example.com"))
        assertEquals(other, rules.without("www.example.com"))
    }

    @Test fun `a page without a site is never remembered`() {
        assertEquals(usual, usual.withAds("", false).withCompatible("", true).withCopy("", true))
    }

    @Test fun `copying is freed on both names of the site and nowhere else`() {
        assertEquals(
            setOf("https://example.com", "https://www.example.com", "http://example.com", "http://www.example.com"),
            usual.withCopy("www.example.com", isFree = true).copyOrigins,
        )
    }
}
