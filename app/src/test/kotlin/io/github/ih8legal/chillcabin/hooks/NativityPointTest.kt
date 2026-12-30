package io.github.ih8legal.chillcabin.hooks

import io.github.ih8legal.chillcabin.hooks.NativityPoint.Moment.*
import org.junit.Assert.*
import org.junit.Test

class NativityPointTest {
    private val p = NativityPoint()

    /** One app frame: layers bind in order, layer 0 draws one tile, the others four. Returns the moments. */
    private fun frame(layers: List<Int>, hill: Int, x: Float = -618f, w: Float = 2244f): List<NativityPoint.Moment> {
        p.frameStart()
        return layers.map { l ->
            val m = p.onLayerBind(l, hill)
            if (l == 0) assertFalse(p.onLayerDraw(-100f, 900f))
            else for (k in -1..2) if (p.onLayerDraw(x + k * w, 1000f + 100f * l)) { assertEquals(-1, k); p.onTexture(50 + l) }
            m
        }
    }

    @Test fun starBeforeTheMountainsSceneBehindTheNearerHills() {
        repeat(2) { assertEquals(listOf(STAR, NONE, SCENE, NONE, NONE), frame(listOf(0, 1, 2, 3, 4), 1)) }
        assertEquals(listOf(STAR, NONE, NONE, SCENE, NONE), frame(listOf(0, 1, 2, 3, 4), 2))
        assertEquals("a skipped layer", listOf(STAR, NONE, SCENE, NONE), frame(listOf(0, 2, 3, 4), 2))
    }
    /** The same frame as 2.1.2 draws it: one call per layer, whatever number of tiles is on screen. */
    private fun tilesFrame(layers: List<Int>, hill: Int, x: Float = -618f, w: Float = 2244f) = run {
        p.frameStart()
        layers.map { l ->
            val m = p.onLayerBind(l, hill)
            assertEquals(l > 0, p.onTiles(x, 1000f + 100f * l, w))
            if (l > 0) p.onTexture(50 + l)
            m
        }
    }

    @Test fun oneCallForAllTilesGivesTheSame() {
        assertEquals(frame(listOf(0, 1, 2, 3, 4), 2), tilesFrame(listOf(0, 1, 2, 3, 4), 2))
        for (x in listOf(-618f, -10f, -2200f)) {
            frame(listOf(0, 1, 2), 1, x = x); val a = p.screenX(1, 0.380f, 1008f, 0.233f)
            tilesFrame(listOf(0, 1, 2), 1, x = x)
            assertEquals(a, p.screenX(1, 0.380f, 1008f, 0.233f), 1e-4f)
        }
        p.frameStart()
        assertEquals(2, p.lastFrame.indexOfLast { it.tiles >= 2 })
        assertEquals(2244f, p.lastFrame[1].width, 0.01f); assertEquals(52, p.lastFrame[2].texture)
    }
    @Test fun tilesWithoutAWidthAreNoHill() {
        p.frameStart(); p.onLayerBind(1, 1)
        assertFalse(p.onTiles(0f, 0f, 0f)); assertFalse(p.onTiles(0f, 0f, Float.NaN))
    }
    @Test fun onlyTheStarWhileThereIsNoPlace() {
        assertEquals(listOf(STAR, NONE, NONE), frame(listOf(0, 1, 2), -1))
    }
    @Test fun screenXAtTheDefaultScroll() {
        frame(listOf(0, 1, 2), 1)
        assertEquals(0.233f, p.screenX(1, 0.380f, 1008f, 0.233f), 0.002f)
    }
    @Test fun followsTheScrollAndPicksTheVisibleCopy() {
        // Scrolled by a third of a screen, and by nearly a whole tile (the origin wraps into (-w, 0]).
        frame(listOf(0, 1, 2), 1, x = -618f + 336f)
        assertEquals(0.233f + 0.333f, p.screenX(1, 0.380f, 1008f, 0.233f), 0.003f)
        frame(listOf(0, 1, 2), 1, x = -618f + 2200f - 2244f)
        assertEquals("the copy next to the screen", 0.233f - 44f / 1008f, p.screenX(1, 0.380f, 1008f, 0.233f), 0.003f)
    }
    @Test fun nanUntilKnown() {
        p.frameStart()
        assertTrue(p.screenX(1, 0.38f, 1008f, 0.2f).isNaN())
        frame(listOf(0, 1, 2), 1)
        assertTrue(p.screenX(1, 0.38f, 0f, 0.2f).isNaN())
        assertTrue(p.screenX(-1, 0.38f, 1008f, 0.2f).isNaN())
    }
    @Test fun remembersEveryLayerOfTheLastFrame() {
        frame(listOf(0, 1, 2, 3, 4), 1)
        assertTrue("not known before a whole frame", p.lastFrame.all { it.tiles == 0 })
        frame(listOf(0, 1, 2), 1)
        assertEquals(4, p.lastFrame.indexOfLast { it.tiles >= 2 })
        for (l in 1..4) {
            assertEquals(2244f, p.lastFrame[l].width, 0.01f)
            assertEquals(1000f + 100f * l, p.lastFrame[l].y, 0f); assertEquals(50 + l, p.lastFrame[l].texture)
        }
        p.frameStart()
        assertEquals("fewer layers now", 2, p.lastFrame.indexOfLast { it.tiles >= 2 })
    }
    @Test fun aHillIsTheSameWhileSwipingFar() {
        val a = NativityPoint.Layer().apply { texture = 7; y = 1100f; x0 = -4244.0005f; x1 = -2000f }
        val b = NativityPoint.Layer().apply { texture = 7; y = 1100f; x0 = -4100f; x1 = -1856f }
        assertTrue(a.sameAs(b))
        assertFalse(a.sameAs(b.apply { y = 1101f }))
    }
}
