package io.github.ih8legal.chillcabin.hooks

import java.lang.reflect.Modifier
import kotlin.math.abs

/**
 * The height of one landscape layer's tile, in the app's units. The app keeps these in a float array
 * of its landscape object (1.2.7.6: `dk0.P`), found here by value instead of by name: the nearest
 * layer always sits on the bottom edge of the screen (its y is screen height - its own height,
 * dk0.b0), so its height is known from its draw call, and one array has that number at its index.
 */
object LayerHeights {
    /** Height of layer [layer], or NaN when no array, or more than one with different answers, fits. */
    fun find(landscape: Any, near: Int, nearHeight: Float, layer: Int): Float {
        if (near < 0 || layer < 0 || !(nearHeight > 1f)) return Float.NaN
        var found = Float.NaN
        for (f in landscape.javaClass.declaredFields) {
            if (f.type != FloatArray::class.java || Modifier.isStatic(f.modifiers)) continue
            f.isAccessible = true
            val a = f.get(landscape) as? FloatArray ?: continue
            if (a.size <= maxOf(near, layer) || abs(a[near] - nearHeight) > 1f) continue
            val h = a[layer]
            if (!h.isFinite() || h <= 1f) continue
            if (!found.isNaN() && abs(found - h) > 1f) return Float.NaN
            found = h
        }
        return found
    }
}
