package app.bulls.downloadmanager.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import app.bulls.downloadmanager.data.ColorRole
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMakerTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val grey = 0xFF777777.toInt()
    private val seeds = listOf(0xFF0B6BCB, 0xFF2E7D32, 0xFFC2185B, 0xFFFFFF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFFFFFF, 0xFF000000, 0xFF777777).map { it.toInt() }

    private fun spread(color: Int): Int {
        val parts = listOf(color shr 16 and 255, color shr 8 and 255, color and 255)
        return parts.max() - parts.min()
    }

    private fun ColorScheme.textIsReadable() = listOf(background, surfaceContainer, surfaceContainerHigh).all {
        contrast(onSurface.toArgb(), it.toArgb()) >= 4.5 && contrast(onSurfaceVariant.toArgb(), it.toArgb()) >= 4.5
    }

    @Test fun `contrast is measured the standard way`() {
        assertEquals(21.0, contrast(white, black), 0.01)
        assertEquals(1.0, contrast(grey, grey), 0.001)
        assertEquals(4.48, contrast(grey, white), 0.01)
    }

    @Test fun `a shade has the wanted lightness`() {
        assertEquals(black, toned(0xFF0B6BCB.toInt(), 0.0))
        assertEquals(white, toned(0xFF0B6BCB.toInt(), 100.0))
        // Lightness 50 of a grey is 119 of 255.
        assertTrue(abs((toned(grey, 50.0) and 255) - 119) <= 1)
    }

    @Test fun `one colour gives a theme that is easy to read, light and dark`() {
        for (seed in seeds) for (isDark in listOf(false, true)) {
            val colors = schemeFrom(seed, isDark)
            val name = "${Integer.toHexString(seed)} dark=$isDark"
            assertTrue(name, colors.textIsReadable())
            assertEquals(name, emptyList<ColorRole>(), colors.hardToRead())
            assertTrue(name, contrast(colors.onPrimary.toArgb(), colors.primary.toArgb()) >= 4.5)
            assertTrue(name, contrast(colors.onSecondaryContainer.toArgb(), colors.secondaryContainer.toArgb()) >= 4.5)
        }
    }

    @Test fun `a colour keeps its hue and grey stays grey`() {
        val blue = schemeFrom(0xFF0B6BCB.toInt(), false).primary.toArgb()
        assertTrue((blue and 255) > (blue shr 16 and 255))
        listOf(white, black, grey).forEach { assertTrue(spread(schemeFrom(it, false).primary.toArgb()) <= 2) }
    }

    @Test fun `black mode has a truly black background and still reads well`() {
        for (seed in seeds) {
            val colors = schemeFrom(seed, true).with(emptyMap(), isBlack = true)
            assertEquals(black, colors.background.toArgb())
            assertEquals(black, colors.surface.toArgb())
            assertTrue(colors.textIsReadable())
        }
    }

    @Test fun `black mode stays black whatever background was chosen for dark`() {
        assertEquals(black, schemeFrom(grey, true).with(mapOf(ColorRole.BACKGROUND to white), isBlack = true).background.toArgb())
    }

    @Test fun `every own colour is used exactly as chosen`() {
        val pink = 0xFFFF55AA.toInt()
        val places = mapOf<ColorRole, (ColorScheme) -> Int>(
            ColorRole.MAIN to { it.primary.toArgb() },
            ColorRole.BACKGROUND to { it.background.toArgb() },
            ColorRole.CARDS to { it.surfaceContainerHigh.toArgb() },
            ColorRole.BARS to { it.surfaceContainer.toArgb() },
            ColorRole.TEXT to { it.onSurface.toArgb() },
            ColorRole.LINES to { it.outlineVariant.toArgb() },
            ColorRole.ERRORS to { it.error.toArgb() },
        )
        assertEquals(ColorRole.entries.toSet(), places.keys)
        places.forEach { (role, place) -> assertEquals(role.name, pink, place(schemeFrom(grey, false).with(mapOf(role to pink), false))) }
    }

    @Test fun `cards and bars follow an own background`() {
        val before = schemeFrom(grey, false)
        val after = before.with(mapOf(ColorRole.BACKGROUND to 0xFFCCE0FF.toInt()), false)
        assertNotEquals(before.surfaceContainerHigh, after.surfaceContainerHigh)
        assertTrue(contrast(after.surfaceContainerHigh.toArgb(), after.background.toArgb()) < 1.6)
    }

    @Test fun `words on a button are readable for every main colour`() {
        for (main in seeds) {
            val colors = schemeFrom(grey, false).with(mapOf(ColorRole.MAIN to main, ColorRole.ERRORS to main), false)
            assertTrue(contrast(colors.onPrimary.toArgb(), main) >= 4.5)
            assertTrue(contrast(colors.onError.toArgb(), main) >= 4.5)
        }
    }

    @Test fun `hard to read colours are noticed`() {
        val base = schemeFrom(grey, false)
        assertEquals(listOf(ColorRole.TEXT), base.with(mapOf(ColorRole.TEXT to 0xFFDDDDDD.toInt()), false).hardToRead())
        assertEquals(listOf(ColorRole.MAIN), base.with(mapOf(ColorRole.MAIN to 0xFFFFFF00.toInt()), false).hardToRead())
    }

    @Test fun `the one-tap fix always gives readable colours`() {
        val backgrounds = seeds + grey + 0xFF7A7A7A.toInt()
        for (isDark in listOf(false, true)) for (isBlack in listOf(false, isDark)) for (background in backgrounds) for (other in seeds) {
            val base = schemeFrom(0xFF0B6BCB.toInt(), isDark)
            val own = ColorRole.entries.associateWith { other } + (ColorRole.BACKGROUND to background)
            val fixed = base.with(readable(base, own, isBlack), isBlack)
            assertEquals("${Integer.toHexString(background)} ${Integer.toHexString(other)} black=$isBlack", emptyList<ColorRole>(), fixed.hardToRead())
        }
    }

    @Test fun `the fix keeps the chosen background and leaves good colours alone`() {
        val base = schemeFrom(grey, false)
        val good = mapOf(ColorRole.BACKGROUND to white, ColorRole.TEXT to black)
        assertEquals(good, readable(base, good, false))
        assertEquals(grey, readable(base, mapOf(ColorRole.BACKGROUND to grey), false)[ColorRole.BACKGROUND])
    }

    @Test fun `a middle grey is found for white pages with black cards`() {
        val own = mapOf(ColorRole.BACKGROUND to white, ColorRole.CARDS to black)
        val fixed = readable(schemeFrom(grey, false), own, false)
        assertEquals(own, fixed - ColorRole.TEXT)
        assertTrue(contrast(fixed.getValue(ColorRole.TEXT), white) >= 4.5 && contrast(fixed.getValue(ColorRole.TEXT), black) >= 4.5)
    }

    @Test fun `bars that no text can match are let go, and only they`() {
        val own = mapOf(ColorRole.BACKGROUND to white, ColorRole.CARDS to black, ColorRole.BARS to grey)
        val fixed = readable(schemeFrom(grey, false), own, false)
        assertEquals(mapOf(ColorRole.BACKGROUND to white, ColorRole.CARDS to black), fixed - ColorRole.TEXT)
    }

    @Test fun `fixed text is comfortable to read where the colours allow it`() {
        val base = schemeFrom(0xFF0B6BCB.toInt(), true)
        val fixed = base.with(readable(base, mapOf(ColorRole.TEXT to black), isBlack = true), isBlack = true)
        assertTrue(contrast(fixed.onSurface.toArgb(), fixed.surfaceContainerHigh.toArgb()) >= 7)
    }
}
