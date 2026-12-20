package io.github.ih8legal.chillcabin.prefs

import org.junit.Assert.assertEquals
import org.junit.Test

/** TEMPORARY style picker. */
class SettingsTest {
    @Test fun styleDefaultsToB() {
        assertEquals(1, Settings({ FakePrefs() }).smokeStyle)
        assertEquals(1, Settings({ null }).smokeStyle)
    }

    @Test fun styleReadLiveAndJunkFallsBack() {
        val p = FakePrefs(); val s = Settings({ p })
        p.edit().putInt(Keys.SMOKE_STYLE, 2).apply(); assertEquals(2, s.smokeStyle)
        p.edit().putInt(Keys.SMOKE_STYLE, 0).apply(); assertEquals(0, s.smokeStyle)
        p.edit().putInt(Keys.SMOKE_STYLE, 7).apply(); assertEquals(1, s.smokeStyle)
        p.edit().putString(Keys.SMOKE_STYLE, "x").apply(); assertEquals(1, s.smokeStyle)
    }
}
