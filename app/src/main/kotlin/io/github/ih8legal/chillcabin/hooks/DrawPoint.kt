package io.github.ih8legal.chillcabin.hooks

/**
 * Finds the plume's draw point inside the renderer's layer loop (anchors.md 2d) from the two calls
 * the module can hook: `layerBind(layer, …)` once per layer and `layerDraw(x, y, loc)` once per tile.
 * One instance per app renderer, used only on that renderer's GL thread.
 *
 * The point is "after the last tile of the nearest layer, before that layer's trees". How to see it
 * depends on the app version:
 * - 2.1.2 draws all tiles of a layer in one method and skips the ones off screen, so the number of
 *   layerDraw calls changes while swiping. [onTiles] is fed after that method.
 * - 1.2.7.6 has no such method and always calls layerDraw four times for a layer above 0 (once for
 *   layer 0): [onLayerDraw] counts to the 4th.
 *
 * The nearest layer is the highest layer index bound in the previous frame (a skipped layer is never
 * bound, so this follows the app even if its layer count changes); with no previous frame it is
 * `tableLayers - 1` from anchors.md 2d. A scene change forgets the observed count.
 */
class DrawPoint {
    private var prevMax = -1
    private var curMax = -1
    private var armed = false
    private var expected = 0
    private var seen = 0
    private var firedThisFrame = false
    private var armedThisFrame = false
    private var missedFrames = 0
    private var firstX = Float.NaN
    private var secondX = Float.NaN

    /** Layer index the plume is drawn after, as of the current frame (-1 if unknown). */
    var nearLayer: Int = -1
        private set

    /** True when the nearest layer has come up in many frames without its tiles: the app draws them some new way. */
    val lost: Boolean get() = missedFrames >= LOST_AFTER

    fun frameStart() {
        if (armedThisFrame) missedFrames = if (firedThisFrame) 0 else missedFrames + 1
        armedThisFrame = false
        if (curMax >= 0) prevMax = curMax
        curMax = -1
        armed = false
        firedThisFrame = false
    }

    fun sceneChanged() {
        prevMax = -1
        curMax = -1
        armed = false
    }

    /** [eligible]: the current scene has a placement (a tree scene). [tableLayers]: anchors.md 2d layer count. */
    fun onLayerBind(layer: Int, eligible: Boolean, tableLayers: Int) {
        if (layer > curMax) curMax = layer
        armed = false
        if (!eligible || firedThisFrame) return
        nearLayer = if (prevMax >= 1) prevMax else tableLayers - 1
        if (layer != nearLayer || layer < 0) return
        armed = true
        armedThisFrame = true
        expected = if (layer > 0) 4 else 1
        seen = 0
    }

    /** Returns true exactly once per frame: right after the last tile of the nearest layer. */
    fun onLayerDraw(x: Float): Boolean {
        if (!armed) return false
        when (seen++) { 0 -> firstX = x; 1 -> secondX = x }
        if (seen < expected) return false
        armed = false
        firedThisFrame = true
        tileWidth = if (expected > 1) secondX - firstX else Float.NaN
        return true
    }

    /**
     * After the app drew all tiles of a layer at once, [w] apart. Returns true exactly once per frame,
     * for the nearest layer.
     */
    fun onTiles(w: Float): Boolean {
        if (!armed || !w.isFinite() || w <= 0f) return false
        armed = false
        firedThisFrame = true
        tileWidth = w
        return true
    }

    /** Distance between two copies of the nearest layer's tile, as of the last firing; NaN before it. */
    var tileWidth: Float = Float.NaN
        private set

    private companion object { const val LOST_AFTER = 300 }
}
