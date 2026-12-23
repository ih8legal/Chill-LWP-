package io.github.ih8legal.chillcabin.model

import org.junit.Assert.*
import org.junit.Test

class GroundTest {
    /**
     * An RGBA picture as read back on the device: top row first, white from [top] (in rows, fractional =
     * a soft edge) down, and alpha 0 everywhere, because the app masks writes to alpha.
     */
    private fun picture(cols: Int, rows: Int, top: (Int) -> Float) = ByteArray(cols * rows * 4).also { b ->
        for (c in 0 until cols) for (r in 0 until rows) {
            val a = ((r + 1 - top(c)).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            for (k in 0..2) b[(r * cols + c) * 4 + k] = a.toByte()
        }
    }
    @Test fun ridgeIsTheTopEdge() {
        val v = Ground.ridge(picture(8, 100) { 20f + 5f * it }, 8, 100)
        for (c in 0 until 8) assertEquals("column $c", (20f + 5f * c) / 100f, v[c], 0.006f)
        assertTrue(Ground.ridge(picture(4, 50) { 60f }, 4, 50).all { it.isNaN() })
        assertTrue(Ground.ridge(picture(4, 50) { 0f }, 4, 50).all { it == 0f })
    }
    /** Ridge heights over 64 columns spanning u 0.3..0.4 of a 2244 x 400 tile at y 1000: 3.5 units a column. */
    private fun foot(rest: Float = 0.35f, h: (Int) -> Float) =
        Ground.foot(FloatArray(64) { h(it) / 400f }, 0.3f, 0.4f, 2244f, 400f, 1000f, 30f, rest)

    @Test fun staysWhereItIsOnFlatGround() {
        val f = foot { 80f }!!
        assertEquals(0.35f, f.u, 0.002f); assertEquals(1080f, f.y, 0.01f)
    }
    @Test fun noCornerHangsInTheAirOnASlope() {
        val slope = { c: Int -> 60f + c.toFloat() }
        val f = foot(h = slope)!!
        val c = ((f.u - 0.3f) / 0.1f * 64).toInt()
        assertTrue("foot ${f.y} at column $c", f.y >= 1000f + slope(c + 4) && f.y <= 1000f + slope(c + 6))
    }
    @Test fun movesToALevelPlaceNearby() {
        // Steep, but level from column 40 to 55.
        val f = foot { c -> if (c < 40) 200f - 3f * c else if (c <= 55) 80f else 80f + 4f * (c - 55) }!!
        assertTrue("u ${f.u}", (f.u - 0.3f) / 0.1f * 64 in 43f..52f)
        assertEquals(1080f, f.y, 0.01f)
    }
    @Test fun nothingWithoutAHill() {
        assertNull(foot { Float.NaN })
        assertNull(Ground.foot(FloatArray(64) { 0.2f }, 0.3f, 0.4f, 2244f, Float.NaN, 1000f, 30f, 0.35f))
    }
}
