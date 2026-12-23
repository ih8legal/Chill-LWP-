package io.github.ih8legal.chillcabin.hooks

import android.opengl.GLES20
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.gl.NativityRenderer
import io.github.ih8legal.chillcabin.model.Ground
import io.github.ih8legal.chillcabin.model.NativityLook
import io.github.ih8legal.chillcabin.model.NativityModel
import io.github.ih8legal.chillcabin.model.NativitySpot
import io.github.ih8legal.chillcabin.model.NativitySpots
import io.github.ih8legal.chillcabin.model.WeatherSnapshot
import io.github.ih8legal.chillcabin.prefs.Settings
import java.time.LocalDate

/**
 * The Christmas star and nativity of one app renderer (GL thread only). [SceneHooks] forwards its
 * hook calls here. Every entry point catches its own failures, so nothing here can stop the smoke.
 */
class NativityScene {
    private val point = NativityPoint()
    private val clock = FrameClock()
    private var gl: NativityRenderer? = null
    private var off = false

    private var target = NativityLook(0f, 0f)
    private var star = 0f
    private var light = 0f
    private var settled = false
    private var frozen = false
    private var targetAtNs = 0L

    /** The screen in the app's units, read from its projection once per surface size. */
    private var worldW = 0f
    private var worldH = 0f

    /** The hill as last measured: its texture, top and width say when it has to be measured again. */
    private var hillTexture = 0
    private var foot: Ground.Foot? = null
    private var footTexture = 0
    private var footTop = Float.NaN
    private var footWidth = Float.NaN
    private var failures = 0
    private var lastMeasureNs = 0L

    /** Screen x fraction of the nativity in the last frame that drew its hill; the star uses it. */
    private var lastX = Float.NaN
    private var starShown = false
    private var appStarHidden: Boolean? = null
    private var framesToAppStarCheck = 0

    private inline fun safely(what: String, block: () -> Unit) {
        if (off) return
        try {
            block()
        } catch (e: Throwable) {
            off = true
            Log.w("nativity off for this renderer: $what", e)
        }
    }

    /** New GL context: the old handles mean nothing now. */
    fun surfaceCreated() { gl?.forget(); gl = null; off = false; worldW = 0f; foot = null; failures = 0 }

    fun surfaceChanged() { worldW = 0f; foot = null; failures = 0; lastX = Float.NaN; targetAtNs = 0L; framesToAppStarCheck = 0 }

    fun sceneChanged() { lastX = Float.NaN; foot = null; failures = 0 }

    /**
     * Start of a frame: hides the app's own star while ours was in the last frame, else gives it back.
     * Not behind [off]: after a failure ours is gone, and the app's star must still come back.
     */
    fun frameStart(appRenderer: Any?, settings: Settings?) {
        point.frameStart()
        val hide = starShown
        starShown = false
        if (appRenderer == null || settings == null) return
        // Written on a change (the first frame counts, for a hot reload that left it hidden) and, while
        // hiding, once in a while: the app sets its flag again when the surface changes.
        if (hide != appStarHidden || (hide && --framesToAppStarCheck <= 0)) {
            framesToAppStarCheck = 60
            appStarHidden = hide
            AppStar.setShown(appRenderer, !hide && settings.easterEggs)
        }
    }

    /** Before the app draws layer [layer] of scene [scene]. */
    fun layerBind(landscape: Any, scene: Int, layer: Int, settings: Settings, weather: () -> WeatherSnapshot?) = safely("layer $layer") {
        val s = NativitySpots.forScene(scene)
        when (point.onLayerBind(layer, if (s != null) NativitySpots.LAYER else -1)) {
            NativityPoint.Moment.NONE -> Unit
            NativityPoint.Moment.STAR -> {
                update(settings, weather)
                if (star > 0f && lastX in VISIBLE && ready()) {
                    val k = star * NativityModel.twinkle(clock.timeSec)
                    gl!!.drawStar(lastX, s!!.starY, k, NativityModel.starSize(star))
                    starShown = true
                }
            }
            NativityPoint.Moment.SCENE -> {
                if (star <= 0f && light <= 0f) return@safely
                val f = ground(landscape, scene, s!!) ?: return@safely
                val x = point.screenX(f.u, worldW, s.restX)
                lastX = x
                if (light > 0f && x in VISIBLE && ready()) gl!!.drawScene(x, f.y / worldH, s.starY, NativitySpots.SIZE, light)
            }
        }
    }

    /** After the app drew one tile at [x]; [loc] is where it just uploaded that tile's matrix. */
    fun layerDraw(x: Float, y: Float, loc: Int) = safely("tile") {
        if (!point.onLayerDraw(x, y)) return@safely
        GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, i1, 0) // the hill's own picture (anchors.md 2d)
        hillTexture = i1[0]
        if (worldW > 0f || loc < 0) return@safely
        // S x T(tile) with S = ortho(0, worldW, worldH, 0): m0 = 2 / worldW, m5 = -2 / worldH (anchors.md 2c).
        val prog = IntArray(1); val m = FloatArray(16)
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, prog, 0)
        if (prog[0] == 0) return@safely
        GLES20.glGetUniformfv(prog[0], loc, m, 0)
        if (m[0].isFinite() && m[0] > 1e-9f && m[5].isFinite() && m[5] < -1e-9f) {
            worldW = 2f / m[0]
            worldH = -2f / m[5]
        }
    }

    /**
     * The place the nativity stands on, measured from the hill's picture when the hill is new. Null
     * while it is not known (the first frame of a scene) or when it can't be measured: a nativity in
     * the wrong place would be worse than none, so then only this scene goes without.
     */
    private fun ground(landscape: Any, scene: Int, s: NativitySpot): Ground.Foot? {
        val w = point.hillWidth; val top = point.hillY
        if (!(worldW > 0f) || !(w > 0f) || !top.isFinite() || hillTexture == 0) return null
        // The width is a difference of two scroll positions, so it wobbles in the last digit while swiping.
        if (hillTexture != footTexture || top != footTop || !(Math.abs(w - footWidth) < 0.5f)) {
            foot = null; failures = 0; lastX = Float.NaN
            footTexture = hillTexture; footTop = top; footWidth = w
        }
        foot?.let { return it }
        if (failures >= MAX_FAILURES || point.nearLayer <= NativitySpots.LAYER || !ready()) return null
        // Reading back from the GPU stalls it: never more than a few times a second, whatever the app does.
        val now = System.nanoTime()
        if (lastMeasureNs != 0L && now - lastMeasureNs in 0 until MEASURE_GAP_NS) return null
        lastMeasureNs = now
        val h = LayerHeights.find(landscape, point.nearLayer, worldH - point.nearY, NativitySpots.LAYER)
        val stable = NativitySpots.SIZE * worldW
        val reach = (NativitySpots.REACH * worldW + stable) / w
        val ridge = if (h.isNaN()) null else gl!!.ridge(hillTexture, s.x - reach, s.x + reach)
        val f = ridge?.let { Ground.foot(it, s.x - reach, s.x + reach, w, h, top, stable, s.x) }
        if (f == null) {
            if (++failures == MAX_FAILURES) Log.w("nativity: no ground found in scene $scene (hill height=$h ridge=${ridge != null}); not shown there")
            return null
        }
        foot = f
        Log.i("nativity: scene=$scene stands at u=${f.u} (looked near ${s.x}) y=${f.y / worldH} of the screen; hill top=$top height=$h")
        return f
    }

    private fun ready(): Boolean {
        if (gl != null) return true
        val r = NativityRenderer()
        if (!r.create()) { off = true; return false }
        gl = r
        return true
    }

    /** Once a frame: refreshes the target twice a second and eases toward it. */
    private fun update(settings: Settings, weather: () -> WeatherSnapshot?) {
        val now = System.nanoTime()
        if (targetAtNs == 0L || now - targetAtNs >= REFRESH_NS || now < targetAtNs) {
            frozen = settings.batterySaver
            target = if (!settings.nativityEnabled) NativityLook(0f, 0f) else {
                val w = weather() ?: return
                val d = LocalDate.now()
                NativityModel.look(d.monthValue, d.dayOfMonth, w.daylight)
            }
            targetAtNs = now
        }
        clock.tick(now, frozen)
        val a = if (!settled || frozen) 1f else 1f - Math.exp(-clock.dtSec / 0.8).toFloat()
        settled = true
        star = ease(star, target.star, a)
        light = ease(light, target.light, a)
    }

    private fun ease(from: Float, to: Float, a: Float): Float {
        val v = from + (to - from) * a
        return if (Math.abs(to - v) < 0.002f) to else v
    }

    private val i1 = IntArray(1)

    private companion object {
        const val MAX_FAILURES = 5
        const val MEASURE_GAP_NS = 200_000_000L
        const val REFRESH_NS = 500_000_000L
        /** Screen x fractions from which the star or its light can still reach the screen. */
        val VISIBLE = -0.4f..1.4f
    }
}
