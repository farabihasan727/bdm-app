package app.bulls.downloadmanager.data

import app.bulls.downloadmanager.data.BarItem.ADDRESS
import app.bulls.downloadmanager.data.BarItem.BACK
import app.bulls.downloadmanager.data.BarItem.FORWARD
import app.bulls.downloadmanager.data.BarItem.HOME
import app.bulls.downloadmanager.data.BarItem.MENU
import app.bulls.downloadmanager.data.BarItem.MORE
import app.bulls.downloadmanager.data.BarItem.NEW_TAB
import app.bulls.downloadmanager.data.BarItem.RELOAD
import app.bulls.downloadmanager.data.BarItem.SHARE
import app.bulls.downloadmanager.data.BarItem.TABS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlsTest {
    private val usual = Controls()

    private val compact = usual.copy(isCompact = true)

    @Test fun `back, forward and a new tab are in reach, with the new tab in the middle`() {
        assertEquals(listOf(MENU, BACK, FORWARD, NEW_TAB, HOME, TABS, MORE), usual.buttons)
    }

    @Test fun `one row has less room, so the less important buttons wait outside`() {
        assertEquals(listOf(MENU, ADDRESS, NEW_TAB, HOME, TABS, MORE), compact.compactRow)
        assertEquals(usual.bar, compact.copy(isCompact = false).bar)
    }

    @Test fun `someone who never changed an older bar gets the new one, anyone else keeps their own`() {
        assertEquals(usual.bar, Controls.readBar("MENU,HOME,ADDRESS,TABS,MORE"))
        assertEquals(usual.bar, Controls.readBar("2,MENU,HOME,ADDRESS,NEW_TAB,TABS,MORE"))
        assertEquals(listOf(HOME, MENU, ADDRESS, TABS, MORE), Controls.readBar("HOME,MENU,ADDRESS,TABS,MORE"))
    }

    @Test fun `a button moves one place`() {
        assertEquals(listOf(BACK, MENU, FORWARD, NEW_TAB, HOME, TABS, MORE), usual.moved(BACK, -1).buttons)
        assertEquals(listOf(MENU, BACK, NEW_TAB, FORWARD, HOME, TABS, MORE), usual.moved(FORWARD, 1).buttons)
    }

    @Test fun `in one row a button also moves past the address`() {
        val own = Controls(bar = listOf(HOME, ADDRESS, TABS, MORE), isCompact = true)
        assertEquals(listOf(ADDRESS, HOME, TABS, MORE), own.moved(HOME, 1).bar)
    }

    @Test fun `nothing moves out of the bar`() {
        assertEquals(usual, usual.moved(MENU, -1))
        assertEquals(usual, usual.moved(MORE, 1))
        assertEquals(usual, usual.moved(SHARE, 1))
    }

    @Test fun `the address and the menu can never be removed`() {
        assertEquals(usual, usual.without(ADDRESS))
        assertEquals(usual, usual.without(MORE))
        assertEquals(listOf(MENU, BACK, FORWARD, NEW_TAB, TABS, MORE), usual.without(HOME).buttons)
    }

    @Test fun `a new button comes before the menu, and only once`() {
        val more = usual.without(HOME).plus(SHARE)
        assertEquals(listOf(MENU, BACK, FORWARD, NEW_TAB, TABS, SHARE, MORE), more.buttons)
        assertEquals(more, more.plus(SHARE))
    }

    @Test fun `a full bar takes no more`() {
        assertEquals(7, usual.buttons.size)
        assertFalse(usual.hasRoom)
        assertEquals(usual, usual.plus(SHARE))
        assertFalse(Controls(bar = listOf(MENU, HOME, ADDRESS, BACK, TABS, MORE), isCompact = true).hasRoom)
    }

    @Test fun `the bar survives being saved and read again`() {
        val own = usual.without(HOME).plus(SHARE).moved(SHARE, -3).bar
        assertEquals(own, Controls.readBar(Controls.writeBar(own)))
        val older = listOf(MENU, HOME, ADDRESS, TABS, MORE)
        assertEquals(older, Controls.readBar(Controls.writeBar(older)))
    }

    @Test fun `a damaged bar still has an address and a way into the menu`() {
        assertEquals(usual.bar, Controls.readBar(null))
        assertEquals(listOf(HOME, ADDRESS, MORE), Controls.readBar("HOME,SPARKLE,HOME"))
        assertEquals(listOf(ADDRESS, MORE), Controls.readBar("ADDRESS,ADDRESS"))
        val long = Controls.readBar(BarItem.entries.joinToString(",") { it.name })
        assertEquals(7, long.size - 1)
        assertTrue(ADDRESS in long && MORE in long)
    }

    @Test fun `up and down mean into the page or to the edge, wherever the bar is`() {
        assertEquals(usual.swipeIn, usual.actionFor(dy = -100f))
        assertEquals(usual.swipeOut, usual.actionFor(dy = 100f))
        val top = usual.copy(addressAtBottom = false)
        assertEquals(top.swipeIn, top.actionFor(dy = 100f))
        assertEquals(top.swipeOut, top.actionFor(dy = -100f))
    }

    @Test fun `reload is a button like the others`() {
        assertTrue(RELOAD in usual.without(HOME).plus(RELOAD).bar)
    }
}
