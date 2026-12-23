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
    private val none = FloatArray(4)
    /** Two hills over 64 columns, 3.5 units a column; the near one is far below unless given. */
    private fun place(rest: Float = 32f, near: (Int) -> Float = { 2000f }, far: (Int) -> Float) =
        Ground.place(listOf(FloatArray(64, far), FloatArray(64, near)), none, 3.5f, 30f, rest)

    @Test fun staysWhereItIsOnFlatGround() {
        assertEquals(Ground.Place(0, 32, 1080f), place { 1080f })
    }
    @Test fun noCornerHangsInTheAirOnASlope() {
        val p = place { c -> 1060f + c }!!
        assertEquals(1060f + p.column + 5, p.y, 0f) // the lowest ground under it: 5 columns to either side
    }
    @Test fun movesToALevelPlaceNearby() {
        // Steep, but level from column 40 to 55.
        val p = place { c -> if (c < 40) 1200f - 3f * c else if (c <= 55) 1080f else 1080f + 4f * (c - 55) }!!
        assertTrue("column ${p.column}", p.column in 45..50); assertEquals(1080f, p.y, 0f)
    }
    @Test fun movesOutFromBehindANearerHill() {
        // The near hill covers the left half.
        val p = place(near = { c -> if (c < 40) 1000f else 1200f }) { 1080f }!!
        assertEquals(0, p.hill); assertTrue("column ${p.column}", p.column >= 45)
    }
    @Test fun stepsForwardWhenTheFarHillIsCovered() {
        val far = FloatArray(64) { 1080f }; val mid = FloatArray(64) { 1130f }; val near = FloatArray(64) { 1400f }
        assertEquals("ridge below its feet: in view", 0, Ground.place(listOf(far, mid, near), none, 3.5f, 30f, 32f)!!.hill)
        val trees = floatArrayOf(46f, 91f, 137f) // the middle hill's trees reach above the far hill
        assertEquals("among its trees, where they are rooted", Ground.Place(1, 32, 1130f + 39f), Ground.place(listOf(far, mid, near), trees, 3.5f, 30f, 32f))
    }
    @Test fun neverOnTheNearestHillAndLeastCoveredAsALastResort() {
        val hills = listOf(FloatArray(64) { 1080f }, FloatArray(64) { 1130f }, FloatArray(64) { c -> if (c > 50) 1110f else 1000f })
        val p = Ground.place(hills, none, 3.5f, 30f, 32f)!!
        assertEquals(0, p.hill); assertTrue(p.column > 50)
        val q = Ground.place(listOf(FloatArray(64) { 1080f }, FloatArray(64) { c -> 1000f + c }), none, 3.5f, 30f, 32f)!!
        assertEquals("covered everywhere, least at the right end", Ground.Place(0, 58, 1080f), q)
    }
    @Test fun treesAreAsTallAsInTheApp() {
        // Jagged on the device: layer 2's tallest trees stand about 90 px above its ridge.
        assertEquals(92f, Ground.treeTop(2, 2244f), 1f)
    }
    @Test fun nothingWithoutAHill() {
        assertNull(place { Float.NaN })
        assertNull(Ground.place(listOf(FloatArray(64) { 1f }), none, 3.5f, 30f, 32f))
    }
}
