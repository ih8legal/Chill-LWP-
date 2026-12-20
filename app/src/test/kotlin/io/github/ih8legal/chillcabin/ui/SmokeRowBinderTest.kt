package io.github.ih8legal.chillcabin.ui

import io.github.ih8legal.chillcabin.prefs.FakePrefs
import io.github.ih8legal.chillcabin.prefs.Keys
import org.junit.Assert.*
import org.junit.Test

class SmokeRowBinderTest {
    @Test fun defaultsOnAndSixty() {
        val b = SmokeRowBinder(FakePrefs())
        assertTrue(b.initialChecked())
        assertEquals(60, b.initialIntensity())
    }

    @Test fun toggleWritesKey() {
        val p = FakePrefs(); val b = SmokeRowBinder(p)
        b.onChecked(false)
        assertFalse(p.getBoolean(Keys.ENABLED, true))
        assertFalse(SmokeRowBinder(p).initialChecked())
        b.onChecked(true)
        assertTrue(p.getBoolean(Keys.ENABLED, false))
    }

    @Test fun intensityClampedAndWritten() {
        val p = FakePrefs(); val b = SmokeRowBinder(p)
        b.onIntensity(-5); assertEquals(0, p.getInt(Keys.INTENSITY, -1))
        b.onIntensity(140); assertEquals(100, p.getInt(Keys.INTENSITY, -1))
        b.onIntensity(42); assertEquals(42, p.getInt(Keys.INTENSITY, -1))
        assertEquals(42, b.initialIntensity())
    }

    @Test fun sliderHiddenWhenOff() {
        val b = SmokeRowBinder(FakePrefs())
        assertTrue(b.sliderVisible(true))
        assertFalse(b.sliderVisible(false))
    }

    // TEMPORARY style picker
    @Test fun styleDefaultsToB() = assertEquals(1, SmokeRowBinder(FakePrefs()).initialStyle())

    @Test fun styleCyclesAndWrites() {
        val p = FakePrefs(); val b = SmokeRowBinder(p)
        p.edit().putInt(Keys.SMOKE_STYLE, 0).apply()
        assertEquals(1, b.cycleStyle()); assertEquals(1, p.getInt(Keys.SMOKE_STYLE, -1))
        assertEquals(2, b.cycleStyle()); assertEquals(2, p.getInt(Keys.SMOKE_STYLE, -1))
        assertEquals(0, b.cycleStyle()); assertEquals(0, p.getInt(Keys.SMOKE_STYLE, -1))
        assertEquals(0, SmokeRowBinder(p).initialStyle())
    }

    @Test fun styleLabels() {
        assertEquals("Smoke style: A \u2014 current", SmokeRowBinder.styleLabel(0))
        assertEquals("Smoke style: B \u2014 billowy", SmokeRowBinder.styleLabel(1))
        assertEquals("Smoke style: C \u2014 wispy trail", SmokeRowBinder.styleLabel(2))
        assertEquals(SmokeRowBinder.styleLabel(1), SmokeRowBinder.styleLabel(9)) // junk -> default
    }
}
