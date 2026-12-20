package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test

class TileMathTest {
    /** Column-major ortho-like MVP: clip = (sx*x + tx, sy*y + ty). */
    private fun mvp(sx: Float, sy: Float, tx: Float, ty: Float) = FloatArray(16).also {
        it[0] = sx; it[5] = sy; it[10] = 1f; it[15] = 1f; it[12] = tx; it[13] = ty
    }

    @Test fun localYForScreenFractionYUp() {
        // clip_y = 0.5*y - 0.5: screen fraction 0.25 from the top is clip 0.5 -> y = 2.
        assertEquals(2f, TileMath.localYForScreenFraction(mvp(1f, 0.5f, 0f, -0.5f), 0.25f), 1e-5f)
    }

    @Test fun localYForScreenFractionYDown() {
        // clip_y = -0.5*y + 1 (tile top at the screen top): fraction 0.75 is clip -0.5 -> y = 3.
        assertEquals(3f, TileMath.localYForScreenFraction(mvp(1f, -0.5f, 0f, 1f), 0.75f), 1e-5f)
    }

    @Test fun localYForScreenFractionInvalid() {
        assertTrue(TileMath.localYForScreenFraction(mvp(1f, 0f, 0f, 0f), 0.5f).isNaN())
        assertTrue(TileMath.localYForScreenFraction(mvp(1f, Float.NaN, 0f, 0f), 0.5f).isNaN())
        assertTrue(TileMath.localYForScreenFraction(FloatArray(4), 0.5f).isNaN())
    }

    @Test fun screenXFraction() {
        // clip_x = 0.5*x - 1: local x 2 is clip 0 = the middle of the screen; x 3 is 3/4 across.
        assertEquals(0.5f, TileMath.screenXFraction(mvp(0.5f, -1f, -1f, 0f), 2f), 1e-6f)
        assertEquals(0.75f, TileMath.screenXFraction(mvp(0.5f, -1f, -1f, 0f), 3f), 1e-6f)
        assertTrue(TileMath.screenXFraction(FloatArray(16), 1f).isNaN())
    }

    @Test fun upFollowsM5() {
        assertEquals(1f, TileMath.up(mvp(1f, 0.5f, 0f, 0f)), 0f)
        assertEquals(-1f, TileMath.up(mvp(1f, -0.5f, 0f, 0f)), 0f)
    }

    @Test fun shiftTranslatesInModelUnits() {
        val src = mvp(0.2f, 0.5f, -1f, -0.5f)
        val out = FloatArray(16)
        TileMath.shift(src, 10f, out)
        // model x=0 of the shifted tile lands where model x=10 of the source did.
        assertEquals(TileMath.clipX(src, 10f), TileMath.clipX(out, 0f), 1e-5f)
        assertEquals(src[13], out[13], 0f)
        for (i in 0 until 12) assertEquals(src[i], out[i], 0f)
    }

    @Test fun shiftCanWriteInPlace() {
        val m = mvp(0.2f, 0.5f, -1f, -0.5f)
        TileMath.shift(m, -5f, m)
        assertEquals(-2f, m[12], 1e-6f)
    }

    @Test fun clipXHonoursW() {
        val m = mvp(1f, 1f, 0f, 0f); m[15] = 2f
        assertEquals(1f, TileMath.clipX(m, 2f), 1e-6f)
    }

    @Test fun visibility() {
        val m = mvp(0.2f, 0.5f, -1f, -0.5f) // tile of width 10 spans clip -1..1
        assertTrue(TileMath.tileVisible(m, 10f, 0.5f))
        val far = FloatArray(16); TileMath.shift(m, 30f, far)
        assertFalse(TileMath.tileVisible(far, 10f, 0.5f))
        val left = FloatArray(16); TileMath.shift(m, -30f, left)
        assertFalse(TileMath.tileVisible(left, 10f, 0.5f))
        // Chimney just off the right edge stays drawn: the plume can lean back on screen.
        val edge = FloatArray(16); TileMath.shift(m, 5.5f, edge)
        assertTrue(TileMath.tileVisible(edge, 10f, 0.5f))
    }
}
