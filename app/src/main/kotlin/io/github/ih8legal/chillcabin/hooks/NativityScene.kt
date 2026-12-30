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

    /** Where the nativity stands, and the hills as they were when that was measured. */
    private class Stand(val layer: Int, val u: Float, val restX: Float, val y: Float)
    private var stand: Stand? = null
    private val measured = Array(NativityPoint.MAX) { NativityPoint.Layer() }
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
    fun surfaceCreated() { gl?.forget(); gl = null; off = false; worldW = 0f; stand = null; failures = 0 }

    fun surfaceChanged() { worldW = 0f; stand = null; failures = 0; lastX = Float.NaN; targetAtNs = 0L; framesToAppStarCheck = 0 }

    fun sceneChanged() { lastX = Float.NaN; stand = null; failures = 0 }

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
        val s = NativitySpots.forScene(scene) ?: return@safely
        when (point.onLayerBind(layer, stand?.layer ?: -1)) {
            NativityPoint.Moment.NONE -> Unit
            NativityPoint.Moment.STAR -> {
                update(settings, weather)
                if (star <= 0f && light <= 0f) return@safely
                findStand(landscape, scene, s)
                if (star > 0f && lastX in VISIBLE && ready()) {
                    val k = star * NativityModel.twinkle(clock.timeSec)
                    gl!!.drawStar(lastX, s.starY, k, NativityModel.starSize(star))
                    starShown = true
                }
            }
            NativityPoint.Moment.SCENE -> {
                val st = stand ?: return@safely
                val x = point.screenX(st.layer, st.u, worldW, st.restX)
                lastX = x
                if (light > 0f && x in VISIBLE && ready()) gl!!.drawScene(x, st.y, s.starY, NativitySpots.SIZE, light)
            }
        }
    }

    /** After the app drew one tile at [x]; [loc] is where it just uploaded that tile's matrix. */
    fun layerDraw(x: Float, y: Float, loc: Int) = safely("tile") { if (point.onLayerDraw(x, y)) drawn(loc) }

    /** After the app drew all visible tiles of a layer (2.1.2), [w] apart from [x] on; [loc] as in [layerDraw]. */
    fun layerTiles(x: Float, y: Float, w: Float, loc: Int) = safely("tiles") { if (point.onTiles(x, y, w)) drawn(loc) }

    /** A hill was just drawn: notes its picture and, once per surface, the size of the screen. */
    private fun drawn(loc: Int) {
        GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, i1, 0) // the layer's own picture (anchors.md 2d)
        point.onTexture(i1[0])
        if (worldW > 0f || loc < 0) return
        // S x T(tile) with S = ortho(0, worldW, worldH, 0): m0 = 2 / worldW, m5 = -2 / worldH (anchors.md 2c).
        val prog = IntArray(1); val m = FloatArray(16)
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, prog, 0)
        if (prog[0] == 0) return
        GLES20.glGetUniformfv(prog[0], loc, m, 0)
        if (m[0].isFinite() && m[0] > 1e-9f && m[5].isFinite() && m[5] < -1e-9f) {
            worldW = 2f / m[0]
            worldH = -2f / m[5]
        }
    }

    /**
     * Keeps [stand] right for the hills of the last whole frame: measured from their pictures when a
     * hill is new. It stays null while the hills are not known (the first frame of a scene) or when
     * they can't be measured: a nativity in the wrong place would be worse than none, so then only this
     * scene goes without.
     */
    private fun findStand(landscape: Any, scene: Int, s: NativitySpot) {
        val layers = point.lastFrame
        val near = layers.indexOfLast { it.tiles >= 2 }
        if (!(worldW > 0f) || near < 2 || (1..near).any { layers[it].tiles < 2 || layers[it].texture == 0 || !(layers[it].width > 0f) }) return
        if ((1 until layers.size).any { if (it <= near) !layers[it].sameAs(measured[it]) else measured[it].tiles >= 2 }) {
            stand = null; failures = 0; lastX = Float.NaN
            for (i in layers.indices) measured[i].copyFrom(layers[i])
        }
        if (stand != null || failures >= MAX_FAILURES || !ready()) return
        // Right after a rebuild the last frame still shows the old hills. Their heights do not fit the
        // new landscape then, so nothing is read back, and the next frame has the new ones.
        val heights = LayerHeights.find(landscape, near, worldH - measured[near].y)
        if (heights != null) {
            // Reading back from the GPU stalls it: never more than a few times a second, whatever the app does.
            val now = System.nanoTime()
            if (lastMeasureNs != 0L && now - lastMeasureNs in 0 until MEASURE_GAP_NS) return
            lastMeasureNs = now
            stand = measure(heights, s, near)
        } else {
            lastProblem = "layer heights unknown, nearest is $near at ${measured[near].y}"
        }
        val st = stand
        if (st != null) {
            Log.i("nativity: scene=$scene stands on layer ${st.layer} at x=${st.restX} (looked near ${s.restX}) y=${st.y} of the screen")
        } else if (++failures == MAX_FAILURES) {
            Log.w("nativity: no place found in scene $scene ($lastProblem); not shown there")
        }
    }

    private var lastProblem = ""

    private fun measure(heights: FloatArray, s: NativitySpot, near: Int): Stand? {
        // Every layer's tile starts at the same -origin at the default scroll (dk0.O0 is all zeros, only
        // N0 shifts them), so one span of the screen is a span of each picture. Swiping moves nearer hills faster; the default scroll is what is judged.
        val stable = NativitySpots.SIZE * worldW
        val origin = s.x * measured[NativitySpots.LAYER].width - s.restX * worldW
        val from = (s.restX - NativitySpots.REACH) * worldW - stable
        val to = (s.restX + NativitySpots.REACH) * worldW + stable
        val hills = (1..near).map { i ->
            val w = measured[i].width
            val ridge = gl!!.ridge(measured[i].texture, (from + origin) / w, (to + origin) / w)
                ?: run { lastProblem = "layer $i can't be read back"; return null }
            FloatArray(ridge.size) { measured[i].y + ridge[it] * heights[i] }
        }
        val step = (to - from) / hills[0].size
        val trees = FloatArray(near) { Ground.treeTop(it + 1, worldH) }
        val p = Ground.place(hills, trees, step, stable, (s.restX * worldW - from) / step - 0.5f)
            ?: run { lastProblem = "no hill in the pictures"; return null }
        val x = from + (p.column + 0.5f) * step
        return Stand(p.hill + 1, (x + origin) / measured[p.hill + 1].width, x / worldW, p.y / worldH)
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
