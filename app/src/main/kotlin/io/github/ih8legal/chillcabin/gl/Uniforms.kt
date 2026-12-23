package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams

/**
 * Pure geometry for the plume quad in TILE-LOCAL model space: x in [0,tileW] across the layer tile.
 * In the app tile-local y = 0 is the TOP edge of the hill image and +y points DOWN the screen, so the
 * caller passes the base's local y (TileMath.localYForScreenFraction) and the local direction that
 * points up the screen ([up] = sign(mvp[5]), −1 in the app). The tile's own MVP (S x T(tile), as read
 * back after layerDraw) places the quad, so tile origin is deliberately NOT part of these functions.
 */
object Uniforms {
    /**
     * Half-width of the base column as a fraction of the tile width, before [Placement.scale]. In
     * portrait the near tile is as wide as the screen is tall (dk0.b0), so 0.0075 is ~20 px each
     * side on a 2244 px phone: a thin wisp (v6 used 0.03, a ~250 px pillar on the device).
     */
    private const val BASE_HALF = 0.0075f
    /** Extra reach, as a fraction of plume height, toward the drift side at |lean| = 1 (uBase.z). */
    const val LEAN_REACH = 0.5f
    /** Snow widens the column by this much (x1.35): snowy air makes the plume look fuller. */
    const val SNOW_WIDEN = 0.35f
    /** Swirl strength passed to the shader (uP.z): calm air still curls (0.55), a gale is ragged (1). */
    fun swirl(turbulence: Float): Float = 0.55f + 0.45f * turbulence.coerceIn(0f, 1f)

    private fun baseHalf(tileW: Float, pl: Placement, p: SmokeParams) =
        BASE_HALF * tileW * pl.scale * (0.8f + 0.4f * p.thickness.coerceIn(0f, 1f)) *
            (1f + SNOW_WIDEN * p.snow.coerceIn(0f, 1f))

    private fun plumeHeight(skyH: Float, p: SmokeParams) =
        maxOf(p.height.coerceIn(0f, 1f / 3f) * skyH, 1e-4f)

    private fun reach(h: Float, p: SmokeParams) = Math.abs(p.lean.coerceIn(-1f, 1f)) * LEAN_REACH * h

    /**
     * Half-width of the quad around the lean-bent column: the worst case of the shader's own bounds
     * (every noise at 0 or 1). The column is 0.8 * 6.5 = 5.2 base half-widths at the top, its alpha
     * reaches 0 at 1 / 0.65 of that, and the centre swings by up to 0.09 swirl of the height.
     */
    private fun halfExtent(bh: Float, h: Float, p: SmokeParams): Float =
        bh * 5.2f * (1f / 0.65f + 0.05f) + 0.09f * swirl(p.turbulence) * h

    /**
     * Writes x0, y0, x1, y1 into [out] (tile-local). Chimney base at (pl.x*tileW, [baseY]); y0 is
     * always the base and y1 the top (y1 = baseY + up·h), so y1 < y0 when [up] = −1. The shader maps
     * y0 → uv.y 0 and y1 → uv.y 1 either way (uRect.w is signed) and culling is off in the app.
     * [skyH] is the visible sky height in model units (caller: 2 / |mvp[5]|); height is capped at a
     * third of it. Lean extends the quad toward the drift side. Padded so alpha is 0 at
     * every edge. No allocation.
     */
    fun quadRect(tileW: Float, baseY: Float, up: Float, skyH: Float, pl: Placement, p: SmokeParams, out: FloatArray) {
        val cx = pl.x * tileW
        val by = baseY
        val h = plumeHeight(skyH, p)
        val half = halfExtent(baseHalf(tileW, pl, p), h, p)
        val w = 2f * half + reach(h, p)
        if (p.lean > 0f) { out[0] = cx - half; out[2] = out[0] + w } else { out[2] = cx + half; out[0] = out[2] - w }
        out[1] = by; out[3] = by + (if (up < 0f) -h else h)
    }

    fun quadRect(tileW: Float, baseY: Float, up: Float, skyH: Float, pl: Placement, p: SmokeParams): FloatArray =
        FloatArray(4).also { quadRect(tileW, baseY, up, skyH, pl, p, it) }

    /**
     * Writes [centreU, halfWidthU(base), signed leanSpanU, aspect] into [out]: base column centre,
     * base half-width and top bend as fractions of the quad width ([rect] from [quadRect]), and the
     * quad's width / height so the shader's noise is laid out in plume heights. No allocation.
     */
    fun baseColumn(tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray, out: FloatArray) {
        val w = rect[2] - rect[0]
        val cx = pl.x * tileW
        val span = reach(Math.abs(rect[3] - rect[1]), p)
        out[0] = (cx - rect[0]) / w
        out[1] = baseHalf(tileW, pl, p) / w
        out[2] = (if (p.lean >= 0f) span else -span) / w
        out[3] = w / maxOf(Math.abs(rect[3] - rect[1]), 1e-6f)
    }

    fun baseColumn(tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray): FloatArray =
        FloatArray(4).also { baseColumn(tileW, pl, p, rect, it) }
}
