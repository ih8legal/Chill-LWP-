package io.github.ih8legal.chillcabin.gl

import android.opengl.GLES20
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The light of the scene, taken from the app's own hill shader (anchors.md 2e). At the draw point that
 * program is current and holds this frame's values for the nearest hill, and the sky gradient is bound
 * to a texture unit. The plume colours itself from the same inputs, so it follows whatever the app does
 * with them: sunrise and sunset palettes, seasons, the haze slider, weather.
 *
 * Not available (an app version without these uniforms): [read] returns false and the plume falls back
 * to the fixed colours of SmokeModel. One instance per GL context.
 */
class SceneLight {
    private var program = 0
    private var usable = false
    private val loc = IntArray(NAMES.size)
    private val v = FloatArray(4)
    private val i1 = IntArray(1)

    /** Texture unit of the sky gradient (v 0 = top of the sky, 1 = horizon). */
    var skyUnit = 0
        private set
    /** uHill: colour of the nearest hill's top, HDR applied; w = 1. */
    val hill = FloatArray(4)
    /** uSun: colour of sunlit haze, HDR applied; w = how far sunlit haze is that colour rather than the sky's. */
    val sun = FloatArray(4)
    /** uAir: HDR factor, share of sunlit haze in the air, haze between the viewer and the plume top. */
    val air = FloatArray(3)

    /** Reads the current values from [prog], the app's hill program. No allocation after the first call. */
    fun read(prog: Int): Boolean {
        if (prog != program) {
            program = prog
            for (i in NAMES.indices) loc[i] = GLES20.glGetUniformLocation(prog, NAMES[i])
            usable = loc.all { it >= 0 }
        }
        if (!usable) return false
        GLES20.glGetUniformiv(prog, loc[0], i1, 0)
        skyUnit = i1[0]
        val hdr = scalar(1); val fog = scalar(2); val weight = scalar(3)
        GLES20.glGetUniformfv(prog, loc[4], v, 0)
        val lightY = v[1]
        GLES20.glGetUniformfv(prog, loc[5], v, 0)
        val r = v[0]; val g = v[1]; val b = v[2]
        GLES20.glGetUniformfv(prog, loc[6], hill, 0)
        for (k in 0..2) hill[k] *= hdr
        hill[3] = 1f
        val presence = sunPresence(r, g, b, lightY)
        val bright = max(1.1f, hdr)
        sun[0] = r * bright; sun[1] = g * bright; sun[2] = b * bright
        sun[3] = max(weight, 0.55f * presence).coerceIn(0f, 1f)
        air[0] = hdr
        air[1] = sunShare(presence, fog)
        air[2] = haze(fog)
        return true
    }

    private fun scalar(i: Int): Float { GLES20.glGetUniformfv(program, loc[i], v, 0); return v[0] }

    companion object {
        private val NAMES = arrayOf(
            "u_SkyGradient", "u_HDR", "u_FogDensity", "u_SunHazeWeight", "u_LightPos", "u_SunColor", "u_ColorTop",
        )

        /** mountains.frag: how much sun there is, 0 at night; [lightY] is the sun's height, 0 = mid screen. */
        fun sunPresence(r: Float, g: Float, b: Float, lightY: Float): Float {
            val t = ((lightY + 0.55f) / 0.65f).coerceIn(0f, 1f)
            return min(1f, 0.85f * sqrt(r * r + g * g + b * b)) * t * t * (3f - 2f * t)
        }

        /** mountains.frag: share of the haze that is sunlit, without its glow close to the sun. */
        fun sunShare(presence: Float, fogDensity: Float): Float =
            (0.35f * presence * (fogDensity / 0.16f).coerceIn(0f, 1.5f)).coerceIn(0f, 0.85f)

        /**
         * Haze in front of the plume top, 0..1, from the app's fog density: about 0.1 on a clear day, 0.9
         * and up in thick fog; the app's haze slider scales it.
         */
        fun haze(fogDensity: Float): Float = (1f - kotlin.math.exp(-1.5f * max(0f, fogDensity))).coerceIn(0f, 1f)
    }
}
