package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams

/**
 * Pure geometry for the plume quad, in the near hill layer's model space (the space the layerDraw
 * MVP maps to clip; anchors.md 2c-2d). Units are the layer's own.
 */
object Uniforms {
    /** Half-width of the base column as a fraction of the tile width, before [Placement.scale]. */
    private const val BASE_HALF = 0.03f
    /** The column's half-width at the top relative to the base. */
    const val TOP_WIDEN = 2.5f
    /** Extra reach, as a fraction of plume height, toward the drift side at |lean| = 1. */
    private const val LEAN_REACH = 0.45f

    private fun baseHalf(tileW: Float, pl: Placement, p: SmokeParams) =
        BASE_HALF * tileW * pl.scale * (0.8f + 0.4f * p.thickness.coerceIn(0f, 1f))

    private fun plumeHeight(skyH: Float, p: SmokeParams) =
        maxOf(p.height.coerceIn(0f, 1f / 3f) * skyH, 1e-4f)

    /**
     * Returns x0, y0, x1, y1 of the quad in model space for the plume on the tile whose origin is
     * ([tileX], [tileY]) (layerDraw's x and y), width [tileW] and height [tileH].
     * [skyH] is the visible sky height in model units (caller: 2 / |mvp[5]|). Height is capped at a
     * third of it. Lean widens the quad on the drift side only. Never NaN, never degenerate.
     */
    fun quadRect(
        tileX: Float, tileY: Float, tileW: Float, tileH: Float, skyH: Float,
        pl: Placement, p: SmokeParams,
    ): FloatArray {
        val cx = tileX + pl.x * tileW
        val by = tileY + pl.y * tileH
        val hw = baseHalf(tileW, pl, p) * TOP_WIDEN
        val h = plumeHeight(skyH, p)
        val lean = p.lean.coerceIn(-1f, 1f)
        val reach = Math.abs(lean) * LEAN_REACH * h
        var x0 = cx - hw; var x1 = cx + hw
        if (lean > 0f) x1 += reach else x0 -= reach
        return floatArrayOf(x0, by, x1, by + h)
    }

    /**
     * Returns [centreU, halfWidthU, leanSpanU]: base column centre and half-width, and how far the
     * top bends, all as fractions of the quad width ([rect] from [quadRect]).
     */
    fun baseColumn(tileX: Float, tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray): FloatArray {
        val w = rect[2] - rect[0]
        val cx = tileX + pl.x * tileW
        val span = Math.abs(p.lean.coerceIn(-1f, 1f)) * LEAN_REACH * (rect[3] - rect[1])
        val signed = if (p.lean >= 0f) span else -span
        return floatArrayOf((cx - rect[0]) / w, baseHalf(tileW, pl, p) / w, signed / w)
    }
}
