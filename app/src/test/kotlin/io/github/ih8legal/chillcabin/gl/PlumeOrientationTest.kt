package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.hooks.TileMath
import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The app's REAL landscape matrices, built by hand (vb0.asm 0x021b): S = orthoM(0, I, J, 0, -10, 10),
 * i.e. world y = 0 is the TOP of the screen and y grows downward; each tile is translated to
 * (x, (1 − Q)·J) and its local y = 0 is the top edge of the hill image.
 */
class PlumeOrientationTest {
    private val iW = 1000f
    private val jH = 2222f
    private val q = 0.6f

    /** android.opengl.Matrix.orthoM, column-major. */
    private fun ortho(l: Float, r: Float, b: Float, t: Float, n: Float, f: Float) = FloatArray(16).also {
        it[0] = 2f / (r - l); it[5] = 2f / (t - b); it[10] = -2f / (f - n)
        it[12] = -(r + l) / (r - l); it[13] = -(t + b) / (t - b); it[14] = -(f + n) / (f - n); it[15] = 1f
    }

    private fun translate(x: Float, y: Float) = FloatArray(16).also {
        it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f; it[12] = x; it[13] = y
    }

    /** a × b, column-major. */
    private fun mul(a: FloatArray, b: FloatArray) = FloatArray(16).also { o ->
        for (c in 0 until 4) for (r in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + r] * b[c * 4 + k]
            o[c * 4 + r] = s
        }
    }

    private val u = mul(ortho(0f, iW, jH, 0f, -10f, 10f), translate(-123f, (1f - q) * jH))

    /** Clip y (after w divide) of tile-local (x, y). */
    private fun clipY(m: FloatArray, x: Float, y: Float): Float =
        (m[1] * x + m[5] * y + m[13]) / (m[3] * x + m[7] * y + m[15])

    /** Screen fraction from the top (0 = top, 1 = bottom). */
    private fun screenFrac(clip: Float) = (1f - clip) / 2f

    private val params = SmokeParams(0.8f, 0.3f, 0.7f, 0.4f, 0.5f, 0.2f, floatArrayOf(0.9f, 0.9f, 0.9f))
    private val pl = Placement(x = 0.35f, y = 0.78f, depth = 0.65f, scale = 1f)

    @Test fun matricesAreTheAppsYDown() {
        assertTrue("m5 < 0: world y grows down the screen", u[5] < 0f)
        assertEquals(1f, clipY(ortho(0f, iW, jH, 0f, -10f, 10f), 0f, 0f), 1e-5f) // world y 0 = top
    }

    @Test fun localYForScreenFractionRoundTrips() {
        val y = TileMath.localYForScreenFraction(u, 0.78f)
        assertTrue(y.isFinite())
        assertEquals(1f - 2f * 0.78f, clipY(u, 0f, y), 1e-4f)
        assertEquals(0.78f, screenFrac(clipY(u, 0f, y)), 1e-4f)
    }

    @Test fun localYForScreenFractionDegenerate() {
        val flat = u.copyOf().also { it[5] = 0f }
        assertTrue(TileMath.localYForScreenFraction(flat, 0.5f).isNaN())
        assertTrue(TileMath.localYForScreenFraction(FloatArray(4), 0.5f).isNaN())
    }

    @Test fun plumeRisesFromBaseTowardTopOfScreen() {
        val tileW = 640f
        val base = TileMath.localYForScreenFraction(u, pl.y)
        val r = Uniforms.quadRect(tileW, base, TileMath.up(u), 2f / abs(u[5]), pl, params)
        val baseClip = clipY(u, 0f, r[1])
        val topClip = clipY(u, 0f, r[3])
        assertEquals("base sits at pl.y of the screen", pl.y, screenFrac(baseClip), 1e-4f)
        assertTrue("top ($topClip) is higher on screen than base ($baseClip)", topClip > baseClip)
        assertTrue("height <= 1/3 screen", (topClip - baseClip) / 2f <= 1f / 3f + 1e-4f)
        assertTrue("width is positive (x not flipped)", r[2] > r[0])
    }

    @Test fun plumeRisesAtMaxHeight() {
        val p = SmokeParams(0.8f, 1f, 0.7f, 0.4f, 0.5f, 0.2f, floatArrayOf(0.9f, 0.9f, 0.9f))
        val base = TileMath.localYForScreenFraction(u, pl.y)
        val r = Uniforms.quadRect(640f, base, TileMath.up(u), 2f / abs(u[5]), pl, p)
        val dClip = clipY(u, 0f, r[3]) - clipY(u, 0f, r[1])
        assertTrue(dClip > 0f)
        assertEquals(2f / 3f, dClip, 1e-3f) // exactly a third of the screen (2 clip units)
    }

    @Test fun upIsSignOfM5() {
        assertEquals(-1f, TileMath.up(u), 0f)
        assertEquals(1f, TileMath.up(u.copyOf().also { it[5] = 0.5f }), 0f)
    }
}
