package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams

/**
 * Pure geometry for the plume quad in TILE-LOCAL model space: origin = bottom-left of the layer tile,
 * x in [0,tileW], y in [0,tileH]. The tile's own MVP (S x T(tile), as read back after layerDraw)
 * places the quad, so tile origin is deliberately NOT part of these functions.
 */
object Uniforms {
    /** Half-width of the base column as a fraction of the tile width, before [Placement.scale]. */
    private const val BASE_HALF = 0.03f
    /** The column's half-width at the top relative to the base. */
    const val TOP_WIDEN = 2.5f
    /** Extra reach, as a fraction of plume height, toward the drift side at |lean| = 1. */
    private const val LEAN_REACH = 0.45f
    /** Max centre wobble as a fraction of quad width per unit turbulence (shader: 0.5 * 0.5). */
    const val WOBBLE = 0.25f
    private const val MARGIN = 0.1f // of the top half-width, each side

    private fun baseHalf(tileW: Float, pl: Placement, p: SmokeParams) =
        BASE_HALF * tileW * pl.scale * (0.8f + 0.4f * p.thickness.coerceIn(0f, 1f))

    private fun plumeHeight(skyH: Float, p: SmokeParams) =
        maxOf(p.height.coerceIn(0f, 1f / 3f) * skyH, 1e-4f)

    private fun reach(h: Float, p: SmokeParams) = Math.abs(p.lean.coerceIn(-1f, 1f)) * LEAN_REACH * h

    private fun width(tileW: Float, pl: Placement, p: SmokeParams, h: Float): Float {
        val hw = baseHalf(tileW, pl, p) * TOP_WIDEN
        val w0 = 2f * hw * (1f + MARGIN) + reach(h, p)
        val t = p.turbulence.coerceIn(0f, 1f)
        return w0 / (1f - 2f * WOBBLE * t) // pad both sides by WOBBLE*t*W so wobble never hits the edge
    }

    /**
     * Writes x0, y0, x1, y1 into [out] (tile-local). Chimney base at (pl.x*tileW, pl.y*tileH).
     * [skyH] is the visible sky height in model units (caller: 2 / |mvp[5]|); height is capped at a
     * third of it. Lean extends the quad toward the drift side (with turbulence > 0 the other edge also moves slightly, since padding scales with width). Padded so alpha is ~0 at every
     * edge. No allocation.
     */
    fun quadRect(tileW: Float, tileH: Float, skyH: Float, pl: Placement, p: SmokeParams, out: FloatArray) {
        val cx = pl.x * tileW
        val by = pl.y * tileH
        val h = plumeHeight(skyH, p)
        val w = width(tileW, pl, p, h)
        val hw = baseHalf(tileW, pl, p) * TOP_WIDEN
        val pad = WOBBLE * p.turbulence.coerceIn(0f, 1f) * w + MARGIN * hw
        if (p.lean > 0f) { out[0] = cx - hw - pad; out[2] = out[0] + w } else { out[2] = cx + hw + pad; out[0] = out[2] - w }
        out[1] = by; out[3] = by + h
    }

    fun quadRect(tileW: Float, tileH: Float, skyH: Float, pl: Placement, p: SmokeParams): FloatArray =
        FloatArray(4).also { quadRect(tileW, tileH, skyH, pl, p, it) }

    /**
     * Writes [centreU, halfWidthU(base), signed leanSpanU] into [out]: base column centre, base
     * half-width and top bend, as fractions of the quad width ([rect] from [quadRect]). No allocation.
     */
    fun baseColumn(tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray, out: FloatArray) {
        val w = rect[2] - rect[0]
        val cx = pl.x * tileW
        val span = reach(rect[3] - rect[1], p)
        out[0] = (cx - rect[0]) / w
        out[1] = baseHalf(tileW, pl, p) / w
        out[2] = (if (p.lean >= 0f) span else -span) / w
    }

    fun baseColumn(tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray): FloatArray =
        FloatArray(3).also { baseColumn(tileW, pl, p, rect, it) }
}
