package io.github.ih8legal.chillcabin.hooks

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.gl.SceneLight
import io.github.ih8legal.chillcabin.gl.SmokeRenderer
import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.Placements
import io.github.ih8legal.chillcabin.model.SmokeModel
import io.github.ih8legal.chillcabin.model.SmokeParams
import io.github.ih8legal.chillcabin.model.Smoother
import io.github.ih8legal.chillcabin.model.WeatherSnapshot
import io.github.ih8legal.chillcabin.prefs.Keys
import io.github.ih8legal.chillcabin.prefs.Settings
import io.github.ih8legal.chillcabin.prefs.WeatherSource
import io.github.ih8legal.chillcabin.resolve.MethodRef
import io.github.ih8legal.chillcabin.resolve.ResolvedTargets
import io.github.ih8legal.chillcabin.resolve.resolveType
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Draws the plume inside the wallpaper app's own GL renderer (anchors.md 1, 2a-2d).
 *
 * Hooks (all PROTECTIVE, every module step in its own try/catch, `proceed()` always runs once):
 * - renderer `onSurfaceCreated` (after): drop this renderer's old smoke GL handles without GL calls
 *   (the old context is gone) and create new ones on this GL thread.
 * - renderer `onSurfaceChanged` (after): remember the surface size (log only).
 * - renderer `onDrawFrame` (around): start a frame on this renderer's [DrawPoint] and make its state
 *   the current one for this thread; cleared when the frame returns.
 * - landscape `setup(int scene, long seed)` (after): remember the scene id for that landscape. After,
 *   not before, because setup returns early without building when the surface size is ≤ 0.
 * - landscape `layerBind(int layer, …)` (before): feed the layer to the DrawPoint (arms on the
 *   nearest layer of a tree scene while the smoke is enabled).
 * - landscape `layerTiles(float x, float y, float width, int mvpLoc)` (after; 2.1.2), or without it
 *   `layerDraw(float x, float y, int mvpLoc)` (after; 1.2.7.6): once the nearest layer's tiles are
 *   drawn, read the tile MVP back once and draw the plume on each visible tile, before the trees.
 *
 * The Christmas star and nativity ([NativityScene]) hang on the same calls and fail on their own.
 *
 * State lives per renderer instance ([states], weak keys), so the home wallpaper, a lock-screen
 * engine and the in-app preview never share GL objects or smoothing. layerBind/layerDraw find their
 * renderer through a thread-local set by onDrawFrame: each renderer has its own GL thread.
 */
object SceneHooks {
    private const val SELECTED_SCENE = "selected_scene" // anchors.md 4 fallback, Int
    private const val TARGET_REFRESH_NS = 1_000_000_000L
    private const val WEATHER_LOG_MIN_MS = 60_000L

    /** One-line weather summary for the logs (rounded so slow daylight drift does not spam). */
    internal fun weatherSummary(w: WeatherSnapshot, intensity: Int): String = String.format(
        java.util.Locale.ROOT,
        "snowing=%b raining=%b fog=%.2f daylight=%.2f twilight=%.2f tempC=%s intensity=%d wind=%.1fkph from=%.0f",
        w.snowing, w.raining, w.fog, w.daylight, w.twilight,
        w.tempC?.let { String.format(java.util.Locale.ROOT, "%.1f", it) } ?: "null",
        intensity, w.windKph, w.windFromDeg,
    )

    /** Per app renderer. Touched only on that renderer's GL thread, except creation/listing. */
    private class SmokeState {
        var smoke: SmokeRenderer? = null
        var disabled = false
        val drawPoint = DrawPoint()
        val nativity = NativityScene()
        var light = SceneLight()
        val smoother = Smoother(4f)
        val clock = FrameClock()
        var target: SmokeParams? = null
        var targetAtNs = 0L
        var frozen = false
        var lastIntensity = -1
        var intensityChanged = false
        var placement: Placement? = null
        var sceneGen = -1
        var surfaceW = 0
        var surfaceH = 0
        var loggedFirstDraw = false
        var loggedLost = false
        val mvp = FloatArray(16)
        val tileMvp = FloatArray(16)
        val i1 = IntArray(1)

        /** Fails at most once per renderer: logs and turns the smoke off for it. */
        fun fail(what: String, t: Throwable?) {
            if (!disabled) Log.w("smoke off for renderer ${SceneHooks.id(this)}: $what", t)
            disabled = true
        }

        fun create(): Boolean {
            smoke?.forget()
            smoke = null
            light = SceneLight()
            val r = SmokeRenderer()
            if (!r.create()) { fail("GL program could not be built", null); return false }
            smoke = r
            Log.i("smoke GL ready for renderer ${SceneHooks.id(this)}")
            return true
        }
    }

    private class SceneRec(val id: Int, val gen: Int)

    private val states = WeakHashMap<Any, SmokeState>()
    private val scenes = WeakHashMap<Any, SceneRec>()
    private var sceneGenCounter = 0
    private val current = ThreadLocal<SmokeState?>()

    @Volatile private var env: Env? = null

    /**
     * JDK-only signal for a hot reload: the new generation sets it once every old hook is gone, and
     * this generation's pref listener then closes itself on its next callback.
     */
    val retired = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Installs the smoke hooks. Returns their handles; an empty list means the feature is off (logged). */
    fun install(module: XposedModule, cl: ClassLoader, t: ResolvedTargets, app: Application): List<HookHandle> {
        if (!t.smokeReady) {
            Log.w("smoke off: unresolved targets ${t.missingRequired().filter { it != "effectsCreateView" }}")
            return emptyList()
        }
        fun ref(name: String, r: MethodRef?): Method? =
            try {
                r?.resolve(cl)
            } catch (e: Throwable) {
                Log.w("smoke target $name not loadable: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        val created = ref("onSurfaceCreated", t.onSurfaceCreated)
        val changed = ref("onSurfaceChanged", t.onSurfaceChanged)
        val frame = ref("onDrawFrame", t.onDrawFrame)
        val bind = ref("layerBind", t.layerBind)
        val draw = ref("layerDraw", t.layerDraw)
        val tiles = ref("layerTiles", t.layerTiles)
        val setup = ref("landscapeSetup", t.landscapeSetup)
        if (created == null || changed == null || frame == null || bind == null || draw == null) {
            Log.w("smoke off: a required renderer or layer method could not be loaded")
            return emptyList()
        }
        // Renderer class sanity: the callbacks must belong to the resolved renderer.
        try {
            val rc = resolveType(cl, t.renderer!!)
            if (created.declaringClass != rc) Log.w("renderer callbacks are not declared on ${t.renderer}; continuing")
        } catch (_: Throwable) { }

        env = Env(app)
        val handles = ArrayList<HookHandle>()
        try {
            handles += module.hook(created).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val r = chain.proceed()
                guard("onSurfaceCreated") {
                    val s = stateFor(chain.thisObject)
                    s.smoke?.forget() // the old context is gone; its names mean nothing now
                    s.smoke = null
                    s.disabled = false
                    s.nativity.surfaceCreated()
                    s.create()
                }
                r
            }
            handles += module.hook(changed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val r = chain.proceed()
                guard("onSurfaceChanged") {
                    val s = stateFor(chain.thisObject)
                    s.surfaceW = (chain.getArg(1) as? Int) ?: 0
                    s.surfaceH = (chain.getArg(2) as? Int) ?: 0
                    s.nativity.surfaceChanged()
                }
                r
            }
            handles += module.hook(frame).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                guard("onDrawFrame") {
                    val s = stateFor(chain.thisObject)
                    s.drawPoint.frameStart()
                    s.nativity.frameStart(chain.thisObject, env?.settings)
                    if (s.drawPoint.lost && !s.loggedLost) {
                        s.loggedLost = true
                        Log.w("smoke has nowhere to draw: layer ${s.drawPoint.nearLayer} came up without its tiles (tiles hook: ${tiles != null})")
                    }
                    current.set(s)
                }
                try {
                    chain.proceed()
                } finally {
                    current.remove()
                }
            }
            if (setup != null) {
                handles += module.hook(setup).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val r = chain.proceed()
                    guard("setup") {
                        val id = chain.getArg(0) as? Int
                        val land = chain.thisObject
                        if (id != null && land != null) recordScene(land, id)
                    }
                    r
                }
            } else {
                Log.w("scene setup hook unavailable: using pref $SELECTED_SCENE for the scene id")
            }
            handles += module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                guard("layerBind") { onLayerBind(chain.thisObject, (chain.getArg(0) as? Int) ?: -1) }
                chain.proceed()
            }
            // One of the two: counting single tiles is only right in versions that always draw four.
            handles += module.hook(tiles ?: draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val r = chain.proceed()
                val s = current.get()
                val x = (chain.getArg(0) as? Float) ?: Float.NaN
                val y = (chain.getArg(1) as? Float) ?: Float.NaN
                if (tiles != null) s?.nativity?.layerTiles(x, y, (chain.getArg(2) as? Float) ?: Float.NaN, (chain.getArg(3) as? Int) ?: -1)
                else s?.nativity?.layerDraw(x, y, (chain.getArg(2) as? Int) ?: -1)
                if (s != null && !s.disabled) {
                    try {
                        if (tiles != null) {
                            if (s.drawPoint.onTiles((chain.getArg(2) as? Float) ?: Float.NaN)) drawSmoke(s, (chain.getArg(3) as? Int) ?: -1)
                        } else {
                            if (s.drawPoint.onLayerDraw(x)) drawSmoke(s, (chain.getArg(2) as? Int) ?: -1)
                        }
                    } catch (e: Throwable) {
                        s.fail("draw failed", e)
                    }
                }
                r
            }
        } catch (e: Throwable) {
            Log.w("smoke hooks failed to install; removing the ones that went in", e)
            handles.forEach { runCatching { it.unhook() } }
            return emptyList()
        }
        Log.i("smoke hooks installed (${handles.size})")
        return handles
    }

    /** Target-app renderer objects with live smoke state, for a hot reload to carry over. */
    fun liveRenderers(): List<Any> = synchronized(states) { states.keys.filterNotNull() }

    /** Landscape object -> scene id, for a hot reload to carry over (only boxed Ints and app objects). */
    fun sceneIds(): Map<Any, Int> = synchronized(scenes) { scenes.entries.associate { it.key to it.value.id } }

    /**
     * After a hot reload: recreate empty state for renderers the old code knew. GL objects come
     * lazily on the next draw. A scene id the new setup hook already recorded is newer and kept.
     */
    fun restore(renderers: List<*>?, sceneIds: Map<*, *>?) {
        renderers?.forEach { r -> if (r != null) stateFor(r) }
        sceneIds?.forEach { (k, v) ->
            if (k != null && v is Int) synchronized(scenes) {
                if (scenes[k] == null) scenes[k] = SceneRec(v, ++sceneGenCounter)
            }
        }
        Log.i("restored ${renderers?.size ?: 0} renderer(s), ${sceneIds?.size ?: 0} scene(s)")
    }


    // ---- internals ----

    private inline fun guard(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            val s = current.get()
            if (s != null) s.fail(what, e) else Log.w("$what hook step failed", e)
        }
    }

    private fun id(o: Any) = Integer.toHexString(System.identityHashCode(o))

    private fun stateFor(renderer: Any?): SmokeState {
        requireNotNull(renderer) { "no renderer instance" }
        synchronized(states) {
            return states.getOrPut(renderer) { SmokeState() }
        }
    }

    private fun recordScene(landscape: Any, sceneId: Int) {
        synchronized(scenes) {
            val old = scenes[landscape]
            if (old != null && old.id == sceneId) return
            scenes[landscape] = SceneRec(sceneId, ++sceneGenCounter)
        }
        Log.i("scene $sceneId (landscape ${id(landscape)}) placement=${Placements.forScene(sceneId) != null}")
    }

    /** Layer counts H from anchors.md 2d, used until a frame has been observed. */
    private fun tableLayers(scene: Int) = when (scene) { 0, 1, 2 -> 5; 10 -> 2; else -> 0 }

    private fun onLayerBind(landscape: Any?, layer: Int) {
        val s = current.get() ?: return
        if (landscape == null) return
        val e = env ?: return
        val rec = synchronized(scenes) { scenes[landscape] }
        val scene: Int
        if (rec != null) {
            if (rec.gen != s.sceneGen) { s.sceneGen = rec.gen; s.drawPoint.sceneChanged(); s.nativity.sceneChanged() }
            scene = rec.id
        } else {
            scene = e.prefScene()
        }
        s.nativity.layerBind(landscape, scene, layer, e.settings) { e.weather() }
        if (s.disabled) return
        val pl = Placements.forScene(scene)
        s.placement = pl
        s.drawPoint.onLayerBind(layer, pl != null && e.settings.enabled, tableLayers(scene))
    }

    private fun drawSmoke(s: SmokeState, loc: Int) {
        val e = env ?: return
        val pl = s.placement ?: return
        if (loc < 0) return
        if (s.smoke == null && !s.create()) return
        val dp = s.drawPoint
        val w = dp.tileWidth
        if (!(w > 0f) || !w.isFinite()) return

        val now = System.nanoTime()
        val tgt = s.target
        if (tgt == null || now - s.targetAtNs >= TARGET_REFRESH_NS || now < s.targetAtNs) {
            val snap = e.weather() ?: return
            s.frozen = e.settings.batterySaver
            val intensity = e.settings.intensity
            if (intensity != s.lastIntensity) { s.lastIntensity = intensity; s.intensityChanged = true }
            val p = SmokeModel.params(snap, snap.minuteOfDay, intensity)
            s.target = p
            s.targetAtNs = now
            e.logWindOnce(snap.windKph, snap.windFromDeg, p.lean)
            e.noteWeather(snap, intensity)
        }
        s.clock.tick(now, s.frozen)
        // The smoother keeps ticking (allocation-free once settled) so the plume can ramp up later.
        // While frozen (dt = 0) an intensity change is applied at once instead of never.
        val p = s.smoother.step(s.target!!, s.clock.dtSec, snap = s.frozen && s.intensityChanged)
        s.intensityChanged = false
        // Nothing to draw: skip the GL readback entirely (warm days are smoke-free most of the time).
        if (p.amount <= SmokeRenderer.NO_SMOKE && s.target!!.amount <= SmokeRenderer.NO_SMOKE) return

        // MVP readback: once per frame, at the draw point. The mountain program is current and
        // `loc` was just uploaded with S × T(the last tile drawn) (anchors.md 2d).
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, s.i1, 0)
        val prog = s.i1[0]
        if (prog == 0) return
        GLES20.glGetUniformfv(prog, loc, s.mvp, 0)
        // Placement.y is a screen fraction from the top; m13 is the same for every tile (shift moves x only).
        val baseY = TileMath.localYForScreenFraction(s.mvp, pl.y)
        if (baseY.isNaN()) return

        val first = TileMath.firstCopy(s.mvp, w, pl.x)
        val last = TileMath.lastCopy(s.mvp, w, pl.x)
        if (!s.loggedFirstDraw) {
            s.loggedFirstDraw = true
            // Chimney screen x (fraction from the left) of every copy in reach; the visible one should
            // read ~0.72-0.75 at the default scroll.
            val xs = (first..last).joinToString(",") { k ->
                TileMath.shift(s.mvp, k * w, s.tileMvp)
                String.format(java.util.Locale.ROOT, "%.3f", TileMath.screenXFraction(s.tileMvp, pl.x * w))
            }
            Log.d(
                "first draw renderer=${id(s)} surface=${s.surfaceW}x${s.surfaceH} layer=${dp.nearLayer} " +
                    "w=$w plX=${pl.x} chimneyScreenX=[$xs] baseY=$baseY screenY=${pl.y} up=${TileMath.up(s.mvp)} m0=${s.mvp[0]} m5=${s.mvp[5]} m12=${s.mvp[12]} m13=${s.mvp[13]} " +
                    "amount=${p.amount} sceneLight=${s.light.read(prog)} frozen=${s.frozen} weather[${e.weatherSummary}]",
            )
        }

        val smoke = s.smoke ?: return
        val light = if (s.light.read(prog)) s.light else null
        for (k in first..last) {
            TileMath.shift(s.mvp, k * w, s.tileMvp)
            smoke.draw(s.tileMvp, w, baseY, pl, p, s.clock.timeSec, light)
        }
    }

    /**
     * Process-wide inputs: the app's default prefs (opened lazily, since they are unavailable before
     * first unlock), weather, and the battery-saver inputs, which are binder calls and so refreshed
     * at most every 5 s rather than per frame.
     */
    private class Env(private val app: Application) {
        private val prefsName = app.packageName + "_preferences"
        @Volatile private var cachedPrefs: SharedPreferences? = null
        @Volatile private var weatherSource: WeatherSource? = null
        private var nextPrefsTryMs = 0L
        private var windLogged = false

        private val power = Throttled(5_000L, SystemClock::elapsedRealtime) {
            app.getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: false
        }
        private val battery = Throttled(5_000L, SystemClock::elapsedRealtime) { readBattery() }
        private val sceneFromPrefs = Throttled(2_000L, SystemClock::elapsedRealtime) {
            try { prefs()?.getInt(SELECTED_SCENE, -1) ?: -1 } catch (_: ClassCastException) { -1 }
        }

        val settings = Settings({ prefs() }, powerSave = { power.value() }, batteryPercent = { battery.value() })

        @Synchronized
        fun prefs(): SharedPreferences? {
            cachedPrefs?.let { return it }
            val now = SystemClock.elapsedRealtime()
            if (now < nextPrefsTryMs) return null
            nextPrefsTryMs = now + 10_000L
            return try {
                app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).also { cachedPrefs = it }
            } catch (e: Exception) {
                Log.w("app prefs not available yet (${e.javaClass.simpleName}); retrying in 10 s")
                null
            }
        }

        fun weather() = (weatherSource ?: synchronized(this) {
            weatherSource ?: prefs()?.let { WeatherSource(it, retired = retired, onRetired = { Log.i("old generation sees retired flag: closing its pref listener") }).also { w -> weatherSource = w } }
        })?.snapshot()

        fun prefScene(): Int = sceneFromPrefs.value()

        fun close() {
            weatherSource?.close()
            weatherSource = null
        }

        /** Latest [weatherSummary] seen (for the first-draw line); "?" until the first snapshot. */
        @Volatile var weatherSummary: String = "?"
            private set
        private var loggedSummary: String? = null
        private var loggedAtMs = 0L

        /**
         * Called on each target refresh (~1 s): keeps [weatherSummary] current and logs it at INFO when
         * it changes, at most once a minute (a change inside the minute is logged at the next refresh
         * after it, if it still differs from the last logged line).
         */
        @Synchronized
        fun noteWeather(w: WeatherSnapshot, intensity: Int) {
            val sum = SceneHooks.weatherSummary(w, intensity)
            weatherSummary = sum
            if (sum == loggedSummary) return
            val now = SystemClock.elapsedRealtime()
            if (loggedSummary != null && now - loggedAtMs < WEATHER_LOG_MIN_MS) return
            loggedSummary = sum
            loggedAtMs = now
            Log.i("weather $sum")
        }

        /** Once per process at debug level: raw wind prefs next to what the model made of them (carry-over note 8). */
        fun logWindOnce(kph: Float, fromDeg: Float, lean: Float) {
            if (windLogged) return
            windLogged = true
            val p = prefs() ?: return
            fun s(k: String) = try { p.all[k]?.toString() } catch (_: Exception) { null }
            val appSign = run {
                val k = s(Keys.WIND_KPH)?.toFloatOrNull(); val d = s(Keys.WIND_DEGREE)?.toFloatOrNull()
                if (k != null && d != null) Math.signum(k * Math.cos(Math.toRadians(d.toDouble())).toFloat()) else null
            }
            Log.d(
                "wind raw live=${s(Keys.LIVE_WEATHER)} kph=${s(Keys.WIND_KPH)} deg=${s(Keys.WIND_DEGREE)} " +
                    "manual=${s(Keys.WIND_MANUAL)} | model kph=$kph from=$fromDeg lean=$lean | app kph·cos(deg) sign=$appSign",
            )
        }

        private fun readBattery(): Int {
            val bm = app.getSystemService(BatteryManager::class.java)
            val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: Int.MIN_VALUE
            if (cap in 0..100) return cap
            val i: Intent? = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            return if (level >= 0 && scale > 0) level * 100 / scale else 100
        }
    }
}
