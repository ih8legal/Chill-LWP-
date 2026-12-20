package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class UniformsTest {
    private val pl = Placement(0.4f, 0.3f, 0.65f, 1f)
    private fun params(amount: Float = 0.5f, height: Float = 0.25f, lean: Float = 0f, turb: Float = 0.5f, snow: Float = 0f) =
        SmokeParams(amount, height, 1f, lean, turb, 0.2f, floatArrayOf(0.9f, 0.9f, 0.9f), snow)
    /** Base at tile-local y = 0.36; up = -1 as in the app (tile-local +y points down the screen). */
    private fun q(w: Float = 3f, p: SmokeParams = params(), sky: Float = 2f, up: Float = -1f) =
        Uniforms.quadRect(w, 0.36f, up, sky, pl, p)

    @Test fun rectIsTileLocalAndScalesWithTileWidth() {
        val p = params(lean = 0f, turb = 0f)
        val a = q(3f, p); val b = q(6f, p)
        assertEquals(0.4f * 3f, (a[0] + a[2]) / 2, 1e-4f)
        assertEquals(0.4f * 6f, (b[0] + b[2]) / 2, 1e-4f)
        assertEquals(0.36f, a[1], 1e-5f)
    }

    @Test fun outOverloadMatchesAndReusesArray() {
        val p = params(lean = 0.7f); val out = FloatArray(4)
        Uniforms.quadRect(3f, 0.36f, -1f, 2f, pl, p, out)
        assertArrayEquals(q(3f, p), out, 0f)
        val c = FloatArray(4); Uniforms.baseColumn(3f, pl, p, out, c)
        assertArrayEquals(Uniforms.baseColumn(3f, pl, p, out), c, 0f)
    }

    @Test fun zeroAmountQuadStillValid() {
        val r = q(p = params(amount = 0f))
        assertTrue(r.all { it.isFinite() })
        assertTrue(r[2] > r[0]); assertTrue(r[3] < r[1]) // top is "up" = -y
    }

    @Test fun topIsBasePlusUpTimesHeight() {
        val p = params(height = 0.25f)
        val down = q(p = p, up = -1f); val upward = q(p = p, up = 1f)
        assertEquals(0.36f, down[1], 0f); assertEquals(0.36f, upward[1], 0f)
        assertEquals(0.36f - 0.5f, down[3], 1e-5f) // 0.25 * sky 2
        assertEquals(0.36f + 0.5f, upward[3], 1e-5f)
        assertEquals(down[0], upward[0], 0f); assertEquals(down[2], upward[2], 0f) // x never flipped
        assertArrayEquals(Uniforms.baseColumn(3f, pl, p, down), Uniforms.baseColumn(3f, pl, p, upward), 1e-6f)
    }

    @Test fun quadHeightCappedAtThirdOfSky() {
        val r = q(p = params(height = 0.9f), sky = 2f)
        assertTrue(r[1] - r[3] <= 2f / 3f + 1e-5f)
        assertTrue(r[1] - r[3] > 0.5f)
    }

    @Test fun leanWidensQuadOnDriftSide() {
        val n = q(p = params(lean = 0f, turb = 0f)); val r = q(p = params(lean = 1f, turb = 0f)); val l = q(p = params(lean = -1f, turb = 0f))
        assertEquals(n[0], r[0], 1e-6f); assertTrue(r[2] > n[2])
        assertEquals(n[2], l[2], 1e-6f); assertTrue(l[0] < n[0])
    }

    @Test fun paddedRectContainsColumnPlusMaxSway() {
        for (lean in floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f)) for (turb in floatArrayOf(0f, 0.5f, 1f)) {
            val p = params(lean = lean, turb = turb); val r = q(p = p)
            val c = Uniforms.baseColumn(3f, pl, p, r)
            val topCentre = c[0] + c[2]
            val topHalf = c[1] * Uniforms.TOP_WIDEN
            // the shader swings the centre by up to SWAY * swirl + MEANDER top half-widths at the top
            val sway = (Uniforms.SWAY * Uniforms.swirl(turb) + Uniforms.MEANDER) * topHalf
            assertTrue("left lean=$lean turb=$turb", topCentre - topHalf - sway > 0f)
            assertTrue("right lean=$lean turb=$turb", topCentre + topHalf + sway < 1f)
            assertTrue(c[0] - topHalf - sway > 0f && c[0] + topHalf + sway < 1f)
        }
    }

    @Test fun swirlIsAlwaysSomeAndGrowsWithTurbulence() {
        assertTrue(Uniforms.swirl(0f) >= 0.5f)
        assertTrue(Uniforms.swirl(1f) > Uniforms.swirl(0.3f))
        assertEquals(1f, Uniforms.swirl(5f), 0f) // clamped
    }

    @Test fun thinColumn() {
        // Device report: the column was ~250 px wide on a 2244 px-tall phone whose near tile is
        // J = 2244 px wide. Base width must be about a quarter of the old 0.03 * 2 * 1.2 * J.
        val tileW = 2244f
        val p = params(lean = 0f, turb = 0f) // thickness 1 -> factor 1.2
        val r = Uniforms.quadRect(tileW, 0f, -1f, tileW, pl, p)
        val c = Uniforms.baseColumn(tileW, pl, p, r)
        val baseWidthPx = 2f * c[1] * (r[2] - r[0])
        assertEquals(0.25f * 0.03f * 2f * 1.2f * tileW, baseWidthPx, 1f)
        assertTrue("widens as it rises", Uniforms.TOP_WIDEN in 4f..6f)
    }

    @Test fun aspectIsQuadWidthOverHeight() {
        val p = params(lean = 0.5f); val r = q(p = p)
        val c = Uniforms.baseColumn(3f, pl, p, r)
        assertEquals((r[2] - r[0]) / abs(r[3] - r[1]), c[3], 1e-5f)
    }

    @Test fun baseColumnInsideQuad() {
        val p = params(lean = 1f); val r = q(p = p)
        val c = Uniforms.baseColumn(3f, pl, p, r)
        assertTrue(c[0] > 0f && c[0] < 1f); assertTrue(c[1] > 0f)
    }

    @Test fun snowWidensTheColumn() {
        // SmokeModel used to say snow with thickness 1.3, which baseHalf capped at 1: no wider on device.
        val dry = params(lean = 0f, turb = 0.3f); val snowy = params(lean = 0f, turb = 0.3f, snow = 1f)
        val rd = q(p = dry); val rs = q(p = snowy)
        val cd = Uniforms.baseColumn(3f, pl, dry, rd); val cs = Uniforms.baseColumn(3f, pl, snowy, rs)
        val bd = cd[1] * (rd[2] - rd[0]); val bs = cs[1] * (rs[2] - rs[0])
        assertEquals(1f + Uniforms.SNOW_WIDEN, bs / bd, 1e-4f)
        assertEquals(1.35f, bs / bd, 0.01f)
        assertTrue("quad grows with it", rs[2] - rs[0] > rd[2] - rd[0])
    }

    /**
     * TEMPORARY style picker: the quad must contain every style's alpha at every height. Worst cases
     * are written out from the shaders (SmokeShader.FRAG_A/B/C) with every noise at 0 or 1, in
     * model units, independently of Uniforms.styleHalfExtent.
     */
    @Test fun paddedRectContainsEveryStyle() {
        for (lean in floatArrayOf(-1f, -0.6f, 0f, 0.6f, 1f)) for (turb in floatArrayOf(0f, 0.5f, 1f))
            for (snow in floatArrayOf(0f, 1f)) for (height in floatArrayOf(0.05f, 0.33f)) for (w in floatArrayOf(3f, 2244f)) {
                val p = params(lean = lean, turb = turb, snow = snow, height = height)
                val r = Uniforms.quadRect(w, 0.36f, -1f, w, pl, p)
                val c = Uniforms.baseColumn(w, pl, p, r)
                val qw = r[2] - r[0]; val hp = abs(r[3] - r[1])
                val cx = r[0] + c[0] * qw; val bh = c[1] * qw; val span = c[2] * qw
                val s = Uniforms.swirl(turb)
                var k = 0
                while (k <= 20) {
                    val h = k / 20f; k++
                    // A: centre L h^2 + (2 sw + 2 h) hw, edge warp 0.5 sw hw, side 0 at d = 1
                    val swA = s * (1f - 0.35f * snow) * h
                    val hwA = bh * (1f + 4f * h)
                    val a = Triple(span * h * h, (2f * swA + 2f * h + 0.5f * swA + 1f) * hwA, "A")
                    // B: centre L h^2 + 1.1 sw h hw (sw = 0.6 + 0.6 swirl'), profile 0 at |dx| = 1 / 0.85
                    val hwB = bh * (1f + 7.5f * h)
                    val swB = 0.6f + 0.6f * s * (1f - 0.35f * snow)
                    val b = Triple(span * h * h, (1.1f * swB * h + 1f / 0.85f) * hwB, "B")
                    // C: centre L (0.5 / 0.45) h^1.6 + 0.09 sw h (plume heights), side 0 at |dx| = 1 / 0.65
                    val hwC = bh * 0.8f * (1f + 5.5f * h)
                    val swC = s * (1f - 0.35f * snow)
                    val cc = Triple(span * (0.5f / 0.45f) * Math.pow(h.toDouble(), 1.6).toFloat(),
                        0.09f * swC * h * hp + hwC / 0.65f, "C")
                    for ((centre, ext, name) in listOf(a, b, cc)) {
                        val m = "$name lean=$lean turb=$turb snow=$snow height=$height w=$w h=$h"
                        assertTrue("left $m", cx + centre - ext >= r[0] - 1e-4f * qw)
                        assertTrue("right $m", cx + centre + ext <= r[2] + 1e-4f * qw)
                    }
                }
            }
    }
}
