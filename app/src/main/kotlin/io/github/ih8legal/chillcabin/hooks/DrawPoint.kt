package io.github.ih8legal.chillcabin.hooks

/**
 * Finds the plume's draw point inside the renderer's layer loop (anchors.md 2d) from the two calls
 * the module can hook: `layerBind(layer, …)` once per layer and `layerDraw(x, y, loc)` once per tile.
 * One instance per app renderer, used only on that renderer's GL thread.
 *
 * The point is "after the last layerDraw of the nearest layer, before that layer's trees": four
 * tiles for any layer above 0 (layer 0 draws one), so for every tree scene, Fuji Lake included
 * (its nearest layer is 1, which also draws four tiles), it is the 4th draw.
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
    private val xs = FloatArray(4)
    private var count = 0

    /** Layer index the plume is drawn after, as of the current frame (-1 if unknown). */
    var nearLayer: Int = -1
        private set

    fun frameStart() {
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
        expected = if (layer > 0) 4 else 1
        seen = 0
    }

    /** Returns true exactly once per frame: right after the last tile of the nearest layer. */
    fun onLayerDraw(x: Float): Boolean {
        if (!armed) return false
        xs[seen++] = x
        if (seen < expected) return false
        armed = false
        firedThisFrame = true
        count = seen
        return true
    }

    /** Tiles recorded at the last firing; their x origins come from [tileX]. */
    val tileCount: Int get() = count

    fun tileX(k: Int): Float = xs[k]

    /** Tile width w = x(2nd) − x(1st) (anchors.md 2d); NaN until a 4-tile firing. */
    val tileWidth: Float get() = if (count >= 2) xs[1] - xs[0] else Float.NaN
}
