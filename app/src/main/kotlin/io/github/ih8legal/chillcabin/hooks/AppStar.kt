package io.github.ih8legal.chillcabin.hooks

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.Log
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.nio.FloatBuffer

/**
 * The app's own Christmas star: a small white star near the top of the screen on the nights of
 * Dec 24 to 27 (1.2.7.6: `gu0` in the renderer field `U`; 2.1.2: `pw0` in `D`; null on other days). It is drawn only
 * while its one boolean is true, which the app sets from the "easter eggs" pref. While our star
 * shows, that boolean is held false so there is one star in the sky.
 *
 * Found by shape, not by name: the renderer field whose class declares no methods of its own, or just
 * one that takes the surface size (2.1.2), one boolean, two FloatBuffers, a static float array and a SharedPreferences. Not found: both stars show.
 */
object AppStar {
    class Access(val holder: Field, val shown: Field)

    private val SIZE = arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)

    private val lock = Any()
    private var searched: Class<*>? = null
    private var access: Access? = null

    fun find(renderer: Class<*>): Access? {
        val hits = renderer.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.mapNotNull { f ->
            val c = f.type
            if (c.isPrimitive || c.isArray || c.isInterface || c.name.startsWith("java.") || c.name.startsWith("android.")) {
                return@mapNotNull null
            }
            val own = c.declaredFields.filter { !it.isSynthetic }
            val bools = own.filter { it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }
            val fits = bools.size == 1 && c.declaredMethods.filter { !it.isSynthetic }.let { m -> m.isEmpty() || (m.size == 1 && m[0].parameterTypes.contentEquals(SIZE)) } &&
                own.count { it.type == FloatBuffer::class.java } == 2 &&
                own.any { it.type == FloatArray::class.java && Modifier.isStatic(it.modifiers) } &&
                own.any { it.type == SharedPreferences::class.java }
            if (fits) Access(f, bools[0]) else null
        }
        return hits.singleOrNull()?.also { it.holder.isAccessible = true; it.shown.isAccessible = true }
    }

    /** Shows or hides the app's star of [renderer]; a no-op on the days it does not exist. */
    fun setShown(renderer: Any, shown: Boolean) {
        val a = synchronized(lock) {
            if (searched !== renderer.javaClass) {
                searched = renderer.javaClass
                access = try { find(renderer.javaClass) } catch (e: Throwable) { Log.w("app star lookup failed", e); null }
                Log.i("app star ${access?.let { "found: ${it.holder.name} (${it.holder.type.name})" } ?: "not found; it may show next to ours"}")
            }
            access
        } ?: return
        try {
            val star = a.holder.get(renderer) ?: return
            if (a.shown.getBoolean(star) != shown) a.shown.setBoolean(star, shown)
        } catch (e: Throwable) {
            Log.w("app star could not be switched", e)
            synchronized(lock) { access = null }
        }
    }
}
