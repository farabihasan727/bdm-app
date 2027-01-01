package app.bulls.downloadmanager.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GlassTest {
    private val own = Glass(GlassColor.OWN, 0xFF102030.toInt(), shine = 0, clear = 100, blur = 35, round = 20, size = 120)

    @Test fun `the glass survives being saved and read again`() = assertEquals(own, Glass.read(Glass.write(own)))

    @Test fun `nothing saved means glass in the colours of the app`() {
        assertEquals(Glass(), Glass.read(null))
        assertEquals(GlassColor.APP, Glass.read(null).color)
    }

    @Test fun `a damaged part falls back alone, and no number leaves its range`() {
        assertEquals(own.copy(color = GlassColor.APP), Glass.read("WOOD;#102030;0;100;35;20;120"))
        assertEquals(Glass(GlassColor.OWN, shine = 0, clear = 100), Glass.read("OWN;oops;0;100"))
        assertEquals(own.copy(shine = 100, clear = 0, size = 130), Glass.read("OWN;#102030;900;-5;35;20;999"))
    }

    @Test fun `a ready-made style changes the glass but not the size that fits the fingers`() {
        val big = own.copy(size = 130)
        GlassStyles.forEach { style ->
            assertEquals(130, style.on(big).size)
            assertEquals(own.own, style.on(big).own)
            assertEquals(style, GlassStyles.firstOrNull { it.fits(style.on(big)) })
        }
        assertEquals(null, GlassStyles.firstOrNull { it.fits(own) })
    }
}
