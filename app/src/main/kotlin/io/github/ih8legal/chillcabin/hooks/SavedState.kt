package io.github.ih8legal.chillcabin.hooks

import java.util.IdentityHashMap

/**
 * The framework rejects a hot reload whose saved state holds any object whose class came from the
 * old module class loader. This walks a state value (maps, collections, object arrays) and finds
 * the first such object, so the module can refuse the reload itself instead of being refused.
 */
object SavedState {
    fun findModuleObject(state: Any?, moduleLoader: ClassLoader): Any? =
        walk(state, moduleLoader, IdentityHashMap())

    private fun walk(o: Any?, loader: ClassLoader, seen: IdentityHashMap<Any, Boolean>): Any? {
        if (o == null || seen.put(o, true) != null) return null
        if (o is Class<*>) return if (o.classLoader === loader) o else null
        if (o.javaClass.classLoader === loader) return o
        when (o) {
            is Map<*, *> -> for ((k, v) in o) { walk(k, loader, seen)?.let { return it }; walk(v, loader, seen)?.let { return it } }
            is Iterable<*> -> for (e in o) walk(e, loader, seen)?.let { return it }
            is Array<*> -> for (e in o) walk(e, loader, seen)?.let { return it }
        }
        return null
    }
}
