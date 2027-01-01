package app.bulls.downloadmanager.data

import app.bulls.downloadmanager.data.Drawing.Companion.ofWays
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturesTest {
    private val corner = ofWays("DR")
    private val closing = OwnGesture(corner, GestureAction.CLOSE_TAB)
    private val controls = Controls(gestures = listOf(closing))

    /** As a finger draws it: bigger, somewhere else, and never quite straight. */
    private fun byHand(vararg corners: Pair<Int, Int>): Drawing {
        val spots = corners.toList().zipWithNext().flatMap { (from, to) ->
            (0 until 40).map { i -> Spot(300 + from.first + (to.first - from.first) * i / 40f + 9 * sin(i / 3f), 700 + from.second + (to.second - from.second) * i / 40f + 7 * cos(i / 4f)) }
        }
        return Drawing.of(spots)!!
    }
    private fun circle(turn: Int) = Drawing.of((0..60).map { Spot(200 * sin(turn * it * 2 * PI / 60).toFloat(), -200 * cos(it * 2 * PI / 60).toFloat()) })!!

    @Test fun `a new user can already go to the next tab and back`() {
        assertEquals(GestureAction.NEXT_TAB, Controls().actionFor(byHand(400 to 0, 0 to 20)))
        assertEquals(GestureAction.PREVIOUS_TAB, Controls().actionFor(byHand(0 to 0, 400 to 20)))
    }

    @Test fun `a shape is known again although nobody draws it twice the same way`() {
        assertEquals(GestureAction.CLOSE_TAB, controls.actionFor(byHand(0 to 0, 20 to 300, 260 to 320)))
        assertEquals(GestureAction.CLOSE_TAB, controls.actionFor(byHand(0 to 0, 0 to 500, 300 to 480)))
    }

    @Test fun `only the whole shape does something`() {
        assertNull(controls.actionFor(byHand(0 to 0, 0 to 300)))
        assertNull(controls.actionFor(byHand(0 to 0, 300 to 0)))
        assertNull(controls.actionFor(byHand(0 to 300, 0 to 0, 300 to 0)))
    }

    @Test fun `a shape may have as many turns as the user likes`() {
        val crown = arrayOf(0 to 300, 0 to 0, 100 to 200, 200 to 0, 300 to 200, 400 to 0, 400 to 300, 0 to 300)
        val own = Controls().with(OwnGesture(byHand(*crown), GestureAction.DOWNLOADS))
        assertEquals(GestureAction.DOWNLOADS, own.actionFor(byHand(*crown.map { it.first + 20 to it.second * 2 }.toTypedArray())))
    }

    @Test fun `a zigzag is no crooked line`() {
        val zigzag = byHand(0 to 0, 130 to 320, 260 to 0, 390 to 320, 520 to 0, 650 to 320, 780 to 0)
        assertFalse(zigzag.isLike(ofWays("R")))
        assertTrue(zigzag.isLike(byHand(0 to 0, 90 to 180, 190 to 10, 270 to 200, 390 to 0, 480 to 190, 590 to 20)))
        assertNull(Controls().actionFor(zigzag))
    }

    @Test fun `round shapes work too, and know their direction`() {
        val own = controls.with(OwnGesture(circle(1), GestureAction.RELOAD))
        assertEquals(GestureAction.RELOAD, own.actionFor(circle(1)))
        assertNull(own.actionFor(circle(-1)))
    }

    @Test fun `all ready shapes can be told apart`() {
        Drawing.ready.forEach { one -> assertEquals(listOf(one), Drawing.ready.filter { it.isLike(one) }) }
    }

    @Test fun `a page keeps every movement that no gesture begins with`() {
        assertTrue(controls.hasGestureToward(5f, 60f))
        assertFalse(controls.hasGestureToward(0f, -60f))
        assertFalse(controls.hasGestureToward(60f, 0f))
    }

    @Test fun `nearly the same shape drawn again changes what it does`() {
        val next = controls.with(OwnGesture(byHand(0 to 0, 10 to 300, 290 to 300), GestureAction.HOME))
        assertEquals(listOf(GestureAction.HOME), next.gestures.map { it.action })
        assertEquals(emptyList<OwnGesture>(), next.withoutGesture(next.gestures[0]).gestures)
    }

    @Test fun `a tap is no shape, and a gesture without an action is not kept`() {
        assertNull(Drawing.of(listOf(Spot(5f, 5f))))
        assertNull(Drawing.of(listOf(Spot(5f, 5f), Spot(5f, 5f))))
        assertEquals(controls, controls.with(OwnGesture(ofWays("U"), GestureAction.NOTHING)))
    }

    @Test fun `own gestures survive being saved, and so does having none`() {
        val own = listOf(closing, OwnGesture(circle(1), GestureAction.TOP))
        assertEquals(own, OwnGestures.read(OwnGestures.write(own)))
        assertEquals(emptyList<OwnGesture>(), OwnGestures.read(OwnGestures.write(emptyList())))
        assertEquals(OwnGestures.usual, OwnGestures.read(null))
    }

    @Test fun `gestures from before, and damaged ones`() {
        assertEquals(listOf(closing), OwnGestures.read("X:HOME;DR:CLOSE_TAB;U:FLY;;1,2,3:TOP;DR:HOME"))
        assertNotNull(OwnGestures.read("LRLR:HOME").single().drawing)
    }
}
