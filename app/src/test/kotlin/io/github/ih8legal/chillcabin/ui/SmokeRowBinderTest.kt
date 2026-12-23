package io.github.ih8legal.chillcabin.ui

import io.github.ih8legal.chillcabin.prefs.FakePrefs
import io.github.ih8legal.chillcabin.prefs.Keys
import org.junit.Assert.*
import org.junit.Test

class SmokeRowBinderTest {
    @Test fun defaultsOnAndFull() {
        val b = SmokeRowBinder(FakePrefs())
        assertTrue(b.initialChecked())
        assertEquals(100, b.initialIntensity())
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
}
