package io.github.ih8legal.chillcabin.hooks

import kotlin.math.abs

/**
 * Finds the two draw moments of the nativity inside the renderer's layer loop (anchors.md 2d), from
 * the calls the module hooks: `layerBind(layer, …)` once per layer, before it draws, and
 * `layerTiles(x, y, width, loc)` once per layer (2.1.2) or `layerDraw(x, y, loc)` once per tile (1.2.7.6).
 *
 * - STAR: before layer 0, so the star is in the sky, behind the mountains.
 * - SCENE: before the first layer in front of the hill the nativity stands on, so it is in front of
 *   that hill and its trees and behind every nearer hill.
 *
 * Also keeps where every layer's tiles were drawn. Pure logic, one per renderer.
 */
class NativityPoint {
    enum class Moment { NONE, STAR, SCENE }

    /** One layer as drawn: the texture of its picture, the top of its tiles, the first two tiles' x. */
    class Layer {
        var texture = 0
        var y = Float.NaN
        var x0 = Float.NaN
        var x1 = Float.NaN
        var tiles = 0
        val width: Float get() = x1 - x0

        /** Same picture at the same place. The width is a difference of scroll positions: its last digits wobble. */
        fun sameAs(o: Layer) = texture == o.texture && y == o.y && abs(width - o.width) < 0.5f

        fun copyFrom(o: Layer) { texture = o.texture; y = o.y; x0 = o.x0; x1 = o.x1; tiles = o.tiles }
    }

    private var now = Array(MAX) { Layer() }
    private var before = Array(MAX) { Layer() }
    private var layer = -1
    private var starDone = false
    private var sceneDone = false

    /** Layers of the last whole frame, by index; an entry with fewer than two tiles was not drawn as a hill. */
    val lastFrame: List<Layer> get() = before.asList()

    fun frameStart() {
        val t = before; before = now; now = t
        for (l in now) { l.tiles = 0; l.texture = 0; l.y = Float.NaN; l.x0 = Float.NaN; l.x1 = Float.NaN }
        layer = -1
        starDone = false
        sceneDone = false
    }

    /** [hill]: the layer the nativity stands on, or -1 while it has no place (only STAR is reported then). */
    fun onLayerBind(layer: Int, hill: Int): Moment {
        this.layer = layer
        if (layer == 0 && !starDone) {
            starDone = true
            return Moment.STAR
        }
        if (hill in 1 until layer && !sceneDone && now[hill].tiles >= 2) {
            sceneDone = true
            return Moment.SCENE
        }
        return Moment.NONE
    }

    /** True for the first tile of a layer above 0: the moment to say which [texture] it is, with [onTexture]. */
    fun onLayerDraw(x: Float, y: Float): Boolean {
        if (layer !in 1 until MAX) return false
        val l = now[layer]
        when (l.tiles++) {
            0 -> { l.x0 = x; l.y = y; return true }
            1 -> l.x1 = x
        }
        return false
    }

    /**
     * The same for an app that draws all visible tiles of a layer in one call (2.1.2): the tile at [x],
     * wrapped to -[w]..0, repeats every [w]. Noted as the older app draws them, from the copy left of it.
     */
    fun onTiles(x: Float, y: Float, w: Float): Boolean {
        if (layer !in 1 until MAX || !(w > 0f)) return false
        val l = now[layer]
        if (l.tiles > 0) return false
        l.x0 = x - w; l.x1 = x; l.y = y; l.tiles = 4
        return true
    }

    fun onTexture(texture: Int) { if (layer in 1 until MAX) now[layer].texture = texture }

    /**
     * Screen x fraction, this frame, of the point [frac] across [hill]'s tile, for a screen [worldW]
     * wide in the app's units, on the tile copy nearest to [restX]. NaN until two tiles were seen.
     */
    fun screenX(hill: Int, frac: Float, worldW: Float, restX: Float): Float {
        val l = now.getOrNull(hill) ?: return Float.NaN
        val w = l.width
        if (l.tiles < 2 || !(w > 0f) || !(worldW > 0f)) return Float.NaN
        var best = Float.NaN
        for (k in 0..3) { // four in a row cover the screen, with one to spare on the left
            val s = (l.x0 + (k + frac) * w) / worldW
            if (best.isNaN() || abs(s - restX) < abs(best - restX)) best = s
        }
        return best
    }

    companion object {
        const val MAX = 8
    }
}
