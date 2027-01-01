package app.bulls.downloadmanager.ui

import app.bulls.downloadmanager.data.Look
import app.bulls.downloadmanager.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LiveEditorTest {
    private val saved = mutableListOf<Look>()
    private val editor = LiveEditor<Look> { saved += it }
    private val start = Look(mode = ThemeMode.DARK)

    @Test fun `trying a colour shows it but saves nothing`() {
        editor.tryOut(start.copy(seed = 1))
        assertEquals(1, editor.current(start).seed)
        assertEquals(emptyList<Look>(), saved)
    }

    @Test fun `one movement of the finger is one step back`() {
        repeat(20) { editor.tryOut(start.copy(seed = it)) }
        editor.keep(start, start.copy(seed = 20))
        editor.undo()
        assertEquals(start, editor.current(start))
        assertFalse(editor.canUndo)
    }

    @Test fun `changes go back one after the other, also a reset`() {
        val blue = start.copy(seed = 5)
        editor.keep(start, blue)
        editor.keep(start, Look())
        editor.undo()
        assertEquals(blue, editor.current(start))
        editor.undo()
        assertEquals(start, editor.current(start))
        assertEquals(listOf(blue, Look(), blue, start), saved)
    }

    @Test fun `choosing the same again is not a step`() {
        editor.keep(start, start)
        assertFalse(editor.canUndo)
    }
}
