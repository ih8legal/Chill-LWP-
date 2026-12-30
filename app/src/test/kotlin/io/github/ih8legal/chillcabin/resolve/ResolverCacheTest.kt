package io.github.ih8legal.chillcabin.resolve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResolverCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun m(n: String, ret: String = "void", vararg p: String) = MethodRef("a.B", n, ret, p.toList())

    private fun full(effects: Boolean = true, optional: Boolean = true) = ResolvedTargets(
        resourcesUsed = true,
        renderer = "a.B",
        onSurfaceCreated = m("onSurfaceCreated", "void", "javax.microedition.khronos.opengles.GL10", "javax.microedition.khronos.egl.EGLConfig"),
        onSurfaceChanged = m("onSurfaceChanged", "void", "javax.microedition.khronos.opengles.GL10", "int", "int"),
        onDrawFrame = m("onDrawFrame", "void", "javax.microedition.khronos.opengles.GL10"),
        landscapeSetup = m("b0", "void", "int", "long"),
        layerBind = m("W", "void", "int", "int", "int", "int"),
        layerDraw = m("Z", "void", "float", "float", "int"),
        layerTiles = if (optional) m("p", "void", "float", "float", "float", "int") else null,
        effectsCreateView = if (effects) m("C", "android.view.View", "android.view.LayoutInflater", "android.view.ViewGroup") else null,
        effectsViewCreated = if (effects && optional) m("M", "void", "android.view.View") else null,
        switchTint = if (effects && optional) m("k0", "void", "com.google.android.material.materialswitch.MaterialSwitch[]") else null,
    )

    @Test fun roundTripsJson() {
        val t = full()
        assertEquals(t, ResolvedTargets.fromJson(t.toJson()))
        assertEquals(t.layerBind, MethodRef.fromJson(t.layerBind!!.toJson()))
    }

    @Test fun savedTargetsLoadBack() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(10200710L, 5L, 3, "b1")
        c.save(k, full())
        assertEquals(full(), c.load(k))
    }

    @Test fun keyChangesWithAppVersion() = assertNotEquals(
        ResolverCache(tmp.root).key(1, 2, 3, "b1"), ResolverCache(tmp.root).key(9, 2, 3, "b1"))

    @Test fun keyChangesWithLastUpdate() = assertNotEquals(
        ResolverCache(tmp.root).key(1, 2, 3, "b1"), ResolverCache(tmp.root).key(1, 9, 3, "b1"))

    @Test fun keyChangesWithModuleVersion() = assertNotEquals(
        ResolverCache(tmp.root).key(1, 2, 3, "b1"), ResolverCache(tmp.root).key(1, 2, 9, "b1"))

    @Test fun keyChangesWithBuildId() = assertNotEquals(
        ResolverCache(tmp.root).key(1, 2, 3, "abc123"), ResolverCache(tmp.root).key(1, 2, 3, "def456"))

    @Test fun otherBuildIsAMiss() {
        val c = ResolverCache(tmp.newFolder())
        c.save(c.key(1, 2, 3, "abc123"), full())
        assertNull(c.load(c.key(1, 2, 3, "def456")))
    }

    @Test fun staleKeyIsAMiss() {
        val c = ResolverCache(tmp.newFolder())
        c.save(c.key(1, 2, 3, "b1"), full())
        assertNull(c.load(c.key(1, 2, 4, "b1")))
    }

    @Test fun missingOptionalStillCached() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        val t = full(optional = false)
        c.save(k, t)
        assertNotNull(c.load(k))
        assertNull(c.load(k)!!.switchTint)
    }

    @Test fun oneFeatureCompleteStillCached() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        c.save(k, full(effects = false))
        assertNotNull(c.load(k))
    }

    @Test fun missingRequiredNotCached() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        c.save(k, full().copy(layerDraw = null))
        assertNull(c.load(k))
    }

    @Test fun corruptFileIsAMiss() {
        val dir = tmp.newFolder()
        java.io.File(dir, "chillcabin-targets.json").writeText("{nope")
        assertNull(ResolverCache(dir).load("x"))
    }

    @Test fun notCachedWhenErrors() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        c.save(k, full().copy(errors = listOf("landscapeSetup: IllegalStateException: x")))
        assertNull(c.load(k))
    }

    @Test fun cachedWhenOnlyOptionalEffectsLookupThrew() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        val t = full(effects = false).copy(optionalErrors = listOf("effectsCreateView: IllegalStateException: x"))
        assertEquals(true, t.cacheable)
        c.save(k, t)
        assertEquals(full(effects = false), c.load(k))
    }

    @Test fun notCachedWithoutResources() {
        val c = ResolverCache(tmp.newFolder())
        val k = c.key(1, 2, 3, "b1")
        c.save(k, full().copy(resourcesUsed = false))
        assertNull(c.load(k))
    }
}
