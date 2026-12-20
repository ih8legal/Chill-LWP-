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
}
