package com.xnotes.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import com.xnotes.core.infinite.BackgroundPattern
import com.xnotes.core.infinite.CanvasBackground
import com.xnotes.core.model.Rgba
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class FrameState(
    val zoom: Double,
    val scrollX: Double,
    val scrollY: Double,
    val widthPx: Int,
    val heightPx: Int,
    val background: CanvasBackground,
    val paper: Rgba,
    val cursorX: Double = 0.0,
    val cursorY: Double = 0.0,
    val cursorRadius: Double = 0.0,
    val cursorVisible: Boolean = false,
    val minimapVisible: Boolean = false,
    val contentBounds: com.xnotes.core.geometry.Rect? = null,
    val accent: Rgba = Rgba(0, 230, 118, 255),
    val insetRight: Double = 0.0,
    val insetBottom: Double = 0.0,
    val lightBlackInk: Boolean = false,
) {
    companion object {
        val EMPTY = FrameState(1.0, 0.0, 0.0, 0, 0, CanvasBackground(), Rgba(255, 255, 255, 255))
    }
}

interface GlScene {
    fun onContextCreated(contextGen: Int)

    fun drawContent(frame: FrameState)

    fun describe(into: GlStats): GlStats = into
}

class GlRenderer(
    initialContextGen: Int = 0,
    private val diagnostics: RenderDiagnostics? = null,
) : GLSurfaceView.Renderer {

    private var diagnosticContext: RenderDiagnostics.ContextToken? = null
    private var diagnosticTarget: RenderDiagnostics.TargetToken? = null

    @Volatile
    var frame: FrameState = FrameState.EMPTY

    @Volatile
    var scene: GlScene? = null

    private val afterFrame = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()

    fun runAfterFrame(action: () -> Unit) {
        afterFrame.add(action)
    }

    @Volatile
    var contextGen: Int = initialContextGen
        private set

    @Volatile
    var failure: String? = null
        private set

    @Volatile
    var selfCheck: String = ""
        private set

    private var background: BackgroundShader? = null
    private var cursor: CursorShader? = null

    @Volatile
    var stats: GlStats = GlStats()
        private set

    var msaaSamples: () -> Int = { 0 }

    @Volatile
    var publishRequests: Int = 0

    @Volatile
    var displayHz: Double = 60.0

    // Timestamps of recently drawn frames, so the rate is a count over a window rather than a
    // smoothed interval. A smoothed interval reads at the refresh rate whenever anything is
    // drawing at all, which says nothing about whether frames were dropped.
    private val frameStamps = LongArray(WINDOW_FRAMES)

    private val frameSteps = DoubleArray(WINDOW_FRAMES)
    private var lastScrollX = 0.0
    private var lastScrollY = 0.0
    private var lastZoom = 0.0
    private var frameHead = 0
    private var frameCount = 0
    private var frameMs = 0.0
    private var lastRequests = 0
    private var requestsPerFrame = 0.0
    private var rendererName = ""
    private var glVersionName = ""

    var onContextReady: ((Int) -> Unit)? = null

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        diagnosticContext = diagnostics?.contextCreated()
        diagnosticTarget = null
        // The old context is already gone: its objects cannot and must not be deleted, only dropped.
        background = null
        contextGen++
        failure = null
        FrontBufferProbe.log()
        rendererName = GLES30.glGetString(GLES30.GL_RENDERER) ?: ""
        glVersionName = GLES30.glGetString(GLES30.GL_VERSION) ?: ""
        frameCount = 0
        frameHead = 0
        Log.i(TAG, "context $contextGen on $rendererName, $glVersionName, ${msaaSamples()}x MSAA")
        cursor = null
        try {
            background = BackgroundShader(contextGen)
            cursor = CursorShader(contextGen)
        } catch (e: GlShaderException) {
            failure = e.message
            diagnostics?.failure(diagnosticContext, RenderDiagnostics.Failure.SHADER)
            Log.e(TAG, "background shader unavailable", e)
        }
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        // Before the scene rebuilds anything, so a driver that gets the arithmetic or the blending
        // wrong is reported as that rather than as a canvas that looks a bit off.
        val checked = GlSelfCheck().run(contextGen)
        selfCheck = checked.summary
        if (!checked.ok) {
            failure = listOfNotNull(failure, checked.summary).joinToString("; ")
            diagnostics?.failure(diagnosticContext, RenderDiagnostics.Failure.SELF_CHECK)
        }
        scene?.onContextCreated(contextGen)
        onContextReady?.invoke(contextGen)
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        diagnosticTarget = diagnostics?.rendererResized(diagnosticContext, width, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        val target = diagnosticTarget
        val f = frame
        if (f.widthPx <= 0 || f.heightPx <= 0) {
            // Nothing to lay out yet, but GLSurfaceView still swaps this buffer: make it paper rather
            // than whatever the driver left in it, which is usually black.
            val paper = f.paper
            GLES30.glClearColor(paper.r / 255f, paper.g / 255f, paper.b / 255f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        // Taken before the frame, not after: something added while this one draws is waiting on
        // the next frame, not on this one.
        val after = ArrayList<() -> Unit>(afterFrame.size)
        while (true) after.add(afterFrame.poll() ?: break)
        val started = System.nanoTime()
        val paper = f.paper
        GLES30.glClearColor(paper.r / 255f, paper.g / 255f, paper.b / 255f, 1f)
        GLES30.glClearStencil(0)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT)

        background?.let { shader ->
            val resolved = BackgroundPattern.resolve(f.background, f.zoom, f.scrollX, f.scrollY)
            shader.draw(f.background, resolved, paper, f.widthPx, f.heightPx)
        }

        scene?.drawContent(f)
        if (f.cursorVisible) {
            cursor?.draw(f.cursorX, f.cursorY, f.cursorRadius, cursorColor(f.paper), f.widthPx, f.heightPx)
        }
        sampleFrame(started, f)
        diagnostics?.frameDrawn(target, f.widthPx, f.heightPx)
        // After the draw and before the swap, which is the earliest point at which this frame's
        // pixels are certain to be the next thing the compositor latches for this layer.
        for (action in after) action()
    }

    private fun sampleFrame(startedNs: Long, f: FrameState) {
        val now = System.nanoTime()
        frameMs = (now - startedNs) / 1_000_000.0
        // How far the content actually moved on screen since the last frame. Even steps are what
        // reads as smooth; uneven ones read as stutter however many frames were drawn.
        val moved = if (lastZoom == f.zoom) {
            kotlin.math.hypot(f.scrollX - lastScrollX, f.scrollY - lastScrollY) * f.zoom
        } else {
            -1.0 // a zoom change is not a translation, so it is not part of the pan measurement
        }
        lastScrollX = f.scrollX
        lastScrollY = f.scrollY
        lastZoom = f.zoom
        frameSteps[frameHead] = moved
        frameStamps[frameHead] = now
        frameHead = (frameHead + 1) % WINDOW_FRAMES
        if (frameCount < WINDOW_FRAMES) frameCount++

        val requests = publishRequests
        requestsPerFrame = (requests - lastRequests).coerceAtLeast(0).toDouble()
        lastRequests = requests

        // Walk the window newest first, stopping at the second boundary.
        var frames = 0
        var worstNs = 0L
        var jank = 0
        val refreshNs = if (displayHz > 1.0) (1_000_000_000.0 / displayHz) else 16_666_667.0
        val lateNs = (refreshNs * 1.5).toLong()
        var previous = now
        var stepSum = 0.0
        var stepSquares = 0.0
        var steps = 0
        for (i in 1 until frameCount) {
            val slot = (frameHead - 1 - i + WINDOW_FRAMES * 2) % WINDOW_FRAMES
            val stamp = frameStamps[slot]
            if (now - stamp > WINDOW_NS) break
            val gap = previous - stamp
            if (gap > worstNs) worstNs = gap
            if (gap > lateNs) jank++
            previous = stamp
            frames++
            // Still frames and zoom changes say nothing about how evenly a pan moved.
            val step = frameSteps[slot]
            if (step > 0.0) {
                stepSum += step
                stepSquares += step * step
                steps++
            }
        }
        var stepMean = 0.0
        var jitter = 0.0
        if (steps >= 4) {
            stepMean = stepSum / steps
            val variance = (stepSquares / steps) - stepMean * stepMean
            if (stepMean > 0.0 && variance > 0.0) jitter = kotlin.math.sqrt(variance) / stepMean
        }

        val base = GlStats(
            fps = frames.toDouble(),
            frameMs = frameMs,
            worstFrameMs = worstNs / 1_000_000.0,
            jankFrames = jank,
            displayHz = displayHz,
            requestsPerFrame = requestsPerFrame,
            stepJitter = jitter,
            stepPx = stepMean,
            contextGen = contextGen,
            msaaSamples = msaaSamples(),
            renderer = rendererName,
            glVersion = glVersionName,
            selfCheck = selfCheck,
        )
        stats = scene?.describe(base) ?: base
    }

    private fun cursorColor(paper: Rgba): Rgba {
        val luminance = (paper.r * 0.299 + paper.g * 0.587 + paper.b * 0.114) / 255.0
        return if (luminance > 0.5) Rgba(0, 0, 0, 150) else Rgba(255, 255, 255, 170)
    }

    companion object {
        private const val TAG = "xnotes.gl"

        private const val WINDOW_NS = 1_000_000_000L

        private const val WINDOW_FRAMES = 256
    }
}
