package io.github.ih8legal.chillcabin.hooks

import java.lang.reflect.Modifier
import kotlin.math.abs

/**
 * The tile heights of the landscape's layers, in the app's units. The app keeps them in a float array
 * of its landscape object (1.2.7.6: `dk0.P`), found here by value instead of by name: the nearest
 * layer always sits on the bottom edge of the screen (its y is screen height - its own height,
 * dk0.b0), so its height is known from its draw call, and one array has that number at its index.
 */
object LayerHeights {
    /** Heights by layer index, up to [near]; null when no array, or more than one with different numbers, fits. */
    fun find(landscape: Any, near: Int, nearHeight: Float): FloatArray? {
        if (near < 1 || !(nearHeight > 1f)) return null
        var found: FloatArray? = null
        for (f in landscape.javaClass.declaredFields) {
            if (f.type != FloatArray::class.java || Modifier.isStatic(f.modifiers)) continue
            f.isAccessible = true
            val a = f.get(landscape) as? FloatArray ?: continue
            if (a.size <= near || abs(a[near] - nearHeight) > 1f) continue
            if ((1..near).any { !a[it].isFinite() || a[it] <= 1f }) continue
            val before = found
            if (before != null && (1..near).any { abs(before[it] - a[it]) > 1f }) return null
            found = a.copyOf(near + 1)
        }
        return found
    }
}
