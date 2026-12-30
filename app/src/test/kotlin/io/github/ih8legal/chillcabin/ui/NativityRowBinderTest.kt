package io.github.ih8legal.chillcabin.ui

import io.github.ih8legal.chillcabin.prefs.FakePrefs
import io.github.ih8legal.chillcabin.prefs.Keys
import io.github.ih8legal.chillcabin.prefs.Settings
import org.junit.Assert.*
import org.junit.Test

class NativityRowBinderTest {
    @Test fun switchReachesTheSettings() {
        val p = FakePrefs(); val b = NativityRowBinder(p); val s = Settings({ p })
        assertTrue(b.initialChecked()); assertTrue(s.nativityEnabled)
        b.onChecked(false)
        assertFalse(b.initialChecked()); assertFalse(s.nativityEnabled)
    }
    @Test fun appStarFollowsTheAppsEasterEggSetting() {
        val p = FakePrefs(); val s = Settings({ p })
        assertTrue(s.easterEggs)
        p.edit().putBoolean(Keys.EASTER_EGGS, false).apply()
        assertFalse(s.easterEggs)
    }
}
