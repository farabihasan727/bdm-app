package app.bulls.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomTest {
    @Test fun `a word that fits keeps all columns`() = assertEquals(4, Room.columns(width = 1000, widest = 250, most = 4))

    @Test fun `a longer word takes away a column`() = assertEquals(3, Room.columns(width = 1000, widest = 251, most = 4))

    @Test fun `a very long word still leaves two columns`() = assertEquals(2, Room.columns(width = 1000, widest = 900, most = 4))

    @Test fun `no words need no fewer columns`() = assertEquals(4, Room.columns(width = 1000, widest = 0, most = 4))

    @Test fun `equal places fit when the longest word fits`() {
        assertTrue(Room.fits(width = 300, widest = 100, places = 3))
        assertFalse(Room.fits(width = 300, widest = 101, places = 3))
    }
}
