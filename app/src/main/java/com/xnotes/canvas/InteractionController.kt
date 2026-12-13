package com.xnotes.canvas

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Geometry
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.AddItems
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.EraseItems
import com.xnotes.core.history.History
import com.xnotes.core.history.LockItems
import com.xnotes.core.history.EditLabel
import com.xnotes.core.history.MoveItems
import com.xnotes.core.history.RefillShapes
import com.xnotes.core.history.ReorderItems
import com.xnotes.core.history.Regroup
import com.xnotes.core.infinite.sameOrder
import com.xnotes.core.model.Arrange
import com.xnotes.core.model.arrangeOrder
import com.xnotes.core.history.RemoveMarkup
import com.xnotes.core.history.ReplacePageItems
import com.xnotes.core.history.ResizeItem
import com.xnotes.core.history.RestyleItems
import com.xnotes.core.history.RestyleBox
import com.xnotes.core.history.TransferItems
import com.xnotes.core.history.TransformItems
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorDraft
import com.xnotes.core.model.ConnectorEdit
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.EraseRule
import com.xnotes.core.model.deepCopyAll
import com.xnotes.core.model.GeoHandle
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.RectHandle
import com.xnotes.core.model.Resizable
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeHandle
import com.xnotes.core.model.GeometrySnapshot
import com.xnotes.core.model.Glue
import com.xnotes.core.model.GlueFollow
import com.xnotes.core.model.Labelled
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TapeHandle
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapeMode
import com.xnotes.core.model.TapePattern
import com.xnotes.core.tape.TapeGeometry
import com.xnotes.core.model.BoxDefaults
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.model.TextStyle
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.pdf.MarkupPainter
import com.xnotes.core.stroke.RecognizedShape
import com.xnotes.core.stroke.Scribble
import com.xnotes.core.stroke.Sample
import com.xnotes.core.stroke.HighlighterShape
import com.xnotes.core.stroke.ShapeRecognizer
import com.xnotes.core.stroke.Stabilizer
import com.xnotes.core.stroke.StrokeEngine
import com.xnotes.core.stroke.StrokeSimplify
import com.xnotes.core.text.FlowRange
import com.xnotes.core.tools.EraseMode
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.MarkupMode
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolConversions
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.edit.PageSpace
import com.xnotes.edit.PagedStrokeCapture
import com.xnotes.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import com.xnotes.core.model.sourcePoint

enum class PointerMode {
    IDLE, DRAW, ERASE, BAND, LASSO_DRAW, SHOT, SHAPE, MOVE, RESIZE, TRANSFORM, PAN, PINCH, FLOW_TEXT,
    TEXT_DRAG, RULER_MOVE, RULER_TRANSFORM, RULER_ROTATE, PDF_TEXT, VERTEX, POLYGON, CONNECT, JOINT, SLIDE, TAPE, ROOM,
    ROOM_BUTTON, SHOT_RESIZE, SHOT_MOVE,
}

data class EditingField(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val fontPx: Double,
    val zoom: Double,
    val face: FontFace,
    val rgba: Rgba,
    val text: String,
    val rotation: Double = 0.0,
    val centred: Boolean = false,
) {
    fun screenBounds(): Rect = screenBounds(Rect(0.0,0.0,width,height))

    fun screenBounds(local:Rect):Rect {
        val a=Math.toRadians(rotation)
        val cs=kotlin.math.cos(a);val sn=kotlin.math.sin(a)
        return Rect.bounding(listOf(Pt(local.left,local.top),Pt(local.right,local.top),Pt(local.right,local.bottom),Pt(local.left,local.bottom)).map {
            Pt(x+(it.x*cs-it.y*sn)*zoom,y+(it.x*sn+it.y*cs)*zoom)
        })
    }
}

data class TextBar(
    val rect: Rect,
    val face: FontFace,
    val pointSize: Double,
    val editing: Boolean,
)

class InteractionController(
    private val state: CanvasState,
    val history: History,
    private val textMeasurer: TextMeasurer,
    private val requestRender: () -> Unit,
    private val onContentChanged: () -> Unit = {},
    private val onViewChanged: () -> Unit = {},
    private val onPinchEngaged: () -> Unit = {},
    private val onSelectionChanged: (Boolean) -> Unit = {},
    private val onToolChanged: (Tool) -> Unit = {},
    private val onTextEditStart: (EditingField?) -> Unit = {},
    private val onTextEditEnd: () -> Unit = {},
    private val onSelectionMenu: (Rect?) -> Unit = {},
    private val onScreenshotMenu: (Rect?) -> Unit = {},
    private val onContextMenu: (Pt, Pt, CanvasItem?) -> Unit = { _, _, _ -> },
    private val onAddPageAtEnd: () -> Unit = {},
    private val onHaptic: () -> Unit = {},
) {
    var clipboardHasImage: () -> Boolean = { false }

    var flowText: FlowTextController? = null

    var onContentTransactionChanged: (() -> Unit)? = null

    val hasPendingContentTransaction: Boolean
        get() = when (mode) {
            PointerMode.DRAW, PointerMode.ERASE, PointerMode.MOVE, PointerMode.RESIZE,
            PointerMode.TRANSFORM, PointerMode.VERTEX, PointerMode.JOINT, PointerMode.SLIDE,
            PointerMode.ROOM, PointerMode.SHAPE, PointerMode.TAPE, PointerMode.CONNECT,
            PointerMode.TEXT_DRAG -> true
            else -> false
        } || editingText != null || labelContentChanged() ||
            !restyleBaseline.isNullOrEmpty() || !refillBaseline.isNullOrEmpty() || flowText?.hasPendingBurst == true

    private fun labelContentChanged(): Boolean {
        val shape = editingLabel ?: return false
        val after = shape.label?.takeIf { it.text.isNotBlank() }
        val before = labelBefore?.takeIf { it.text.isNotBlank() }
        return if (after == null) before != null else !after.sameAs(before)
    }

    var onLinkTap: ((pageIndex: Int, pageLocal: Pt) -> Boolean)? = null

    var onUserMovedView: (() -> Unit)? = null

    var onUserDraggedView: (() -> Unit)? = null

    var onBareTap: (() -> Unit)? = null

    var onAudioTap: ((pageIndex: Int, pageLocal: Pt) -> Boolean)? = null

    var onMarkupTap: ((at: Pt, withLink: Boolean) -> Boolean)? = null

    var onTap: ((at: Pt) -> Boolean)? = null

    var onBookmarkCorner: ((page: Int) -> Unit)? = null

    var pdfFilter: (() -> PdfPageFilter)? = null

    private var chrome: Rgba = Rgba(0, 0, 0)

    var pdfText: PdfTextController? = null

    var searchTints: SearchTints? = null

    var markupOverlay: MarkupOverlay? = null

    var noteIcons: NoteIcons? = null
    val document: Document get() = state.document

    var tool: Tool = Tool.DEFAULT
        private set

    var previousTool: Tool? = null
        private set
    var inkColor: Rgba = InkPalette.DEFAULT

    var fingerDraws: Boolean = false

    var readOnly: Boolean
        get() = state.readOnly
        set(value) {
            if (value == state.readOnly) return
            if (value) {
                if (hoverActionTool != null) endHoverAction()
                if (tool == Tool.INSERT_SPACE) insertSpace.hoverAt(null)
                commitTextEdit()
                flowText?.endSession()
                abortGesture()
                finishPolygonDraft()
                clearSelection()
                clearScreenshot()
                eraserCursor = null
                connectHot = emptyList()
            }
            state.readOnly = value
            requestRender()
        }

    var zoomLockPan: String = "single"

    var flingEnabled: Boolean = true

    var detectShapes: Boolean = false

    var penButtonTool: Tool? = Tool.ERASER

    var penButton2Tool: Tool? = Tool.PAN

    private val stylusButtons = StylusButtonLatch()

    private fun penButtonToolFor(button: Int): Tool? = when (button) {
        StylusButtonLatch.BUTTON_1 -> penButtonTool
        StylusButtonLatch.BUTTON_2 -> penButton2Tool
        else -> null
    }

    var penButtonHover: Boolean = false

    private var hoverActionTool: Tool? = null

    private val toolConfigs: MutableMap<Tool, ToolConfig> =
        Tool.entries.associateWith { ToolDefaults.configFor(it) }.toMutableMap()

    val layerGestureIdle: Boolean get() = mode == PointerMode.IDLE
    private var mode = PointerMode.IDLE

    // DRAW
    private val strokeCapture = PagedStrokeCapture(object : PageSpace {
        override val zoom get() = state.zoom
        override fun pageAt(content: Pt) = state.pageIndexAtContent(content)
        override fun toPage(page: Int, content: Pt) = state.toPageSpace(page, content)
        override fun fromPage(page: Int, local: Pt) = state.fromPageSpace(page, local)
        override fun hasPage(page: Int) = page in state.pageRects.indices
        override fun writable(page: Int) = state.document.pages[page].layers.writable
    })

    private val liveStroke get() = strokeCapture.live
    private val strokePageIndex get() = strokeCapture.page

    private fun abandonStroke() {
        strokeCapture.cancel()
        frontInk?.abandon()
    }

    private var drawingPointerId = -1
    private var drawingIsStylus = false

    // SHAPE SNAP (hold a freehand stroke still → it becomes a real shape)
    private var dwellRunnable: Runnable? = null
    private var dwellAnchor = Pt.ZERO
    private var shapeAnchor = Pt.ZERO // where the shape being drawn was pressed
    private var dwellEligible = false
    private var snappedSelectionPendingMenu = false
    private var strokeDismissedSelection = false

    private val crossedSegments = mutableListOf<Command>()

    private val crossedPieces = mutableListOf<Triple<Stroke, Int, Boolean>>()

    // PAN + inertial fling
    private var lastPan = Pt.ZERO
    private var lastMoveMs = 0L
    private var panVel = Pt.ZERO // smoothed finger velocity, viewport px/s
    private var panDownViewport = Pt.ZERO // where the current pan began (viewport px), for tap-to-dismiss
    private var panFromPenButton = false // a side-button pan parks where the pen lifted: no glide
    private var downStoppedFling = false // this touch landed on a moving glide, so its lift isn't a dismiss tap
    private var viewDragged = false // this touch has panned or pinched the view past tap range
    private var panMayCommitText = false // pan begun off an open text box: a tap commits it, a drag scrolls
    private var downView: CanvasState.ViewSnapshot? = null // the view as this touch went down, put back if Android takes the touch back
    private var touchTakenBack = false // Android took back a finger of this touch, so the rest of it is ignored
    // Framework singletons, created lazily on first use (always a gesture on the main thread) so
    // the controller's selection/edit logic stays constructible — and unit-testable — off-device.
    private val choreographer by lazy { Choreographer.getInstance() }
    private var flinging = false
    val isFlinging: Boolean get() = flinging
    private var flingVel = Pt.ZERO // scroll-space velocity, viewport px/s
    private var lastFlingMs = 0L
    private val flingFrame = Choreographer.FrameCallback { frameTimeNanos -> stepFling(frameTimeNanos) }

    // Animate the incoming spread from the side after a paginated swipe.
    private var pageFlipAnimating = false
    private var pageFlipStartMs = 0L
    private var pageFlipStartOffset = 0.0
    private var pageFlipTargetOffset = 0.0
    private var pageFlipDestinationRow: Int? = null
    private var pageFlipDurationMs = 0.0
    private val pageFlipFrame = Choreographer.FrameCallback { frameTimeNanos -> stepPageFlip(frameTimeNanos) }

    // ELASTIC OVERSCROLL (pull past the bottom end to add a page)
    private var overscrollArmed = false
    private var overscrollSettling = false
    private var lastOverscrollMs = 0L
    private val overscrollFrame = Choreographer.FrameCallback { frameTimeNanos -> stepOverscrollSettle(frameTimeNanos) }

    // PINCH
    private var pinchInitDist = 1.0
    private val pinchGate = PinchGate()
    private var pinchInitZoom = 1.0
    private var pinchAnchorContent = Pt.ZERO

    // RULER (transient screen-space straightedge; no model/undo state)
    val ruler = Ruler()
    private var rulerGrabOffset = Pt.ZERO            // ruler.center − grab point, for 1-finger move
    private var rulerXformStartCentroid = Pt.ZERO    // two-finger transform anchors
    private var rulerXformStartFingerAngle = 0.0
    private var rulerXformStartCenter = Pt.ZERO
    private var rulerXformStartRuler = 0.0
    private var rulerRotateSign = 1.0                // +1 if dragging the +direction handle, −1 the other
    private val rulerSnap = AxisSnap()
    // SNAP (per-sample magnet, live for the current stroke only)
    private var snapEngaged = false
    private var snapTopSide = false                  // which long edge the ink is riding
    private var snapRunStartEdge: Pt? = null         // start of the current engaged run, on the edge (viewport)
    private var snapCurrentEdge: Pt? = null          // current point on the edge (viewport)
    private var snapPenViewport: Pt? = null          // actual (unprojected) pen, for readout placement

    // MAGIC WAND (ephemeral "disappearing ink"; no model/undo/cache/save state)
    private var wandMode = false
    private val fadingStrokes = mutableListOf<FadingStroke>()
    private var fadeAlpha = 1.0                       // shared multiplier, 1 = solid, 0 = gone
    private var fading = false                        // true while the fade loop runs
    private var fadeStartMs = 0L
    private val fadeFrame = Choreographer.FrameCallback { t -> stepFade(t) }
    private var fadeTimerRunnable: Runnable? = null

    private class FadingStroke(val stroke: Stroke, val pageIndex: Int)

    // SELECTION
    private val selection = mutableListOf<Selected>()
    private val lassoPoints = mutableListOf<Pt>()
    private var bandRect: Rect? = null
    private var moveOrigin = Pt.ZERO
    private var moveOffset = Pt.ZERO

    // SCREENSHOT (drag a rectangle; on release it stays frozen and offers "copy as image")
    var screenshotRect: Rect? = null
        private set
    private var screenshotOrigin = Pt.ZERO
    private var screenshotDocument:Document?=null
    private var shotStart: Rect? = null
    private var shotGrab: HandleId? = null
    private var shotGrabAt = Pt.ZERO

    // ERASE
    private val eraseRemovals = mutableListOf<Pair<Page, CanvasItem>>()
    private val eraseSnapshots = linkedMapOf<Page, List<CanvasItem>>()
    private val eraseMarkups = mutableListOf<RemoveMarkup>()
    private val eraseUnfilled = mutableListOf<RefillShapes.Entry>()
    private var eraserCursor: Pt? = null // viewport pixels
    private var toolBeforeEraser: Tool? = null
    private var toolBeforeSelect: Tool? = null
    private var toolBeforeScreenshot: Tool? = null
    private val insertSpace = InsertSpaceGesture(state, history, { requestRender() }, { configFor(Tool.INSERT_SPACE).colorOverride }) { page, rect -> repairRegion(page, rect) }
    private var erasingWithFinger = false

    fun hasClipboardItems(): Boolean = ItemClipboard.clip != null

    // SHAPE
    var shapeConfig: ShapeConfig = ShapeConfig()
        set(value) {
            val marked = connecting
            field = value
            // Arming a connector chip shows where connectors glue; choosing a shape hides it again.
            if (marked != connecting) requestRender()
        }

    // A connector being drawn with a connector chip armed, on the page it set off from.
    private var connectorDraft: ConnectorDraft? = null
    private var connectorPage = -1

    private var connectHot: List<Pair<Int, Pt>> = emptyList()

    val connecting: Boolean get() = tool == Tool.SHAPE && shapeConfig.connector != null

    private val marking: Boolean
        get() = connecting || jointEdit?.grab.let { it == ConnectorEdit.Grab.START || it == ConnectorEdit.Grab.END }

    // Connectors kept joined to what a gesture moves, page by page, drawn live (lifted) while it runs.
    private var follows: List<Pair<Int, GlueFollow>> = emptyList()
    private var followed: Set<CanvasItem> = emptySet()
    private var followedFrom: List<Rect> = emptyList()

    // A drag of a lone connector's own handle.
    private var jointEdit: ConnectorEdit? = null
    private var jointPage = -1
    private var jointDownAt = Pt.ZERO
    private var jointMoved = false
    private var lastWaypointTap = -1
    private var lastWaypointTapAt = 0L

    // A lone connector dragged by its line lets go of what it joined; how it was, for undo.
    private var looseBefore: GeometrySnapshot? = null

    // A label being slid along its line, on its page, and the item as the slide found it.
    private var slideSel: Selected? = null
    private var slideBefore: GeometrySnapshot? = null
    private var pendingShape: ShapeItem? = null
    private var shapePageIndex: Int? = null

    // TAPE (laid by a drag; a tap on one peels it back or covers it again)
    private var pendingTape: TapeItem? = null
    private var tapePageIndex: Int? = null
    private var tapeStart: Pt? = null                // the press, page space
    private val tapePath = ArrayList<Pt>()           // a freehand band's path so far, page space
    private var tapeReach = 0.0                      // farthest the drag has gone from the press, page px

    // RESIZE
    private var resizeItem: CanvasItem? = null
    private var resizeHandle: HandleId? = null
    private var resizeOldGeom: GeoHandle? = null
    private var resizePageIndex: Int = -1

    // GENERIC TRANSFORM (resize + rotate for any single non-line / multi / mixed selection)
    private var selObb: Obb? = null // the tilting selection box; null when nothing is selected
    private var txItems: List<Selected> = emptyList()
    private var txSnaps: List<GeometrySnapshot> = emptyList()
    private var txStartObb: Obb? = null
    private var txMargin = 0.0 // how far outside the box its handles sat, kept behind the pointer
    private var txHandle: HandleId? = null // non-null = scale via this box handle; null = rotate

    // A point drag on a lone shape: what it grabbed, the shape before (for a tap that changes
    // nothing) and the free, maybe split shape the drag measures from.
    private var vertexSel: Selected? = null
    private var vertexSpot: com.xnotes.core.shapes.PathSpot? = null
    private var vertexBefore: GeometrySnapshot? = null
    private var vertexBase: GeometrySnapshot? = null
    private var vertexDownAt = Pt.ZERO
    private var vertexMoved = false
    private var vertexWasEdge = false
    private var knobIndex = -1 // set when the point drag is a knob's rather than a vertex's

    // The last tap on a vertex dot, for the double tap that deletes it.
    private var lastVertexTap: com.xnotes.core.shapes.PathSpot? = null
    private var lastVertexTapAt = 0L
    private var txCenter = Pt.ZERO
    private var txGrabAngle = 0.0
    private var txStartAngle = 0.0

    // LONG-PRESS GRAB
    private val handler by lazy { Handler(Looper.getMainLooper()) } // lazy: see [choreographer]
    private var longPressRunnable: Runnable? = null
    private var longPressStart = Pt.ZERO
    private var longPressContent = Pt.ZERO
    private var longPressCandidate: Selected? = null
    private var longPressLocked: CanvasItem? = null
    private var longPressPrevTool: Tool? = null

    private var longPressTextPage = -1

    private var lockedPressAt: Pt? = null

    private var dismissPressAt: Pt? = null

    private var markupPressAt: Pt? = null

    // TEXT EDITING
    private var editingText: TextItem? = null
    private var editingIsNew = false
    private var editingPageIndex = -1
    private var editingSurface: BoxSurface? = null

    private var editingAdd: Command? = null

    private var editingWas: Rect? = null
    val editingItem: TextItem? get() = editingText

    val isEditingText: Boolean get() = editingText != null || editingLabel != null

    var onBoxTyping: (Boolean) -> Unit = {}

    var boxReveal: (com.xnotes.core.text.Paragraph) -> Int = { -1 }

    var boxDefaults: BoxDefaults = BoxDefaults()

    private var textTapEdits = false
    private var textTapAt = Pt.ZERO

    val isEditingLabel: Boolean get() = editingLabel != null
    val editingPage: Int get() = editingPageIndex

    // LABEL EDITING (a shape's label, typed in the same overlay a text box uses)
    private var editingLabel: Labelled? = null
    private var labelPageIndex = -1
    private var labelBefore: ShapeLabel? = null

    // DOUBLE TAP (a shape's label)
    private var tapCandidate = false
    private var tapDownViewport = Pt.ZERO
    private var tapDownTime = 0L
    private var lastTapViewport: Pt? = null
    private var lastTapTime = 0L

    // What was selected as each tap went down: a double tap labels only a shape that was not.
    private var tapDownSelected: Set<CanvasItem> = emptySet()
    private var lastTapSelected: Set<CanvasItem> = emptySet()

    var textFace: FontFace = TextItem.DEFAULT_FACE
        private set
    var textPointSize: Double = TextItem.DEFAULT_POINT_SIZE
        private set

    // TEXT DRAG-CREATE (drag a rectangle to size a new box; a tap makes a default one)
    private var textDragStart = Pt.ZERO // content space
    private var textDragRect: Rect? = null // content space, for the live preview
    private var textDragPageIndex = -1

    var frontInk: FrontInk? = null

    init {
        state.paintLayerPreview = { page, r ->
            for (sel in selection) {
                if (state.document.pages.getOrNull(sel.pageIndex) !== page || sel.item in followed || state.isUnderText(page, sel.item)) continue
                val offset = state.vectorToPageSpace(moveOffset)
                r.withSave { r.translate(offset.x, offset.y); state.paintItem(sel.item, r, page) }
            }

            if (strokePageIndex?.let { state.document.pages.getOrNull(it) } === page)
                liveStroke?.let { state.paintLiveStroke(r, it, page) }
            if (shapePageIndex?.let { state.document.pages.getOrNull(it) } === page) pendingShape?.paint(r)
            if (tapePageIndex?.let { state.document.pages.getOrNull(it) } === page) pendingTape?.paint(r)
            if (state.document.pages.getOrNull(connectorPage) === page) connectorDraft?.connector?.paint(r)
        }
        state.isLiftedItem = { item ->
            item === editingText || item === editingLabel || item in followed || frontInk?.holding(item) == true ||
                selection.any { it.item === item } || item in insertSpace.lifted
        }
        // A selected fill under the typed text stays under the ink, moving with the drag.
        state.paintLiftedUnderText = { page, r ->
            for (sel in selection) {
                if (sel.item in followed || state.document.pages.getOrNull(sel.pageIndex) !== page) continue
                if (!state.isUnderText(page, sel.item)) continue
                r.withSave {
                    r.translate(moveOffset.x, moveOffset.y)
                    state.applyPageTransform(r, page)
                    state.paintItem(sel.item, r, state.document.pages[sel.pageIndex])
                }
            }
        }
    }

    fun layerSelection(page: Page): List<CanvasItem> = selection.filter { state.document.pages.getOrNull(it.pageIndex) === page }.map { it.item }

    val hasSelection: Boolean get() = selection.isNotEmpty()

    fun selectedItems(): List<CanvasItem> = selection.map { it.item }

    fun configFor(t: Tool): ToolConfig = toolConfigs[t] ?: ToolDefaults.configFor(t)

    fun setToolConfig(t: Tool, config: ToolConfig) {
        toolConfigs[t] = config
    }

    fun setTool(t: Tool) {
        if (t == tool) {
            return
        }
        // Remember what to re-arm if the eraser/select/screenshot/text later switches back (the tool it replaced).
        if (t == Tool.ERASER) toolBeforeEraser = tool
        if (t == Tool.SELECT) toolBeforeSelect = tool
        if (t == Tool.SCREENSHOT && tool != Tool.SCREENSHOT) toolBeforeScreenshot = tool
        if (tool == Tool.INSERT_SPACE) insertSpace.hoverAt(null)
        commitTextEdit()
        if (t != Tool.TEXT) flowText?.endSession()
        abortGesture()
        finishPolygonDraft()
        clearSelection()
        clearScreenshot()
        eraserCursor = null
        previousTool = tool
        tool = t
        onToolChanged(t)
        requestRender()
        onContentTransactionChanged?.invoke()
    }

    fun rulerVisible(): Boolean = ruler.visible

    fun toggleRuler() {
        ruler.visible = !ruler.visible
        if (ruler.visible && !ruler.initialized) {
            ruler.placeDefault(state.viewportW.toDouble(), state.viewportH.toDouble(), state.devicePxPerDp)
        }
        if (ruler.visible) clampRuler()
        requestRender()
    }

    fun wandEnabled(): Boolean = wandMode

    fun setAllTapePeeled(peeled: Boolean) {
        for (page in state.document.pages) {
            var dirty: Rect? = null
            for (item in page.editableItems) {
                if (item !is TapeItem || item.peeled == peeled) continue
                item.peeled = peeled
                dirty = dirty?.union(item.paintBounds()) ?: item.paintBounds()
            }
            dirty?.let { repairRegion(page, it) }
        }
        requestRender()
    }

    fun toggleWand() {
        wandMode = !wandMode
        if (!wandMode) clearFading()
        requestRender()
    }

    fun onTouch(e: MotionEvent): Boolean =
        try { dispatchTouch(e) } finally { onContentTransactionChanged?.invoke() }

    private fun dispatchTouch(e: MotionEvent): Boolean {
        if (touchTakenBack && e.actionMasked != MotionEvent.ACTION_DOWN) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchTakenBack = false
                tapDown(e)
                handleDown(e)
                downView = state.snapshotView()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tapCandidate = false
                handlePointerDown(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (tapCandidate && Pt(e.x.toDouble(), e.y.toDouble()).distanceTo(tapDownViewport) > TAP_SLOP) tapCandidate = false
                handleMove(e)
            }
            MotionEvent.ACTION_POINTER_UP ->
                if (movingView() && isCancelledLift(e)) {
                    touchTakenBack = true
                    takeBackTouch()
                } else {
                    handlePointerUp(e)
                }
            MotionEvent.ACTION_UP -> {
                handleUp(e)
                tapUp(e)
            }
            MotionEvent.ACTION_CANCEL -> takeBackTouch()
        }
        return true
    }

    private fun movingView(): Boolean = mode == PointerMode.PAN || mode == PointerMode.PINCH

    private fun selectionGestureActive(): Boolean = when (mode) {
        PointerMode.MOVE, PointerMode.RESIZE, PointerMode.TRANSFORM,
        PointerMode.VERTEX, PointerMode.JOINT, PointerMode.SLIDE -> true
        else -> false
    }

    private fun takeBackTouch() {
        tapCandidate = false
        val movedView = movingView()
        abortGesture()
        if (movedView) downView?.let { state.restoreView(it); onViewChanged() }
        requestRender()
    }

    fun clearHover() {
        if (hoverActionTool != null) endHoverAction()
        eraserCursor = null
        connectHot = emptyList()
        requestRender()
        onContentTransactionChanged?.invoke()
    }

    fun onHover(e: MotionEvent): Boolean =
        try { dispatchHover(e) } finally { onContentTransactionChanged?.invoke() }

    private fun dispatchHover(e: MotionEvent): Boolean {
        if (readOnly) return false
        if (handleHoverAction(e)) return true
        if (hoverConnect(e)) return true
        if (tool == Tool.INSERT_SPACE && mode == PointerMode.IDLE) {
            val gone = e.actionMasked == MotionEvent.ACTION_HOVER_EXIT
            val v = Pt(e.x.toDouble(), e.y.toDouble())
            insertSpace.hoverAt(if (gone) null else state.viewportToContent(v), v)
            return true
        }
        val isEraserPointer = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        if (tool != Tool.ERASER && !isEraserPointer) return false
        eraserCursor = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            null
        } else {
            Pt(e.x.toDouble(), e.y.toDouble())
        }
        requestRender()
        return true
    }

    private fun handleHoverAction(e: MotionEvent): Boolean {
        val button = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) 0 else stylusButtons.buttonFor(e)
        // A press that may still be a click waits, so a click never erases under the hovering pen.
        val want = penButtonToolFor(button).takeIf {
            penButtonHover && (it == Tool.ERASER || it == Tool.PAN) && !StylusButtonLatch.clicks.mayStillClick(e.eventTime)
        }
        val vx = e.x.toDouble()
        val vy = e.y.toDouble()
        return when {
            want != null && want == hoverActionTool -> { extendHoverAction(vx, vy); true }
            want != null -> {
                if (hoverActionTool != null) endHoverAction() // the other button took over mid-hover
                beginHoverAction(vx, vy, want)
                true
            }
            hoverActionTool != null -> { endHoverAction(); true }
            else -> false
        }
    }

    private fun beginHoverAction(vx: Double, vy: Double, tool: Tool) {
        hoverActionTool = tool
        when (tool) {
            Tool.ERASER -> { clearSelection(); beginErase(vx, vy) }
            Tool.PAN -> beginPan(vx, vy, fromPenButton = true)
            else -> hoverActionTool = null
        }
        requestRender()
    }

    private fun extendHoverAction(vx: Double, vy: Double) {
        when (hoverActionTool) {
            Tool.ERASER -> eraseAt(vx, vy)
            Tool.PAN -> extendPan(vx, vy)
            else -> Unit
        }
    }

    private fun endHoverAction() {
        when (hoverActionTool) {
            Tool.ERASER -> endErase()
            Tool.PAN -> { mode = PointerMode.IDLE; startPanFling() }
            else -> Unit
        }
        hoverActionTool = null
        requestRender()
    }

    fun onGenericMotion(e: MotionEvent) {
        if (stylusButtons.onGenericMotion(e) && hoverActionTool != null) endHoverAction()
        onContentTransactionChanged?.invoke()
    }

    fun onStylusButtonKey(keyCode: Int, down: Boolean): Boolean {
        if (!stylusButtons.onKey(keyCode, down)) return false
        if (!stylusButtons.held && hoverActionTool != null) endHoverAction()
        onContentTransactionChanged?.invoke()
        return true
    }

    private fun handleDown(e: MotionEvent) {
        if (hoverActionTool != null) endHoverAction() // a hovering side-button gesture yields to contact
        downStoppedFling = flinging // captured before stopping: a tap that only halts a glide must not dismiss
        stopFling() // a new touch halts any in-progress glide
        if (pageFlipAnimating) finishPageFlip() // a touch mid-turn lands it rather than undoing it
        if (!state.verticalScroll) clearFlipPull()
        stopOverscrollSettle() // ...and lets a re-grab take over the elastic mid-spring
        panMayCommitText = false // a fresh gesture; the editing branch below re-arms it if it applies
        viewDragged = false
        lockedPressAt = null
        dismissPressAt = null
        markupPressAt = null
        val toolType = e.getToolType(0)
        val vx = e.getX(0).toDouble()
        val vy = e.getY(0).toDouble()
        val content = state.viewportToContent(Pt(vx, vy))
        drawingPointerId = e.getPointerId(0)
        drawingIsStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS

        // Resolve which tool this pointer drives:
        //  - the stylus eraser end, or the held side button, force the eraser/side-button tool;
        //  - a finger pans unless finger-draw is enabled;
        //  - otherwise the armed tool.
        val button = if (readOnly) 0 else stylusButtons.buttonFor(e)
        val buttonHeld = button != 0
        val buttonTool = penButtonToolFor(button)
        val effectiveTool: Tool = when {
            readOnly -> Tool.PAN
            toolType == MotionEvent.TOOL_TYPE_ERASER -> Tool.ERASER
            buttonTool != null -> buttonTool
            // While something is selected, the stylus grabs that selection (resize on a handle,
            // move on the body) instead of inking through it, matching the finger. Off the
            // selection a pen or tape draws and dismisses it (see beginDraw); the Shape tool only dismisses.
            hasSelection && drawingIsStylus && (tool.isStroke || tool == Tool.SHAPE || tool == Tool.TAPE) &&
                drawingGrabsSelection(content) -> Tool.SELECT
            // A finger may grab/resize the ACTIVE selection even when finger-draw is off;
            // off the selection it still pans.
            toolType == MotionEvent.TOOL_TYPE_FINGER && !fingerDraws && tool.fingerPansWhenOff &&
                fingerHitsSelection(content) -> Tool.SELECT
            // Likewise a frozen capture: a finger on a handle or inside it adjusts it.
            toolType == MotionEvent.TOOL_TYPE_FINGER && !fingerDraws && tool == Tool.SCREENSHOT &&
                fingerHitsCapture(content) -> Tool.SCREENSHOT
            // A finger otherwise pans instead of drawing/selecting/shaping/erasing (text stays usable by finger).
            toolType == MotionEvent.TOOL_TYPE_FINGER && !fingerDraws && tool.fingerPansWhenOff -> Tool.PAN
            else -> tool
        }
        val isFinger = toolType == MotionEvent.TOOL_TYPE_FINGER
        val free = readOnly || FreePointer.isFree(tool, effectiveTool, isFinger)

        // A press off the box while editing. With a finger we defer: a tap commits (re-arming the
        // prior tool), a drag scrolls the page with the edit kept live (decided in handleUp's PAN
        // branch). A stylus / side-button / eraser press commits now and proceeds as usual. A Text
        // press never spawns a new box on the same gesture (that double-create was a bug).
        if (editingText != null || editingLabel != null) {
            // On the box being typed in the press is the caret's: a tap places it, a hold selects.
            if (pressTypes(content, Pt(vx, vy))) {
                mode = PointerMode.FLOW_TEXT
                flowText?.pressAt(content, Pt(vx, vy))
                return
            }
            if (toolType == MotionEvent.TOOL_TYPE_FINGER && (effectiveTool == Tool.TEXT_BOX || editingLabel != null)) {
                panMayCommitText = true
                beginPan(vx, vy)
                return
            }
            val typedBox = editingText != null
            commitTextEdit(select = true)
            if (typedBox || effectiveTool == Tool.TEXT_BOX) {
                mode = PointerMode.IDLE
                return
            }
        }

        // A room's close button takes a press from a pen or a finger alike, and acts once it lifts there.
        if (tool == Tool.INSERT_SPACE && toolType != MotionEvent.TOOL_TYPE_ERASER && !readOnly) {
            insertSpace.buttonAt(Pt(vx, vy))?.let { button ->
                roomButton = button
                roomButtonAt = Pt(vx, vy)
                mode = PointerMode.ROOM_BUTTON
                return
            }
        }

        // Touching the ruler grabs it before the normal tool dispatch — for the stylus too, so a
        // pen-down ON the body moves it. A pen-down OFF the body falls through to drawing, where the
        // magnet snaps the in-progress stroke to the edge. Its buttons toggle; its body moves it.
        if (ruler.visible && !readOnly) {
            val v = Pt(vx, vy)
            val hi = ruler.hitHandle(v, rulerHandleDist(), (RULER_HANDLE_HIT * state.devicePxPerDp).coerceAtLeast(ruler.handleRadiusPx()))
            if (hi != null && !ruler.lockAngle) {
                rulerRotateSign = if (hi == 0) 1.0 else -1.0
                rulerSnap.begin()
                mode = PointerMode.RULER_ROTATE
                cancelLongPress()
                requestRender()
                return
            }
            val btn = ruler.hitButton(v, (RULER_BTN_HIT * state.devicePxPerDp).coerceAtLeast(ruler.buttonRadiusPx()))
            if (btn != null) {
                when (btn) {
                    RulerButton.LOCK_POS -> ruler.lockPosition = !ruler.lockPosition
                    RulerButton.LOCK_ANGLE -> ruler.lockAngle = !ruler.lockAngle
                }
                mode = PointerMode.IDLE
                requestRender()
                return
            }
            // Move zone: the body, minus an inner margin (as wide as the magnet band) along each edge
            // for the STYLUS — so a pen drawing right along the edge never accidentally grabs the ruler.
            val band = RULER_SNAP_DP * state.devicePxPerDp
            val moveHalf =
                if (toolType == MotionEvent.TOOL_TYPE_STYLUS) (ruler.thicknessPx / 2.0 - band).coerceAtLeast(0.0)
                else ruler.thicknessPx / 2.0
            if (abs(ruler.signedAcross(v)) <= moveHalf) {
                if (ruler.lockPosition) {
                    mode = PointerMode.IDLE // locked: swallow so it neither pans nor draws under the ruler
                } else {
                    mode = PointerMode.RULER_MOVE
                    rulerGrabOffset = ruler.center - v
                }
                requestRender()
                return
            }
        }

        // Taken before a draft is finished below, since that selects its polygon.
        val selected = hasSelection

        // With a connector armed, a press on a point it can glue to starts one, or only dismisses what is selected.
        val inks = (toolType != MotionEvent.TOOL_TYPE_FINGER || fingerDraws) && !readOnly
        if (connecting && inks && !buttonHeld && toolType != MotionEvent.TOOL_TYPE_ERASER && glueHitAt(content) != null) {
            cancelLongPress()
            if (polygonDraft != null) finishPolygonDraft()
            if (selected) dismissFirst(content) else beginConnector(content)
            return
        }

        // A PDF text selection's handle drags with any pointer. Otherwise only a pan or a pinch keeps
        // the selection: anything else ends it now, and a tap ends it on release.
        pdfText?.let { text ->
            if (text.press(Pt(vx, vy))) {
                mode = PointerMode.PDF_TEXT
                cancelLongPress()
                return
            }
            if (effectiveTool != Tool.PAN) text.clear()
        }

        // Zoom-lock pan preference: swallow a single-finger pan when locked and set to "double"/"none".
        // The pointer stays free, so a long press still picks up an item or selects text.
        if (effectiveTool == Tool.PAN && !singleFingerPanAllowed()) {
            mode = PointerMode.IDLE
            lockedPressAt = Pt(vx, vy)
            armLongPress(Pt(vx, vy), content, isFinger, free)
            return
        }

        // A draft only lives through Free polygon presses; anything else that draws or edits ends it.
        if (polygonDraft != null && effectiveTool != Tool.PAN && !(effectiveTool == Tool.SHAPE && shapeConfig.placesCorners)) {
            finishPolygonDraft()
        }
        if (effectiveTool != Tool.PAN && effectiveTool != Tool.SCREENSHOT &&
            state.pageIndexAtContent(content)?.let { !state.document.pages[it].layers.writable } == true) return
        when {
            effectiveTool == Tool.PAN -> beginPan(vx, vy, fromPenButton = buttonTool == Tool.PAN)
            effectiveTool.isStroke -> beginDraw(content, resolvePressure(e, 0, toolType), effectiveTool, e.eventTime, Pt(vx, vy))
            effectiveTool == Tool.ERASER -> {
                clearSelection()
                erasingWithFinger = toolType == MotionEvent.TOOL_TYPE_FINGER
                beginErase(vx, vy)
            }
            effectiveTool == Tool.SELECT -> beginSelect(content)
            effectiveTool == Tool.LASSO -> beginLasso(content)
            effectiveTool == Tool.SCREENSHOT -> beginScreenshotGesture(content)
            effectiveTool == Tool.SHAPE && selected -> dismissFirst(content)
            effectiveTool == Tool.SHAPE && shapeConfig.placesCorners -> beginPolygonTap(content)
            effectiveTool == Tool.SHAPE && shapeConfig.connector != null -> beginConnector(content)
            effectiveTool == Tool.SHAPE -> beginShape(content)
            effectiveTool == Tool.TEXT -> beginTextGesture(content, Pt(vx, vy))
            effectiveTool == Tool.TEXT_BOX -> beginTextBoxGesture(content)
            effectiveTool == Tool.MARKUP -> beginMarkup(content)
            effectiveTool == Tool.TAPE -> beginTape(content)
            effectiveTool == Tool.INSERT_SPACE -> beginInsertSpace(content)
            else -> Unit
        }
        // The flow caret owns its own long press (word selection), mid text-drag it is suppressed so
        // a hold-then-drag still sizes a box, and a markup drag held still is just a slow drag; room
        // held still under the pen is just room opened slowly, and so is a capture adjusted slowly.
        if (mode != PointerMode.FLOW_TEXT && mode != PointerMode.TEXT_DRAG && mode != PointerMode.PDF_TEXT &&
            mode != PointerMode.POLYGON && mode != PointerMode.ROOM &&
            mode != PointerMode.SHOT_RESIZE && mode != PointerMode.SHOT_MOVE &&
            // The Text box tool already holds the box it pressed: a hold there is a slow drag, not a grab.
            !(effectiveTool == Tool.TEXT_BOX && (mode == PointerMode.MOVE || mode == PointerMode.TRANSFORM))
        ) {
            armLongPress(Pt(vx, vy), content, isFinger, free)
        }
    }

    private fun beginInsertSpace(content: Pt) {
        clearSelection()
        if (insertSpace.press(content)) mode = PointerMode.ROOM
        requestRender()
    }

    private fun endInsertSpace() {
        mode = PointerMode.IDLE
        if (insertSpace.release()) onContentChanged()
    }

    private var roomButton: InsertSpaceGesture.RoomButton? = null
    private var roomButtonAt = Pt.ZERO

    private fun endRoomButton(up: Pt) {
        mode = PointerMode.IDLE
        val button = roomButton ?: return
        roomButton = null
        if (up.distanceTo(roomButtonAt) > TAP_SLOP) return
        if (insertSpace.closeRoom(button)) onContentChanged()
    }

    private fun beginMarkup(content: Pt) {
        val text = pdfText ?: return
        val (page, local) = state.pagePointAt(content) ?: return
        if (state.document.pages.getOrNull(page)?.pdfPage == null) return
        mode = PointerMode.PDF_TEXT
        markupPressAt = state.contentToViewport(content)
        text.beginToolDrag(page, local, mark = configFor(Tool.MARKUP).markupMode != MarkupMode.SELECT)
    }

    private fun handlePointerDown(e: MotionEvent) {
        cancelLongPress()
        // A second finger turns a PDF text drag into a pinch; the selection stays, a mark in the making goes.
        if (mode == PointerMode.PDF_TEXT) {
            pdfText?.interrupt()
            mode = PointerMode.IDLE
        }
        // A second finger on a ruler being moved twists/translates it instead of pinch-zooming.
        if (mode == PointerMode.RULER_MOVE && e.pointerCount >= 2) {
            beginRulerTransform(e)
            return
        }
        if (mode == PointerMode.RULER_ROTATE) return // handle-drag rotation ignores extra fingers
        if (mode == PointerMode.DRAW && drawingIsStylus) return
        // Tape laid with the pen ignores a resting hand as its ink does; laid with a finger, it yields to the pinch.
        if (mode == PointerMode.TAPE && drawingIsStylus) return
        // So does room opened with the pen; with a finger it gives way to the pinch, nothing changed.
        if (mode == PointerMode.ROOM) {
            if (drawingIsStylus) return
            insertSpace.abort()
            mode = PointerMode.IDLE
        }
        // A pinch begun on a room's button is a pinch, and the room stays.
        if (mode == PointerMode.ROOM_BUTTON) {
            roomButton = null
            mode = PointerMode.IDLE
        }
        // A finger erase (finger-draw on) yields to a two-finger pinch: commit what was erased so
        // far as one undo step, then start the zoom. A stylus-eraser erase keeps ignoring incidental
        // finger/palm contact, so a resting hand never starts a zoom mid-erase.
        if (mode == PointerMode.ERASE) {
            if (erasingWithFinger && e.pointerCount >= 2) { endErase(); beginPinch(e) }
            return
        }
        if (e.pointerCount >= 2) {
            // A pinch takes over the view, not the uncommitted geometry beneath it.
            if (selectionGestureActive()) abortGesture()
            beginPinch(e)
        }
    }

    private fun handleMove(e: MotionEvent) {
        val idx = e.findPointerIndex(drawingPointerId).coerceAtLeast(0)
        val vx = e.getX(idx).toDouble()
        val vy = e.getY(idx).toDouble()
        val content = state.viewportToContent(Pt(vx, vy))
        maybeCancelLongPress(Pt(vx, vy))
        when (mode) {
            PointerMode.DRAW -> extendDraw(e)
            PointerMode.PAN -> extendPan(vx, vy)
            PointerMode.PINCH -> updatePinch(e)
            PointerMode.RULER_MOVE -> { ruler.center = Pt(vx, vy) + rulerGrabOffset; clampRuler(); requestRender() }
            PointerMode.RULER_TRANSFORM -> updateRulerTransform(e)
            PointerMode.RULER_ROTATE -> updateRulerRotate(e)
            PointerMode.ERASE -> eraseAt(vx, vy)
            PointerMode.BAND -> extendBand(content)
            PointerMode.LASSO_DRAW -> extendLasso(content)
            PointerMode.SHOT -> extendScreenshot(content)
            PointerMode.SHOT_RESIZE -> extendScreenshotResize(content)
            PointerMode.SHOT_MOVE -> extendScreenshotMove(content)
            PointerMode.MOVE -> extendMove(content)
            PointerMode.RESIZE -> extendResize(content)
            PointerMode.TRANSFORM -> extendTransform(content)
            PointerMode.VERTEX -> extendVertex(content)
            PointerMode.POLYGON -> showPolygonDraft(content)
            PointerMode.SHAPE -> extendShape(content)
            PointerMode.TAPE -> extendTape(content)
            PointerMode.ROOM -> insertSpace.drag(content, Pt(vx, vy))
            PointerMode.ROOM_BUTTON -> if (Pt(vx, vy).distanceTo(roomButtonAt) > TAP_SLOP) { roomButton = null; mode = PointerMode.IDLE }
            PointerMode.CONNECT -> extendConnector(content)
            PointerMode.JOINT -> extendJoint(content)
            PointerMode.SLIDE -> extendSlide(content)
            PointerMode.FLOW_TEXT ->
                // A plain drag with the text tool scrolls the document; only a long-pressed
                // drag extends the selection (dragTo returns true to request the pan handoff).
                if (flowText?.dragTo(content, Pt(vx, vy)) == true) beginPan(vx, vy)
            PointerMode.TEXT_DRAG -> extendTextDrag(content)
            PointerMode.PDF_TEXT -> pdfText?.dragTo(Pt(vx, vy))
            else -> Unit
        }
    }

    private fun handlePointerUp(e: MotionEvent) {
        if (mode == PointerMode.RULER_TRANSFORM) {
            // One finger lifted: fall back to a single-finger move with whichever finger remains.
            val up = e.actionIndex
            val remaining = (0 until e.pointerCount).firstOrNull { it != up }
            if (remaining != null) {
                drawingPointerId = e.getPointerId(remaining)
                rulerGrabOffset = ruler.center - Pt(e.getX(remaining).toDouble(), e.getY(remaining).toDouble())
                mode = PointerMode.RULER_MOVE
            } else {
                mode = PointerMode.IDLE
            }
            requestRender()
            return
        }
        if (mode == PointerMode.PINCH && e.pointerCount <= 2) endPinch()
    }

    private fun handleUp(e: MotionEvent) {
        cancelLongPress()
        val idx = e.findPointerIndex(drawingPointerId).coerceAtLeast(0)
        val content = state.viewportToContent(Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble()))
        when (mode) {
            PointerMode.DRAW -> endDraw(e)
            PointerMode.PAN -> {
                mode = PointerMode.IDLE
                val upViewport = Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble())
                val tap = !downStoppedFling && upViewport.distanceTo(panDownViewport) <= TAP_SLOP
                val putAway = tap && onTap?.invoke(upViewport) == true
                if (panMayCommitText) {
                    // Press off the box while editing: only a tap commits (and re-arms the prior tool);
                    // a drag just scrolled with the edit kept live. Either way settle any elastic/glide.
                    panMayCommitText = false
                    when {
                        tap -> commitTextEdit(select = true)
                        state.overscrollY > 0.0 -> releaseOverscroll()
                        !state.verticalScroll -> endPanPaginated()
                        else -> startPanFling()
                    }
                } else {
                    // A tap ends a PDF text selection and does nothing else.
                    val textCleared = tap && pdfText?.selection != null
                    if (textCleared) pdfText?.clear()
                    // A finger tap (no drag) that didn't just halt a glide, landing off the current
                    // selection, dismisses it — the finger's counterpart to the stylus's empty-tap clear.
                    val finger = e.getToolType(idx) == MotionEvent.TOOL_TYPE_FINGER
                    val cornerHandled = !textCleared && tap && !putAway && finger && state.overscrollY <= 0.0 && tryBookmarkCorner(upViewport)
                    val linkHandled = !textCleared && !cornerHandled && tap && state.overscrollY <= 0.0 && tryLinkTap(content)
                    if (tap && !putAway && !textCleared && !cornerHandled && !linkHandled && !hasSelection && e.eventTime - e.downTime < LONG_PRESS_MS) onBareTap?.invoke()
                    when {
                        textCleared || linkHandled || cornerHandled -> Unit
                        state.overscrollY > 0.0 -> releaseOverscroll()
                        tap && hasSelection && selectionChromeBox()?.contains(content) != true -> clearSelection()
                        !state.verticalScroll -> endPanPaginated()
                        else -> startPanFling()
                    }
                }
            }
            PointerMode.PINCH -> endPinch()
            PointerMode.ERASE -> { endErase(); maybeSwitchBackAfterErase() }
            PointerMode.BAND -> endBand()
            PointerMode.LASSO_DRAW -> endLasso()
            PointerMode.SHOT -> endScreenshot()
            PointerMode.SHOT_RESIZE -> endScreenshotAdjust()
            PointerMode.SHOT_MOVE -> endScreenshotAdjust()
            PointerMode.MOVE -> endMove(content)
            PointerMode.RESIZE -> endResize()
            PointerMode.TRANSFORM -> endTransform()
            PointerMode.VERTEX -> endVertex(e.eventTime)
            PointerMode.POLYGON -> endPolygonTap(content, e.eventTime)
            PointerMode.SHAPE -> endShape()
            PointerMode.TAPE -> endTape()
            PointerMode.ROOM -> endInsertSpace()
            PointerMode.ROOM_BUTTON -> endRoomButton(Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble()))
            PointerMode.CONNECT -> endConnector()
            PointerMode.JOINT -> endJoint(e.eventTime)
            PointerMode.SLIDE -> endSlide()
            PointerMode.FLOW_TEXT -> {
                mode = PointerMode.IDLE
                flowText?.release(content, Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble()), e.eventTime)
            }
            PointerMode.TEXT_DRAG -> endTextDrag(content)
            PointerMode.PDF_TEXT -> {
                mode = PointerMode.IDLE
                // A markup tool tap marks nothing; on a markup it opens that markup's menu.
                val pressAt = markupPressAt
                markupPressAt = null
                pdfText?.release()
                val up = Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble())
                if (pressAt != null && up.distanceTo(pressAt) <= TAP_SLOP) {
                    onTap?.invoke(pressAt)
                    onMarkupTap?.invoke(pressAt, false)
                }
            }
            PointerMode.IDLE -> {
                lockedPressAt?.let { at ->
                    lockedPressAt = null
                    val up = Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble())
                    if (up.distanceTo(at) <= TAP_SLOP) {
                        onTap?.invoke(up)
                        pdfText?.clear()
                    }
                }
                dismissPressAt?.let { at ->
                    dismissPressAt = null
                    if (tapCandidate) state.pageIndexAtContent(at)?.let { shapeTap(it, state.toPageSpace(it, at)) }
                }
            }
            PointerMode.RULER_MOVE -> { mode = PointerMode.IDLE; requestRender() }
            PointerMode.RULER_TRANSFORM -> { mode = PointerMode.IDLE; requestRender() }
            PointerMode.RULER_ROTATE -> { mode = PointerMode.IDLE; requestRender() }
            else -> Unit
        }
    }

    private fun tryBookmarkCorner(viewport: Pt): Boolean {
        val toggle = onBookmarkCorner ?: return false
        val dp = state.devicePxPerDp
        for (i in state.drawablePageRange()) {
            val page = pageOnScreen(i) ?: continue
            if (BookmarkCorner.zone(page, dp).contains(viewport)) {
                toggle(i)
                requestRender()
                return true
            }
        }
        return false
    }

    private fun pageOnScreen(i: Int): Rect? {
        val pr = state.pageRects.getOrNull(i) ?: return null
        val a = state.contentToViewport(Pt(pr.left, pr.top))
        val b = state.contentToViewport(Pt(pr.right, pr.bottom))
        return Rect.ltrb(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }

    private fun chromeColor(): Rgba {
        val at = when {
            mode == PointerMode.BAND -> bandRect?.center
            mode == PointerMode.LASSO_DRAW -> lassoPoints.firstOrNull()
            selection.isNotEmpty() -> selectionChromeBox()?.center
            else -> screenshotRect?.center
        } ?: state.visibleContentRect().center
        return chromeOver(state.pageIndexAtContent(at)?.let { shownPaper(it) } ?: state.palette.desk)
    }

    private fun chromeOver(paper: Rgba): Rgba =
        if (paper.luminance() > 0.5) Rgba(0, 0, 0, 255) else Rgba(255, 255, 255, 255)

    private fun shownPaper(i: Int): Rgba {
        val page = state.document.pages.getOrNull(i) ?: return state.palette.paper
        if (page.pdfPage == null) return state.paperColor(page)
        val white = Rgba(255, 255, 255)
        val m = pdfFilter?.invoke()?.pageMatrix ?: return white
        return PdfColorFilter.apply(m, white)
    }

    private fun drawBookmarkRibbons(r: Renderer) {
        val marks = state.document.bookmarks
        if (marks.isEmpty()) return
        val dp = state.devicePxPerDp
        for (i in state.drawablePageRange()) {
            if (marks.none { it.page == i }) continue
            val ribbon = BookmarkCorner.ribbon(pageOnScreen(i) ?: continue, dp)
            r.fillPolygon(ribbon, chromeOver(shownPaper(i)))
        }
    }

    private fun tryLinkTap(content: Pt): Boolean {
        state.pageIndexAtContent(content)?.let { i ->
            // A tape lies over whatever else the tap could reach, so it takes the tap first.
            if (peelTapeAt(i, state.toPageSpace(i, content))) return true
            if (onAudioTap?.invoke(i, state.toPageSpace(i, content)) == true) return true
        }
        if (onMarkupTap?.invoke(state.contentToViewport(content), true) == true) return true
        val cb = onLinkTap ?: return false
        val pageIndex = state.pageIndexAtContent(content) ?: return false
        return cb(pageIndex, state.toPageSpace(pageIndex, content))
    }

    private fun beginDraw(content: Pt, pressure: Double, drawTool: Tool, timeMs: Long, downViewport: Pt) {
        val pageIndex = strokeCapture.writablePageAt(content) ?: return
        // Reaching here with a live selection means the press landed off it (on it the stylus would
        // have grabbed it): dismiss it. A bare tap that only dismissed is dropped in endDraw.
        strokeDismissedSelection = hasSelection
        if (hasSelection) clearSelection()
        // Capture content-px → dp scale now, so the speed pen judges gesture speed in
        // zoom- and density-independent dp regardless of how the stroke is later viewed.
        val speedScale = state.zoom / state.devicePxPerDp
        val config = configFor(drawTool)
        // A pen with a colour override always draws in its own colour; otherwise it follows the
        // toolbar's active ink colour.
        val ink = config.copy(rgba = config.colorOverride ?: inkColor)
        // Pen back down: re-solidify the held batch, so a long stroke can't outlive the previous fade.
        if (wandMode && drawTool.isStroke) {
            stopFade()
            fadeAlpha = 1.0
            scheduleFade()
        }
        // Ruler magnet: reset per-stroke engagement, then snap the first sample if it lands in the zone.
        snapEngaged = false
        snapRunStartEdge = null
        snapCurrentEdge = null
        snapPenViewport = null
        val down = state.viewportToContent(magnetize(downViewport))
        val stroke = strokeCapture.beginOnPage(pageIndex, down, pressure, drawTool, ink, timeMs, speedScale)
        mode = PointerMode.DRAW
        // Hold-to-shape: ink pens and the highlighter, never on the ruler or under the wand (its ink is ephemeral).
        dwellEligible = detectShapes && drawTool.isStroke && !stroke.straight &&
            !snapEngaged && !wandMode
        if (dwellEligible) {
            dwellAnchor = downViewport
            armDwell()
        }
        frontInk?.wet(stroke, pageIndex)
        requestRender()
    }

    private fun extendDraw(e: MotionEvent) {
        val idx = e.findPointerIndex(drawingPointerId)
        if (idx < 0) return
        for (h in 0 until e.historySize) {
            addStrokePoint(
                e.getHistoricalX(idx, h).toDouble(),
                e.getHistoricalY(idx, h).toDouble(),
                if (drawingIsStylus) e.getHistoricalPressure(idx, h).toDouble() else 1.0,
                e.getHistoricalEventTime(h),
                force = false,
            )
        }
        addStrokePoint(
            e.getX(idx).toDouble(), e.getY(idx).toDouble(),
            if (drawingIsStylus) e.getPressure(idx).toDouble() else 1.0, e.eventTime, force = false,
        )
        frontInk?.wet(liveStroke, strokePageIndex)
        requestRender()
    }

    private fun addStrokePoint(vx: Double, vy: Double, pressure: Double, timeMs: Long, force: Boolean) {
        val pi = strokePageIndex ?: return
        if (state.pageRects.getOrNull(pi) == null) return
        val vp = magnetize(Pt(vx, vy))
        // Once the ruler grabs the stroke it is a line, so hold-to-shape stays off until pen-up.
        if (dwellEligible && snapEngaged) {
            cancelDwell()
            dwellEligible = false
        }
        val handover = strokeCapture.move(state.viewportToContent(vp), pressure, timeMs, force, ruler.visible)
        if (handover != null) {
            cancelDwell()
            dwellEligible = false
            retireCrossedSegment(handover.retired, handover.fromPage)
            requestRender()
            return
        }
        // Real movement restarts the hold-to-snap clock; staying within the slop lets it mature,
        // so the snap fires only once the pen has actually come to rest. (Sub-slop jitter is ignored
        // even when a sample is decimated out above, so a trembling-but-still pen still triggers.)
        if (dwellEligible && Pt(vx, vy).distanceTo(dwellAnchor) > SHAPE_DWELL_SLOP) {
            dwellAnchor = Pt(vx, vy)
            armDwell()
        }
    }

    private fun retireCrossedSegment(stroke: Stroke, pageIndex: Int) {
        val fading = wandMode && stroke.tool.isStroke
        crossedPieces.add(Triple(stroke, pageIndex, fading))
        if (fading) {
            fadingStrokes.add(FadingStroke(stroke, pageIndex))
            frontInk?.holdFading(stroke)
            return
        }
        crossedSegments.add(fileStroke(stroke, pageIndex))
    }

    private fun stitchCrossedSpeedWidths(last: Stroke) {
        if (crossedPieces.isEmpty() || last.config.speedStrength <= 0.0) return
        val before = crossedPieces.map { it.first.paintBounds() }
        Stroke.stitchSpeedWidths(crossedPieces.map { it.first } + last)
        for ((i, piece) in crossedPieces.withIndex()) {
            val (stroke, pageIndex, fading) = piece
            if (fading || frontInk?.holding(stroke) == true) continue
            val page = state.document.pages.getOrNull(pageIndex) ?: continue
            repairRegion(page, before[i].union(stroke.paintBounds()))
        }
    }

    private fun pushStrokeEdit(last: Command?) {
        val all = if (last == null) crossedSegments.toList() else crossedSegments + last
        crossedSegments.clear()
        crossedPieces.clear()
        if (all.isEmpty()) return
        history.push(if (all.size == 1) all[0] else CompositeCommand(all))
        onContentChanged()
    }

    private fun fileStroke(stroke: Stroke, pageIndex: Int): Command {
        simplifyForCommit(stroke)
        val page = state.document.pages[pageIndex]
        page.items.add(stroke)
        // The front buffer is still showing this stroke, and drawing it here as well would put two
        // antialiased edges over each other. It goes into the cache once the pad has let go.
        if (frontInk?.hold(stroke, page) != true) state.appendToCache(page, stroke)
        state.document.dirty = true
        return AddItem(page, stroke)
    }

    private fun endDraw(e: MotionEvent) {
        // Drop the dwell timer before the final sample so the lift can't re-arm or fire a snap.
        cancelDwell()
        dwellEligible = false
        val idx = e.findPointerIndex(drawingPointerId).coerceAtLeast(0)
        addStrokePoint(
            e.getX(idx).toDouble(), e.getY(idx).toDouble(),
            if (drawingIsStylus) e.getPressure(idx).toDouble() else 1.0, e.eventTime, force = true,
        )
        // A mid-stroke snap already committed a shape and cleared liveStroke, so this block is
        // skipped and the freehand stroke is intentionally not also committed.
        val last = strokeCapture.finish().lastOrNull()
        if (last != null && !last.stroke.isEmpty) {
            val (stroke, pi) = last
            stitchCrossedSpeedWidths(stroke)
            when {
                // A bare tap whose only job was to dismiss the selection: drop the dot it would leave.
                strokeDismissedSelection && tapCandidate -> Unit
                // A bare tap on tape peels it back or covers it again, and leaves no dot.
                tapCandidate && e.eventTime - tapDownTime < LONG_PRESS_MS && peelTapeAt(pi, Pt(stroke.xAt(0), stroke.yAt(0))) -> Unit
                wandMode && stroke.tool.isStroke -> {
                    // Disappearing ink: held ephemerally, never committed to the model/undo/cache/save.
                    // A stroke drawn mid-fade cancels the fade and re-solidifies the whole held batch.
                    fadingStrokes.add(FadingStroke(stroke, pi))
                    frontInk?.holdFading(stroke)
                    stopFade()
                    fadeAlpha = 1.0
                    scheduleFade()
                }
                scribbleErase(stroke, pi) -> Unit
                else -> pushStrokeEdit(fileStroke(stroke, pi))
            }
        }
        // Nothing was committed here (a dismissing tap, or ephemeral ink), but a crossing may
        // still have filed segments that need their undo step.
        pushStrokeEdit(null)
        strokeDismissedSelection = false
        frontInk?.abandon()
        snapEngaged = false
        snapRunStartEdge = null
        snapCurrentEdge = null
        snapPenViewport = null
        mode = PointerMode.IDLE
        // A mid-stroke snap left a shape selected; now that the gesture is idle, surface its menu.
        if (snappedSelectionPendingMenu) {
            snappedSelectionPendingMenu = false
            refreshSelectionMenu()
        }
        requestRender()
    }

    private fun simplifyForCommit(stroke: Stroke) {
        stroke.freezeSpeedWidths()
        if (StrokeSimplify.enabled && !stroke.straight) {
            val eps = (SIMPLIFY_EPS / state.zoom).coerceAtMost(SIMPLIFY_EPS)
            val slim = StrokeSimplify.simplify(
                stroke.samples, stroke.geometry().halfWidths, eps,
                stroke.smoothScale, stroke.config.directionStrength,
            )
            if (slim.size != stroke.sampleCount) {
                stroke.setSamples(slim) // allocates exactly, so no trim needed
                stroke.invalidate()
                return
            }
        }
        // Nothing was dropped, so the stroke still carries the slack capture doubling left behind.
        stroke.trimToSize()
    }

    private fun armDwell() {
        cancelDwell()
        val r = Runnable { onDwellElapsed() }
        dwellRunnable = r
        handler.postDelayed(r, SHAPE_DWELL_MS)
    }

    private fun cancelDwell() {
        dwellRunnable?.let { handler.removeCallbacks(it) }
        dwellRunnable = null
    }

    private fun onDwellElapsed() {
        dwellRunnable = null
        if (!dwellEligible) return
        val stroke = liveStroke ?: return
        val pi = strokePageIndex ?: return
        // A steadied stroke is judged as lifting it now would leave it, out to the nib.
        val path = stroke.tip?.let { stroke.samples + it } ?: stroke.samples
        if (path.size < SHAPE_MIN_SAMPLES) return // not enough yet; the next move re-arms
        val rec = ShapeRecognizer.recognize(path) ?: return // not a shape; the next move re-arms
        commitRecognizedShape(stroke, pi, rec)
    }

    private fun commitRecognizedShape(stroke: Stroke, pageIndex: Int, rec: RecognizedShape) {
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        if (stroke.tool == Tool.HIGHLIGHTER) return commitSnapped(stroke, pageIndex, HighlighterShape.trace(stroke, rec) ?: return)
        val strokeWidth = snappedShapeWidth(stroke)
        val color = stroke.config.rgba // the as-drawn ink colour (not renderColor's alpha-scaled one)
        val dashed = stroke.tool == Tool.DASHED // a dashed pen snaps to a dashed shape
        // A neon pen snaps to a neon shape.
        val shape = rec.toShape(
            color, strokeWidth, shapeConfig.fillFor(rec.kind, color), stroke.config.neon, stroke.config.neonStrength,
            dashed, stroke.config.dashLength, stroke.config.dashGap,
        )
        commitSnapped(stroke, pageIndex, shape)
    }

    private fun commitSnapped(stroke: Stroke, pageIndex: Int, item: CanvasItem) {
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        page.items.add(item)
        state.appendToCache(page, item)
        history.push(AddItem(page, item))
        state.document.dirty = true
        // The stroke was never added to the page, so clearing liveStroke makes the live ink preview
        // vanish the instant it snaps; the eventual pen-up in endDraw then commits nothing.
        abandonStroke()
        dwellEligible = false
        cancelDwell()
        // Auto-select the new shape so it can be resized right away. The menu only shows once the
        // gesture settles, so flag it for the pen lift (endDraw) rather than mid-stroke here.
        setSelection(listOf(Selected(pageIndex, item)))
        snappedSelectionPendingMenu = true
        onContentChanged()
        onHaptic()
        requestRender()
    }

    private fun scribbleErase(stroke: Stroke, pageIndex: Int): Boolean {
        val eraser = configFor(Tool.ERASER)
        if (!eraser.scribbleErase || !stroke.tool.isStroke || stroke.tool == Tool.HIGHLIGHTER) return false
        if (crossedSegments.isNotEmpty()) return false // it ran across a page edge
        val page = state.document.pages.getOrNull(pageIndex) ?: return false
        val dpPerUnit = state.zoom / state.devicePxPerDp
        val path = List(stroke.sampleCount) { Pt(stroke.xAt(it), stroke.yAt(it)) }
        val passes = Scribble.passes(path, dpPerUnit) ?: return false
        val radius = stroke.config.baseWidth / 2.0 + Scribble.TOUCH_DP / dpPerUnit
        val reach = Rect.bounding(path).outset(radius)
        val candidates = ArrayList<Any>()
        page.items.filterTo(candidates) { page.layers.editable(it) && EraseRule.erasable(it) && it.paintBounds().intersects(reach) }
        if (eraser.eraseMarkups) candidates.addAll(page.markups)
        val ptPerPx = 72.0 / state.document.dpi
        // A scribble is ink, so it takes only lines, never a fill.
        val taken = Scribble.taken(passes, radius, candidates) { c, x, y, r ->
            when (c) {
                is CanvasItem -> EraseRule.touchesLine(c, x, y, r)
                is TextMarkup -> page.sourcePoint(Pt(x, y))?.let { at -> MarkupPainter.touches(c, at.x * ptPerPx, at.y * ptPerPx, r * ptPerPx) } == true
                else -> false
            }
        }
        if (taken.isEmpty()) return false
        simplifyForCommit(stroke)
        val items = taken.filterIsInstance<CanvasItem>().sortedBy { item -> page.items.indexOfFirst { it === item } }
        var dirty: Rect? = null
        for (item in items) {
            page.items.remove(item)
            val b = item.paintBounds()
            dirty = dirty?.union(b) ?: b
        }
        dirty?.let { if (!state.repairRegion(page, it.outset(REPAIR_PAD))) state.invalidatePage(page) }
        // The scribble rides with the erase, so undoing it comes back on top of the ink, as drawn.
        val cmds = ArrayList<Command>()
        cmds += EraseItems(items.map { page to it } + (page to stroke))
        val marks = taken.filterIsInstance<TextMarkup>()
        for (m in marks) cmds += RemoveMarkup(page, m).also { it.redo() }
        if (marks.isNotEmpty()) state.rebakeBackground(page, emptyList())
        history.push(AddItem(page, stroke))
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        state.document.dirty = true
        onContentChanged()
        onHaptic()
        return true
    }

    // SCALE off: hold the eraser at a constant on-screen size by shrinking its content-space
    // radius as you zoom in (both the hit-test and the cursor circle derive from this).
    private fun eraserRadius(): Double {
        val cfg = configFor(Tool.ERASER)
        return if (cfg.scale) cfg.baseWidth else cfg.baseWidth / state.zoom
    }

    private fun areaErase(): Boolean = configFor(Tool.ERASER).eraseMode == EraseMode.AREA

    private fun beginErase(vx: Double, vy: Double) {
        frontInk?.finishHeldInk()
        eraseRemovals.clear()
        eraseSnapshots.clear()
        eraseMarkups.clear()
        eraseUnfilled.clear()
        mode = PointerMode.ERASE
        eraseAt(vx, vy)
    }

    private fun eraseAt(vx: Double, vy: Double) {
        eraserCursor = Pt(vx, vy)
        val content = state.viewportToContent(Pt(vx, vy))
        val radius = eraserRadius()
        val eraserBox = Rect(content.x - radius, content.y - radius, radius * 2, radius * 2)
        val area = areaErase()
        var changed = false
        val drawable = state.drawablePageRange()
        for (pi in state.document.pages.indices) {
            if (pi !in drawable) continue // a hidden paginated neighbour can't be erased
            val pr = state.pageRects.getOrNull(pi) ?: continue
            if (!pr.intersects(eraserBox)) continue // skip pages the eraser isn't over
            val page = state.document.pages[pi]
            val local = state.toPageSpace(pi, content)
            val cx = local.x
            val cy = local.y
            val dirty = if (area) eraseAreaFromPage(page, cx, cy, radius)
            else eraseStrokesFromPage(page, cx, cy, radius)
            if (dirty != null) {
                // Repaint only the erased area in place; fall back to a full
                // rebuild only when the page has no live cache yet.
                val rect = dirty.outset(REPAIR_PAD)
                if (!state.repairRegion(page, rect)) state.invalidatePage(page)
                changed = true
            }
            if (eraseMarkupsFromPage(page, cx, cy, radius)) changed = true
        }
        if (changed) onContentChanged()
        requestRender()
    }

    private fun eraseMarkupsFromPage(page: Page, cx: Double, cy: Double, radius: Double): Boolean {
        if (page.markups.isEmpty() || !configFor(Tool.ERASER).eraseMarkups) return false
        val ptPerPx = 72.0 / state.document.dpi
        // Markups lie on the page as it was before room was inserted; the eraser in room touches none.
        val at = page.sourcePoint(Pt(cx, cy)) ?: return false
        val hit = page.markups.filter { MarkupPainter.touches(it, at.x * ptPerPx, at.y * ptPerPx, radius * ptPerPx) }
        if (hit.isEmpty()) return false
        for (m in hit) eraseMarkups += RemoveMarkup(page, m).also { it.redo() }
        state.rebakeBackground(page, emptyList())
        return true
    }

    private fun eraseStrokesFromPage(page: Page, cx: Double, cy: Double, radius: Double): Rect? {
        var dirty = unfillOnPage(page, cx, cy, radius)
        val toRemove = page.items.filter { page.layers.editable(it) && EraseRule.takes(it, cx, cy, radius) }
        if (toRemove.isEmpty()) return dirty
        for (item in toRemove) {
            page.items.remove(item)
            eraseRemovals.add(page to item)
            val b = item.paintBounds()
            dirty = dirty?.union(b) ?: b
        }
        return dirty
    }

    private fun eraseAreaFromPage(page: Page, cx: Double, cy: Double, radius: Double): Rect? {
        var dirty = unfillOnPage(page, cx, cy, radius)
        var i = 0
        while (i < page.items.size) {
            val item = page.items[i]
            val frags: List<CanvasItem>? = if (!page.layers.editable(item) || !EraseRule.erasable(item)) {
                null
            } else if (EraseRule.whole(item)) {
                // A fill or a tape is never cut: whatever the eraser touches of it, it takes whole.
                if (EraseRule.takes(item, cx, cy, radius)) emptyList() else null
            } else {
                when (item) {
                    is Stroke -> item.erasedBy(cx, cy, radius)
                    // A cut shape's label stays behind as a text box.
                    is ShapeItem -> item.erasedBy(cx, cy, radius)?.let { it + listOfNotNull(item.labelAsTextBox()) }
                    // So does a cut connector's; its glue goes with it.
                    is ConnectorItem -> item.erasedBy(cx, cy, radius)?.let { it + listOfNotNull(item.labelAsTextBox()) }
                    else -> null
                }
            }
            if (frags == null) {
                i++
                continue
            }
            // Snapshot the page's items on first contact this gesture, before mutating it.
            if (!eraseSnapshots.containsKey(page)) eraseSnapshots[page] = page.items.toList()
            for (f in frags) {
                f.sync = item.sync // pieces were written when the whole was
                f.group = item.group
                f.layerId = item.layerId
            }
            val b = frags.fold(item.paintBounds()) { acc, f -> acc.union(f.paintBounds()) }
            dirty = dirty?.union(b) ?: b
            page.items.removeAt(i)
            page.items.addAll(i, frags)
            i += frags.size // step past the freshly-inserted fragments
        }
        return dirty
    }

    private fun unfillOnPage(page: Page, cx: Double, cy: Double, radius: Double): Rect? {
        var dirty: Rect? = null
        for (item in page.editableItems) {
            if (!page.layers.editable(item) || !EraseRule.takesFill(item, cx, cy, radius)) continue
            val shape = item as ShapeItem
            eraseUnfilled += RefillShapes.Entry(shape, shape.fillRgba, null)
            shape.fillRgba = null
            val b = shape.paintBounds()
            dirty = dirty?.union(b) ?: b
        }
        return dirty
    }

    private fun endErase() {
        val cmds = ArrayList<Command>()
        // A fill came off before any cut or removal of its shape, so it goes back after them.
        if (eraseUnfilled.isNotEmpty()) cmds += RefillShapes(eraseUnfilled.toList())
        if (areaErase()) {
            // One drag may split/trim many strokes across pages; commit each touched page's
            // net before/after as one undo step.
            eraseSnapshots.mapNotNullTo(cmds) { (page, before) ->
                val after = page.items.toList()
                if (after != before) ReplacePageItems(page, before, after) else null
            }
        } else if (eraseRemovals.isNotEmpty()) {
            cmds += EraseItems(eraseRemovals.toList())
        }
        cmds += eraseMarkups
        if (cmds.isNotEmpty()) {
            history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
            state.document.dirty = true
            onContentChanged()
        }
        eraseRemovals.clear()
        eraseSnapshots.clear()
        eraseMarkups.clear()
        eraseUnfilled.clear()
        eraserCursor = null
        mode = PointerMode.IDLE
        requestRender()
    }

    private fun maybeSwitchBackAfterErase() {
        if (tool != Tool.ERASER || !configFor(Tool.ERASER).switchBackAfterErase) return
        val back = toolBeforeEraser ?: return
        if (back.isStroke) setTool(back)
    }

    private fun maybeSwitchBackAfterSelect() {
        if (longPressPrevTool != null) return
        if (tool != Tool.SELECT || !configFor(Tool.SELECT).switchBackAfterSelect) return
        val back = toolBeforeSelect ?: return
        if (back.isStroke) setTool(back)
    }

    private fun singleEndpointShape(): Selected? {
        val sel = selection.singleOrNull() ?: return null
        val item = sel.item
        return if ((item is ShapeItem && item.shape.isEndpointShape) || (item is TapeItem && item.mode == TapeMode.STRAIGHT)) sel else null
    }

    private fun loneTapeBox(): TapeItem? = (selection.singleOrNull()?.item as? TapeItem)?.takeIf { it.mode == TapeMode.RECTANGLE }

    private fun selectionResizeHandles(): List<ResizeHandle> {
        val endpoint = singleEndpointShape()
        if (endpoint != null) return endpointHandles(endpoint)
        val all = selectionChromeBox()?.let { ResizeMath.obbHandles(it) } ?: return emptyList()
        // A pill scales by its corners and lengthens by its sides; nothing stretches it upright.
        // Nor does a text box have a height to drag: its text decides that.
        if (selection.all { it.item is AudioItem } || selection.all { it.item is TextItem }) {
            return all.filter { it.id != HandleId.T && it.id != HandleId.B }
        }
        val square = (selection.singleOrNull()?.item as? ShapeItem)?.shape?.keepsAspect == true
        return if (square || loneTapeBox() != null) all.filter { it.id in CORNER_HANDLES } else all
    }

    private fun loneTextBox(): TextItem? = selection.singleOrNull()?.item as? TextItem

    private fun boxFrame(b: Rect): List<Pt> {
        val radius = (BOX_FRAME_CORNER_DP * state.devicePxPerDp / state.zoom).coerceAtMost(minOf(b.w, b.h) / 2.0)
        return if (radius <= 0.0) listOf(Pt(b.left, b.top), Pt(b.right, b.top), Pt(b.right, b.bottom), Pt(b.left, b.bottom)) else TextItem.roundedRect(b, radius)
    }

    private fun boxFramePen(): Pen = Pen(chrome.withAlpha(BOX_FRAME_ALPHA), 1.0, cosmetic = true)

    private fun loneConnector(): Selected? = selection.singleOrNull()?.takeIf { it.item is ConnectorItem }

    private fun grabsConnector(sel: Selected, content: Pt): Boolean {
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return false
        val c = sel.item as ConnectorItem
        val local = state.toPageSpace(sel.pageIndex, content)
        return ConnectorEdit.grab(c, local, dotReach()) != null || c.touches(local, OUTLINE_GRAB / state.zoom)
    }

    private fun framedShape(): Selected? =
        selection.singleOrNull()?.takeIf { (it.item as? ShapeItem)?.frameObb() != null }

    private fun pointShape(): Selected? = selection.singleOrNull()?.takeIf { it.item is ShapeItem }

    private fun selectionChromeMargin(): Double {
        val shape = framedShape()?.item as? ShapeItem ?: return 0.0
        return shape.framePad + com.xnotes.core.infinite.OverlayTessellator.FRAME_MARGIN_PX / state.zoom
    }

    private fun selectionChromeBox(): Obb? = if (loneConnector() != null) null else selObb?.grow(selectionChromeMargin())

    private fun endpointHandles(sel: Selected): List<ResizeHandle> {
        val (start, end) = when (val item = sel.item) {
            is ShapeItem -> item.start to item.end
            is TapeItem -> item.shape.points[0] to item.shape.points[1]
            else -> return emptyList()
        }
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return emptyList()
        return listOf(
            ResizeHandle(HandleId.START, state.fromPageSpace(sel.pageIndex, start)),
            ResizeHandle(HandleId.END, state.fromPageSpace(sel.pageIndex, end)),
        )
    }

    private fun selectionIsRotatable(): Boolean =
        selection.isNotEmpty() && selection.all { it.item is Stroke || it.item is ShapeItem || it.item is ConnectorItem || it.item is ImageItem || it.item is TapeItem }

    private fun selectionRotatePoint(): Pt? {
        if (!selectionIsRotatable() || singleEndpointShape() != null) return null
        val obb = selectionChromeBox() ?: return null
        return ResizeMath.obbRotateGrip(obb, ROTATE_ARM / state.zoom)
    }

    private fun fingerHitsSelection(content: Pt): Boolean {
        if (selection.isEmpty()) return false
        loneConnector()?.let { return grabsConnector(it, content) }
        val tol = HANDLE_HIT / state.zoom
        selectionRotatePoint()?.let { if (it.distanceTo(content) <= tol) return true }
        if (ResizeMath.hitHandle(selectionResizeHandles(), content, tol) != null) return true
        // A dot can sit outside the box: a knob out on a callout's tail, a thin line's middle.
        pointShape()?.let { sel ->
            if (state.pageRects.getOrNull(sel.pageIndex) != null) {
                if ((sel.item as ShapeItem).dotNear(state.toPageSpace(sel.pageIndex, content), dotReach())) return true
            }
        }
        return selectionChromeBox()?.contains(content) == true
    }

    private fun drawingGrabsSelection(content: Pt): Boolean {
        loneConnector()?.let { return grabsConnector(it, content) }
        val lone = pointShape() ?: return fingerHitsSelection(content)
        if (state.pageRects.getOrNull(lone.pageIndex) == null) return false
        val tol = HANDLE_HIT / state.zoom
        selectionRotatePoint()?.let { if (it.distanceTo(content) <= tol) return true }
        if (ResizeMath.hitHandle(selectionResizeHandles(), content, tol) != null) return true
        val local = state.toPageSpace(lone.pageIndex, content)
        val shape = lone.item as ShapeItem
        return shape.dotNear(local, dotReach()) || shape.touches(local, OUTLINE_GRAB / state.zoom)
    }

    private fun tryGrabSelectionHandle(content: Pt): Boolean {
        if (selection.isEmpty()) return false
        loneConnector()?.let { sel ->
            if (state.pageRects.getOrNull(sel.pageIndex) == null) return false
            val edit = ConnectorEdit.grab(sel.item as ConnectorItem, state.toPageSpace(sel.pageIndex, content), dotReach()) ?: return false
            beginJoint(sel, edit, content)
            return true
        }
        if (tryGrabDot(content)) return true
        val tol = HANDLE_HIT / state.zoom
        selectionRotatePoint()?.let {
            if (it.distanceTo(content) <= tol) {
                beginTransform(null, content)
                return true
            }
        }
        val endpoint = singleEndpointShape()
        if (endpoint != null) {
            val id = ResizeMath.hitHandle(endpointHandles(endpoint), content, tol) ?: return false
            beginResize(endpoint, id)
            return true
        }
        val id = ResizeMath.hitHandle(selectionResizeHandles(), content, tol) ?: return false
        beginTransform(id, content)
        return true
    }

    private fun beginSelect(content: Pt) {
        if (tryGrabSelectionHandle(content)) return
        if (trySlideLabel(content)) return
        // Inside the settled selection the press moves it, whatever it landed on. Hit-testing
        // first would re-pick the stroke under the finger, and you meant to drag what is
        // selected, not to select what happens to sit inside it.
        if (selectionChromeBox()?.contains(content) == true) {
            beginMove(content)
            return
        }
        val pageIndex = state.pageIndexAtContent(content)
        if (pageIndex != null) {
            val local = state.toPageSpace(pageIndex, content)
            val hit = SelectionMath.pick(state.document.pages[pageIndex].editableItems, local, pickReach()) { !it.locked }
            if (hit != null) {
                if (selection.none { it.item === hit }) setSelection(listOf(Selected(pageIndex, hit)))
                beginMove(content)
                return
            }
        }
        clearSelection()
        mode = PointerMode.BAND
        moveOrigin = content
        bandRect = Rect.fromPoints(content, content)
    }

    private fun extendBand(content: Pt) {
        bandRect = Rect.fromPoints(moveOrigin, content)
        requestRender()
    }

    private fun endBand() {
        bandRect?.let { band ->
            val drawable = state.drawablePageRange()
            setSelection(
                SelectionMath.bandMembers(state.document.pages, state.pageRects, band) { i, p ->
                    state.toPageSpace(i, p)
                }.filter { it.pageIndex in drawable }, // hidden paginated neighbours don't select
            )
        }
        bandRect = null
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
    }

    private fun beginLasso(content: Pt) {
        // A tap on the settled selection grabs it (a resize/rotate handle, or a move when inside the
        // oriented box) instead of starting a fresh lasso.
        if (tryGrabSelectionHandle(content)) return
        if (trySlideLabel(content)) return
        if (selectionChromeBox()?.contains(content) == true) {
            beginMove(content)
            return
        }
        clearSelection()
        lassoPoints.clear()
        lassoPoints.add(content)
        mode = PointerMode.LASSO_DRAW
    }

    private fun extendLasso(content: Pt) {
        lassoPoints.add(content)
        requestRender()
    }

    private fun endLasso() {
        if (lassoPoints.size >= 3) {
            val drawable = state.drawablePageRange()
            val members = SelectionMath.lassoMembers(state.document.pages, state.pageRects, lassoPoints) { i, p ->
                state.toPageSpace(i, p)
            }.filter { it.pageIndex in drawable } // hidden paginated neighbours don't select
            if (members.isEmpty()) {
                clearSelection()
            } else {
                setSelection(members)
            }
        } else {
            clearSelection()
        }
        lassoPoints.clear()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
    }

    private fun beginScreenshotGesture(content: Pt) {
        val rect = screenshotRect
        if (rect != null) {
            val grab = ResizeMath.hitHandle(ResizeMath.boxHandles(rect), content, HANDLE_HIT / state.zoom)
            if (grab != null) {
                shotStart = rect
                shotGrab = grab
                onScreenshotMenu(null) // hidden while the pen is down, so it never sits under it
                mode = PointerMode.SHOT_RESIZE
                return
            }
            if (rect.contains(content)) {
                shotStart = rect
                shotGrabAt = content
                onScreenshotMenu(null)
                mode = PointerMode.SHOT_MOVE
                return
            }
        }
        beginScreenshot(content)
    }

    private fun fingerHitsCapture(content: Pt): Boolean {
        val rect = screenshotRect ?: return false
        return ResizeMath.hitHandle(ResizeMath.boxHandles(rect), content, HANDLE_HIT / state.zoom) != null || rect.contains(content)
    }

    private fun extendScreenshotResize(content: Pt) {
        val start = shotStart ?: return
        val grab = shotGrab ?: return
        screenshotRect = resizeScreenshot(start, grab, content, SHOT_MIN)
        requestRender()
    }

    private fun extendScreenshotMove(content: Pt) {
        val start = shotStart ?: return
        val d = content - shotGrabAt
        screenshotRect = Rect(start.left + d.x, start.top + d.y, start.w, start.h)
        requestRender()
    }

    private fun endScreenshotAdjust() {
        mode = PointerMode.IDLE
        shotGrab = null
        shotStart = null
        refreshScreenshotMenu()
        requestRender()
    }

    private fun abandonScreenshotAdjust() {
        val start = shotStart ?: return
        screenshotRect = start
        shotGrab = null
        shotStart = null
        onScreenshotMenu(screenshotRectViewport(start))
        requestRender()
    }

    private fun beginScreenshot(content: Pt) {
        clearScreenshot() // drop any previous frozen capture + its menu
        mode = PointerMode.SHOT
        screenshotOrigin = content
        screenshotDocument=state.document
        screenshotRect = Rect.fromPoints(content, content)
    }

    private fun extendScreenshot(content: Pt) {
        screenshotRect = Rect.fromPoints(screenshotOrigin, content)
        requestRender()
    }

    private fun endScreenshot() {
        mode = PointerMode.IDLE
        val rect = screenshotRect
        // A tap or a sliver isn't a capture: drop it. Otherwise freeze the rect and show its menu.
        if (rect == null || rect.w < SHOT_MIN || rect.h < SHOT_MIN || screenshotDocument!==state.document) clearScreenshot()
        else {refreshScreenshotMenu()}
        requestRender()
    }

    fun clearScreenshot() {
        screenshotDocument=null
        shotStart=null;shotGrab=null
        if (screenshotRect == null) return
        screenshotRect = null
        onScreenshotMenu(null)
        requestRender()
    }

    fun switchBackAfterScreenshot() {
        if (tool != Tool.SCREENSHOT) return
        val back = toolBeforeScreenshot ?: return
        if (back != Tool.SCREENSHOT) setTool(back)
    }

    private fun refreshScreenshotMenu() {
        val rect = screenshotRect
        onScreenshotMenu(if (rect != null && mode == PointerMode.IDLE) screenshotRectViewport(rect) else null)
    }

    private fun screenshotRectViewport(rect: Rect): Rect {
        val tl = state.contentToViewport(rect.topLeft)
        val br = state.contentToViewport(Pt(rect.right, rect.bottom))
        return Rect.fromPoints(tl, br)
    }

    private fun beginMove(content: Pt) {
        textTapEdits = false
        mode = PointerMode.MOVE
        moveOrigin = content
        moveOffset = Pt.ZERO
        // A lone connector dragged by its line lets go of what it joined; anything else keeps it.
        val lone = loneConnector()
        looseBefore = lone?.item?.snapshotGeometry()
        beginFollow(rigid = true, pin = lone == null)
        onSelectionMenu(null) // hide while dragging
    }

    private fun extendMove(content: Pt) {
        moveOffset = content - moveOrigin
        if (follows.isNotEmpty()) {
            val local = state.vectorToPageSpace(moveOffset)
            val shift = Affine.translateBy(local.x, local.y)
            for ((_, f) in follows) f.follow(shift) { shift }
        }
        requestRender()
    }

    private fun endMove(content: Pt) {
        moveOffset = content - moveOrigin
        val moved = abs(moveOffset.x) > MOVE_EPS || abs(moveOffset.y) > MOVE_EPS
        if (moved) {
            val items = selection.map { it.item }
            // Items hold page-space geometry: rotate the on-screen offset into page space.
            val local = state.vectorToPageSpace(moveOffset)
            for (item in items) item.translate(local.x, local.y)
            val shift = Affine.translateBy(local.x, local.y)
            for ((_, f) in follows) {
                f.follow(shift)
                f.settle()
            }
            selObb = selObb?.translate(moveOffset.x, moveOffset.y)
            // A lone connector let go: recorded whole, so undo glues it back.
            val loose = loneConnector()?.item as? ConnectorItem
            val looseWas = looseBefore
            if (loose != null) loose.letGo()
            val moving = items.filter { it !in followed && !(loose != null && it === loose) }
            val move: Command? = if (moving.isEmpty()) null else MoveItems(moving, local.x, local.y)
            val looseCmd = if (loose != null && looseWas != null) TransformItems(listOf(loose), listOf(looseWas), listOf(loose.snapshotGeometry())) else null
            val joined = followCommand()
            val transfer = reassignSelectionPages()
            val cmds = listOfNotNull(move, looseCmd, joined, transfer)
            history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
            state.document.dirty = true
            // Moved items stay lifted (drawn live in the overlay), so the ink cache — which
            // already excludes them — needs no repair; it is repainted at their final spot
            // when the selection is later cleared.
            onContentChanged()
        }
        // A press that never really moved leaves the connectors as it found them.
        if (!moved) for ((_, f) in follows) f.restore()
        moveOffset = Pt.ZERO
        looseBefore = null
        endFollow()
        mode = PointerMode.IDLE
        val opens = textTapEdits && !moved
        textTapEdits = false
        val lone = selection.singleOrNull()
        val loneText = lone?.item as? TextItem
        if (opens && loneText != null) {
            startEditing(loneText, lone.pageIndex, isNew = false, at = textTapAt)
            return
        }
        refreshSelectionMenu()
        requestRender()
        if (moved) maybeSwitchBackAfterSelect()
    }

    private fun beginResize(sel: Selected, handle: HandleId) {
        resizeItem = sel.item
        resizeHandle = handle
        resizePageIndex = sel.pageIndex
        resizeOldGeom = (sel.item as Resizable).geometry()
        mode = PointerMode.RESIZE
        onSelectionMenu(null) // hide while resizing
    }

    private fun extendResize(content: Pt) {
        val item = resizeItem ?: return
        val handle = resizeHandle ?: return
        if (state.pageRects.getOrNull(resizePageIndex) == null) return
        val local = state.toPageSpace(resizePageIndex, content)
        when (item) {
            is ImageItem -> item.setGeometry(RectHandle(ResizeMath.resizeImage(item.rect, handle, local)))
            is TapeItem -> {
                val s = item.shape
                val (a, b) = ResizeMath.resizeOpenShape(s.points[0], s.points[1], handle, local)
                // The end being dragged snaps level or upright against the one held still, as when laid.
                val ends = if (handle == HandleId.START) listOf(TapeGeometry.snap(b, a), b) else listOf(a, TapeGeometry.snap(a, b))
                item.setGeometry(TapeHandle(s.copy(points = ends)))
            }
            is ShapeItem -> {
                val (s, en) = when {
                    item.shape.isEndpointShape -> ResizeMath.resizeOpenShape(item.start, item.end, handle, local)
                    item.shape.keepsAspect -> ResizeMath.resizeSquareShape(item.start, item.end, handle, local)
                    else -> ResizeMath.resizeClosedShape(item.start, item.end, handle, local)
                }
                item.setGeometry(ShapeHandle(s, en))
            }
        }
        requestRender()
    }

    private fun endResize() {
        val item = resizeItem as? Resizable
        val old = resizeOldGeom
        var changed = false
        if (item != null && old != null) {
            val new = item.geometry()
            if (new != old) {
                changed = true
                history.push(ResizeItem(item, old, new))
                state.document.dirty = true
                // The resized item stays lifted (overlay-drawn); the ink cache it was already
                // lifted out of needs no repair — it is repainted at its new size on deselect.
                onContentChanged()
            }
        }
        resizeItem = null
        resizeHandle = null
        resizeOldGeom = null
        // The endpoint resize (a single line/arrow) reshapes the box; refit it upright.
        selObb = selectionBox()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
        if (changed) maybeSwitchBackAfterSelect()
    }

    private fun tryGrabDot(content: Pt): Boolean {
        val sel = pointShape() ?: return false
        val shape = sel.item as ShapeItem
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return false
        val local = state.toPageSpace(sel.pageIndex, content)
        val reach = com.xnotes.core.infinite.OverlayTessellator.DOT_TOUCH_PX / state.zoom
        // Knobs first: one can sit right on a vertex, and the knob is the finer control.
        val knob = shape.knobDots().withIndex().minByOrNull { it.value.distanceTo(local) }?.takeIf { it.value.distanceTo(local) <= reach }
        if (knob != null) {
            beginFollow(rigid = false, pin = false)
            vertexBefore = shape.snapshotGeometry()
            vertexBase = vertexBefore
            vertexSel = sel
            vertexSpot = null
            knobIndex = knob.index
            vertexDownAt = content
            vertexMoved = false
            vertexWasEdge = false
            mode = PointerMode.VERTEX
            onSelectionMenu(null)
            requestRender()
            return true
        }
        val vertex = shape.vertexDots().minByOrNull { it.at.distanceTo(local) }?.takeIf { it.at.distanceTo(local) <= reach }
        val edge = if (vertex != null) null else {
            shape.edgeDots(com.xnotes.core.infinite.OverlayTessellator.EDGE_DOT_MIN_PX / state.zoom)
                .minByOrNull { it.at.distanceTo(local) }?.takeIf { it.at.distanceTo(local) <= reach }
        }
        val dot = vertex ?: edge ?: return false
        beginFollow(rigid = false, pin = false)
        vertexBefore = shape.snapshotGeometry()
        shape.toFree()
        vertexSpot = if (edge != null) shape.splitEdge(dot.spot) ?: dot.spot else dot.spot
        vertexBase = shape.snapshotGeometry()
        vertexSel = sel
        vertexDownAt = content
        vertexMoved = false
        vertexWasEdge = edge != null
        selObb = selectionBox()
        mode = PointerMode.VERTEX
        onSelectionMenu(null)
        requestRender()
        return true
    }

    private fun extendVertex(content: Pt) {
        val sel = vertexSel ?: return
        val shape = sel.item as? ShapeItem ?: return
        val base = vertexBase ?: return
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return
        // A dot is small: a press that wobbles a pixel or two is still a tap, not an edit.
        if (!vertexMoved && content.distanceTo(vertexDownAt) * state.zoom < LONG_PRESS_SLOP) return
        vertexMoved = true
        shape.restoreGeometry(base)
        val local = state.toPageSpace(sel.pageIndex, content)
        if (knobIndex >= 0) shape.dragKnob(knobIndex, local) else shape.moveVertex(vertexSpot ?: return, local)
        for ((_, f) in follows) f.follow(Affine.IDENTITY)
        selObb = selectionBox()
        requestRender()
    }

    private fun endVertex(eventTime: Long) {
        val sel = vertexSel
        val shape = sel?.item as? ShapeItem
        val before = vertexBefore
        val spot = vertexSpot
        if (shape != null && before != null) {
            if (vertexMoved) {
                commitPointEdit(shape, before)
                lastVertexTap = null
            } else {
                shape.restoreGeometry(before)
                for ((_, f) in follows) f.restore()
                if (knobIndex < 0 && !vertexWasEdge && spot != null && spot == lastVertexTap &&
                    eventTime - lastVertexTapAt <= DOUBLE_TAP_MS
                ) {
                    lastVertexTap = null
                    shape.toFree()
                    if (shape.deleteVertex(spot)) {
                        for ((_, f) in follows) f.follow(Affine.IDENTITY)
                        commitPointEdit(shape, before)
                    } else {
                        shape.restoreGeometry(before)
                    }
                } else {
                    lastVertexTap = if (vertexWasEdge) null else spot
                    lastVertexTapAt = eventTime
                }
            }
        }
        clearVertex()
        endFollow()
        selObb = selectionBox()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
    }

    private fun commitPointEdit(shape: ShapeItem, before: GeometrySnapshot) {
        val cmds = listOfNotNull(TransformItems(listOf(shape), listOf(before), listOf(shape.snapshotGeometry())), followCommand())
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        state.document.dirty = true
        onContentChanged()
    }

    private fun abandonVertex() {
        val shape = vertexSel?.item as? ShapeItem
        vertexBefore?.let { shape?.restoreGeometry(it) }
        for ((_, f) in follows) f.restore()
        clearVertex()
        selObb = selectionBox()
    }

    private fun clearVertex() {
        vertexSel = null
        vertexSpot = null
        vertexBefore = null
        vertexBase = null
        vertexMoved = false
        knobIndex = -1
    }

    private fun dotReach(): Double = com.xnotes.core.infinite.OverlayTessellator.DOT_TOUCH_PX / state.zoom

    private fun pickReach(): Double = SelectionMath.PICK_REACH_DP * state.devicePxPerDp / state.zoom

    private fun drawEditDots(r: Renderer) {
        if (mode == PointerMode.MOVE || mode == PointerMode.TRANSFORM || mode == PointerMode.RESIZE) return
        val sel = pointShape() ?: return
        val shape = sel.item as ShapeItem
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return
        val ot = com.xnotes.core.infinite.OverlayTessellator
        val accent = chrome
        for (d in shape.edgeDots(ot.EDGE_DOT_MIN_PX / state.zoom)) {
            r.fillCircle(state.fromPageSpace(sel.pageIndex, d.at), ot.EDGE_DOT_PX / 2.0 / state.zoom, accent.withAlpha(140))
        }
        for (d in shape.vertexDots()) {
            val c = state.fromPageSpace(sel.pageIndex, d.at)
            r.fillCircle(c, ot.VERTEX_DOT_PX / 2.0 / state.zoom, accent)
            r.fillCircle(c, ot.VERTEX_CORE_PX / 2.0 / state.zoom, ot.coreFor(accent))
        }
        for (k in shape.knobDots()) {
            val diamond = ot.knobDiamond(state.fromPageSpace(sel.pageIndex, k), ot.KNOB_PX / 2.0 / state.zoom)
            r.fillPolygon(diamond, ot.KNOB_FILL)
            r.strokePolygon(diamond, Pen(ot.KNOB_EDGE, ot.KNOB_EDGE_PX, cosmetic = true))
        }
    }

    private fun beginTransform(handle: HandleId?, content: Pt) {
        txItems = selection.toList()
        txSnaps = txItems.map { it.item.snapshotGeometry() }
        beginFollow(rigid = true, pin = true)
        txStartObb = selObb
        txMargin = selectionChromeMargin()
        txHandle = handle
        if (handle == null) {
            val c = selObb?.center ?: content
            txCenter = c
            txGrabAngle = atan2(content.y - c.y, content.x - c.x)
            txStartAngle = selObb?.angle ?: 0.0
        }
        mode = PointerMode.TRANSFORM
        onSelectionMenu(null) // hide while transforming
    }

    private fun extendTransform(content: Pt) {
        val obb0 = txStartObb ?: return
        // Restore every member to its gesture-start geometry, then bake the current transform so the
        // result is a pure function of the pointer (no per-frame compounding, e.g. of a rotation).
        txItems.forEachIndexed { i, sel -> sel.item.restoreGeometry(txSnaps[i]) }
        val world: Affine
        val handle = txHandle
        if (handle != null) {
            val res = if (loneTapeBox() != null && handle in CORNER_HANDLES) {
                ResizeMath.obbResizeFree(obb0, handle, content)
            } else {
                ResizeMath.obbResize(obb0, handle, content, txMargin)
            }
            selObb = res.obb
            world = res.transform
        } else {
            val theta = atan2(content.y - txCenter.y, content.x - txCenter.x) - txGrabAngle
            selObb = obb0.copy(angle = txStartAngle + theta)
            world = Affine.rotateAbout(txCenter, theta)
        }
        // Items hold page-space geometry, so express the content-space transform per page
        // (a translation shift, plus the display rotation when the view is rotated).
        for (sel in txItems) {
            if (state.pageRects.getOrNull(sel.pageIndex) == null) continue
            sel.item.applyTransform(state.affineToPageSpace(sel.pageIndex, world))
        }
        // A pill stops at its smallest by itself, so its box is read back from it; and a text
        // box is as tall as its text sets, whatever the handle asked for.
        if (txItems.isNotEmpty() && (txItems.all { it.item is AudioItem } || txItems.all { it.item is TextItem })) selObb = selectionBox()
        for ((pi, f) in follows) {
            if (state.pageRects.getOrNull(pi) == null) continue
            f.follow(state.affineToPageSpace(pi, world))
        }
        requestRender()
    }

    private fun endTransform() {
        val items = txItems.map { it.item }
        var changed = false
        if (items.isNotEmpty()) {
            val after = items.map { it.snapshotGeometry() }
            if (after == txSnaps) for ((_, f) in follows) f.restore()
            if (after != txSnaps) {
                changed = true
                for ((_, f) in follows) f.settle()
                val tx: Command = TransformItems(items, txSnaps, items.map { it.snapshotGeometry() })
                val joined = followCommand()
                val transfer = reassignSelectionPages()
                val cmds = listOfNotNull(tx, joined, transfer)
                history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
                state.document.dirty = true
                // Members stay lifted (overlay-drawn); the ink cache they were lifted out of needs
                // no repair — it is repainted at their new geometry on deselect.
                onContentChanged()
            }
        }
        txItems = emptyList()
        txSnaps = emptyList()
        txStartObb = null
        txHandle = null
        endFollow()
        // A lone shape knows its own frame, so its box is refound rather than kept as dragged.
        if ((selection.singleOrNull()?.item as? ShapeItem)?.frameObb() != null) selObb = selectionBox()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
        if (changed) maybeSwitchBackAfterSelect()
    }

    private fun dismissFirst(content: Pt) {
        clearSelection()
        mode = PointerMode.IDLE
        // Free polygon taps place corners, so only the other chips pick up a shape on a tap.
        if (!shapeConfig.placesCorners) dismissPressAt = content
    }

    private fun beginShape(content: Pt) {
        val pageIndex = state.pageIndexAtContent(content) ?: return
        // A draft this press finished left its polygon selected; the new shape takes over from it.
        clearSelection()
        val startLocal = state.toPageSpace(pageIndex, content)
        pendingShape = shapeConfig.startShape(startLocal, inkColor, shapeConfig.strokeWidth)
        shapeAnchor = startLocal
        shapePageIndex = pageIndex
        mode = PointerMode.SHAPE
        requestRender()
    }

    private fun extendShape(content: Pt) {
        val shape = pendingShape ?: return
        val pi = shapePageIndex ?: return
        if (state.pageRects.getOrNull(pi) == null) return
        val (start, end) = ResizeMath.drawnFrame(shape, shapeAnchor, state.toPageSpace(pi, content), shapeConfig.perfect, shapeConfig.fromCentre)
        shape.start = start
        shape.end = end
        shapeConfig.followDrag(shape)
        requestRender()
    }

    private fun endShape() {
        val shape = pendingShape
        val pi = shapePageIndex
        pendingShape = null
        shapePageIndex = null
        mode = PointerMode.IDLE
        if (shape != null && pi != null && shape.start.distanceTo(shape.end) > SHAPE_MIN_DRAG) {
            val page = state.document.pages[pi]
            page.items.add(shape)
            state.appendToCache(page, shape)
            history.push(AddItem(page, shape))
            state.document.dirty = true
            onContentChanged()
            // A new shape stays selected, so it can be resized, turned or reshaped straight away.
            setSelection(listOf(Selected(pi, shape)))
            refreshSelectionMenu()
        } else if (shape != null && pi != null) {
            shapeTap(pi, shapeAnchor)
        }
        requestRender()
    }

    private fun shapeTap(pi: Int, local: Pt) {
        if (tapeOnTopAt(pi, local)) peelTapeAt(pi, local) else selectShapeAt(pi, local)
    }

    private fun beginTape(content: Pt) {
        val pageIndex = state.pageIndexAtContent(content) ?: return
        clearSelection()
        val local = state.toPageSpace(pageIndex, content)
        tapePageIndex = pageIndex
        tapeStart = local
        tapePath.clear()
        tapePath.add(local)
        tapeReach = 0.0
        pendingTape = null
        mode = PointerMode.TAPE
    }

    private fun extendTape(content: Pt) {
        val pi = tapePageIndex ?: return
        val start = tapeStart ?: return
        if (state.pageRects.getOrNull(pi) == null) return
        val at = state.toPageSpace(pi, content)
        tapeReach = maxOf(tapeReach, start.distanceTo(at))
        val cfg = configFor(Tool.TAPE)
        val width = if (cfg.scale) cfg.baseWidth else cfg.baseWidth / state.zoom
        if (cfg.tapeMode == TapeMode.FREEHAND && at.distanceTo(tapePath.last()) * state.zoom >= TAPE_STEP) tapePath.add(at)
        val shape = TapeGeometry.laid(cfg.tapeMode, start, at, tapePath.toList(), width)
        val tape = pendingTape ?: TapeItem(shape, cfg.colorOverride ?: inkColor, cfg.tapePattern).also { pendingTape = it }
        tape.shape = shape
        requestRender()
    }

    private fun endTape() {
        val tape = pendingTape
        val pi = tapePageIndex
        val start = tapeStart
        pendingTape = null
        tapePageIndex = null
        tapeStart = null
        mode = PointerMode.IDLE
        // Only a real drag lays tape; a press that stayed within a tap's slop was a tap.
        val laid = tape != null && tapeReach * state.zoom > TAP_SLOP
        if (tape != null && pi != null && laid) {
            if (tape.mode == TapeMode.FREEHAND) {
                val eps = (TapeItem.FREEHAND_TOLERANCE / state.zoom).coerceAtMost(TapeItem.FREEHAND_TOLERANCE)
                tape.shape = tape.shape.copy(points = TapeGeometry.simplify(tape.shape.points, eps))
            }
            val page = state.document.pages[pi]
            page.items.add(tape)
            state.appendToCache(page, tape)
            history.push(AddItem(page, tape))
            state.document.dirty = true
            onContentChanged()
        } else if (pi != null && start != null) {
            // A tap with the tape tool peels the tape under it back, or covers it again.
            peelTapeAt(pi, start)
        }
        tapePath.clear()
        requestRender()
    }

    private fun dropTapeDraft() {
        pendingTape = null
        tapePageIndex = null
        tapeStart = null
        tapePath.clear()
    }

    private fun tapeAt(pi: Int, local: Pt): TapeItem? {
        val reach = TAPE_TAP_REACH * state.devicePxPerDp / state.zoom
        return state.document.pages.getOrNull(pi)?.editableItems?.lastOrNull { it is TapeItem && it.under(local, reach) } as? TapeItem
    }

    private fun tapeOnTopAt(pi: Int, local: Pt): Boolean {
        val items = state.document.pages.getOrNull(pi)?.items ?: return false
        val tape = tapeAt(pi, local) ?: return false
        val reach = OUTLINE_GRAB / state.zoom
        val above = items.subList(items.indexOf(tape) + 1, items.size)
        return above.none { !it.locked && ((it is ShapeItem && it.touches(local, reach)) || (it is ConnectorItem && it.touches(local, reach))) }
    }

    private fun peelTapeAt(pi: Int, local: Pt): Boolean {
        val tape = tapeAt(pi, local) ?: return false
        tape.peeled = !tape.peeled
        if (!state.isLiftedItem(tape)) repairRegion(state.document.pages[pi], tape.paintBounds())
        requestRender()
        return true
    }

    private fun selectShapeAt(pi: Int, local: Pt) {
        val reach = OUTLINE_GRAB / state.zoom
        val hit = state.document.pages.getOrNull(pi)?.editableItems?.lastOrNull {
            !it.locked && ((it is ShapeItem && it.touches(local, reach)) || (it is ConnectorItem && it.touches(local, reach)))
        } ?: return
        setSelection(listOf(Selected(pi, hit)))
        refreshSelectionMenu()
    }

    private fun glueHitAt(content: Pt): Pair<Int, Glue.Hit>? {
        val pi = state.pageIndexAtContent(content) ?: return null
        val page = state.document.pages.getOrNull(pi) ?: return null
        return Glue.nearest(page.editableItems, state.toPageSpace(pi, content), dotReach())?.let { pi to it }
    }

    private fun routeMargin(): Double = ROUTE_MARGIN_DP * state.devicePxPerDp / state.zoom

    private fun hoverConnect(e: MotionEvent): Boolean {
        val on = connecting && mode == PointerMode.IDLE && e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
        val hit = if (on) glueHitAt(state.viewportToContent(Pt(e.x.toDouble(), e.y.toDouble()))) else null
        val hot = hit?.let { listOf(it.first to it.second.point.at) } ?: emptyList()
        if (hot != connectHot) {
            connectHot = hot
            requestRender()
        }
        return on
    }

    private fun beginConnector(content: Pt) {
        val pi = state.pageIndexAtContent(content) ?: return
        val page = state.document.pages[pi]
        clearSelection()
        val width = shapeConfig.strokeWidth
        val draft = ConnectorDraft.startAt(state.toPageSpace(pi, content), page.editableItems, dotReach()) {
            shapeConfig.startConnector(it, inkColor, width)
        } ?: return
        connectorDraft = draft
        connectorPage = pi
        connectHot = listOfNotNull(draft.connector.start.takeIf { it.glued }?.let { pi to it.at })
        mode = PointerMode.CONNECT
        onSelectionMenu(null)
        requestRender()
    }

    private fun extendConnector(content: Pt) {
        val draft = connectorDraft ?: return
        val pi = connectorPage
        val page = state.document.pages.getOrNull(pi) ?: return
        if (state.pageRects.getOrNull(pi) == null) return
        draft.drag(state.toPageSpace(pi, content), page.editableItems, dotReach(), routeMargin())
        val c = draft.connector
        connectHot = listOfNotNull(c.start.takeIf { it.glued }?.let { pi to it.at }, draft.hot?.let { pi to it.point.at })
        requestRender()
    }

    private fun endConnector() {
        val draft = connectorDraft ?: return
        val pi = connectorPage
        dropConnectorDraft()
        mode = PointerMode.IDLE
        val page = state.document.pages.getOrNull(pi)
        if (page != null && draft.worthKeeping(SHAPE_MIN_DRAG)) {
            val c = draft.connector
            page.items.add(c)
            state.appendToCache(page, c)
            history.push(AddItem(page, c))
            state.document.dirty = true
            onContentChanged()
            setSelection(listOf(Selected(pi, c)))
            refreshSelectionMenu()
        } else if (page != null) {
            selectShapeAt(pi, draft.connector.start.at)
        }
        requestRender()
    }

    private fun dropConnectorDraft() {
        connectorDraft = null
        connectorPage = -1
        connectHot = emptyList()
    }

    private fun drawConnectionMarks(r: Renderer) {
        val ot = com.xnotes.core.infinite.OverlayTessellator
        val accent = chrome
        val view = Rect.fromPoints(state.viewportToContent(Pt.ZERO), state.viewportToContent(Pt(state.viewportW.toDouble(), state.viewportH.toDouble())))
        val pen = Pen(accent, ot.MARK_LINE_PX, cosmetic = true)
        val arm = ot.MARK_PX / 2.0 / state.zoom
        val drawing = connectorDraft?.connector ?: jointEdit?.connector
        var count = 0
        marks@ for (pi in state.pageRects.indices) {
            if (!state.pageRects[pi].intersects(view)) continue
            val page = state.document.pages.getOrNull(pi) ?: continue
            for (item in page.editableItems) {
                if (item === drawing) continue
                for (cp in Glue.points(item)) {
                    val c = state.fromPageSpace(pi, cp.at)
                    r.strokePolyline(listOf(Pt(c.x - arm, c.y - arm), Pt(c.x + arm, c.y + arm)), pen)
                    r.strokePolyline(listOf(Pt(c.x - arm, c.y + arm), Pt(c.x + arm, c.y - arm)), pen)
                    if (++count > MAX_MARKS) break@marks
                }
            }
        }
        for ((pi, p) in connectHot) {
            if (state.pageRects.getOrNull(pi) == null) continue
            val c = state.fromPageSpace(pi, p)
            r.fillCircle(c, ot.HOT_PX / 2.0 / state.zoom, accent)
            r.fillCircle(c, ot.HOT_CORE_PX / 2.0 / state.zoom, ot.coreFor(accent))
        }
    }

    private var polygonDraft: com.xnotes.core.shapes.PolygonDraft? = null
    private var polygonPage: Int? = null

    private fun beginPolygonTap(content: Pt) {
        if (polygonDraft == null) {
            polygonPage = state.pageIndexAtContent(content) ?: return
            polygonDraft = com.xnotes.core.shapes.PolygonDraft()
            clearSelection()
        }
        mode = PointerMode.POLYGON
        showPolygonDraft(content)
    }

    private fun showPolygonDraft(content: Pt?) {
        val draft = polygonDraft ?: return
        val pi = polygonPage ?: return
        if (state.pageRects.getOrNull(pi) == null) return
        val pts = draft.preview(content?.let { state.toPageSpace(pi, it) })
        pendingShape = if (pts.size >= 2) shapeConfig.copy(fill = false).placedShape(pts, false, inkColor, shapeConfig.strokeWidth) else null
        shapePageIndex = pi
        requestRender()
    }

    private fun endPolygonTap(content: Pt, eventTime: Long) {
        val draft = polygonDraft ?: return
        val pi = polygonPage ?: return
        mode = PointerMode.IDLE
        if (state.pageRects.getOrNull(pi) == null) return
        val reach = com.xnotes.core.infinite.OverlayTessellator.DOT_TOUCH_PX / state.zoom
        when (draft.tap(state.toPageSpace(pi, content), eventTime, reach, DOUBLE_TAP_MS)) {
            com.xnotes.core.shapes.PolygonDraft.Outcome.CONTINUE -> showPolygonDraft(null)
            com.xnotes.core.shapes.PolygonDraft.Outcome.CLOSED -> commitPolygon(closed = true)
            com.xnotes.core.shapes.PolygonDraft.Outcome.OPEN -> commitPolygon(closed = false)
        }
    }

    private fun commitPolygon(closed: Boolean) {
        val draft = polygonDraft
        val pi = polygonPage
        polygonDraft = null
        polygonPage = null
        pendingShape = null
        shapePageIndex = null
        if (draft != null && pi != null && draft.points.size >= (if (closed) 3 else 2)) {
            val page = state.document.pages[pi]
            val shape = shapeConfig.placedShape(draft.points, closed, inkColor, shapeConfig.strokeWidth)
            page.items.add(shape)
            state.appendToCache(page, shape)
            history.push(AddItem(page, shape))
            state.document.dirty = true
            onContentChanged()
            setSelection(listOf(Selected(pi, shape)))
            refreshSelectionMenu()
        }
        requestRender()
    }

    fun finishPolygonDraft() {
        if (polygonDraft != null) commitPolygon(closed = false)
    }

    private fun beginTextGesture(content: Pt, viewport: Pt) {
        clearSelection()
        mode = PointerMode.FLOW_TEXT
        flowText?.pressAt(content, viewport)
        requestRender()
    }

    private fun beginTextBoxGesture(content: Pt) {
        if (tryGrabSelectionHandle(content)) return
        if (selectionChromeBox()?.contains(content) == true) {
            val opens = selection.singleOrNull()?.item is TextItem
            beginMove(content)
            textTapEdits = opens
            textTapAt = content
            return
        }
        val pi = state.pageIndexAtContent(content)
        val hit = pi?.let { textBoxAt(it, state.toPageSpace(it, content)) }
        if (pi != null && hit != null) {
            setSelection(listOf(Selected(pi, hit)))
            beginMove(content)
            return
        }
        if (selection.isNotEmpty()) {
            clearSelection()
            mode = PointerMode.IDLE
            return
        }
        pi ?: return
        mode = PointerMode.TEXT_DRAG
        textDragPageIndex = pi
        textDragStart = content
        textDragRect = null
        requestRender()
    }

    private fun textBoxAt(pi: Int, local: Pt): TextItem? =
        state.document.pages[pi].editableItems.lastOrNull { it is TextItem && it.contains(local) } as? TextItem

    private fun extendTextDrag(content: Pt) {
        textDragRect = Rect.fromPoints(textDragStart, content)
        requestRender()
    }

    private fun endTextDrag(content: Pt) {
        val pi = textDragPageIndex
        textDragRect = null
        mode = PointerMode.IDLE
        if (state.pageRects.getOrNull(pi) == null) return
        val d = boxDefaults
        val startLocal = state.toPageSpace(pi, textDragStart)
        val rect = Rect.fromPoints(startLocal, state.toPageSpace(pi, content))
        val item = if (rect.w * state.zoom >= TEXT_DRAG_SLOP) {
            val w = (rect.w - 2 * TextItem.PAD_X).coerceAtLeast(MIN_BOX_TEXT_WIDTH)
            TextItem(Pt(rect.left + TextItem.PAD_X, rect.top + TextItem.PAD_Y), w, "", d.color, d.sizePt, d.face, textMeasurer)
        } else {
            val line = textMeasurer.lineHeight(com.xnotes.core.pal.FontSpec(d.sizePt, d.face))
            TextItem(Pt(startLocal.x, startLocal.y - line / 2.0), text = "", rgba = d.color, pointSize = d.sizePt, face = d.face, measurer = textMeasurer, autoWidth = true)
        }
        item.box = d.box
        startEditing(item, pi, isNew = true, at = null)
    }

    private fun startEditing(item: TextItem, pi: Int, isNew: Boolean, at: Pt?) {
        val ft = flowText ?: return
        val page = state.document.pages.getOrNull(pi) ?: return
        commitTextEdit()
        ft.endSession() // the note's own text, if its caret was open
        val wasSelected = selection.any { it.item === item }
        editingText = item
        editingIsNew = isNew
        editingPageIndex = pi
        editingWas = item.paintBounds()
        editingAdd = null
        if (isNew) {
            page.items.add(item)
            editingAdd = AddItem(page, item).also { history.push(it) }
            state.document.dirty = true
        }
        val surface = BoxSurface(state, item, pi) { onBoxEdited() }
        editingSurface = surface
        item.revealedMath = boxReveal
        // Typing shows no selection: the box is lifted as the one being typed in instead.
        clearSelection()
        if (!isNew && !wasSelected) repairTextRegion(page, item)
        ft.retarget(surface)
        if (at != null) ft.tapAt(at) else ft.startSession(FlowRange.caret(item.flow.endPos()))
        onBoxTyping(true)
        requestRender()
    }

    private fun onBoxEdited() {
        state.document.dirty = true
        requestRender()
        onContentTransactionChanged?.invoke()
    }

    private fun pressTypes(content: Pt, viewport: Pt): Boolean {
        val item = editingText ?: return false
        if (flowText?.grabsHandle(viewport) == true) return true
        if (state.pageIndexAtContent(content) != editingPageIndex) return false
        return item.bounds().contains(state.toPageSpace(editingPageIndex, content))
    }

    fun updateEditingText(text: String) =
        try { updateLabelDraft(text) } finally { onContentTransactionChanged?.invoke() }

    private fun updateLabelDraft(text: String) {
        val shape = editingLabel ?: return
        shape.label = shape.label?.withText(text)
        // The lines stay centred on the shape, so the field moves as they wrap.
        onTextEditStart(editingField())
    }

    fun panWhileEditing(dxFinger: Double, dyFinger: Double) {
        if (editingLabel == null) return
        state.scrollBy(-dxFinger, -dyFinger)
        onViewChanged()
        requestRender()
    }

    fun editingField(): EditingField? = editingLabel?.let { labelField(it) }

    fun commitTextEdit(finalText: String? = null, select: Boolean = false) =
        try { finishTextEdit(finalText, select) } finally { onContentTransactionChanged?.invoke() }

    private fun finishTextEdit(finalText: String?, select: Boolean) {
        if (editingLabel != null) return commitLabelEdit(finalText)
        val item = editingText ?: return
        val surface = editingSurface
        val add = editingAdd
        val was = editingWas
        val pi = editingPageIndex
        val isNew = editingIsNew
        // Let go first: ending the session reports back, and must find nothing left to end.
        editingText = null
        editingIsNew = false
        editingPageIndex = -1
        editingSurface = null
        editingAdd = null
        editingWas = null
        // Ends the session, which records the typing still open as its last step.
        flowText?.retarget(null)
        // With the caret gone every formula closes over its source again.
        item.revealedMath = { -1 }
        item.reflow()
        val page = state.document.pages.getOrNull(pi)
        val onPage = page != null && page.items.any { it === item }
        var selected = false
        if (page != null && onPage) {
            if (item.text.isBlank()) {
                val steps = history.takeLastWhile { it === add || (surface != null && it in surface.recorded) }
                page.items.removeAll { it === item }
                if (!isNew) history.push(CompositeCommand(steps + EraseItems(listOf(page to item))))
            } else {
                followTyped(page, item, was)
                selected = select
            }
            state.document.dirty = true
            onContentChanged()
        }
        // It is unlifted now, so it bakes back in where it stands and off where it stood.
        page?.let {
            val region = (was?.union(item.paintBounds()) ?: item.paintBounds()).outset(REPAIR_PAD)
            if (!state.repairRegion(it, region)) state.invalidatePage(it)
        }
        onBoxTyping(false)
        if (selected) {
            setSelection(listOf(Selected(pi, item)))
            refreshSelectionMenu()
        }
        requestRender()
    }

    private fun followTyped(page: Page, item: TextItem, was: Rect?) {
        if (was == null || was == item.paintBounds()) return
        val present = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<CanvasItem, Boolean>()).apply { addAll(page.items) }
        val follow = GlueFollow.of(listOf(item), page.editableItems, { it in present }, rigid = false, pin = false)
        if (follow.isEmpty) return
        val before = follow.items.map { it.paintBounds() }
        follow.follow(Affine.IDENTITY)
        history.push(TransformItems(follow.items, follow.startSnapshots, follow.items.map { it.snapshotGeometry() }))
        for ((i, c) in follow.items.withIndex()) repairRegion(page, before[i].union(c.paintBounds()))
    }

    fun dropTypingIfGone() {
        val item = editingText ?: return
        val page = state.document.pages.getOrNull(editingPageIndex)
        if (page != null && page.items.any { it === item }) return
        editingText = null
        editingIsNew = false
        editingPageIndex = -1
        editingSurface = null
        editingAdd = null
        editingWas = null
        flowText?.retarget(null)
        item.revealedMath = { -1 }
        item.reflow()
        onBoxTyping(false)
        requestRender()
    }

    fun editSelectedText() {
        val sel = selection.singleOrNull() ?: return
        val item = sel.item as? TextItem ?: return
        if (item.locked) return
        setTool(Tool.TEXT_BOX)
        startEditing(item, sel.pageIndex, isNew = false, at = null)
    }

    private var boxStyleWas: BoxStyle? = null

    fun restyleSelectedBox(style: BoxStyle, preview: Boolean = false) {
        val item = selection.singleOrNull()?.item as? TextItem ?: return
        val was = boxStyleWas ?: item.box
        item.box = style
        boxStyleWas = if (preview) was else null
        if (!preview && style != was) {
            history.push(RestyleBox(item, was, style))
            state.document.dirty = true
            onContentChanged()
        }
        requestRender()
    }

    fun canEditSelectedText(): Boolean = (selection.singleOrNull()?.item as? TextItem)?.locked == false

    private fun repairTextRegion(page: Page, box: TextItem) {
        if (!state.repairRegion(page, box.paintBounds().outset(REPAIR_PAD))) state.invalidatePage(page)
    }

    fun activeTextItem(): TextItem? = editingText ?: (selection.singleOrNull()?.item as? TextItem)

    fun activeTextPage(): Int = if (editingText != null) editingPageIndex else selection.singleOrNull()?.pageIndex ?: -1

    fun computeTextBar(): TextBar? {
        val shape = editingLabel ?: return null
        val f = editingField() ?: return null
        val l = shape.label ?: return null
        return TextBar(f.screenBounds(), l.style.face, l.style.pointSize, editing = true)
    }

    fun setTextFace(face: FontFace) {
        textFace = face
        restyleLabel { it.copy(face = face) }
    }

    fun setTextPointSize(size: Double) {
        val s = size.coerceIn(TEXT_MIN_PT, TEXT_MAX_PT)
        textPointSize = s
        restyleLabel { it.copy(pointSize = s) }
    }

    fun pickInk(c: Rgba) {
        inkColor = c
        restyleLabel { it.copy(rgba = c) }
    }

    fun recordBoxChange(item: TextItem, pageIndex: Int, was: Rect, edit: Command) {
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        history.push(edit)
        state.document.dirty = true
        if (selection.any { it.item === item }) {
            selObb = selectionBox()
            refreshSelectionMenu()
        } else {
            repairRegion(page, was.union(item.paintBounds()).outset(REPAIR_PAD))
        }
        onContentChanged()
        requestRender()
    }

    private fun restyleLabel(change: (TextStyle) -> TextStyle): Boolean {
        val shape = editingLabel ?: return false
        val l = shape.label ?: return false
        shape.label = l.withStyle(change(l.style))
        onTextEditStart(editingField())
        requestRender()
        onContentTransactionChanged?.invoke()
        return true
    }

    private fun beginFollow(rigid: Boolean, pin: Boolean) {
        val out = ArrayList<Pair<Int, GlueFollow>>()
        for ((pi, sels) in selection.groupBy { it.pageIndex }) {
            val page = state.document.pages.getOrNull(pi) ?: continue
            val present = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<CanvasItem, Boolean>()).apply { addAll(page.items) }
            val f = GlueFollow.of(sels.map { it.item }, page.editableItems, { it in present }, rigid, pin)
            if (!f.isEmpty) out += pi to f
        }
        follows = out
        followed = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<CanvasItem, Boolean>()).apply { for ((_, f) in out) addAll(f.items) }
        followedFrom = out.map { (_, f) -> f.items.map { it.paintBounds() }.fold(null as Rect?) { a, b -> a?.union(b) ?: b } ?: Rect(0.0, 0.0, 0.0, 0.0) }
        for ((i, pf) in out.withIndex()) state.document.pages.getOrNull(pf.first)?.let { repairRegion(it, followedFrom[i]) }
    }

    private fun followCommand(): Command? {
        val items = follows.flatMap { it.second.items }
        if (items.isEmpty()) return null
        return TransformItems(items, follows.flatMap { it.second.startSnapshots }, items.map { it.snapshotGeometry() })
    }

    private fun endFollow() {
        if (follows.isEmpty()) return
        val done = follows
        val was = followedFrom
        follows = emptyList()
        followed = emptySet()
        followedFrom = emptyList()
        for ((i, pf) in done.withIndex()) {
            val page = state.document.pages.getOrNull(pf.first) ?: continue
            repairRegion(page, was[i])
            for (c in pf.second.items) repairRegion(page, c.paintBounds())
        }
    }

    private fun trySlideLabel(content: Pt): Boolean {
        val sel = selection.singleOrNull() ?: return false
        val item = sel.item as? Labelled ?: return false
        if (!item.labelSlides || state.pageRects.getOrNull(sel.pageIndex) == null) return false
        if (!item.labelContains(state.toPageSpace(sel.pageIndex, content))) return false
        slideSel = sel
        slideBefore = item.snapshotGeometry()
        mode = PointerMode.SLIDE
        onSelectionMenu(null)
        return true
    }

    private fun extendSlide(content: Pt) {
        val sel = slideSel ?: return
        val item = sel.item as? Labelled ?: return
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return
        slideBefore?.let { item.restoreGeometry(it) }
        item.slideLabel(state.toPageSpace(sel.pageIndex, content))
        selObb = selectionBox()
        requestRender()
    }

    private fun endSlide() {
        val item = slideSel?.item
        val before = slideBefore
        slideSel = null
        slideBefore = null
        if (item != null && before != null && item.snapshotGeometry() != before) {
            history.push(TransformItems(listOf(item), listOf(before), listOf(item.snapshotGeometry())))
            state.document.dirty = true
            onContentChanged()
        }
        selObb = selectionBox()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
    }

    private fun beginJoint(sel: Selected, edit: ConnectorEdit, content: Pt) {
        jointEdit = edit
        jointPage = sel.pageIndex
        jointDownAt = content
        jointMoved = false
        beginFollow(rigid = false, pin = false)
        mode = PointerMode.JOINT
        onSelectionMenu(null)
        requestRender()
    }

    private fun extendJoint(content: Pt) {
        val edit = jointEdit ?: return
        val page = state.document.pages.getOrNull(jointPage) ?: return
        if (state.pageRects.getOrNull(jointPage) == null) return
        // A handle is small: a press that wobbles a pixel or two is still a tap.
        if (!jointMoved && content.distanceTo(jointDownAt) * state.zoom < LONG_PRESS_SLOP) return
        jointMoved = true
        edit.drag(state.toPageSpace(jointPage, content), page.editableItems, dotReach(), routeMargin())
        for ((_, f) in follows) f.follow(Affine.IDENTITY)
        connectHot = listOfNotNull(edit.hot?.let { jointPage to it.point.at })
        selObb = selectionBox()
        requestRender()
    }

    private fun endJoint(eventTime: Long) {
        val edit = jointEdit ?: return
        val c = edit.connector
        val removing = !jointMoved && edit.grab == ConnectorEdit.Grab.WAYPOINT && edit.index == lastWaypointTap &&
            eventTime - lastWaypointTapAt <= DOUBLE_TAP_MS
        if (!jointMoved) {
            edit.restore()
            for ((_, f) in follows) f.restore()
            if (removing) {
                c.removeWaypoint(edit.index)
                for ((_, f) in follows) f.follow(Affine.IDENTITY)
            }
            lastWaypointTap = if (edit.grab == ConnectorEdit.Grab.WAYPOINT && !removing) edit.index else -1
            lastWaypointTapAt = eventTime
        } else {
            lastWaypointTap = -1
        }
        if (jointMoved || removing) {
            val cmds = listOfNotNull(TransformItems(listOf(c), listOf(edit.before), listOf(c.snapshotGeometry())), followCommand())
            history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
            state.document.dirty = true
            onContentChanged()
        }
        jointEdit = null
        jointPage = -1
        connectHot = emptyList()
        endFollow()
        selObb = selectionBox()
        mode = PointerMode.IDLE
        refreshSelectionMenu()
        requestRender()
    }

    fun canRerouteSelection(): Boolean =
        (loneConnector()?.item as? ConnectorItem)?.let { !it.locked && (it.routing.orthogonal || it.waypoints.isNotEmpty()) } == true

    fun rerouteSelection() {
        val sel = loneConnector() ?: return
        val c = sel.item as ConnectorItem
        val page = state.document.pages.getOrNull(sel.pageIndex) ?: return
        beginFollow(rigid = false, pin = false)
        val before = c.snapshotGeometry()
        Glue.reroute(c, page.items, routeMargin())
        for ((_, f) in follows) f.follow(Affine.IDENTITY)
        val cmds = listOfNotNull(TransformItems(listOf(c), listOf(before), listOf(c.snapshotGeometry())), followCommand())
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        endFollow()
        state.document.dirty = true
        selObb = selectionBox()
        onContentChanged()
        refreshSelectionMenu()
        requestRender()
    }

    fun canMirrorSelection(): Boolean = selection.isNotEmpty() && selection.all { it.item.mirrorable }

    fun mirrorSelection(upsideDown: Boolean) {
        if (!canMirrorSelection()) return
        val box = selObb ?: return
        val world = if (upsideDown) Affine.scaleAbout(box.center, 1.0, -1.0) else Affine.scaleAbout(box.center, -1.0, 1.0)
        val members = selection.toList()
        val before = members.map { it.item.snapshotGeometry() }
        beginFollow(rigid = true, pin = true)
        for (sel in members) {
            if (state.pageRects.getOrNull(sel.pageIndex) == null) continue
            sel.item.applyTransform(state.affineToPageSpace(sel.pageIndex, world))
        }
        for ((pi, f) in follows) {
            if (state.pageRects.getOrNull(pi) == null) continue
            f.follow(state.affineToPageSpace(pi, world))
        }
        for ((_, f) in follows) f.settle()
        val tx = TransformItems(members.map { it.item }, before, members.map { it.item.snapshotGeometry() })
        val cmds = listOfNotNull(tx, followCommand(), reassignSelectionPages())
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        endFollow()
        state.document.dirty = true
        // Members stay lifted, so only the box needs to follow: mirrored about its own centre.
        selObb = if ((selection.singleOrNull()?.item as? ShapeItem)?.frameObb() != null) selectionBox() else box.copy(angle = -box.angle)
        onContentChanged()
        refreshSelectionMenu()
        requestRender()
    }

    private fun drawConnectorChrome(r: Renderer) {
        if (mode == PointerMode.MOVE) return
        val sel = loneConnector() ?: return
        if (state.pageRects.getOrNull(sel.pageIndex) == null) return
        val c = sel.item as ConnectorItem
        val page = state.document.pages[sel.pageIndex]
        val ot = com.xnotes.core.infinite.OverlayTessellator
        val accent = chrome
        val z = state.zoom
        fun at(p: Pt) = state.fromPageSpace(sel.pageIndex, p)
        for (d in c.midpointDots()) r.fillCircle(at(d), ot.EDGE_DOT_PX / 2.0 / z, accent.withAlpha(140))
        val half = ot.HANDLE_PX / 2.0 / z
        for (h in c.segmentHandles()) {
            val p = at(h)
            r.fillRect(Rect(p.x - half, p.y - half, 2 * half, 2 * half), accent)
        }
        for (w in c.waypoints) {
            r.fillCircle(at(w), ot.VERTEX_DOT_PX / 2.0 / z, accent)
            r.fillCircle(at(w), ot.VERTEX_CORE_PX / 2.0 / z, ot.coreFor(accent))
        }
        for (end in listOf(c.start, c.end)) {
            r.fillCircle(at(end.at), ot.END_PX / 2.0 / z, accent)
            val glued = end.target?.let { t -> page.items.any { it === t } } == true
            if (!glued) r.fillCircle(at(end.at), ot.END_CORE_PX / 2.0 / z, ot.coreFor(accent))
        }
    }

    fun canLabelSelection(): Boolean = (selection.singleOrNull()?.item as? Labelled)?.let { it.takesLabel && !it.locked } == true

    fun labelSelection() {
        val sel = selection.singleOrNull() ?: return
        val shape = sel.item as? Labelled ?: return
        if (shape.takesLabel && !shape.locked) startLabelEdit(shape, sel.pageIndex)
    }

    private fun startLabelEdit(shape: Labelled, pi: Int) {
        commitTextEdit()
        flowText?.endSession()
        clearSelection()
        val page = state.document.pages.getOrNull(pi) ?: return
        editingLabel = shape
        labelPageIndex = pi
        labelBefore = shape.label
        val l = shape.label ?: ShapeLabel("", ShapeLabel.styleFor(shape, textPointSize, textFace), textMeasurer).also { shape.label = it }
        textFace = l.style.face
        textPointSize = l.style.pointSize
        shape.labelHidden = true
        repairRegion(page, shape.paintBounds())
        onTextEditStart(editingField())
        requestRender()
    }

    private fun commitLabelEdit(finalText: String?) {
        val shape = editingLabel ?: return
        finalText?.let { t -> shape.label = shape.label?.withText(t) }
        val page = state.document.pages.getOrNull(labelPageIndex)
        val before = labelBefore
        val typed = shape.label
        val after = typed?.takeIf { it.text.isNotBlank() }
        val was = shape.paintBounds()
        shape.label = after
        shape.labelHidden = false
        editingLabel = null
        labelPageIndex = -1
        labelBefore = null
        val changed = if (after == null) before != null else !after.sameAs(before)
        if (changed && page != null) {
            history.push(EditLabel(shape, before, after))
            state.document.dirty = true
            onContentChanged()
        }
        page?.let { repairRegion(it, was.union(shape.paintBounds())) }
        onTextEditEnd()
        requestRender()
    }

    private fun labelField(shape: Labelled): EditingField? {
        if (state.pageRects.getOrNull(labelPageIndex) == null) return null
        val l = shape.label ?: return null
        val r = shape.labelFrame() ?: return null
        val topLeft = state.contentToViewport(state.fromPageSpace(labelPageIndex, shape.labelToPage(r.topLeft)))
        return EditingField(
            x = topLeft.x,
            y = topLeft.y,
            width = r.w,
            height = r.h,
            fontPx = l.style.pointSize * com.xnotes.platform.AndroidText.POINTS_TO_PX,
            zoom = state.zoom,
            face = l.style.face,
            rgba = l.style.rgba,
            text = l.text,
            rotation = state.rotationDeg + Math.toDegrees(shape.labelTurn),
            centred = true,
        )
    }

    private fun repairRegion(page: Page, rect: Rect) {
        if (!state.repairRegion(page, rect.outset(REPAIR_PAD))) state.invalidatePage(page)
    }

    private fun tapDown(e: MotionEvent) {
        tapCandidate = true
        tapDownViewport = Pt(e.x.toDouble(), e.y.toDouble())
        tapDownTime = e.eventTime
        tapDownSelected = selection.mapTo(HashSet()) { it.item }
    }

    private fun tapUp(e: MotionEvent) {
        val at = Pt(e.x.toDouble(), e.y.toDouble())
        val tap = tapCandidate && e.eventTime - tapDownTime < LONG_PRESS_MS
        tapCandidate = false
        if (!tap) {
            lastTapViewport = null
            return
        }
        val prev = lastTapViewport
        if (prev != null && tapDownTime - lastTapTime <= DOUBLE_TAP_MS && prev.distanceTo(at) <= DOUBLE_TAP_SLOP_DP * state.devicePxPerDp) {
            lastTapViewport = null
            onDoubleTap(at, e.getToolType(0), lastTapSelected)
            return
        }
        lastTapViewport = at
        lastTapTime = e.eventTime
        lastTapSelected = tapDownSelected
    }

    private fun labelTargetHit(item: CanvasItem, local: Pt, reach: Double): Boolean = when (item) {
        is ShapeItem -> item.takesLabel && (item.touches(local, reach) || (item.shape.isClosed && item.encloses(local)))
        is ConnectorItem -> item.touches(local, reach)
        else -> false
    }

    private fun onDoubleTap(viewport: Pt, toolType: Int, selectedBefore: Set<CanvasItem>) {
        if (readOnly) return
        val fingerPans = toolType == MotionEvent.TOOL_TYPE_FINGER && !fingerDraws && tool.fingerPansWhenOff
        if (tool != Tool.SHAPE && tool != Tool.SELECT && !fingerPans) return
        // The free polygon's own double tap closes its outline.
        if (tool == Tool.SHAPE && shapeConfig.placesCorners) return
        if (editingText != null || editingLabel != null) return
        val content = state.viewportToContent(viewport)
        val pi = state.pageIndexAtContent(content) ?: return
        val local = state.toPageSpace(pi, content)
        val reach = OUTLINE_GRAB / state.zoom
        val shape = state.document.pages[pi].editableItems.lastOrNull { !it.locked && labelTargetHit(it, local, reach) } as? Labelled ?: return
        if (shape in selectedBefore) return
        startLabelEdit(shape, pi)
    }

    private fun armLongPress(viewport: Pt, content: Pt, isFinger: Boolean, free: Boolean) {
        cancelLongPress()
        // Long press (grab an item, select PDF text, or the paste menu on empty space) is a finger
        // gesture. A stylus or mouse only has it when free, under the PAN tool, where it mirrors the
        // finger; otherwise it draws, so resting it never grabs or pops a menu.
        if (!isFinger && !free) return
        val grabEligible = !readOnly && (tool.isStroke || tool == Tool.PAN || tool == Tool.SELECT ||
            tool == Tool.LASSO || tool == Tool.SHAPE || tool == Tool.TEXT || tool == Tool.TEXT_BOX || tool == Tool.TAPE)
        val pageIndex = state.pageIndexAtContent(content)
        val hit = if (pageIndex != null) {
            SelectionMath.pick(state.document.pages[pageIndex].editableItems, state.toPageSpace(pageIndex, content), pickReach())
        } else {
            null
        }
        longPressStart = viewport
        longPressContent = content
        // A locked item cannot be picked up, so a held finger offers to release it instead. That is
        // the only way back: it is out of reach of the band, the lasso and every tap.
        longPressLocked = hit?.takeIf { it.locked && !readOnly }
        longPressCandidate =
            if (grabEligible && hit != null && !hit.locked) Selected(pageIndex!!, hit) else null
        // An item on top wins; a free pointer on the bare PDF selects its text. Read-only, nothing
        // can be picked up, so the text under ink is selected too.
        val text = pdfText
        if (free && text != null && (hit == null || readOnly) && pageIndex != null && state.document.pages[pageIndex].pdfPage != null) {
            longPressTextPage = pageIndex
            text.prefetch(pageIndex)
        }
        // Arm to grab an item, to unlock one, to select text, or (on empty space) to open the paste
        // menu when there is content to paste.
        val showEmptyMenu = !readOnly && hit == null && (hasClipboardItems() || clipboardHasImage())
        if (longPressCandidate == null && longPressLocked == null && longPressTextPage < 0 && !showEmptyMenu) return
        val r = Runnable { triggerLongPress() }
        longPressRunnable = r
        handler.postDelayed(r, LONG_PRESS_MS)
    }

    private fun maybeCancelLongPress(viewport: Pt) {
        if (longPressRunnable != null && viewport.distanceTo(longPressStart) > LONG_PRESS_SLOP) cancelLongPress()
    }

    private fun cancelLongPress() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
        longPressCandidate = null
        longPressLocked = null
        longPressTextPage = -1
    }

    private fun triggerLongPress() {
        longPressRunnable = null
        val candidate = longPressCandidate
        longPressCandidate = null
        val locked = longPressLocked
        val textPage = longPressTextPage
        longPressTextPage = -1
        dismissPressAt = null
        // Abort the in-progress gesture (keep eraser removals); commit any text edit.
        commitTextEdit()
        abandonStroke()
        pendingShape = null
        shapePageIndex = null
        dropTapeDraft()
        dropConnectorDraft()
        bandRect = null
        lassoPoints.clear()
        if (candidate != null) {
            // Grab the item: switch to select, select it, and start a move.
            longPressPrevTool = tool
            tool = Tool.SELECT
            onToolChanged(tool)
            setSelection(listOf(candidate))
            beginMove(state.viewportToContent(longPressStart))
        } else if (textPage >= 0 && pdfText != null) {
            // Select the word under the press, which may drag on to extend it; no text there means
            // empty space, so the paste menu as before.
            mode = PointerMode.PDF_TEXT
            val start = longPressStart
            val content = longPressContent
            pdfText?.longPress(textPage, state.toPageSpace(textPage, content)) {
                if (!readOnly && (hasClipboardItems() || clipboardHasImage())) onContextMenu(start, content, null)
            }
        } else {
            // Empty space, or a locked item: open the context menu at the press point.
            mode = PointerMode.IDLE
            onContextMenu(longPressStart, longPressContent, locked)
        }
        longPressLocked = null
        requestRender()
    }

    private fun setSelection(picked: List<Selected>) {
        finishSelectionPreviews()
        // A member picked brings its whole group along, from its own page: a group never spans pages.
        val onPages = picked.map { it.pageIndex }.distinct().asSequence()
            .flatMap { i -> state.document.pages.getOrNull(i)?.editableItems.orEmpty().asSequence().map { Selected(i, it) } }
        val items = com.xnotes.core.model.Groups.withMembers(picked.filter { state.document.pages[it.pageIndex].layers.editable(it.item) }, onPages.asIterable()) { it.item }
        // Items whose lifted state flips: those leaving the old selection (repainted back
        // into the cache) and those entering it (lifted out of it). Update the selection
        // first so the in-place repair below sees the new lifted set.
        val touched = selection + items
        selection.clear()
        selection.addAll(items)
        // A fresh selection starts upright around the items, unless it is a lone shape in its frame.
        selObb = selectionBox()
        repairRegions(dirtyRegions(touched))
        onSelectionChanged(selection.isNotEmpty())
        requestRender()
    }

    fun selectPlaced(pageIndex: Int, items: List<CanvasItem>) {
        setSelection(items.map { Selected(pageIndex, it) })
        refreshSelectionMenu()
    }

    fun clearSelection() = try { clearSelectedContent() } finally { onContentTransactionChanged?.invoke() }

    private fun clearSelectedContent() {
        if (selectionGestureActive()) abortGesture()
        finishSelectionPreviews()
        // Restore the tool a long-press grab temporarily switched away from.
        longPressPrevTool?.let {
            tool = it
            longPressPrevTool = null
            onToolChanged(tool)
        }
        onSelectionMenu(null)
        selObb = null
        if (selection.isEmpty()) return
        val regions = dirtyRegions(selection) // where the now-unlifted items sit (before clearing)
        selection.clear()
        repairRegions(regions) // repaint them back into the cache in place — no full rebuild
        onSelectionChanged(false)
        requestRender()
    }

    private fun dirtyRegions(items: List<Selected>): Map<Int, Rect> {
        val regions = HashMap<Int, Rect>()
        for (s in items) {
            val b = s.item.paintBounds()
            regions[s.pageIndex] = regions[s.pageIndex]?.union(b) ?: b
        }
        return regions
    }

    private fun repairRegions(regions: Map<Int, Rect>) {
        for ((pageIndex, rect) in regions) {
            val page = state.document.pages.getOrNull(pageIndex) ?: continue
            if (!state.repairRegion(page, rect.outset(REPAIR_PAD))) state.invalidatePage(page)
        }
    }

    private fun reassignSelectionPages(): Command? {
        val transfers = ArrayList<TransferItems.Transfer>()
        val rehomed = ArrayList<Selected>(selection.size)
        for (sel in selection) {
            val from = state.document.pages.getOrNull(sel.pageIndex)
            val target = if (from == null || state.pageRects.getOrNull(sel.pageIndex) == null) {
                null
            } else {
                pageIndexForBounds(state.fromPageSpaceRect(sel.pageIndex, sel.item.bounds()))
            }
            if (from == null || target == null || target == sel.pageIndex || !state.document.pages[target].layers.writable) {
                rehomed.add(sel)
                continue
            }
            // Both pages share the view rotation, so the change of frame is a pure page-space shift.
            val d = state.toPageSpace(target, state.fromPageSpace(sel.pageIndex, Pt.ZERO))
            transfers.add(TransferItems.Transfer(from, state.document.pages[target], sel.item, d.x, d.y))
            rehomed.add(Selected(target, sel.item))
        }
        if (transfers.isEmpty()) return null
        val cmd = TransferItems(transfers)
        cmd.redo()
        // The items stay lifted, so no cache is out of date: the old page never held them, and the
        // new one bakes them in when the selection clears (dirtyRegions now names the new page).
        selection.clear()
        selection.addAll(rehomed)
        return cmd
    }

    private fun pageIndexForBounds(b: Rect): Int? {
        val drawable = state.drawablePageRange()
        var best = -1
        var bestArea = 0.0
        var nearest = -1
        var nearestDist = Double.MAX_VALUE
        for (i in state.pageRects.indices) {
            if (i !in drawable) continue
            val pr = state.pageRects[i]
            val w = min(b.right, pr.right) - max(b.left, pr.left)
            val h = min(b.bottom, pr.bottom) - max(b.top, pr.top)
            if (w > 0 && h > 0 && w * h > bestArea) {
                bestArea = w * h
                best = i
            }
            val d = pr.distanceTo(b.center)
            if (d < nearestDist) {
                nearestDist = d
                nearest = i
            }
        }
        return if (best >= 0) best else nearest.takeIf { it >= 0 }
    }

    private fun selectionBox(): Obb? {
        val one = selection.singleOrNull()
        val frame = (one?.item as? ShapeItem)?.frameObb() ?: loneTapeBox()?.shape?.frame()
        if (one != null && frame != null && state.pageRects.getOrNull(one.pageIndex) != null) {
            val turn = frame.angle + Math.toRadians(state.rotationDeg.toDouble())
            return Obb(state.fromPageSpace(one.pageIndex, frame.center), frame.halfW, frame.halfH, turn)
        }
        return selectionBoundsContent()?.let { Obb.fromAabb(it) }
    }

    private fun selectionBoundsContent(): Rect? {
        if (selection.isEmpty()) return null
        var acc: Rect? = null
        for (sel in selection) {
            if (state.pageRects.getOrNull(sel.pageIndex) == null) continue
            val b = state.fromPageSpaceRect(sel.pageIndex, sel.item.bounds())
            acc = acc?.union(b) ?: b
        }
        return acc
    }

    fun deleteSelection() {
        if (selection.isEmpty()) return
        finishSelectionPreviews()
        val removals = selection.map { state.document.pages[it.pageIndex] to it.item }
        for ((page, item) in removals) page.items.remove(item)
        history.push(EraseItems(removals))
        state.document.dirty = true
        // clearSelection repairs the vacated regions in place; the removed items were lifted
        // (already out of the ink cache) so they simply stop being drawn. The background/PDF
        // cache is left untouched — no full flush, no flicker.
        clearSelection()
        onContentChanged()
        maybeSwitchBackAfterSelect()
    }

    fun selectAll() {
        val all = ArrayList<Selected>()
        state.document.pages.forEachIndexed { i, page ->
            page.editableItems.forEach { if (!it.locked) all.add(Selected(i, it)) }
        }
        setSelection(all)
    }

    fun arrange(how: Arrange) {
        if (selection.isEmpty()) return
        val cmds = ArrayList<Command>()
        for ((pageIndex, sels) in selection.groupBy { it.pageIndex }) {
            val page = state.document.pages.getOrNull(pageIndex) ?: continue
            val picked = sels.mapTo(HashSet()) { it.item }
            val old = page.items.toList()
            val new = arrangeOrder(old, { it in picked }, how) { it.paintBounds() }
            if (sameOrder(old, new)) continue
            cmds.add(ReorderItems(page, old, new))
            page.items.clear()
            page.items.addAll(new)
        }
        if (cmds.isEmpty()) return
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        state.document.dirty = true
        clearSelection()
        onContentChanged()
        maybeSwitchBackAfterSelect()
    }

    fun canGroupSelection(): Boolean = com.xnotes.core.model.Groups.canGroup(selection.map { it.item })

    fun canUngroupSelection(): Boolean = com.xnotes.core.model.Groups.hasGroup(selection.map { it.item })

    fun groupSelection() {
        if (!canGroupSelection()) return
        var next = com.xnotes.core.model.Groups.nextId(state.document.pages.flatMap { it.items })
        val cmds = selection.groupBy { it.pageIndex }.values.filter { it.size >= 2 }
            .map { sels -> Regroup(sels.map { it.item }, next++).also { it.redo() } }
        if (cmds.isEmpty()) return
        history.push(cmds.singleOrNull() ?: CompositeCommand(cmds))
        state.document.dirty = true
        onContentChanged()
        refreshSelectionMenu()
    }

    fun ungroupSelection() {
        val grouped = selection.map { it.item }.filter { it.group != null }
        if (grouped.isEmpty()) return
        history.push(Regroup(grouped, null).also { it.redo() })
        state.document.dirty = true
        onContentChanged()
        refreshSelectionMenu()
    }

    fun selectionStyles(): List<DrawStyle> = selection.mapNotNull { DrawStyle.of(it.item) }

    fun selectionFills(): List<Rgba> = selection.mapNotNull { (it.item as? ShapeItem)?.fillRgba }

    fun selectionTapePattern(): TapePattern? = selection.firstNotNullOfOrNull { (it.item as? TapeItem)?.pattern }

    fun setSelectionTapePattern(pattern: TapePattern) {
        val entries = com.xnotes.core.history.RepatternTape.of(selection.mapNotNull { it.item as? TapeItem }, pattern)
        if (entries.isEmpty()) return
        val command = com.xnotes.core.history.RepatternTape(entries)
        command.redo()
        history.push(command)
        state.document.dirty = true
        onContentChanged()
        requestRender()
    }

    fun refillSelection(color: Rgba?, preview: Boolean = false) {
        val shapes = selection.mapNotNull { (it.item as? ShapeItem)?.takeIf { s -> s.fillRgba != null } }
        if (shapes.isEmpty()) {
            if (!preview) finishSelectionPreviews()
            return
        }
        val baseline = refillBaseline ?: shapes.associateWith { it.fillRgba }
        refillBaseline = if (preview) baseline else null
        com.xnotes.core.history.RefillShapes(com.xnotes.core.history.RefillShapes.of(shapes, color)).redo()
        if (!preview) {
            val entries = baseline.mapNotNull { (s, before) ->
                s.fillRgba.takeIf { it != before }?.let { com.xnotes.core.history.RefillShapes.Entry(s, before, it) }
            }
            if (entries.isNotEmpty()) history.push(com.xnotes.core.history.RefillShapes(entries))
        }
        state.document.dirty = true
        onContentChanged()
        requestRender()
        onContentTransactionChanged?.invoke()
    }

    private var refillBaseline: Map<ShapeItem, Rgba?>? = null

    fun countedShape(): ShapeItem? = (selection.singleOrNull()?.item as? ShapeItem)?.takeIf { it.shape.nRange != null }

    fun setSelectionCount(n: Int) {
        val shape = countedShape() ?: return
        val range = shape.shape.nRange ?: return
        val next = n.coerceIn(range.first, range.last)
        if (next == shape.n) return
        beginFollow(rigid = false, pin = false)
        val before = shape.snapshotGeometry()
        shape.n = next
        for ((_, f) in follows) f.follow(Affine.IDENTITY)
        commitPointEdit(shape, before)
        endFollow()
        refreshSelectionMenu()
        requestRender()
    }

    private var restyleBaseline: MutableMap<CanvasItem, DrawStyle>? = null

    fun finishSelectionPreviews() {
        val fill = refillBaseline
        val styles = restyleBaseline
        refillBaseline = null
        restyleBaseline = null
        val fillEntries = fill.orEmpty().mapNotNull { (shape, before) ->
            shape.fillRgba.takeIf { it != before }?.let { com.xnotes.core.history.RefillShapes.Entry(shape, before, it) }
        }
        val styleEntries = styles.orEmpty().mapNotNull { (item, before) ->
            DrawStyle.of(item)?.takeIf { it != before }?.let { RestyleItems.Entry(item, before, it) }
        }
        if (fillEntries.isNotEmpty()) history.push(com.xnotes.core.history.RefillShapes(fillEntries))
        if (styleEntries.isNotEmpty()) history.push(RestyleItems(styleEntries))
        if (fillEntries.isNotEmpty() || styleEntries.isNotEmpty()) {
            state.document.dirty = true
            onContentChanged()
        }
        if (fill != null || styles != null) onContentTransactionChanged?.invoke()
    }

    fun restyleSelection(color: Rgba?, width: Double?, preview: Boolean = false) {
        if (selection.isEmpty()) {
            if (!preview) finishSelectionPreviews()
            return
        }
        val baseline = restyleBaseline ?: HashMap<CanvasItem, DrawStyle>().also { map ->
            for (s in selection) DrawStyle.of(s.item)?.let { map[s.item] = it }
        }
        restyleBaseline = if (preview) baseline else null
        if (color != null || width != null) {
            for (s in selection) {
                val current = DrawStyle.of(s.item) ?: continue
                DrawStyle(color ?: current.color, width ?: current.width).applyTo(s.item)
            }
        }
        if (!preview) {
            val entries = baseline.mapNotNull { (item, before) ->
                DrawStyle.of(item)?.takeIf { it != before }?.let { RestyleItems.Entry(item, before, it) }
            }
            // Pushed after the fact, like every command: redo only ever re-applies an undone edit.
            if (entries.isNotEmpty()) history.push(RestyleItems(entries))
        }
        state.document.dirty = true
        onContentChanged()
        requestRender()
        onContentTransactionChanged?.invoke()
    }

    fun escape() {
        // Out of a box being typed in, which is left selected as a press off it leaves it.
        if (editingText != null) {
            commitTextEdit(select = true)
            return
        }
        val flow = flowText
        if (flow != null && flow.active) {
            flow.endSession()
            requestRender()
            return
        }
        commitTextEdit()
        clearSelection()
        requestRender()
    }

    private fun copyToClipboard(cut: Boolean) {
        if (selection.isEmpty()) return
        ItemClipboard.clip = ItemClipboard.Clip(selection.map { it.item }.deepCopyAll(textMeasurer), state.document.dpi, state.document, cut)
    }

    fun copySelection() {
        if (selection.isEmpty()) return
        copyToClipboard(cut = false)
        maybeSwitchBackAfterSelect()
    }

    fun cutSelection() {
        if (selection.isEmpty()) return
        copyToClipboard(cut = true)
        deleteSelection() // also runs the select tool's switch-back, once
    }

    fun lockSelection() {
        if (selection.isEmpty()) return
        val items = selection.map { it.item }
        for (item in items) item.locked = true
        history.push(LockItems(items, true))
        clearSelection()
        maybeSwitchBackAfterSelect()
        onContentChanged()
        requestRender()
    }

    fun unlockItem(item: CanvasItem) {
        if (!item.locked) return
        item.locked = false
        history.push(LockItems(listOf(item), false))
        onContentChanged()
    }

    fun duplicateSelection() {
        if (selection.isEmpty()) return
        finishSelectionPreviews()
        val pageIndex = selection.first().pageIndex
        // Offset slightly from the originals, leaving the clipboard as it was.
        val clones = selection.map { it.item }.deepCopyAll(textMeasurer)
        for (c in clones) c.translate(DUPLICATE_NUDGE, DUPLICATE_NUDGE)
        landClones(pageIndex, clones, moves = false)
        maybeSwitchBackAfterSelect()
    }

    fun pasteItemsAt(content: Pt) {
        val pageIndex = state.pageIndexAtContent(content) ?: state.currentPageIndex()
        pasteOnPage(pageIndex, content, centred = false)
    }

    fun pasteAtViewCentre() {
        val centre = state.viewportToContent(Pt(state.viewportW / 2.0, state.viewportH / 2.0))
        val pageIndex = state.pageIndexAtContent(centre) ?: state.currentPageIndex()
        pasteOnPage(pageIndex, centre, centred = true)
    }

    private fun pasteOnPage(pageIndex: Int, target: Pt, centred: Boolean) {
        if (state.document.pages.getOrNull(pageIndex)?.layers?.writable != true) return
        val clip = ItemClipboard.clip ?: return
        if (state.pageRects.getOrNull(pageIndex) == null) return
        val clones = ItemClipboard.copiesFor(clip, state.document.dpi, clip.isFrom(state.document), textMeasurer)
        // Collective bounds (page-local) of the clones.
        var box: Rect? = null
        for (c in clones) box = box?.union(c.bounds()) ?: c.bounds()
        val b = box ?: return
        val targetLocal = state.toPageSpace(pageIndex, target)
        val dx = targetLocal.x - (if (centred) b.center.x else b.left)
        val dy = targetLocal.y - (if (centred) b.center.y else b.top)
        for (c in clones) c.translate(dx, dy)
        // A cut's clipboard is spent by the paste that lands it: the items were taken from where
        // they were, so putting them down finishes the move rather than starting a series of copies.
        if (clip.cut && ItemClipboard.clip === clip) ItemClipboard.clip = null
        landClones(pageIndex, clones, moves = clip.cut)
    }

    private fun landClones(pageIndex: Int, clones: List<CanvasItem>, moves: Boolean) {
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        val existing = state.document.pages.flatMap { it.items }
        com.xnotes.core.model.Groups.refresh(clones, existing)
        com.xnotes.core.audio.RecordingIds.adopt(clones, existing, moves = moves)
        clones.forEach { it.layerId = page.layers.activeId }
        page.items.addAll(clones)
        history.push(AddItems(page, clones))
        state.document.dirty = true
        // The clones are immediately selected (lifted) below; setSelection repairs their
        // region in place, so no separate page rebuild is needed here.
        setSelection(clones.map { Selected(pageIndex, it) })
        refreshSelectionMenu()
        onContentChanged()
    }

    private fun refreshSelectionMenu() {
        onSelectionMenu(if (selection.isNotEmpty() && mode == PointerMode.IDLE) selectionBoundsViewport() else null)
    }

    private fun selectionBoundsViewport(): Rect? {
        val content = selectionBoundsContent() ?: return null
        val tl = state.contentToViewport(content.topLeft)
        val br = state.contentToViewport(Pt(content.right, content.bottom))
        val rect = Rect.fromPoints(tl, br)
        // Raise the menu's anchor top above the rotate grip (drawn ROTATE_ARM + grip radius above the
        // box) so the floating action bar floats over the grip instead of covering it. Bottom is left
        // put, so the below-the-selection fallback placement is unchanged.
        if (selectionRotatePoint() == null) return rect
        val clearance = ROTATE_ARM + HANDLE_SIZE * 0.6
        return Rect(rect.left, rect.top - clearance, rect.w, rect.h + clearance)
    }

    // When zoom is locked, the zoomLockPan preference decides which pan gestures still move the
    // viewport: "single" keeps both, "double" drops the single finger, "none" freezes the page.
    private fun singleFingerPanAllowed(): Boolean = !(state.zoomLocked && zoomLockPan != "single")
    private fun pinchPanAllowed(): Boolean = !(state.zoomLocked && zoomLockPan == "none")

    private fun beginPan(vx: Double, vy: Double, fromPenButton: Boolean = false) {
        frontInk?.finishHeldInk()
        mode = PointerMode.PAN
        panDownViewport = Pt(vx, vy)
        panFromPenButton = fromPenButton
        startTrackingVelocity(vx, vy)
    }

    private fun extendPan(vx: Double, vy: Double) {
        trackVelocity(vx, vy)
        onUserMovedView?.invoke()
        noteViewDragged(Pt(vx, vy).distanceTo(panDownViewport) > TAP_SLOP)
        val dx = -(vx - lastPan.x)
        var dy = -(vy - lastPan.y)
        if (!state.verticalScroll) {
            extendPanPaginated(dx, dy)
            lastPan = Pt(vx, vy)
            onViewChanged()
            requestRender()
            return
        }
        // While the bottom elastic is stretched, finger motion works the elastic first (rubber-band)
        // rather than the scroll, so pulling back relaxes the stretch before the document scrolls.
        // Stretching it further needs the document end on screen: right after a pull adds a page
        // the end sits a full page below, so a quick swipe toward it must scroll, not re-arm.
        if (state.overscrollY > 0.0 && (dy < 0.0 || state.isDocumentEndVisible())) {
            val relaxed = (state.overscrollY + dy * OVERSCROLL_RESIST).coerceAtLeast(0.0)
            val consumed = (relaxed - state.overscrollY) / OVERSCROLL_RESIST
            state.overscrollY = relaxed.coerceAtMost(OVERSCROLL_MAX)
            dy -= consumed
            updateOverscrollArmed()
        }
        // Apply the remaining pan to the scroll; whatever the clamp rejects at the bottom feeds the elastic.
        val beforeY = state.scrollY
        state.scrollBy(dx, dy)
        val leftoverY = dy - (state.scrollY - beforeY)
        // Only feed the elastic when the document's end is actually on screen. Inferring "at the end"
        // from a rejected downward scroll alone is unsafe: a transient bad scroll/layout state right
        // after a document opens can make the clamp fire while there is still document below the fold,
        // spuriously arming add-page (seen on first open, even on long PDFs). isDocumentEndVisible()
        // checks the last page's bottom against the viewport through the same transform that draws the
        // frame, so the affordance can never appear while the user can still see more document below.
        if (leftoverY > 0.0 && !readOnly && state.isDocumentEndVisible()) {
            state.overscrollY = (state.overscrollY + leftoverY * OVERSCROLL_RESIST).coerceAtMost(OVERSCROLL_MAX)
            updateOverscrollArmed()
        }
        lastPan = Pt(vx, vy)
        onViewChanged()
        requestRender()
    }

    private fun updateOverscrollArmed() {
        val past = state.overscrollY >= OVERSCROLL_TRIGGER
        if (past && !overscrollArmed) onHaptic()
        overscrollArmed = past
    }

    private fun extendPanPaginated(dx0: Double, dy: Double) {
        var dx = dx0
        val pull = state.flipOffsetX
        if (pull != 0.0 && dx * pull < 0.0) {
            // Retracting unwinds at the rate the pull was built, so dragging back to the start lands where it began.
            val (relaxed, rest) = PaginatedFlipPolicy.retract(pull, dx, pullGain(if (pull > 0.0) 1 else -1))
            state.flipOffsetX = relaxed
            dx = rest
        }
        val beforeX = state.scrollX
        state.scrollBy(dx, dy)
        val leftover = dx - (state.scrollX - beforeX)
        if (leftover != 0.0) {
            val direction = if (leftover > 0.0) 1 else -1
            val hasNeighbour = state.currentRow + direction in state.rowRanges().indices
            val previous = state.flipOffsetX
            val cap = if (hasNeighbour) {
                state.linkedPageTravel(state.currentRow + direction)
            } else state.viewportW.toDouble()
            // A mild boundary resistance indicates that there is no existing next row.
            // The separate, longer add-page threshold protects against accidental creation.
            val isAddPageEdge = direction > 0 && state.currentRow == state.rowRanges().lastIndex
            state.flipOffsetX = (previous + leftover * pullGain(direction)).coerceIn(-cap, cap)
            val threshold = if (isAddPageEdge) {
                PaginatedFlipPolicy.addPageThreshold(state.viewportW, state.devicePxPerDp)
            } else pageFlipThreshold()
            if (abs(previous) < threshold && abs(state.flipOffsetX) >= threshold) onHaptic()
        }
    }

    private fun pullGain(direction: Int): Double = when {
        state.currentRow + direction in state.rowRanges().indices -> 1.0
        direction > 0 -> ADD_PAGE_PULL_GAIN
        else -> FLIP_RESIST
    }

    private fun pageFlipThreshold(): Double =
        PaginatedFlipPolicy.threshold(state.viewportW, state.devicePxPerDp, state.zoom)

    private fun endPanPaginated() {
        val rows = state.rowRanges().size
        val pull = state.flipOffsetX
        // A finger that stopped before lifting has no flick left, however fast it moved earlier.
        val stopped = System.nanoTime() / 1_000_000L - lastMoveMs > PaginatedFlipPolicy.RELEASE_MOTION_MAX_AGE_MS
        val v = if (stopped) Pt.ZERO else panVel
        val deliberate = PaginatedFlipPolicy.shouldCommitOnRelease(
            pull, state.viewportW, state.devicePxPerDp, v.x, v.y, state.zoom,
        )
        when {
            // Appending a new page remains distance-only to avoid unintended document edits.
            pull >= PaginatedFlipPolicy.addPageThreshold(state.viewportW, state.devicePxPerDp) &&
                state.currentRow >= rows - 1 && !readOnly -> {
                stopPageFlipAnimation()
                clearFlipPull()
                onAddPageAtEnd()
                val grown = state.rowRanges().size
                if (grown > rows) flipTo(grown - 1) else { onViewChanged(); requestRender() }
            }
            deliberate && pull > 0.0 && state.currentRow < rows - 1 ->
                flipTo(state.currentRow + 1)
            deliberate && pull < 0.0 && state.currentRow > 0 ->
                flipTo(state.currentRow - 1)
            pull != 0.0 -> {
                animateFlipPullBack()
                onViewChanged()
                requestRender()
            }
            else -> startPanFling()
        }
    }

    private fun flipTo(rowIndex: Int) {
        stopFling()
        val direction = if (rowIndex > state.currentRow) 1.0 else -1.0
        val target = direction * state.linkedPageTravel(rowIndex)
        beginPageFlipAnimation(state.flipOffsetX, target, rowIndex)
    }

    private fun animateFlipPullBack() {
        if (state.flipOffsetX == 0.0) return
        stopFling()
        beginPageFlipAnimation(state.flipOffsetX, 0.0, null)
    }

    private fun stopPageFlipAnimation() {
        pageFlipAnimating = false
        state.pageFlipAnimating = false
        pageFlipDestinationRow = null
        choreographer.removeFrameCallback(pageFlipFrame)
    }

    private fun finishPageFlip() {
        val destination = pageFlipDestinationRow
        stopPageFlipAnimation()
        destination?.let { state.landFlip(it) }
        state.flipOffsetX = 0.0
        onViewChanged()
        requestRender()
    }

    private fun beginPageFlipAnimation(from: Double, to: Double, destination: Int?) {
        stopPageFlipAnimation()
        pageFlipStartOffset = from
        pageFlipTargetOffset = to
        pageFlipDestinationRow = destination
        state.flipOffsetX = from
        pageFlipStartMs = System.nanoTime() / 1_000_000L
        // The release continues the drag instead of feeling like a second, fixed-duration
        // transition. A near-complete pull settles almost immediately; a shorter flick
        // uses a longer but still brisk ease-out.
        val remainingFraction = abs(to - from) / maxOf(abs(to), state.viewportW * 0.5)
        pageFlipDurationMs = (75.0 + remainingFraction * 125.0).coerceIn(80.0, 205.0)
        pageFlipAnimating = true
        state.pageFlipAnimating = true
        choreographer.postFrameCallback(pageFlipFrame)
    }

    private fun stepPageFlip(frameTimeNanos: Long) {
        if (!pageFlipAnimating) return
        val now = frameTimeNanos / 1_000_000L
        val t = ((now - pageFlipStartMs) / pageFlipDurationMs).coerceIn(0.0, 1.0)
        val remaining = 1.0 - t
        val eased = 1.0 - remaining * remaining * remaining
        state.flipOffsetX = pageFlipStartOffset +
            (pageFlipTargetOffset - pageFlipStartOffset) * eased
        if (t >= 1.0 || abs(state.flipOffsetX - pageFlipTargetOffset) < 0.35) {
            finishPageFlip()
        } else {
            choreographer.postFrameCallback(pageFlipFrame)
        }
        requestRender()
    }

    private fun startTrackingVelocity(vx: Double, vy: Double) {
        stopFling()
        lastPan = Pt(vx, vy)
        lastMoveMs = System.nanoTime() / 1_000_000L
        panVel = Pt.ZERO
    }

    private fun trackVelocity(vx: Double, vy: Double) {
        val now = System.nanoTime() / 1_000_000L
        val dt = ((now - lastMoveMs).coerceAtLeast(1L)) / 1000.0
        val inst = Pt((vx - lastPan.x) / dt, (vy - lastPan.y) / dt)
        panVel = Pt(panVel.x * VEL_SMOOTH + inst.x * (1 - VEL_SMOOTH), panVel.y * VEL_SMOOTH + inst.y * (1 - VEL_SMOOTH))
        lastMoveMs = now
    }

    private fun startPanFling() {
        if (!panFromPenButton) startFling(panVel)
    }

    private fun startFling(fingerVel: Pt) {
        if (!flingEnabled || fingerVel.length() < FLING_MIN_START) return
        flingVel = Pt(-fingerVel.x, -fingerVel.y) // scroll moves opposite the finger
        flinging = true
        lastFlingMs = System.nanoTime() / 1_000_000L
        choreographer.postFrameCallback(flingFrame)
    }

    private fun stopFling() {
        flinging = false
    }

    private fun stepFling(frameTimeNanos: Long) {
        if (!flinging) return
        val now = frameTimeNanos / 1_000_000L
        val dt = ((now - lastFlingMs).coerceIn(1L, 40L)) / 1000.0
        lastFlingMs = now
        val beforeX = state.scrollX
        val beforeY = state.scrollY
        state.scrollBy(flingVel.x * dt, flingVel.y * dt)
        val decay = exp(-FLING_FRICTION * dt)
        flingVel = Pt(flingVel.x * decay, flingVel.y * decay)
        onViewChanged()
        requestRender()
        val moved = state.scrollX != beforeX || state.scrollY != beforeY
        if (flingVel.length() < FLING_MIN_STOP || !moved) {
            flinging = false
        } else {
            choreographer.postFrameCallback(flingFrame)
        }
    }

    private fun clearFading() {
        cancelFadeTimer()
        stopFade()
        fadingStrokes.clear()
        fadeAlpha = 1.0
    }

    private fun scheduleFade() {
        cancelFadeTimer()
        val r = Runnable { startFade() }
        fadeTimerRunnable = r
        handler.postDelayed(r, WAND_HOLD_MS)
    }

    private fun cancelFadeTimer() {
        fadeTimerRunnable?.let { handler.removeCallbacks(it) }
        fadeTimerRunnable = null
    }

    private fun startFade() {
        fadeTimerRunnable = null
        if (fadingStrokes.isEmpty()) return
        // Still drawing: the batch only fades once the pen has been up for the whole hold.
        if (liveStroke != null) {
            scheduleFade()
            return
        }
        fading = true
        fadeAlpha = 1.0
        fadeStartMs = System.nanoTime() / 1_000_000L
        choreographer.postFrameCallback(fadeFrame)
    }

    private fun stopFade() {
        fading = false
    }

    private fun stepFade(frameTimeNanos: Long) {
        if (!fading) return
        val now = frameTimeNanos / 1_000_000L
        val t = ((now - fadeStartMs).toDouble() / WAND_FADE_MS).coerceIn(0.0, 1.0)
        fadeAlpha = (1.0 - t) * (1.0 - t) // ease-out so the batch melts away rather than blinking off
        requestRender()
        if (t >= 1.0) {
            fadingStrokes.clear()
            fadeAlpha = 1.0
            fading = false
        } else {
            choreographer.postFrameCallback(fadeFrame)
        }
    }

    private fun releaseOverscroll() {
        stopFling()
        if (state.overscrollY >= OVERSCROLL_TRIGGER) {
            onAddPageAtEnd()
            // The stretch is spent: sink it below the trigger so a re-grab mid-spring
            // cannot release it as a second add.
            state.overscrollY = OVERSCROLL_TRIGGER - 1.0
        }
        overscrollArmed = false
        if (!overscrollSettling) {
            overscrollSettling = true
            lastOverscrollMs = System.nanoTime() / 1_000_000L
            choreographer.postFrameCallback(overscrollFrame)
        }
    }

    private fun stopOverscrollSettle() {
        overscrollSettling = false
    }

    private fun clearOverscroll() {
        overscrollSettling = false
        overscrollArmed = false
        state.overscrollY = 0.0
    }

    private fun clearFlipPull() {
        if (state.flipOffsetX != 0.0) {
            state.scrollX += state.flipOffsetX
            state.flipOffsetX = 0.0
            state.clampScroll()
        }
    }

    fun resetGestureState() {
        // The host may already have adopted the next document. Never end/restore the old gesture
        // through that document; its owner must settle it before replacement.
        mode = PointerMode.IDLE
        touchTakenBack = true // only a fresh DOWN belongs to the new document
        stopFling()
        stopPageFlipAnimation()
        state.flipOffsetX = 0.0
        state.zoomingInProgress = false
        clearOverscroll()
        cancelLongPress()
        longPressPrevTool = null
        cancelDwell()
        clearFading()
        insertSpace.discardForDocumentChange()
        pdfText?.clear() // invalidate asynchronous presses as well as their visible selection
        crossedSegments.clear() // they belong to the outgoing document, whose history is gone
        abandonStroke()
        drawingPointerId = -1
        crossedPieces.clear()
        dwellEligible = false
        snappedSelectionPendingMenu = false
        strokeDismissedSelection = false
        polygonDraft = null
        polygonPage = null
        pendingShape = null
        shapePageIndex = null
        pendingTape = null
        tapePageIndex = null
        tapeStart = null
        tapePath.clear()
        connectorDraft = null
        connectorPage = -1
        connectHot = emptyList()
        jointEdit = null
        jointPage = -1
        slideSel = null
        slideBefore = null
        looseBefore = null
        resizeItem = null
        resizeHandle = null
        resizeOldGeom = null
        resizePageIndex = -1
        txItems = emptyList()
        txSnaps = emptyList()
        txStartObb = null
        txHandle = null
        follows = emptyList()
        followed = emptySet()
        followedFrom = emptyList()
        clearVertex()
        lastVertexTap = null
        lastVertexTapAt = 0L
        lastWaypointTap = -1
        lastWaypointTapAt = 0L
        tapCandidate = false
        tapDownSelected = emptySet()
        lastTapSelected = emptySet()
        lastTapViewport = null
        lastTapTime = 0L
        bandRect = null
        lassoPoints.clear()
        moveOffset = Pt.ZERO
        selection.clear()
        selObb = null
        refillBaseline = null
        restyleBaseline = null
        editingText = null
        editingIsNew = false
        editingPageIndex = -1
        editingLabel = null
        labelBefore = null
        labelPageIndex = -1
        textDragRect = null
        textDragPageIndex = -1
        screenshotRect = null
        screenshotDocument=null
        shotStart=null;shotGrab=null
        roomButton = null
        hoverActionTool = null
        stylusButtons.reset()
        eraseRemovals.clear()
        eraseSnapshots.clear()
        eraseMarkups.clear()
        eraseUnfilled.clear()
        eraserCursor = null
        snapEngaged = false
        snapRunStartEdge = null
        snapCurrentEdge = null
        snapPenViewport = null
        lockedPressAt = null
        dismissPressAt = null
        markupPressAt = null
        panMayCommitText = false
        downView = null
        lastPan = Pt.ZERO
        panVel = Pt.ZERO
        onSelectionMenu(null)
        onScreenshotMenu(null)
        onSelectionChanged(false)
        onTextEditEnd()
        onContentTransactionChanged?.invoke()
    }

    private fun stepOverscrollSettle(frameTimeNanos: Long) {
        if (!overscrollSettling) return
        val now = frameTimeNanos / 1_000_000L
        val dt = ((now - lastOverscrollMs).coerceIn(1L, 40L)) / 1000.0
        lastOverscrollMs = now
        state.overscrollY *= exp(-OVERSCROLL_SPRING * dt) // exponential ease toward rest
        if (state.overscrollY < 0.5) {
            state.overscrollY = 0.0
            overscrollSettling = false
        } else {
            choreographer.postFrameCallback(overscrollFrame)
        }
        onViewChanged()
        requestRender()
    }

    private fun beginPinch(e: MotionEvent) {
        abandonStroke()
        frontInk?.finishHeldInk()
        dropTapeDraft()
        cancelDwell() // a second finger turns the gesture into a zoom; don't snap a shape mid-pinch
        dwellEligible = false
        bandRect = null
        lassoPoints.clear()
        if (mode == PointerMode.SHOT) clearScreenshot() // a second finger turns the drag into a zoom
        if (mode == PointerMode.SHOT_RESIZE || mode == PointerMode.SHOT_MOVE) abandonScreenshotAdjust()
        clearOverscroll() // a second finger ends any bottom-pull; the elastic snaps away
        clearFlipPull() // ...and any paginated edge-pull folds back into the scroll
        mode = PointerMode.PINCH
        val a = Pt(e.getX(0).toDouble(), e.getY(0).toDouble())
        val b = Pt(e.getX(1).toDouble(), e.getY(1).toDouble())
        val mid = (a + b) * 0.5
        pinchInitDist = a.distanceTo(b).coerceAtLeast(1.0)
        pinchInitZoom = state.zoom
        pinchAnchorContent = state.viewportToContent(mid)
        pinchGate.start(a, b)
        startTrackingVelocity(mid.x, mid.y)
    }

    private fun engagePinch(dist: Double, mid: Pt) {
        pinchInitDist = dist
        pinchInitZoom = state.zoom
        pinchAnchorContent = state.viewportToContent(mid)
        startTrackingVelocity(mid.x, mid.y)
        onPinchEngaged()
    }

    private fun noteViewDragged(moved: Boolean) {
        if (!moved || viewDragged) return
        viewDragged = true
        onUserDraggedView?.invoke()
    }

    private fun updatePinch(e: MotionEvent) {
        if (e.pointerCount < 2) return
        val a = Pt(e.getX(0).toDouble(), e.getY(0).toDouble())
        val b = Pt(e.getX(1).toDouble(), e.getY(1).toDouble())
        val dist = a.distanceTo(b)
        if (dist < 1e-3) return
        val mid = (a + b) * 0.5
        if (!pinchGate.engaged) {
            if (!pinchGate.passes(a, b)) return
            engagePinch(dist, mid)
        }
        onUserMovedView?.invoke()
        trackVelocity(mid.x, mid.y)
        noteViewDragged(true)
        // Zoom lock: pan only (keep the initial zoom).
        val raw = (pinchInitZoom * (dist / pinchInitDist)).coerceIn(state.minZoom, state.maxZoom)
        // Magnetic fit: the live zoom sticks to fit-width, and paginated fit-height, while within
        // the band (pinch past it to break free). A locked pinch is pan-only, so it never snaps.
        val z = if (state.zoomLocked) pinchInitZoom else state.snapZoomToFit(raw)
        // A two-finger pan held at its zoom (locked, or on a fit magnet) keeps prefetching like a one-finger one.
        if (z != pinchInitZoom) state.zoomingInProgress = true
        state.zoom = z
        if (pinchPanAllowed()) {
            val targetX = pinchAnchorContent.x * z - mid.x
            val targetY = pinchAnchorContent.y * z - mid.y
            state.scrollX = targetX
            state.scrollY = targetY
            state.clampScroll()
            // Only a pan-only (zoom-locked) pinch works the elastics. While the zoom is changing the
            // clamp rejects scroll for reasons that have nothing to do with reaching past the end.
            if (state.zoomLocked) applyPinchElastic(targetX - state.scrollX, targetY - state.scrollY)
        }
        lastPan = mid
        onViewChanged() // live zoom %: refresh the toolbar each pinch frame, not just at the end
        requestRender()
    }

    private fun applyPinchElastic(overX: Double, overY: Double) {
        if (state.verticalScroll) {
            state.overscrollY =
                if (overY > 0.0 && state.isDocumentEndVisible()) (overY * OVERSCROLL_RESIST).coerceAtMost(OVERSCROLL_MAX)
                else 0.0
            updateOverscrollArmed()
            return
        }
        val cap = FLIP_MAX_FRACTION * state.viewportW
        val threshold = pageFlipThreshold()
        val armedBefore = abs(state.flipOffsetX) >= threshold
        state.flipOffsetX = (overX * FLIP_RESIST).coerceIn(-cap, cap)
        if (!armedBefore && abs(state.flipOffsetX) >= threshold) onHaptic()
    }

    private fun endPinch() {
        mode = PointerMode.IDLE
        if (state.zoomingInProgress) {
            state.zoomingInProgress = false
            state.invalidateCachesForZoom() // keep stale surfaces to blit until the sharp rebuild lands
        }
        onViewChanged()
        requestRender()
        if (!pinchGate.engaged || !pinchPanAllowed()) return
        when {
            state.overscrollY > 0.0 -> releaseOverscroll()
            !state.verticalScroll && state.flipOffsetX != 0.0 -> endPanPaginated()
            else -> startFling(panVel)
        }
    }

    private fun abortGesture() {
        val selectionGesture = selectionGestureActive()
        tapCandidate = false
        dismissPressAt = null
        cancelLongPress()
        cancelDwell()
        dwellEligible = false
        snappedSelectionPendingMenu = false
        strokeDismissedSelection = false
        panMayCommitText = false
        stopFling()
        clearFlipPull()
        clearOverscroll()
        if (mode == PointerMode.ERASE) endErase() // what a cancelled erase took stays one undo step
        if (mode == PointerMode.VERTEX) abandonVertex()
        if (mode == PointerMode.JOINT) jointEdit?.restore()
        jointEdit = null
        if (mode == PointerMode.SLIDE) slideBefore?.let { slideSel?.item?.restoreGeometry(it) }
        slideSel = null
        slideBefore = null
        if (mode == PointerMode.POLYGON) showPolygonDraft(null)
        if (mode == PointerMode.ROOM) insertSpace.abort()
        roomButton = null
        if (mode == PointerMode.MOVE) moveOffset = Pt.ZERO
        if (mode == PointerMode.RESIZE) {
            resizeOldGeom?.let { (resizeItem as? Resizable)?.setGeometry(it) }
            resizeItem = null
            resizeHandle = null
            resizeOldGeom = null
            resizePageIndex = -1
            selObb = selectionBox()
        }
        if (mode == PointerMode.TRANSFORM) {
            txItems.forEachIndexed { i, sel -> sel.item.restoreGeometry(txSnaps[i]) }
            selObb = txStartObb
            txItems = emptyList()
            txSnaps = emptyList()
            txStartObb = null
            txHandle = null
        }
        if (mode == PointerMode.MOVE || mode == PointerMode.TRANSFORM || mode == PointerMode.VERTEX || mode == PointerMode.JOINT) {
            for ((_, f) in follows) f.restore()
        }
        looseBefore = null
        endFollow()
        pushStrokeEdit(null) // a cancelled crossing still left segments on the pages behind it
        abandonStroke()
        snapEngaged = false
        snapRunStartEdge = null
        snapCurrentEdge = null
        snapPenViewport = null
        pendingShape = null
        shapePageIndex = null
        dropTapeDraft()
        dropConnectorDraft()
        bandRect = null
        lassoPoints.clear()
        textDragRect = null
        // Cancel an in-progress capture drag; a frozen capture (mode IDLE) survives.
        if (mode == PointerMode.SHOT) {
            screenshotRect = null;screenshotDocument=null;onScreenshotMenu(null)
        }
        // A cancelled adjust puts the frozen capture back where it was.
        if (mode == PointerMode.SHOT_RESIZE || mode == PointerMode.SHOT_MOVE) abandonScreenshotAdjust()
        if (mode == PointerMode.PINCH && state.zoomingInProgress) {
            state.zoomingInProgress = false
            state.invalidateCachesForZoom()
        }
        mode = PointerMode.IDLE
        if (selectionGesture) refreshSelectionMenu()
    }

    private fun resolvePressure(e: MotionEvent, pointerIndex: Int, toolType: Int): Double =
        if (toolType == MotionEvent.TOOL_TYPE_STYLUS) e.getPressure(pointerIndex).toDouble().coerceIn(0.0, 1.0) else 1.0

    fun drawOverlay(r: Renderer) {
        val origin = state.origin()
        chrome = chromeColor()
        r.withSave {
            r.translate(origin.x, origin.y)
            r.scale(state.zoom, state.zoom)

            markupOverlay?.draw(r)

            // Lifted (selected) items, drawn live at the move offset; one that bends to stay joined is drawn below.
            for (sel in selection) {
                if (sel.item in followed || state.document.pages[sel.pageIndex].layers.entries.size > 1) continue
                val pr = state.pageRects.getOrNull(sel.pageIndex) ?: continue
                if (state.isUnderText(state.document.pages[sel.pageIndex], sel.item)) continue // painted under the ink
                r.withSave {
                    r.translate(pr.left + moveOffset.x, pr.top + moveOffset.y)
                    state.applyPageTransform(r, state.document.pages[sel.pageIndex])
                    state.paintItem(sel.item, r, state.document.pages[sel.pageIndex])
                }
            }

            // Connectors kept joined to what moves, placed in the model frame by frame.
            for ((pi, f) in follows) {
                val pr = state.pageRects.getOrNull(pi) ?: continue
                r.withSave {
                    r.translate(pr.left, pr.top)
                    state.applyPageTransform(r, state.document.pages[pi])
                    for (item in f.items) state.paintItem(item, r, state.document.pages[pi])
                }
            }

            // The text box being typed in, out of the cache and drawn here as it changes.
            editingText?.let { box ->
                val pr = state.pageRects.getOrNull(editingPageIndex)
                if (pr != null) {
                    r.withSave {
                        r.translate(pr.left, pr.top)
                        state.applyPageTransform(r, state.document.pages[editingPageIndex])
                        state.paintItem(box, r, state.document.pages[editingPageIndex])
                    }
                    // Only a box with a width of its own shows where its lines will wrap.
                    if (!box.autoWidth) r.strokePolygon(boxFrame(state.fromPageSpaceRect(editingPageIndex, box.bounds())), boxFramePen())
                }
            }

            // A shape whose label is being typed, out of the cache and drawn here without its words.
            editingLabel?.let { shape ->
                val pr = state.pageRects.getOrNull(labelPageIndex)
                if (pr != null) {
                    r.withSave {
                        r.translate(pr.left, pr.top)
                        state.applyPageTransform(r, state.document.pages[labelPageIndex])
                        shape.paint(r)
                    }
                }
            }

            // Live in-progress stroke / shape preview, clipped to its page. The stroke goes through
            // the wet cache, which blits whatever has stopped moving instead of refilling it.
            if (frontInk?.live != true) {
                liveStroke?.let { stroke ->
                    val page = strokePageIndex?.let { state.document.pages.getOrNull(it) }
                    if (page?.layers?.entries?.size == 1) paintClippedToPage(r, strokePageIndex) { state.paintLiveStroke(r, stroke, page) }
                }
            }
            pendingShape?.takeIf { shapePageIndex?.let { state.document.pages.getOrNull(it)?.layers?.entries?.size } == 1 }?.let { shape -> paintClippedToPage(r, shapePageIndex) { shape.paint(r) } }
            pendingTape?.takeIf { tapePageIndex?.let { state.document.pages.getOrNull(it)?.layers?.entries?.size } == 1 }?.let { tape -> paintClippedToPage(r, tapePageIndex) { tape.paint(r) } }
            connectorDraft?.takeIf { state.document.pages.getOrNull(connectorPage)?.layers?.entries?.size == 1 }?.let { d -> paintClippedToPage(r, connectorPage) { d.connector.paint(r) } }

            // Disappearing ink (magic wand): ephemeral strokes drawn live at the shared fade alpha,
            // without mutating their stored colour. Highlighters keep their MULTIPLY look while fading.
            for (fs in fadingStrokes) {
                // Still on the front buffer, which would otherwise draw it a second time.
                if (frontInk?.holding(fs.stroke) == true) continue
                paintClippedToPage(r, fs.pageIndex) {
                    r.saveLayerBlended(fs.stroke.paintBounds(), fadeAlpha, fs.stroke.blendMode)
                    fs.stroke.paint(state.inkRenderer(state.document.pages.getOrNull(fs.pageIndex), r))
                    r.restore()
                }
            }

            // Screenshot capture region: the live drag rect, kept frozen until "copy as image" is used.
            screenshotRect?.let { shot ->
                r.strokeRect(shot, chromePen(1.6))
                // Once frozen, its handles stay on screen: the capture can be adjusted, not redrawn.
                if (mode != PointerMode.SHOT) {
                    val side = HANDLE_SIZE / state.zoom
                    for (h in ResizeMath.boxHandles(shot)) {
                        r.fillRect(Rect(h.content.x - side / 2, h.content.y - side / 2, side, side), chrome)
                    }
                }
            }

            // Selection chrome.
            val accent = chromePen(1.3)
            // Search matches, then the flow caret + selection highlight, under the selection chrome; then the PDF's.
            searchTints?.draw(r)
            flowText?.drawOverlay(r)
            pdfText?.drawOverlay(r)

            when {
                mode == PointerMode.BAND -> bandRect?.let { r.strokeRect(it, accent) }
                mode == PointerMode.TEXT_DRAG -> textDragRect?.let { r.strokePolygon(boxFrame(it), boxFramePen()) }
                mode == PointerMode.LASSO_DRAW && lassoPoints.size >= 2 ->
                    r.strokePolyline(lassoPoints, chromePen(1.3))
                selection.isNotEmpty() ->
                    selectionChromeBox()?.let { obb ->
                        val corners = obb.corners().map { Pt(it.x + moveOffset.x, it.y + moveOffset.y) }
                        // A lone text box wears its own quiet frame; everything else the marquee.
                        if (loneTextBox() != null) r.strokePolygon(boxFrame(Rect.bounding(corners)), boxFramePen()) else r.strokePolygon(corners, accent)
                    }
            }

            // Resize + rotate handles for the settled selection (single, multi, or mixed).
            if (selection.isNotEmpty() && mode != PointerMode.BAND && mode != PointerMode.LASSO_DRAW) {
                val side = HANDLE_SIZE / state.zoom
                // Rotate grip: a short stem out from the box's top edge up to a round handle.
                selectionRotatePoint()?.let { rp ->
                    selectionChromeBox()?.let { obb ->
                        val base = ResizeMath.obbTopMid(obb)
                        val stemTop = Pt(base.x + moveOffset.x, base.y + moveOffset.y)
                        val grip = Pt(rp.x + moveOffset.x, rp.y + moveOffset.y)
                        r.strokePolyline(listOf(grip, stemTop), Pen(chrome, 1.3, cosmetic = true))
                        r.fillCircle(grip, side * 0.6, chrome)
                    }
                }
                val round = loneTextBox() != null
                for (h in selectionResizeHandles()) {
                    val c = Pt(h.content.x + moveOffset.x, h.content.y + moveOffset.y)
                    if (round) {
                        r.fillCircle(c, side * BOX_HANDLE_RADIUS + BOX_HANDLE_RING / state.zoom, state.palette.paper)
                        r.fillCircle(c, side * BOX_HANDLE_RADIUS, chrome)
                    } else {
                        r.fillRect(Rect(c.x - side / 2, c.y - side / 2, side, side), chrome)
                    }
                }
                drawEditDots(r)
                drawConnectorChrome(r)
            }

            // Where a connector can glue, while one is armed or an end is being dragged.
            if (marking && !readOnly) drawConnectionMarks(r)

            // Room on the pages, the cut a hovering pen would make, while Insert space is armed.
            if ((tool == Tool.INSERT_SPACE && !readOnly) || insertSpace.active) insertSpace.drawOverlay(r, state.visibleContentRect())
        }

        // Note icons: chrome of one size at any zoom, so in viewport space.
        noteIcons?.draw(r)

        drawBookmarkRibbons(r)

        // Each room's close button while Insert space is armed, and the room's height beside the pen while it drags.
        if ((tool == Tool.INSERT_SPACE && !readOnly) || insertSpace.active) insertSpace.drawViewport(r)

        // Eraser cursor (viewport space, after the transform is restored).
        eraserCursor?.let {
            val radius = eraserRadius() * state.zoom
            r.strokeEllipse(it, radius, radius, Pen(state.palette.textDim, 1.3, cosmetic = true))
        }

        // Ruler (viewport space; floats above all content and the live stroke).
        if (ruler.visible && !readOnly) drawRuler(r)
    }

    private fun chromePen(width: Double): Pen = Pen(
        chrome,
        width,
        cosmetic = true,
        dashed = true,
        dashOn = com.xnotes.core.infinite.OverlayTessellator.DASH_ON_DP * state.devicePxPerDp,
        dashGap = com.xnotes.core.infinite.OverlayTessellator.DASH_GAP_DP * state.devicePxPerDp,
    )

    private inline fun paintClippedToPage(r: Renderer, pageIndex: Int?, crossinline paint: () -> Unit) {
        val pi = pageIndex ?: -1
        val pr = state.pageRects.getOrNull(pi) ?: return
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            state.applyPageTransform(r, state.document.pages[pi])
            paint()
        }
    }

    private fun beginRulerTransform(e: MotionEvent) {
        cancelLongPress()
        val a = Pt(e.getX(0).toDouble(), e.getY(0).toDouble())
        val b = Pt(e.getX(1).toDouble(), e.getY(1).toDouble())
        rulerXformStartCentroid = (a + b) * 0.5
        rulerXformStartFingerAngle = atan2(b.y - a.y, b.x - a.x)
        rulerXformStartCenter = ruler.center
        rulerXformStartRuler = ruler.angleRad
        rulerSnap.begin()
        mode = PointerMode.RULER_TRANSFORM
        requestRender()
    }

    private fun updateRulerTransform(e: MotionEvent) {
        if (e.pointerCount < 2) return
        val a = Pt(e.getX(0).toDouble(), e.getY(0).toDouble())
        val b = Pt(e.getX(1).toDouble(), e.getY(1).toDouble())
        if (!ruler.lockPosition) {
            ruler.center = rulerXformStartCenter + ((a + b) * 0.5 - rulerXformStartCentroid)
            clampRuler()
        }
        if (!ruler.lockAngle) {
            ruler.angleRad = rulerSnap.angle(rulerXformStartRuler + (atan2(b.y - a.y, b.x - a.x) - rulerXformStartFingerAngle), e.eventTime)
        }
        requestRender()
    }

    private fun clampRuler() = ruler.clampCenter(
        state.insetLeft, state.insetTop, state.insetLeft + state.clearW, state.insetTop + state.clearH)

    private fun rulerHandleDist(): Double = 0.30 * minOf(state.viewportW, state.viewportH).toDouble()

    private fun updateRulerRotate(e: MotionEvent) {
        if (ruler.lockAngle) return
        val idx = e.findPointerIndex(drawingPointerId).coerceAtLeast(0)
        val v = (Pt(e.getX(idx).toDouble(), e.getY(idx).toDouble()) - ruler.center) * rulerRotateSign
        if (v.length() < 1e-3) return
        ruler.angleRad = rulerSnap.angle(atan2(v.y, v.x), e.eventTime)
        requestRender()
    }

    private fun magnetize(vp: Pt): Pt {
        if (!ruler.visible) return vp
        val ht = ruler.thicknessPx / 2.0
        val band = RULER_SNAP_DP * state.devicePxPerDp
        val across = ruler.signedAcross(vp)
        val active = when {
            snapEngaged -> {
                // Release only on an outward retreat past the band on the engaged side; pushing inward
                // (toward/through the body) stays clamped to the edge, so ink can't cross the ruler.
                val retreated = if (snapTopSide) across > ht + band else across < -(ht + band)
                if (retreated) {
                    snapEngaged = false
                    snapRunStartEdge = null
                    snapCurrentEdge = null
                }
                snapEngaged
            }
            abs(across) <= ht + band -> {
                snapTopSide = across >= 0.0
                snapEngaged = true
                true
            }
            else -> false
        }
        if (!active) return vp
        snapPenViewport = vp
        val edge = ruler.projectToEdge(vp, snapTopSide)
        if (snapRunStartEdge == null) snapRunStartEdge = edge
        snapCurrentEdge = edge
        return edge
    }

    private fun drawRuler(r: Renderer) {
        val pal = state.palette
        val density = state.devicePxPerDp
        // Visible along-range: project the four viewport corners onto the band's length axis.
        val d = ruler.direction()
        val vw = state.viewportW.toDouble()
        val vh = state.viewportH.toDouble()
        var sMin = Double.MAX_VALUE
        var sMax = -Double.MAX_VALUE
        for (c in listOf(Pt(0.0, 0.0), Pt(vw, 0.0), Pt(0.0, vh), Pt(vw, vh))) {
            val s = Geometry.dot(c - ruler.center, d)
            if (s < sMin) sMin = s
            if (s > sMax) sMax = s
        }
        val pad = 4.0 * density
        sMin -= pad
        sMax += pad

        // Body: a neutral frosted strip with thin neutral edges (no accent).
        val quad = ruler.bodyQuad(sMin, sMax)
        r.fillPolygon(quad, pal.panel.scaleAlpha(if (pal.isDark) 0.6 else 0.5))
        val edgePen = Pen(pal.textDim, 1.2, cosmetic = true)
        r.strokePolyline(listOf(quad[0], quad[1]), edgePen)
        r.strokePolyline(listOf(quad[3], quad[2]), edgePen)

        drawRulerTicks(r, density, pal, sMin, sMax)
        drawRulerButtons(r, pal)
        drawRulerHandles(r, density, pal)

        if (snapEngaged) {
            val a = snapRunStartEdge
            val b = snapCurrentEdge
            val pen = snapPenViewport
            if (a != null && b != null && pen != null) {
                val cm = RulerMath.viewportLenToCm(a.distanceTo(b), state.zoom, document.dpi)
                drawReadout(r, "%.1f cm".format(cm), pen + Pt(30.0, -30.0) * density, density, pal)
            }
        }
    }

    private fun drawRulerHandles(r: Renderer, density: Double, pal: Palette) {
        val dist = rulerHandleDist()
        val radius = ruler.handleRadiusPx()
        // Readings are tied to the handle (not the screen side) so they never swap as the ruler turns:
        // the +direction handle reads counter-clockwise from +x, the −direction handle clockwise from −x.
        val phi = Math.toDegrees(atan2(ruler.direction().y, ruler.direction().x))
        val ccwFromPlusX = ((-phi) % 360 + 360) % 360
        val cwFromMinusX = (phi % 360 + 360) % 360
        val handles = ruler.handleCenters(dist)
        for (i in handles.indices) {
            val h = handles[i]
            r.fillCircle(h, radius, pal.menuBg.scaleAlpha(0.95))
            r.strokeEllipse(h, radius, radius, Pen(pal.text, 1.4, cosmetic = true))
            r.strokePolyline(arcPolyline(h, radius * 0.5, 25.0, 155.0, 10), Pen(pal.textDim, 1.3, cosmetic = true))
            r.strokePolyline(arcPolyline(h, radius * 0.5, 205.0, 335.0, 10), Pen(pal.textDim, 1.3, cosmetic = true))
            val deg = if (i == 0) ccwFromPlusX else cwFromMinusX
            val outward = (h - ruler.center).normalized()
            drawReadout(r, "%.0f°".format(deg), h + outward * (radius + 28.0 * density), density, pal)
        }
    }

    private fun drawRulerTicks(r: Renderer, density: Double, pal: Palette, sMin: Double, sMax: Double) {
        val cmPx = RulerMath.contentPxPerCm(document.dpi) * state.zoom
        if (cmPx <= 0.0) return
        val d = ruler.direction()
        val n = ruler.normal()
        val ht = ruler.thicknessPx / 2.0
        val tickPen = Pen(pal.text, 1.0, cosmetic = true)
        val labelFont = FontSpec(5.0 * density)
        val showMinor = cmPx >= 46.0
        val showLabels = cmPx >= 26.0
        val unitPx = if (showMinor) cmPx / 10.0 else cmPx
        val unitsPerLabel = if (showMinor) 10 else 1
        val step = if (showMinor || cmPx >= 12.0) 1 else 5 // crowd guard when zoomed far out
        var j = Math.ceil(sMin / unitPx).toInt()
        val jMax = Math.floor(sMax / unitPx).toInt()
        while (j <= jMax) {
            if (step == 1 || j % step == 0) {
                val mid = ruler.center + d * (j * unitPx)
                val top = mid + n * ht
                val bot = mid - n * ht
                val len = when {
                    !showMinor || j % 10 == 0 -> ht * 0.46
                    j % 5 == 0 -> ht * 0.30
                    else -> ht * 0.18
                }
                r.strokePolyline(listOf(top, top - n * len), tickPen)
                r.strokePolyline(listOf(bot, bot + n * len), tickPen)
                if (showLabels && j % unitsPerLabel == 0) drawTickLabel(r, abs(j / unitsPerLabel), mid, labelFont, pal.textDim)
            }
            j++
        }
    }

    private fun drawTickLabel(r: Renderer, cm: Int, center: Pt, font: FontSpec, color: Rgba) {
        val s = cm.toString()
        val w = s.length * font.pointSize * 1.25 + 2.0
        val h = font.pointSize * 2.1
        r.drawText(s, Rect(center.x - w / 2.0, center.y - h / 2.0, w, h), font, color)
    }

    private fun drawRulerButtons(r: Renderer, pal: Palette) {
        val radius = ruler.buttonRadiusPx()
        for ((btn, c) in ruler.buttonCenters()) {
            val active = when (btn) {
                RulerButton.LOCK_POS -> ruler.lockPosition
                RulerButton.LOCK_ANGLE -> ruler.lockAngle
            }
            r.fillCircle(c, radius, pal.menuBg.scaleAlpha(0.95))
            r.strokeEllipse(c, radius, radius, Pen(if (active) pal.text else pal.border, 1.3, cosmetic = true))
            val pen = Pen(if (active) pal.text else pal.textDim, 1.4, cosmetic = true)
            when (btn) {
                RulerButton.LOCK_POS -> {
                    val rr = radius * 0.5
                    r.strokeEllipse(c, rr * 0.5, rr * 0.5, pen)
                    r.strokePolyline(listOf(Pt(c.x, c.y - rr), Pt(c.x, c.y - rr * 0.5)), pen)
                    r.strokePolyline(listOf(Pt(c.x, c.y + rr * 0.5), Pt(c.x, c.y + rr)), pen)
                    r.strokePolyline(listOf(Pt(c.x - rr, c.y), Pt(c.x - rr * 0.5, c.y)), pen)
                    r.strokePolyline(listOf(Pt(c.x + rr * 0.5, c.y), Pt(c.x + rr, c.y)), pen)
                }
                RulerButton.LOCK_ANGLE -> {
                    val s = radius * 0.5
                    val v = Pt(c.x - s, c.y + s)
                    r.strokePolyline(listOf(v, Pt(c.x + s, c.y + s)), pen)
                    r.strokePolyline(listOf(v, Pt(c.x + s, c.y - s)), pen)
                    r.strokePolyline(arcPolyline(v, s * 0.95, 0.0, -45.0, 6), pen)
                }
            }
        }
    }

    private fun arcPolyline(center: Pt, radius: Double, startDeg: Double, endDeg: Double, segments: Int): List<Pt> {
        val pts = ArrayList<Pt>(segments + 1)
        for (i in 0..segments) {
            val t = Math.toRadians(startDeg + (endDeg - startDeg) * i / segments)
            pts.add(Pt(center.x + radius * cos(t), center.y + radius * sin(t)))
        }
        return pts
    }

    private fun drawReadout(r: Renderer, text: String, at: Pt, density: Double, pal: Palette) {
        val font = FontSpec(7.0 * density, bold = true)
        val padX = 7.0 * density
        val padY = 4.0 * density
        val textW = text.length * font.pointSize * 1.25
        val textH = font.pointSize * 2.1
        val w = textW + padX * 2
        val h = textH + padY * 2
        val left = (at.x - w / 2.0).coerceIn(2.0, (state.viewportW - w - 2.0).coerceAtLeast(2.0))
        val top = (at.y - h / 2.0).coerceIn(2.0, (state.viewportH - h - 2.0).coerceAtLeast(2.0))
        r.fillRect(Rect(left, top, w, h), pal.menuBg.scaleAlpha(0.92))
        r.strokeRect(Rect(left, top, w, h), Pen(pal.textDim, 1.2, cosmetic = true))
        r.drawText(text, Rect(left + padX, top + padY, textW + 2.0, textH), font, pal.text)
    }

    companion object {
        const val MIN_SAMPLE_DIST = PagedStrokeCapture.MIN_SAMPLE_DIST

        const val DUPLICATE_NUDGE = 24.0

        const val SIMPLIFY_EPS = 0.2

        fun smoothScaleFor(zoom: Double): Double = PagedStrokeCapture.smoothScaleFor(zoom)

        const val MOVE_EPS = 0.01

        const val VENDOR_HELD_BUTTON_KEYCODE = KeyEvent.KEYCODE_F21

        const val FOCUS_PEN_PRO_PINCH_KEYCODE = KeyEvent.KEYCODE_BUTTON_7

        fun isCancelledLift(e: MotionEvent): Boolean = isCancelledLift(e.flags, Build.VERSION.SDK_INT)

        internal fun isCancelledLift(flags: Int, sdk: Int): Boolean =
            sdk >= Build.VERSION_CODES.TIRAMISU && (flags and MotionEvent.FLAG_CANCELED) != 0

        const val WAND_HOLD_MS = 1000L

        const val WAND_FADE_MS = 500.0

        const val RULER_SNAP_DP = 12.0

        const val RULER_BTN_HIT = 22.0

        const val RULER_HANDLE_HIT = 24.0

        const val TAP_SLOP = 12.0

        const val TAPE_TAP_REACH = 4.0

        const val TAPE_STEP = 3.0

        const val REPAIR_PAD = 2.0

        const val MIN_BOX_TEXT_WIDTH = 40.0

        const val BOX_FRAME_CORNER_DP = 5.0
        const val BOX_FRAME_ALPHA = 120
        const val BOX_HANDLE_RADIUS = 0.42
        const val BOX_HANDLE_RING = 1.5

        const val HANDLE_SIZE = 16.0

        const val HANDLE_HIT = 24.0

        const val ROTATE_ARM = 28.0
        const val SHAPE_MIN_DRAG = 3.0

        const val ROUTE_MARGIN_DP = 12.0

        const val MAX_MARKS = 4000

        const val SHOT_MIN = 6.0

        internal fun resizeScreenshot(start: Rect, handle: HandleId, at: Pt, minSize: Double): Rect {
            val dir = ResizeMath.handleDirection(handle)
            val left = if (dir.x < 0) min(at.x, start.right - minSize) else start.left
            val right = if (dir.x > 0) max(at.x, start.left + minSize) else start.right
            val top = if (dir.y < 0) min(at.y, start.bottom - minSize) else start.top
            val bottom = if (dir.y > 0) max(at.y, start.top + minSize) else start.bottom
            return Rect(left, top, right - left, bottom - top)
        }

        const val TEXT_DRAG_SLOP = 14.0

        const val TEXT_MIN_PT = 6.0
        const val TEXT_MAX_PT = 96.0
        const val LONG_PRESS_MS = 450L
        const val LONG_PRESS_SLOP = 6.0

        const val OUTLINE_GRAB = 14.0

        const val DOUBLE_TAP_MS = 320L

        const val DOUBLE_TAP_SLOP_DP = 24.0

        private val CORNER_HANDLES = setOf(HandleId.TL, HandleId.TR, HandleId.BL, HandleId.BR)

        const val SHAPE_DWELL_MS = 500L

        const val SHAPE_DWELL_SLOP = 4.0

        const val SHAPE_MIN_SAMPLES = 8

        fun snappedShapeWidth(stroke: Stroke): Double {
            val c = stroke.config
            val w = StrokeEngine.meanWidth(stroke.samples, c.baseWidth, c.pressureEnabled, c.pressureMinFactor)
            val step = ToolConversions.WIDTH_STEP
            return (round(w / step) * step).coerceAtLeast(step)
        }

        const val SHAPE_AXIS_SNAP_DEG = ResizeMath.SHAPE_AXIS_SNAP_DEG

        const val SHAPE_PERFECT_STEP_DEG = ResizeMath.SHAPE_PERFECT_STEP_DEG

        // Inertial fling tuning (viewport px/s).
        const val VEL_SMOOTH = 0.4 // EMA weight on the previous velocity estimate
        const val FLING_FRICTION = 2.5 // higher = stops sooner; lower = floatier
        const val FLING_MIN_START = 120.0 // minimum flick velocity to start a glide
        const val FLING_MIN_STOP = 24.0 // velocity at which the glide ends

        // Elastic overscroll tuning (pull past the bottom end to add a page).
        const val OVERSCROLL_RESIST = 0.5 // fraction of past-end finger travel that becomes stretch (tighter < 1)
        const val OVERSCROLL_MAX = 320.0 // hard cap on the visible stretch (viewport px)
        const val OVERSCROLL_TRIGGER = 250.0 // stretch at which releasing appends a page
        const val OVERSCROLL_SPRING = 14.0 // spring-back rate toward rest (1/s; higher = snappier)

        // Paginated page-flip tuning.
        const val ADD_PAGE_PULL_GAIN = 0.85
        const val FLIP_RESIST = 0.48 // keep movement free near the edge without arming the flip too soon
        const val FLIP_MAX_FRACTION = 0.78 // maximum visual pull before the page settles
    }
}
