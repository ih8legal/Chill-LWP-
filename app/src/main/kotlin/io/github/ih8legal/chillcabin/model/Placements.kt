package io.github.ih8legal.chillcabin.model

/**
 * Where the chimney sits, in terms of what the hook has at the draw point
 * (anchors.md 2d: after the last tile of the nearest tree layer H-1, before its trees).
 *
 * - [x]: fraction across that layer's tile, 0 = left edge of one tile, 1 = right edge. The tile origin
 *   and width w come from the layerDraw x arguments (anchors.md 2d); the chimney is at origin + x*w,
 *   repeated on every tile.
 * - [y]: the chimney base's position as a fraction of SCREEN HEIGHT FROM THE TOP (0 = top,
 *   1 = bottom), chosen so the base hides behind the nearest trees. Converted to tile-local y at the
 *   draw point with TileMath.localYForScreenFraction (the app's world y grows down the screen).
 * - [depth]: parallax factor of that nearest tree layer (anchors.md 3: 0.25 + 0.1*i, i = H-1),
 *   kept for reference/fallback when the MVP readback is unavailable.
 * - [scale]: plume width multiplier, 1 = default.
 */
data class Placement(val x: Float, val y: Float, val depth: Float, val scale: Float)

object Placements {
    // Constructed once: forScene runs on every layerBind. First guesses — tune from device screenshots.
    // x: in portrait the near tile is J (screen HEIGHT) wide (dk0.b0) and at the default scroll its
    // origin is -N0 (N0 = (J - I)/2 for scenes 0/10, 0.15 J for 1, 0.1 J for 2). On a 1008x2244 phone
    // (tile = 2.226 screen widths) these land the chimney at screen x ~0.72-0.75; the other tile copies
    // are 2.2 screens away, off-screen. Scene 0 is set from the device screenshot (origin -0.625 W).
    // y: nearest tree tops sit at ~0.68-0.72 of screen height (scene 0), so 0.80 hides the base well
    // inside the trees. High Peaks has a lower near hill (its crest is at ~0.84),
    // so its base sits lower too. Fuji Lake's one hill ends at the water, at ~0.66: 0.60 is among the trees
    // on its shore. That one is set from a desktop run of the app's own renderer, not seen on a device yet.
    private val FUJI_FOREST = Placement(x = 0.61f, y = 0.80f, depth = 0.65f, scale = 1.0f) // scene 0, near layer 4
    private val HIGH_PEAKS = Placement(x = 0.48f, y = 0.83f, depth = 0.65f, scale = 1.0f)  // scene 1, near layer 4
    private val JAGGED = Placement(x = 0.43f, y = 0.80f, depth = 0.65f, scale = 1.0f)      // scene 2, near layer 4
    private val FUJI_LAKE = Placement(x = 0.61f, y = 0.60f, depth = 0.35f, scale = 0.7f)   // scene 10, near layer 1

    /** Only scenes with a procedural tree line (0, 1, 2, 10) get a cabin; everything else is null. */
    fun forScene(sceneId: Int): Placement? = when (sceneId) {
        0 -> FUJI_FOREST
        1 -> HIGH_PEAKS
        2 -> JAGGED
        10 -> FUJI_LAKE
        else -> null
    }
}
