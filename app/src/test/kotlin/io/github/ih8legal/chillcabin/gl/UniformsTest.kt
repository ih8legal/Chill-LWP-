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
    private fun params(amount: Float = 0.5f, height: Float = 0.25f, lean: Float = 0f, turb: Float = 0.5f) =
        SmokeParams(amount, height, 1f, lean, turb, 0.2f, floatArrayOf(0.9f, 0.9f, 0.9f))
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
}
