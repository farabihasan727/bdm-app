package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.Way
import app.bulls.downloadmanager.data.Way.DOWN
import app.bulls.downloadmanager.data.Way.LEFT
import app.bulls.downloadmanager.data.Way.RIGHT
import app.bulls.downloadmanager.data.Way.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeReaderTest {
    /** Goes from point to point in small steps, like a finger. */
    private fun draw(vararg points: Pair<Int, Int>): StrokeReader {
        val reader = StrokeReader(40f)
        var (x, y) = points[0]
        reader.add(x.toFloat(), y.toFloat())
        points.drop(1).forEach { (toX, toY) ->
            val fromX = x; val fromY = y
            for (i in 1..50) reader.add(fromX + (toX - fromX) * i / 50f, fromY + (toY - fromY) * i / 50f)
            x = toX; y = toY
        }
        return reader
    }
    private fun ways(vararg points: Pair<Int, Int>): List<Way> = draw(*points).ways

    @Test fun `a short movement is nothing`() = assertEquals(emptyList<Way>(), ways(0 to 0, 30 to 0))

    @Test fun `each straight way is read`() {
        assertEquals(listOf(RIGHT), ways(0 to 0, 300 to 0))
        assertEquals(listOf(LEFT), ways(300 to 0, 0 to 0))
        assertEquals(listOf(UP), ways(0 to 300, 0 to 0))
        assertEquals(listOf(DOWN), ways(0 to 0, 0 to 300))
    }

    @Test fun `a corner makes two pieces`() = assertEquals(listOf(DOWN, RIGHT), ways(0 to 0, 0 to 300, 300 to 300))

    @Test fun `back and forth counts as well`() = assertEquals(listOf(LEFT, RIGHT), ways(300 to 0, 0 to 0, 300 to 0))

    @Test fun `a line that is a little crooked is still one piece`() = assertEquals(listOf(RIGHT), ways(0 to 0, 150 to 25, 320 to -10))

    @Test fun `a slanting line is no clear way`() = assertEquals(emptyList<Way>(), ways(0 to 0, 300 to 300))

    @Test fun `more pieces than anybody can remember are refused`() {
        val reader = draw(0 to 0, 200 to 0, 200 to 200, 0 to 200, 0 to 0, 200 to 0)
        assertEquals(StrokeReader.MOST, reader.ways.size)
        assertTrue(reader.isTooLong)
        assertFalse(draw(0 to 0, 200 to 0, 200 to 200, 0 to 200, 0 to 0).isTooLong)
    }
}
