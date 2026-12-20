package io.github.ih8legal.chillcabin.prefs

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.model.Season
import io.github.ih8legal.chillcabin.model.WeatherSnapshot
import java.time.LocalDateTime
import kotlin.math.abs

/** Pure helpers, unit-tested without Android. */
object WeatherMath {
    /** Defensive parse of the app's `temperatureKeyText`; null for anything unusable. */
    fun parseTemp(s: String?): Float? {
        if (s == null) return null
        var t = s.trim().replace(',', '.')
        t = t.removeSuffix("C").removeSuffix("c").removeSuffix("°").trim()
        val v = t.toFloatOrNull() ?: return null
        return if (v.isFinite()) v else null
    }

    /** App mapping of f in 0..1 (anchors.md section 5). */
    fun seasonFromFraction(f: Float): Season = when {
        f < 0.216f -> Season.WINTER
        f < 0.47f -> Season.SPRING
        f < 0.724f -> Season.SUMMER
        f < 0.97f -> Season.AUTUMN
        else -> Season.WINTER
    }

    fun seasonFromDate(dayOfYear: Int, leap: Boolean, hemisphere: Int): Season {
        var f = (dayOfYear - 1) / (if (leap) 366f else 365f)
        if (hemisphere == -1) f = (f + 0.5f) % 1f
        return seasonFromFraction(f)
    }

    private fun times(sunrise: Float, sunset: Float): Pair<Float, Float> =
        if (sunrise.isFinite() && sunset.isFinite() && sunrise in 0f..24f && sunset in 0f..24f && sunrise < sunset)
            sunrise to sunset else 6f to 18f

    /** 0 at night, 1 by day, ramping over one hour centred on sunrise and sunset. */
    fun daylight(hour: Float, sunrise: Float, sunset: Float): Float {
        val (sr, ss) = times(sunrise, sunset)
        val rise = (hour - (sr - 0.5f)).coerceIn(0f, 1f)
        val set = ((ss + 0.5f) - hour).coerceIn(0f, 1f)
        return minOf(rise, set)
    }

    /** 1 at sunrise or sunset, falling to 0 an hour away. */
    fun twilight(hour: Float, sunrise: Float, sunset: Float): Float {
        val (sr, ss) = times(sunrise, sunset)
        return (1f - minOf(abs(hour - sr), abs(hour - ss))).coerceIn(0f, 1f)
    }
}

/**
 * Caches a [WeatherSnapshot] from the app's prefs. Raw values refresh from a change listener
 * (held in a field because SharedPreferences keeps listeners weakly); the time-of-day parts are
 * recomputed on each call from cached numbers, so there are no per-frame disk reads.
 */
class WeatherSource(
    private val prefs: SharedPreferences,
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
    /** Set by a newer module generation after a hot reload: the next callback here closes this source. */
    private val retired: java.util.concurrent.atomic.AtomicBoolean? = null,
    private val onRetired: () -> Unit = {},
) {
    private class Raw(
        val tempC: Float?, val hemisphere: Int,
        val raining: Boolean, val snowing: Boolean, val precipMm: Float, val fog: Float,
        val windKph: Float, val windFromDeg: Float,
        val sunrise: Float, val sunset: Float, val systemTime: Float?, val liveClock: Boolean, val manualMinutes: Int?,
    )

    @Volatile private var raw: Raw = read()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (retired?.get() == true) { onRetired(); close() } else raw = read()
    }

    init { prefs.registerOnSharedPreferenceChangeListener(listener) }

    fun close() { prefs.unregisterOnSharedPreferenceChangeListener(listener) }

    fun snapshot(): WeatherSnapshot {
        val r = raw
        val n = now()
        val hour = when {
            r.systemTime != null -> r.systemTime
            !r.liveClock && r.manualMinutes != null -> r.manualMinutes / 60f
            else -> n.hour + n.minute / 60f
        }
        // Date + hemisphere, as the app does with autoSeason. current_season is never written by
        // 1.2.7.6 (only read), so a value left by an older version would pin the season.
        val season = WeatherMath.seasonFromDate(n.dayOfYear, n.toLocalDate().isLeapYear, r.hemisphere)
        return WeatherSnapshot(
            tempC = r.tempC, season = season, windKph = r.windKph, windFromDeg = r.windFromDeg,
            raining = r.raining, snowing = r.snowing, precipMm = r.precipMm, fog = r.fog,
            daylight = WeatherMath.daylight(hour, r.sunrise, r.sunset),
            twilight = WeatherMath.twilight(hour, r.sunrise, r.sunset),
            minuteOfDay = Math.floorMod(Math.round(hour * 60f), 1440),
        )
    }

    private fun read(): Raw {
        val live = bool(Keys.LIVE_WEATHER, false)
        val code = int(Keys.WEATHER_CODE, 1003) ?: 1003
        var snowing = code in SNOW
        var raining = code in RAIN
        val precip = if (live) strFloat(Keys.PRECIP_MM) ?: 0f
        else (int(Keys.PRECIP_MANUAL, 0) ?: 0).coerceIn(0, 30) * 0.5f
        val precipMm = precip.coerceAtLeast(0f)
        if (!snowing && !raining && precipMm > 0.05f) {
            snowing = bool(Keys.IS_SNOWING, false); raining = !snowing
        }
        val vis = (int(Keys.VISIBILITY, 100) ?: 100).coerceIn(0, 100)
        val fog = if (code in FOG) 1f else (100 - vis) / 100f

        // Both modes reduce to the app's signed east-west wind (anchors.md 5) and share one sign
        // convention: positive -> from 270, negative -> from 90. Which way positive leans on screen
        // is still to be confirmed on a device (the "wind raw" debug line).
        val windKph: Float; val windFrom: Float
        if (live) {
            val kph = (strFloat(Keys.WIND_KPH) ?: 0f).coerceAtLeast(0f)
            val deg = strFloat(Keys.WIND_DEGREE) ?: 0f
            val en = kph * Math.cos(Math.toRadians(deg.toDouble())).toFloat()
            windKph = abs(en)
            windFrom = if (en >= 0f) 270f else 90f
        } else {
            val w = (int(Keys.WIND_MANUAL, 0) ?: 0).coerceIn(-66, 66)
            windKph = abs(w) / 65f * 50f
            windFrom = if (w >= 0) 270f else 90f
        }
        return Raw(
            tempC = if (live) WeatherMath.parseTemp(str(Keys.TEMPERATURE_TEXT)) else null,
            hemisphere = int(Keys.HEMISPHERE, 1) ?: 1,
            raining = raining, snowing = snowing, precipMm = precipMm, fog = fog,
            windKph = windKph, windFromDeg = windFrom,
            sunrise = float(Keys.SUNRISE, 6f), sunset = float(Keys.SUNSET, 18f),
            systemTime = if (prefs.contains(Keys.SYSTEM_TIME)) float(Keys.SYSTEM_TIME, Float.NaN).takeIf { it.isFinite() } else null,
            liveClock = bool(Keys.LIVE_COLORS, true),
            manualMinutes = if (prefs.contains(Keys.MANUAL_COLOR)) int(Keys.MANUAL_COLOR, 0) else null,
        )
    }

    private fun bool(k: String, d: Boolean) = try { prefs.getBoolean(k, d) } catch (_: ClassCastException) { d }
    private fun int(k: String, d: Int): Int? = try { prefs.getInt(k, d) } catch (_: ClassCastException) { null }
    private fun str(k: String): String? = try { prefs.getString(k, null) } catch (_: ClassCastException) { null }
    private fun float(k: String, d: Float): Float =
        try { prefs.getFloat(k, d).takeIf { it.isFinite() } ?: d } catch (_: ClassCastException) { d }
    private fun strFloat(k: String): Float? = str(k)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }

    private companion object {
        val SNOW = setOf(1066, 1114, 1117, 1210, 1213, 1216, 1219, 1222, 1225, 1255, 1258, 1279, 1282)
        val RAIN = setOf(1063, 1072, 1150, 1153, 1168, 1171, 1180, 1183, 1186, 1189, 1192, 1195, 1198, 1201, 1240, 1243, 1246, 1273, 1276)
        val FOG = setOf(1030, 1135, 1147)
    }
}
