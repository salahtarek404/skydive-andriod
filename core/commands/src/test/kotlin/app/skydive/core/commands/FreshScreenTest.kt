/*
 * Ports the navigation checks in Scripts/test-live.sh from skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 */
package app.skydive.core.commands

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshScreenTest {
    private val fresh = FreshScreen(quietMs = 300, minimumMs = 120, timeoutMs = 2500)

    @Test
    fun `accepts commands before anything happened`() {
        assertTrue(fresh.accepts(0))
        assertTrue(fresh.settled(0))
    }

    @Test
    fun `waits for the screen to go quiet`() {
        fresh.acted(1000)
        assertFalse(fresh.settled(1050))
        fresh.changed(1200)
        assertFalse(fresh.settled(1400))
        fresh.changed(1450)
        assertFalse(fresh.settled(1700))
        assertTrue(fresh.settled(1750))
    }

    @Test
    fun `a change from before the action doesn't count as quiet time`() {
        fresh.changed(500)
        fresh.acted(1000)
        assertFalse(fresh.settled(1200))
        assertTrue(fresh.settled(1300))
    }

    @Test
    fun `a screen that never stops moving is read after the wait runs out`() {
        fresh.acted(0)
        for (time in 0L..2400L step 100) {
            fresh.changed(time)
            assertFalse(fresh.settled(time))
        }
        fresh.changed(2500)
        assertTrue(fresh.settled(2500))
    }

    @Test
    fun `refuses commands chosen from an older screen`() {
        fresh.acted(1000)
        assertFalse(fresh.accepts(3000))
        fresh.published(4000)
        assertFalse(fresh.accepts(3900))
        assertTrue(fresh.accepts(4100))
        fresh.acted(5000)
        assertFalse(fresh.accepts(6000))
    }
}
