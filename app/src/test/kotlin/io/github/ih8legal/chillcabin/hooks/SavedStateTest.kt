package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/** This test class's loader plays the "module" loader; JDK classes come from the boot loader. */
class SavedStateTest {
    private class FakeModuleObject
    private val moduleLoader: ClassLoader = SavedStateTest::class.java.classLoader!!

    @Test fun jdkOnlyStateIsClean() {
        val state = hashMapOf<String, Any?>(
            "loader" to moduleLoader.parent,
            "renderers" to arrayListOf<Any>("r1", 2),
            "scenes" to hashMapOf<Any, Int>("land" to 1),
            "retired" to listOf(AtomicBoolean(false)),
        )
        assertNull(SavedState.findModuleObject(state, moduleLoader))
    }

    @Test fun findsModuleObjectNestedInCollections() {
        val bad = FakeModuleObject()
        val state = hashMapOf<String, Any?>("renderers" to arrayListOf<Any>("r", listOf(setOf(bad))))
        assertSame(bad, SavedState.findModuleObject(state, moduleLoader))
    }

    @Test fun findsModuleObjectAsMapKeyOrValue() {
        val bad = FakeModuleObject()
        assertSame(bad, SavedState.findModuleObject(mapOf("m" to mapOf(bad to 1)), moduleLoader))
        assertSame(bad, SavedState.findModuleObject(mapOf("m" to mapOf("k" to bad)), moduleLoader))
    }

    @Test fun findsKotlinLambda() {
        val lambda = Runnable { }
        assertSame(lambda, SavedState.findModuleObject(mapOf("shutdown" to lambda), moduleLoader))
    }

    @Test fun findsInsideObjectArraysAndSurvivesCycles() {
        val bad = FakeModuleObject()
        assertSame(bad, SavedState.findModuleObject(mapOf("a" to arrayOf<Any>(1, bad)), moduleLoader))
        val cyc = ArrayList<Any>(); cyc.add(cyc)
        assertNull(SavedState.findModuleObject(mapOf("c" to cyc), moduleLoader))
    }
}
