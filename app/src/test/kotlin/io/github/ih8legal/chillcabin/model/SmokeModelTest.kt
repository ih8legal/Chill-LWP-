package io.github.ih8legal.chillcabin.model

import io.github.ih8legal.chillcabin.model.Season.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SmokeModelTest {
    private fun snap(
        temp: Float? = 0f, season: Season = WINTER, wind: Float = 0f, from: Float = 0f,
        rain: Boolean = false, snow: Boolean = false, fog: Float = 0f,
        day: Float = 1f, twi: Float = 0f,
    ) = WeatherSnapshot(temp, season, wind, from, rain, snow, if (rain || snow) 1f else 0f, fog, day, twi)

    private fun p(w: WeatherSnapshot, m: Int = 600, i: Int = 100) = SmokeModel.params(w, m, i)

    @Test fun coldIsThickAllDay() { for (m in listOf(180, 720, 1320)) assertEquals(1f, SmokeModel.baseAmount(0f, WINTER, m), 0.01f) }
    @Test fun coolIsMedium() = assertEquals(0.55f, SmokeModel.baseAmount(10f, AUTUMN, 14 * 60), 0.05f)
    @Test fun coolMorningHeavier() = assertTrue(SmokeModel.baseAmount(10f, AUTUMN, 7 * 60) > SmokeModel.baseAmount(10f, AUTUMN, 14 * 60))
    @Test fun warmOutsideMealsIsZero() { for (m in listOf(3 * 60, 10 * 60, 15 * 60, 22 * 60)) assertEquals(0f, SmokeModel.baseAmount(25f, SUMMER, m), 0f) }
    @Test fun warmMealWispsLight() { for (m in listOf(7 * 60 + 30, 12 * 60 + 30, 18 * 60 + 30)) assertEquals(0.3f, SmokeModel.baseAmount(25f, SUMMER, m), 0.05f) }
    @Test fun mealWispFades() {
        assertTrue(SmokeModel.baseAmount(25f, SUMMER, 7 * 60 + 2) in 0.01f..0.29f)
        assertTrue(SmokeModel.baseAmount(25f, SUMMER, 7 * 60 + 58) in 0.01f..0.29f)
    }
    @Test fun continuousAcrossBands() {
        var prev = SmokeModel.baseAmount(-10f, WINTER, 600); var t = -10f
        while (t < 30f) { t += 0.1f; val a = SmokeModel.baseAmount(t, WINTER, 600); assertTrue("at $t", abs(a - prev) < 0.05f); prev = a }
    }
    @Test fun noTempFallsBackToSeason() {
        assertTrue(SmokeModel.baseAmount(null, WINTER, 600) > 0.8f)
        assertEquals(0f, SmokeModel.baseAmount(null, SUMMER, 600), 0f)
        assertTrue(SmokeModel.baseAmount(null, SUMMER, 7 * 60 + 30) > 0.2f)
        assertTrue(SmokeModel.baseAmount(null, SPRING, 14 * 60) > 0.4f)
    }
    @Test fun rainThinsAndLowers() {
        val dry = p(snap()); val wet = p(snap(rain = true))
        assertTrue(wet.amount < dry.amount); assertTrue(wet.height < dry.height)
    }
    @Test fun snowFlagsSnow() {
        assertEquals(1f, p(snap(snow = true)).snow, 0f)
        assertEquals(0f, p(snap()).snow, 0f)
    }
    @Test fun fogColourByLight() {
        val day = p(snap(day = 1f)).fogColour; val night = p(snap(day = 0f)).fogColour
        assertEquals(0.75f, day[0], 0.01f); assertEquals(0.68f, day[1], 0.01f); assertEquals(0.65f, day[2], 0.01f)
        assertTrue(night.sum() < 1f); assertTrue(night[2] > night[0]) // moonlit sky: dark, cool
        val dusk = p(snap(day = 0.5f, twi = 1f)).fogColour
        assertTrue(dusk[0] > dusk[2]) // warm
    }
    @Test fun daySmokeDarkerThanDayFog() {
        val q = p(snap(day = 1f))
        for (i in 0..2) assertTrue(q.tint[i] < q.fogColour[i])
    }
    @Test fun smootherCarriesSnowAndFogColour() {
        val s = Smoother(1f); val a = p(snap()); val b = p(snap(snow = true, day = 0f))
        s.step(a, 1f)
        val mid = s.step(b, 0.5f)
        assertTrue(mid.snow > 0f && mid.snow < 1f)
        assertTrue(mid.fogColour[0] < a.fogColour[0] && mid.fogColour[0] > b.fogColour[0])
    }
    @Test fun windLeansMonotonic() {
        val l = listOf(0f, 10f, 25f, 40f).map { abs(p(snap(wind = it, from = 270f)).lean) }
        for (i in 1 until l.size) assertTrue(l[i] > l[i - 1])
        assertTrue(l.last() >= 0.85f)
        assertTrue(abs(p(snap(wind = 80f, from = 270f)).lean) <= 1f)
    }
    @Test fun windDirectionSetsSign() {
        assertTrue(p(snap(wind = 20f, from = 270f)).lean > 0f)
        assertTrue(p(snap(wind = 20f, from = 90f)).lean < 0f)
    }
    @Test fun fogBlendTracksFog() {
        assertEquals(0f, p(snap(fog = 0f)).fogBlend, 0.001f)
        assertEquals(0.6f, p(snap(fog = 0.6f)).fogBlend, 0.001f)
        assertEquals(1f, p(snap(fog = 2f)).fogBlend, 0.001f)
    }
    @Test fun nightTintDarker() = assertTrue(p(snap(day = 0f)).tint.sum() < p(snap(day = 1f)).tint.sum())
    @Test fun intensityScalesAmount() {
        val w = snap(); val base = SmokeModel.baseAmount(0f, WINTER, 600)
        assertEquals(0f, p(w, 600, 0).amount, 0f)
        assertEquals(SmokeModel.DAY_FACTOR * base, p(w, 600, 100).amount, 0.001f)
        assertEquals(0.6f * SmokeModel.DAY_FACTOR * base, p(w, 600, 60).amount, 0.001f)
    }
    @Test fun coolEveningHeavier() = assertTrue(SmokeModel.baseAmount(10f, AUTUMN, 19 * 60 + 30) > SmokeModel.baseAmount(10f, AUTUMN, 14 * 60))
    @Test fun minuteWraps() = assertEquals(SmokeModel.baseAmount(10f, AUTUMN, 7 * 60), SmokeModel.baseAmount(10f, AUTUMN, -1440 + 7 * 60), 0f)
    @Test fun snowSteadier() = assertTrue(p(snap(wind = 20f, snow = true)).turbulence < p(snap(wind = 20f)).turbulence)
    @Test fun nightFainter() {
        val n = p(snap(day = 0f)).amount; val d = p(snap(day = 1f)).amount
        assertTrue(n > 0f && n < d)
    }
    @Test fun nightIsAFaintWisp() {
        // Device v7 (night 0.22 x intensity) was too faint even at full intensity: v8 raises the
        // night amount ~1.4x (and the moonlit tint), together ~2x the look; the day is tamed to 0.45.
        val n = p(snap(day = 0f), 600, 100).amount
        assertEquals(0.30f, n, 0.005f)
        assertEquals(0.6f * 0.30f, p(snap(day = 0f), 600, 60).amount, 0.005f)
        assertEquals(0.45f, p(snap(day = 1f), 600, 100).amount, 0.005f)
    }
    @Test fun twilightSmokeIsWarmNotSlate() {
        for (evening in listOf(true, false)) {
            val t = SmokeModel.params(snap(day = 1f, twi = 1f).copy(evening = evening), 600, 100).tint
            assertTrue("warm, evening=$evening", t[0] > t[2] + 0.04f)
            assertTrue("lighter than the day grey's red", t[0] > 0.68f)
        }
    }
    @Test fun smokeWarmsEarlyInTheSunset() {
        // Device: 0.35 into the sunset the hills are peach (red well above blue) and the plume read as blue.
        val t = SmokeModel.params(snap(day = 1f, twi = 0.35f).copy(evening = true), 600, 100).tint
        assertTrue("red ${t[0]} blue ${t[2]}", t[0] > t[2] + 0.08f)
        assertEquals("day and night ends unchanged", 0f, SmokeModel.duskWeight(1f, 0f), 0f)
        assertEquals(1f, SmokeModel.duskWeight(1f, 1f), 1e-6f)
        assertEquals("no glow on the night side", 0.1f, SmokeModel.duskWeight(0.1f, 0.1f), 0.03f)
    }
    @Test fun nightTintIsMoonlitNotBlack() {
        val t = p(snap(day = 0f)).tint
        assertTrue(t.all { it >= 0.24f })
        assertTrue("clearly blue, or it reads yellow against the aurora sky", t[2] > t[0] * 1.7f)
    }
    @Test fun heightFollowsStoveNotNight() {
        // the night dimming must not shorten the plume: same height day and night
        assertEquals(p(snap(day = 1f)).height, p(snap(day = 0f)).height, 1e-6f)
        assertTrue(p(snap(day = 0f)).height >= 0.3f) // calm, full: rises to ~a third of the sky
        assertTrue(p(snap(), 600, 20).height < p(snap(), 600, 100).height)
    }
    @Test fun heightCapped() = assertTrue(p(snap()).height <= 0.33f)
    @Test fun paramsEquality() = assertEquals(p(snap()), p(snap()))

    @Test fun smootherConvergesWithoutOvershoot() {
        val s = Smoother(10f)
        val from = p(snap(), 600, 0); val to = p(snap(), 600, 100)
        assertEquals(from, s.step(from, 1f))            // first call snaps
        assertEquals(from, s.step(to, 0f))              // dt=0 unchanged
        var t = 0f; var prev = from.amount
        while (t < 30f) {
            val a = s.step(to, 0.1f).amount; t += 0.1f
            assertTrue(a >= prev - 1e-6f && a <= to.amount + 1e-6f); prev = a
        }
        assertTrue(abs(to.amount - prev) <= 0.05f * abs(to.amount - from.amount) + 1e-4f)
    }
    @Test fun frozenSmootherSnapsOnRequest() {
        val s = Smoother(4f); val on = p(snap(), 600, 100); val off = p(snap(), 600, 0)
        s.step(on, 1f)
        assertEquals(on, s.step(off, 0f))                 // frozen: holds
        assertEquals(0f, s.step(off, 0f, snap = true).amount, 0f) // intensity change: applied now
        assertEquals(off, s.step(off, 0f))                // and stays
    }
    @Test fun convergedSmootherStopsAllocating() {
        val s = Smoother(1f); val a = p(snap(), 600, 0); val b = p(snap(), 600, 100)
        s.step(a, 1f)
        repeat(200) { s.step(b, 0.1f) }
        assertSame(b, s.step(b, 0.016f))
    }
    @Test fun smootherLargeStepNoOvershoot() {
        val s = Smoother(5f); val a = p(snap(), 600, 0); val b = p(snap(), 600, 100)
        s.step(a, 1f); assertTrue(s.step(b, 1000f).amount <= b.amount + 1e-6f)
    }
}
