package com.xnotes.gl

import android.opengl.GLES30

class GlowTarget {

    private val framebuffers = IntArray(4)
    private val textures = IntArray(4)
    private var width = 0
    private var height = 0
    private var contextGen = -1

    val downscale: Int get() = DOWNSCALE

    val ready: Boolean get() = width > 0 && height > 0

    fun onContextCreated(gen: Int) {
        contextGen = gen
        for (i in framebuffers.indices) {
            framebuffers[i] = 0
            textures[i] = 0
        }
        width = 0
        height = 0
    }

    val layerIndex: Int get() = 2

    val liftLayerIndex: Int get() = 3

    fun resize(viewportW: Int, viewportH: Int, gen: Int): Boolean {
        if (gen != contextGen) return false
        // Round up, so an odd viewport still has a whole buffer pixel for its last fraction.
        val w = ((viewportW + DOWNSCALE - 1) / DOWNSCALE).coerceAtLeast(1)
        val h = ((viewportH + DOWNSCALE - 1) / DOWNSCALE).coerceAtLeast(1)
        if (w == width && h == height && framebuffers[0] != 0) return false
        release()
        width = w
        height = h
        GLES30.glGenFramebuffers(framebuffers.size, framebuffers, 0)
        GLES30.glGenTextures(textures.size, textures, 0)
        for (i in textures.indices) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[i])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffers[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, textures[i], 0,
            )
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return true
    }

    fun bind(index: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffers[index])
        GLES30.glViewport(0, 0, width, height)
    }

    fun texture(index: Int): Int = textures[index]

    val bufferWidth: Int get() = width
    val bufferHeight: Int get() = height

    fun unbind(viewportW: Int, viewportH: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    fun release() {
        if (framebuffers[0] != 0) GLES30.glDeleteFramebuffers(framebuffers.size, framebuffers, 0)
        if (textures[0] != 0) GLES30.glDeleteTextures(textures.size, textures, 0)
        framebuffers[0] = 0
        textures[0] = 0
        width = 0
        height = 0
    }

    companion object {
        const val DOWNSCALE = 2
    }
}
