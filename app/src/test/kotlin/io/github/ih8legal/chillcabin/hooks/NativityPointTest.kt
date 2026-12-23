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
            else for (k in -1..2) assertEquals(l == hill, p.onLayerDraw(x + k * w, 1000f + 100f * l))
            m
        }
    }

    @Test fun starBeforeTheMountainsSceneBehindTheNearerHills() {
        repeat(2) { assertEquals(listOf(STAR, NONE, SCENE, NONE, NONE), frame(listOf(0, 1, 2, 3, 4), 1)) }
        assertEquals(listOf(STAR, NONE, NONE, SCENE, NONE), frame(listOf(0, 1, 2, 3, 4), 2))
        assertEquals("a skipped layer", listOf(STAR, NONE, SCENE, NONE), frame(listOf(0, 2, 3, 4), 2))
    }
    @Test fun nothingWithoutAHill() {
        assertEquals(List(6) { NONE }, frame(listOf(0, 1, 2, 3, 4, 5), -1))
    }
    @Test fun screenXAtTheDefaultScroll() {
        frame(listOf(0, 1, 2), 1)
        assertEquals(0.233f, p.screenX(0.380f, 1008f, 0.233f), 0.002f)
    }
    @Test fun followsTheScrollAndPicksTheVisibleCopy() {
        // Scrolled by a third of a screen, and by nearly a whole tile (the origin wraps into (-w, 0]).
        frame(listOf(0, 1, 2), 1, x = -618f + 336f)
        assertEquals(0.233f + 0.333f, p.screenX(0.380f, 1008f, 0.233f), 0.003f)
        frame(listOf(0, 1, 2), 1, x = -618f + 2200f - 2244f)
        assertEquals("the copy next to the screen", 0.233f - 44f / 1008f, p.screenX(0.380f, 1008f, 0.233f), 0.003f)
    }
    @Test fun nanUntilKnown() {
        p.frameStart()
        assertTrue(p.screenX(0.38f, 1008f, 0.2f).isNaN())
        frame(listOf(0, 1, 2), 1)
        assertTrue(p.screenX(0.38f, 0f, 0.2f).isNaN())
    }
    @Test fun remembersTheHillAndTheNearestLayer() {
        frame(listOf(0, 1, 2, 3, 4), 1)
        assertEquals(2244f, p.hillWidth, 0.01f); assertEquals(1100f, p.hillY, 0f)
        assertEquals("not known before a whole frame", -1, p.nearLayer)
        frame(listOf(0, 1, 2, 3, 4), 1)
        assertEquals(4, p.nearLayer); assertEquals(1400f, p.nearY, 0f)
    }
}
