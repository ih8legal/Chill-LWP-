package io.github.ih8legal.chillcabin.model

/**
 * Where the chimney sits, in terms of what the hook has at the draw point
 * (anchors.md 2d: after the 4th layerDraw of the nearest tree layer H-1, before its trees).
 *
 * - [x]: fraction across that layer's tile, 0 = left edge of one tile, 1 = right edge. The tile origin
 *   and width w come from the layerDraw x arguments (anchors.md 2d); the chimney is at origin + x*w,
 *   repeated on every tile.
 * - [y]: fraction of the layer tile height, 0 = tile bottom, 1 = tile top, where the tree line sits.
 *   Tile height is not passed to layerDraw; derive it from the MVP (anchors.md 3 fallback).
 * - [depth]: parallax factor of that nearest tree layer (anchors.md 3: 0.25 + 0.1*i, i = H-1),
 *   kept for reference/fallback when the MVP readback is unavailable.
 * - [scale]: plume width multiplier, 1 = default.
 */
data class Placement(val x: Float, val y: Float, val depth: Float, val scale: Float)

object Placements {
    /** Only scenes with a procedural tree line (0, 1, 2, 10) get a cabin; everything else is null. */
    fun forScene(sceneId: Int): Placement? = when (sceneId) {
        // first guess — tune from device screenshots
        0 -> Placement(x = 0.35f, y = 0.30f, depth = 0.65f, scale = 1.0f)   // Fuji Forest, near layer 4
        // first guess — tune from device screenshots
        1 -> Placement(x = 0.60f, y = 0.28f, depth = 0.65f, scale = 1.0f)   // High Peaks, near layer 4
        // first guess — tune from device screenshots
        2 -> Placement(x = 0.45f, y = 0.32f, depth = 0.65f, scale = 1.0f)   // Jagged, near layer 4
        // first guess — tune from device screenshots
        10 -> Placement(x = 0.70f, y = 0.25f, depth = 0.35f, scale = 0.9f)  // Fuji Lake, near layer 1
        else -> null
    }
}
