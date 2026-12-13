package com.xnotes.gl

import android.opengl.GLES30
import com.xnotes.core.infinite.CanvasProjection
import com.xnotes.core.model.Rgba

class InkShader(contextGen: Int) {

    private val program = GlProgram.build(VERTEX_SRC, FRAGMENT_SRC, contextGen)

    val contextGen: Int get() = program.contextGen
    val attribLocal = program.attrib("aLocal")
    val attribChunk = program.attrib("aChunk")
    val attribColor = program.attrib("aColor")
    val attribOffset = program.attrib("aOffset")

    fun release() = program.release()

    fun begin(
        camChunkX: Double,
        camChunkY: Double,
        localScrollX: Double,
        localScrollY: Double,
        zoom: Double,
        viewportW: Double,
        viewportH: Double,
        originX: Double = 0.0,
        originY: Double = 0.0,
        lightBlackInk: Boolean = false,
    ) {
        program.use()
        program.set("uLightBlackInk", if (lightBlackInk) 1f else 0f)
        program.set("uOrigin", originX.toFloat(), originY.toFloat())
        program.set("uCamChunk", camChunkX.toFloat(), camChunkY.toFloat())
        program.set("uChunkSize", GeometryStore.CHUNK_SIZE.toFloat())
        program.set("uLocalScroll", localScrollX.toFloat(), localScrollY.toFloat())
        program.set("uZoom", zoom.toFloat())
        program.set("uViewport", viewportW.toFloat(), viewportH.toFloat())
        program.set("uOffsetScale", (1.0 / GeometryStore.OFFSET_SCALE).toFloat())
        program.set("uMinHalfPx", MIN_HALF_WIDTH_PX)
        setWidthScale(1.0)
        clearLift()
        clearOverride()
    }

    fun setLift(
        pivotX: Double,
        pivotY: Double,
        a: Double,
        b: Double,
        c: Double,
        d: Double,
        linearScale: Double,
        dx: Double,
        dy: Double,
    ) {
        program.set("uPivot", pivotX.toFloat(), pivotY.toFloat())
        program.setMat2("uLin", a.toFloat(), b.toFloat(), c.toFloat(), d.toFloat())
        program.set("uLinScale", linearScale.toFloat())
        program.set("uLifted", 1f)
        program.set("uTranslate", dx.toFloat(), dy.toFloat())
    }

    fun clearLift() {
        program.set("uLifted", 0f)
        program.set("uTranslate", 0f, 0f)
    }

    fun setWidthScale(scale: Double) {
        program.set("uWidthScale", scale.toFloat())
    }

    fun setOverride(color: Rgba) {
        program.set("uOverride", color.r / 255f, color.g / 255f, color.b / 255f, color.a / 255f)
        program.set("uOverrideMix", 1f)
    }

    fun clearOverride() {
        program.set("uOverrideMix", 0f)
    }

    fun disableAttributes() {
        if (attribLocal >= 0) GLES30.glDisableVertexAttribArray(attribLocal)
        if (attribChunk >= 0) GLES30.glDisableVertexAttribArray(attribChunk)
        if (attribColor >= 0) GLES30.glDisableVertexAttribArray(attribColor)
        if (attribOffset >= 0) GLES30.glDisableVertexAttribArray(attribOffset)
    }

    companion object {
        val MIN_HALF_WIDTH_PX = CanvasProjection.MIN_HALF_WIDTH_PX.toFloat()

        private val VERTEX_SRC = """#version 300 es
            in vec2 aLocal;
            in vec2 aChunk;
            in vec4 aColor;
            in vec2 aOffset;

            uniform vec2 uCamChunk;
            uniform float uChunkSize;
            uniform vec2 uLocalScroll;
            uniform float uZoom;
            uniform vec2 uViewport;
            uniform vec2 uOrigin;
            uniform float uOffsetScale;
            uniform float uMinHalfPx;
            uniform float uWidthScale;
            uniform vec2 uTranslate;
            uniform vec2 uPivot;
            uniform mat2 uLin;
            uniform float uLinScale;
            uniform float uLifted;
            uniform vec4 uOverride;
            uniform float uOverrideMix;
            uniform float uLightBlackInk;

            out vec4 vColor;

            void main() {
                // Rebuild the position relative to the camera's own chunk, so nothing large is ever
                // subtracted from anything large.
                // The vertex sits its own offset out from the line's centre, so the centre is
                // recoverable and the width can be scaled without touching the buffer.
                vec2 spine = aOffset * uOffsetScale;
                vec2 centre = aLocal - spine;
                spine *= uWidthScale;

                // A dragged selection is mapped here rather than in the model. The centre goes
                // straight through the map. The spine cannot: the model scales every width by one
                // scalar and lays it across the mapped ribbon, so recover the ribbon's direction
                // from the spine, map that, and re-lay the spine across it at the scaled length.
                // Nothing under a drag has uLifted set, and that path is untouched.
                vec2 pos = (aChunk - uCamChunk) * uChunkSize + centre;
                if (uLifted > 0.5) {
                    vec2 rel = pos - uPivot;
                    pos = uPivot + uLin * rel;
                    float spineLen = length(spine);
                    if (spineLen > 0.0) {
                        vec2 mapped = uLin * vec2(spine.y, -spine.x);
                        vec2 across = vec2(-mapped.y, mapped.x);
                        float acrossLen = length(across);
                        if (acrossLen > 0.0) spine = across * (spineLen * uLinScale / acrossLen);
                    }
                }
                vec2 world = pos + spine + uTranslate;

                // Zoomed out far enough a stroke is thinner than a pixel, and a sub-pixel line does
                // not simply get fainter: it breaks into a dotted shimmer that crawls as the canvas
                // pans. Push the vertex back out to a pixel and take the width it gained straight
                // out of the alpha, so the line stays a line and only its weight drops. A fill has
                // no spine, so its offset is zero and none of this touches it.
                float fade = 1.0;
                float reach = length(spine) * uZoom;
                if (reach > 0.0 && reach < uMinHalfPx) {
                    world += spine * (uMinHalfPx / reach - 1.0);
                    fade = reach / uMinHalfPx;
                }

                // uOrigin frames the projection on a block of the surface rather than the whole
                // of it, so a target the size of the damage can be drawn into at its own origin.
                // Zero for anything painting the surface itself.
                vec2 device = (world - uLocalScroll) * uZoom - uOrigin;
                gl_Position = vec4(
                    device.x / uViewport.x * 2.0 - 1.0,
                    1.0 - device.y / uViewport.y * 2.0,
                    0.0, 1.0);
                vec4 base = mix(aColor, uOverride, uOverrideMix);
                if (uLightBlackInk > 0.5 && all(equal(base.rgb, vec3(0.0)))) {
                    base.rgb = vec3(1.0);
                }
                vColor = vec4(base.rgb, base.a * fade);
            }
        """.trimIndent()

        private val FRAGMENT_SRC = """#version 300 es
            precision mediump float;
            in vec4 vColor;
            out vec4 fragColor;
            void main() { fragColor = vColor; }
        """.trimIndent()
    }
}
