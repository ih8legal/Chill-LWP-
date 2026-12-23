package io.github.ih8legal.chillcabin.model

import org.junit.Assert.*
import org.junit.Test

class PlacementsTest {
    private val wooded = listOf(0, 1, 2, 10)

    @Test fun everyWoodedSceneHasOne() { for (id in wooded) assertNotNull("scene $id", Placements.forScene(id)) }

    @Test fun duneAndMonolithsHaveNone() {
        // 3 Monoliths, 4 Dunes, 5 Celestial Haven, 6 Sky, 8 Chill Hills, 9 Aurora Shallows
        for (id in listOf(3, 4, 5, 6, 8, 9)) assertNull("scene $id", Placements.forScene(id))
    }

    @Test fun unknownSceneIdHasNone() { for (id in listOf(-1, 7, 11, 99)) assertNull(Placements.forScene(id)) }

    @Test fun placementsInsideScene() {
        for (id in wooded) {
            val p = Placements.forScene(id)!!
            assertTrue(p.x in 0f..1f); assertTrue(p.y in 0f..1f)
            assertTrue(p.depth in 0f..1f); assertTrue(p.scale > 0f)
        }
    }

    @Test fun depthIsNearestTreeLayerParallax() {
        assertEquals(0.65f, Placements.forScene(0)!!.depth, 1e-4f)
        assertEquals(0.35f, Placements.forScene(10)!!.depth, 1e-4f)
    }

    /**
     * Where the chimney lands on screen at the app's default scroll on the reference phone
     * (1008 x 2244). From dk0.b0: in portrait every near-layer tile is O[i] = J wide (the hill bitmap
     * is scaled to the screen height; the 1.4*I floor does not apply), the projection is
     * orthoM(0, I, J, 0) so the screen is I wide, and with scroll 0 and O0[i] = 0 the tile origin is
     * -N0 wrapped into (-J, 0]: N0 = (J - I)/2 for scenes 0 and 10, 0.15 J for 1, 0.1 J for 2.
     */
    private fun screenX(scene: Int, iW: Float = 1008f, jH: Float = 2244f): Float {
        val n0 = when (scene) { 1 -> 0.15f * jH; 2 -> 0.1f * jH; else -> (jH - iW) / 2f }
        var x = -n0 % jH; if (x > 0f) x -= jH
        return (x + Placements.forScene(scene)!!.x * jH) / iW
    }

    @Test fun chimneyOnTheRightButNotAtTheEdge() {
        for (id in wooded) assertTrue("scene $id at ${screenX(id)}", screenX(id) in 0.70f..0.78f)
    }

    @Test fun fujiForestMatchesTheScreenshotScroll() {
        // The device screenshot's v6 plume (pl.x 0.35) sat at screen x ~0.155: origin ~ -0.625 W.
        val x = -0.625f + Placements.forScene(0)!!.x * 2244f / 1008f
        assertTrue("screen x $x", x in 0.72f..0.75f)
    }

    @Test fun baseHiddenLowerInTheTrees() {
        for (id in listOf(0, 2)) assertEquals(0.80f, Placements.forScene(id)!!.y, 1e-4f)
        assertEquals("lower near hill", 0.83f, Placements.forScene(1)!!.y, 1e-4f)
        assertEquals(0.74f, Placements.forScene(10)!!.y, 1e-4f)
    }
}
