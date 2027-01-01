package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.SiteRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteControlsTest {
    private var stored = SiteRules().withAds("known.com", areBlocked = false)
    private var saves = 0
    private val sites = SiteControls { edit ->
        saves++
        stored = edit(stored)
    }.apply { load(stored) }

    @Test fun `a choice in a normal tab counts at once and is saved`() {
        sites.change(isIncognito = false) { it.withCompatible("example.com", true) }
        assertTrue(sites.of(isIncognito = false).isCompatible("example.com"))
        assertTrue(stored.isCompatible("example.com"))
        assertFalse(stored.blocksAds("known.com"))
    }

    @Test fun `a choice in an incognito tab is never saved and stays there`() {
        sites.change(isIncognito = true) { it.withCopy("secret.com", true) }
        assertTrue(sites.of(isIncognito = true).freesCopy("secret.com"))
        assertFalse(sites.of(isIncognito = false).freesCopy("secret.com"))
        assertEquals(0, saves)
    }

    @Test fun `incognito tabs begin with what normal tabs use`() {
        assertFalse(sites.of(isIncognito = true).blocksAds("known.com"))
    }

    @Test fun `nothing is left when the last incognito tab has closed`() {
        sites.change(isIncognito = true) { it.withCopy("secret.com", true).withAds("known.com", areBlocked = true) }
        sites.forgetIncognito()
        assertFalse(sites.of(isIncognito = true).freesCopy("secret.com"))
        assertFalse(sites.of(isIncognito = true).blocksAds("known.com"))
    }

    @Test fun `a choice made before the saved ones are read is not lost`() {
        val early = SiteControls { edit -> stored = edit(stored) }
        early.change(isIncognito = false) { it.withCopy("example.com", true) }
        early.load(SiteRules().withAds("known.com", areBlocked = false))
        assertTrue(early.of(isIncognito = false).freesCopy("example.com"))
        assertFalse(early.of(isIncognito = false).blocksAds("known.com"))
    }
}
