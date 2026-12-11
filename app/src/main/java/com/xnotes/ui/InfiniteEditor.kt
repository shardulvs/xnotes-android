package com.xnotes.ui

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.xnotes.R
import com.xnotes.canvas.InteractionController
import com.xnotes.canvas.ItemClipboard
import com.xnotes.core.fill.ColorDrop
import com.xnotes.core.fill.DropAction
import com.xnotes.core.fill.FillGrid
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.EditLabel
import com.xnotes.core.history.History
import com.xnotes.core.history.LockItems
import com.xnotes.core.history.RefillShapes
import com.xnotes.core.history.RestyleItems
import com.xnotes.core.infinite.AddCanvasItem
import com.xnotes.core.infinite.AddCanvasItems
import com.xnotes.core.infinite.CanvasBackground
import com.xnotes.core.infinite.CanvasSelection
import com.xnotes.core.infinite.CanvasViewport
import com.xnotes.core.infinite.EraseCanvasItems
import com.xnotes.core.infinite.InsertCanvasItem
import com.xnotes.core.infinite.MeshPart
import com.xnotes.core.infinite.MeshedItem
import com.xnotes.core.infinite.Minimap
import com.xnotes.core.infinite.OnCanvas
import com.xnotes.core.infinite.OverlayTessellator
import com.xnotes.core.infinite.ReplaceCanvasItems
import com.xnotes.core.infinite.StrokeTessellator
import com.xnotes.core.infinite.EraseSession
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.infinite.GlowSpec
import com.xnotes.core.infinite.InkPass
import com.xnotes.core.infinite.ItemMesher
import com.xnotes.core.infinite.Waypoint
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.PageLayers
import com.xnotes.core.model.forExport
import com.xnotes.core.model.deepCopyAll
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Labelled
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextStyle
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.Tool
import com.xnotes.map.rootsOnLayer
import com.xnotes.map.withoutSubtrees
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.core.vector.VectorMesher
import com.xnotes.gl.CanvasScene
import com.xnotes.gl.ImageDrawSnapshot
import com.xnotes.gl.InfiniteCanvasView
import com.xnotes.ui.theme.Palette

/**
 * The infinite canvas's orchestrator, mirroring [Editor]'s role for the paged notebook: it owns the
 * document, the view, the history stack and the gesture layer, and exposes the Compose-observable
 * state the chrome reads.
 *
 * It is a sibling of [Editor], not a mode inside it. [Editor] is already the largest file in the
 * project and every file operation would have grown a document-type branch. It also deliberately
 * creates no temp directories of its own at construction: [Editor]'s constructor purges the shared
 * ones, so a second object doing the same would delete the open note's live files.
 */
@Stable
/** How near ink a finger tap during playback may land to play from it, in dp. */
private const val INK_TAP_DP = 8.0

class InfiniteEditor(context: Context) : ToolPopupHost, SelectionMenuHost, LongPressMenuHost, TextEditHost, ColorDropHost, AudioHost, CropHost, ZoomPillHost {

    private val appContext = context.applicationContext

    var document: InfiniteDocument = InfiniteDocument()
        private set

    val history = History()

    @Volatile
    var view = InfiniteCanvasView(appContext)
        private set

    /** The front buffer wet ink goes into, above [view] and transparent whenever no pen is down. */
    var pad = com.xnotes.gl.GlWetPad(appContext)
        private set

    /**
     * The two surfaces, in order. They are siblings rather than one view because the canvas needs a
     * multisampled config and the front buffer cannot have one.
     */
    val toolOverlay = object : android.view.View(appContext) {
        override fun onDraw(canvas: android.graphics.Canvas) { drawToolOverlay(canvas) }
    }
    val surfaces = android.widget.FrameLayout(appContext).apply {
        addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        addView(pad, android.widget.FrameLayout.LayoutParams(-1, -1))
        addView(toolOverlay, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    /** Replace native surfaces only at a real host reattachment, keeping the editor and view state. */
    fun surfacesForAttach(): android.widget.FrameLayout {
        check(!surfaces.isAttachedToWindow)
        // The first factory call has no old ancestor clip. Replacing here would also leave a
        // never-attached GLSurfaceView's thread waiting forever for a surface.
        if (!view.detachedFromWindow) return surfaces
        val oldView = view
        val oldPad = pad
        oldPad.onSurfaceLost = null
        recoverSurfaceInk()
        // settleHeld may have queued a completion on the retired View. It cannot acknowledge
        // publication on the replacement, even if its main-thread Runnable arrives late.
        surfaceAttachGeneration++
        awaitingPublish = false
        surfaces.removeView(oldView)
        surfaces.removeView(oldPad)
        view = oldView.replacementForAttach()
        pad = com.xnotes.gl.GlWetPad(appContext).also {
            it.frontBuffering = oldPad.frontBuffering
            it.lightBlackInk = oldPad.lightBlackInk
            it.onSurfaceLost = ::recoverSurfaceInk
        }
        surfaces.addView(view, 0, android.widget.FrameLayout.LayoutParams(-1, -1))
        surfaces.addView(pad, 1, android.widget.FrameLayout.LayoutParams(-1, -1))
        if(referenceLocatorState.isInitialized()) referenceLocator.bindSurface()
        return surfaces
    }

    val viewport: CanvasViewport get() = view.viewport
    private val referenceLocatorState=lazy {
        CanvasReferenceLocator({document},{view},{viewport},toolOverlay,{appliedInitialView}) {
            zoomPercent=Math.round(viewport.zoom*100).toInt()
            refreshSelectionMenu();toolOverlay.invalidate();view.publish()
        }
    }
    private val referenceLocator get()=referenceLocatorState.value
    internal fun showReferenceRegion(document:InfiniteDocument,region:Rect?):ReferenceRegionReveal = referenceLocator.show(document,region)
    private fun cancelReferenceLocation() {if(referenceLocatorState.isInitialized()) referenceLocator.clear()}
    private fun referenceContact(event:android.view.MotionEvent) {
        if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN || event.actionMasked==android.view.MotionEvent.ACTION_POINTER_DOWN)
            cancelReferenceLocation()
    }

    val interaction = InfiniteInteraction(
        viewport = view.viewport,
        requestRender = { view.publish(); toolOverlay.invalidate() },
        onViewChanged = { cancelReferenceLocation();onViewChanged() },
        onPinchEngaged = { zoomPillShown++ },
        setInteractive = { active, linger -> view.setInteractive(active, linger) },
        configFor = { configFor(it) },
        onWetStroke = { publishWetStroke(it) },
        onCommitStroke = { commitStroke(it) },
        onScribbleErase = { stroke, taken -> commitScribbleErase(stroke, taken) },
        onEraseBegin = {
            map.commitTitle()
            EraseSession(document, com.xnotes.map.MapInkErase(document.map, mapMetrics, { map.shown }) { id ->
                mapHost.layerEditable(document.map.state.layers[document.map.state.rootOf(id)])
            })
        },
        onEraseEnd = { commitErase(it) },
        onEraseLifted = { maybeSwitchBackAfterErase() },
        onEraserCursor = { at, radius -> view.setEraserCursor(at, radius) },
        onPendingShape = { publishPendingShape(it) },
        onCommitShape = { commitItem(it) },
        shapeConfig = { shapeConfig },
        inkColor = { inkColor },
        detectShapes = { detectShapes },
        selection = { selection },
        itemsIn = { rect -> document.itemsIn(rect).filter(document.layers::editable) },
        onSelectionChanged = { settleRetiredSelectionPreviews(); publishOverlay() },
        onCommitSelection = { commitSelection(it) },
        onLiftSelection = { items, at -> scene.setLift(items, at) },
        devicePxPerDp = { devicePxPerDp },
        onMinimapPress = { vx, vy -> minimapTap(vx, vy) },
        onContextMenu = { vp, content, locked -> contextMenu = ContextMenuTarget(vp.x, vp.y, content, locked) },
        onToolChanged = { adoptTool(it) },
        onDoubleTap = { vp, toolType, selectedBefore -> onDoubleTap(vp, toolType, selectedBefore) },
        isEditingText = { editingLabel != null },
        onCommitText = { commitText() },
        onAudioTap = { tapAudio(it) },
        onPeelTape = { peelTape(it) },
        onUserMovedView = { AudioPlayback.userMoved(this) },
        onTextBox = { insertTextBox(it) },
        onScreenshot = { screenshotMenu = it },
    ).apply {
        onContentTransactionChanged = { this@InfiniteEditor.onContentTransactionChanged?.invoke() }
        onSelectionWillChange = { finishSelectionPreviews() }
    }

    /** Main-thread wake-up only; the owning document controller posts any subsequent capture. */
    var onContentTransactionChanged: (() -> Unit)? = null

    val hasPendingContentTransaction: Boolean
        get() = interaction.hasPendingContentTransaction || labelContentChanged() ||
            !restyleBaseline.isNullOrEmpty() || !refillBaseline.isNullOrEmpty()

    private fun labelContentChanged(): Boolean {
        val shape = editingLabel ?: return false
        val after = shape.label?.takeIf { it.text.isNotBlank() }
        val before = labelBefore?.takeIf { it.text.isNotBlank() }
        return if (after == null) before != null else !after.sameAs(before)
    }

    private val devicePxPerDp = appContext.resources.displayMetrics.density.toDouble()
    private val imageCodec = com.xnotes.platform.AndroidImageCodec()

    /** Per-tool style, with the toolbar's active ink colour folded in at draw time. */
    private val toolConfigs = HashMap<Tool, ToolConfig>()

    /** The effective tool used for drawing, including temporary HOLD overrides. */
    var tool by mutableStateOf(Tool.PEN)
        private set
    /** Formal selection shown in chrome; HOLD shortcuts only change the effective tool. */
    var toolbarTool by mutableStateOf(Tool.PEN)
        private set

    /** The active ink colour, used by any tool without a colour override of its own. */
    var inkColor by mutableStateOf(InkPalette.DEFAULT)
        private set

    /** The shape tool's style. */
    var shapeConfig by mutableStateOf(ShapeConfig())
        private set

    /** Whether a held freehand stroke may snap to the shape it looks like. */
    private var detectShapes = false

    /** Live zoom, mirrored into Compose so a readout can follow a pinch frame by frame. */
    override var zoomPercent by mutableStateOf(100)
        private set

    /** Zoom lock: pinch and the zoom buttons stop changing the zoom, as in the paged editor. */
    override var zoomLocked by mutableStateOf(false)
        private set

    override var zoomPillShown by mutableStateOf(0)
        private set

    /** A canvas has no fit magnets, so the pill always reads a percentage. */
    override val zoomFit: Int? get() = null

    var title by mutableStateOf("Untitled")
        private set

    var canUndo by mutableStateOf(false)
        private set

    var canRedo by mutableStateOf(false)
        private set

    /** Set when the GL surface refuses to come up, so the host can say so instead of showing black. */
    var renderFailure by mutableStateOf<String?>(null)
        private set

    /** Set while some items are left undrawn because the device could not spare the memory. */
    var outOfMemory by mutableStateOf(false)
        private set

    /** Fired after any edit that makes the document dirty, so the host can schedule an autosave. */
    var onContentChanged: (() -> Unit)? = null

    /** Whether the minimap is shown. */
    var minimapVisible by mutableStateOf(true)
        private set

    /** Fired when the user turned the minimap on or off, so the host can remember it for every canvas. */
    var onMinimapToggled: ((Boolean) -> Unit)? = null

    fun toggleMinimap() {
        showMinimap(!minimapVisible)
        onMinimapToggled?.invoke(minimapVisible)
    }

    /** Show or hide the minimap without reporting it back; the host's saved choice arrives this way. */
    fun showMinimap(visible: Boolean) {
        minimapVisible = visible
        view.minimapVisible = visible
    }

    /**
     * Disappearing ink: strokes are held on screen and melt away instead of joining the document.
     * The same hold and fade the paged canvas uses, so the wand behaves alike on either surface.
     */
    var wandEnabled by mutableStateOf(false)
        private set

    fun toggleWand() {
        wandEnabled = !wandEnabled
        interaction.wandEnabled = wandEnabled
        if (!wandEnabled) clearFading()
    }

    /** Saved views, mirrored into Compose so the chrome can list them. */
    var waypoints by mutableStateOf<List<Waypoint>>(emptyList())
        private set

    /** Whether the debug HUD is up; the Show debug menu gesture toggles it, as on the paged canvas. */
    var debugVisible by mutableStateOf(false)
        private set

    fun toggleDebug() {
        debugVisible = !debugVisible
        view.publish()
    }

    /** What is selected, and the arithmetic of moving, scaling and rotating it. */
    var selection = CanvasSelection(document)
        private set

    /** True while anything is selected, so the chrome can offer the actions that need one. */
    var hasSelection by mutableStateOf(false)
        private set

    /** The GL-side mirror of the document. Fed by [modelListener]; never reads the model itself. */
    private val scene = CanvasScene()

    /** Decode ownership follows document installation, not the replaceable native surfaces. */
    private var imageDecodeBinding: Any = Any()
    internal val presentationModelIdentity:Any get()=imageDecodeBinding

    /** One low-priority thread decoding images, so a big photo never stalls a frame. */
    private val decodeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "xnotes-canvas-decode").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    /** Where inserted images are written; supplied by the host so both editors share one dir. */
    var imageDir: java.io.File? = null

    /**
     * Keeps the renderer in step with the model. Every mutation goes through [InfiniteDocument],
     * including the ones history performs, so undo and redo repaint through exactly this path with
     * nothing extra to remember.
     */
    private val modelListener = object : InfiniteDocument.Listener {
        override fun onItemAdded(item: CanvasItem) {
            itemsRevision++
            pushItem(item)
        }

        override fun onItemRemoved(item: CanvasItem) {
            itemsRevision++
            // Drop any mesh job still running for it, so its result cannot file the record again.
            if (item is ImageItem) vectorMeshGen.remove(item)
            sceneLayers.remove(item)
            scene.remove(item)
            if (item === AudioPlayback.session?.item) AudioPlayback.closeIfGone(this@InfiniteEditor)
        }

        override fun onOrderChanged() {
            // Once per structural edit rather than once per item, so an eraser drag that cuts a
            // dozen strokes publishes one ordering instead of a dozen.
            publishLayerOrder()
            view.publish()
        }

        override fun onItemChanged(item: CanvasItem) {
            pushItem(item)
            view.publish()
        }

        override fun onSyncChanged(items: List<CanvasItem>) {
            itemsRevision++
            scene.syncChanged(items)
            view.publish()
        }

        override fun onReset() {
            itemsRevision++
            // Only restacks and layer history replace the list wholesale, and neither changes an
            // item's geometry; loading a document rebuilds explicitly.
            syncScene()
            view.publish()
            AudioPlayback.closeIfGone(this@InfiniteEditor)
        }
    }

    init {
        scene.reset(imageDecodeBinding)
        interaction.canEditLayer = { document.layers.writable }
        view.input = { event -> referenceContact(event);beforePenInput(event); proPenInput.touch(event) { interaction.onTouch(event) } }
        view.crossPaneTouchGate.shouldBlock = { otherPenInContact() }
        view.genericMotion = { beforePenInput(it); proPenInput.motion(it); interaction.onGenericMotion(it) }
        view.onInputLost = { proPenInput.surfaceDetached() }
        view.onFirstFrame = { opening = false }
        view.hover = { beforePenInput(it); proPenInput.motion(it); interaction.onHover(it) }
        view.afterLayout = { applyInitialView() }
        view.onContextReady = { renderFailure = view.failure }
        pad.onSurfaceLost = ::recoverSurfaceInk
        view.minimapVisible = minimapVisible
        view.scene = scene
        // Decoding reads a file and can take tens of milliseconds, so it never runs on the render
        // thread; the finished bitmap is uploaded at the start of the next frame, which the decode
        // asks for itself, since nothing else may be drawing.
        scene.decodeOn = { work ->
            try {
                decodeExecutor.execute {
                    try { work.run() } finally { view.requestRender() }
                }
            } catch (error: Throwable) {
                view.requestRender()
                throw error
            }
        }
        scene.onOutOfMemory = { short -> mainHandler.post { outOfMemory = short } }
        document.listener = modelListener
        // Whatever is added while this canvas records takes the recording's moment.
        history.onPush = { command ->
            // Nothing is stamped unless this canvas is recording; skip the bookkeeping otherwise.
            if (AudioRecording.markFor(this) != null) {
                val added = command.added()
                val before = added.map { it.sync }
                AudioRecording.stamp(this, added)
                // add() already published the item's geometry before history stamped its recording.
                document.syncChanged(added.filterIndexed { index, item -> item.sync != before[index] })
            }
        }
    }

    /**
     * Set only while the stroke under the pen is being committed, so the message that adds it also
     * releases the wet buffer. Two messages would let a frame fall between them and blink.
     */
    private var committingWetStroke = false

    /** Tessellate [item] and hand the triangles to the renderer, or drop it if it draws nothing. */
    private fun pushItem(item: CanvasItem, vectorJobs: MutableList<VectorMeshRequest>? = null) {
        // Hidden layers are meshed too: the scene leaves them out at draw time, so showing one
        // again needs no tessellation.
        sceneLayers[item] = item.layerId
        // Held back while the front buffer is still the only thing showing this stroke. The
        // document and the history already have it; only its triangles wait.
        for (h in heldItems) if (h === item) return
        if (item is ImageItem) {
            if (!pushVectorImage(item, vectorJobs)) scene.upsertImage(item, item.paintBounds())
            return
        }
        val started = System.nanoTime()
        val meshed = ItemMesher.mesh(item)
        scene.lastTessellateMs = (System.nanoTime() - started) / 1_000_000.0
        if (meshed == null || meshed.isEmpty) {
            scene.remove(item)
            return
        }
        scene.upsert(item, meshed.parts, meshed.bounds, committingWetStroke)
    }

    private class VectorMeshRequest(val item: ImageItem, val drawing: ImageDrawSnapshot, val bounds: Rect)

    /**
     * A placed SVG becomes triangles like everything else, so it stays sharp at any zoom instead of
     * magnifying a texture. Nothing about it is cached as pixels, which is why a pinch costs it
     * nothing.
     *
     * The meshing runs on the decode thread. A thousand-path drawing takes long enough that doing
     * it inline would stall the edit that triggered it, and a placeholder box holds the space
     * meanwhile since there is no texture to stand in. The box also stays put when a document uses
     * only constructs this pipeline does not draw: the gap should be visible, not silent.
     *
     * Returns false for a raster image, which takes the texture path as before.
     */
    private fun pushVectorImage(item: ImageItem, vectorJobs: MutableList<VectorMeshRequest>?): Boolean {
        if (!com.xnotes.platform.ImageDecoder.isVector(item.image.file.path)) return false
        val bounds = item.paintBounds()
        val request = VectorMeshRequest(item, ImageDrawSnapshot.capture(item), bounds)
        scene.upsert(item, vectorPlaceholder(bounds), bounds)
        if (vectorJobs == null) startVectorMesh(request) else vectorJobs.add(request)
        return true
    }

    /** Register only after the placeholder's complete scene update has been committed. */
    private fun startVectorMesh(request: VectorMeshRequest) {
        val item = request.item
        val drawing = request.drawing
        val token = vectorMeshSeq.incrementAndGet()
        vectorMeshGen[item] = token
        val work = Runnable {
            val started = System.nanoTime()
            val parsed = com.xnotes.platform.VectorScenes.sceneFor(drawing.source.file)
            val parts = if (parsed == null) {
                emptyList()
            } else {
                VectorMesher.mesh(parsed, drawing.rect, drawing.orientation, drawing.angle,
                    StrokeTessellator.DEFAULT_TOLERANCE, drawing.flip)
            }
            val ms = (System.nanoTime() - started) / 1_000_000.0
            // The mesher stops at a vertex ceiling; say so rather than silently drawing part of it.
            if (parts.sumOf { it.mesh.vertexCount } >= VectorMesher.MAX_VERTICES) {
                android.util.Log.w(
                    "InfiniteEditor",
                    "svg drawn only as far as the ${VectorMesher.MAX_VERTICES} vertex ceiling: " +
                        drawing.source.file.path,
                )
            }
            // Claimed and filed on the main thread, so this cannot land after a removal that was
            // decided while it ran and put the item back on the canvas.
            mainHandler.post {
                // Filed even on a hidden layer, which the scene skips at draw time, so showing the
                // layer again does not leave the placeholder box behind.
                if (!vectorMeshGen.remove(item, token) || parts.isEmpty()) return@post
                scene.lastTessellateMs = ms
                scene.upsert(item, parts, request.bounds)
                view.publish()
            }
        }
        try {
            decodeExecutor.execute(work)
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // The placeholder is already committed. Settle this request without undoing that
            // update or preventing other jobs and the caller's final frame publication.
            vectorMeshGen.remove(item, token)
            android.util.Log.w("InfiniteEditor", "svg mesh task rejected", e)
        }
    }

    /** The faint box that holds a vector image's place until its triangles land. */
    private fun vectorPlaceholder(bounds: Rect): List<MeshPart> {
        val b = com.xnotes.core.infinite.MeshBuilder(4, 6)
        b.rect(bounds.left, bounds.top, bounds.w, bounds.h)
        return listOf(MeshPart(b.build(), VECTOR_PLACEHOLDER, InkPass.OPAQUE))
    }

    /** Which mesh job owns each vector image's record, so a stale one cannot overwrite a newer. */
    private val vectorMeshGen = java.util.concurrent.ConcurrentHashMap<ImageItem, Long>()
    private val vectorMeshSeq = java.util.concurrent.atomic.AtomicLong()

    /**
     * The document's items as the scene last heard of them, with the layer each was filed under.
     * Lets a structural change that keeps every item's geometry be applied as a difference.
     */
    private val sceneLayers = java.util.IdentityHashMap<CanvasItem, String?>()

    /** Re-tessellate the whole document, after loading it. */
    private fun rebuildScene() {
        val vectorJobs = ArrayList<VectorMeshRequest>()
        scene.batch(afterCommit = {
            vectorMeshGen.clear()
            for (request in vectorJobs) startVectorMesh(request)
        }) {
            scene.reset(imageDecodeBinding)
            sceneLayers.clear()
            for (item in document.items) pushItem(item, vectorJobs)
            map.reproject()
            publishLayerOrder()
        }
    }

    /**
     * Bring the scene in line with a change that kept every item's geometry: a layer edit, its undo
     * or redo, or a restack. Only what changed is sent: removed items go, added ones are meshed,
     * moved ones are refiled, and visibility and order are republished. Nothing already on the GPU
     * is re-tessellated or re-uploaded, so the next frame is complete rather than rebuilt, and an
     * SVG keeps its mesh instead of falling back to its placeholder box.
     */
    private fun syncScene() {
        val current = document.items
        val present = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<CanvasItem, Boolean>(current.size))
        present.addAll(current)
        val vectorJobs = ArrayList<VectorMeshRequest>()
        scene.batch(afterCommit = { for (request in vectorJobs) startVectorMesh(request) }) {
            for (item in sceneLayers.keys.filter { it !in present }) {
                sceneLayers.remove(item)
                if (item is ImageItem) vectorMeshGen.remove(item)
                scene.remove(item)
            }
            val moved = ArrayList<CanvasItem>()
            for (item in current) {
                if (!sceneLayers.containsKey(item)) {
                    pushItem(item, vectorJobs)
                } else if (sceneLayers[item] != item.layerId) {
                    sceneLayers[item] = item.layerId
                    moved.add(item)
                }
            }
            scene.relayer(moved)
            publishLayerOrder()
        }
    }

    /** Publish z order across every layer, and which layers are hidden, as one update. */
    private fun publishLayerOrder() {
        val ordered = document.layers.stacked(document.items + map.parts)
        scene.batch {
            scene.setHiddenLayers(document.layers.hiddenIds)
            scene.setOrder(ordered, activeLayerEnd(ordered.size))
        }
    }

    /**
     * The z of the last item at or under the current layer, where live ink goes; null with one layer.
     * Items stack in layer blocks ([DrawingLayers.stacked]), so counting them is enough: no order is built.
     */
    private fun activeLayerEnd(total: Int = -1): Int? {
        val layers = document.layers
        if (layers.entries.size <= 1) return null
        val active = layers.entries.indexOfFirst { it.id == layers.activeId }
        val belowOrActive = layers.entries.take(active + 1).mapTo(HashSet()) { it.id }
        var n = 0
        for (item in document.items) if ((item.layerId ?: com.xnotes.core.model.DrawingLayers.DEFAULT) in belowOrActive) n++
        for (item in map.parts) if ((item.layerId ?: com.xnotes.core.model.DrawingLayers.DEFAULT) in belowOrActive) n++
        return n - 1
    }

    /** Repaint the canvas with whatever the model currently says. */
    fun requestRender() = view.publish()

    // --- tools ---

    /** Shared preferences supplied by the owning paged editor. */
    var penShortcuts: () -> List<com.xnotes.pen.PenShortcut> = { emptyList() }
    var penDoublePressMs: () -> Long = { com.xnotes.pen.PenBinding.DEFAULT_DOUBLE_PRESS_MS.toLong() }
    private val proPenInput by lazy {
        com.xnotes.pen.ProPenInput(
            { penShortcuts() }, { tool }, ::armTool, ::dispatchTapGesture,
            { toolbarTool = it }, { penDoublePressMs() },
        )
    }
    var otherPenInContact: () -> Boolean = { false }
    val stylusInContact: Boolean get() = proPenInput.stylusInContact
    var beforePenInput: (android.view.MotionEvent) -> Unit = {}
    fun clearHover() = interaction.clearHover()
    fun resetPenButtons() = proPenInput.reset()

    fun onRecordedPenKey(e: android.view.KeyEvent): Boolean = proPenInput.key(e)
    val penSnapshot: com.xnotes.pen.PenInputSnapshot get() = proPenInput.snapshot
    fun inheritPenInput(snapshot: com.xnotes.pen.PenInputSnapshot) = proPenInput.inherit(snapshot)

    /** The single tool armed before this one, for tap-gesture toggles. */
    private var previousTool: Tool? = null

    /** The tools the eraser and the select tool replaced, for their "switch back" options. */
    private var toolBeforeEraser: Tool? = null
    private var toolBeforeSelect: Tool? = null
    private var toolBeforeScreenshot: Tool? = null

    fun armTool(next: Tool) {
        proPenInput.selected(next)
        commitText()
        // Leaving the selection tools drops the selection, so its chrome cannot linger over ink.
        if (tool != next && (tool == Tool.SELECT || tool == Tool.LASSO)) interaction.clearSelection()
        // After the clear, so a long-press grab's borrowed selection tool is never remembered.
        if (tool != next) {
            previousTool = tool
            if (next == Tool.ERASER) toolBeforeEraser = tool
            if (next == Tool.SELECT) toolBeforeSelect = tool
            if (next == Tool.SCREENSHOT) toolBeforeScreenshot = tool
        }
        adoptTool(next)
    }

    fun switchBackAfterScreenshot() {
        if (tool == Tool.SCREENSHOT) toolBeforeScreenshot?.takeIf { it != Tool.SCREENSHOT }?.let(::armTool)
    }

    /**
     * "Switch back after erasing", as on a note: a lifted drag of the armed eraser re-arms the pen
     * it replaced. A stylus-tip or side-button erase never armed the eraser, so it is left alone.
     */
    private fun maybeSwitchBackAfterErase() {
        if (tool != Tool.ERASER || !toolConfig(Tool.ERASER).switchBackAfterErase) return
        toolBeforeEraser?.takeIf { it.isStroke }?.let { armTool(it) }
    }

    /**
     * "Switch back after a selection action", as on a note: a move, resize, turn or menu action of
     * the select tool re-arms the pen it replaced. A long-press grab gives its tool back by itself.
     */
    private fun maybeSwitchBackAfterSelect() {
        if (interaction.grabbing) return
        if (tool != Tool.SELECT || !toolConfig(Tool.SELECT).switchBackAfterSelect) return
        toolBeforeSelect?.takeIf { it.isStroke }?.let { armTool(it) }
    }

    /** Run the action a finger or stylus tap is mapped to, as the paged editor does. */
    fun dispatchTapGesture(action: String) {
        when (action) {
            "undo" -> undo()
            "redo" -> redo()
            "toggle_pan" -> toggleTool(Tool.PAN)
            "toggle_eraser" -> toggleTool(Tool.ERASER)
            "toggle_lasso" -> toggleTool(Tool.LASSO)
            "toggle_previous" -> previousTool?.let { armTool(it) }
        }
    }

    /** Arm [target], or if it is already armed, return to the previous tool. */
    private fun toggleTool(target: Tool) {
        if (tool == target) previousTool?.let { armTool(it) } else armTool(target)
    }

    /** Show a tool the gesture layer armed by itself: a long-press grab, and its release. */
    private fun adoptTool(next: Tool) {
        proPenInput.selected(next)
        val marked = interaction.connecting
        tool = next
        interaction.tool = next
        if (marked != interaction.connecting) publishOverlay()
    }

    // --- selection actions ---

    /**
     * The selection's own clipboard, and the actions the floating menu offers.
     *
     * These are the canvas's siblings of the paged controller's, not a reuse of them: the paged ones
     * are written against pages, and every one of them would need a page index that does not exist
     * here. The behaviour they present is the same, which is what the shared [SelectionMenu] holds
     * them to.
     */
    /** Only text needs a measurer to clone, and the canvas has none; this satisfies the signature. */
    private val textMeasurer = com.xnotes.platform.AndroidTextMeasurer()

    // --- mind maps (docs/movinkpad/mind-map/mind-map-v2-design-2026-11-21.md) ---

    private val mapTitles = com.xnotes.map.ui.MapTitles(textMeasurer)
    private val mapMetrics = com.xnotes.map.NodeMetrics(mapTitles)
    private val mapProjection = com.xnotes.map.ui.MapProjection(mapTitles, textMeasurer, mapMetrics)
    private val mapSink = object : com.xnotes.map.ui.MapSceneSink {
        override fun upsert(item: CanvasItem, parts: List<MeshPart>, bounds: Rect) = scene.upsert(item, parts, bounds)
        override fun remove(item: CanvasItem) = scene.remove(item)
    }

    /** Bumped whenever the map's selection, menu or title field may have changed, for Compose to read. */
    var mapVersion by mutableStateOf(0)
        private set

    /** The parts last stacked into the scene's order, so only a structural change republishes it. */
    private var stackedMapParts: List<CanvasItem> = emptyList()

    private val mapHost = object : com.xnotes.map.ui.MapController.Host {
        override fun layerVisible(layer: String?) = document.layers.entries.any { it.id == drawingLayer(layer) && it.visible }
        override fun layerEditable(layer: String?) = drawingLayer(layer) == document.layers.activeId && document.layers.writable
        override fun activeLayer(): String? = document.layers.activeId.takeIf { it != com.xnotes.core.model.DrawingLayers.DEFAULT }
        override fun night(): Boolean = view.lightBlackInk
        override fun drawingLayer(layer: String?): String? {
            val entries = document.layers.entries
            val id = layer ?: com.xnotes.core.model.DrawingLayers.DEFAULT
            return if (entries.any { it.id == id }) id else entries.first().id
        }
        override fun mapChanged() = onMapChanged()
        override fun sourceTapped(node: com.xnotes.map.NodeId, sourceId: String?) {
            val ref = sourceId?.let { id -> map.selectedSources.firstOrNull { it.id == id } }
            if (ref == null) mapSourcesRequested = true else onFollowMapSource?.invoke(node, ref)
        }
    }

    private val mapContentListener = com.xnotes.map.MapModel.Listener { onContentChanged?.invoke() }

    var map: com.xnotes.map.ui.MapController = newMap(document)
        private set

    private fun newMap(doc: InfiniteDocument): com.xnotes.map.ui.MapController {
        doc.map.addListener(mapContentListener)
        return com.xnotes.map.ui.MapController(
            com.xnotes.map.MapEditor(doc.map, history, mapMetrics), mapProjection, mapSink, mapHost,
        )
    }

    private fun onMapChanged() {
        val parts = map.parts
        if (parts !== stackedMapParts) {
            stackedMapParts = parts
            publishLayerOrder()
        }
        mapVersion++
        refreshMapField()
        refresh()
        publishOverlay()
    }

    /** The title field over the node being typed into, in viewport pixels; null when none is open. */
    var mapField by mutableStateOf<MapFieldState?>(null)
        private set

    /**
     * The title field: its top-left in viewport pixels, its box and type in canvas units (the field
     * sets them at canvas scale and zooms at draw time, as the canvas does), the colour it shows.
     */
    class MapFieldState(
        val x: Double, val y: Double, val width: Double, val height: Double, val zoom: Double,
        val text: String, val textPx: Double, val bold: Boolean, val color: Rgba, val node: com.xnotes.map.NodeId, val isNew: Boolean,
        /** The width the title wraps at, in canvas units. */
        val wrap: Double,
    )

    private fun refreshMapField() {
        val f = map.titleField
        mapField = f?.let {
            val at = viewport.contentToViewport(it.rect.topLeft)
            MapFieldState(
                at.x, at.y, it.rect.w, it.rect.h, viewport.zoom, it.text, it.style.textSize, it.style.bold,
                com.xnotes.core.pal.NightInk.displayColor(it.style.text, view.lightBlackInk), it.node, it.isDraft, it.wrap,
            )
        }
    }

    /** The "+N" chip asks the map's menu to show the selected node's sources. Compose clears it. */
    var mapSourcesRequested by mutableStateOf(false)

    /** Follows a node's source (set by the activity, which owns navigation). */
    var onFollowMapSource: ((com.xnotes.map.NodeId, com.xnotes.map.SourceRef) -> Unit)? = null

    override val offersCanvasLink: Boolean get() = true

    override fun copyCanvasLink() {
        val text = when (val offer = com.xnotes.map.source.SourceLinks.forCanvas(document) { java.util.UUID.randomUUID().toString() }) {
            is com.xnotes.map.source.PageLinkOffer.Ready -> appContext.getString(
                if (com.xnotes.platform.SystemClipboard.putText(appContext, offer.ref.label, com.xnotes.map.source.PageLink.encode(offer.ref)))
                    R.string.map2_link_copied else R.string.map2_open_failed,
            )
            else -> appContext.getString(R.string.map2_canvas_unsaved)
        }
        mapMessage(text)
    }

    /** Show [text] as the canvas's transient message. */
    fun mapMessage(text: String) { onMessage?.invoke(text, null) }

    /** The map's menu and style panel need the canvas's swatches. */
    val mapSwatches: SwatchHost get() = this

    /** The selected node or relation line in viewport pixels, where the map's menu anchors; null for none. */
    val mapMenuRect: Rect?
        get() {
            mapVersion // read so Compose follows it
            if (interaction.mode == CanvasPointerMode.MAP || map.isEditingTitle) return null
            val r = map.selectedRect ?: map.selectedRelationRect ?: return null
            return viewport.contentToViewport(r)
        }

    /** The map's touch, as the canvas hands it over. */
    private val mapInput = object : CanvasMapInput {
        private fun touchPx() = com.xnotes.ui.theme.MinTouchTarget.value * devicePxPerDp

        override fun press(at: Pt, finger: Boolean, eraser: Boolean, tool: Tool, connector: Boolean, fingerDraws: Boolean): Boolean {
            if (editingLabel != null) return false
            // A frozen screenshot handle or frame sits above the map it captures.
            if (tool == Tool.SCREENSHOT && interaction.fingerHitsCapture(at)) return false
            return map.press(at, viewport.zoom, touchPx(), finger, eraser, tool, connector, fingerDraws)
        }
        override fun move(at: Pt) = map.move(at, viewport.zoom)
        override fun release(at: Pt) = map.release(at)
        override fun cancel() = map.cancel()
        override fun otherPress(at: Pt, tool: Tool) {
            if (tool.isStroke && map.inkTarget(at) != null) return
            map.commitTitle()
            map.clearSelection()
        }
        override fun tapBlank(at: Pt, tool: Tool): Boolean = map.tapBlank(at, tool == Tool.MAP)
        override fun inkCuts(at: Pt, tool: Tool) =
            if (!tool.isStroke || wandEnabled) emptyList() else map.inkCuts(at)
    }

    init {
        interaction.mapInput = mapInput
    }

    /**
     * Write a finished stroke into the node it started in, if it started in one; false otherwise.
     * A stroke cut to a node that shows nothing inside it is used up too: it never reaches the canvas.
     */
    private fun writeIntoNode(stroke: Stroke): Boolean {
        if (!stroke.tool.isStroke || stroke.sampleCount == 0) return false
        val node = map.inkTarget(Pt(stroke.xAt(0), stroke.yAt(0))) ?: return false
        return map.writeInk(node, stroke) || !stroke.showsInk()
    }

    /** Everything drawn: the items and the mind maps. */
    private fun drawnBounds(): Rect? {
        val items = document.contentBounds()
        val maps = map.shown.placements.values.fold(null as Rect?) { acc, p -> acc?.union(p.rect) ?: p.rect }
        return if (items == null) maps else if (maps == null) items else items.union(maps)
    }

    /** Where the floating menu sits, or null while a gesture is running or nothing is selected. */
    override var selectionMenuRect: Rect? by mutableStateOf(null)
        private set

    /** Re-anchor the floating menu over the settled selection, or take it away. */
    private fun refreshSelectionMenu() {
        val box = selection.box
        if (box == null || interaction.mode != CanvasPointerMode.IDLE) {
            selectionMenuRect = null
            return
        }
        val bounds = Rect.bounding(box.corners().map { viewport.contentToViewport(it) })
        // Lift the anchor's top clear of the rotate grip, which is drawn its arm plus its own
        // radius above the box. Without this the bar lands on the grip and buries it. The bottom
        // stays put, so the fallback placement below the selection is unchanged.
        val clearance = OverlayTessellator.GRIP_ARM_PX + OverlayTessellator.GRIP_PX / 2.0
        selectionMenuRect = Rect(bounds.x, bounds.y - clearance, bounds.w, bounds.h + clearance)
    }

    override fun dismissSelectionMenu() {
        selectionMenuRect = null
    }


    /** Delete whatever is selected, as one undoable edit. */
    override fun deleteSelection() {
        val items = selection.items
        if (items.isEmpty()) return
        finishSelectionPreviews()
        val command = EraseCanvasItems.capture(document, items)
        document.removeAll(items)
        history.push(command)
        interaction.clearSelection()
        markDirty()
        refresh()
        maybeSwitchBackAfterSelect()
    }

    override fun copySelection() {
        if (selection.isEmpty) return
        copyToClipboard(cut = false)
        maybeSwitchBackAfterSelect()
    }

    /** Put copies of the selection on the item clipboard both panes share; a [cut]'s are spent by the paste that lands them. */
    private fun copyToClipboard(cut: Boolean) {
        ItemClipboard.clip = ItemClipboard.Clip(selection.items.deepCopyAll(textMeasurer), document.dpi, document, cut)
        com.xnotes.map.ui.MapPasteboard.fragment = null
    }

    /** Put the selected node's subtree on the clipboard, as a tree of its own; a [cut] deletes it too. */
    fun copyMapSelection(cut: Boolean) {
        val fragment = map.copySelected() ?: return
        com.xnotes.map.ui.MapPasteboard.fragment = fragment
        ItemClipboard.clip = null
        if (cut) map.deleteSelected()
    }

    override fun cutSelection() {
        if (selection.isEmpty) return
        copyToClipboard(cut = true)
        deleteSelection() // also runs the select tool's switch-back, once
    }

    /** Clone the selection a nudge down and right, and leave the copies selected. */
    override fun duplicateSelection() {
        finishSelectionPreviews()
        if (selection.isEmpty) return
        val clones = selection.items.deepCopyAll(textMeasurer)
        com.xnotes.core.model.Groups.refresh(clones, document.items)
        for (clone in clones) clone.translate(DUPLICATE_NUDGE, DUPLICATE_NUDGE)
        com.xnotes.core.audio.RecordingIds.adopt(clones, document.items, moves = false)
        clones.forEach { it.layerId = document.layers.activeId }
        document.addAll(clones)
        history.push(AddCanvasItems(document, clones))
        selection.select(clones)
        markDirty()
        refresh()
        publishOverlay()
        maybeSwitchBackAfterSelect()
    }

    /**
     * Pin the selection where it is, then put the selection away, since a locked item cannot stay
     * selected. A held finger over it is the only way back, and it offers exactly that.
     */
    override fun lockSelection() {
        if (selection.isEmpty) return
        val items = selection.items.toList()
        for (item in items) item.locked = true
        history.push(LockItems(items, true))
        interaction.clearSelection()
        markDirty()
        refresh()
        publishOverlay()
        maybeSwitchBackAfterSelect()
    }

    override fun unlockItem(item: CanvasItem) {
        if (!item.locked) return
        item.locked = false
        history.push(LockItems(listOf(item), false))
        markDirty()
        refresh()
    }

    /**
     * Paste the clipboard with its top-left at [atContent]; without one, a nudge from where it was
     * copied on this canvas, or centred in the view when it came from elsewhere.
     */
    fun pasteClipboard(atContent: Pt? = null) {
        finishSelectionPreviews()
        if (!document.layers.writable) { onMessage?.invoke(appContext.getString(R.string.layers_not_writable), null); return }
        com.xnotes.map.ui.MapPasteboard.fragment?.let { fragment ->
            val size = fragment.bounds
            val at = atContent ?: viewport.centerContent.let { c -> Pt(c.x - (size?.w ?: 0.0) / 2, c.y - (size?.h ?: 0.0) / 2) }
            if (map.paste(fragment, at)) interaction.clearSelection()
            return
        }
        val clip = ItemClipboard.clip ?: return
        val home = clip.isFrom(document)
        val clones = ItemClipboard.copiesFor(clip, document.dpi, home, textMeasurer)
        var box: Rect? = null
        for (clone in clones) box = box?.union(clone.bounds()) ?: clone.bounds()
        val bounds = box ?: return
        val (dx, dy) = when {
            atContent != null -> atContent.x - bounds.left to atContent.y - bounds.top
            home -> DUPLICATE_NUDGE to DUPLICATE_NUDGE
            else -> viewport.centerContent.let { c -> c.x - bounds.center.x to c.y - bounds.center.y }
        }
        for (clone in clones) clone.translate(dx, dy)
        com.xnotes.core.model.Groups.refresh(clones, document.items)
        com.xnotes.core.audio.RecordingIds.adopt(clones, document.items, moves = clip.cut)
        clones.forEach { it.layerId = document.layers.activeId }
        document.addAll(clones)
        history.push(AddCanvasItems(document, clones))
        if (clip.cut && ItemClipboard.clip === clip) ItemClipboard.clip = null
        selection.select(clones)
        armTool(Tool.SELECT)
        markDirty()
        refresh()
        publishOverlay()
    }

    override val hasClipboardItems: Boolean get() = ItemClipboard.clip != null || com.xnotes.map.ui.MapPasteboard.fragment != null

    // --- long-press paste menu ---

    /** Where a held finger opened the paste menu, or null when no menu is open. */
    override var contextMenu: ContextMenuTarget? by mutableStateOf(null)

    override val clipboardHasImage: Boolean
        get() = com.xnotes.platform.SystemClipboard.hasImage(appContext)

    override fun dismissContextMenu() {
        contextMenu = null
    }

    override fun pasteItemsAt(content: Pt) {
        pasteClipboard(content)
    }

    override fun pasteClipboardImageAt(content: Pt) {
        kotlin.concurrent.thread(name = "xnotes-clip-read", isDaemon = true) {
            val bytes = com.xnotes.platform.SystemClipboard.imageBytes(appContext) ?: return@thread
            mainHandler.post { insertImage(bytes, content) }
        }
    }

    // --- crop: a lone picture cut down to part of itself, for good ---

    override fun canCropSelection(): Boolean = selection.items.singleOrNull() is ImageItem

    override var cropFrame by mutableStateOf<CropFrame?>(null)
        private set

    /** The picture in crop mode, or null outside it. */
    private var cropping: ImageItem? = null

    override fun startCrop() {
        val item = selection.items.singleOrNull() as? ImageItem ?: return
        interaction.clearSelection()
        publishOverlay()
        cropping = item
        val c = viewport.contentToViewport(item.rect.center)
        cropFrame = CropFrame(
            c.x.toFloat(), c.y.toFloat(), (item.rect.w * viewport.zoom).toFloat(), (item.rect.h * viewport.zoom).toFloat(),
            Math.toDegrees(item.angle).toFloat(),
        )
    }

    override fun finishCrop(part: Rect?) {
        val item = cropping ?: return
        cropping = null
        cropFrame = null
        if (part == null || com.xnotes.core.model.ImageCrop.isWhole(part)) return
        val dir = imageDir ?: return
        val image = item.image
        val source = com.xnotes.core.model.ImageCrop.sourceRect(item, image.width, image.height, part)
        decodeExecutor.execute {
            val cut = com.xnotes.platform.ImageCropper.crop(image.file, image.width, image.height, source, dir)
            mainHandler.post {
                if (cut == null || item.image !== image) {
                    if (cut == null) onMessage?.invoke(appContext.getString(R.string.err_crop), null)
                    return@post
                }
                val cmd = com.xnotes.core.infinite.OnCanvas(
                    document,
                    com.xnotes.core.history.ReplaceImage(item, image to item.rect, cut to com.xnotes.core.model.ImageCrop.croppedRect(item, part)),
                    listOf(item),
                )
                cmd.redo()
                history.push(cmd)
                markDirty()
                refresh()
                publishOverlay()
            }
        }
    }

    var rulerVisible by mutableStateOf(false)
        private set
    fun toggleRuler() {
        val ruler = interaction.rulerController.ruler
        ruler.visible = !ruler.visible
        if (ruler.visible && !ruler.initialized) ruler.placeDefault(viewport.widthPx.toDouble(), viewport.heightPx.toDouble(), devicePxPerDp)
        rulerVisible = ruler.visible
        toolOverlay.invalidate()
    }

    private var draftTextBox: ShapeItem? = null
    var screenshotMenu by mutableStateOf<Rect?>(null)
        private set

    /** Borderless labelled rectangles use the existing editable, persisted canvas text geometry. */
    fun insertTextBox(bounds: Rect) {
        if (!document.layers.writable) return
        commitText()
        document.items.asReversed().filterIsInstance<ShapeItem>().firstOrNull {
            it.label != null && it.strokeRgba.a == 0 && it.box.contains(bounds.topLeft) && !it.locked
        }?.let { startLabelEdit(it); return }
        val shape = ShapeItem(com.xnotes.core.shapes.ShapeKind.RECTANGLE, bounds.topLeft,
            Pt(bounds.right, bounds.bottom), Rgba(0, 0, 0, 0), 0.0)
        shape.label = ShapeLabel("", TextStyle(inkColor, textPointSize, textFace), textMeasurer)
        draftTextBox = shape
        startLabelEdit(shape)
    }

    private fun drawToolOverlay(canvas: android.graphics.Canvas) {
        if(referenceLocatorState.isInitialized()) referenceLocator.draw(canvas)
        interaction.rulerController.draw(canvas, devicePxPerDp, viewport.zoom, document.dpi.toDouble(), view.darkAppearance)
        val contentRect = interaction.captureRect ?: return
        val rect = viewport.contentToViewport(contentRect)
        val line = (2 * devicePxPerDp).toFloat()
        val halo = (com.xnotes.core.infinite.OverlayTessellator.HALO_PX).toFloat()
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
        }
        // An opposite-tone edge under the frame, as for every overlay mark, so it reads on black
        // paper and on an imported white PDF alike.
        val dark = view.darkAppearance
        val backColor = if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        val frontColor = if (dark) android.graphics.Color.WHITE else android.graphics.Color.BLACK
        p.color = backColor
        p.strokeWidth = line + 2f * halo
        canvas.drawRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), p)
        p.color = frontColor
        p.strokeWidth = line
        canvas.drawRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), p)
        if (interaction.isScreenshotFrozen) {
            val side = (com.xnotes.canvas.InteractionController.HANDLE_SIZE * devicePxPerDp / 2.0).toFloat()
            val half = side / 2f
            val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.FILL
            }
            for (h in com.xnotes.canvas.ResizeMath.boxHandles(contentRect)) {
                val pt = viewport.contentToViewport(h.content)
                val cx = pt.x.toFloat()
                val cy = pt.y.toFloat()
                fill.color = backColor
                canvas.drawRect(cx - half - halo, cy - half - halo, cx + half + halo, cy + half + halo, fill)
                fill.color = frontColor
                canvas.drawRect(cx - half, cy - half, cx + half, cy + half, fill)
            }
        }
    }

    private fun renderScreenshotBitmap() = interaction.captureRect?.let { rect ->
        runCatching {
            val items = document.layers.ordered(document.items + map.parts).filter { it.paintBounds().intersects(rect) }
            renderRegionBitmap(rect, items.forExport())
        }.getOrNull()
    }

    fun finishScreenshot() {
        interaction.clearCapture()
        switchBackAfterScreenshot()
    }

    fun copyScreenshotAsImage(): Boolean {
        val bmp = renderScreenshotBitmap()
        val ok = bmp != null && com.xnotes.platform.SystemClipboard.putImage(appContext, bmp, "xnotes capture")
        if (ok) finishScreenshot()
        onMessage?.invoke(appContext.getString(if (ok) R.string.image_copied else R.string.err_copy_image), null)
        return ok
    }

    fun exportScreenshotImage(): java.io.File? {
        val file = renderScreenshotBitmap()?.let { com.xnotes.platform.ShareFiles.png(appContext, it, document.title) }
            ?.takeIf { it.length() > 0 }
        if (file == null) onMessage?.invoke(appContext.getString(R.string.err_share_image), null)
        return file
    }

    fun screenshotImageForShare(): java.io.File? = exportScreenshotImage()?.also { finishScreenshot() }

    override fun copySelectionAsImage() {
        val bmp = renderSelectionBitmap()
        val ok = bmp != null && com.xnotes.platform.SystemClipboard.putImage(appContext, bmp, "xnotes selection")
        onMessage?.invoke(appContext.getString(if (ok) R.string.image_copied else R.string.err_copy_image), null)
    }

    override fun selectionImageForShare(): java.io.File? {
        val file = renderSelectionBitmap()?.let { com.xnotes.platform.ShareFiles.png(appContext, it, document.title) }
        if (file == null) onMessage?.invoke(appContext.getString(R.string.err_share_image), null)
        return file
    }

    /**
     * The selected items alone over the canvas's paper and ruling, cut to their bounds, at twice
     * content size with the longest side capped, like the paged Screenshot tool's capture.
     */
    private fun renderSelectionBitmap(): android.graphics.Bitmap? {
        if (selection.isEmpty) return null
        val picked = HashSet(selection.items)
        val items = document.items.filter { it in picked }.forExport()
        val bounds = items.map { it.paintBounds() }.reduceOrNull { a, b -> a.union(b) } ?: return null
        return renderRegionBitmap(bounds, items)
    }

    private fun renderRegionBitmap(bounds: Rect, items: List<CanvasItem>): android.graphics.Bitmap? {
        if (bounds.w <= 0.0 || bounds.h <= 0.0) return null
        val maxDim = 4096.0
        val res = minOf(2.0, maxDim / bounds.w, maxDim / bounds.h)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(
            kotlin.math.ceil(bounds.w * res).toInt().coerceIn(1, maxDim.toInt()),
            kotlin.math.ceil(bounds.h * res).toInt().coerceIn(1, maxDim.toInt()),
        )
        surface.fill(view.paperColor)
        val r = surface.renderer()
        r.scale(res, res)
        r.translate(-bounds.left, -bounds.top)
        val bg = document.background
        if (bg.pattern != com.xnotes.core.model.PagePattern.NONE) {
            val spacing = bg.clampedSpacing
            val period = spacing * com.xnotes.core.infinite.BackgroundPattern.levelMultiplier(spacing, res)
            com.xnotes.core.model.paintPagePattern(r, bg.pattern, bg.patternColor, period, bounds, bounds)
        }
        for (item in items) item.paint(r)
        return surface.bitmap
    }

    // --- groups ---

    override fun canGroupSelection(): Boolean = com.xnotes.core.model.Groups.canGroup(selection.items)

    override fun canUngroupSelection(): Boolean = com.xnotes.core.model.Groups.hasGroup(selection.items)

    override fun groupSelection() {
        if (!canGroupSelection()) return
        history.push(com.xnotes.core.history.Regroup(selection.items, com.xnotes.core.model.Groups.nextId(document.items)).also { it.redo() })
        markDirty()
        refresh()
        publishOverlay()
    }

    override fun ungroupSelection() {
        val grouped = selection.items.filter { it.group != null }
        if (grouped.isEmpty()) return
        history.push(com.xnotes.core.history.Regroup(grouped, null).also { it.redo() })
        markDirty()
        refresh()
        publishOverlay()
    }

    /** Restack the selection. On a flat canvas that is purely a reorder of the item list. */
    override fun arrange(how: com.xnotes.core.model.Arrange) {
        if (selection.isEmpty) return
        val before = document.items.toList()
        val picked = HashSet(selection.items)
        val after = com.xnotes.core.model.arrangeOrder(before, { it in picked }, how) { it.paintBounds() }
        if (!com.xnotes.core.infinite.sameOrder(before, after)) {
            document.replaceAll(after)
            history.push(ReplaceCanvasItems(document, before, after))
            markDirty()
            refresh()
            publishOverlay()
        }
        maybeSwitchBackAfterSelect()
    }

    override fun selectionStyles(): List<DrawStyle> = selection.items.mapNotNull { DrawStyle.of(it) }

    override fun selectionFills(): List<Rgba> = selection.items.mapNotNull { (it as? ShapeItem)?.fillRgba }

    override fun refillSelection(color: Rgba?, preview: Boolean) {
        val shapes = selection.items.mapNotNull { (it as? ShapeItem)?.takeIf { s -> s.fillRgba != null } }
        if (shapes.isEmpty()) {
            if (!preview) finishSelectionPreviews()
            return
        }
        val baseline = refillBaseline ?: shapes.associateWith { it.fillRgba }
        refillBaseline = if (preview) baseline else null
        com.xnotes.core.history.RefillShapes(com.xnotes.core.history.RefillShapes.of(shapes, color)).redo()
        document.itemsChanged(shapes)
        if (!preview) {
            val entries = baseline.mapNotNull { (s, before) ->
                s.fillRgba.takeIf { it != before }?.let { com.xnotes.core.history.RefillShapes.Entry(s, before, it) }
            }
            if (entries.isNotEmpty()) history.push(OnCanvas(document, com.xnotes.core.history.RefillShapes(entries), entries.map { it.shape }))
            color?.let { onColorRemembered?.invoke(it) }
        }
        markDirty()
        refresh()
        publishOverlay()
        onContentTransactionChanged?.invoke()
    }

    /** The fills as a refill preview found them, so its settling call records them as one step. */
    private var refillBaseline: Map<ShapeItem, Rgba?>? = null

    override fun selectionTapePattern(): com.xnotes.core.model.TapePattern? =
        selection.items.firstNotNullOfOrNull { (it as? TapeItem)?.pattern }

    override fun setSelectionTapePattern(pattern: com.xnotes.core.model.TapePattern) {
        val tapes = selection.items.filterIsInstance<TapeItem>()
        val entries = com.xnotes.core.history.RepatternTape.of(tapes, pattern)
        if (entries.isEmpty()) return
        val command = com.xnotes.core.history.RepatternTape(entries)
        command.redo()
        document.itemsChanged(entries.map { it.tape })
        history.push(OnCanvas(document, command, entries.map { it.tape }))
        markDirty()
        refresh()
        publishOverlay()
    }

    override fun selectionCount(): ShapeCount? = ShapeCount.of(selection.items.singleOrNull() as? ShapeItem)

    override fun canLabelSelection(): Boolean = (selection.items.singleOrNull() as? Labelled)?.let { it.takesLabel && !it.locked } == true

    override fun canRerouteSelection(): Boolean =
        selection.loneConnector?.let { !it.locked && (it.routing.orthogonal || it.waypoints.isNotEmpty()) } == true

    override fun rerouteSelection() {
        val c = selection.loneConnector ?: return
        val follow = selection.followOf(listOf(c), rigid = false, pin = false)
        val before = c.snapshotGeometry()
        val margin = InfiniteInteraction.ROUTE_MARGIN_DP * devicePxPerDp / viewport.zoom
        com.xnotes.core.model.Glue.reroute(c, document.itemsIn(com.xnotes.core.model.Glue.routeArea(c.start.at, c.end.at, margin)), margin)
        follow.follow(com.xnotes.core.geometry.Affine.IDENTITY)
        val changed = listOf<CanvasItem>(c) + follow.items
        document.itemsChanged(changed)
        history.push(selection.commandFor(changed, listOf(before) + follow.startSnapshots))
        selection.refreshBox()
        markDirty()
        refresh()
        publishOverlay()
    }

    override fun canMirrorSelection(): Boolean = !selection.isEmpty && selection.items.all { it.mirrorable }

    override fun mirrorSelection(upsideDown: Boolean) {
        if (!canMirrorSelection()) return
        selection.mirror(upsideDown)?.let { history.push(it) }
        markDirty()
        refresh()
        publishOverlay()
    }

    override fun labelSelection() {
        val shape = selection.items.singleOrNull() as? Labelled ?: return
        if (shape.takesLabel && !shape.locked) startLabelEdit(shape)
    }

    // --- shape labels, typed in the overlay a note's text boxes use ---

    /** The shape or connector whose label is open in the overlay, and that label as it was before. */
    private var editingLabel: Labelled? = null
    private var labelBefore: ShapeLabel? = null

    /** Where the overlay sits while a label is open, or null. */
    var editingField by mutableStateOf<com.xnotes.canvas.EditingField?>(null)
        private set

    override var textBar by mutableStateOf<com.xnotes.canvas.TextBar?>(null)
        private set

    /** The type a new label starts in, following the last one styled. */
    private var textFace: FontFace = TextItem.DEFAULT_FACE
    private var textPointSize: Double = TextItem.DEFAULT_POINT_SIZE

    /** A double tap on an unselected shape that takes a label types it, with the tools a note allows. */
    private fun onDoubleTap(vp: com.xnotes.core.geometry.Pt, toolType: Int, selectedBefore: Set<CanvasItem>) {
        if (editingLabel != null) return
        interaction.labelTargetAt(vp, toolType, selectedBefore)?.let { startLabelEdit(it) }
    }

    /**
     * Open the overlay on [shape]'s label, giving it one in the text box defaults if it has none.
     * The shape is meshed without its words while the field shows them.
     */
    private fun startLabelEdit(shape: Labelled) {
        commitText()
        interaction.clearSelection()
        editingLabel = shape
        labelBefore = shape.label
        val l = shape.label ?: ShapeLabel("", ShapeLabel.styleFor(shape, textPointSize, textFace), textMeasurer).also { shape.label = it }
        textFace = l.style.face
        textPointSize = l.style.pointSize
        shape.labelHidden = true
        document.itemChanged(shape)
        refreshField()
        view.publish()
    }

    override fun updateEditingText(text: String) {
        val shape = editingLabel ?: return
        shape.label = shape.label?.withText(text)
        document.itemChanged(shape)
        refreshField()
        onContentTransactionChanged?.invoke()
    }

    override fun panWhileEditing(dxFinger: Float, dyFinger: Float) {
        cancelReferenceLocation()
        if (editingLabel == null) return
        viewport.panByViewport(dxFinger.toDouble(), dyFinger.toDouble())
        onViewChanged()
        view.publish()
    }

    override fun setTextFace(face: FontFace) {
        textFace = face
        restyleLabel { it.copy(face = face) }
    }

    override fun setTextPointSize(size: Double) {
        val s = size.coerceIn(InteractionController.TEXT_MIN_PT, InteractionController.TEXT_MAX_PT)
        textPointSize = s
        restyleLabel { it.copy(pointSize = s) }
    }

    /** Restyle the open label; the whole edit is one undo step, taken when it ends. */
    private fun restyleLabel(change: (TextStyle) -> TextStyle) {
        val shape = editingLabel ?: return
        val l = shape.label ?: return
        shape.label = l.withStyle(change(l.style))
        document.itemChanged(shape)
        refreshField()
        onContentTransactionChanged?.invoke()
    }

    /** End the label edit with its current (or [text]) words: blank clears the label; any change is one undo step. */
    override fun commitText(text: String?) =
        try { finishLabelEdit(text) } finally { onContentTransactionChanged?.invoke() }

    private fun finishLabelEdit(text: String?) {
        val shape = editingLabel ?: return
        text?.let { t -> shape.label = shape.label?.withText(t) }
        val before = labelBefore
        val after = shape.label?.takeIf { it.text.isNotBlank() }
        shape.label = after
        shape.labelHidden = false
        editingLabel = null
        labelBefore = null
        editingField = null
        textBar = null
        if (draftTextBox === shape) {
            draftTextBox = null
            if (after != null) commitItem(shape) else { scene.remove(shape); view.publish() }
            return
        }
        document.itemChanged(shape)
        val changed = if (after == null) before != null else !after.sameAs(before)
        if (changed) {
            history.push(OnCanvas(document, EditLabel(shape, before, after), listOf(shape)))
            markDirty()
            refresh()
        }
        view.publish()
    }

    /** Put the overlay back over the open label after its text, its style or the view moved. */
    private fun refreshField() {
        val shape = editingLabel
        val l = shape?.label
        val r = shape?.labelFrame()
        if (shape == null || l == null || r == null) {
            editingField = null
            textBar = null
            return
        }
        val topLeft = viewport.contentToViewport(shape.labelToPage(r.topLeft))
        val f = com.xnotes.canvas.EditingField(
            x = topLeft.x,
            y = topLeft.y,
            width = r.w,
            height = r.h,
            fontPx = l.style.pointSize * com.xnotes.platform.AndroidText.POINTS_TO_PX,
            zoom = viewport.zoom,
            face = l.style.face,
            rgba = l.style.rgba,
            text = l.text,
            rotation = Math.toDegrees(shape.labelTurn),
            centred = true,
        )
        editingField = f
        textBar = com.xnotes.canvas.TextBar(f.screenBounds(), l.style.face, l.style.pointSize, editing = true)
    }

    override fun setSelectionCount(n: Int) {
        val shape = (selection.items.singleOrNull() as? ShapeItem) ?: return
        val range = shape.shape.nRange ?: return
        val next = n.coerceIn(range.first, range.last)
        if (next == shape.n) return
        // What is glued to it follows the points that moved.
        val follow = selection.followOf(listOf(shape), rigid = false, pin = false)
        val before = shape.snapshotGeometry()
        shape.n = next
        follow.follow(com.xnotes.core.geometry.Affine.IDENTITY)
        val changed = listOf<CanvasItem>(shape) + follow.items
        document.itemsChanged(changed)
        history.push(selection.commandFor(changed, listOf(before) + follow.startSnapshots))
        selection.refreshBox()
        markDirty()
        refresh()
        publishOverlay()
    }

    /** Styles held from the first restyle preview, so a slider drag undoes in one step. */
    private var restyleBaseline: MutableMap<CanvasItem, DrawStyle>? = null

    /** Keep the preview as shown and record it once; never apply an outline-matching fill. */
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
        if (fillEntries.isNotEmpty()) history.push(OnCanvas(document,
            com.xnotes.core.history.RefillShapes(fillEntries), fillEntries.map { it.shape }))
        if (styleEntries.isNotEmpty()) history.push(OnCanvas(document,
            RestyleItems(styleEntries), styleEntries.map { it.item }))
        if (fillEntries.isNotEmpty() || styleEntries.isNotEmpty()) {
            markDirty()
            refresh()
        }
        if (fill != null || styles != null) onContentTransactionChanged?.invoke()
    }

    private fun settleRetiredSelectionPreviews() {
        if (restyleBaseline == null && refillBaseline == null) return
        val current = selection.items.toHashSet()
        if (restyleBaseline?.keys?.any { it !in current } == true || refillBaseline?.keys?.any { it !in current } == true) {
            finishSelectionPreviews()
        }
    }

    /**
     * Recolour and/or re-thicken the selected strokes and shapes, with the same preview/commit
     * contract the paged editor uses. The command is wrapped in [OnCanvas] so undo and redo re-file
     * the index and re-mesh through exactly the path the edit did.
     */
    override fun restyleSelection(color: Rgba?, width: Double?, preview: Boolean) {
        if (selection.isEmpty) {
            if (!preview) finishSelectionPreviews()
            return
        }
        val baseline = restyleBaseline ?: HashMap<CanvasItem, DrawStyle>().also { map ->
            for (item in selection.items) DrawStyle.of(item)?.let { map[item] = it }
        }
        restyleBaseline = if (preview) baseline else null
        if (color != null || width != null) {
            for (item in selection.items) {
                val current = DrawStyle.of(item) ?: continue
                DrawStyle(color ?: current.color, width ?: current.width).applyTo(item)
            }
            document.itemsChanged(selection.items)
        }
        if (!preview) {
            val entries = baseline.mapNotNull { (item, before) ->
                DrawStyle.of(item)?.takeIf { it != before }?.let { RestyleItems.Entry(item, before, it) }
            }
            if (entries.isNotEmpty()) {
                history.push(OnCanvas(document, RestyleItems(entries), entries.map { it.item }))
            }
            color?.let { onColorRemembered?.invoke(it) }
        }
        markDirty()
        refresh()
        publishOverlay()
        onContentTransactionChanged?.invoke()
    }

    /** Focus transfer updates drawing defaults without restyling an existing selected label. */
    fun useWorkspaceInk(index: Int, color: Rgba) {
        activeColorIndex = index
        inkColor = color
    }

    fun armInkColor(color: Rgba) {
        inkColor = color
        restyleLabel { it.copy(rgba = color) }
    }

    /** Arm swatch [index], the same way the paged toolbar picks its ink; an open label takes it too. */
    fun pickColor(index: Int) {
        if (index !in toolbarColors.indices) return
        activeColorIndex = index
        inkColor = toolbarColors[index]
        restyleLabel { it.copy(rgba = toolbarColors[index]) }
        onToolStyleChanged?.invoke()
    }

    /** The host turned light or dark: its other swatches, the same slot armed, so the ink becomes that slot's colour. */
    fun adoptSwatches(colors: List<Rgba>) {
        toolbarColors = colors
        colors.getOrNull(activeColorIndex)?.let { inkColor = it }
    }

    fun setToolConfig(forTool: Tool, config: ToolConfig) {
        toolConfigs[forTool] = config
    }

    fun armShapeConfig(config: ShapeConfig) {
        shapeConfig = config
    }

    fun configFor(forTool: Tool): ToolConfig {
        val base = toolConfigs.getOrPut(forTool) { ToolDefaults.configFor(forTool) }
        // A tool with a colour override always draws in its own colour; the rest follow the
        // toolbar's active ink.
        return base.copy(rgba = base.colorOverride ?: inkColor)
    }

    /**
     * The stored style for [tool], without the ink colour folded in. The popups edit this, and it
     * is what gets persisted, so a pen tuned here is the same pen on a note.
     */
    override fun toolConfig(tool: Tool): ToolConfig =
        toolConfigs.getOrPut(tool) { ToolDefaults.configFor(tool) }

    override fun updateToolConfig(tool: Tool, config: ToolConfig) {
        toolConfigs[tool] = config
        onToolStyleChanged?.invoke()
    }

    override val hostShapeConfig: ShapeConfig get() = shapeConfig

    /** Peel [tape] back, or cover it again: the mesh changes, the history and the file do not. */
    private fun peelTape(tape: TapeItem) {
        tape.peeled = !tape.peeled
        document.itemsChanged(listOf(tape))
        requestRender()
    }

    override fun setAllTapePeeled(peeled: Boolean) {
        val turned = document.editableItems.filter { it is TapeItem && it.peeled != peeled }
        if (turned.isEmpty()) return
        for (t in turned) (t as TapeItem).peeled = peeled
        // Peeling is a look, not an edit: the meshes change, the history and the file do not.
        document.itemsChanged(turned)
        requestRender()
    }

    override fun updateShapeConfig(config: ShapeConfig) {
        val marked = interaction.connecting
        shapeConfig = config
        onToolStyleChanged?.invoke()
        if (marked != interaction.connecting) publishOverlay()
    }

    override val hostToolbarColors: List<Rgba> get() = toolbarColors
    override val hostActiveColorIndex: Int get() = activeColorIndex
    override val hostRecentColors: List<Rgba> get() = recentsWith(recentColors, toolbarColors)
    override val hostPaperColor: Rgba get() = view.paperColor
    override val hostZoom: Double get() = viewport.zoom

    /**
     * Recolour a swatch from the picker. The swatches belong to the host, which owns the settings
     * file, so the change is reported rather than only kept here: a colour mixed on the canvas is
     * the same colour on a note, and it is still there next launch.
     */
    override fun setSwatchColor(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        pickColor(index)
        onSwatchColorChanged?.invoke(index, color)
    }

    override fun rememberSwatchColor(index: Int) {
        toolbarColors.getOrNull(index)?.let { onColorRemembered?.invoke(it) }
    }

    // --- colour drop ---

    /** Where a colour drag looks for areas, fixed for the drag: the screen and a margin round it, and what lies there. */
    private var dropWindow: Rect? = null
    private var dropItems: List<CanvasItem> = emptyList()

    private val colorDropper = ColorDropper(object : DropSurface {
        override fun beginDrop() {
            if (editingLabel != null) commitText()
            interaction.clearSelection()
            val seen = viewport.visibleContentRect()
            val window = seen.outset(maxOf(seen.w, seen.h) * DROP_MARGIN)
            dropWindow = window
            dropItems = document.itemsIn(window).filter(document.layers::editable)
        }

        override fun spotAt(view: Pt): DropSpot? {
            val window = dropWindow ?: return null
            if (view.x < 0.0 || view.y < 0.0 || view.x >= this@InfiniteEditor.view.width || view.y >= this@InfiniteEditor.view.height) return null
            val zoom = viewport.zoom
            val grid = FillGrid.fitting(window, zoom, DROP_CELL_BUDGET)
            return DropSpot(
                frame = 0,
                key = window,
                at = viewport.viewportToContent(view),
                items = dropItems,
                grid = grid,
                reach = DROP_REACH_DP * devicePxPerDp / zoom,
                smallHole = (DROP_SMALL_HOLE_MM / 25.4 * appContext.resources.displayMetrics.xdpi / zoom * grid.scale).toInt(),
            )
        }

        override fun applyDrop(spot: DropSpot, action: DropAction, color: Rgba) = applyColorDrop(action, color)

        override fun viewInWindow(): Offset {
            val at = IntArray(2).also { view.getLocationInWindow(it) }
            return Offset(at[0].toFloat(), at[1].toFloat())
        }

        override val measurer: TextMeasurer get() = textMeasurer
    })

    override val colorDrag: ColorDrag? get() = colorDropper.drag

    override fun beginColorDrag(color: Rgba, window: Offset) = colorDropper.begin(color, window)

    override fun moveColorDrag(window: Offset) = colorDropper.move(window)

    override fun endColorDrag(window: Offset) = colorDropper.end(window)

    override fun cancelColorDrag() = colorDropper.cancel()

    override fun canvasInWindow(): androidx.compose.ui.geometry.Rect {
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        return androidx.compose.ui.geometry.Rect(at[0].toFloat(), at[1].toFloat(), (at[0] + view.width).toFloat(), (at[1] + view.height).toFloat())
    }

    override fun enterDropFrame(r: Renderer, frame: Int) {
        r.scale(viewport.zoom, viewport.zoom)
        r.translate(-viewport.scrollX, -viewport.scrollY)
    }

    /** Fired with a short message for the user, such as why a drop did nothing. */
    var onSay: ((String) -> Unit)? = null

    /** Carry out a colour drop as one undo step, or say why nothing happened. */
    private fun applyColorDrop(action: DropAction, color: Rgba) {
        val command: Command = when (action) {
            is DropAction.Recolour -> {
                val item = action.item.takeIf { document.containsRef(it) } ?: return
                val before = DrawStyle.of(item) ?: return
                OnCanvas(document, RestyleItems(listOf(RestyleItems.Entry(item, before, before.copy(color = color)))), listOf(item))
            }
            is DropAction.FillShape -> refillCommand(action.shape, color) ?: return
            is DropAction.Refill -> refillCommand(action.fill, color) ?: return
            is DropAction.AddFill -> {
                val gone = action.replaced.filter { document.containsRef(it) }
                val after = document.items.filter { item -> gone.none { it === item } }
                // A canvas has no typed text, but its fills keep to the bottom just as a page's do.
                val at = action.above?.let { a -> after.indexOfFirst { it === a } + 1 }?.takeIf { it > 0 }
                    ?: PageLayers.underText(after)
                val insert = InsertCanvasItem(document, action.fill, at)
                if (gone.isEmpty()) insert else CompositeCommand(listOf(EraseCanvasItems.capture(document, gone), insert))
            }
            DropAction.NotClosed -> {
                onSay?.invoke(appContext.getString(R.string.colour_drop_not_closed))
                return
            }
            DropAction.None -> return
        }
        command.redo()
        history.push(command)
        markDirty()
        refresh()
        publishOverlay()
    }

    /** The edit that gives [shape] the dropped [color] as its fill, or null when it is no longer on the canvas. */
    private fun refillCommand(shape: ShapeItem, color: Rgba): Command? {
        if (!document.containsRef(shape)) return null
        val refill = RefillShapes(listOf(ColorDrop.refill(shape, color)))
        return OnCanvas(document, refill, listOf(shape))
    }

    override val hostToolbarColorCount: Int get() = toolbarColorCount

    /** Recolour a swatch from a fill row's picker without arming it, reported like any recolour. */
    override fun recolorSwatch(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        if (index == activeColorIndex) inkColor = color
        onSwatchRecolored?.invoke(index, color)
    }

    /** Fired when a fill row recoloured a swatch without arming it, so the host keeps the same set. */
    var onSwatchRecolored: ((Int, Rgba) -> Unit)? = null

    /** Fired when a swatch was recoloured here, so the host can adopt it and persist it. */
    var onSwatchColorChanged: ((Int, Rgba) -> Unit)? = null

    /** Fired when the picker closed on a colour, so the host can keep it among its recents. */
    var onColorRemembered: ((Rgba) -> Unit)? = null

    /** The toolbar's swatches and recents, handed over by the host so both surfaces share them. */
    var toolbarColors by mutableStateOf(InkPalette.dark)
    var activeColorIndex by mutableStateOf(0)
    /** Observable preview policy; raw toolbar colours remain the saved drawing colours. */
    var toolbarLightBlackInk by mutableStateOf(false)
        private set
    var recentColors by mutableStateOf<List<Rgba>>(emptyList())
    var toolbarColorCount by mutableStateOf(5)

    /** How this bar is arranged, handed over by the host, which owns the settings file. */
    var toolbarLayout by mutableStateOf(com.xnotes.core.tools.ToolbarLayout.CANVAS_DEFAULT)

    /** Fired when a tool's style changed here, so the host can persist it. */
    var onToolStyleChanged: (() -> Unit)? = null

    /** The saved background new canvases start with (null ⇒ app built-ins), fed by the host. */
    var newCanvasBackground by mutableStateOf<CanvasBackground?>(null)

    /** Fired when the styles popup saved (or cleared) that background, so the host can persist it. */
    var onSaveNewCanvasBackground: ((CanvasBackground?) -> Unit)? = null

    /** The colour circles the styles popup offers, kept in the host's settings. */
    lateinit var swatchStore: SwatchStore

    /** Save (or, passing null, forget) the background new canvases start with. */
    fun saveNewCanvasBackground(background: CanvasBackground?) {
        if (newCanvasBackground == background) return
        newCanvasBackground = background
        onSaveNewCanvasBackground?.invoke(background)
    }

    /** Latch a stylus side button that arrived as a key event, so the pen behaves as on a note. */
    fun onStylusButtonKey(keyCode: Int, down: Boolean): Boolean =
        interaction.onStylusButtonKey(keyCode, down)

    // --- drawing ---

    /** The stroke whose settled runs are already in the scene's wet buffer, by identity. */
    private var wetOwner: Stroke? = null

    /** Ribbon points of [wetOwner] already meshed into it, and the arc those points spent. */
    private var wetMeshed = 0
    private var wetArc = 0.0

    /** Whether this stroke is being painted into the front buffer rather than into the scene. */
    private var frontInk = false

    /** Points a run holds, which differs between the two paths. */
    private var runPoints = WET_RUN_POINTS

    /** Whether this stroke's route has been chosen; it needs one meshed tail to look at. */
    private var frontDecided = false

    /**
     * Committed strokes whose triangles are waiting for the front buffer to go opaque.
     *
     * More than one when strokes joined each other on the pad, which is what a hand quicker than
     * the handover produces.
     */
    private var heldItems: List<CanvasItem> = emptyList()

    /** Bumped by anything that outdates a handover in flight, so a stale capture cannot land. */
    @Volatile
    private var handoffGen = 0

    /**
     * Whether ink given back to the scene is still only in its buffers and not yet on the glass.
     *
     * Being handed over is not the same as being shown, and a wipe inside that window is a blink.
     */
    private var awaitingPublish = false

    /** Completions belonging to a retired canvas cannot clear the replacement's pending ink. */
    private var surfaceAttachGeneration = 0

    /** The tail as it was last meshed, which a stroke joining this one has to settle first. */
    private var wetTail: List<MeshPart> = emptyList()

    /** [wetTail] of the stroke just committed, waiting for a joiner or for the handover. */
    private var handoverTail: List<MeshPart> = emptyList()

    private val mainHandler = android.os.Handler(appContext.mainLooper)

    /**
     * Hand the stroke under the pen to the scene, in two pieces where the pen allows it.
     *
     * Re-meshing and re-uploading the whole ribbon on every sample makes a frame cost what the
     * stroke has already laid down, so a long one falls behind the hand. Instead the run that has
     * stopped moving is uploaded once, [WET_RUN_POINTS] at a time and never again, and only the
     * few points still in play are rebuilt each frame. The two runs overlap by a point so the quad
     * bridging them belongs to the later one and no gap can open on the join.
     *
     * Ink the runs cannot simply be laid over each other — neon, whose halos would compound where
     * they meet, and the highlighter, which is composited at its own alpha — is meshed whole, as
     * are the taper pen and the straight-line tools, which have no settled run to speak of.
     */
    private fun publishWetStroke(stroke: Stroke?) {
        // Pen back down under the wand: the held batch goes solid again, so a long stroke cannot
        // outlive a fade that had already started.
        if (wandEnabled && stroke != null && stroke !== wandLive) {
            wandLive = stroke
            solidifyFading()
        }
        if (stroke == null) {
            endFrontInk()
            forgetWetStroke()
            scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
            return
        }
        val ribbon = stroke.wetRibbon
        if (ribbon == null || !stroke.wetCacheable) {
            endFrontInk()
            forgetWetStroke()
            val meshed = ItemMesher.mesh(stroke) ?: return
            // Every run, not just the first: a neon stroke is a halo, a lit body and a white core,
            // and keeping only one of them left the wet stroke invisible until the pen lifted.
            scene.setWetParts(meshed.parts, meshed.bounds)
            return
        }
        if (wetOwner !== stroke) {
            endFrontInk()
            forgetWetStroke()
            wetOwner = stroke
            scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
            frontDecided = false
            runPoints = WET_RUN_POINTS
        }
        val bounds = stroke.paintBounds()
        val settled = ribbon.settledCount
        if (settled - wetMeshed >= runPoints) {
            val from = (wetMeshed - 1).coerceAtLeast(0)
            ItemMesher.meshRun(stroke, ribbon, from, settled - from, wetArc)?.let {
                if (frontInk) pad.appendRun(listOf(it)) else scene.appendWetRun(listOf(it), bounds)
            }
            for (k in from + 1 until settled) {
                wetArc += kotlin.math.hypot(ribbon.cx(k) - ribbon.cx(k - 1), ribbon.cy(k) - ribbon.cy(k - 1))
            }
            wetMeshed = settled
        }
        val tailFrom = (wetMeshed - 1).coerceAtLeast(0)
        val tail = ItemMesher.meshRun(stroke, ribbon, tailFrom, ribbon.pointCount - tailFrom, wetArc)
        val parts = if (tail == null) emptyList() else listOf(tail)
        if (!frontDecided) decideFrontInk(stroke, parts)
        wetTail = parts
        if (frontInk) pad.setTail(parts) else scene.setWetTail(parts, bounds)
    }

    /**
     * Whether this stroke can go on the front buffer, decided from what it meshes to rather than
     * from the tool.
     *
     * The pad has no copy of what is under it, so anything that composites against the page cannot
     * live there: a stencilled translucent pass, or a halo. Plain triangles can, and that is what
     * a pen and a pencil are.
     */
    private fun decideFrontInk(stroke: Stroke, parts: List<MeshPart>) {
        pad.lightBlackInk = view.lightBlackInk
        frontDecided = true
        // Turned off for this device, so there is no pad to consult and nothing to time against it.
        if (!pad.frontBuffering || document.layers.entries.size > 1) return
        if (parts.isEmpty() || parts.any { it.pass != InkPass.OPAQUE }) return
        if (joinFrontInk()) return
        // Nothing joined, so the pad has to be wiped for this stroke, and whatever it was showing
        // has to be on the glass first. Being handed over is not that: the scene has the triangles,
        // but the frame carrying them may still be out, and a handover a moment ago is exactly the
        // case where it is.
        if (heldItems.isNotEmpty() || awaitingPublish) return waitToStartFrontInk(stroke)
        takePad(stroke)
    }

    /**
     * Lay this stroke over the ones the pad is still holding, on the same view.
     *
     * A hand that comes back down inside the handover is quicker than the handover is, and wiping
     * the pad for it would take ink off the glass that the canvas has not drawn yet. The pad keeps
     * every pixel instead; only the tail changes hands, and it is settled into a run first because
     * this stroke's own tail replaces it. One handover at the end covers every stroke in the run.
     */
    private fun joinFrontInk(): Boolean {
        if (heldItems.isEmpty() || !roomToJoin()) return false
        if (!pad.extendStroke(viewport.scrollX, viewport.scrollY, viewport.zoom)) return false
        // The capture the last stroke started is of a box this one is about to grow past.
        handoffGen++
        if (handoverTail.isNotEmpty()) pad.appendRun(handoverTail)
        handoverTail = emptyList()
        pad.setTail(emptyList())
        frontInk = true
        runPoints = FRONT_RUN_POINTS
        view.setUnbufferedStylus(true)
        return true
    }

    /**
     * Whether the pad may grow any further.
     *
     * The handover ends with an opaque copy of the canvas under the whole run, and the canvas is
     * frozen behind it for a few refreshes. A sliver of it is invisible; most of the screen is not.
     */
    private fun roomToJoin(): Boolean {
        val box = pad.strokeBox() ?: return true
        val seen = view.width.toLong() * view.height
        return seen <= 0L || box.width().toLong() * box.height() * 2 <= seen
    }

    /**
     * Take the pad once the canvas has published the ink it was showing.
     *
     * The canvas has to have published the last stroke, and then the pad has to come *down*: a
     * committed frame is only queued, and a wipe of a front buffer is on the glass at the next
     * scanout whatever the canvas has queued, so wiping on the commit still drops the stroke for the
     * refresh in between. Hiding is a transaction, latched like a buffer, so both layers change in
     * one composite. The stroke goes into the scene's wet buffer until then, as every stroke does
     * before it is decided, and is taken back out when the pad takes over.
     */
    private fun waitToStartFrontInk(stroke: Stroke) {
        settleHeld()
        val gen = handoffGen
        view.publishThen {
            mainHandler.post {
                // A moved generation means another stroke has taken the pad and is answerable for it.
                if (gen == handoffGen) takePad(stroke)
            }
        }
    }

    /**
     * Take the pad, once it is down.
     *
     * Never by clearing it where it stands. A wipe of a front buffer is on the glass at the next
     * scanout whatever the canvas has queued, and a frame the canvas has *committed* is only queued:
     * it is latched a vsync later. So a wipe timed against a commit still drops whatever the pad was
     * showing for the refresh in between, which is the blink. Hiding is a transaction, latched like
     * a buffer, so both layers change in one composite; only then are the pixels this stroke's.
     */
    private fun takePad(stroke: Stroke) {
        // Already down, which is every stroke that starts after any sort of pause: take it here so
        // the caller's own publish is the first one, rather than re-entering it.
        if (!pad.showing) {
            startFrontInk()
            return
        }
        val gen = handoffGen
        pad.standDown {
            if (gen != handoffGen) return@standDown
            if (wetOwner !== stroke || !startFrontInk()) return@standDown pad.release()
            // Out of the scene's wet buffer and onto the pad, in that order.
            wetMeshed = 0
            wetArc = 0.0
            scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
            publishWetStroke(stroke)
            view.publish()
        }
    }

    /** Give the held strokes to the scene, leaving the pad alone, and outdate any capture for them. */
    private fun settleHeld(): Boolean {
        handoffGen++
        val items = heldItems
        if (items.isEmpty()) return false
        heldItems = emptyList()
        handoverTail = emptyList()
        // One erased while it was held (a scribble over ink still on the pad) must not come back.
        for (item in items) if (document.holds(item)) pushItem(item)
        // Every handover tracks its own publication, whichever path settled: what the caller does
        // next is not what says when these triangles reached the glass.
        awaitingPublish = true
        val surfaceGeneration = surfaceAttachGeneration
        view.publishThen {
            mainHandler.post {
                if (surfaceGeneration == surfaceAttachGeneration) awaitingPublish = false
            }
        }
        return true
    }

    /** Return all pad-owned ink before retiring a surface, including an unfinished live stroke. */
    private fun recoverSurfaceInk() {
        endFrontInk()
        settleHeld()
        val stroke = wetOwner ?: return
        // The old pad may have contained the settled runs. Rebuild the whole wet stroke in the
        // ordinary scene, without cancelling input or attempting to take the new pad mid-stroke.
        wetMeshed = 0
        wetArc = 0.0
        runPoints = WET_RUN_POINTS
        frontDecided = true
        scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
        publishWetStroke(stroke)
        view.publish()
    }

    private fun startFrontInk(): Boolean {
        frontInk = pad.beginStroke(viewport.scrollX, viewport.scrollY, viewport.zoom, view.msaaSamples)
        if (!frontInk) return false
        // A shorter run on the front buffer, because there the tail is what a present has to clear
        // and rebuild, and its extent is the size of everything that present does.
        runPoints = FRONT_RUN_POINTS
        view.setUnbufferedStylus(true)
        return true
    }

    /** Give the ink back with nothing to hand over, for a stroke that was abandoned. */
    private fun endFrontInk() {
        if (!frontInk) return
        frontInk = false
        // Strokes that joined this one are still the pad's, and the pad is about to be wiped.
        settleHeld()
        view.setUnbufferedStylus(false)
        pad.endStroke()
    }

    private fun forgetWetStroke() {
        wetOwner = null
        wetMeshed = 0
        wetArc = 0.0
        wetTail = emptyList()
    }

    /**
     * Rebuild the chrome drawn over the content: the selection box and handles, or whichever
     * marquee a drag is sweeping out. It goes through the same transient buffer the wet stroke
     * uses, since inking and selecting can never happen at once.
     */
    private var layeredShapePreview = false

    private fun publishOverlay() {
        hasSelection = !selection.isEmpty
        refreshSelectionMenu()
        val accent = palette?.accent ?: InkPalette.DEFAULT
        val zoom = viewport.zoom
        // A lasso drag owns the buffer on its own: it clears the selection when it starts and no
        // marquee can be out at the same time, so nothing else needs a place in the same publish.
        if (publishLasso(zoom, accent)) return
        lassoSettled = 0
        val parts = ArrayList<MeshPart>(3)
        var bounds: Rect? = null
        // A shape or connector being drawn sits under the chrome, in the same buffer.
        pendingItem?.let { item ->
            ItemMesher.mesh(item)?.let { m ->
                if (document.layers.entries.size > 1) {
                    scene.setWetParts(m.parts, m.bounds)
                    layeredShapePreview = true
                } else {
                    parts += m.parts
                    bounds = m.bounds
                }
            }
        }
        if (pendingItem == null && layeredShapePreview) {
            scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
            layeredShapePreview = false
        }
        if (interaction.marking) {
            val marks = interaction.connectionMarks()
            val hot = interaction.connectHot
            parts += OverlayTessellator.connectionMarks(marks, hot, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE)
            val pad = OverlayTessellator.HOT_PX / zoom
            for (p in marks + hot) bounds = (bounds ?: Rect(p.x, p.y, 0.0, 0.0)).union(Rect(p.x - pad, p.y - pad, 2 * pad, 2 * pad))
        }
        interaction.bandRect?.let {
            parts += OverlayTessellator.band(it, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE, devicePxPerDp)
            bounds = it.outset(4.0 / zoom)
        }
        val margin = OverlayTessellator.FRAME_MARGIN_PX / zoom
        interaction.connectorChrome()?.let { cc ->
            parts += OverlayTessellator.connectorChrome(cc.ends, cc.segments, cc.waypoints, cc.midpoints, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE)
            val pad = OverlayTessellator.END_PX / zoom
            for (p in cc.ends.map { it.first } + cc.segments + cc.waypoints + cc.midpoints) {
                bounds = (bounds ?: Rect(p.x, p.y, 0.0, 0.0)).union(Rect(p.x - pad, p.y - pad, 2 * pad, 2 * pad))
            }
        }
        selection.chromeBox(margin)?.let { box ->
            // A lone shape also shows the dots that edit its points, except while a drag carries it.
            val shape = (selection.items.singleOrNull() as? ShapeItem)?.takeIf { interaction.showsEditDots }
            parts += OverlayTessellator.selection(
                box, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE, devicePxPerDp,
                handles = selection.handles(margin).map { it.content },
                vertexDots = shape?.vertexDots()?.map { it.at }.orEmpty(),
                edgeDots = shape?.edgeDots(OverlayTessellator.EDGE_DOT_MIN_PX / zoom)?.map { it.at }.orEmpty(),
                knobs = shape?.knobDots().orEmpty(),
                grip = selection.turns,
            )
            val b = OverlayTessellator.selectionBounds(box, zoom)
            bounds = bounds?.union(b) ?: b
        }
        map.chrome(zoom, com.xnotes.ui.theme.MinTouchTarget.value * devicePxPerDp)?.let { c ->
            val grip = c.handles.firstOrNull { it.kind == com.xnotes.map.ui.MapController.HandleKind.RESIZE }
            parts += OverlayTessellator.mapChrome(
                c.outline, c.handles.filter { it !== grip }.map { it.center }, c.dropTarget, c.relationLine, c.relation,
                zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE, devicePxPerDp, resize = grip?.center,
            )
            val pad = (OverlayTessellator.MAP_OUTLINE_GAP_PX + OverlayTessellator.MAP_HANDLE_PX) / zoom
            val boxes = listOfNotNull(c.outline, c.dropTarget) +
                c.handles.map { Rect(it.center.x - it.radius, it.center.y - it.radius, 2 * it.radius, 2 * it.radius) } +
                listOfNotNull(c.relationLine, c.relation).map { (p, q) -> Rect.fromPoints(p, q) }
            for (r in boxes) bounds = bounds?.union(r.outset(pad)) ?: r.outset(pad)
        }
        if (parts.isEmpty()) {
            scene.setWet(null, InkPalette.DEFAULT, InkPass.OPAQUE, Rect(0.0, 0.0, 0.0, 0.0))
        } else {
            scene.setWetParts(parts, bounds ?: Rect(0.0, 0.0, 0.0, 0.0))
        }
        view.publish()
    }

    /** Lasso vertices already in the scene's settled runs; 0 when no lasso owns the buffer. */
    private var lassoSettled = 0

    /** The zoom those runs were tessellated at, since the marquee's width is an on-screen one. */
    private var lassoZoom = 0.0

    /** Running bounds of the lasso, and how many of its points are in them. */
    private var lassoBounds = Rect(0.0, 0.0, 0.0, 0.0)
    private var lassoBounded = 0

    /** Arc the settled runs spent, which is where the dash pattern has got to. */
    private var lassoArc = 0.0

    /**
     * Publish the lasso as runs and a moving tail, and say whether it took the buffer.
     *
     * A lasso is a polyline that only grows at its end, and the marquee gives every vertex a disc
     * of its own, so rebuilding the loop on every touch sample costs the whole loop again: a long
     * one reached tens of thousands of triangles re-tessellated and re-uploaded at the pen's full
     * rate, and the drag got heavier the longer it ran. The settled stretch is uploaded once and
     * never rewritten and only the last few points are rebuilt, so a sample costs the same at the
     * end of a lasso as at its start.
     */
    private fun publishLasso(zoom: Double, accent: Rgba): Boolean {
        val points = interaction.lassoPoints
        if (points.size < 2 || zoom <= 0.0) return false
        // The marquee's width is an on-screen one, so a zoom would restate every run already up.
        // Nothing can zoom under a lasso, but starting over is the honest way to say so. A list
        // shorter than what is already published is a lasso that restarted, and starts over too.
        if (lassoSettled == 0 || points.size < lassoSettled || zoom != lassoZoom) {
            scene.setWetParts(emptyList(), EMPTY_RECT)
            lassoZoom = zoom
            lassoSettled = 1
            lassoBounded = 0
            lassoArc = 0.0
            lassoBounds = Rect(points[0].x, points[0].y, 0.0, 0.0)
        }
        while (lassoBounded < points.size) {
            val p = points[lassoBounded++]
            lassoBounds = lassoBounds.union(Rect(p.x, p.y, 0.0, 0.0))
        }
        val bounds = lassoBounds.outset(4.0 / zoom)
        if (points.size - lassoSettled >= LASSO_RUN_POINTS) {
            // From one point back, so the segment bridging this run to the last one is drawn. The
            // arc is measured through that same point, so it is both the phase this run starts at
            // and, once its own length is added, the phase the tail starts at.
            val from = lassoSettled - 1
            val run = OverlayTessellator.lassoRun(
                points, from, points.size - from, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE,
                lassoArc, devicePxPerDp,
            )
            if (run.isNotEmpty()) scene.appendWetRun(run, bounds)
            for (k in from + 1 until points.size) {
                lassoArc += points[k].distanceTo(points[k - 1])
            }
            lassoSettled = points.size
        }
        scene.setWetTail(
            OverlayTessellator.lassoTail(
                points, lassoSettled - 1, zoom, accent, StrokeTessellator.DEFAULT_TOLERANCE,
                lassoArc, devicePxPerDp,
            ),
            bounds,
        )
        view.publish()
        return true
    }

    /** A finished selection drag: record it, if it changed anything. */
    private fun commitSelection(command: com.xnotes.core.history.Command?) {
        if (command == null) return
        history.push(command)
        markDirty()
        refresh()
        maybeSwitchBackAfterSelect()
    }

    /** The shape or connector being drawn, shown live under the chrome until it is committed. */
    private var pendingItem: CanvasItem? = null

    private fun publishPendingShape(item: CanvasItem?) {
        pendingItem = item
        publishOverlay()
    }

    /** Add a finished item and record the edit, the common tail of every creating tool. */
    private fun commitItem(item: CanvasItem) {
        committingWetStroke = true
        try {
            document.add(item)
        } finally {
            committingWetStroke = false
        }
        history.push(AddCanvasItem(document, item))
        markDirty()
        refresh()
    }

    /**
     * Insert an encoded image, centred on [atContent] or on the middle of the view. The bytes are
     * written to a file and the item keeps only that path, so a canvas full of photographs never
     * holds their pixels: each is decoded when drawn, at the size the screen can show.
     */
    fun insertImage(bytes: ByteArray, atContent: com.xnotes.core.geometry.Pt? = null): Boolean {
        if (!document.layers.writable) { onMessage?.invoke(appContext.getString(R.string.layers_not_writable), null); return false }
        val dir = imageDir ?: return false
        val file = runCatching {
            java.io.File.createTempFile("img", null, dir).apply { writeBytes(bytes) }
        }.getOrNull()
        val size = file?.let { imageCodec.probeFile(it.path) }
        if (file == null || size == null || size.width <= 0 || size.height <= 0) {
            file?.delete()
            return false
        }
        // Land it at a comfortable size for the current view rather than at its pixel size, which
        // on an unbounded canvas would be arbitrary.
        val turn = com.xnotes.platform.ImageDecoder.exifTurn(file.path)
        val (iw, ih) = if (turn % 180 != 0) size.height to size.width else size.width to size.height
        val visible = viewport.visibleContentRect()
        val maxW = visible.w * 0.6
        val maxH = visible.h * 0.6
        val scale = minOf(1.0, maxW / iw, maxH / ih)
        val w = iw * scale
        val h = ih * scale
        val centre = atContent ?: viewport.centerContent
        val rect = Rect(centre.x - w / 2.0, centre.y - h / 2.0, w, h)
        commitItem(ImageItem(ImageData(file, size.width, size.height), rect, orientation = turn))
        return true
    }

    /** Place [audio] as a pill in the middle of the view, sized for this zoom, selected so it can be dragged at once. */
    fun placeAudio(audio: com.xnotes.core.model.AudioData, name: String, rid: Int? = null): com.xnotes.core.model.AudioItem? {
        if (!document.layers.writable) { onMessage?.invoke(appContext.getString(R.string.layers_not_writable), null); return null }
        val box = com.xnotes.core.model.AudioItem.boxAt(viewport.centerContent, document.dpi, viewport.zoom)
        // A recording keeps its own id, so the ink written during it stays tied, unless a pill took it meanwhile.
        val taken = rid != null && document.items.any { it is com.xnotes.core.model.AudioItem && it.rid == rid }
        val item = com.xnotes.core.model.AudioItem(audio, box, name, rid?.takeUnless { taken } ?: freshRecordingId(), textMeasurer)
        document.add(item)
        history.push(AddCanvasItem(document, item))
        selection.select(listOf(item))
        markDirty()
        refresh()
        publishOverlay()
        return item
    }

    /** Shows a message to the user, with an optional button; the paged editor that owns this canvas sets it. */
    var onMessage: ((String, Pair<String, () -> Unit>?) -> Unit)? = null

    override fun audioRepaint(item: com.xnotes.core.model.AudioItem) = audioChanged(item, save = false)

    override fun holdsAudio(item: com.xnotes.core.model.AudioItem): Boolean = document.containsRef(item)

    override fun audioPositionKey(rid: Int): String? = document.path?.let { "$it#$rid" }

    override fun audioFailed() {
        onMessage?.invoke(appContext.getString(com.xnotes.R.string.err_audio_unplayable), null)
    }

    override fun audioBusy() {
        onMessage?.invoke(appContext.getString(com.xnotes.R.string.audio_off_while_recording), null)
    }

    override fun freshRecordingId(): Int = com.xnotes.core.audio.RecordingIds.next(document.items)

    /** The paged owner supplies its actual session lease and adoption guard. */
    internal var recordingRecoveryTargetProvider:(()->RecordingRecoveryTarget?)?=null
    override fun recordingRecoveryTarget():RecordingRecoveryTarget? {
        recordingRecoveryTargetProvider?.let {return it()}
        val model=document;val id=model.identity.documentId
        return RecordingRecoveryTarget(this,model,model.snapshotOwnerToken,com.xnotes.core.util.DocumentKind.CANVAS,id,
            setOf(recordingKey),recordingDir,recordingTitle,
            {document===model && model.identity.documentId==id},
            {rid->model.items.filterIsInstance<com.xnotes.core.model.AudioItem>().filter {it.rid==rid}},
            {item->model.containsRef(item)})
    }

    override fun placeRecording(audio: com.xnotes.core.model.AudioData, name: String, rid: Int) = placeAudio(audio, name, rid)

    override fun recordingMoved(item: com.xnotes.core.model.AudioItem, audio: com.xnotes.core.model.AudioData) {
        if (!document.containsRef(item)) return
        item.audio = audio
        audioChanged(item)
    }

    override val recordingKey: String get() = document.path?.let { "canvas|$it" } ?: "canvas-session"

    /** Place recordings a crash left behind for this canvas, once it has a size to place them in the middle of. */
    fun recoverRecordings(fromSession: Boolean, tries: Int = 0) {
        val captured=recordingRecoveryTarget() ?: return
        val target=captured.withKeys(captured.keys+listOfNotNull("canvas-session".takeIf {fromSession}))
        fun retry(attempt:Int) {
            mainHandler.postDelayed({
                if(!target.isCurrent()) return@postDelayed
                if(view.width<=0 || view.height<=0) {if(attempt<40) retry(attempt+1);return@postDelayed}
                AudioRecording.recover(target)
            },250L)
        }
        retry(tries)
    }

    override fun recordingMessage(text: String, action: Pair<String, () -> Unit>?) {
        onMessage?.invoke(text, action)
    }

    override val recordingDir: java.io.File get() = imageDir ?: appContext.filesDir

    override val recordingTitle: String get() = title

    /**
     * A finger tap at [at] on a pill plays it (see [AudioPlayback.tap]); during playback a tap on ink
     * written during that recording plays from a little before it. False when neither is there.
     */
    fun tapAudio(at: Pt): Boolean {
        val reach = INK_TAP_DP * devicePxPerDp / viewport.zoom
        val near = document.itemsIn(Rect(at.x - reach, at.y - reach, 2 * reach, 2 * reach)).filter(document.layers::visible)
        val item = near.lastOrNull { it is com.xnotes.core.model.AudioItem && it.contains(at) } as? com.xnotes.core.model.AudioItem
        if (item != null) {
            AudioPlayback.tap(this, item, at)
            return true
        }
        val s = AudioPlayback.session?.takeIf { it.owner === this } ?: return false
        val ink = near.lastOrNull { it.sync?.rid == s.item.rid && (it.contains(at) || it.intersectsCircle(at.x, at.y, reach)) } ?: return false
        AudioPlayback.playFromMoment(ink.sync!!.ms)
        return true
    }

    /** The playing recording's items in moment order, kept until the canvas changes. */
    private var syncIndex: com.xnotes.core.audio.SyncIndex<Unit>? = null
    private var syncIndexRevision = -1

    /** Bumped by every item added, removed or reloaded, so the index above knows it is stale. */
    private var itemsRevision = 0

    private fun syncIndexFor(rid: Int): com.xnotes.core.audio.SyncIndex<Unit> {
        syncIndex?.takeIf { it.rid == rid && syncIndexRevision == itemsRevision }?.let { return it }
        return com.xnotes.core.audio.SyncIndex(rid, document.items.filter { it.sync?.rid == rid }.map { Unit to it }).also {
            syncIndex = it
            syncIndexRevision = itemsRevision
        }
    }

    override fun audioPlayhead(rid: Int?, from: Int, to: Int) {
        val prev = scene.fade
        val next = rid?.let { com.xnotes.core.audio.InkFade(it, to) }
        scene.fade = next
        if (prev == null && next == null) return
        // A fade is two uniforms' worth of work on this canvas, so a frame is drawn only when it changes what shows.
        if (prev != null && next != null && prev.rid == next.rid) {
            val crossed = syncIndexFor(next.rid).between(minOf(from, to), maxOf(from, to))
            if (crossed.isEmpty()) return
            if (to > from && AudioPlayback.follow && AudioPlayback.session?.playing == true) followInk(crossed.last().item)
        }
        view.publish()
    }

    /** Bring ink the playback just reached into the middle of the view, the zoom kept; nothing when it is on screen. */
    private fun followInk(item: CanvasItem) {
        cancelReferenceLocation()
        val b = item.paintBounds()
        val v = viewport.visibleContentRect()
        if (v.contains(b.topLeft) && v.contains(Pt(b.right, b.bottom))) return
        viewport.centerOn(b.centerX, b.centerY)
        onViewChanged()
    }

    override fun selectedAudio(): com.xnotes.core.model.AudioItem? = selection.items.singleOrNull() as? com.xnotes.core.model.AudioItem

    override fun playSelectedAudio() {
        val item = selectedAudio() ?: return
        val s = AudioPlayback.session
        if (s != null && s.item === item) AudioPlayback.toggle() else AudioPlayback.open(this, item)
    }

    override fun renameSelectedAudio(name: String) {
        val item = selectedAudio() ?: return
        val next = name.trim()
        if (next.isEmpty() || next == item.name) return
        val command = OnCanvas(document, com.xnotes.core.history.RenameAudio(item, item.name, next), listOf(item))
        command.redo()
        history.push(command)
        markDirty()
        refresh()
    }

    override fun unlinkSelectedAudio() {
        val item = selectedAudio() ?: return
        val marks = document.items.mapNotNull { it.sync?.takeIf { m -> m.rid == item.rid }?.let { m -> it to m } }
        if (marks.isEmpty()) {
            onMessage?.invoke(appContext.getString(com.xnotes.R.string.audio_nothing_linked), null)
            return
        }
        val command = com.xnotes.core.infinite.OnCanvasSync(
            document, com.xnotes.core.history.UnlinkSync(marks), marks.map { it.first },
        )
        command.redo() // publishes through onSyncChanged
        history.push(command)
        markDirty()
        refresh()
        onMessage?.invoke(appContext.getString(com.xnotes.R.string.audio_unlinked), appContext.getString(com.xnotes.R.string.undo) to { undo() })
    }

    /** [item] changed how it looks (its waveform arrived, or playback moved): mesh it again and keep the change. */
    fun audioChanged(item: com.xnotes.core.model.AudioItem, save: Boolean = true) {
        if (document.items.none { it === item }) return
        document.itemsChanged(listOf(item))
        if (save) markDirty()
        view.publish()
    }

    /** Pen up on an eraser drag: the whole drag is one undoable edit, however much it cut. */
    private fun commitErase(session: EraseSession) {
        val command = session.buildCommand() ?: return
        history.push(command)
        markDirty()
        refresh()
        view.publish()
    }

    /**
     * A scribble over ink: it joins the document and leaves again with what it took, as two undo
     * steps, so one undo says "that was not an erase" and gives both back.
     */
    private fun commitScribbleErase(stroke: Stroke, taken: List<CanvasItem>) {
        document.add(stroke)
        history.push(AddCanvasItem(document, stroke))
        val erase = EraseCanvasItems.capture(document, taken + stroke)
        erase.redo()
        history.push(erase)
        markDirty()
        refresh()
        view.publish()
        runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
    }

    /** Pen up: the finished stroke joins the document, and the edit joins the undo stack. */
    private fun commitStroke(stroke: Stroke) {
        // The commit message releases the wet buffers on the GL thread, so forget what was in them.
        val tail = wetTail
        forgetWetStroke()
        val front = frontInk
        frontInk = false
        val intoNode = !(wandEnabled && stroke.tool.isStroke) && writeIntoNode(stroke)
        if (!front) {
            if (intoNode) return
            if (wandEnabled && stroke.tool.isStroke) holdEphemeral(stroke) else commitItem(stroke)
            return
        }
        if (intoNode) {
            // The node now draws the ink; let the pad go once a frame with it is up.
            pad.freeze()
            handoverTail = tail
            view.setUnbufferedStylus(false)
            settleHeld()
            val gen = ++handoffGen
            view.publishThen { if (gen == handoffGen) pad.release() }
            return
        }
        pad.freeze()
        // The tail was never settled into a run, so a stroke that joins this one has to do it.
        handoverTail = tail
        view.setUnbufferedStylus(false)
        // The wand's ink never becomes a committed item, so there is nothing to hand it over to.
        if (wandEnabled && stroke.tool.isStroke) {
            holdEphemeral(stroke)
            settleHeld()
            val gen = handoffGen
            view.publishThen { if (gen == handoffGen) pad.release() }
            return
        }
        // A capture in flight was started for a run this stroke has since grown.
        handoffGen++
        // Its triangles are held until the pad is opaque, so the canvas cannot draw the stroke
        // while the pad is also showing it. Everything else about the commit happens now.
        heldItems = heldItems + stroke
        commitItem(stroke)
        captureBehindStroke()
    }

    /**
     * Take the canvas as it stands, put it behind the ink on the pad, and only then hand over.
     *
     * This is the step that makes the handover free rather than timed. Until it runs the pad is
     * transparent and the screen is the two layers together, so hiding the pad has to be raced
     * against the canvas drawing the committed stroke, and one refresh either way is a blink or a
     * doubled antialiased edge. Once the capture is behind the ink the pad holds that composite
     * opaquely, the canvas underneath can change unseen, and the hide lands wherever it likes.
     *
     * Every failure path ends the same way, because a handover that is merely timed is far better
     * than a stroke that never reaches the canvas.
     */
    private fun captureBehindStroke() {
        val box = pad.strokeBox()
        if (box == null || box.width() <= 0 || box.height() <= 0) return handOffStroke()
        val capture = try {
            android.graphics.Bitmap.createBitmap(
                box.width(), box.height(), android.graphics.Bitmap.Config.ARGB_8888,
            )
        } catch (e: OutOfMemoryError) {
            return handOffStroke()
        }
        val gen = handoffGen
        // However the capture goes, the stroke reaches the canvas: late is a blink, never is a
        // lost stroke. One Runnable, held, because a fresh method reference cannot be cancelled.
        val timeout = Runnable { if (gen == handoffGen) handOffStroke() }
        mainHandler.postDelayed(timeout, CAPTURE_TIMEOUT_MS)
        android.view.PixelCopy.request(view, box, capture, { result ->
            mainHandler.removeCallbacks(timeout)
            if (gen != handoffGen) return@request
            if (result != android.view.PixelCopy.SUCCESS) return@request handOffStroke()
            pad.coverWith(capture, box) { if (gen == handoffGen) handOffStroke() }
        }, mainHandler)
    }

    /** Let the held strokes reach the canvas, and take the pad down once that frame is out. */
    private fun handOffStroke() {
        if (!settleHeld()) return
        // The wait is a frame long, which is long enough for a new stroke to have taken the pad.
        // Its ink would then be the only copy on screen, and this would wipe it.
        val gen = handoffGen
        view.publishThen { if (gen == handoffGen) pad.release() }
    }

    // --- disappearing ink (magic wand) ---

    /** A held stroke and the triangles it was meshed into once, recoloured as the batch fades. */
    private class FadingStroke(val stroke: Stroke, val meshed: MeshedItem)

    private val fadingStrokes = mutableListOf<FadingStroke>()
    private var fadeAlpha = 1.0
    private var fading = false
    private var fadeStartMs = 0L
    private var fadeTimer: Runnable? = null

    /** The stroke the wand last saw under the pen, so the next one can re-solidify the batch. */
    private var wandLive: Stroke? = null
    private val fadeHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val choreographer by lazy { android.view.Choreographer.getInstance() }
    private val fadeFrame = android.view.Choreographer.FrameCallback { t -> stepFade(t) }

    /**
     * Pen up under the wand: hold the stroke rather than file it.
     *
     * It is handed to the renderer like any committed item, but never to the document — so it
     * draws, culls and blends exactly as ink does while touching no model, no history, no autosave
     * and nothing on disk. It is meshed once here and only recoloured as it melts, so a fading
     * batch costs an upload a frame instead of a tessellation.
     */
    private fun holdEphemeral(stroke: Stroke) {
        val meshed = ItemMesher.mesh(stroke)
        if (meshed == null || meshed.isEmpty) {
            scene.setWetParts(emptyList(), Rect(0.0, 0.0, 0.0, 0.0))
            view.publish()
            return
        }
        fadingStrokes.add(FadingStroke(stroke, meshed))
        // clearsWet releases the buffer under the pen in the same message this stroke arrives in,
        // so no frame can fall between the two and blink.
        scene.upsert(stroke, meshed.parts, meshed.bounds, clearsWet = true)
        solidifyFading()
        view.publish()
    }

    /** Put the batch back to full strength and restart the hold, so it melts only once drawing
     *  has paused. A no-op when nothing is being held. */
    private fun solidifyFading() {
        if (fadingStrokes.isEmpty()) return
        fading = false
        if (fadeAlpha != 1.0) {
            fadeAlpha = 1.0
            republishFading()
        }
        scheduleFade()
    }

    /** Drop the held batch and stop any pending or running fade. */
    private fun clearFading() {
        cancelFadeTimer()
        fading = false
        fadeAlpha = 1.0
        wandLive = null
        if (fadingStrokes.isEmpty()) return
        for (f in fadingStrokes) scene.remove(f.stroke)
        fadingStrokes.clear()
        view.publish()
    }

    private fun scheduleFade() {
        cancelFadeTimer()
        val r = Runnable { startFade() }
        fadeTimer = r
        fadeHandler.postDelayed(r, InteractionController.WAND_HOLD_MS)
    }

    private fun cancelFadeTimer() {
        fadeTimer?.let { fadeHandler.removeCallbacks(it) }
        fadeTimer = null
    }

    private fun startFade() {
        fadeTimer = null
        if (fadingStrokes.isEmpty()) return
        fading = true
        fadeAlpha = 1.0
        fadeStartMs = System.nanoTime() / 1_000_000L
        choreographer.postFrameCallback(fadeFrame)
    }

    private fun stepFade(frameTimeNanos: Long) {
        if (!fading) return
        val now = frameTimeNanos / 1_000_000L
        val t = ((now - fadeStartMs) / InteractionController.WAND_FADE_MS).coerceIn(0.0, 1.0)
        fadeAlpha = (1.0 - t) * (1.0 - t) // ease-out, so the batch melts rather than blinking off
        if (t >= 1.0) {
            for (f in fadingStrokes) scene.remove(f.stroke)
            fadingStrokes.clear()
            fadeAlpha = 1.0
            fading = false
        } else {
            republishFading()
        }
        view.publish()
        if (fading) choreographer.postFrameCallback(fadeFrame)
    }

    /** Re-file every held stroke at the current alpha, from the triangles it already has. */
    private fun republishFading() {
        for (f in fadingStrokes) {
            scene.upsert(f.stroke, f.meshed.parts.map { fadedPart(it, fadeAlpha) }, f.meshed.bounds)
        }
    }

    /** One meshed run at [alpha] of its own opacity; neon's halos dim with the ink they come from. */
    private fun fadedPart(part: MeshPart, alpha: Double): MeshPart {
        if (alpha >= 1.0) return part
        val g = part.glow
        return MeshPart(
            part.mesh,
            part.color.scaledAlpha(alpha),
            part.pass,
            if (g == null) {
                null
            } else {
                GlowSpec(
                    g.wideRadius, g.wideAlpha * alpha, g.tightRadius, g.tightAlpha * alpha,
                    g.bodyColor.scaledAlpha(alpha), g.coreColor.scaledAlpha(alpha), g.coreScale,
                )
            },
        )
    }

    private fun Rgba.scaledAlpha(f: Double): Rgba = withAlpha((a * f).toInt().coerceIn(0, 255))

    private fun markDirty() {
        document.dirty = true
        onContentChanged?.invoke()
    }

    /** Adopt the app's pen preferences, so the canvas and the paged note behave the same. */
    fun applyInputPrefs(
        fingerDraws: Boolean,
        penButtonTool: Tool?,
        penButton2Tool: Tool?,
        zoomLockPan: String,
        detectShapes: Boolean,
        scrollMomentum: Boolean,
    ) {
        interaction.fingerDraws = fingerDraws
        interaction.flingEnabled = scrollMomentum
        interaction.penButtonTool = penButtonTool
        interaction.penButton2Tool = penButton2Tool
        interaction.zoomLockPan = zoomLockPan
        this.detectShapes = detectShapes
    }

    override fun toggleZoomLock() {
        zoomLocked = !zoomLocked
        interaction.zoomLocked = zoomLocked
    }

    /** Adopt the configured zoom range, then pull the current zoom back into it. */
    fun applyZoomRange(minPercent: Int, maxPercent: Int) {
        viewport.minZoom = (minPercent / 100.0).coerceAtLeast(0.0001)
        viewport.maxZoom = (maxPercent / 100.0).coerceAtLeast(viewport.minZoom)
        viewport.clampZoom()
        onViewChanged()
        view.publish()
    }

    /** Keyboard shortcuts. Only the ones that mean something without pages. */
    fun handleKeyDown(e: android.view.KeyEvent): Boolean =
        try { dispatchKeyDown(e) } finally { onContentTransactionChanged?.invoke() }

    private fun dispatchKeyDown(e: android.view.KeyEvent): Boolean {
        // An open label's field takes the keys; only Escape ends it.
        if (editingLabel != null) {
            if (e.keyCode != android.view.KeyEvent.KEYCODE_ESCAPE) return false
            commitText()
            return true
        }
        val ctrl = e.isCtrlPressed
        val shift = e.isShiftPressed
        // The map's field takes its own keys; a selected node or relation line takes these first.
        if (map.isEditingTitle) return false
        if (map.hasSelection && mapKey(e, ctrl)) return true
        when {
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Z && shift -> redo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Z -> undo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Y -> redo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_A -> selectAll()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_C -> copySelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_X -> cutSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_V -> pasteClipboard()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_D -> duplicateSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_G -> if (shift) ungroupSelection() else groupSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_0 -> zoomToFit()
            ctrl && (e.keyCode == android.view.KeyEvent.KEYCODE_PLUS || e.keyCode == android.view.KeyEvent.KEYCODE_EQUALS) -> zoomBy(ZOOM_STEP)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_MINUS -> zoomBy(1.0 / ZOOM_STEP)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_RIGHT_BRACKET ->
                arrange(if (shift) com.xnotes.core.model.Arrange.FRONT else com.xnotes.core.model.Arrange.FORWARD)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_LEFT_BRACKET ->
                arrange(if (shift) com.xnotes.core.model.Arrange.BACK else com.xnotes.core.model.Arrange.BACKWARD)
            e.keyCode == android.view.KeyEvent.KEYCODE_DEL || e.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL -> deleteSelection()
            e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE -> interaction.clearSelection()
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> panStep(-1, 0)
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> panStep(1, 0)
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP -> panStep(0, -1)
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN -> panStep(0, 1)
            else -> return false
        }
        return true
    }

    /** Keys for the selected node: Tab a subtopic, Enter a sibling, F2 or Space types, Delete deletes. */
    private fun mapKey(e: android.view.KeyEvent, ctrl: Boolean): Boolean {
        val node = map.selected
        when {
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_C -> copyMapSelection(cut = false)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_X -> copyMapSelection(cut = true)
            ctrl -> return false
            node != null && e.keyCode == android.view.KeyEvent.KEYCODE_TAB -> map.commitAndAdd(com.xnotes.map.ui.MapController.HandleKind.CHILD)
            node != null && (e.keyCode == android.view.KeyEvent.KEYCODE_ENTER || e.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) ->
                map.commitAndAdd(com.xnotes.map.ui.MapController.HandleKind.SIBLING)
            node != null && (e.keyCode == android.view.KeyEvent.KEYCODE_F2 || e.keyCode == android.view.KeyEvent.KEYCODE_SPACE) -> map.editTitle(node)
            e.keyCode == android.view.KeyEvent.KEYCODE_DEL || e.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL -> map.deleteSelected()
            e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE -> map.clearSelection()
            else -> return false
        }
        return true
    }

    /** Show more of the canvas toward ([dx], [dy]) by an eighth of the view, as the arrow keys do. */
    private fun panStep(dx: Int, dy: Int) {
        cancelReferenceLocation()
        viewport.panByViewport(-dx * viewport.widthPx / PAN_STEPS, -dy * viewport.heightPx / PAN_STEPS)
        onViewChanged()
        view.publish()
    }

    /** Select everything unlocked on the canvas, which on an unbounded one means most of it. */
    fun selectAll() {
        if (document.isEmpty) return
        finishSelectionPreviews()
        selection.select(document.editableItems)
        armTool(Tool.SELECT)
        publishOverlay()
    }

    fun zoomBy(factor: Double) {
        cancelReferenceLocation()
        if (zoomLocked) return
        viewport.zoomAroundCenter(viewport.zoom * factor)
        onViewChanged()
        view.publish()
    }

    private var palette: Palette? = null

    /** Adopt the chrome's palette, so the paper and the selection accent match the rest of the app. */
    fun applyPalette(palette: Palette) {
        this.palette = palette
        view.darkAppearance = palette.isDark
        view.paperColor = document.background.paperColor ?: palette.paper
        toolbarLightBlackInk = view.lightBlackInk
        view.accent = palette.accent
        // The pills are meshed in the accent, so a new one means new triangles for each.
        val look = com.xnotes.core.model.AudioLook.current
        if (look != meshedAudioLook) {
            meshedAudioLook = look
            for (item in document.items) if (item is com.xnotes.core.model.AudioItem) pushItem(item)
            view.publish()
        }
    }

    /** The look the canvas's pills were last meshed in. */
    private var meshedAudioLook: com.xnotes.core.model.AudioLook? = null

    // --- documents ---

    fun newCanvas() {
        replaceDocument(InfiniteDocument())
    }

    /**
     * True from opening a canvas until its first frame is on screen, or [OPENING_HOLD_MS] at most.
     * The host keeps the pane invisible meanwhile, so the screen the user came from stays in view
     * instead of an empty GL surface flashing black while the context and shaders come up.
     */
    var opening by mutableStateOf(false)
        private set
    private var openingGeneration = 0

    private fun beginOpening() {
        val generation = ++openingGeneration
        opening = true
        val end = Runnable { if (generation == openingGeneration) opening = false }
        mainHandler.postDelayed(end, OPENING_HOLD_MS)
        // A surface that is already up draws the new document without being recreated, so its
        // first-frame callback will not come; the next swapped frame ends the hold instead.
        view.publishThen { mainHandler.post(end) }
    }

    fun replaceDocument(next: InfiniteDocument) {
        cancelReferenceLocation()
        AudioRecording.stopFor(this) // closing the canvas places its recording
        AudioPlayback.closeFor(this)
        // A completed drag can still have a worker result queued. Always retire its generation.
        colorDropper.cancel()
        dropWindow = null
        dropItems = emptyList()
        restyleBaseline = null
        refillBaseline = null
        clearFading() // whatever was melting belongs to the outgoing canvas
        // An open label belongs to the outgoing canvas too; its history goes with it.
        editingLabel?.labelHidden = false
        editingLabel = null
        labelBefore = null
        editingField = null
        textBar = null
        document.listener = null
        document.map.removeListener(mapContentListener)
        map.dispose()
        document = next
        map = newMap(next)
        stackedMapParts = map.parts
        imageDecodeBinding = Any()
        next.listener = modelListener
        selection = CanvasSelection(next)
        hasSelection = false
        history.clear()
        interaction.resetGestureState()
        view.background = next.background
        view.paperColor = next.background.paperColor ?: view.paperColor
        toolbarLightBlackInk = view.lightBlackInk
        rebuildScene()
        appliedInitialView = false
        applyInitialView()
        refresh()
        view.publish()
        beginOpening()
    }

    // --- view ---

    private var appliedInitialView = false

    /**
     * Put the canvas where it was left, or on its content, or at the origin. Runs once the viewport
     * has a size, since both fitting and centring need one.
     */
    private fun applyInitialView() {
        if (appliedInitialView) return
        if (viewport.widthPx <= 0 || viewport.heightPx <= 0) return
        appliedInitialView = true
        val saved = document.lastView
        when {
            saved != null -> viewport.apply(saved)
            else -> drawnBounds()?.let { viewport.fit(it) } ?: viewport.centerOn(0.0, 0.0)
        }
        onViewChanged()
        view.publish()
    }

    /** Frame every item on the canvas. */
    fun zoomToFit() {
        cancelReferenceLocation()
        if (zoomLocked) return
        val bounds = drawnBounds()
        if (bounds == null) {
            viewport.zoom = 1.0
            viewport.centerOn(0.0, 0.0)
        } else {
            viewport.fit(bounds)
        }
        onViewChanged()
        view.publish()
    }

    private var toolbarCoverLeft = 0.0
    private var sidebarCover = 0.0

    /**
     * Px of the left edge the layers sidebar covers. The sidebar lies over the canvas rather than
     * narrowing it: resizing the canvas's surfaces is what showed black, since the window opens the
     * new area before a frame of the new size has arrived. Unlike the toolbar cover this does not
     * recentre, so the ink stays where it was and the sidebar simply slides over it.
     */
    fun setSidebarCover(px: Double) {
        if (sidebarCover == px) return
        sidebarCover = px
        viewport.insetLeft = toolbarCoverLeft + px
    }

    /** What a floating toolbar covers of the canvas, in px per edge; centring and fitting keep clear of it. */
    fun setToolbarCover(left: Double, top: Double, right: Double, bottom: Double) {
        val v = viewport
        toolbarCoverLeft = left
        val insetLeft = left + sidebarCover
        if (v.insetLeft == insetLeft && v.insetTop == top && v.insetRight == right && v.insetBottom == bottom) return
        // What sat in the middle of the clear area stays in the middle as the area changes.
        val center = v.centerContent
        v.insetLeft = insetLeft
        v.insetTop = top
        v.insetRight = right
        v.insetBottom = bottom
        v.centerOn(center.x, center.y)
        onViewChanged()
        view.publish()
    }

    /** A map bookmark records the top-left in content coordinates, including before first layout. */
    internal fun restoreMapView(x: Double, y: Double, zoom: Double) {
        cancelReferenceLocation()
        appliedInitialView = true
        viewport.zoom = zoom
        viewport.scrollX = x
        viewport.scrollY = y
        onViewChanged()
        view.publish()
    }

    fun jumpTo(waypoint: Waypoint) {
        cancelReferenceLocation()
        viewport.apply(waypoint)
        onViewChanged()
        view.publish()
    }

    /** Save the current view under [name], replacing any waypoint that already has it. */
    fun saveWaypoint(name: String) {
        val clean = Waypoint.sanitizeName(name)
        if (clean.isEmpty()) return
        document.waypoints.removeAll { it.name.equals(clean, ignoreCase = true) }
        document.waypoints.add(viewport.toWaypoint(clean))
        waypoints = document.waypoints.toList()
        markDirty()
    }

    fun removeWaypoint(waypoint: Waypoint) {
        document.waypoints.removeAll { it.name == waypoint.name }
        waypoints = document.waypoints.toList()
        markDirty()
    }

    /** A tap on the minimap: centre the view on whatever was tapped. */
    fun minimapTap(vx: Double, vy: Double): Boolean {
        cancelReferenceLocation()
        if (!minimapVisible) return false
        val panel = Minimap.panel(viewport.widthPx, viewport.heightPx, viewport.insetRight, viewport.insetBottom)
        if (!panel.contains(Pt(vx, vy))) return false
        val extent = Minimap.mappedExtent(drawnBounds(), viewport.visibleContentRect())
        val target = Minimap.toContent(Pt(vx, vy), extent, panel)
        viewport.centerOn(target.x, target.y)
        onViewChanged()
        view.publish()
        return true
    }

    fun setBackground(background: CanvasBackground) {
        document.background = background
        view.background = background
        view.paperColor = background.paperColor ?: view.paperColor
        toolbarLightBlackInk = view.lightBlackInk
        markDirty()
    }

    var layersSidebarVisible by mutableStateOf(false)
    var layerPreviewMode by mutableStateOf(com.xnotes.core.model.LayerPreviewMode.CONTENT)
    var layerContentVersion by mutableStateOf(0)
        private set

    /** Bumped when the layer list changes (current layer, visibility, lock, name, order) without any layer's contents changing. */
    var layerVersion by mutableStateOf(0)
        private set

    /** A layer edit that moves objects between layers or deletes them: a content edit like any other. */
    fun editLayers(change: () -> Unit): Boolean {
        if (!beginLayerChange()) return false
        record(change)
        syncScene()
        refresh()
        endLayerChange()
        return true
    }

    /** Visibility, lock, name, order or a new empty layer: no object changes layer, so only the draw order is republished. */
    fun editLayerStack(change: () -> Unit): Boolean {
        if (!beginLayerChange()) return false
        history.push(com.xnotes.core.history.EditLayers.captureStack(document.layers, null, change))
        publishLayerOrder()
        canUndo = history.canUndo
        canRedo = history.canRedo
        endLayerChange()
        return true
    }

    /** Only where the next stroke lands changes: the scene just moves its live-ink boundary. */
    fun selectLayer(id: String): Boolean {
        if (document.layers.activeId == id || document.layers.entries.none { it.id == id }) return false
        if (!beginLayerChange()) return false
        document.layers.select(id)
        scene.setActiveLayerEnd(activeLayerEnd())
        // The current layer is written with the next real edit: a tap alone does not start a save.
        endLayerChange(save = false)
        return true
    }

    private fun beginLayerChange(): Boolean {
        if (interaction.mode != CanvasPointerMode.IDLE) return false
        commitText()
        settleHeld()
        val handoff = handoffGen
        view.publishThen { if (handoff == handoffGen) pad.release() }
        map.settleForHistory()
        return true
    }

    private fun record(change: () -> Unit) {
        val mapBefore = document.map.state
        val layers = com.xnotes.core.history.EditLayers.capture(document.layers, { document.items }, document::replaceAll, change)
        val mapAfter = document.map.state
        history.push(if (mapAfter == mapBefore) layers else com.xnotes.core.history.CompositeCommand(
            listOf(layers, com.xnotes.map.MapStateCommand(document.map, mapBefore, mapAfter)),
        ))
    }

    private fun endLayerChange(save: Boolean = true) {
        interaction.clearSelection()
        if (save) markDirty()
        layerVersion++
        view.publish()
    }

    /** Inside [editLayers]: delete layer [id] with everything on it, its mind map trees included. */
    fun deleteLayerContent(id: String) {
        document.removeAll(document.items.filter { it.layerId == id })
        val state = document.map.state
        val roots = state.rootsOnLayer(id, isDefault = id == com.xnotes.core.model.DrawingLayers.DEFAULT)
        if (roots.isNotEmpty()) document.map.replace(state.withoutSubtrees(roots))
        document.layers.delete(id)
    }

    fun moveSelectionToLayer(id: String) = editLayers {
        require(document.layers.entries.any { it.id == id && it.visible && !it.locked })
        selection.items.forEach { it.layerId = id }
    }

    // --- history ---

    // History moves geometry the selection box cannot follow: an undone rotation puts the ink back
    // upright and leaves the box turned over it. The paged editor drops the selection for the same
    // reason, so both surfaces behave alike.
    fun undo() {
        commitText() // a label being typed is the first thing undo takes back
        map.settleForHistory()
        finishSelectionPreviews()
        val command = history.nextUndo
        history.undo()
        if ((command as? com.xnotes.core.history.EditLayers)?.stackOnly == true) publishLayerOrder()
        interaction.clearSelection()
        markDirty()
        refresh()
        view.publish()
    }

    fun redo() {
        commitText()
        map.settleForHistory()
        finishSelectionPreviews()
        val command = history.nextRedo
        history.redo()
        if ((command as? com.xnotes.core.history.EditLayers)?.stackOnly == true) publishLayerOrder()
        interaction.clearSelection()
        markDirty()
        refresh()
        view.publish()
    }

    internal var onPresentationViewChanged:(()->Unit)?=null
    private fun onViewChanged() {
        if (screenshotMenu != null) screenshotMenu = interaction.captureRect?.let { viewport.contentToViewport(it) }
        toolOverlay.invalidate()
        if (editingLabel != null) refreshField()
        // The connection marks are sized for the screen and only cover what is on it.
        if (interaction.marking) publishOverlay()
        if (appliedInitialView) document.lastView = viewport.toWaypoint()
        zoomPercent = Math.round(viewport.zoom * 100).toInt()
        // The menu is anchored in viewport pixels, so a pan or a zoom moves it.
        refreshSelectionMenu()
        // The minimap maps everything drawn, so its extent moves with the content, not the view.
        view.contentBounds = drawnBounds()
        if (map.isEditingTitle) refreshMapField()
        if (map.hasSelection) mapVersion++
        onPresentationViewChanged?.invoke()
    }

    fun refreshTitle() {
        title = document.title
    }

    private fun refresh() {
        layerContentVersion++
        title = document.title
        canUndo = history.canUndo
        canRedo = history.canRedo
        waypoints = document.waypoints.toList()
        view.contentBounds = drawnBounds()
    }

    companion object {
        /** Longest a newly opened canvas stays hidden waiting for its first frame. */
        const val OPENING_HOLD_MS = 600L

        /** Zoom step for the keyboard, matching a comfortable notch of a pinch. */
        const val ZOOM_STEP = 1.25

        /** An arrow key moves the view by this fraction of itself, as a divisor. */
        const val PAN_STEPS = 8.0

        /** Content pixels a duplicate lands from its original, so the copy is visibly a copy. */
        const val DUPLICATE_NUDGE = 24.0

        /** Longest a handover waits for a capture before giving the stroke back untimed. */
        const val CAPTURE_TIMEOUT_MS = 120L

        /**
         * Ribbon points that have to settle before the wet stroke gives the scene another run.
         * It sets both halves of the cost: the tail re-meshed each frame is at most this plus the
         * pen's own lookahead, and the runs a stroke leaves behind it are its length over this.
         * Uploading each point the moment it settled would be one buffer slice per sample.
         */
        const val WET_RUN_POINTS = 96

        /**
         * The same, for a stroke on the front buffer. Far shorter, because there the tail is what
         * a present has to clear and rebuild, and it sets the size of everything that present does.
         * At panel rate the nib moves about fourteen pixels between presents, so anything much
         * above this repaints ink that has not moved.
         */
        const val FRONT_RUN_POINTS = 8

        /** Lasso vertices a settled run holds; the tail is rebuilt on every sample. */
        const val LASSO_RUN_POINTS = 16

        private val EMPTY_RECT = Rect(0.0, 0.0, 0.0, 0.0)

        /** The box that stands in for a vector image while it meshes, or where it cannot be drawn. */
        val VECTOR_PLACEHOLDER = Rgba(128, 128, 128, 36)
    }
}
