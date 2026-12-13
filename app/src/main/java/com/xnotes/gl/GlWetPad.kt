package com.xnotes.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.xnotes.core.infinite.MeshPart
import java.util.concurrent.atomic.AtomicBoolean

class GlWetPad(context: Context, onTop: Boolean = false) : SurfaceView(context), SurfaceHolder.Callback {

    private val ink = GlWetPadInk()

    private var cover: GlWetPadCover? = null
    private var coverTex = 0

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    @Volatile private var surfaceGeneration = 0L

    @Volatile
    private var layer: SurfaceControl? = null

    @Volatile
    private var target: Surface? = null

    private var turn = -1

    private val dirty = AtomicBoolean(false)

    @Volatile
    private var samples = 0

    @Volatile
    var ready = false
        private set

    var onSurfaceLost: (() -> Unit)? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglConfig: EGLConfig? = null
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var single = false
    private var pixelsToRetire = false
    private var contextGen = 0
    private var traced = 0

    @Volatile
    private var surfaceW = 0

    @Volatile
    private var surfaceH = 0

    @Volatile
    var covered = false
        private set

    private val mainHandler = Handler(context.mainLooper)

    private var releaseGen = 0

    @Volatile
    private var refreshMs = DEFAULT_REFRESH_MS

    @Volatile
    var frontBuffered = false
        private set

    @Volatile
    var showing = true
        private set

    var frontBuffering = true
        set(on) {
            if (field == on) return
            field = on
            visibility = if (on) VISIBLE else GONE
        }

    init {
        // Above the window, for a canvas that draws into the window itself: a surface below it
        // punches a transparent hole through everything under it, which would take the page with
        // it. Above the canvas but still below the window otherwise, which is where a GL canvas
        // wants it.
        if (onTop) setZOrderOnTop(true) else setZOrderMediaOverlay(true)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        startSurface(holder, ++surfaceGeneration)
    }

    private fun startSurface(holder: SurfaceHolder, generation: Long) {
        if (generation != surfaceGeneration) return
        // A timed-out teardown still owns all EGL/layer fields. Keep ordinary canvas rendering
        // until it has finished instead of starting a second writer on the same objects.
        if (thread?.isAlive == true) {
            mainHandler.postDelayed({ startSurface(holder, generation) }, 16L)
            return
        }
        val t = HandlerThread("xnotes-wet-pad").also { it.start() }
        thread = t
        handler = Handler(t.looper)
        val frame = holder.surfaceFrame
        val surface = openLayer(parentLayer(), frame.width(), frame.height()) ?: holder.surface
        target = surface
        turn = display?.rotation ?: -1
        post { createEgl(surface) }
        // Nothing to show until a pen is down, and a hidden layer is one the compositor does not
        // have to blend every refresh.
        setLayerVisible(false)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val generation = surfaceGeneration
        val parent = parentLayer()
        post { resize(width, height, generation, parent) }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceGeneration++
        ready = false
        val independentSurface = layer != null
        val retiringHandler = handler
        handler = null
        // Every pixel goes with the surface, so nothing left on it may be joined afterwards.
        ink.forget()
        onSurfaceLost?.invoke()
        val t = thread ?: return
        retiringHandler?.post {
            destroyEgl()
            closeLayer()
        }
        t.quitSafely()
        // Before API 31 EGL uses the holder-owned surface and must stop before returning it.
        // Our independent layer can retire asynchronously, but never be reused meanwhile.
        if (independentSurface) t.join(500) else t.join()
        ready = false
        dirty.set(false)
    }

    private fun openLayer(parent: SurfaceControl?, w: Int, h: Int): Surface? {
        if (android.os.Build.VERSION.SDK_INT < 31 || parent == null) return null
        val child = SurfaceControl.Builder()
            .setName("xnotes-wet-pad")
            .setParent(parent)
            .setBufferSize(w.coerceAtLeast(1), h.coerceAtLeast(1))
            .setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            .build()
        // Above the SurfaceView's own layer, which never gets a buffer now.
        SurfaceControl.Transaction().use { it.setLayer(child, 1).apply() }
        layer = child
        return Surface(child)
    }

    private fun parentLayer(): SurfaceControl? =
        if (android.os.Build.VERSION.SDK_INT >= 31) surfaceControl?.takeIf { it.isValid } else null

    private fun turned(): Boolean {
        val now = display?.rotation ?: return false
        if (now == turn) return false
        turn = now
        val parent = parentLayer()
        val w = width
        val h = height
        val generation = surfaceGeneration
        post { if (generation == surfaceGeneration) rebuild(w, h, parent, generation) }
        return true
    }

    private fun closeLayer() {
        val surface = target
        target = null
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val child = layer ?: return
        layer = null
        // Ours to release only because the layer is: the holder's surface belongs to SurfaceView.
        surface?.release()
        SurfaceControl.Transaction().use { it.reparent(child, null).apply() }
        child.release()
    }

    var lightBlackInk: Boolean = false

    fun beginStroke(
        scrollX: Double,
        scrollY: Double,
        zoom: Double,
        samples: Int,
        clip: com.xnotes.core.infinite.PixelRect? = null,
    ): Boolean {
        if (!frontBuffering || !ready || handler == null) return false
        // The buffer is the size it was made at, and a single buffered surface has no swap to pick
        // a resized window up on. Until [resize] has rebuilt it, ink drawn through the view as it
        // stands would land wherever the compositor stretched the layer, so this stroke takes the
        // ordinary path and the next one gets the pad back.
        if (width != surfaceW || height != surfaceH) return false
        // Nor is it turned again after a rotation, and this stroke waits for that the same way.
        if (turned()) return false
        if (!ink.begin(scrollX, scrollY, zoom, width, height, clip, lightBlackInk)) return false
        // Read here, on the main thread, because the delay the handover needs is one of these and
        // the pad's own thread has no display.
        val hz = display?.refreshRate ?: 0f
        refreshMs = if (hz > 1f) (1000f / hz).toLong().coerceIn(4L, 40L) else DEFAULT_REFRESH_MS
        this.samples = samples
        post {
            // Cancels a handover still waiting to wipe the pad, and takes the last stroke's pixels
            // off it, which the canvas has been holding since long before a hand can come back down.
            releaseGen++
            covered = false
            clearSurface()
            setAutoRefresh(true)
            // Shown before there is ink rather than after: the compositor latches this at the next
            // refresh, and the first present has landed in the buffer well before that.
            setLayerVisible(true)
        }
        return true
    }

    fun extendStroke(
        scrollX: Double,
        scrollY: Double,
        zoom: Double,
        clip: com.xnotes.core.infinite.PixelRect? = null,
    ): Boolean {
        if (!frontBuffering || !ready || handler == null || covered) return false
        if (width != surfaceW || height != surfaceH) return false
        if (!ink.extend(scrollX, scrollY, zoom, width, height, clip, lightBlackInk)) return false
        // Cancels a handover still waiting to wipe the pad this stroke has just taken over.
        post { releaseGen++ }
        return true
    }

    fun appendRun(parts: List<MeshPart>) {
        ink.appendRun(parts)
        offer()
    }

    fun setTail(parts: List<MeshPart>) {
        ink.setTail(parts)
        offer()
    }

    fun freeze() {
        ink.end()
    }

    fun strokeBox(): Rect? = ink.strokeBox()

    fun coverWith(capture: Bitmap, box: Rect, done: () -> Unit) {
        val generation = surfaceGeneration
        val pad = handler
        if (pad == null || !ready) {
            done()
            return
        }
        // Seal the batch on the input thread. Waiting for drawCover to set covered
        // would let a new stroke extend it while the old snapshot is queued for GL.
        ink.forgetFrozen()
        pad.post {
            if (generation != surfaceGeneration) return@post
            drawCover(capture, box)
            mainHandler.post { if (generation == surfaceGeneration) done() }
        }
    }

    fun release() {
        // Nothing on the pad survives this, so no later stroke may lay itself over what is on it.
        ink.forgetFrozen()
        post { wipe() }
    }

    private fun wipe() {
        // A stroke that took the pad while this was in flight owns it now, and its ink is the only
        // copy of itself on screen. Whoever queued this was talking about a stroke that is gone.
        if (ink.active) return
        val gen = ++releaseGen
        if (covered) {
            // The pad is holding an opaque copy of the composite the screen was already showing,
            // so the canvas underneath can take as long as it likes to catch up: nothing of it is
            // visible until this layer goes. Which is why this waits generously rather than
            // racing. Hiding the instant the canvas's frame is queued shows the canvas as it was
            // one refresh earlier, before the committed stroke was in it.
            handler?.postDelayed({
                if (gen == releaseGen) setLayerVisible(false)
            }, refreshMs * 4)
        } else {
            // Nothing was captured, so the two layers still have to be timed against each other.
            // At a vsync, not after a delay: the canvas's buffer was queued one instruction ago
            // and is latched at the next one, and a transaction applied *at* that vsync is latched
            // at the one after, so they overlap for one refresh rather than for none. That is the
            // lesser artefact by a distance. Hiding earlier drops the stroke for a refresh;
            // hiding later leaves both layers drawing it, and two antialiased edges at half
            // coverage composite to three quarters rather than to a half.
            Choreographer.getInstance().postFrameCallback {
                if (gen == releaseGen) setLayerVisible(false)
            }
        }
        handler?.postDelayed({
            if (gen != releaseGen) return@postDelayed
            covered = false
            clearSurface()
            setAutoRefresh(false)
        }, refreshMs * 8)
    }

    private fun setLayerVisible(visible: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val control = (layer ?: surfaceControl)?.takeIf { it.isValid } ?: return
        SurfaceControl.Transaction().use { t ->
            t.setVisibility(control, visible)
            t.apply()
        }
        showing = visible
    }

    fun standDown(then: () -> Unit) {
        val generation = surfaceGeneration
        ink.forgetFrozen()
        if (!showing) return then()
        post {
            val gen = ++releaseGen
            Choreographer.getInstance().postFrameCallback {
                if (gen == releaseGen) setLayerVisible(false)
                handler?.postDelayed({
                    mainHandler.post { if (generation == surfaceGeneration) then() }
                }, refreshMs * 2)
            }
        }
    }

    fun endStroke() {
        freeze()
        release()
    }

    private fun offer() {
        if (dirty.compareAndSet(false, true)) post { render() }
    }

    private fun post(work: () -> Unit) {
        val generation = surfaceGeneration
        handler?.post { if (generation == surfaceGeneration) work() }
    }

    private fun drawCover(capture: Bitmap, box: Rect) {
        if (!single || surfaceW <= 0 || surfaceH <= 0) return
        val painter = cover ?: return
        if (coverTex == 0) {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            coverTex = tex[0]
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, coverTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, capture, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        // The surface counts up from the bottom and the box counts down from the top.
        GLES30.glViewport(box.left, surfaceH - box.bottom, box.width(), box.height())
        painter.drawUnder(coverTex)
        pixelsToRetire = true
        GLES30.glFlush()
        covered = true
    }

    private fun createEgl(surface: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return fail("no display")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return fail("eglInitialize")
        val config = chooseConfig() ?: return fail("no mutable-render-buffer config")
        eglConfig = config
        eglContext = EGL14.eglCreateContext(
            eglDisplay, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        if (eglContext == EGL14.EGL_NO_CONTEXT) return fail("eglCreateContext")
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay, config, surface, intArrayOf(EGL14.EGL_NONE), 0,
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) return fail("eglCreateWindowSurface ${EGL14.eglGetError()}")
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return fail("eglMakeCurrent")
        contextGen++
        pixelsToRetire = false
        ink.onContextCreated(contextGen)
        cover = try {
            GlWetPadCover(contextGen)
        } catch (e: GlShaderException) {
            Log.e(TAG, "wet pad cover shader unavailable", e)
            null
        }
        coverTex = 0
        val on = if (layer != null) "its own layer" else "the SurfaceView"
        Log.i(TAG, "wet pad surface up on $on: ${GLES30.glGetString(GLES30.GL_RENDERER)}")
        // Once, and for the life of the surface. Going back to the back buffer and forward again
        // leaves the compositor showing a buffer this is no longer writing to, so the mode stays
        // and only the refresh is switched.
        enterSingleBuffer()
        setAutoRefresh(false)
        measureSurface()
        ready = single
    }

    private fun measureSurface() {
        val w = IntArray(1)
        val h = IntArray(1)
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, h, 0)
        surfaceW = w[0]
        surfaceH = h[0]
    }

    private fun chooseConfig(): EGLConfig? {
        for (stencil in booleanArrayOf(true, false)) {
            val attrs = ArrayList<Int>()
            attrs += listOf(EGL14.EGL_RENDERABLE_TYPE, MsaaConfigChooser.EGL_OPENGL_ES3_BIT)
            attrs += listOf(
                EGL14.EGL_SURFACE_TYPE,
                EGL14.EGL_WINDOW_BIT or FrontBufferProbe.MUTABLE_RENDER_BUFFER_BIT,
            )
            attrs += listOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8)
            attrs += listOf(EGL14.EGL_ALPHA_SIZE, 8)
            if (stencil) attrs += listOf(EGL14.EGL_STENCIL_SIZE, 8)
            attrs += EGL14.EGL_NONE
            val count = IntArray(1)
            val configs = arrayOfNulls<EGLConfig>(8)
            if (EGL14.eglChooseConfig(eglDisplay, attrs.toIntArray(), 0, configs, 0, configs.size, count, 0) &&
                count[0] > 0
            ) {
                return configs[0]
            }
        }
        return null
    }

    private fun resize(w: Int, h: Int, generation: Long, parent: SurfaceControl?) {
        if (w == surfaceW && h == surfaceH) return
        rebuild(w, h, parent, generation)
    }

    private fun rebuild(w: Int, h: Int, parent: SurfaceControl?, generation: Long) {
        // A pad that never came up will not come up for being asked twice.
        if (!ready) return
        var surface = target ?: return
        // Down before the host hears, so a stroke it brings straight back is refused.
        ready = false
        // Every pixel goes with the surface, so nothing on it may be joined or handed over.
        ink.forget()
        mainHandler.post { if (generation == surfaceGeneration) onSurfaceLost?.invoke() }
        destroyEgl()
        val fresh = parent != null && parent.isValid && layer != null
        if (fresh) {
            closeLayer()
            surface = openLayer(parent, w, h) ?: holder.surface
            target = surface
        } else {
            sizeLayer(w, h)
        }
        createEgl(surface)
        setLayerVisible(false)
        val what = if (fresh) "reopened" else "rebuilt"
        Log.i(TAG, "wet pad surface $what for ${w}x$h, got ${surfaceW}x$surfaceH")
    }

    private fun sizeLayer(w: Int, h: Int) {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val child = layer?.takeIf { it.isValid } ?: return
        SurfaceControl.Transaction().use { it.setBufferSize(child, w, h).apply() }
    }

    private fun render() {
        dirty.set(false)
        if (!ready) return
        if (!ink.draw(surfaceW, surfaceH, samples)) {
            if (traced < 4) {
                traced++
                Log.i(TAG, "wet pad drew nothing: surface ${surfaceW}x$surfaceH single=$single ${ink.why}")
            }
            return
        }
        pixelsToRetire = true
        samplePresent()
        // The whole publish step: nothing is queued and nobody is waited on. Some devices only
        // composite this layer when another one queues a buffer, so the host keeps posting frames
        // under it while a stroke is live.
        GLES30.glFlush()
    }

    private fun samplePresent() {
        presents++
        val now = System.nanoTime()
        if (sinceNs == 0L) {
            sinceNs = now
            return
        }
        val dt = now - sinceNs
        if (dt < RATE_WINDOW_NS) return
        rate = presents * 1_000_000_000.0 / dt
        presents = 0
        sinceNs = now
    }

    private fun clearSurface() {
        if (!ready) return
        ink.clearSurface()
        // Layer visibility is a separate transaction with no GL fence. Finish the
        // old batch's clear before disabling refresh or showing this buffer again.
        // Normally this happens in the delayed wipe while hidden, never on MOVE.
        if (pixelsToRetire) {
            GLES30.glFinish()
            pixelsToRetire = false
        } else {
            GLES30.glFlush()
        }
    }

    private fun enterSingleBuffer() {
        if (eglSurface == EGL14.EGL_NO_SURFACE || single) return
        if (!EGL14.eglSurfaceAttrib(eglDisplay, eglSurface, EGL_RENDER_BUFFER, EGL_SINGLE_BUFFER)) {
            return fail("eglSurfaceAttrib single buffer: ${EGL14.eglGetError()}")
        }
        // Before the transition swap, not after: set afterwards the compositor never looks at the
        // layer again and every write lands in a buffer nobody reads.
        EGL14.eglSurfaceAttrib(eglDisplay, eglSurface, EGL_FRONT_BUFFER_AUTO_REFRESH, 1)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        val mode = IntArray(1)
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL_RENDER_BUFFER, mode, 0)
        single = mode[0] == EGL_SINGLE_BUFFER
        Log.i(
            TAG,
            "wet pad front buffer: asked single, got " +
                if (single) "SINGLE" else "BACK (0x%x)".format(mode[0]),
        )
    }

    private fun setAutoRefresh(on: Boolean) {
        if (eglSurface == EGL14.EGL_NO_SURFACE || !single) return
        EGL14.eglSurfaceAttrib(eglDisplay, eglSurface, EGL_FRONT_BUFFER_AUTO_REFRESH, if (on) 1 else 0)
        frontBuffered = on
    }

    private fun destroyEgl() {
        // Wipes and visibility callbacks belong to the old buffer, even if the same View survives.
        releaseGen++
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
        EGL14.eglTerminate(eglDisplay)
        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
        surfaceW = 0
        surfaceH = 0
        cover = null
        coverTex = 0
        covered = false
        single = false
        ready = false
        frontBuffered = false
    }

    val hud: String
        get() = buildString {
            append(if (single) "single" else "back")
            append(if (frontBuffered) " live" else " idle")
            if (surfaceW != width || surfaceH != height) append(" !${surfaceW}x$surfaceH")
            if (ink.lastDamage.isNotEmpty()) append(" d${ink.lastDamage}")
            append(" %.0f/s".format(rate))
        }

    @Volatile
    private var rate = 0.0
    private var presents = 0
    private var sinceNs = 0L

    private fun fail(what: String) {
        Log.e(TAG, "wet pad unavailable: $what")
    }

    companion object {
        private const val TAG = "xnotes.gl"

        const val EGL_RENDER_BUFFER = 0x3086
        const val EGL_SINGLE_BUFFER = 0x3085
        const val EGL_BACK_BUFFER = 0x3084
        const val EGL_FRONT_BUFFER_AUTO_REFRESH = 0x314C

        const val RATE_WINDOW_NS = 500_000_000L

        const val DEFAULT_REFRESH_MS = 17L
    }
}
