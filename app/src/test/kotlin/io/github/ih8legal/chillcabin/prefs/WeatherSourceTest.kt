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

    private fun manualWind(strength: Float, deg: Int) = src(FakePrefs().apply {
        edit().putFloat(Keys.WIND_MANUAL, strength).putInt(Keys.WIND_DIRECTION, deg).apply()
    }).snapshot()
    private fun lean(w: io.github.ih8legal.chillcabin.model.WeatherSnapshot) = SmokeModel.params(w, 600, 60).lean

    @Test fun liveWindLeansWithTheAppsClouds() {
        // 2.1.2: clouds and rain move by sin(deg), to the right at 90 and to the left at 270.
        assertEquals(20f, liveWind("20.0", "90.0").windKph, 0.01f)
        assertTrue(lean(liveWind("20.0", "90.0")) > 0.5f)
        assertTrue(lean(liveWind("20.0", "270.0")) < -0.5f)
        assertEquals(0f, lean(liveWind("20.0", "0.0")), 0.01f)
        assertEquals(0f, lean(liveWind("20.0", "180.0")), 0.01f)
        assertEquals(lean(liveWind("20.0", "90.0")) / 2f, lean(liveWind("20.0", "30.0")), 0.01f)
        assertEquals(50f, liveWind("80.0", "90.0").windKph, 0.01f) // the app counts no more than 50 km/h
    }
    @Test fun manualWindHasStrengthAndDirection() {
        assertEquals(25f, manualWind(0.5f, 90).windKph, 0.01f)
        assertEquals(lean(liveWind("25.0", "90.0")), lean(manualWind(0.5f, 90)), 0.001f)
        assertEquals(-lean(manualWind(0.5f, 90)), lean(manualWind(0.5f, 270)), 0.001f)
        assertEquals(0f, lean(manualWind(1f, 0)), 0.01f)
        // live values are ignored in manual mode
        val m = src(FakePrefs().apply { edit().putFloat(Keys.WIND_MANUAL, 0f).putString(Keys.WIND_KPH, "99").apply() }).snapshot()
        assertEquals(0f, m.windKph, 0f)
    }
    @Test fun manualWindLeftByTheOldAppIsAWholeNumber() {
        // As in the app: |n| / 65, the direction comes from its own setting.
        val m = src(FakePrefs().apply { edit().putInt(Keys.WIND_MANUAL, -65).putInt(Keys.WIND_DIRECTION, 90).apply() }).snapshot()
        assertEquals(50f, m.windKph, 0.01f)
        assertTrue(lean(m) > 0.5f)
    }
    @Test fun liveWindWithoutADirectionUsesTheManualOne() {
        val m = src(FakePrefs().apply {
            edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.WIND_KPH, "30").putInt(Keys.WIND_DIRECTION, 270).apply()
        }).snapshot()
        assertTrue(lean(m) < -0.5f)
    }
    @Test fun theOldAppKeepsItsSignedWind() {
        // 1.2.7.6: one signed number, live kph * cos(deg), and no direction setting.
        fun old(p: FakePrefs) = WeatherSource(p, { july }, signedWind = true).snapshot()
        fun oldLive(kph: String, deg: String) = old(FakePrefs().apply {
            edit().putBoolean(Keys.LIVE_WEATHER, true).putString(Keys.WIND_KPH, kph).putString(Keys.WIND_DEGREE, deg).apply()
        })
        val left = old(FakePrefs().apply { edit().putInt(Keys.WIND_MANUAL, -65).putString(Keys.WIND_KPH, "99").apply() })
        assertEquals(50f, left.windKph, 0.01f); assertEquals(90f, left.windFromDeg, 0.01f)
        assertTrue(lean(left) < -0.5f)
        assertTrue(lean(old(FakePrefs().apply { edit().putInt(Keys.WIND_MANUAL, 65).apply() })) > 0.5f)
        assertTrue(lean(oldLive("20.0", "0.0")) > 0.5f)
        assertTrue(lean(oldLive("20.0", "180.0")) < -0.5f)
        assertEquals(0f, lean(oldLive("20.0", "90.0")), 0.01f)
        assertEquals(10f, oldLive("20.0", "60.0").windKph, 0.01f)
        assertEquals(0f, old(FakePrefs()).windKph, 0f)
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
        assertEquals(WeatherMath.light(18.25f, 6f, 18f).daylight, snap.daylight, 1e-4f)
    }
    @Test fun seasonMath() {
        assertEquals(Season.WINTER, WeatherMath.seasonFromFraction(0.1f))
        assertEquals(Season.SPRING, WeatherMath.seasonFromFraction(0.3f))
        assertEquals(Season.SUMMER, WeatherMath.seasonFromFraction(0.6f))
        assertEquals(Season.AUTUMN, WeatherMath.seasonFromFraction(0.8f))
        assertEquals(Season.WINTER, WeatherMath.seasonFromFraction(0.99f))
    }
    private fun light(h: Float) = WeatherMath.light(h, 6f, 18f)

    @Test fun lightFollowsTheAppsDefaultWindows() {
        assertEquals(0f, light(3f).daylight, 0f); assertEquals(0f, light(3f).twilight, 0f)
        assertEquals(1f, light(12f).daylight, 0f); assertEquals(0f, light(12f).twilight, 0f)
        assertEquals(1f, light(6f).twilight, 1e-3f); assertEquals(1f, light(18f).twilight, 1e-3f)
        assertEquals("half way to sunrise", 0.707f, light(5.5f).twilight, 1e-2f)
        assertEquals("sunrise colours last 1.5 h", 0.5f, light(7f).twilight, 1e-2f)
        assertEquals(1f, light(7f).daylight, 0f)
        assertEquals("sunset colours start 1.5 h early", 0.5f, light(17f).twilight, 1e-2f)
        assertEquals(0f, light(7.6f).twilight, 0f); assertEquals(0f, light(19.1f).daylight, 0f)
        assertFalse(light(6.5f).evening); assertTrue(light(17.5f).evening); assertTrue(light(18.5f).evening)
    }
    @Test fun lightHasNoJumps() {
        var h = 0f; var p = light(23.99f)
        while (h < 24f) {
            val l = light(h)
            assertEquals("daylight at $h", p.daylight, l.daylight, 0.03f)
            assertEquals("twilight at $h", p.twilight, l.twilight, 0.03f)
            p = l; h += 0.01f
        }
    }
    @Test fun lightUsesTheAppsOwnWindows() {
        val l = WeatherMath.light(5f, 7f, 17f, 4f to 9f, 15f to 19f)
        assertEquals(0.5f, l.twilight, 1e-2f)
        // unset (-1) or nonsense windows and times fall back to the defaults
        assertEquals(light(7f).twilight, WeatherMath.light(7f, 6f, 18f, -1f to -1f, -1f to -1f).twilight, 1e-4f)
        assertEquals(1f, WeatherMath.light(12f, 18f, 6f).daylight, 0f)
    }
    @Test fun snapshotReadsTheWindowsFromPrefs() {
        val p = FakePrefs().apply {
            edit().putFloat(Keys.SUNRISE, 7f).putFloat(Keys.SUNSET, 17f).putFloat(Keys.SYSTEM_TIME, 16f)
                .putFloat(Keys.MORNING_START, 5f).putFloat(Keys.MORNING_END, 9f)
                .putFloat(Keys.EVENING_START, 14f).putFloat(Keys.EVENING_END, 18f).apply()
        }
        val s = src(p).snapshot()
        assertEquals(0.866f, s.twilight, 1e-2f); assertEquals(1f, s.daylight, 0f); assertTrue(s.evening)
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
        WeatherSource(p, { july }, retired = retired)
        assertEquals(1, p.listenerCount)
        p.edit().putInt(Keys.HEMISPHERE, 1).apply()
        assertEquals(1, p.listenerCount)
        retired.set(true)
        p.edit().putInt(Keys.HEMISPHERE, -1).apply()
        assertEquals(0, p.listenerCount)
    }
}
