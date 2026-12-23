package io.github.ih8legal.chillcabin.model

enum class Season { WINTER, SPRING, SUMMER, AUTUMN }

data class WeatherSnapshot(
    val tempC: Float?, val season: Season, val windKph: Float, val windFromDeg: Float,
    val raining: Boolean, val snowing: Boolean, val precipMm: Float,
    val fog: Float, val daylight: Float, val twilight: Float,
    /** Effective minute of day (the app's manual time when set), the same time daylight/twilight use. */
    val minuteOfDay: Int = 12 * 60,
    /** Which twilight [twilight] is: true = sunset, false = sunrise. */
    val evening: Boolean = false,
)

/**
 * [snow] 0..1 widens the column (Uniforms.SNOW_WIDEN) and makes it denser and steadier in the
 * shader; [fogColour] is the fog/sky colour near the plume top that the top blends into in fog.
 */
class SmokeParams(
    val amount: Float, val height: Float, val thickness: Float, val lean: Float,
    val turbulence: Float, val fogBlend: Float, val tint: FloatArray,
    val snow: Float = 0f, val fogColour: FloatArray = SmokeModel.fogColour(1f, 0f),
) {
    override fun equals(other: Any?): Boolean = other is SmokeParams &&
        amount == other.amount && height == other.height && thickness == other.thickness &&
        lean == other.lean && turbulence == other.turbulence && fogBlend == other.fogBlend &&
        tint.contentEquals(other.tint) && snow == other.snow && fogColour.contentEquals(other.fogColour)

    override fun hashCode(): Int {
        var h = amount.hashCode()
        h = 31 * h + height.hashCode(); h = 31 * h + thickness.hashCode()
        h = 31 * h + lean.hashCode(); h = 31 * h + turbulence.hashCode()
        h = 31 * h + fogBlend.hashCode(); h = 31 * h + tint.contentHashCode()
        h = 31 * h + snow.hashCode(); return 31 * h + fogColour.contentHashCode()
    }
}

object SmokeModel {
    private val MEALS = intArrayOf(7 * 60, 12 * 60, 18 * 60) // window starts, each 60 min long

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun clamp01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x

    /** Cool band: 0.55 plus up to +0.25 morning (full 06:00-08:30, 05:00-10:00 edges) and evening (full 18:00-19:30, 17:00-21:00 edges). */
    private fun cool(m: Int): Float {
        val morning = when {
            m < 5 * 60 || m >= 10 * 60 -> 0f
            m < 6 * 60 -> (m - 5 * 60) / 60f
            m <= 8 * 60 + 30 -> 1f
            else -> (10 * 60 - m) / 90f
        }
        val evening = when {
            m < 17 * 60 || m >= 21 * 60 -> 0f
            m < 18 * 60 -> (m - 17 * 60) / 60f
            m <= 19 * 60 + 30 -> 1f
            else -> (21 * 60 - m) / 90f
        }
        return 0.55f + 0.25f * maxOf(morning, evening)
    }

    /** Warm band: only light 0.3 wisps in the meal windows, with a 5-minute fade at each edge. */
    private fun warm(m: Int): Float {
        for (s in MEALS) {
            if (m in s..(s + 60)) return 0.3f * clamp01(minOf(m - s, s + 60 - m) / 5f)
        }
        return 0f
    }

    fun baseAmount(tempC: Float?, season: Season, minuteOfDay: Int): Float {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        // no temperature: use a representative one for the season
        val t = tempC ?: when (season) {
            Season.WINTER -> 0f; Season.SPRING, Season.AUTUMN -> 10f; Season.SUMMER -> 25f
        }
        val c = cool(m)
        return when {
            t <= 5f -> 1f
            t < 8f -> lerp(1f, c, (t - 5f) / 3f)
            t < 15f -> c
            t < 18f -> lerp(c, warm(m), (t - 15f) / 3f)
            else -> warm(m)
        }
    }

    /**
     * Smoke colour (tools/preview/plume_preview.py smoke_colour). Day: a cool mid grey, darker than the
     * bright fog/sky so it reads as density, not light (v8's 0.85 white vanished into the snow haze).
     * Twilight: the scene's own pink taken down about a quarter, so it reads as smoke and not soot;
     * deeper at sunset, paler at sunrise. Night: moonlit blue-grey.
     */
    private val DAY = floatArrayOf(0.60f, 0.61f, 0.64f)
    private val SUNSET = floatArrayOf(0.76f, 0.61f, 0.585f)
    private val SUNRISE = floatArrayOf(0.81f, 0.73f, 0.75f)
    private val NIGHT = floatArrayOf(0.25f, 0.34f, 0.48f)

    /**
     * Weight of the twilight smoke colour. On the day side it runs ahead of [twilight]: the hills are
     * already peach while the day grey still dominates the plume, and that grey reads as blue against
     * them. On the night side it stays with the scene, or pale smoke would glow against dark hills.
     */
    internal fun duskWeight(daylight: Float, twilight: Float): Float {
        val tw = clamp01(twilight)
        return lerp(tw, 1f - (1f - tw) * (1f - tw) * (1f - tw), clamp01(daylight))
    }

    /** Fog/sky near the plume top: warm day haze (device screenshot), moonlit sky, dusk. */
    private val FOG_DAY = floatArrayOf(0.75f, 0.68f, 0.65f)
    private val FOG_SUNSET = floatArrayOf(0.86f, 0.70f, 0.68f)
    private val FOG_SUNRISE = floatArrayOf(0.92f, 0.84f, 0.84f)
    private val FOG_NIGHT = floatArrayOf(0.15f, 0.22f, 0.29f)

    /** Colour the plume top blends into in fog (uFog), by light. Follows [twilight] itself, as the scene does (no [duskWeight]). */
    fun fogColour(daylight: Float, twilight: Float, evening: Boolean = false): FloatArray {
        val d = clamp01(daylight); val tw = clamp01(twilight)
        val dusk = if (evening) FOG_SUNSET else FOG_SUNRISE
        return FloatArray(3) { lerp(lerp(FOG_NIGHT[it], FOG_DAY[it], d), dusk[it], tw) }
    }

    /**
     * Amount factor by light, lerped by daylight. Device v7 (night 0.22, day 1.0) was too faint at
     * night even at full intensity and day 1.0 would draw a solid white pillar; v8 roughly doubles
     * the night look (this plus the paler tint, measured in tools/preview) and tames the day.
     */
    const val NIGHT_FACTOR = 0.30f
    const val DAY_FACTOR = 0.45f

    fun params(w: WeatherSnapshot, minuteOfDay: Int, intensity: Int): SmokeParams {
        val base = baseAmount(w.tempC, w.season, minuteOfDay)
        val level = base * (intensity.coerceIn(0, 100) / 100f)
        var amount = level * lerp(NIGHT_FACTOR, DAY_FACTOR, clamp01(w.daylight))
        var thickness = 1f
        var heightMul = 1f
        if (w.raining) { amount *= 0.75f; heightMul *= 0.7f; thickness *= 0.8f } // rain thins and flattens
        val snow = if (w.snowing) 1f else 0f // snow air: wider, denser, steadier (Uniforms.SNOW_WIDEN, shader)
        // lean magnitude: 1 - exp(-kph/16): ~0.54 at 16, 0.92 at 40; sign from the direction the wind blows TO
        val kph = maxOf(0f, w.windKph)
        val mag = 1f - Math.exp(-kph / 16.0).toFloat()
        val lean = mag * (-Math.sin(Math.toRadians(w.windFromDeg.toDouble())).toFloat())
        // height follows the stove (base x intensity), not the night dimming: rises to ~a third of the sky
        val height = 0.33f * (0.8f + 0.2f * clamp01(level)) * heightMul * (1f - 0.25f * mag)
        var turbulence = 0.2f + 0.6f * clamp01(kph / 40f) // calm = gentle curl, gale = ragged
        if (w.snowing) turbulence *= 0.5f // snow is steadier
        val d = clamp01(w.daylight); val tw = clamp01(w.twilight)
        val dusk = if (w.evening) SUNSET else SUNRISE
        val dw = duskWeight(d, tw)
        val tint = FloatArray(3) { lerp(lerp(NIGHT[it], DAY[it], d), dusk[it], dw) }
        return SmokeParams(clamp01(amount), minOf(0.33f, height), thickness, lean.coerceIn(-1f, 1f),
            turbulence, clamp01(w.fog), tint, snow, fogColour(w.daylight, w.twilight, w.evening))
    }
}

/** Exponential approach; tau = 0.95*seconds so it is within 5% of target after 3*seconds and never overshoots. */
class Smoother(val seconds: Float) {
    private var cur: SmokeParams? = null

    /**
     * [snap] jumps straight to [target]: used when the user changes intensity while the clock is
     * frozen (battery saver, dt = 0), so the change still shows (intensity 0 hides the smoke).
     */
    fun step(target: SmokeParams, dtSec: Float, snap: Boolean = false): SmokeParams {
        val c = cur
        if (c == null || seconds <= 0f || snap) { cur = target; return target }
        if (dtSec <= 0f) return c
        // Settled: hand back the target itself, so the steady state (most frames) allocates nothing.
        if (c === target || close(c, target)) { cur = target; return target }
        val a = (1.0 - Math.exp(-dtSec / (0.95 * seconds.toDouble()))).toFloat()
        fun l(x: Float, y: Float) = x + (y - x) * a
        val n = SmokeParams(l(c.amount, target.amount), l(c.height, target.height),
            l(c.thickness, target.thickness), l(c.lean, target.lean),
            l(c.turbulence, target.turbulence), l(c.fogBlend, target.fogBlend),
            FloatArray(3) { l(c.tint[it], target.tint[it]) },
            l(c.snow, target.snow), FloatArray(3) { l(c.fogColour[it], target.fogColour[it]) })
        cur = n
        return n
    }

    private fun close(a: SmokeParams, b: SmokeParams): Boolean {
        fun n(x: Float, y: Float) = Math.abs(x - y) <= EPS
        return n(a.amount, b.amount) && n(a.height, b.height) && n(a.thickness, b.thickness) &&
            n(a.lean, b.lean) && n(a.turbulence, b.turbulence) && n(a.fogBlend, b.fogBlend) &&
            n(a.tint[0], b.tint[0]) && n(a.tint[1], b.tint[1]) && n(a.tint[2], b.tint[2]) &&
            n(a.snow, b.snow) && n(a.fogColour[0], b.fogColour[0]) && n(a.fogColour[1], b.fogColour[1]) &&
            n(a.fogColour[2], b.fogColour[2])
    }

    private companion object { const val EPS = 1e-4f }
}
