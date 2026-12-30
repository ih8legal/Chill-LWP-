package io.github.ih8legal.chillcabin.hooks

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.nio.FloatBuffer

@Suppress("unused")
class AppStarTest {
    /** Shaped like the app's gu0 (1.2.7.6). */
    class Star {
        @JvmField var program = 0
        @JvmField var a: FloatBuffer? = null
        @JvmField var b: FloatBuffer? = null
        @JvmField val m = FloatArray(16)
        @JvmField val prefs: SharedPreferences? = null
        @JvmField var shown = true
        companion object { @JvmField val UV = FloatArray(8) }
    }
    /** Near misses: a method of its own; two booleans. */
    class Moon {
        @JvmField var a: FloatBuffer? = null
        @JvmField var b: FloatBuffer? = null
        @JvmField val prefs: SharedPreferences? = null
        @JvmField var on = true
        fun draw() {}
        companion object { @JvmField val UV = FloatArray(8) }
    }
    class Clouds {
        @JvmField var a: FloatBuffer? = null
        @JvmField var b: FloatBuffer? = null
        @JvmField val prefs: SharedPreferences? = null
        @JvmField var on = true
        @JvmField var off = true
        companion object { @JvmField val UV = FloatArray(8) }
    }
    /** Shaped like the app's pw0 (2.1.2): one method, for the surface size. */
    class SizedStar {
        @JvmField var a: FloatBuffer? = null
        @JvmField var b: FloatBuffer? = null
        @JvmField val prefs: SharedPreferences? = null
        @JvmField var shown = true
        fun k(w: Int, h: Int) = Unit
        companion object { @JvmField val UV = FloatArray(8) }
    }
    class NewRenderer { @JvmField var moon = Moon(); @JvmField var d: SizedStar? = SizedStar(); @JvmField var clouds = Clouds() }
    class Renderer { @JvmField var moon = Moon(); @JvmField var u: Star? = Star(); @JvmField var clouds = Clouds(); @JvmField var n = 3 }
    class Plain { @JvmField var moon = Moon(); @JvmField var clouds = Clouds() }

    @Test fun foundByShape() {
        val a = AppStar.find(Renderer::class.java)!!
        assertEquals("u", a.holder.name); assertEquals("shown", a.shown.name)
        assertNull(AppStar.find(Plain::class.java))
    }
    @Test fun foundWithTheSizeMethodOf212() {
        assertEquals("d", AppStar.find(NewRenderer::class.java)!!.holder.name)
    }
    @Test fun hidesAndGivesBack() {
        val r = Renderer()
        AppStar.setShown(r, false); assertFalse(r.u!!.shown)
        AppStar.setShown(r, true); assertTrue(r.u!!.shown)
        r.u = null
        AppStar.setShown(r, false) // not a star day: nothing to do, no crash
        AppStar.setShown(Plain(), false)
    }
}
