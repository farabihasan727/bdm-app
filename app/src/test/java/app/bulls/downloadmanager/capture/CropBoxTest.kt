package app.bulls.downloadmanager.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CropBoxTest {
    private val box = CropBox(100f, 100f, 500f, 900f)
    private fun CropBox.by(grip: Grip, dx: Float, dy: Float) = drag(grip, dx, dy, 600f, 1000f, 50f)

    @Test fun `a corner wins over the sides, and the middle moves everything`() {
        assertEquals(Grip.TOP_LEFT, box.gripAt(110f, 95f, 30f))
        assertEquals(Grip.BOTTOM_RIGHT, box.gripAt(520f, 920f, 30f))
        assertEquals(Grip.RIGHT, box.gripAt(510f, 500f, 30f))
        assertEquals(Grip.TOP, box.gripAt(300f, 80f, 30f))
        assertEquals(Grip.WHOLE, box.gripAt(300f, 500f, 30f))
        assertNull(box.gripAt(20f, 20f, 30f))
    }

    @Test fun `only the held side moves`() {
        assertEquals(CropBox(100f, 100f, 450f, 900f), box.by(Grip.RIGHT, -50f, 70f))
        assertEquals(CropBox(80f, 130f, 500f, 900f), box.by(Grip.TOP_LEFT, -20f, 30f))
    }

    @Test fun `it stays in the picture and never vanishes`() {
        assertEquals(CropBox(100f, 100f, 600f, 1000f), box.by(Grip.BOTTOM_RIGHT, 400f, 400f))
        assertEquals(CropBox(450f, 100f, 500f, 900f), box.by(Grip.LEFT, 900f, 0f))
        assertEquals(CropBox(100f, 100f, 500f, 150f), box.by(Grip.BOTTOM, 0f, -2000f))
    }

    @Test fun `moving all of it keeps its size at the edge`() {
        assertEquals(CropBox(200f, 0f, 600f, 800f), box.by(Grip.WHOLE, 300f, -300f))
    }
}
