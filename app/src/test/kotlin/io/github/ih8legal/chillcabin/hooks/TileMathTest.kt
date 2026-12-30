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

    /** The app's matrix for a tile at [x] on a screen [i] by [j]: orthoM(0, i, j, 0) x T(x, 0). */
    private fun tile(x: Float, i: Float, j: Float) = mvp(2f / i, -2f / j, 2f * x / i - 1f, 1f)

    private fun chimneys(x: Float, w: Float, i: Float, j: Float, frac: Float): List<Float> {
        val m = tile(x, i, j); val out = FloatArray(16)
        return (TileMath.firstCopy(m, w, frac)..TileMath.lastCopy(m, w, frac)).map {
            TileMath.shift(m, it * w, out); TileMath.screenXFraction(out, frac * w)
        }
    }

    @Test fun oneCopyOnAnUprightPhone() {
        // Fuji Forest at rest, 1008 x 2244: the hill is 2244 wide and starts at -618.
        val c = chimneys(-618f, 2244f, 1008f, 2244f, 0.61f)
        assertEquals(1, c.size); assertEquals(0.745f, c[0], 0.001f)
    }

    @Test fun sameChimneysWhicheverTileWasDrawnLast() {
        // Swiped until two tiles show: the app may have drawn either one last.
        val a = chimneys(-1400f, 2244f, 1008f, 2244f, 0.61f); val b = chimneys(844f, 2244f, 1008f, 2244f, 0.61f)
        assertEquals(a.size, b.size)
        for (k in a.indices) assertEquals(a[k], b[k], 1e-3f)
    }

    @Test fun everyCopyOnAWideScreen() {
        // Landscape: the hill repeats every 951 on a 2244 wide screen.
        val c = chimneys(-400f, 951f, 2244f, 1008f, 0.61f)
        assertEquals(c.sorted(), c)
        val shown = c.filter { it in 0f..1f }
        assertEquals(3, shown.size)
        assertEquals(951f / 2244f, shown[1] - shown[0], 1e-3f)
    }

    @Test fun aPlumeJustOffScreenIsKeptBecauseItCanLeanBack() {
        // Chimney 40 px left of the screen.
        assertTrue(chimneys(-40f - 0.61f * 2244f, 2244f, 1008f, 2244f, 0.61f).any { it in -0.05f..0f })
    }

    @Test fun noCopiesForABrokenMatrix() {
        assertTrue(TileMath.firstCopy(FloatArray(16), 10f, 0.5f) > TileMath.lastCopy(FloatArray(16), 10f, 0.5f))
        val m = tile(0f, 1008f, 2244f)
        assertTrue(TileMath.firstCopy(m, Float.NaN, 0.5f) > TileMath.lastCopy(m, Float.NaN, 0.5f))
    }
}
