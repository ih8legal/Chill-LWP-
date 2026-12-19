package io.github.ih8legal.chillcabin.hooks

import kotlin.math.abs

/**
 * Pure maths on the tile MVP read back at the draw point (anchors.md 2d: `S × T(tileX, tileY)`,
 * column-major, as uploaded by layerDraw). Assumes an affine (ortho) projection but divides by w
 * where it matters.
 */
object TileMath {
    /**
     * Tile height for [io.github.ih8legal.chillcabin.model.Placement.y] (anchors.md 3 fallback; the
     * real layer height is not passed to any method). Defined as the model-space distance from the
     * tile's base (local y = 0) up to the top edge of the viewport:
     *
     *     tileH = (sign(m5) − m13) / m5
     *
     * where clip_y(local y) = m5·y + m13. So Placement.y is a fraction of the span from the layer's
     * base to the top of the screen. NaN when the matrix is degenerate or the base is above the top.
     */
    fun tileHeight(mvp: FloatArray): Float {
        if (mvp.size < 16) return Float.NaN
        val m5 = mvp[5]
        if (abs(m5) < 1e-6f || !m5.isFinite()) return Float.NaN
        val top = if (m5 > 0f) 1f else -1f
        val h = (top - mvp[13]) / m5
        return if (h.isFinite() && h > 0f) h else Float.NaN
    }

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

    /**
     * Whether a plume rooted at [fracX] of this tile can reach the screen. The margin covers the lean
     * (≤ 0.45 × a third of the sky height, see Uniforms) and the column width, with room to spare.
     */
    fun tileVisible(mvp: FloatArray, tileW: Float, fracX: Float): Boolean {
        val cx = clipX(mvp, fracX * tileW)
        if (!cx.isFinite()) return false
        val m5 = abs(mvp[5])
        val lean = if (m5 < 1e-6f) 1f else 0.5f * abs(mvp[0]) / m5
        val column = 0.15f * abs(mvp[0] * tileW)
        return abs(cx) <= 1f + lean + column
    }
}
