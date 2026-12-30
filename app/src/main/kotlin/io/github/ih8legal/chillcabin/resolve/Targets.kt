package io.github.ih8legal.chillcabin.resolve

import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Method

/** A method named the way DexKit names it, so it can be cached as text and resolved again later. */
data class MethodRef(
    val cls: String,
    val name: String,
    val ret: String,
    val params: List<String>,
) {
    fun resolve(classLoader: ClassLoader): Method {
        val declaring = classLoader.loadClass(cls)
        val p = params.map { resolveType(classLoader, it) }.toTypedArray()
        val r = resolveType(classLoader, ret)
        return declaring.declaredMethods
            .single { it.name == name && it.returnType == r && it.parameterTypes.contentEquals(p) }
            .apply { isAccessible = true }
    }

    fun toJson(): JSONObject =
        JSONObject().put("c", cls).put("n", name).put("r", ret).put("p", JSONArray(params))

    companion object {
        fun fromJson(j: JSONObject): MethodRef {
            val p = j.getJSONArray("p")
            return MethodRef(j.getString("c"), j.getString("n"), j.getString("r"), List(p.length()) { p.getString(it) })
        }
    }
}

/** A field named the way DexKit names it. Not used by the v1 anchors; kept for the cache format. */
data class FieldRef(val cls: String, val name: String, val type: String) {
    fun toJson(): JSONObject = JSONObject().put("c", cls).put("n", name).put("t", type)

    companion object {
        fun fromJson(j: JSONObject) = FieldRef(j.getString("c"), j.getString("n"), j.getString("t"))
    }
}

internal fun resolveType(cl: ClassLoader, name: String): Class<*> {
    if (name.endsWith("[]")) {
        val elem = resolveType(cl, name.removeSuffix("[]"))
        return java.lang.reflect.Array.newInstance(elem, 0).javaClass
    }
    return when (name) {
        "boolean" -> Boolean::class.javaPrimitiveType!!
        "byte" -> Byte::class.javaPrimitiveType!!
        "char" -> Char::class.javaPrimitiveType!!
        "double" -> Double::class.javaPrimitiveType!!
        "float" -> Float::class.javaPrimitiveType!!
        "int" -> Int::class.javaPrimitiveType!!
        "long" -> Long::class.javaPrimitiveType!!
        "short" -> Short::class.javaPrimitiveType!!
        "void" -> Void.TYPE
        else -> cl.loadClass(name)
    }
}

/**
 * Everything the hooks need that the wallpaper app's R8 renaming moves between releases
 * (anchors.md, section 7). Two features, each disabled on its own when one of its REQUIRED
 * targets is null:
 *
 * Smoke feature (Task 8), REQUIRED: [renderer], [onSurfaceCreated], [onSurfaceChanged],
 * [onDrawFrame], [landscapeSetup], [layerBind], [layerDraw].
 * - [renderer]: class name of the only GLSurfaceView.Renderer (anchors 1).
 * - [onSurfaceCreated] `(GL10, EGLConfig) -> void`, [onSurfaceChanged] `(GL10, int, int) -> void`,
 *   [onDrawFrame] `(GL10) -> void`: renderer callbacks (anchors 1). Never use the GL10 argument.
 * - [landscapeSetup] `(int scene, long seed) -> void`: scene id is args[0] (anchors 2a, 4).
 * - [layerBind] `(int layer, int, int, int) -> void` (anchors 2b); [layerDraw]
 *   `(float x, float y, int mvpLoc) -> void` (anchors 2c). The landscape class is
 *   `landscapeSetup.cls`.
 * - [layerTiles] `(float x, float y, float width, int mvpLoc) -> void`, OPTIONAL: draws every tile of a
 *   layer that is on screen through [layerDraw] (2.1.2, anchors 2c). Null in 1.2.7.6, which calls
 *   [layerDraw] four times instead; the smoke then counts those calls.
 *
 * Effects-screen feature (Task 9): [effectsCreateView] `(LayoutInflater, ViewGroup) -> View`
 * is REQUIRED for it (anchors 6). OPTIONAL: [effectsViewCreated] `(View) -> void` (wire the
 * switch there instead of in create-view if missing) and [switchTint]
 * `(MaterialSwitch[]) -> void` (follow the app accent; static colours if missing).
 *
 * Scroll and scene FieldRefs from the original plan are dropped: anchors.md shows the scene
 * comes from setup's args and the scroll is not needed.
 *
 * [errors] are APK-level failures (DexKit missing, file unreadable) and smoke-group lookup
 * exceptions; a result with any is never cached. [optionalErrors] are Effects lookup exceptions:
 * logged, but they do not block caching (Effects targets are optional).
 */
data class ResolvedTargets(
    val renderer: String? = null,
    val onSurfaceCreated: MethodRef? = null,
    val onSurfaceChanged: MethodRef? = null,
    val onDrawFrame: MethodRef? = null,
    val landscapeSetup: MethodRef? = null,
    val layerBind: MethodRef? = null,
    val layerDraw: MethodRef? = null,
    val layerTiles: MethodRef? = null,
    val effectsCreateView: MethodRef? = null,
    val effectsViewCreated: MethodRef? = null,
    val switchTint: MethodRef? = null,
    val errors: List<String> = emptyList(),
    val optionalErrors: List<String> = emptyList(),
    /** True when real Resources were supplied to the resolve, so resource-based misses are real. */
    val resourcesUsed: Boolean = false,
) {
    val smokeReady: Boolean
        get() = renderer != null && onSurfaceCreated != null && onSurfaceChanged != null &&
            onDrawFrame != null && landscapeSetup != null && layerBind != null && layerDraw != null

    val effectsReady: Boolean get() = effectsCreateView != null

    /**
     * Worth caching: no smoke-group or APK-level error, real Resources used, and the smoke group complete.
     * Effects targets are optional (a miss with Resources present is deterministic).
     */
    val cacheable: Boolean get() = errors.isEmpty() && resourcesUsed && smokeReady

    /** Human-readable list of missing required targets, for the log. */
    fun missingRequired(): List<String> = buildList {
        if (renderer == null) add("renderer")
        if (onSurfaceCreated == null) add("onSurfaceCreated")
        if (onSurfaceChanged == null) add("onSurfaceChanged")
        if (onDrawFrame == null) add("onDrawFrame")
        if (landscapeSetup == null) add("landscapeSetup")
        if (layerBind == null) add("layerBind")
        if (layerDraw == null) add("layerDraw")
        if (effectsCreateView == null) add("effectsCreateView")
    }

    fun toJson(): JSONObject {
        fun JSONObject.ref(k: String, r: MethodRef?) = if (r == null) this else put(k, r.toJson())
        val o = JSONObject()
        if (renderer != null) o.put("renderer", renderer)
        return o.ref("onSurfaceCreated", onSurfaceCreated)
            .ref("onSurfaceChanged", onSurfaceChanged)
            .ref("onDrawFrame", onDrawFrame)
            .ref("landscapeSetup", landscapeSetup)
            .ref("layerBind", layerBind)
            .ref("layerDraw", layerDraw)
            .ref("layerTiles", layerTiles)
            .ref("effectsCreateView", effectsCreateView)
            .ref("effectsViewCreated", effectsViewCreated)
            .ref("switchTint", switchTint)
    }

    companion object {
        /** Only cacheable results are stored, so a loaded one had resourcesUsed = true. */
        fun fromJson(j: JSONObject): ResolvedTargets {
            fun ref(k: String) = j.optJSONObject(k)?.let(MethodRef::fromJson)
            return ResolvedTargets(
                renderer = if (j.has("renderer")) j.getString("renderer") else null,
                onSurfaceCreated = ref("onSurfaceCreated"),
                onSurfaceChanged = ref("onSurfaceChanged"),
                onDrawFrame = ref("onDrawFrame"),
                landscapeSetup = ref("landscapeSetup"),
                layerBind = ref("layerBind"),
                layerDraw = ref("layerDraw"),
                layerTiles = ref("layerTiles"),
                effectsCreateView = ref("effectsCreateView"),
                effectsViewCreated = ref("effectsViewCreated"),
                switchTint = ref("switchTint"),
                resourcesUsed = true,
            )
        }
    }
}
