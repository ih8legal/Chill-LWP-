package io.github.ih8legal.chillcabin.hooks

import kotlin.math.abs

/**
 * Finds the two draw moments of the nativity inside the renderer's layer loop (anchors.md 2d), from
 * the calls the module hooks: `layerBind(layer, …)` once per layer, before it draws, and
 * `layerDraw(x, y, loc)` once per tile.
 *
 * - STAR: before layer 0, so the star is in the sky, behind the mountains.
 * - SCENE: before the first layer in front of the hill the nativity stands on, so it is in front of
 *   that hill and its trees and behind every nearer hill.
 *
 * Also keeps the hill's tile positions of the current frame. Pure logic, one per renderer.
 */
class NativityPoint {
    enum class Moment { NONE, STAR, SCENE }

    private val xs = FloatArray(4)
    private var count = 0
    private var onHill = false
    private var starDone = false
    private var sceneDone = false
    private var layer = -1
    private var curNear = -1
    private var curNearY = Float.NaN

    /** The nearest (highest) layer of the last whole frame and the y its tiles were drawn at; -1 / NaN before that. */
    var nearLayer = -1
        private set
    var nearY = Float.NaN
        private set

    /** The hill's tile width in the app's units and the y of its top edge, this frame; NaN when unknown. */
    val hillWidth: Float get() = if (count >= 2) xs[1] - xs[0] else Float.NaN
    var hillY = Float.NaN
        private set

    fun frameStart() {
        count = 0
        onHill = false
        starDone = false
        sceneDone = false
        layer = -1
        if (curNear >= 0) { nearLayer = curNear; nearY = curNearY }
        curNear = -1
    }

    /** [hill]: the layer the nativity stands on, or -1 when the scene has none. */
    fun onLayerBind(layer: Int, hill: Int): Moment {
        onHill = false
        this.layer = layer
        if (hill < 1) return Moment.NONE
        if (layer == 0 && !starDone) {
            starDone = true
            return Moment.STAR
        }
        if (layer == hill) {
            onHill = true
            count = 0
        } else if (layer > hill && !sceneDone && count >= 2) {
            sceneDone = true
            return Moment.SCENE
        }
        return Moment.NONE
    }

    /** True while the hill's own tiles are being drawn. */
    fun onLayerDraw(x: Float, y: Float): Boolean {
        if (layer >= curNear) { curNear = layer; curNearY = y }
        if (!onHill || count >= xs.size) return false
        hillY = y
        xs[count++] = x
        return true
    }

    /**
     * Screen x fraction of the point [frac] across the hill's tile, for a screen [worldW] wide in the
     * app's units, on the tile copy nearest to [restX]. NaN until two tiles were seen this frame.
     */
    fun screenX(frac: Float, worldW: Float, restX: Float): Float {
        if (count < 2 || !(worldW > 0f)) return Float.NaN
        val w = xs[1] - xs[0]
        if (!(w > 0f)) return Float.NaN
        var best = Float.NaN
        for (k in 0 until count) {
            val s = (xs[k] + frac * w) / worldW
            if (best.isNaN() || abs(s - restX) < abs(best - restX)) best = s
        }
        return best
    }
}
