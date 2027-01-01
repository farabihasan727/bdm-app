package app.bulls.downloadmanager.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataSaverTest {
    private val always = DataSaver(SaverTime.ALWAYS)

    @Test fun `it can count for mobile data only`() {
        val mobile = DataSaver(SaverTime.MOBILE)
        assertTrue(mobile.isOn(isMetered = true))
        assertFalse(mobile.isOn(isMetered = false))
        assertTrue(always.isOn(isMetered = false))
        assertFalse(DataSaver().isOn(isMetered = true))
    }

    @Test fun `fonts of pages are left out, whatever is behind their name`() {
        listOf("https://a.com/x.woff2", "https://a.com/x.WOFF?v=3", "https://a.com/x.ttf#iefix", "https://a.com/x.otf").forEach { assertTrue(it, always.leavesOut(it, "*/*")) }
        assertTrue(always.leavesOut("https://a.com/font/17", "font/woff2,*/*"))
    }

    @Test fun `everything else of the page is loaded`() {
        listOf("https://a.com/", "https://a.com/woff2.js", "https://a.com/a.css?font=x.woff2", "https://a.com/p.jpg").forEach { assertFalse(it, always.leavesOut(it, "*/*")) }
        assertFalse(always.copy(noFonts = false).leavesOut("https://a.com/x.woff2", null))
    }

    @Test fun `it survives being saved, and nothing saved means off`() {
        val own = DataSaver(SaverTime.MOBILE, noAutoplay = false, noFonts = false, noPictures = true)
        assertEquals(own, DataSaver.read(DataSaver.write(own)))
        assertEquals(DataSaver(), DataSaver.read(null))
        assertEquals(DataSaver(), DataSaver.read("SOMETIMES"))
    }
}
