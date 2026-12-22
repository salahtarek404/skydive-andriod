/*
 * Ports the control checks in Scripts/test-live.sh from skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 */
package app.skydive.core.commands

import app.skydive.core.model.Bounds
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Point
import app.skydive.core.model.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GestureRulesTest {
    private val area = Bounds(0, 100, 720, 1500)

    @Test
    fun `taps stay inside the app area`() {
        assertNull(GestureRules.tapError(Point(360, 750), area))
        for (outside in listOf(Point(360, 99), Point(360, 1500), Point(-1, 750), Point(720, 750))) {
            assertNotNull(GestureRules.tapError(outside, area))
        }
    }

    @Test
    fun `swipes stay inside the area, move, and take a sensible time`() {
        val good = PhoneAction.Swipe(Point(360, 300), Point(360, 1200))
        assertNull(GestureRules.swipeError(good, area))
        assertNotNull(GestureRules.swipeError(good.copy(to = good.from), area))
        assertNotNull(GestureRules.swipeError(good.copy(to = Point(100, 0)), area))
        assertNotNull(GestureRules.swipeError(good.copy(durationMs = 100), area))
        assertNotNull(GestureRules.swipeError(good.copy(durationMs = 1001), area))
    }

    @Test
    fun `scroll amounts map to three finger distances`() {
        val expected =
            mapOf(1.0 to 0.08, 3.0 to 0.08, 4.0 to 0.25, 8.0 to 0.25, 12.0 to 0.25, 13.0 to 0.64, 1000.0 to 0.64)
        expected.forEach { (magnitude, fraction) ->
            assertEquals(fraction, ScrollAmount.of(magnitude)!!.fraction, 0.0)
            assertEquals(fraction, ScrollAmount.of(-magnitude)!!.fraction, 0.0)
        }
        for (bad in listOf(0.0, Double.NaN, Double.POSITIVE_INFINITY)) assertNull(ScrollAmount.of(bad))
    }

    @Test
    fun `scrolling is centered, bounded and goes the right way`() {
        for (direction in ScrollDirection.entries) {
            for (amount in ScrollAmount.entries) {
                val swipe = GestureRules.scroll(direction, area, amount)
                assertNull(GestureRules.swipeError(swipe, area))
                val dx = swipe.to.x - swipe.from.x
                val dy = swipe.to.y - swipe.from.y
                when (direction) {
                    ScrollDirection.DOWN -> assertTrue(dy < 0 && dx == 0)
                    ScrollDirection.UP -> assertTrue(dy > 0 && dx == 0)
                    ScrollDirection.RIGHT -> assertTrue(dx < 0 && dy == 0)
                    ScrollDirection.LEFT -> assertTrue(dx > 0 && dy == 0)
                }
                val length = if (dx == 0) area.height else area.width
                assertEquals(amount.fraction, (abs(dx) + abs(dy)).toDouble() / length, 0.005)
            }
        }
    }

    @Test
    fun `a drag holds one contact until release`() {
        val drag = DragState(area)
        repeat(2) {
            assertEquals(DragState.Contact(Point(360, 750), DragState.Phase.BEGAN), drag.begin(Point(360, 750)))
            assertTrue(drag.active)
            assertThrows(IllegalStateException::class.java) { drag.begin(Point(360, 750)) }
            assertEquals(DragState.Contact(Point(360, 750), DragState.Phase.ENDED), drag.release())
            assertFalse(drag.active)
        }
        assertThrows(IllegalStateException::class.java) { drag.release() }
        assertThrows(IllegalStateException::class.java) { drag.move(Point(1, 200)) }
    }

    @Test
    fun `a vertical drag slows down before it ends`() {
        val drag = DragState(area)
        drag.begin(Point(360, 750))
        val moves = drag.move(Point(540, 1200))
        assertTrue(drag.isVertical)
        assertEquals(Point(540, 1200), moves.last().point)
        assertTrue(moves.size > 2)
        val steps = moves.zipWithNext { a, b -> b.point.y - a.point.y }
        assertTrue(steps.last() < steps.first())
        assertEquals(DragState.Contact(Point(540, 1200), DragState.Phase.ENDED), drag.release())
        assertFalse(drag.isVertical)
    }

    @Test
    fun `a long drag has at most twelve steps and never leaves the area`() {
        val drag = DragState(area)
        drag.begin(Point(36, 150))
        val moves = drag.move(Point(684, 1350))
        assertEquals(12, moves.size)
        assertTrue(moves.all { it.point in area })
        assertThrows(IllegalArgumentException::class.java) { drag.move(Point(684, 1501)) }
    }

    @Test
    fun `cancelling a drag forgets it`() {
        val drag = DragState(area)
        assertThrows(IllegalArgumentException::class.java) { drag.begin(Point(0, 0)) }
        drag.begin(Point(360, 750))
        drag.cancel()
        assertFalse(drag.active)
        assertThrows(IllegalStateException::class.java) { drag.release() }
    }
}
