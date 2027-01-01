package app.bulls.downloadmanager.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookTest {
    private val red = 0xFFFF0000.toInt()
    private val navy = 0xFF001030.toInt()

    @Test fun `own colours survive being saved and read again`() {
        val own = mapOf(ColorRole.BACKGROUND to navy, ColorRole.TEXT to red)
        assertEquals(own, Look.readColors(Look.writeColors(own)))
    }

    @Test fun `nothing saved means no own colours`() {
        assertEquals(emptyMap<ColorRole, Int>(), Look.readColors(null))
        assertEquals(emptyMap<ColorRole, Int>(), Look.readColors(""))
    }

    @Test fun `damaged and unknown parts are skipped and the rest is kept`() {
        assertEquals(mapOf(ColorRole.TEXT to red), Look.readColors("SPARKLE=#00FF00,TEXT=#FF0000,CARDS=oops,=,LINES"))
    }

    @Test fun `a typed colour may be long or short, with or without the hash`() {
        assertEquals(0xFF1A2B3C.toInt(), Look.parseHex("#1a2b3c"))
        assertEquals(0xFF1A2B3C.toInt(), Look.parseHex(" 1A2B3C "))
        assertEquals(0xFFAABBCC.toInt(), Look.parseHex("abc"))
    }

    @Test fun `text that is not a colour is refused`() {
        listOf("", "#", "12345", "1234567", "zzzzzz", "-12345", "+1a2b3").forEach { assertNull(it, Look.parseHex(it)) }
    }

    @Test fun `a colour is shown the way it can be typed`() {
        assertEquals("#001030", Look.toHex(navy))
        assertEquals(navy, Look.parseHex(Look.toHex(navy)))
    }
}
