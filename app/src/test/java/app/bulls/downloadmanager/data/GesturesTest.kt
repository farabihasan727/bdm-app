package app.bulls.downloadmanager.data

import app.bulls.downloadmanager.data.Way.DOWN
import app.bulls.downloadmanager.data.Way.LEFT
import app.bulls.downloadmanager.data.Way.RIGHT
import app.bulls.downloadmanager.data.Way.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturesTest {
    private val closing = OwnGesture(listOf(DOWN, RIGHT), GestureAction.CLOSE_TAB)
    private val controls = Controls(gestures = listOf(closing))

    @Test fun `a new user can already go to the next tab and back`() {
        assertEquals(GestureAction.NEXT_TAB, Controls().actionFor(listOf(LEFT)))
        assertEquals(GestureAction.PREVIOUS_TAB, Controls().actionFor(listOf(RIGHT)))
    }

    @Test fun `only the whole shape does something`() {
        assertEquals(GestureAction.CLOSE_TAB, controls.actionFor(listOf(DOWN, RIGHT)))
        assertNull(controls.actionFor(listOf(DOWN)))
        assertNull(controls.actionFor(listOf(DOWN, RIGHT, UP)))
    }

    @Test fun `a page keeps every movement that no gesture begins with`() {
        assertTrue(controls.hasGestureFrom(DOWN))
        assertFalse(controls.hasGestureFrom(UP))
    }

    @Test fun `the same shape drawn again changes what it does`() {
        val next = controls.with(OwnGesture(closing.ways, GestureAction.HOME))
        assertEquals(listOf(OwnGesture(closing.ways, GestureAction.HOME)), next.gestures)
        assertEquals(emptyList<OwnGesture>(), next.withoutGesture(closing.ways).gestures)
    }

    @Test fun `a gesture without a shape or without an action is not kept`() {
        assertEquals(controls, controls.with(OwnGesture(emptyList(), GestureAction.HOME)))
        assertEquals(controls, controls.with(OwnGesture(listOf(UP), GestureAction.NOTHING)))
    }

    @Test fun `own gestures survive being saved, and so does having none`() {
        val own = listOf(closing, OwnGesture(listOf(UP), GestureAction.TOP))
        assertEquals(own, OwnGestures.read(OwnGestures.write(own)))
        assertEquals(emptyList<OwnGesture>(), OwnGestures.read(OwnGestures.write(emptyList())))
        assertEquals(OwnGestures.usual, OwnGestures.read(null))
    }

    @Test fun `damaged gestures are left out`() = assertEquals(listOf(closing), OwnGestures.read("X:HOME;DR:CLOSE_TAB;U:FLY;;DR:HOME"))
}
