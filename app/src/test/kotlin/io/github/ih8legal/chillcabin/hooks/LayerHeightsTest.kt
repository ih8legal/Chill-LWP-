package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test

@Suppress("unused")
class LayerHeightsTest {
    /** Shaped like the app's landscape: widths, heights, bottoms and an all-zero array. */
    open class Land(
        @JvmField val o: FloatArray = FloatArray(5) { 2244f },
        @JvmField val p: FloatArray = floatArrayOf(1300f, 410f, 455f, 390f, 433.5f),
        @JvmField val q: FloatArray = floatArrayOf(0.6f, 0.44f, 0.36f, 0.27f, 433.5f / 2244f),
        @JvmField val r: FloatArray = FloatArray(5),
        @JvmField val m: FloatArray = FloatArray(16),
    )
    class Twin(@JvmField val copy: FloatArray = floatArrayOf(0f, 999f, 9f, 9f, 433.5f), @JvmField val p: FloatArray = floatArrayOf(1300f, 410f, 455f, 390f, 433.5f))

    private val nearY = (1f - 433.5f / 2244f) * 2244f

    @Test fun findsTheHeightsByTheNearestLayer() {
        assertArrayEquals(floatArrayOf(1300f, 410f, 455f, 390f, 433.5f), LayerHeights.find(Land(), 4, 2244f - nearY), 0f)
    }
    @Test fun nullWhenNothingOrTooMuchFits() {
        assertNull(LayerHeights.find(Land(), 4, 500f))
        assertNull(LayerHeights.find(Land(), 0, 433.5f))
        assertNull(LayerHeights.find(Land(), 9, 433.5f))
        assertNull(LayerHeights.find(Twin(), 4, 433.5f))
    }
}
