package io.github.ih8legal.chillcabin.gl

import android.opengl.GLES20
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Draws one chimney-smoke quad. One instance per app renderer / GL context; call only on its GL thread.
 *
 * Signatures (consumed by Task 8):
 * - `create(): Boolean` in the context's onSurfaceCreated; false + log on compile/link failure.
 * - `draw(mvp, tileW, baseY, pl, p, timeSec)`: call right after the app's 4th layerDraw of the near layer.
 *   [mvp] is the 16-float column-major MVP of ONE tile (S x T(tile), read back after layerDraw). The
 *   quad is built in TILE-LOCAL coordinates (x across [tileW]; [baseY] = the chimney base's local y
 *   from TileMath.localYForScreenFraction) and that MVP places it, so no tile x/y is passed. The plume
 *   grows toward the top of the screen (local sign(mvp[5])). Sky height = 2/|mvp[5]|. Call once per
 *   tile that should carry a plume. [timeSec] is wrapped internally (period 20 s, seamless). [light]
 *   colours it from the app's own scene light; null uses the fixed colours in [SmokeParams].
 *   No allocation; all GL state changed is restored.
 * - `release()` deletes GL objects; `forget()` drops handles without GL calls (after context loss).
 */
class SmokeRenderer {
    private var program = 0
    private var vbo = 0
    private var attr = -1
    private var uMvp = -1; private var uRect = -1; private var uBase = -1; private var uP = -1
    private var uTint = -1; private var uFog = -1; private var uTime = -1
    private var uSky = -1; private var uHill = -1; private var uSun = -1; private var uAir = -1

    private val rect = FloatArray(4)
    private val col = FloatArray(4)
    private val i1 = IntArray(1)
    private val i4 = IntArray(4)

    companion object {
        private const val PERIOD = 20f
        /** Amounts at or below this draw nothing. */
        const val NO_SMOKE = 0.003f
    }

    /** Builds the program and the quad. False + log on a compile or link failure. */
    fun create(): Boolean {
        val vs = compile(GLES20.GL_VERTEX_SHADER, SmokeShader.VERT, "vertex") ?: return false
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_ATTRIBS, i1, 0)
        attr = maxOf(i1[0] - 1, 1)
        program = link(vs)
        GLES20.glDeleteShader(vs)
        if (program == 0) return false
        val quad = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(quad).position(0)
        val prevArray = bound(GLES20.GL_ARRAY_BUFFER_BINDING)
        GLES20.glGenBuffers(1, i1, 0); vbo = i1[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, prevArray)
        return true
    }

    /** Links [vs] with the plume fragment shader and reads its uniform slots. 0 on failure (logged). */
    private fun link(vs: Int): Int {
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, SmokeShader.FRAG, "fragment") ?: return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs); GLES20.glAttachShader(prog, fs)
        // Highest attribute index: the app's mountain/tree programs use low ones with VBO-offset pointers.
        GLES20.glBindAttribLocation(prog, attr, "aPos")
        GLES20.glLinkProgram(prog)
        GLES20.glDetachShader(prog, vs); GLES20.glDetachShader(prog, fs)
        GLES20.glDeleteShader(fs)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, i1, 0)
        if (i1[0] == 0) {
            Log.w("smoke program link failed: " + GLES20.glGetProgramInfoLog(prog))
            GLES20.glDeleteProgram(prog); return 0
        }
        uMvp = GLES20.glGetUniformLocation(prog, "uMvp"); uRect = GLES20.glGetUniformLocation(prog, "uRect")
        uBase = GLES20.glGetUniformLocation(prog, "uBase"); uP = GLES20.glGetUniformLocation(prog, "uP")
        uTint = GLES20.glGetUniformLocation(prog, "uTint"); uFog = GLES20.glGetUniformLocation(prog, "uFog")
        uTime = GLES20.glGetUniformLocation(prog, "uTime")
        uSky = GLES20.glGetUniformLocation(prog, "uSky"); uHill = GLES20.glGetUniformLocation(prog, "uHill")
        uSun = GLES20.glGetUniformLocation(prog, "uSun"); uAir = GLES20.glGetUniformLocation(prog, "uAir")
        return prog
    }

    fun draw(
        mvp: FloatArray, tileW: Float, baseY: Float,
        pl: Placement, p: SmokeParams, timeSec: Float, light: SceneLight?,
    ) {
        if (program == 0 || p.amount <= NO_SMOKE || mvp.size < 16) return
        val m5 = Math.abs(mvp[5]); if (m5 < 1e-6f) return
        Uniforms.quadRect(tileW, baseY, if (mvp[5] < 0f) -1f else 1f, 2f / m5, pl, p, rect)
        Uniforms.baseColumn(tileW, pl, p, rect, col)
        val t = ((timeSec % PERIOD) + PERIOD) % PERIOD

        // save
        val prevProg = bound(GLES20.GL_CURRENT_PROGRAM)
        val prevArray = bound(GLES20.GL_ARRAY_BUFFER_BINDING)
        val prevElem = bound(GLES20.GL_ELEMENT_ARRAY_BUFFER_BINDING)
        val blendOn = GLES20.glIsEnabled(GLES20.GL_BLEND)
        GLES20.glGetIntegerv(GLES20.GL_BLEND_SRC_RGB, i4, 0)
        val sRgb = i4[0]
        GLES20.glGetIntegerv(GLES20.GL_BLEND_DST_RGB, i4, 0); val dRgb = i4[0]
        GLES20.glGetIntegerv(GLES20.GL_BLEND_SRC_ALPHA, i4, 0); val sA = i4[0]
        GLES20.glGetIntegerv(GLES20.GL_BLEND_DST_ALPHA, i4, 0); val dA = i4[0]
        GLES20.glGetVertexAttribiv(attr, GLES20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, i4, 0)
        val attrWasOn = i4[0] != 0

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniform4f(uRect, rect[0], rect[1], rect[2] - rect[0], rect[3] - rect[1])
        GLES20.glUniform4f(uBase, col[0], col[1], col[2], col[3])
        GLES20.glUniform4f(uP, p.amount, p.snow, Uniforms.swirl(p.turbulence), p.fogBlend)
        GLES20.glUniform3f(uTint, p.tint[0], p.tint[1], p.tint[2])
        GLES20.glUniform3f(uFog, p.fogColour[0], p.fogColour[1], p.fogColour[2])
        GLES20.glUniform1f(uTime, t)
        if (light != null) {
            // The gradient is already bound to that unit by the app; only our sampler is pointed at it.
            GLES20.glUniform1i(uSky, light.skyUnit)
            GLES20.glUniform4f(uHill, light.hill[0], light.hill[1], light.hill[2], light.hill[3])
            GLES20.glUniform4f(uSun, light.sun[0], light.sun[1], light.sun[2], light.sun[3])
            GLES20.glUniform3f(uAir, light.air[0], light.air[1], light.air[2])
        } else {
            GLES20.glUniform4f(uHill, 0f, 0f, 0f, 0f)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(attr, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glEnableVertexAttribArray(attr)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        // restore
        if (!attrWasOn) GLES20.glDisableVertexAttribArray(attr)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, prevArray)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, prevElem)
        GLES20.glBlendFuncSeparate(sRgb, dRgb, sA, dA)
        if (!blendOn) GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(prevProg)
    }

    fun release() {
        if (program != 0) GLES20.glDeleteProgram(program)
        if (vbo != 0) { i1[0] = vbo; GLES20.glDeleteBuffers(1, i1, 0) }
        forget()
    }

    /** Drop handles with no GL calls (context already lost). */
    fun forget() { program = 0; vbo = 0 }

    private fun bound(pname: Int): Int { GLES20.glGetIntegerv(pname, i1, 0); return i1[0] }

    private fun compile(type: Int, src: String, what: String): Int? {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, i1, 0)
        if (i1[0] == 0) {
            Log.w("smoke $what shader compile failed: " + GLES20.glGetShaderInfoLog(s))
            GLES20.glDeleteShader(s); return null
        }
        return s
    }
}
