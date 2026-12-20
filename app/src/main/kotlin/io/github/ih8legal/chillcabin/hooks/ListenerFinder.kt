package io.github.ih8legal.chillcabin.hooks

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Finds a slider's value-change "add listener" method without any obfuscated name. R8 renames the
 * adder and its interface and may strip the Slider argument, so the match is structural: a public
 * non-static void method with one parameter, whose type is an interface with exactly one abstract
 * method taking (float, boolean) or (anything, float, boolean). The class hierarchy is walked.
 */
object ListenerFinder {
    class Found(val adder: Method, val iface: Class<*>)

    fun find(start: Class<*>): Found? {
        var c: Class<*>? = start
        while (c != null && c != Any::class.java) {
            for (m in c.declaredMethods) {
                if (!Modifier.isPublic(m.modifiers) || Modifier.isStatic(m.modifiers)) continue
                if (m.returnType != Void.TYPE || m.parameterTypes.size != 1) continue
                val t = m.parameterTypes[0]
                if (!t.isInterface) continue
                val abstracts = t.methods.filter { Modifier.isAbstract(it.modifiers) }
                if (abstracts.size != 1) continue
                if (isValueChange(abstracts[0].parameterTypes)) return Found(m, t)
            }
            c = c.superclass
        }
        return null
    }

    private fun isValueChange(p: Array<Class<*>>): Boolean {
        val f = Float::class.javaPrimitiveType
        val z = Boolean::class.javaPrimitiveType
        return (p.size == 2 && p[0] == f && p[1] == z) ||
            (p.size == 3 && !p[0].isPrimitive && p[1] == f && p[2] == z)
    }
}
