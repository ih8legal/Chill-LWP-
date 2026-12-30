package io.github.ih8legal.chillcabin.hooks

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pure maths on the tile MVP read back at the draw point (anchors.md 2d: `S × T(tileX, tileY)`,
 * column-major, as uploaded by layerDraw). Assumes an affine (ortho) projection but divides by w
 * where it matters.
 */
object TileMath {
    /**
     * Tile-local y of the point that lands at screen fraction [f] from the TOP (0 = top, 1 = bottom),
     * for [io.github.ih8legal.chillcabin.model.Placement.y]. The app's projection is
     * orthoM(0, I, J, 0, …) (vb0.asm 0x021b) so world y grows DOWN the screen and m5 < 0; with an
     * ortho MVP (w = 1) clip_y = m5·y + m13 and clip_y = 1 − 2f, hence
     *
     *     y = (1 − 2f − m13) / m5
     *
     * NaN when the matrix is degenerate.
     */
    fun localYForScreenFraction(mvp: FloatArray, f: Float): Float {
        if (mvp.size < 16) return Float.NaN
        val m5 = mvp[5]
        if (!m5.isFinite() || abs(m5) < 1e-9f) return Float.NaN
        val y = (1f - 2f * f - mvp[13]) / m5
        return if (y.isFinite()) y else Float.NaN
    }

    /** Tile-local direction (+1 or −1) that moves toward the TOP of the screen: sign(m5); −1 in the app. */
    fun up(mvp: FloatArray): Float = if (mvp[5] < 0f) -1f else 1f

    /** out = src × T(dx, 0, 0): the MVP of the neighbouring tile whose origin is dx further right. In-place safe. */
    fun shift(src: FloatArray, dx: Float, out: FloatArray) {
        val c12 = src[12] + src[0] * dx
        val c13 = src[13] + src[1] * dx
        val c14 = src[14] + src[2] * dx
        val c15 = src[15] + src[3] * dx
        if (out !== src) System.arraycopy(src, 0, out, 0, 12)
        out[12] = c12; out[13] = c13; out[14] = c14; out[15] = c15
    }

    /** Clip-space x (after w divide) of local point (localX, 0). */
    fun clipX(mvp: FloatArray, localX: Float): Float {
        val w = mvp[3] * localX + mvp[15]
        val x = mvp[0] * localX + mvp[12]
        return if (abs(w) < 1e-9f) Float.NaN else x / w
    }

    /** Screen fraction from the LEFT (0 = left edge, 1 = right edge) of local point (localX, 0). */
    fun screenXFraction(mvp: FloatArray, localX: Float): Float = (clipX(mvp, localX) + 1f) / 2f

    /**
     * How far from the middle of the screen, in clip units, a plume's root can be and still show: the
     * margin covers the lean (≤ 0.45 × a third of the sky height, see Uniforms) and the column width.
     */
    private fun reach(mvp: FloatArray, tileW: Float): Float {
        val m5 = abs(mvp[5])
        val lean = if (m5 < 1e-6f) 1f else 0.5f * abs(mvp[0]) / m5
        return 1f + lean + 0.15f * abs(mvp[0] * tileW)
    }

    /**
     * The hill repeats every [tileW]. Counting copies from the tile of [mvp] (0; right is positive): the
     * first one whose plume, rooted at [fracX] of the tile, can reach the screen. One upright phone screen
     * has one or two, a wide one several. See [lastCopy]; first > last means none.
     */
    fun firstCopy(mvp: FloatArray, tileW: Float, fracX: Float): Int = copy(mvp, tileW, fracX, -1f)

    fun lastCopy(mvp: FloatArray, tileW: Float, fracX: Float): Int = copy(mvp, tileW, fracX, 1f)

    private fun copy(mvp: FloatArray, tileW: Float, fracX: Float, side: Float): Int {
        val step = mvp[0] * tileW
        val x = clipX(mvp, fracX * tileW)
        if (!x.isFinite() || !step.isFinite() || step < 1e-3f) return if (side < 0f) 0 else -1
        val k = (side * reach(mvp, tileW) - x) / step
        return (if (side < 0f) ceil(k) else floor(k)).coerceIn(-MAX_COPIES, MAX_COPIES).toInt()
    }

    private const val MAX_COPIES = 16f
}
