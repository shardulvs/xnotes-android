package com.xnotes.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.xnotes.core.infinite.CanvasBackground
import com.xnotes.core.infinite.CanvasViewport
import com.xnotes.core.model.Rgba

class InfiniteCanvasView private constructor(
    context: Context,
    attrs: AttributeSet?,
    val viewport: CanvasViewport,
    initialContextGen: Int,
) : GLSurfaceView(context, attrs) {

    @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
        this(context, attrs, CanvasViewport(), 0)

    val renderDiagnostics = RenderDiagnostics()
    // Per-frame observation takes a lock and allocates on the GL thread, and nothing in a release
    // build reads it; debuggable builds (branch tests, instrumentation) keep the full record.
    private val glRenderer = GlRenderer(initialContextGen, renderDiagnostics.takeIf {
        context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    })
    private var captureRetired = false
    private val diagnosticCapture = lazy {
        SurfaceCapture.forView(this).also { if (captureRetired) it.close() }
    }

    fun captureSurface(callback: (SurfaceCapture.Result) -> Unit) = diagnosticCapture.value.request(callback)

    private fun retireCapture() {
        captureRetired = true
        if (!diagnosticCapture.isInitialized()) return
        try {
            diagnosticCapture.value.close()
        } catch (_: Exception) {
            // A diagnostic client's notification must not interrupt native-host replacement.
            // close already revoked the callback; the native completion still owns cleanup.
            android.util.Log.w("SurfaceCapture", "Retired capture callback failed")
        }
    }

    private val configChooser = MsaaConfigChooser()

    var detachedFromWindow = false
        private set

    fun replacementForAttach(): InfiniteCanvasView {
        check(detachedFromWindow && !isAttachedToWindow)
        retireCapture()
        return InfiniteCanvasView(context, null, viewport, glRenderer.contextGen).also {
            it.background = background
            it.paperColor = paperColor
            it.darkAppearance = darkAppearance
            it.minimapVisible = minimapVisible
            it.contentBounds = contentBounds
            it.accent = accent
            it.scene = scene
            it.input = input
            it.hover = hover
            it.genericMotion = genericMotion
            it.onKey = onKey
            it.afterLayout = afterLayout
            it.onContextReady = onContextReady
            it.onInputLost = onInputLost
            it.onFirstFrame = onFirstFrame
            it.onFourFingerTap = onFourFingerTap
            it.onTwoFingerTap = onTwoFingerTap
            it.onThreeFingerTap = onThreeFingerTap
            it.crossPaneTouchGate.shouldBlock = crossPaneTouchGate.shouldBlock
            it.setEraserCursor(cursorAt, cursorRadius)
        }
    }

    var background: CanvasBackground = CanvasBackground()
        set(value) {
            field = value
            publish()
        }

    var paperColor: Rgba = Rgba(255, 255, 255, 255)
        set(value) {
            field = value
            if (coverGeneration != 0) setBackgroundColor(value.toArgb())
            publish()
        }

    private var coverGeneration = 0

    var onFirstFrame: (() -> Unit)? = null

    private fun coverUntilFirstFrame() {
        val generation = ++coverGeneration
        setBackgroundColor(paperColor.toArgb())
        publishThen {
            post {
                if (generation != coverGeneration) return@post
                coverGeneration = 0
                setBackground(null)
                onFirstFrame?.invoke()
            }
        }
    }

    var darkAppearance: Boolean = false
        set(value) { field = value; publish() }

    val lightBlackInk: Boolean
        get() = com.xnotes.core.pal.NightInk.enabled(darkAppearance, paperColor)

    var scene: GlScene?
        get() = glRenderer.scene
        set(value) {
            glRenderer.scene = value
        }

    var input: ((MotionEvent) -> Boolean)? = null

    var hover: ((MotionEvent) -> Boolean)? = null

    var genericMotion: ((MotionEvent) -> Unit)? = null

    var onKey: ((KeyEvent) -> Boolean)? = null

    var afterLayout: (() -> Unit)? = null

    var onContextReady: ((Int) -> Unit)?
        get() = glRenderer.onContextReady
        set(value) {
            glRenderer.onContextReady = value
        }

    val msaaSamples: Int get() = configChooser.chosenSamples

    val stats: GlStats get() = glRenderer.stats.copy(msaaSamples = configChooser.chosenSamples)

    var onFourFingerTap: (() -> Unit)? = null

    var onTwoFingerTap: (() -> Unit)? = null

    var onThreeFingerTap: (() -> Unit)? = null

    val failure: String? get() = glRenderer.failure

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(configChooser)
        glRenderer.msaaSamples = { configChooser.chosenSamples }
        setRenderer(glRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        // Only a hint, and routinely ignored: onSurfaceCreated still has to rebuild everything.
        preserveEGLContextOnPause = true
        isFocusableInTouchMode = true
    }

    private var cursorAt: com.xnotes.core.geometry.Pt? = null
    private var cursorRadius = 0.0

    var minimapVisible: Boolean = false
        set(value) {
            field = value
            publish()
        }

    var contentBounds: com.xnotes.core.geometry.Rect? = null
        set(value) {
            field = value
            publish()
        }

    var accent: Rgba = Rgba(0, 230, 118, 255)
        set(value) {
            field = value
            publish()
        }

    fun setEraserCursor(at: com.xnotes.core.geometry.Pt?, radiusPx: Double) {
        if (cursorAt == at && cursorRadius == radiusPx) return
        cursorAt = at
        cursorRadius = radiusPx
        publish()
    }

    private var publishRequests = 0

    private var interactive = false
    private val idleRunnable = Runnable { stopInteractive() }

    fun publish() {
        publishRequests++
        glRenderer.frame = FrameState(
            zoom = viewport.zoom,
            scrollX = viewport.scrollX,
            scrollY = viewport.scrollY,
            widthPx = viewport.widthPx,
            heightPx = viewport.heightPx,
            background = background,
            paper = paperColor,
            lightBlackInk = lightBlackInk,
            cursorX = cursorAt?.x ?: 0.0,
            cursorY = cursorAt?.y ?: 0.0,
            cursorRadius = cursorRadius,
            cursorVisible = cursorAt != null && cursorRadius > 0.0,
            minimapVisible = minimapVisible,
            contentBounds = contentBounds,
            accent = accent,
            insetRight = viewport.insetRight,
            insetBottom = viewport.insetBottom,
        )
        glRenderer.publishRequests = publishRequests
        // In continuous mode the render thread is already drawing every refresh; otherwise ask for
        // a frame now. GLSurfaceView collapses a burst of requests into one draw by itself.
        if (!interactive) requestRender()
    }

    fun setInteractive(active: Boolean, linger: Boolean = true) {
        removeCallbacks(idleRunnable)
        if (active) {
            if (!interactive) {
                interactive = true
                renderMode = RENDERMODE_CONTINUOUSLY
            }
            return
        }
        // Normally linger, so a drag that pauses mid-gesture does not pay the wake cost to resume.
        // Inking asks for it at once, because every frame it stays up is a frame of lag under the pen.
        if (linger) postDelayed(idleRunnable, IDLE_LINGER_MS) else stopInteractive()
    }

    private fun stopInteractive() {
        if (!interactive) return
        interactive = false
        renderMode = RENDERMODE_WHEN_DIRTY
        requestRender()
    }

    fun onGlThread(work: () -> Unit) = queueEvent(work)

    override fun onAttachedToWindow() {
        renderDiagnostics.attached()
        super.onAttachedToWindow()
        detachedFromWindow = false
        // A frame count only means something next to the rate the panel can actually show.
        glRenderer.displayHz = (display?.refreshRate ?: 60f).toDouble()
    }

    var onInputLost: (() -> Unit)? = null

    override fun onDetachedFromWindow() {
        renderDiagnostics.detached()
        onInputLost?.invoke()
        removeCallbacks(idleRunnable)
        super.onDetachedFromWindow()
        detachedFromWindow = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        renderDiagnostics.layoutChanged(w, h)
        super.onSizeChanged(w, h, oldw, oldh)
        viewport.widthPx = w
        viewport.heightPx = h
        afterLayout?.invoke()
        publish()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        renderDiagnostics.surfaceCreated()
        // Every new surface starts empty: on opening, after a host change, on return from the background.
        coverUntilFirstFrame()
        super.surfaceCreated(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val frame = holder.surfaceFrame
        renderDiagnostics.surfaceChanged(frame.width(), frame.height())
        super.surfaceChanged(holder, format, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Observe invalidation before GLSurfaceView waits for its worker.
        renderDiagnostics.surfaceDestroyed()
        super.surfaceDestroyed(holder)
    }

    fun publishThen(action: () -> Unit) {
        glRenderer.runAfterFrame { queueEvent(action) }
        publish()
    }

    fun setUnbufferedStylus(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        requestUnbufferedDispatch(
            if (on) android.view.InputDevice.SOURCE_STYLUS else android.view.InputDevice.SOURCE_CLASS_NONE,
        )
    }

    @Suppress("ClickableViewAccessibility")
    val crossPaneTouchGate = com.xnotes.pen.CrossPaneTouchGate()

    override fun onTouchEvent(event: MotionEvent): Boolean =
        crossPaneTouchGate.dispatch(event, ::deliverTouch)

    private fun deliverTouch(event: MotionEvent): Boolean {
        if (trackFourFingerTap(event)) return true
        if (trackMultiFingerTap(event)) return true
        return input?.invoke(event) ?: super.onTouchEvent(event)
    }

    private val fingerTaps = com.xnotes.canvas.MultiFingerTap()

    private fun trackMultiFingerTap(e: MotionEvent): Boolean {
        val cb = when (fingerTaps.tapEndedBy(e)) {
            2 -> onTwoFingerTap
            3 -> onThreeFingerTap
            else -> null
        } ?: return false
        cancelInteraction(e)
        cb()
        return true
    }

    private val fourFingerTap = com.xnotes.pen.FourFingerTap(16f * resources.displayMetrics.density)

    private fun trackFourFingerTap(e: MotionEvent): Boolean {
        return when (fourFingerTap.track(e)) {
            com.xnotes.pen.FourFingerTap.Result.PASS -> false
            com.xnotes.pen.FourFingerTap.Result.CAPTURE -> { cancelInteraction(e); true }
            com.xnotes.pen.FourFingerTap.Result.CONSUME -> true
            com.xnotes.pen.FourFingerTap.Result.TRIGGER -> { onFourFingerTap?.invoke(); true }
        }
    }

    private fun cancelInteraction(e: MotionEvent) {
        val cancel = MotionEvent.obtain(e)
        cancel.action = MotionEvent.ACTION_CANCEL
        input?.invoke(cancel)
        cancel.recycle()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean =
        hover?.invoke(event) ?: super.onHoverEvent(event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        genericMotion?.invoke(event)
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        onKey?.invoke(event) == true || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        onKey?.invoke(event) == true || super.onKeyUp(keyCode, event)

    companion object {
        private const val IDLE_LINGER_MS = 250L
    }
}
