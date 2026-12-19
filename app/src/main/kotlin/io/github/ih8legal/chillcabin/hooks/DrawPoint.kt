package io.github.ih8legal.chillcabin.hooks

/** STUB (Task 8 RED). */
class DrawPoint {
    fun frameStart() {}
    fun sceneChanged() {}
    fun onLayerBind(layer: Int, eligible: Boolean, tableLayers: Int) {}
    fun onLayerDraw(x: Float): Boolean = false
    val tileCount: Int get() = 0
    fun tileX(k: Int): Float = 0f
    val tileWidth: Float get() = Float.NaN
    val nearLayer: Int get() = -1
}
