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

    /** Light at one moment. [daylight] 0 night .. 1 day, [twilight] 0..1, [evening] true for sunset. */
    class Light(val daylight: Float, val twilight: Float, val evening: Boolean)

    /** Hours from [a] forward to [b] on a 24 h clock, 0..24. */
    private fun span(a: Float, b: Float): Float = (((b - a) % 24f) + 24f) % 24f

    /**
     * The app's own timing (u71.z, vb0.c0): the twilight colours rise from the window start to the
     * exact sunrise or sunset and fall to the window end, as a quarter sine each way. The windows are
     * the app's prefs ([morning], [evening]: start to end, hours). If any of the four is unset or more
     * than 12 h from its sunrise or sunset, the app resets all four to sunrise -1/+1.5 h and
     * sunset -1.5/+1 h, so this falls back for both windows together too.
     */
    fun light(
        hour: Float, sunrise: Float, sunset: Float,
        morning: Pair<Float, Float>? = null, evening: Pair<Float, Float>? = null,
    ): Light {
        val (sr, ss) = times(sunrise, sunset)
        fun ok(w: Pair<Float, Float>?, mid: Float) = w != null && w.first in 0f..24f && w.second in 0f..24f &&
            span(w.first, mid) in 0.01f..12f && span(mid, w.second) in 0.01f..12f
        val own = ok(morning, sr) && ok(evening, ss)
        val m = if (own) morning!! else (sr - 1f) to (sr + 1.5f)
        val e = if (own) evening!! else (ss - 1.5f) to (ss + 1f)
        fun arc(t: Float) = kotlin.math.sin(t.coerceIn(0f, 1f) * (Math.PI / 2).toFloat())
        fun rising(w: Pair<Float, Float>, mid: Float): Float? {
            val d = span(w.first, hour); val len = span(w.first, mid)
            return if (d <= len) arc(d / len) else null
        }
        fun falling(w: Pair<Float, Float>, mid: Float): Float? {
            val d = span(mid, hour); val len = span(mid, w.second)
            return if (d <= len) arc(1f - d / len) else null
        }
        rising(m, sr)?.let { return Light(it, it, false) }
        falling(m, sr)?.let { return Light(1f, it, false) }
        rising(e, ss)?.let { return Light(1f, it, true) }
        falling(e, ss)?.let { return Light(it, it, true) }
        return Light(if (span(sr, hour) < span(sr, ss)) 1f else 0f, 0f, false)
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
    /** True for app versions before 2.1.2, where the wind was one signed number: see [oldWind]. */
    private val signedWind: Boolean = false,
    /** Set by a newer module generation after a hot reload: the next callback here closes this source. */
    private val retired: java.util.concurrent.atomic.AtomicBoolean? = null,
    private val onRetired: () -> Unit = {},
) {
    private class Raw(
        val tempC: Float?, val hemisphere: Int,
        val raining: Boolean, val snowing: Boolean, val precipMm: Float, val fog: Float,
        val windKph: Float, val windFromDeg: Float,
        val sunrise: Float, val sunset: Float,
        val morning: Pair<Float, Float>, val evening: Pair<Float, Float>, val systemTime: Float?, val liveClock: Boolean, val manualMinutes: Int?,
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
        val light = WeatherMath.light(hour, r.sunrise, r.sunset, r.morning, r.evening)
        return WeatherSnapshot(
            tempC = r.tempC, season = season, windKph = r.windKph, windFromDeg = r.windFromDeg,
            raining = r.raining, snowing = r.snowing, precipMm = r.precipMm, fog = r.fog,
            daylight = light.daylight, twilight = light.twilight, evening = light.evening,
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

        val (windKph, windFrom) = if (signedWind) oldWind(live) else wind(live)
        return Raw(
            tempC = if (live) WeatherMath.parseTemp(str(Keys.TEMPERATURE_TEXT)) else null,
            hemisphere = int(Keys.HEMISPHERE, 1) ?: 1,
            raining = raining, snowing = snowing, precipMm = precipMm, fog = fog,
            windKph = windKph, windFromDeg = windFrom,
            sunrise = float(Keys.SUNRISE, 6f), sunset = float(Keys.SUNSET, 18f),
            morning = float(Keys.MORNING_START, -1f) to float(Keys.MORNING_END, -1f),
            evening = float(Keys.EVENING_START, -1f) to float(Keys.EVENING_END, -1f),
            systemTime = if (prefs.contains(Keys.SYSTEM_TIME)) float(Keys.SYSTEM_TIME, Float.NaN).takeIf { it.isFinite() } else null,
            liveClock = bool(Keys.LIVE_COLORS, true),
            manualMinutes = if (prefs.contains(Keys.MANUAL_COLOR)) int(Keys.MANUAL_COLOR, 0) else null,
        )
    }

    /**
     * Speed in km/h and the direction it comes from, as the app has it since 2.1.2 (ta1.E): a strength of
     * 0..1 (live: up to 50 km/h) and a direction in degrees whose sine moves clouds and rain across the
     * screen, positive to the right. That is where the wind blows TO, so it comes from the opposite side.
     */
    private fun wind(live: Boolean): Pair<Float, Float> {
        val manualTowards = (int(Keys.WIND_DIRECTION, 0) ?: 0).toFloat()
        val strength = if (live) (strFloat(Keys.WIND_KPH) ?: 0f) / 50f else windStrength()
        val towards = if (live) strFloat(Keys.WIND_DEGREE) ?: manualTowards else manualTowards
        return strength.coerceIn(0f, 1f) * 50f to (((towards + 180f) % 360f) + 360f) % 360f
    }

    /** The same for 1.2.7.6: one signed east-west number, live kph * cos(degrees), manual -66..66. */
    private fun oldWind(live: Boolean): Pair<Float, Float> {
        val eastWest = if (live) {
            (strFloat(Keys.WIND_KPH) ?: 0f).coerceAtLeast(0f) *
                Math.cos(Math.toRadians((strFloat(Keys.WIND_DEGREE) ?: 0f).toDouble())).toFloat()
        } else (int(Keys.WIND_MANUAL, 0) ?: 0).coerceIn(-66, 66) / 65f * 50f
        return abs(eastWest) to if (eastWest >= 0f) 270f else 90f
    }

    private fun windStrength(): Float =
        try { prefs.getFloat(Keys.WIND_MANUAL, 0.23f).takeIf { it.isFinite() } ?: 0f }
        catch (_: ClassCastException) { abs(int(Keys.WIND_MANUAL, 0) ?: 0) / 65f }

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
