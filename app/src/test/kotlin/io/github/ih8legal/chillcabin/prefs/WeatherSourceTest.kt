package io.github.ih8legal.chillcabin.prefs

import io.github.ih8legal.chillcabin.model.Season
import io.github.ih8legal.chillcabin.model.SmokeModel
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class WeatherSourceTest {
    private val july = LocalDateTime.of(2026, 7, 15, 12, 0)
    private fun src(p: FakePrefs, t: LocalDateTime = july) = WeatherSource(p, { t })

    @Test fun emptyPrefsGiveSeasonFallback() {
        val s = src(FakePrefs()).snapshot()
        assertNull(s.tempC)
        assertEquals(Season.SUMMER, s.season)
        assertEquals(Season.WINTER, src(FakePrefs(), LocalDateTime.of(2026, 1, 10, 9, 0)).snapshot().season)
        assertFalse(s.raining); assertFalse(s.snowing)
        assertEquals(1f, s.daylight, 0.01f)
    }
    @Test fun southernHemisphereFlipsDateSeason() {
        val p = FakePrefs().apply { edit().putInt(Keys.HEMISPHERE, -1).apply() }
        assertEquals(Season.WINTER, src(p).snapshot().season)
    }
    @Test fun staleCurrentSeasonKeyIsIgnored() {
        // 1.2.7.6 never writes current_season; a value left by an older version must not pin the season.
        val p = FakePrefs().apply { edit().putInt(Keys.CURRENT_SEASON, 3).apply() }
        assertEquals(Season.SUMMER, src(p).snapshot().season)
        val south = FakePrefs().apply { edit().putInt(Keys.CURRENT_SEASON, 1).putInt(Keys.HEMISPHERE, -1).apply() }
        assertEquals(Season.WINTER, src(south).snapshot().season)
    }
    @Test fun liveTemperatureReadInCelsius() {
        val p = FakePrefs().apply { edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.TEMPERATURE_TEXT, "-3.50").apply() }
        assertEquals(-3.5f, src(p).snapshot().tempC!!, 0.001f)
    }
    @Test fun manualModeIgnoresStaleLiveTemp() {
        val p = FakePrefs().apply { edit().putBoolean(Keys.LIVE_WEATHER, false).putString(Keys.TEMPERATURE_TEXT, "20.0").apply() }
        assertNull(src(p).snapshot().tempC)
    }
    @Test fun garbageTemperatureIsNull() {
        for (g in listOf("", "  ", "--", "NaN", "Infinity", "abc", "°")) assertNull(g, WeatherMath.parseTemp(g))
        assertNull(WeatherMath.parseTemp(null))
        assertEquals(12f, WeatherMath.parseTemp("12°")!!, 0f)
        assertEquals(12.5f, WeatherMath.parseTemp("12,5")!!, 0f)
        assertEquals(12.5f, WeatherMath.parseTemp(" 12.5 ")!!, 0f)
        val p = FakePrefs().apply { edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.TEMPERATURE_TEXT, "NaN").apply() }
        assertNull(src(p).snapshot().tempC)
    }
    @Test fun changeListenerUpdatesSnapshot() {
        val p = FakePrefs().apply { edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.TEMPERATURE_TEXT, "5.0").apply() }
        val w = src(p)
        assertEquals(5f, w.snapshot().tempC!!, 0f)
        p.edit().putString(Keys.TEMPERATURE_TEXT, "-8.0").apply()
        assertEquals(-8f, w.snapshot().tempC!!, 0f)
        w.close()
        assertEquals(0, p.listenerCount)
        p.edit().putString(Keys.TEMPERATURE_TEXT, "1.0").apply()
        assertEquals(-8f, w.snapshot().tempC!!, 0f)
    }
    @Test fun rainAndSnowFromCode() {
        val rain = FakePrefs().apply { edit().putInt(Keys.WEATHER_CODE, 1183).apply() }
        assertTrue(src(rain).snapshot().raining)
        val snow = FakePrefs().apply { edit().putInt(Keys.WEATHER_CODE, 1213).putBoolean(Keys.IS_SNOWING, true).apply() }
        val s = src(snow).snapshot(); assertTrue(s.snowing); assertFalse(s.raining)
        val clear = FakePrefs().apply { edit().putInt(Keys.WEATHER_CODE, 1000).putBoolean(Keys.IS_SNOWING, false).apply() }
        val c = src(clear).snapshot(); assertFalse(c.snowing); assertFalse(c.raining)
    }
    @Test fun fogFromCodeAndVisibility() {
        assertEquals(1f, src(FakePrefs().apply { edit().putInt(Keys.WEATHER_CODE, 1135).apply() }).snapshot().fog, 0f)
        assertEquals(0.4f, src(FakePrefs().apply { edit().putInt(Keys.VISIBILITY, 60).apply() }).snapshot().fog, 0.001f)
    }
    private fun liveWind(kph: String, deg: String) = src(FakePrefs().apply {
        edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.WIND_KPH, kph).putString(Keys.WIND_DEGREE, deg).apply()
    }).snapshot()

    @Test fun liveWindUsesAppEastWestComponent() {
        // App (anchors.md 5): signed east-west wind = kph * cos(rad(deg)); same sign convention as manual.
        val n = liveWind("20.0", "0.0"); assertEquals(20f, n.windKph, 0.01f); assertEquals(270f, n.windFromDeg, 0.01f)
        val s = liveWind("20.0", "180.0"); assertEquals(20f, s.windKph, 0.01f); assertEquals(90f, s.windFromDeg, 0.01f)
        val e = liveWind("20.0", "90.0"); assertEquals(0f, e.windKph, 0.01f)
        val w = liveWind("20.0", "270.0"); assertEquals(0f, w.windKph, 0.01f)
        val d = liveWind("20.0", "60.0"); assertEquals(10f, d.windKph, 0.01f); assertEquals(270f, d.windFromDeg, 0.01f)
    }
    @Test fun liveWindLeanMatchesManualSign() {
        val lean0 = SmokeModel.params(liveWind("20.0", "0.0"), 600, 60).lean
        val lean90 = SmokeModel.params(liveWind("20.0", "90.0"), 600, 60).lean
        val manualPos = SmokeModel.params(src(FakePrefs().apply { edit().putInt(Keys.WIND_MANUAL, 26).apply() }).snapshot(), 600, 60).lean
        assertTrue("lean0=$lean0", lean0 > 0.5f)
        assertEquals(0f, lean90, 0.01f)
        assertEquals(Math.signum(manualPos), Math.signum(lean0), 0f)
    }
    @Test fun windLiveAndManual() {
        val man = FakePrefs().apply { edit().putInt(Keys.WIND_MANUAL, -65).putString(Keys.WIND_KPH, "99").apply() }
        val m = src(man).snapshot(); assertEquals(50f, m.windKph, 0.01f)
        assertEquals(90f, m.windFromDeg, 0.01f)
    }
    @Test fun precipLiveAndManual() {
        val live = FakePrefs().apply { edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.PRECIP_MM, "2.5").apply() }
        assertEquals(2.5f, src(live).snapshot().precipMm, 0.001f)
        val man = FakePrefs().apply { edit().putInt(Keys.PRECIP_MANUAL, 10).apply() }
        assertEquals(5f, src(man).snapshot().precipMm, 0.001f)
    }
    @Test fun systemTimeDrivesDaylight() {
        val p = FakePrefs().apply { edit().putFloat(Keys.SYSTEM_TIME, 2f).apply() }
        assertEquals(0f, src(p).snapshot().daylight, 0.001f)
    }
    @Test fun minuteOfDayFollowsEffectiveTime() {
        assertEquals(12 * 60, src(FakePrefs()).snapshot().minuteOfDay)
        val sys = FakePrefs().apply { edit().putFloat(Keys.SYSTEM_TIME, 7.5f).apply() }
        assertEquals(7 * 60 + 30, src(sys).snapshot().minuteOfDay)
        val manual = FakePrefs().apply { edit().putBoolean(Keys.LIVE_COLORS, false).putInt(Keys.MANUAL_COLOR, 18 * 60 + 15).apply() }
        val snap = src(manual).snapshot()
        assertEquals(18 * 60 + 15, snap.minuteOfDay)
        assertEquals(WeatherMath.daylight(18.25f, 6f, 18f), snap.daylight, 1e-4f)
    }
    @Test fun seasonMath() {
        assertEquals(Season.WINTER, WeatherMath.seasonFromFraction(0.1f))
        assertEquals(Season.SPRING, WeatherMath.seasonFromFraction(0.3f))
        assertEquals(Season.SUMMER, WeatherMath.seasonFromFraction(0.6f))
        assertEquals(Season.AUTUMN, WeatherMath.seasonFromFraction(0.8f))
        assertEquals(Season.WINTER, WeatherMath.seasonFromFraction(0.99f))
    }
    @Test fun daylightMath() {
        assertEquals(0f, WeatherMath.daylight(3f, 6f, 18f), 0f)
        assertEquals(0.5f, WeatherMath.daylight(6f, 6f, 18f), 0.01f)
        assertEquals(1f, WeatherMath.daylight(12f, 6f, 18f), 0f)
        assertEquals(1f, WeatherMath.twilight(6f, 6f, 18f), 0.01f)
        assertEquals(0f, WeatherMath.twilight(12f, 6f, 18f), 0f)
        assertEquals(1f, WeatherMath.daylight(12f, 18f, 6f), 0f) // nonsense times use defaults
    }
    @Test fun settingsDefaults() {
        val s = Settings({ FakePrefs() })
        assertTrue(s.enabled); assertEquals(100, s.intensity); assertFalse(s.batterySaver)
        val none = Settings({ null })
        assertTrue(none.enabled); assertEquals(100, none.intensity)
    }
    @Test fun settingsReadLive() {
        val p = FakePrefs(); val s = Settings({ p })
        p.edit().putBoolean(Keys.ENABLED, false).putInt(Keys.INTENSITY, 150).apply()
        assertFalse(s.enabled); assertEquals(100, s.intensity)
        p.edit().putBoolean(Keys.ENABLED, true).putInt(Keys.INTENSITY, 25).apply()
        assertTrue(s.enabled); assertEquals(25, s.intensity)
    }
    @Test fun batterySaverRules() {
        val p = FakePrefs(); var ps = false; var pct = 100
        val s = Settings({ p }, { ps }, { pct })
        assertFalse(s.batterySaver)
        p.edit().putBoolean(Keys.BATTERY_SAVER, true).apply(); assertTrue(s.batterySaver)
        p.edit().putBoolean(Keys.BATTERY_SAVER, false).apply()
        ps = true; assertFalse(s.batterySaver)
        p.edit().putBoolean(Keys.PHONE_BATTERY_SAVER, true).apply(); assertTrue(s.batterySaver)
        ps = false; p.edit().putBoolean(Keys.AUTO_BATTERY_SAVER, true).apply()
        pct = 10; assertTrue(s.batterySaver); pct = 50; assertFalse(s.batterySaver)
    }

    @Test fun retiredFlagMakesTheListenerUnregisterItself() {
        val p = FakePrefs()
        val retired = java.util.concurrent.atomic.AtomicBoolean(false)
        WeatherSource(p, { july }, retired)
        assertEquals(1, p.listenerCount)
        p.edit().putInt(Keys.HEMISPHERE, 1).apply()
        assertEquals(1, p.listenerCount)
        retired.set(true)
        p.edit().putInt(Keys.HEMISPHERE, -1).apply()
        assertEquals(0, p.listenerCount)
    }
}
