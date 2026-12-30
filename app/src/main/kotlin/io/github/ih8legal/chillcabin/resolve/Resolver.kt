package io.github.ih8legal.chillcabin.resolve

import android.content.res.Resources
import io.github.ih8legal.chillcabin.Log
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData

/**
 * Finds the wallpaper app's obfuscated targets by what the code does (docs/research/anchors.md).
 * No obfuscated name appears here. Each query mirrors one proven-unique query of the verifier.
 * A target that cannot be found stays null and only its own feature switches off.
 */
object Resolver {
    private const val RENDERER_IFACE = "android.opengl.GLSurfaceView\$Renderer"
    private const val GL10 = "javax.microedition.khronos.opengles.GL10"
    private const val EGL_CONFIG = "javax.microedition.khronos.egl.EGLConfig"
    private const val GLES20 = "android.opengl.GLES20"
    private const val VIEW = "android.view.View"
    private const val MATERIAL_SWITCH_ARRAY = "com.google.android.material.materialswitch.MaterialSwitch[]"

    private const val LIBRARY = "dexkit"
    private const val ALREADY_OPENED = "already opened by ClassLoader"
    private const val MAX_ALIASES = 32

    private val UnsatisfiedLinkError.alreadyOpened: Boolean
        get() = message?.contains(ALREADY_OPENED) == true

    /**
     * After a hot reload the module runs in a new class loader, but libdexkit.so is still held by the
     * old one, so System.loadLibrary fails with "already opened by ClassLoader". As in PixelInjector,
     * load the same file again under an alias path ("/data/./app/...") that the linker treats as a
     * new library for this loader. Logs which path was used.
     */
    private val nativeLoadFailure: String? by lazy {
        try {
            System.loadLibrary(LIBRARY)
            Log.i("libdexkit loaded (loadLibrary)")
            null
        } catch (e: UnsatisfiedLinkError) {
            loadUnderAlias(e)
        } catch (e: Throwable) {
            "libdexkit.so failed to load: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun loadUnderAlias(first: UnsatisfiedLinkError): String? {
        val fail = "libdexkit.so failed to load: ${first.message}"
        if (!first.alreadyOpened) return fail
        val path = try {
            val m = ClassLoader::class.java.getDeclaredMethod("findLibrary", String::class.java)
            m.isAccessible = true
            m.invoke(Resolver::class.java.classLoader, LIBRARY) as? String
        } catch (e: Throwable) {
            Log.w("libdexkit alias: findLibrary failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        } ?: return "$fail (no library path for an alias)"
        val root = path.indexOf('/', 1).takeIf { it > 0 } ?: return "$fail (unusable path $path)"
        val head = path.substring(0, root)
        val tail = path.substring(root)
        for (depth in 1..MAX_ALIASES) {
            val alias = head + "/.".repeat(depth) + tail
            try {
                System.load(alias)
                Log.i("libdexkit loaded under alias $alias (already opened by a previous class loader)")
                return null
            } catch (e: UnsatisfiedLinkError) {
                if (!e.alreadyOpened) return "libdexkit.so alias $alias failed: ${e.message}"
            } catch (e: Throwable) {
                return "libdexkit.so alias $alias failed: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
        return "$fail (all $MAX_ALIASES aliases already opened)"
    }

    /**
     * [apkPaths]: base APK plus every split. [resources] and [pkg] look up resource ids by name
     * (anchors 2a, 6); with null resources the resource-based anchors fall back where a
     * resource-free alternative exists.
     */
    fun resolve(apkPaths: List<String>, resources: Resources?, pkg: String): ResolvedTargets {
        nativeLoadFailure?.let { return ResolvedTargets(errors = listOf(it)) }
        var merged = ResolvedTargets()
        val errors = ArrayList<String>()
        val optionalErrors = ArrayList<String>()
        for (path in apkPaths.distinct()) {
            try {
                DexKitBridge.create(path).use { bridge ->
                    merged = merge(merged, resolve(bridge, resources, pkg, errors, optionalErrors))
                }
            } catch (e: Throwable) {
                errors += "$path: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
        return merged.copy(errors = errors, optionalErrors = optionalErrors, resourcesUsed = resources != null)
    }

    private fun merge(a: ResolvedTargets, b: ResolvedTargets) = ResolvedTargets(
        renderer = a.renderer ?: b.renderer,
        onSurfaceCreated = a.onSurfaceCreated ?: b.onSurfaceCreated,
        onSurfaceChanged = a.onSurfaceChanged ?: b.onSurfaceChanged,
        onDrawFrame = a.onDrawFrame ?: b.onDrawFrame,
        landscapeSetup = a.landscapeSetup ?: b.landscapeSetup,
        layerBind = a.layerBind ?: b.layerBind,
        layerDraw = a.layerDraw ?: b.layerDraw,
        layerTiles = a.layerTiles ?: b.layerTiles,
        effectsCreateView = a.effectsCreateView ?: b.effectsCreateView,
        effectsViewCreated = a.effectsViewCreated ?: b.effectsViewCreated,
        switchTint = a.switchTint ?: b.switchTint,
    )

    private fun resolve(
        bridge: DexKitBridge,
        res: Resources?,
        pkg: String,
        errors: MutableList<String>,
        optionalErrors: MutableList<String>,
    ): ResolvedTargets {
        // Each target is looked up on its own: an exception costs only that target and is recorded.
        // Smoke-group failures go to [errors] (block caching); Effects failures to [optionalErrors].
        fun <T> attempt(what: String, optional: Boolean = false, block: () -> T?): T? =
            try {
                block()
            } catch (e: Exception) {
                val msg = "$what: ${e.javaClass.simpleName}: ${e.message}"
                if (optional) optionalErrors += msg else errors += msg
                Log.w(msg)
                null
            }
        fun id(type: String, name: String): Int = res?.getIdentifier(name, type, pkg) ?: 0

        // Section 1: the only Renderer implementation, also the only user of "uPumpkinTex".
        val renderer: ClassData? = attempt("renderer") {
            bridge.findClass { matcher { usingStrings("uPumpkinTex") } }
                .filter { c -> c.interfaces.any { it.name == RENDERER_IFACE } }
                .singleOrNull()
        }
        fun cb(name: String, vararg p: String): MethodData? = attempt(name) {
            renderer?.methods?.singleOrNull {
                it.methodName == name && it.paramTypeNames == p.toList() && it.returnTypeName == "void"
            }
        }

        // Section 2a: setup(int, long) -> void using the fuji_spring and celestial_haven0 ids.
        val fuji = id("drawable", "fuji_spring")
        val haven = id("drawable", "celestial_haven0")
        val setup: MethodData? = attempt("landscapeSetup") {
            if (fuji != 0 && haven != 0) {
                bridge.findMethod { matcher { usingNumbers(fuji, haven) } }
                    .filter { it.isSetupShape() }.singleOrNull()
            } else {
                // Resource-free alternative: Calendar.getInstance + glGenBuffers + glDeleteBuffers.
                setupByInvokes(bridge)
            }
        }
        val landscape: ClassData? = attempt("landscape class") { setup?.declaredClass }

        // Sections 2b and 2c: inside the landscape class.
        val layerBind = attempt("layerBind") { landscape?.methods?.filter {
            it.returnTypeName == "void" && it.paramTypeNames == listOf("int", "int", "int", "int") &&
                it.invokes.any { m -> m.declaredClassName == GLES20 && m.methodName == "glBindBuffer" } &&
                it.invokes.any { m ->
                    m.declaredClassName == GLES20 && m.methodName == "glVertexAttribPointer" &&
                        m.paramTypeNames == listOf("int", "int", "int", "boolean", "int", "int")
                }
        }?.singleOrNull() }
        val layerDraw = attempt("layerDraw") { landscape?.methods?.filter {
            it.returnTypeName == "void" && it.paramTypeNames == listOf("float", "float", "int") &&
                it.invokes.any { m ->
                    m.declaredClassName == GLES20 && m.methodName == "glDrawElements" &&
                        m.paramTypeNames == listOf("int", "int", "int", "int")
                } &&
                it.invokes.any { m -> m.declaredClassName == "android.opengl.Matrix" && m.methodName == "translateM" }
        }?.singleOrNull() }

        // Section 2c: the method that draws all tiles of a layer through layerDraw (2.1.2; none in 1.2.7.6).
        val layerTiles = attempt("layerTiles") { landscape?.methods?.filter {
            layerDraw != null && it.returnTypeName == "void" &&
                it.paramTypeNames == listOf("float", "float", "float", "int") &&
                it.invokes.any { m ->
                    m.declaredClassName == layerDraw.declaredClassName && m.methodName == layerDraw.methodName &&
                        m.paramTypeNames == layerDraw.paramTypeNames
                }
        }?.singleOrNull() }

        // Section 6: Effects fragment.
        val effectsLayout = id("layout", "effects_layout")
        val createView: MethodData? = attempt("effectsCreateView", optional = true) {
            if (effectsLayout == 0) null
            else bridge.findMethod { matcher { usingNumbers(effectsLayout) } }
                .filter {
                    it.returnTypeName == VIEW &&
                        it.paramTypeNames == listOf("android.view.LayoutInflater", "android.view.ViewGroup")
                }.singleOrNull()
        }
        val contrailSwitch = id("id", "contrail_switch")
        val viewCreated: MethodData? = attempt("effectsViewCreated", optional = true) {
            if (createView == null || contrailSwitch == 0) null
            else bridge.findMethod { matcher { usingNumbers(contrailSwitch) } }
                .filter {
                    it.declaredClassName == createView.declaredClassName &&
                        it.returnTypeName == "void" && it.paramTypeNames == listOf(VIEW)
                }.singleOrNull()
        }
        val tint: MethodData? = attempt("switchTint", optional = true) {
            bridge.findMethod { matcher { paramTypes(MATERIAL_SWITCH_ARRAY) } }
                .filter { it.returnTypeName == "void" && it.paramTypeNames == listOf(MATERIAL_SWITCH_ARRAY) }
                .singleOrNull()
        }

        return ResolvedTargets(
            renderer = renderer?.name,
            onSurfaceCreated = cb("onSurfaceCreated", GL10, EGL_CONFIG)?.toRef(),
            onSurfaceChanged = cb("onSurfaceChanged", GL10, "int", "int")?.toRef(),
            onDrawFrame = cb("onDrawFrame", GL10)?.toRef(),
            landscapeSetup = setup?.toRef(),
            layerBind = layerBind?.toRef(),
            layerDraw = layerDraw?.toRef(),
            layerTiles = layerTiles?.toRef(),
            effectsCreateView = createView?.toRef(),
            effectsViewCreated = viewCreated?.toRef(),
            switchTint = tint?.toRef(),
        )
    }

    private fun MethodData.isSetupShape() =
        returnTypeName == "void" && paramTypeNames == listOf("int", "long")

    /** Resource-free alternative of anchors 2a: scan (int,long)->void methods for the GL calls. */
    private fun setupByInvokes(bridge: DexKitBridge): MethodData? =
        bridge.findMethod { matcher { paramTypes("int", "long") } }
            .filter { m ->
                m.isSetupShape() &&
                    m.invokes.any { it.declaredClassName == "java.util.Calendar" && it.methodName == "getInstance" } &&
                    m.invokes.any { it.declaredClassName == GLES20 && it.methodName == "glGenBuffers" } &&
                    m.invokes.any { it.declaredClassName == GLES20 && it.methodName == "glDeleteBuffers" }
            }.singleOrNull()

    private fun MethodData.toRef() = MethodRef(declaredClassName, methodName, returnTypeName, paramTypeNames)
}
