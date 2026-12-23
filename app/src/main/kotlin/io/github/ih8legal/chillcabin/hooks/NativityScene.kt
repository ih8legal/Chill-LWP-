package io.github.ih8legal.chillcabin.hooks

import android.opengl.GLES20
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.gl.NativityRenderer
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

    private var spot: NativitySpot? = null
    private var target = NativityLook(0f, 0f)
    private var star = 0f
    private var light = 0f
    private var size = 0f
    private var settled = false
    private var frozen = false
    private var targetAtNs = 0L

    /** Width of the screen in the app's units, read from its projection once per surface size. */
    private var worldW = 0f

    /** Screen x fraction of the nativity in the last frame that drew its hill; the star uses it. */
    private var lastX = Float.NaN
    private var starShown = false
    private var appStarHidden: Boolean? = null
    private var framesToAppStarCheck = 0
    private var logged = false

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
    fun surfaceCreated() { gl?.forget(); gl = null; off = false; worldW = 0f }

    fun surfaceChanged() { worldW = 0f; lastX = Float.NaN; targetAtNs = 0L; framesToAppStarCheck = 0 }

    fun sceneChanged() { lastX = Float.NaN; logged = false }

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
    fun layerBind(scene: Int, layer: Int, settings: Settings, weather: () -> WeatherSnapshot?) = safely("layer $layer") {
        val s = NativitySpots.forScene(scene)
        spot = s
        when (point.onLayerBind(layer, s?.layer ?: -1)) {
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
                val x = point.screenX(s!!.x, worldW, s.restX)
                lastX = x
                if (light > 0f && x in VISIBLE && ready()) gl!!.drawScene(x, s.y, s.starY, size, light)
                if (!logged && star > 0f) {
                    logged = true
                    Log.i("nativity: scene=$scene x=$x worldW=$worldW star=$star light=$light size=$size")
                }
            }
        }
    }

    /** After the app drew one tile at [x]; [loc] is where it just uploaded that tile's matrix. */
    fun layerDraw(x: Float, loc: Int) = safely("tile") {
        if (!point.onLayerDraw(x) || worldW > 0f || loc < 0) return@safely
        // S x T(tile) with S = ortho(0, worldW, ...): m0 = 2 / worldW (anchors.md 2c).
        val prog = IntArray(1); val m = FloatArray(16)
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, prog, 0)
        if (prog[0] == 0) return@safely
        GLES20.glGetUniformfv(prog[0], loc, m, 0)
        if (m[0].isFinite() && m[0] > 1e-9f) worldW = 2f / m[0]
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
                val test = settings.nativityTestDay
                val d = LocalDate.now()
                if (test > 0) NativityModel.look(12, test, w.daylight)
                else NativityModel.look(d.monthValue, d.dayOfMonth, w.daylight)
            }
            size = settings.nativitySize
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

    private companion object {
        const val REFRESH_NS = 500_000_000L
        /** Screen x fractions from which the star or its light can still reach the screen. */
        val VISIBLE = -0.4f..1.4f
    }
}
