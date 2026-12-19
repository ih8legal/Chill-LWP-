package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniformsTest {
    private val pl = Placement(0.4f, 0.3f, 0.65f, 1f)
    private fun params(amount: Float = 0.5f, height: Float = 0.25f, lean: Float = 0f) =
        SmokeParams(amount, height, 1f, lean, 0.5f, 0.2f, floatArrayOf(0.9f, 0.9f, 0.9f))
    private fun q(x: Float = 0f, p: SmokeParams = params(), sky: Float = 2f) =
        Uniforms.quadRect(x, -0.2f, 3f, 1.2f, sky, pl, p)

    @Test fun quadFollowsTile() {
        val a = q(0f); val b = q(0.37f)
        assertEquals(0.37f, b[0] - a[0], 1e-5f)
        assertEquals(0.37f, b[2] - a[2], 1e-5f)
        assertEquals(a[1], b[1], 1e-6f); assertEquals(a[3], b[3], 1e-6f)
    }

    @Test fun zeroAmountQuadStillValid() {
        val r = q(p = params(amount = 0f))
        assertTrue(r.all { it.isFinite() })
        assertTrue(r[2] > r[0]); assertTrue(r[3] > r[1])
    }

    @Test fun quadHeightCappedAtThirdOfSky() {
        val r = q(p = params(height = 0.9f), sky = 2f)
        assertTrue(r[3] - r[1] <= 2f / 3f + 1e-5f)
        assertTrue(r[3] - r[1] > 0.5f)
    }

    @Test fun leanWidensQuadOnDriftSide() {
        val n = q(p = params(lean = 0f)); val r = q(p = params(lean = 1f)); val l = q(p = params(lean = -1f))
        assertEquals(n[0], r[0], 1e-6f); assertTrue(r[2] > n[2])
        assertEquals(n[2], l[2], 1e-6f); assertTrue(l[0] < n[0])
    }

    @Test fun baseColumnInsideQuad() {
        val p = params(lean = 1f); val r = q(p = p)
        val c = Uniforms.baseColumn(0f, 3f, pl, p, r)
        assertTrue(c[0] > 0f && c[0] < 1f); assertTrue(c[1] > 0f)
    }
}
