package io.github.ih8legal.chillcabin.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads a strip of one of the app's hill textures back from the GPU, so the ridge can be measured
 * without the bitmap (gone after upload) and also after a hot reload. Used once per built scene.
 */
internal class RidgeProbe {
    companion object {
        const val COLS = 64
        const val ROWS = 512
    }

    /**
     * The alpha of [texture] between [u0] and [u1] of its width and over its full height, in the red,
     * green and blue bytes (never rely on alpha here, see Ground.ridge) of RGBA rows from the top; null
     * when the GPU refuses. [useProgram] switches to NativityShaders.PROBE and [drawQuad] draws the shared
     * quad. Framebuffer, viewport, scissor and texture are put back here; blending is left on. The caller
     * restores blending, program and buffers to what the app had.
     */
    fun read(texture: Int, u0: Float, u1: Float, useProgram: () -> Unit, uSpan: Int, uTex: Int, drawQuad: () -> Unit): ByteArray? {
        val i = IntArray(1); val vp = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, i, 0); val prevFbo = i[0]
        GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, i, 0); val prevTex = i[0]
        GLES20.glGetIntegerv(GLES20.GL_ACTIVE_TEXTURE, i, 0); val unit = i[0] - GLES20.GL_TEXTURE0
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val scissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST)
        val tex = IntArray(1); val fbo = IntArray(1)
        try {
            GLES20.glGenTextures(1, tex, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, COLS, ROWS, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glGenFramebuffers(1, fbo, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return null
            GLES20.glViewport(0, 0, COLS, ROWS)
            if (scissor) GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            useProgram()
            GLES20.glUniform1i(uTex, unit)
            GLES20.glUniform2f(uSpan, u0, u1)
            drawQuad()
            val out = ByteBuffer.allocateDirect(COLS * ROWS * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, COLS, ROWS, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, out)
            return ByteArray(COLS * ROWS * 4).also { out.position(0); out.get(it) }
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo)
            GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
            if (scissor) GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevTex)
            if (fbo[0] != 0) GLES20.glDeleteFramebuffers(1, fbo, 0)
            if (tex[0] != 0) GLES20.glDeleteTextures(1, tex, 0)
        }
    }
}
