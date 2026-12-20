package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test

class FrameClockTest {
    private val s = 1_000_000_000L

    @Test fun firstTickIsZero() {
        val c = FrameClock(); c.tick(123 * s, false)
        assertEquals(0f, c.dtSec, 0f); assertEquals(0f, c.timeSec, 0f)
    }

    @Test fun advancesAndWraps() {
        val c = FrameClock(periodSec = 20.0)
        var t = 5_000L * s
        c.tick(t, false)
        repeat(250) { t += s / 10; c.tick(t, false) } // 25 s
        assertEquals(0.1f, c.dtSec, 1e-5f)
        assertEquals(5f, c.timeSec, 1e-3f)
        assertTrue(c.timeSec < 20f)
    }

    @Test fun frozenHoldsTimeAndResumesWithoutJump() {
        val c = FrameClock()
        var t = 0L
        c.tick(t, false); repeat(10) { t += s / 10; c.tick(t, false) }
        val held = c.timeSec
        repeat(100) { t += s / 10; c.tick(t, true); assertEquals(0f, c.dtSec, 0f); assertEquals(held, c.timeSec, 0f) }
        t += s / 10; c.tick(t, false)
        assertEquals(held + 0.1f, c.timeSec, 1e-4f)
    }

    @Test fun longPauseIsClamped() {
        val c = FrameClock(maxDtSec = 0.25)
        c.tick(0L, false); c.tick(600 * s, false)
        assertEquals(0.25f, c.dtSec, 1e-6f)
    }

    @Test fun clockGoingBackIsZeroDt() {
        val c = FrameClock()
        c.tick(10 * s, false); c.tick(9 * s, false)
        assertEquals(0f, c.dtSec, 0f)
    }

    @Test fun hugeNanosStaySmall() {
        val c = FrameClock()
        var t = Long.MAX_VALUE / 2
        c.tick(t, false)
        repeat(1000) { t += 16_666_667L; c.tick(t, false) }
        assertTrue(c.timeSec in 0f..20f)
        assertEquals(16.6667f, c.timeSec, 1e-2f)
    }
}
