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
 * - `draw(mvp, tileW, baseY, pl, p, timeSec, style)`: [style] 0/1/2 = A/B/C (TEMPORARY style picker);
 *   a style whose program did not build draws with A. Call right after the app's 4th layerDraw of the near layer.
 *   [mvp] is the 16-float column-major MVP of ONE tile (S x T(tile), read back after layerDraw). The
 *   quad is built in TILE-LOCAL coordinates (x across [tileW]; [baseY] = the chimney base's local y
 *   from TileMath.localYForScreenFraction) and that MVP places it, so no tile x/y is passed. The plume
 *   grows toward the top of the screen (local sign(mvp[5])). Sky height = 2/|mvp[5]|. Call once per
 *   tile that should carry a plume. [timeSec] is wrapped internally (period 20 s, seamless).
 *   No allocation; all GL state changed is restored.
 * - `release()` deletes GL objects; `forget()` drops handles without GL calls (after context loss).
 */
class SmokeRenderer {
    /** One program per style (TEMPORARY style picker); 0 = not built (falls back to A = [programs][0]). */
    private val programs = IntArray(STYLES)
    private var vbo = 0
    private var attr = -1
    private val uMvp = IntArray(STYLES); private val uRect = IntArray(STYLES); private val uBase = IntArray(STYLES)
    private val uP = IntArray(STYLES); private val uTint = IntArray(STYLES); private val uFog = IntArray(STYLES)
    private val uTime = IntArray(STYLES)

    private val rect = FloatArray(4)
    private val col = FloatArray(4)
    private val i1 = IntArray(1)
    private val i4 = IntArray(4)

    companion object {
        private const val PERIOD = 20f
        /** Amounts at or below this draw nothing. */
        const val NO_SMOKE = 0.003f
        private const val STYLES = 3
        private val NAMES = charArrayOf('A', 'B', 'C')
    }

    /** The style [draw] actually uses for [style]: itself if its program built, else A. */
    fun effectiveStyle(style: Int): Int = if (style in 0 until STYLES && programs[style] != 0) style else 0

    /**
     * Builds A, B and C. A must build (false + log otherwise); B or C failing is logged and that
     * style then draws with A. Never throws on a GL error.
     */
    fun create(): Boolean {
        val vs = compile(GLES20.GL_VERTEX_SHADER, SmokeShader.VERT, "vertex") ?: return false
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_ATTRIBS, i1, 0)
        attr = maxOf(i1[0] - 1, 1)
        for (k in 0 until STYLES) {
            programs[k] = try { link(vs, SmokeShader.FRAGS[k], NAMES[k]) } catch (e: Throwable) {
                Log.w("smoke style ${NAMES[k]} program failed: ${e.javaClass.simpleName}: ${e.message}"); 0
            }
            if (k == 0 && programs[0] == 0) break
        }
        GLES20.glDeleteShader(vs)
        if (programs[0] == 0) { release(); return false }
        for (k in 1 until STYLES) if (programs[k] == 0) Log.w("smoke style ${NAMES[k]} not available: it draws with style A")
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

    /** Links [vs] with fragment [src] as style [name]; fills that style's uniform slots. 0 on failure (logged). */
    private fun link(vs: Int, src: String, name: Char): Int {
        val k = name - 'A'
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, src, "style $name fragment") ?: return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs); GLES20.glAttachShader(prog, fs)
        // Highest attribute index: the app's mountain/tree programs use low ones with VBO-offset pointers.
        GLES20.glBindAttribLocation(prog, attr, "aPos")
        GLES20.glLinkProgram(prog)
        GLES20.glDetachShader(prog, vs); GLES20.glDetachShader(prog, fs)
        GLES20.glDeleteShader(fs)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, i1, 0)
        if (i1[0] == 0) {
            Log.w("smoke style $name program link failed: " + GLES20.glGetProgramInfoLog(prog))
            GLES20.glDeleteProgram(prog); return 0
        }
        uMvp[k] = GLES20.glGetUniformLocation(prog, "uMvp"); uRect[k] = GLES20.glGetUniformLocation(prog, "uRect")
        uBase[k] = GLES20.glGetUniformLocation(prog, "uBase"); uP[k] = GLES20.glGetUniformLocation(prog, "uP")
        uTint[k] = GLES20.glGetUniformLocation(prog, "uTint"); uFog[k] = GLES20.glGetUniformLocation(prog, "uFog")
        uTime[k] = GLES20.glGetUniformLocation(prog, "uTime")
        return prog
    }

    fun draw(
        mvp: FloatArray, tileW: Float, baseY: Float,
        pl: Placement, p: SmokeParams, timeSec: Float, style: Int = 0,
    ) {
        if (programs[0] == 0 || p.amount <= NO_SMOKE || mvp.size < 16) return
        val k = effectiveStyle(style)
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
        GLES20.glUseProgram(programs[k])
        GLES20.glUniformMatrix4fv(uMvp[k], 1, false, mvp, 0)
        GLES20.glUniform4f(uRect[k], rect[0], rect[1], rect[2] - rect[0], rect[3] - rect[1])
        GLES20.glUniform4f(uBase[k], col[0], col[1], col[2], col[3])
        GLES20.glUniform4f(uP[k], p.amount, p.snow, Uniforms.swirl(p.turbulence), p.fogBlend)
        GLES20.glUniform3f(uTint[k], p.tint[0], p.tint[1], p.tint[2])
        GLES20.glUniform3f(uFog[k], p.fogColour[0], p.fogColour[1], p.fogColour[2])
        GLES20.glUniform1f(uTime[k], t)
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
        for (prog in programs) if (prog != 0) GLES20.glDeleteProgram(prog)
        if (vbo != 0) { i1[0] = vbo; GLES20.glDeleteBuffers(1, i1, 0) }
        forget()
    }

    /** Drop handles with no GL calls (context already lost). */
    fun forget() { programs.fill(0); vbo = 0 }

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
