package com.xnotes.gl

import android.opengl.GLES30
import android.util.Log
import com.xnotes.core.infinite.CanvasProjection
import com.xnotes.core.infinite.MeshData
import com.xnotes.core.model.Rgba
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

class GlSelfCheck {

    class Result(val failures: List<String>, val notes: List<String>) {
        val ok: Boolean get() = failures.isEmpty()

        val summary: String
            get() = if (ok) "ok${if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"}"
            else failures.joinToString("; ")
    }

    private val pixels: ByteBuffer =
        ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.nativeOrder())

    private var framebuffer = 0

    fun run(contextGen: Int): Result {
        val startedNs = System.nanoTime()
        val failures = ArrayList<String>()
        val notes = ArrayList<String>()
        checkCapabilities(failures, notes)

        var ink: InkShader? = null
        var glow: GlowShader? = null
        val store = GeometryStore()
        val glowTarget = GlowTarget()
        var texture = 0
        try {
            ink = InkShader(contextGen)
            glow = GlowShader(contextGen)
            store.onContextCreated(contextGen)
            glowTarget.onContextCreated(contextGen)
            glowTarget.resize(SIZE * GlowTarget.DOWNSCALE, SIZE * GlowTarget.DOWNSCALE, contextGen)

            val names = IntArray(1)
            GLES30.glGenFramebuffers(1, names, 0)
            framebuffer = names[0]
            GLES30.glGenTextures(1, names, 0)
            texture = names[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, SIZE, SIZE, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            bindSelf()
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0,
            )
            val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                failures += "offscreen buffer incomplete (0x${Integer.toHexString(status)})"
                return Result(failures, notes)
            }
            // The readback has to be the shader's own answer, so nothing may round or drop it.
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glDisable(GLES30.GL_DITHER)
            GLES30.glDepthMask(false)

            checkProjection(ink, store, contextGen, failures)
            checkColor(ink, store, contextGen, failures)
            checkComposite(ink, glow, store, glowTarget, contextGen, failures)
            drainErrors()?.let { failures += "GL error during the check: $it" }
        } catch (e: GlShaderException) {
            failures += "shaders unavailable: ${e.message}"
        } catch (e: RuntimeException) {
            failures += "self check aborted: $e"
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            ink?.disableAttributes()
            ink?.release()
            glow?.release()
            store.release()
            glowTarget.release()
            if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            if (texture != 0) GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
            framebuffer = 0
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            GLES30.glDisable(GLES30.GL_BLEND)
            drainErrors()
        }

        notes += "%.1f ms".format((System.nanoTime() - startedNs) / 1_000_000.0)
        val result = Result(failures, notes)
        if (result.ok) Log.i(TAG, "self check ${result.summary}")
        else for (f in failures) Log.e(TAG, "self check: $f")
        return result
    }

    private fun checkCapabilities(failures: MutableList<String>, notes: MutableList<String>) {
        drainErrors()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val v = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_STENCIL_BITS, v, 0)
        // Translucent ink and the highlighter are stencilled and then covered, so without a stencil
        // buffer a self-crossing highlighter darkens at every crossing instead of compositing once.
        if (v[0] < 8) failures += "stencil ${v[0]} bits, translucent ink cannot mask"
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, v, 0)
        if (v[0] < MIN_TEXTURE_SIZE) failures += "max texture ${v[0]}, below the ES 3.0 floor"
        notes += "tex ${v[0]}"
        drainErrors()?.let { failures += "GL error before the first frame: $it" }
    }

    private fun checkProjection(
        ink: InkShader,
        store: GeometryStore,
        contextGen: Int,
        failures: MutableList<String>,
    ) {
        val scrollX = CHUNK_BOUNDARY - 8.0
        val scrollY = 2_000_000.0
        val zoom = 2.0
        val left = scrollX + 4.0
        val top = scrollY + 8.0
        val right = scrollX + 24.0
        val bottom = scrollY + 24.0
        val slice = store.put(quad(left, top, right, bottom), MARK) ?: run {
            failures += "geometry would not upload"
            return
        }

        bindSelf()
        clear(0f, 0f, 0f, 1f)
        beginInk(ink, store, contextGen, scrollX, scrollY, zoom)
        GLES30.glDisable(GLES30.GL_BLEND)
        store.drawRange(slice.indexOffset, slice.indexCount)
        readPixels()

        val camera = CanvasProjection.Camera(scrollX, scrollY, zoom, SIZE.toDouble(), SIZE.toDouble())
        val topLeft = CanvasProjection.devicePoint(CanvasProjection.Vertex.of(left, top), camera)
        val bottomRight =
            CanvasProjection.devicePoint(CanvasProjection.Vertex.of(right, bottom), camera)
        // A pixel lights when its centre falls inside, so the far edges land one column short.
        val expected = doubleArrayOf(topLeft.x, topLeft.y, bottomRight.x - 1.0, bottomRight.y - 1.0)
        val box = coveredBox()
        if (box == null) {
            failures += "projection drew nothing"
            store.free(slice)
            return
        }
        val names = arrayOf("left", "top", "right", "bottom")
        for (i in 0 until 4) {
            val drift = abs(box[i] - expected[i])
            if (drift > EDGE_TOLERANCE) failures += "projection ${names[i]} off by %.1f px".format(drift)
        }
        // A chunk mishandled on one side of the seam tears the quad rather than moving it.
        if (hasGapAcross(box)) failures += "geometry torn at a chunk boundary"
        store.free(slice)
    }

    private fun checkColor(
        ink: InkShader,
        store: GeometryStore,
        contextGen: Int,
        failures: MutableList<String>,
    ) {
        val slice = store.put(fullBuffer(), MARK) ?: run {
            failures += "geometry would not upload"
            return
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        bindSelf()
        clear(0f, 0f, 0f, 1f)
        beginInk(ink, store, contextGen, 0.0, 0.0, 1.0)

        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        scissorBand(0)
        store.drawRange(slice.indexOffset, slice.indexCount)
        scissorBand(1)
        ink.setOverride(OVERRIDE)
        store.drawRange(slice.indexOffset, slice.indexCount)
        scissorBand(2)
        ink.clearOverride()
        store.drawRange(slice.indexOffset, slice.indexCount)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)

        readPixels()
        compare("vertex colour", bandCentre(0), MARK, failures)
        compare("colour override", bandCentre(1), OVERRIDE, failures)
        compare("override cleared", bandCentre(2), MARK, failures)
        store.free(slice)
    }

    private fun scissorBand(index: Int) {
        val height = SIZE / 3
        GLES30.glScissor(0, SIZE - (index + 1) * height, SIZE, height)
    }

    private fun bandCentre(index: Int): Int {
        val height = SIZE / 3
        return SIZE - 1 - (index * height + height / 2)
    }

    private fun checkComposite(
        ink: InkShader,
        glow: GlowShader,
        store: GeometryStore,
        target: GlowTarget,
        contextGen: Int,
        failures: MutableList<String>,
    ) {
        if (!target.ready) {
            failures += "glow buffers would not allocate"
            return
        }
        val slice = store.put(fullBuffer(), HALO_PREMULTIPLIED) ?: run {
            failures += "geometry would not upload"
            return
        }

        target.bind(0)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        beginInk(ink, store, contextGen, 0.0, 0.0, 1.0)
        store.drawRange(slice.indexOffset, slice.indexCount)
        ink.disableAttributes()

        // A normalized kernel over a uniform field returns the field, so whatever comes out of the
        // two blur passes is still exactly what went in, whatever shape the Gaussian has.
        target.bind(1)
        glow.blur(target.texture(0), BLUR_RADIUS, true, target.bufferWidth, target.bufferHeight)
        target.bind(0)
        glow.blur(target.texture(1), BLUR_RADIUS, false, target.bufferWidth, target.bufferHeight)

        bindSelf()
        clear(BACKDROP.r / 255f, BACKDROP.g / 255f, BACKDROP.b / 255f, 1f)
        glow.compositeOver(target.texture(0), HALO_ALPHA)

        // Premultiplied over: the source contributes its own colour times the halo's brightness,
        // and hides the backdrop only in proportion to its coverage.
        val hiding = (HALO_PREMULTIPLIED.a / 255.0) * HALO_ALPHA
        val expected = Rgba(
            over(HALO_PREMULTIPLIED.r, BACKDROP.r, hiding),
            over(HALO_PREMULTIPLIED.g, BACKDROP.g, hiding),
            over(HALO_PREMULTIPLIED.b, BACKDROP.b, hiding),
            255,
        )
        compareCentre("glow composite", expected, failures, COMPOSITE_TOLERANCE)
        store.free(slice)
    }

    private fun over(source: Int, backdrop: Int, hiding: Double): Int =
        (source * HALO_ALPHA + backdrop * (1.0 - hiding)).roundToInt().coerceIn(0, 255)

    private fun beginInk(
        ink: InkShader,
        store: GeometryStore,
        contextGen: Int,
        scrollX: Double,
        scrollY: Double,
        zoom: Double,
    ) {
        val camChunkX = CanvasProjection.chunkIndex(scrollX)
        val camChunkY = CanvasProjection.chunkIndex(scrollY)
        ink.begin(
            camChunkX, camChunkY,
            CanvasProjection.localScroll(scrollX, camChunkX),
            CanvasProjection.localScroll(scrollY, camChunkY),
            zoom, SIZE.toDouble(), SIZE.toDouble(),
        )
        store.bindForDraw(contextGen)
        store.bindAttributes(ink)
    }

    private fun bindSelf() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, SIZE, SIZE)
    }

    private fun clear(r: Float, g: Float, b: Float, a: Float) {
        GLES30.glClearColor(r, g, b, a)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    private fun readPixels() {
        pixels.position(0)
        GLES30.glReadPixels(0, 0, SIZE, SIZE, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
    }

    private fun fullBuffer(): MeshData {
        val reach = (SIZE * 4).toDouble()
        return quad(-reach, -reach, SIZE + reach, SIZE + reach)
    }

    private fun quad(left: Double, top: Double, right: Double, bottom: Double) = MeshData(
        doubleArrayOf(left, top, right, top, right, bottom, left, bottom),
        DoubleArray(8),
        intArrayOf(0, 1, 2, 0, 2, 3),
    )

    private fun compareCentre(
        what: String,
        expected: Rgba,
        failures: MutableList<String>,
        tolerance: Int = COLOR_TOLERANCE,
    ) {
        readPixels()
        compare(what, SIZE / 2, expected, failures, tolerance)
    }

    private fun compare(
        what: String,
        row: Int,
        expected: Rgba,
        failures: MutableList<String>,
        tolerance: Int = COLOR_TOLERANCE,
    ) {
        val at = (row * SIZE + SIZE / 2) * 4
        val r = pixels.get(at).toInt() and 0xFF
        val g = pixels.get(at + 1).toInt() and 0xFF
        val b = pixels.get(at + 2).toInt() and 0xFF
        val off = maxOf(abs(r - expected.r), abs(g - expected.g), abs(b - expected.b))
        if (off > tolerance) {
            failures += "$what read $r,$g,$b, expected ${expected.r},${expected.g},${expected.b}"
        }
    }

    private fun coveredBox(): IntArray? {
        var minX = SIZE
        var minY = SIZE
        var maxX = -1
        var maxY = -1
        for (row in 0 until SIZE) {
            for (col in 0 until SIZE) {
                if (!covered(row, col)) continue
                // glReadPixels hands back rows bottom up; the projection works top down.
                val y = SIZE - 1 - row
                if (col < minX) minX = col
                if (col > maxX) maxX = col
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return null
        return intArrayOf(minX, minY, maxX, maxY)
    }

    private fun hasGapAcross(box: IntArray): Boolean {
        val row = SIZE - 1 - (box[1] + box[3]) / 2
        if (row !in 0 until SIZE) return false
        for (col in box[0]..box[2]) if (!covered(row, col)) return true
        return false
    }

    private fun covered(row: Int, col: Int): Boolean {
        val at = (row * SIZE + col) * 4
        val r = pixels.get(at).toInt() and 0xFF
        val g = pixels.get(at + 1).toInt() and 0xFF
        val b = pixels.get(at + 2).toInt() and 0xFF
        return r + g + b > 24
    }

    private fun drainErrors(): String? {
        var seen: String? = null
        var err = GLES30.glGetError()
        while (err != GLES30.GL_NO_ERROR) {
            if (seen == null) seen = "0x${Integer.toHexString(err)}"
            err = GLES30.glGetError()
        }
        return seen
    }

    companion object {
        private const val TAG = "xnotes.gl"

        private const val SIZE = 64

        private const val EDGE_TOLERANCE = 1.0

        private const val COLOR_TOLERANCE = 2

        private const val COMPOSITE_TOLERANCE = 5

        private const val MIN_TEXTURE_SIZE = 2048

        private const val CHUNK_BOUNDARY = 245 * CanvasProjection.CHUNK_SIZE

        private const val HALO_ALPHA = 0.42
        private const val BLUR_RADIUS = 6.0

        private val MARK = Rgba(37, 121, 214, 255)
        private val OVERRIDE = Rgba(214, 87, 37, 255)

        private val HALO_PREMULTIPLIED = Rgba(12, 116, 65, 128)
        private val BACKDROP = Rgba(20, 20, 20, 255)
    }
}
