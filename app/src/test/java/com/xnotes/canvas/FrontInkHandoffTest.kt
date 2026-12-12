package com.xnotes.canvas

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.Window
import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.History
import com.xnotes.core.infinite.PixelRect
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.tools.EraseMode
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.gl.GlWetPad
import com.xnotes.gl.GlWetPadInk
import com.xnotes.platform.AndroidSurfaceFactory
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.ui.theme.Palette
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Hold PixelCopy and the pad queue independently. No EGL context or GPU pixels are simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], shadows = [FrontInkHandoffTest.Copy::class])
@LooperMode(LooperMode.Mode.PAUSED)
class FrontInkHandoffTest {
    @Implements(PixelCopy::class)
    class Copy {
        companion object {
            var pending: PixelCopy.OnPixelCopyFinishedListener? = null

            @JvmStatic @Implementation
            fun request(window: Window, rect: Rect, image: Bitmap,
                        listener: PixelCopy.OnPixelCopyFinishedListener, handler: Handler) {
                pending = listener
            }
        }
    }

    private val page = Page(800.0, 1600.0, pdfPage = 0)
    private val state = CanvasState(Document(mutableListOf(page)), AndroidSurfaceFactory(), Palette.DEFAULT)
    private val history = History()
    private lateinit var controller: InteractionController
    private lateinit var front: FrontInk
    private var time = 10L

    @Before fun writeOnPdfAndPauseCapture() {
        // Robolectric leaves EGL's zero-handle constants null.
        fun <T> zero(type: Class<T>): T = ReflectionHelpers.callConstructor(
            type, ReflectionHelpers.ClassParameter.from(java.lang.Long.TYPE, 0L),
        )
        if (EGL14.EGL_NO_DISPLAY == null) EGL14.EGL_NO_DISPLAY = zero(EGLDisplay::class.java)
        if (EGL14.EGL_NO_CONTEXT == null) EGL14.EGL_NO_CONTEXT = zero(EGLContext::class.java)
        if (EGL14.EGL_NO_SURFACE == null) EGL14.EGL_NO_SURFACE = zero(EGLSurface::class.java)
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        activity.window.decorView.layout(0, 0, 1000, 1000)
        val view = CanvasView(activity)
        val pad = GlWetPad(activity, onTop = true)
        pad.layout(0, 0, 1000, 1000)
        ReflectionHelpers.setField(pad, "ready", true)
        ReflectionHelpers.setField(pad, "showing", false)
        ReflectionHelpers.setField(pad, "surfaceW", 1000)
        ReflectionHelpers.setField(pad, "surfaceH", 1000)
        // A stopped GL queue lets us run frame timeouts without issuing real GL calls.
        ReflectionHelpers.setField(pad, "handler", object : Handler(Looper.getMainLooper()) {
            override fun sendMessageAtTime(msg: Message, uptimeMillis: Long) = true
        })
        state.viewportW = 1000
        state.viewportH = 1000
        state.relayout()
        front = FrontInk(state, view, pad)
        controller = InteractionController(state, history, AndroidTextMeasurer(), {}, onContentChanged = {})
        controller.frontInk = front
        controller.setTool(Tool.PEN)
        send(MotionEvent.ACTION_DOWN, 100)
        send(MotionEvent.ACTION_MOVE, 300)
        assertTrue(front.live)
        val ink = ReflectionHelpers.getField<GlWetPadInk>(pad, "ink")
        val session = ReflectionHelpers.getField<Any>(ink, "session")
        ReflectionHelpers.getField<PixelRect>(session, "painted").set(0, 0, 400, 300)
        Copy.pending = null
        send(MotionEvent.ACTION_UP, 400)
        assertNotNull(Copy.pending)
        assertTrue(front.holding(page.items.single()))
    }

    private fun send(action: Int, x: Int, type: Int = MotionEvent.TOOL_TYPE_STYLUS, localY: Double = 200.0) {
        val point = state.contentToViewport(state.fromPageSpace(0, Pt(x.toDouble(), localY)))
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = type }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = point.x.toFloat(); y = point.y.toFloat(); pressure = .7f
        }
        val source = if (type == MotionEvent.TOOL_TYPE_FINGER) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_STYLUS
        val event = MotionEvent.obtain(1, time++, action, 1, arrayOf(properties), arrayOf(coords),
            0, 0, 1f, 1f, 0, 0, source, 0)
        try { assertTrue(controller.onTouch(event)) } finally { event.recycle() }
    }

    @Test fun eraseThenWriteCannotJoinRemovedStroke() = eraseThenWrite(EraseMode.STROKE)
    @Test fun areaEraseThenWriteCannotJoinUncutStroke() = eraseThenWrite(EraseMode.AREA)

    private fun eraseThenWrite(mode: EraseMode) {
        val original = page.items.single()
        controller.setToolConfig(Tool.ERASER, ToolDefaults.configFor(Tool.ERASER).copy(eraseMode = mode))
        send(MotionEvent.ACTION_DOWN, 300, MotionEvent.TOOL_TYPE_ERASER)
        send(MotionEvent.ACTION_UP, 300, MotionEvent.TOOL_TYPE_ERASER)
        assertFalse(front.holding(original))
        assertFalse(original in page.items)
        assertEquals(mode == EraseMode.STROKE, page.items.isEmpty())
        send(MotionEvent.ACTION_DOWN, 500)
        assertFalse("new stroke joined pre-erase pixels", front.live)
        Copy.pending!!.onPixelCopyFinished(PixelCopy.SUCCESS)
        send(MotionEvent.ACTION_UP, 600)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        assertFalse("late frame restarted a finished stroke", front.live)
        history.undo()
        history.undo()
        assertSame(original, page.items.single())
    }

    @Test fun panReturnsHeldInkToPage() {
        val item = page.items.single()
        val before = state.origin()
        send(MotionEvent.ACTION_DOWN, 300, MotionEvent.TOOL_TYPE_FINGER)
        send(MotionEvent.ACTION_MOVE, 300, MotionEvent.TOOL_TYPE_FINGER, localY = 100.0)
        assertNotEquals(before, state.origin())
        assertFalse(front.holding(item))
        assertSame(item, page.items.single())
    }

    @Test fun undoFromOutsideTheGestureDoesNotLeaveJoinablePixels() {
        history.undo()
        assertTrue(page.items.isEmpty())
        send(MotionEvent.ACTION_DOWN, 500)
        assertFalse(front.live)
    }

    @Test fun firstFrameOfFreshStrokeCannotCapturePreviousBox() {
        assertNotNull(front.pad.strokeBox())
        Copy.pending!!.onPixelCopyFinished(PixelCopy.ERROR_TIMEOUT)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        send(MotionEvent.ACTION_DOWN, 500)
        assertTrue(front.live)
        assertNull(front.pad.strokeBox())
    }

    @Test fun queuedCoverCannotBeExtendedWhileWaitingForGl() {
        Copy.pending!!.onPixelCopyFinished(PixelCopy.SUCCESS)
        send(MotionEvent.ACTION_DOWN, 500)
        assertFalse(front.live)
    }

    @Test fun uninterruptedWritingCanStillJoin() {
        send(MotionEvent.ACTION_DOWN, 500)
        assertTrue(front.live)
        assertTrue(front.holding(page.items.single()))
    }
}
