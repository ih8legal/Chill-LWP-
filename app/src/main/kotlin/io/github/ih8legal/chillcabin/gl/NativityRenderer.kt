package io.github.ih8legal.chillcabin.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES20
import android.opengl.GLUtils
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.model.Ground
import io.github.ih8legal.chillcabin.model.NativityModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Draws the star, its light and the nativity. One instance per app renderer / GL context, used only
 * on its GL thread. Everything is placed in clip space from screen fractions (y from the top), so no
 * app matrix is needed. All GL state that is touched is put back.
 */
class NativityRenderer {
    private class Program(val id: Int, vararg names: String) {
        val u = names.associateWith { GLES20.glGetUniformLocation(id, it) }
        fun loc(n: String) = u.getValue(n)
    }

    private var star: Program? = null
    private var light: Program? = null
    private var scene: Program? = null
    private var probe: Program? = null
    private var vbo = 0
    private var art = 0
    private var artPx = 0
    private var attr = -1
    private val i1 = IntArray(1)
    private val vp = IntArray(4)
    private val saved = IntArray(9)
    private var blendWasOn = false
    private var attrWasOn = false

    /** Builds the programs and the quad. False + log when a shader does not build. */
    fun create(): Boolean {
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_ATTRIBS, i1, 0)
        attr = maxOf(i1[0] - 1, 1)
        star = program("star", NativityShaders.STAR, "uQuad", "uK")
        light = program("light", NativityShaders.LIGHT, "uQuad", "uB", "uSpan")
        scene = program("nativity", NativityShaders.SCENE, "uQuad", "uArt", "uB", "uS")
        probe = program("probe", NativityShaders.PROBE, "uQuad", "uTex", "uSpan")
        if (star == null || light == null || scene == null || probe == null) {
            for (p in listOfNotNull(star, light, scene, probe)) GLES20.glDeleteProgram(p.id)
            forget()
            return false
        }
        val quad = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(quad).position(0)
        val prev = get(GLES20.GL_ARRAY_BUFFER_BINDING)
        GLES20.glGenBuffers(1, i1, 0); vbo = i1[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, prev)
        return true
    }

    /** Drop handles with no GL calls (context already lost). */
    fun forget() { star = null; light = null; scene = null; probe = null; vbo = 0; art = 0; artPx = 0 }

    /** [x], [y]: screen fractions. [k]: brightness 0..1. [size]: long ray as a fraction of the width. */
    fun drawStar(x: Float, y: Float, k: Float, size: Float) {
        val p = star ?: return
        if (k <= MIN || !viewport()) return
        val r = size * vp[2] * NativityShaders.STAR_EXTENT
        val cx = x * vp[2]; val cy = y * vp[3]
        save()
        try {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_COLOR)
            GLES20.glUseProgram(p.id)
            GLES20.glUniform1f(p.loc("uK"), k)
            quad(p, cx - r, cy - r, cx + r, cy + r)
        } finally {
            restore()
        }
    }

    /**
     * The light from the star at ([x], [starY]) down to the ground at [y], and the nativity standing
     * there. [size]: the stable's width as a fraction of the screen width. [b]: strength 0..1.
     */
    fun drawScene(x: Float, y: Float, starY: Float, size: Float, b: Float) {
        val l = light ?: return
        val s = scene ?: return
        if (b <= MIN || !viewport()) return
        val w = size * vp[2]
        val cx = x * vp[2]; val gy = y * vp[3]; val sy = starY * vp[3]
        if (w < 4f || gy <= sy) return
        save()
        try {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_COLOR)
            GLES20.glUseProgram(l.id)
            GLES20.glUniform1f(l.loc("uB"), b)
            GLES20.glUniform1f(l.loc("uSpan"), (gy - sy) / w)
            quad(l, cx - NativityShaders.LIGHT_HALF * w, sy, cx + NativityShaders.LIGHT_HALF * w, gy + NativityShaders.LIGHT_BELOW * w)

            // The artwork is drawn at its exact pixel size, on whole pixels: at this scale any
            // resampling would blur the figures away.
            val n = (2f * NativityArt.HALF * w).roundToInt().coerceIn(8, 1024)
            texture(n)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(s.id)
            GLES20.glUniform1i(s.loc("uArt"), saved[7] - GLES20.GL_TEXTURE0)
            GLES20.glUniform1f(s.loc("uB"), b)
            GLES20.glUniform1f(s.loc("uS"), NativityModel.silhouette(b))
            val x0 = (cx - n / 2f).roundToInt().toFloat()
            val y0 = (gy + NativityArt.TOP * w).roundToInt().toFloat()
            quad(s, x0, y0, x0 + n, y0 + n)
        } finally {
            restore()
        }
    }

    /**
     * The ridge of the app's hill texture [texture] between [u0] and [u1] of its width: per column the
     * fraction of the picture's height from its top (see [Ground.ridge]). Null when it can't be read.
     */
    fun ridge(texture: Int, u0: Float, u1: Float): FloatArray? {
        val p = probe ?: return null
        if (texture == 0) return null
        save()
        try {
            val rgba = RidgeProbe().read(
                texture, u0, u1, { GLES20.glUseProgram(p.id) }, p.loc("uSpan"), p.loc("uTex"),
            ) {
                GLES20.glUniform4f(p.loc("uQuad"), -1f, -1f, 1f, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } ?: return null
            return Ground.ridge(rgba, RidgeProbe.COLS, RidgeProbe.ROWS)
        } finally {
            restore()
        }
    }

    // ---- internals ----

    private fun viewport(): Boolean {
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        return vp[2] > 0 && vp[3] > 0
    }

    /** Draws the quad between two corners given in pixels from the top left. */
    private fun quad(p: Program, x0: Float, y0: Float, x1: Float, y1: Float) {
        GLES20.glUniform4f(p.loc("uQuad"), 2f * x0 / vp[2] - 1f, 1f - 2f * y0 / vp[3], 2f * x1 / vp[2] - 1f, 1f - 2f * y1 / vp[3])
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Binds the artwork texture on the active unit, drawing it first when the size is new. */
    private fun texture(px: Int) {
        if (art == 0) { GLES20.glGenTextures(1, i1, 0); art = i1[0]; artPx = 0 }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, art)
        if (artPx == px) return
        val bmp = artBitmap(px)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        artPx = px
    }

    /** NativityArt on an opaque black square: r silhouette, g inside, b child. */
    private fun artBitmap(px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF000000.toInt())
        val k = px / (2f * NativityArt.HALF)
        c.scale(k, k)
        c.translate(NativityArt.HALF, -NativityArt.TOP)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
        for (s in NativityArt.SHAPES) {
            paint.color = when (s.channel) {
                NativityArt.Channel.SILHOUETTE -> 0xFFFF0000.toInt()
                NativityArt.Channel.INSIDE -> 0xFF00FF00.toInt()
                NativityArt.Channel.CHILD -> 0xFF0000FF.toInt()
            }
            paint.style = if (s.stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = s.stroke
            val path = Path()
            for (cmd in NativityArt.parse(s.d)) {
                val v = cmd.v
                when (cmd.op) {
                    'M' -> path.moveTo(v[0], v[1])
                    'L' -> path.lineTo(v[0], v[1])
                    'C' -> path.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5])
                    'O' -> path.addOval(v[0] - v[2], v[1] - v[3], v[0] + v[2], v[1] + v[3], Path.Direction.CW)
                    'Z' -> path.close()
                }
            }
            c.drawPath(path, paint)
        }
        return bmp
    }

    /** Remembers the app's state, then sets what all three draws share. */
    private fun save() {
        saved[0] = get(GLES20.GL_CURRENT_PROGRAM)
        saved[1] = get(GLES20.GL_ARRAY_BUFFER_BINDING)
        saved[2] = get(GLES20.GL_BLEND_SRC_RGB)
        saved[3] = get(GLES20.GL_BLEND_DST_RGB)
        saved[4] = get(GLES20.GL_BLEND_SRC_ALPHA)
        saved[5] = get(GLES20.GL_BLEND_DST_ALPHA)
        saved[6] = get(GLES20.GL_TEXTURE_BINDING_2D) // of the active unit, the only one touched
        saved[7] = get(GLES20.GL_ACTIVE_TEXTURE)
        blendWasOn = GLES20.glIsEnabled(GLES20.GL_BLEND)
        GLES20.glGetVertexAttribiv(attr, GLES20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, i1, 0)
        attrWasOn = i1[0] != 0
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(attr, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glEnableVertexAttribArray(attr)
    }

    private fun restore() {
        if (!attrWasOn) GLES20.glDisableVertexAttribArray(attr)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, saved[6])
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, saved[1])
        GLES20.glBlendFuncSeparate(saved[2], saved[3], saved[4], saved[5])
        if (!blendWasOn) GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(saved[0])
    }

    private fun get(pname: Int): Int { GLES20.glGetIntegerv(pname, i1, 0); return i1[0] }

    private fun program(what: String, frag: String, vararg uniforms: String): Program? {
        val vs = compile(GLES20.GL_VERTEX_SHADER, NativityShaders.VERT, what) ?: return null
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, frag, what)
        if (fs == null) { GLES20.glDeleteShader(vs); return null }
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vs); GLES20.glAttachShader(id, fs)
        // The highest attribute index: the app's own programs use low ones (see SmokeRenderer).
        GLES20.glBindAttribLocation(id, attr, "aPos")
        GLES20.glLinkProgram(id)
        GLES20.glDetachShader(id, vs); GLES20.glDetachShader(id, fs)
        GLES20.glDeleteShader(vs); GLES20.glDeleteShader(fs)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, i1, 0)
        if (i1[0] == 0) {
            Log.w("$what program link failed: " + GLES20.glGetProgramInfoLog(id))
            GLES20.glDeleteProgram(id); return null
        }
        return Program(id, *uniforms)
    }

    private fun compile(type: Int, src: String, what: String): Int? {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, i1, 0)
        if (i1[0] == 0) {
            Log.w("$what shader compile failed: " + GLES20.glGetShaderInfoLog(s))
            GLES20.glDeleteShader(s); return null
        }
        return s
    }

    private companion object {
        /** Strengths at or below this draw nothing. */
        const val MIN = 0.004f
    }
}
