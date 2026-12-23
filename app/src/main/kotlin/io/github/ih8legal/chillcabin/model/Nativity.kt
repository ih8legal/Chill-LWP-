package io.github.ih8legal.chillcabin.model

/** How strongly the star and its light (with the nativity) show, 0..1 each. */
data class NativityLook(val star: Float, val light: Float)

/**
 * The December calendar of the Christmas star.
 *
 * Dec 1 the star appears, faint; it grows every night to full on Dec 18. That night its light first
 * reaches the nativity, and grows to full on Dec 24. Both stay full through Dec 31 and are gone on Jan 1.
 * Night only: [look] fades with the scene's daylight.
 */
object NativityModel {
    const val STAR_FULL_DAY = 18
    const val LIGHT_FULL_DAY = 24
    private const val STAR_FIRST = 0.22f
    private const val LIGHT_FIRST = 0.45f

    fun star(month: Int, day: Int): Float =
        if (month != 12) 0f
        else STAR_FIRST + (1f - STAR_FIRST) * ((day - 1f) / (STAR_FULL_DAY - 1f)).coerceIn(0f, 1f)

    fun light(month: Int, day: Int): Float =
        if (month != 12 || day < STAR_FULL_DAY) 0f
        else LIGHT_FIRST + (1f - LIGHT_FIRST) *
            ((day - STAR_FULL_DAY).toFloat() / (LIGHT_FULL_DAY - STAR_FULL_DAY)).coerceIn(0f, 1f)

    fun look(month: Int, day: Int, daylight: Float): NativityLook {
        val night = (1f - daylight).coerceIn(0f, 1f)
        return NativityLook(star(month, day) * night, light(month, day) * night)
    }

    /** Length of the star's long ray as a fraction of the screen width: it grows with the brightness. */
    fun starSize(star: Float): Float = 0.079f + 0.129f * star.coerceIn(0f, 1f)

    /** Silhouette opacity: ahead of the light, or the stable looks like glass on its first nights. */
    fun silhouette(light: Float): Float = (1.6f * light).coerceIn(0f, 1f)

    /** Slow twinkle, a factor just under 1; repeats every 20 s like [timeSec] itself. */
    fun twinkle(timeSec: Float): Float {
        val w = (2.0 * Math.PI * timeSec).toFloat()
        return 0.95f + 0.035f * kotlin.math.sin(w / 5f) + 0.015f * kotlin.math.sin(w / 2f)
    }
}

/**
 * Where the nativity stands in a scene: on the far hill, layer [LAYER] of the app's landscape, or on
 * the next one when nearer hills and their trees cover that. The app reshuffles and stretches its
 * hills whenever it builds a scene, so hill, place and height are measured on the device ([Ground]);
 * this only says where to look.
 *
 * - [x]: fraction across that layer's tile (tile origin and width come from the layerDraw arguments).
 * - [restX]: the same place as a screen x fraction at the app's default scroll; picks the tile copy
 *   that is on screen.
 * - [starY]: the star, as a fraction of the screen height from the top.
 *
 * The star keeps the nativity's x, so the light always falls straight down, also while scrolling.
 */
data class NativitySpot(val x: Float, val starY: Float, val restX: Float)

object NativitySpots {
    const val LAYER = 1

    /** The stable's width as a fraction of the screen width. */
    const val SIZE = 0.03f

    /** How far from [NativitySpot.x] the ground may be looked for, as a fraction of the screen width. */
    const val REACH = 0.07f

    // x = (screen x + N0) / J on the reference phone (1008 x 2244, tile = J wide, origin -N0; see Placements).
    private val FUJI_FOREST = NativitySpot(x = 0.380f, starY = 0.292f, restX = 0.233f)
    private val HIGH_PEAKS = NativitySpot(x = 0.246f, starY = 0.285f, restX = 0.213f)
    private val JAGGED = NativitySpot(x = 0.198f, starY = 0.292f, restX = 0.218f)

    /** Fuji Lake (10) has no far hill (its only tree layer is the near one), so it has no nativity yet. */
    fun forScene(sceneId: Int): NativitySpot? = when (sceneId) {
        0 -> FUJI_FOREST
        1 -> HIGH_PEAKS
        2 -> JAGGED
        else -> null
    }
}
