package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.Drawing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeReaderTest {
    private fun draw(vararg points: Pair<Int, Int>) = StrokeReader(40f).apply {
        points.toList().zipWithNext().forEach { (from, to) -> for (i in 0..50) add(from.first + (to.first - from.first) * i / 50f, from.second + (to.second - from.second) * i / 50f) }
    }

    @Test fun `a short movement is nothing`() {
        assertFalse(draw(0 to 0, 30 to 0).isMeant)
        assertNull(draw(0 to 0, 30 to 0).drawing())
    }

    @Test fun `a long one is read with all its turns`() {
        val reader = draw(0 to 0, 200 to 0, 200 to 200, 0 to 200, 0 to 0, 200 to 0, 200 to 200)
        assertTrue(reader.isMeant)
        assertTrue(reader.drawing()!!.isLike(Drawing.ofWays("RDLURD")))
    }

    @Test fun `small steps are left out, so a slow finger does not fill the memory`() = assertEquals(11, StrokeReader(40f).run {
        (0..1000).count { add(it / 10f, 0f) }
    })
}
