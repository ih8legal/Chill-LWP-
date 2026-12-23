package io.github.ih8legal.chillcabin.ui

import io.github.ih8legal.chillcabin.prefs.FakePrefs
import io.github.ih8legal.chillcabin.prefs.Keys
import io.github.ih8legal.chillcabin.prefs.Settings
import org.junit.Assert.*
import org.junit.Test

class NativityRowBinderTest {
    @Test fun defaults() {
        val b = NativityRowBinder(FakePrefs())
        assertTrue(b.initialChecked()); assertEquals(0, b.initialDay()); assertEquals(50, b.initialSize())
    }
    @Test fun slidersReachTheSettings() {
        val p = FakePrefs(); val b = NativityRowBinder(p); val s = Settings({ p })
        assertEquals(0.05f, s.nativitySize, 1e-6f); assertEquals(0, s.nativityTestDay); assertTrue(s.nativityEnabled)
        b.onDay(18); b.onSize(85); b.onChecked(false)
        assertEquals(18, s.nativityTestDay); assertEquals(0.085f, s.nativitySize, 1e-6f); assertFalse(s.nativityEnabled)
        b.onDay(99); b.onSize(5)
        assertEquals(31, s.nativityTestDay); assertEquals(0.03f, s.nativitySize, 1e-6f)
    }
    @Test fun labels() {
        val b = NativityRowBinder(FakePrefs())
        assertEquals("Test date: today", b.dayLabel(0)); assertEquals("Test date: Dec 24", b.dayLabel(24))
        assertEquals("Test size: 5.0%", b.sizeLabel(50)); assertEquals("Test size: 12.5%", b.sizeLabel(125))
    }
    @Test fun appStarFollowsTheAppsEasterEggSetting() {
        val p = FakePrefs(); val s = Settings({ p })
        assertTrue(s.easterEggs)
        p.edit().putBoolean(Keys.EASTER_EGGS, false).apply()
        assertFalse(s.easterEggs)
    }
}
