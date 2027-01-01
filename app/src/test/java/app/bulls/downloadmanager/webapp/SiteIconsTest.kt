package app.bulls.downloadmanager.webapp

import org.junit.Assert.assertEquals
import org.junit.Test

class SiteIconsTest {
    @Test fun `reads the sizes that sites write`() {
        assertEquals(192, SiteIcons.sizeOf("180x180 192X192"))
        assertEquals(0, SiteIcons.sizeOf("any"))
        assertEquals(0, SiteIcons.sizeOf(""))
    }

    @Test fun `the smallest one that is sharp enough comes first, then the biggest of the rest`() {
        val icons = listOf(SiteIcon("16", 16), SiteIcon("512", 512), SiteIcon("unknown", 0), SiteIcon("180", 180), SiteIcon("192", 192))
        assertEquals(listOf("192", "512", "180", "16", "unknown"), SiteIcons.bestFirst(icons).map { it.url })
    }

    @Test fun `of two equal ones the one made for home screens wins`() {
        val icons = listOf(SiteIcon("plain", 192), SiteIcon("made for it", 192, isMaskable = true))
        assertEquals("made for it", SiteIcons.bestFirst(icons).first().url)
    }

    @Test fun `drawings that Android cannot read are left out`() {
        assertEquals(emptyList<SiteIcon>(), SiteIcons.bestFirst(listOf(SiteIcon("https://a.example/i.svg?v=2", 512))))
    }
}
