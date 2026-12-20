package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test

class ListenerFinderTest {
    interface L2 { fun a(v: Float, b: Boolean) }
    interface L3 { fun x(s: Any, v: Float, b: Boolean) }
    interface Touch { fun a(s: Any) }
    interface Fmt { fun a(v: Float): String }
    interface Two { fun a(v: Float, b: Boolean); fun b() }

    open class Base { fun add(l: L2) {}; fun decoy(t: Touch) {}; fun fmt(f: Fmt) {} }
    class Slider : Base() { fun other(i: Int) {}; fun two(t: Two) {} }
    class WithThree { fun q(l: L3) {} }
    class None { fun a(t: Touch) {}; fun b(s: String) {} }

    @Test fun findsAdderInSuperclassAmongDecoys() {
        val f = ListenerFinder.find(Slider::class.java)!!
        assertEquals("add", f.adder.name)
        assertEquals(L2::class.java, f.iface)
    }

    @Test fun acceptsSliderArgumentVariant() {
        assertEquals(L3::class.java, ListenerFinder.find(WithThree::class.java)!!.iface)
    }

    @Test fun nullWhenAbsent() {
        assertNull(ListenerFinder.find(None::class.java))
    }
}
