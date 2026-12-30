package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test

/**
 * Mirrors the renderer's layer loop (anchors.md 2d). 1.2.7.6: layer 0 draws one tile, every other layer
 * four. 2.1.2: one call draws all tiles of a layer ([tilesFrame]).
 */
class DrawPointTest {
    /** Runs one frame of [layers] layers; returns how many times the draw point fired. */
    private fun frame(dp: DrawPoint, layers: Int, eligible: Boolean = true, table: Int = 5, x0: Float = -3f, w: Float = 10f): Int {
        dp.frameStart()
        var fired = 0
        for (i in 0 until layers) {
            dp.onLayerBind(i, eligible, table)
            val n = if (i == 0) 1 else 4
            for (k in 0 until n) if (dp.onLayerDraw(x0 + (k - 1) * w)) fired++
        }
        return fired
    }

    @Test fun firesOnceAfterFourthDrawOfNearestLayer() {
        val dp = DrawPoint()
        dp.frameStart()
        for (i in 0 until 4) { dp.onLayerBind(i, true, 5); repeat(if (i == 0) 1 else 4) { assertFalse(dp.onLayerDraw(0f)) } }
        dp.onLayerBind(4, true, 5)
        assertFalse(dp.onLayerDraw(-13f)); assertFalse(dp.onLayerDraw(-3f)); assertFalse(dp.onLayerDraw(7f))
        assertTrue(dp.onLayerDraw(17f))
        assertEquals(10f, dp.tileWidth, 1e-6f)
    }

    /** Runs one 2.1.2 frame; returns how many times the draw point fired. */
    private fun tilesFrame(dp: DrawPoint, layers: Int = 5, w: Float = 10f): Int {
        dp.frameStart()
        return (0 until layers).count { dp.onLayerBind(it, true, 5); it > 0 && dp.onTiles(w) }
    }

    @Test fun tilesOfTheNearestLayerFireOnce() {
        val dp = DrawPoint()
        repeat(3) { assertEquals(1, tilesFrame(dp)) }
        assertEquals(4, dp.nearLayer)
        assertEquals(10f, dp.tileWidth, 0f)
    }

    @Test fun tilesNeedAWidth() {
        val dp = DrawPoint()
        dp.frameStart(); dp.onLayerBind(4, true, 5)
        assertFalse(dp.onTiles(Float.NaN)); assertFalse(dp.onTiles(0f))
        assertTrue(dp.onTiles(10f)); assertFalse(dp.onTiles(10f))
    }

    @Test fun lostAfterManyFramesWithoutTiles() {
        val dp = DrawPoint()
        // 2.1.2 seen through the 1.2.7.6 rule: off-screen tiles are skipped, so a 4th draw never comes.
        repeat(301) {
            assertFalse(dp.lost)
            dp.frameStart()
            for (i in 0 until 5) { dp.onLayerBind(i, true, 5); repeat(2) { k -> assertFalse(dp.onLayerDraw(k * 10f)) } }
        }
        dp.frameStart()
        assertTrue(dp.lost)
        tilesFrame(dp); dp.frameStart()
        assertFalse(dp.lost)
    }

    @Test fun notLostInAnotherScene() {
        val dp = DrawPoint()
        repeat(400) { frame(dp, 5, eligible = false) }
        assertFalse(dp.lost)
    }

    @Test fun everyFrameFiresExactlyOnce() {
        val dp = DrawPoint()
        repeat(5) { assertEquals(1, frame(dp, 5)) }
    }

    @Test fun notEligibleNeverFires() {
        val dp = DrawPoint()
        repeat(3) { assertEquals(0, frame(dp, 5, eligible = false)) }
    }

    @Test fun fujiLakeTwoLayersUsesLayerOne() {
        val dp = DrawPoint()
        assertEquals(1, frame(dp, 2, table = 2))
        assertEquals(1, dp.nearLayer)
    }

    @Test fun observedLayerCountOverridesTable() {
        val dp = DrawPoint()
        // Table says 5 but the app only bound 2 layers: the first frame misses, later frames use layer 1.
        assertEquals(0, frame(dp, 2, table = 5))
        assertEquals(1, frame(dp, 2, table = 5))
        assertEquals(1, dp.nearLayer)
    }

    @Test fun sceneChangeForgetsObservedCount() {
        val dp = DrawPoint()
        frame(dp, 2, table = 2)
        dp.sceneChanged()
        assertEquals(1, frame(dp, 5, table = 5))
        assertEquals(4, dp.nearLayer)
    }

    @Test fun anotherBindDisarms() {
        val dp = DrawPoint()
        dp.frameStart()
        dp.onLayerBind(4, true, 5)
        assertFalse(dp.onLayerDraw(0f)); assertFalse(dp.onLayerDraw(1f))
        dp.onLayerBind(3, true, 5)
        assertFalse(dp.onLayerDraw(2f)); assertFalse(dp.onLayerDraw(3f)); assertFalse(dp.onLayerDraw(4f))
    }

    @Test fun nearLayerBoundTwiceStillFiresOnce() {
        val dp = DrawPoint()
        dp.frameStart()
        var fired = 0
        repeat(2) { dp.onLayerBind(4, true, 5); repeat(4) { if (dp.onLayerDraw(it.toFloat())) fired++ } }
        assertEquals(1, fired)
    }

    @Test fun drawsOutsideArmedLayerIgnored() {
        val dp = DrawPoint()
        dp.frameStart()
        repeat(10) { assertFalse(dp.onLayerDraw(0f)) }
    }

    @Test fun tileWidthNaNBeforeFiring() {
        assertTrue(DrawPoint().tileWidth.isNaN())
    }
}
