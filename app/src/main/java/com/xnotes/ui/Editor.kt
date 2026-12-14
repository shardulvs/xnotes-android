package com.xnotes.ui
import com.xnotes.format.splice
import com.xnotes.format.readEntry
import com.xnotes.format.read

import com.xnotes.storage.lite.LiteNoteSetup
import com.xnotes.core.template.TemplateCatalog
import com.xnotes.explorer.explorerComparator
import com.xnotes.ui.theme.audioLook
import com.xnotes.core.model.forExport
import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.xnotes.R
import com.xnotes.canvas.CanvasState
import com.xnotes.canvas.CanvasView
import com.xnotes.canvas.EditingField
import com.xnotes.canvas.FlowTextController
import com.xnotes.canvas.InitialView
import com.xnotes.canvas.InteractionController
import com.xnotes.canvas.StylusButtonLatch
import com.xnotes.canvas.TextBar
import com.xnotes.core.fill.ColorDrop
import com.xnotes.core.fill.DropAction
import com.xnotes.core.fill.FillGrid
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.AddPage
import com.xnotes.core.history.Command
import com.xnotes.core.history.AddMarkups
import com.xnotes.core.history.RemoveMarkup
import com.xnotes.core.history.ReplaceMarkup
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.DeletePage
import com.xnotes.core.history.EraseItems
import com.xnotes.core.history.History
import com.xnotes.core.history.InsertItem
import com.xnotes.core.history.MovePages
import com.xnotes.core.history.ReshapePages
import com.xnotes.core.history.RefillShapes
import com.xnotes.core.history.RestyleItems
import com.xnotes.core.model.Bookmark
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.NativeRestoreHint
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageLayers
import com.xnotes.core.model.PageMargins
import com.xnotes.core.model.PageShape
import com.xnotes.core.model.PageTurn
import com.xnotes.core.model.PageSizeChoice
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.TemplateMemory
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.model.TextStyle
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.pdf.MarkupPainter
import com.xnotes.core.search.SearchCorpus
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchResults
import com.xnotes.core.search.SearchSession
import com.xnotes.core.search.SearchText
import com.xnotes.core.search.TypedText
import com.xnotes.core.search.TypedTexts
import com.xnotes.core.model.deepCopy
import com.xnotes.core.model.snapshot
import com.xnotes.core.model.fixedWriteSnapshot
import com.xnotes.core.model.enableReferenceAnchors
import com.xnotes.map.source.PageIdEnableResult
import com.xnotes.core.model.bindRootReferenceScope
import com.xnotes.core.model.insets
import com.xnotes.core.model.sourceHeight
import com.xnotes.core.model.sourceWidth
import com.xnotes.core.model.paintPaperStrips
import com.xnotes.core.model.paperStrips
import com.xnotes.core.model.resolvedPageColor
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.DeadKeyLatch
import com.xnotes.core.text.FlowDefaults
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowMargins
import com.xnotes.core.text.FlowPainter
import com.xnotes.platform.TemplateLibrary
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.InputRules
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.SlashCommands
import com.xnotes.core.text.FlowTable
import com.xnotes.core.text.TableDefaults
import com.xnotes.core.text.TableEditor
import com.xnotes.core.text.TableSnapshot
import com.xnotes.core.text.TableStyle
import com.xnotes.core.text.withTableSeparators
import com.xnotes.core.text.wordBoundary
import com.xnotes.core.text.MathCaret
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.core.tools.ToolbarLayout
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.FileStamp
import com.xnotes.core.util.NameTemplate
import com.xnotes.format.DocumentCodec
import com.xnotes.format.peek
import com.xnotes.format.SvgColors
import com.xnotes.format.XNoteFormatException
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidSurfaceFactory
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.explorer.ExplorerEntry
import com.xnotes.explorer.ExplorerView
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SwatchRole
import com.xnotes.settings.Preferences
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.ToolbarLook
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.Settings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.theme.MaterialColors
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.dynamicMaterialColors
import com.xnotes.storage.NotebookStorage.TabVersion
import kotlinx.coroutines.async
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.xnotes.core.model.sourcePoint
import com.xnotes.core.model.displayRects

data class ContextMenuTarget(
    val viewportX: Double,
    val viewportY: Double,
    val content: com.xnotes.core.geometry.Pt,
    val locked: com.xnotes.core.model.CanvasItem? = null,
)

data class BrowseEntry(
    override val name: String,
    val documentUri: String,
    override val isDir: Boolean,
    override val size: Long = 0,
    override val modified: Long = 0,
    override val created: Long = 0,
    val parentDocId: String = "",
    override val color: Rgba? = null,
) : ExplorerEntry {
    internal val storedDocument: Boolean get() = !isDir && when (DocumentKind.ofName(name)) {
        DocumentKind.NOTE, DocumentKind.CANVAS, DocumentKind.PDF -> true
        else -> false
    }
}

class TreeFiles(val files: List<BrowseEntry>, val folderNames: Map<String, String>)

fun lonePdf(picked: List<BrowseEntry>): BrowseEntry? = picked.singleOrNull()?.takeIf { !it.isDir }

class TrashItem(val wrapperDocId: String, val entry: BrowseEntry, val path: List<String>, val deleted: Long)

class RecentEntry(val entry: BrowseEntry, val opened: Long, val where: String?)

enum class ImportFormat { PDF, DOCX, MARKDOWN }

data class PendingImport(val defaultName: String, val uri: String, val format: ImportFormat)

data class ImportProgress(val done: Int, val total: Int)

private const val SIDECAR_DIR = ".xnote"
private const val SIDECAR_FILE = "colors.json"

private object EditorTempRoots {
    private val used = hashSetOf<String>()
    fun firstUse(directory: java.io.File): Boolean = synchronized(used) { used.add(directory.canonicalPath) }
}
private const val COLOR_NAMES_FILE = "color-names.json"

private const val SETTINGS_ENTRY_MAX = 32L * 1024 * 1024

private const val PINS_FILE = "pins.json"

private const val TRASH_DIR = "trash"
private const val ZOTERO_FOLDER = "Zotero"
private const val TRASH_INFO = "trash.json"

private const val TEMPLATES_DIR = "templates"

private const val SETTINGS_SAVE_DELAY_MS = 400L

private const val RECENT_MAX = 40

private const val PDF_TEXT_MENU_SETTLE_MS = 250L

private const val PROCESS_TEXT_MAX = 100_000

private val FIELD_CTRL_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_A, android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_V,
    android.view.KeyEvent.KEYCODE_X, android.view.KeyEvent.KEYCODE_Z, android.view.KeyEvent.KEYCODE_Y,
    android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    android.view.KeyEvent.KEYCODE_DEL, android.view.KeyEvent.KEYCODE_FORWARD_DEL,
)

private val CTRL_EDIT_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_Z, android.view.KeyEvent.KEYCODE_X, android.view.KeyEvent.KEYCODE_V,
    android.view.KeyEvent.KEYCODE_D, android.view.KeyEvent.KEYCODE_G, android.view.KeyEvent.KEYCODE_A,
    android.view.KeyEvent.KEYCODE_LEFT_BRACKET, android.view.KeyEvent.KEYCODE_RIGHT_BRACKET,
)

private val EDIT_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DEL, android.view.KeyEvent.KEYCODE_FORWARD_DEL,
    android.view.KeyEvent.KEYCODE_P, android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_H,
    android.view.KeyEvent.KEYCODE_E, android.view.KeyEvent.KEYCODE_V, android.view.KeyEvent.KEYCODE_L,
    android.view.KeyEvent.KEYCODE_S, android.view.KeyEvent.KEYCODE_T,
)

private const val AUTO_LINK_SLOP_DP = 4.0

private const val INK_TAP_DP = 8.0

private const val FOLLOW_MARGIN_DP = 64.0

private const val MANY_CROSSED = 64

private const val MAX_MARKDOWN_BYTES = 8 * 1024 * 1024

private const val MARKDOWN_PAGE_PASSES = 4

private const val NOTE_PEEK_GAP_DP = 10.0

private const val NOTE_PEEK_MARGIN_DP = 8.0

private val searchWorker: java.util.concurrent.Executor by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "xnotes-search").apply { isDaemon = true }
    }
}

private val sharedRecents = androidx.compose.runtime.mutableStateOf<List<com.xnotes.settings.RecentDoc>?>(null)

enum class Pane { PRIMARY, SECONDARY }

internal data class PaneDetach(val remainingPane:Pane?,val retiredPane:Pane)

internal class PreparedPaneDetach internal constructor(val result:PaneDetach,
    private val check:()->Boolean,private val detach:()->Unit) {
    private var consumed=false
    fun current()=!consumed && check()
    fun commit(beforeAdopt:()->Boolean={true}):PaneDetach? {
        if(!current() || !beforeAdopt()) return null
        consumed=true;detach();return result
    }
}

@Stable
class Editor(context: Context, val pane: Pane = Pane.PRIMARY) : ToolPopupHost, SelectionMenuHost, LongPressMenuHost, TextEditHost, SwatchStore, ColorDropHost, AudioHost, CropHost, ZoomPillHost {

    private val appContext = context.applicationContext
    private val presentationRuntimeIdentity=Any()
    private var presentationModelIdentity:Any=Any()

    private val viewContext = context
    private val settingsRepo = SettingsRepository(context)

    private var settings: Settings
        get() = LiveSettings.get(settingsRepo)
        set(value) { LiveSettings.set(value) }
    private var pdfSource: com.xnotes.platform.PdfSource? = null

    var hasPdf by mutableStateOf(false)
        private set

    private var markupResting = false

    private val deviceHasDisplayCutout = com.xnotes.deviceHasDisplayCutout(context)

    val factoryFlow = FlowDefaults(sizePt = FlowDefaults.sizeForScreen(com.xnotes.deviceShortSideDp(context)))

    private var systemInDarkMode = (context.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

    var fullscreen by mutableStateOf(settings.prefs.startFullscreen ?: !deviceHasDisplayCutout)
        private set

    private val purgeOrphanTemps = EditorTempRoots.firstUse(appContext.filesDir) && pane == Pane.PRIMARY

    private fun tempDir(name: String): java.io.File =
        java.io.File(appContext.filesDir, name).apply {
            mkdirs()
            if (purgeOrphanTemps) listFiles()?.forEach {
                if((it.name.startsWith("open-") || it.name.startsWith("native-open-")) && java.nio.file.Files.isDirectory(it.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) it.deleteRecursively() else it.delete()
            }
        }

    private val pdfDir = tempDir("pdfsrc")

    private val imageDir = tempDir("noteimg")

    private val saveTmpDir = tempDir("savetmp")

    private val batchDir = tempDir("batchpdf")

    init {
        // The purge above took the files of what an earlier editor in this process copied.
        if (purgeOrphanTemps) {
            PageClipboard.put(null)
            com.xnotes.canvas.ItemClipboard.clip = null
        }
    }

    // The directory keeps its old "stamps" name so libraries saved before the rename still load.
    private val stickerDir = java.io.File(appContext.filesDir, "stamps").apply { mkdirs() }

    var stickers: List<java.io.File> by mutableStateOf(listStickers())
        private set

    private fun listStickers(): List<java.io.File> = stickerDir.listFiles()?.sortedBy { it.name }.orEmpty()

    private fun refreshStickers() {
        stickers = listStickers()
        sibling?.let { it.stickers = it.listStickers() }
    }

    private var openPdfTemp: java.io.File? = null

    val state = CanvasState(
        blankDocument().also { stampNewNoteDefaults(it) },
        AndroidSurfaceFactory(),
        buildPalette(settings.prefs),
    )
    val history = History()
    val view = CanvasView(context).also { it.state = state }

    var pad = com.xnotes.gl.GlWetPad(context, onTop = true)
        private set

    val surfaces = android.widget.FrameLayout(context).apply {
        addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        addView(pad, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    fun surfacesForAttach(): android.widget.FrameLayout {
        val old = pad
        controller.frontInk?.surfaceLost()
        // surfaceLost above has returned held ink to the ordinary canvas. The retiring pad must
        // never call into the replacement controller, including after a slow EGL teardown.
        old.onSurfaceLost = null
        surfaces.removeView(old)
        pad = com.xnotes.gl.GlWetPad(surfaces.context, onTop = true).also {
            it.frontBuffering = old.frontBuffering
        }
        bindFrontInk()
        surfaces.addView(pad, android.widget.FrameLayout.LayoutParams(-1, -1))
        return surfaces
    }

    private fun bindFrontInk() {
        val front = com.xnotes.canvas.FrontInk(state, view, pad)
        controller.frontInk = front
        pad.onSurfaceLost = front::surfaceLost
    }
    private val textMeasurer = AndroidTextMeasurer()
    private val imageCodec = AndroidImageCodec()
    private val codec = DocumentCodec(imageCodec, textMeasurer) { doc, pdfPage ->
        pdfSource?.takeIf { doc.pdfFile != null && it.file == doc.pdfFile }?.pageGeometry(pdfPage)
    }.apply { resolvePdf = { id -> com.xnotes.storage.PdfResources.get(appContext).resolve(id) } }
    private val canvasCodec = com.xnotes.format.CanvasCodec(imageCodec, textMeasurer)

    private class PublishedFlow(val frame: FlowFrame, val indexOf: Map<Page, Int>)
    private val flowLayout = FlowLayout(textMeasurer, com.xnotes.platform.MathRendering)

    private val treeSitter = com.xnotes.platform.TreeSitterHighlighter(appContext)
    private val highlighter: com.xnotes.core.text.CodeHighlighter? =
        treeSitter.takeIf { com.xnotes.platform.TreeSitterNative.loaded }

    private var customCodeTheme: com.xnotes.core.text.HighlightTheme? =
        settings.prefs.codeThemePath?.let { path ->
            runCatching { com.xnotes.format.HelixTheme.parse(java.io.File(path).readText()) }.getOrNull()
        }

    private fun activeCodeTheme(): com.xnotes.core.text.HighlightTheme = customCodeTheme
        ?: if (resolvedAppearance(settings.prefs) != "light") {
            com.xnotes.core.text.HighlightTheme.DARK
        } else {
            com.xnotes.core.text.HighlightTheme.LIGHT
        }

    private val highlightCache = HashMap<Paragraph, Pair<Int, List<com.xnotes.core.text.HighlightSpan>>>()
    private var highlightJob: kotlinx.coroutines.Job? = null

    @Volatile private var publishedFlow: PublishedFlow? = null

    // Declared this early because the constructor already republishes the flow, which reads them.

    var editingTable by mutableStateOf<FlowTable?>(null)
        private set

    var tableChromeTick by mutableStateOf(0)
        private set

    var tableMenu by mutableStateOf<FlowTable?>(null)
        private set
    private var publishedFlowStamp = -1L
    private var publishedPageList: List<Page> = emptyList()
    private val sessionDir = java.io.File(appContext.filesDir, if (pane == Pane.PRIMARY) "session" else "session-b")
    private val session = com.xnotes.platform.SessionStore(sessionDir, codec, pdfDir, imageDir)
    private val canvasSession = com.xnotes.platform.CanvasSessionStore(sessionDir, canvasCodec, imageDir)
    private val sessionOwner = com.xnotes.platform.SessionOwner.attach(sessionDir)
    private val viewStates = com.xnotes.platform.ViewStateStore(com.xnotes.platform.JsonStore.viewStates(appContext))
    private var workingCheckpointRequest:Any?=null
    private var sessionWriteJob: kotlinx.coroutines.Job? = null
    private var sessionSlotAdopted = false
    private var sessionAdoptionSequence = 0L
    private var replacementSequence = 0L
    private var sessionLoaded = false
    private var restoredPagedSession = false
    internal var onPresentationIntent:(()->Unit)?=null
    private fun presentationRoot()=sibling?.takeIf {it.secondary===this} ?: this
    private fun acceptPresentationIntent() {presentationRoot().onPresentationIntent?.invoke()}
    internal var presentationVersion by mutableStateOf(0L)
        private set
    internal var presentationContentVersion by mutableStateOf(0L)
        private set
    internal val saveStats=SaveStats()
    internal var checkpointBeforeWriteHook:(suspend ()->Unit)?=null
    private val presentationObservationReady=true
    private data class PresentationSnapshot(
        val noteOpen:Boolean,val canvasOpen:Boolean,val model:Any,val adoption:Long,
        val identity:Any?,val path:String?,val bodyRevision:Long,val cleanFile:Boolean,
        val note:ColdNativeView?,val canvas:ColdCanvasView?,val viewportW:Int,val viewportH:Int,
    )
    private var lastPresentationSnapshot:PresentationSnapshot?=null
    private fun presentationSnapshot():PresentationSnapshot {
        val owner=documentOwner
        val canvas=owner.infiniteOrNull?.takeIf {owner.canvasOpen}
        return PresentationSnapshot(noteOpen,canvasOpen,owner.presentationModelIdentity,owner.sessionAdoptionSequence,
            if(canvas!=null) canvas.document.identity else owner.state.document.identity,
            if(canvas!=null) canvas.document.path else owner.state.document.path,
            if(canvas!=null) canvas.document.bodyRevision else owner.state.document.bodyRevision,
            owner.reopenCleanFile(),
            if(canvas==null) checkpointNoteView() else null,
            canvas?.viewport?.let {ColdCanvasView(it.centerContent.x,it.centerContent.y,it.zoom)},
            state.viewportW,state.viewportH)
    }
    private fun presentationChanged() {
        if(!presentationObservationReady) return
        val snapshot=presentationSnapshot()
        if(snapshot!=lastPresentationSnapshot) {
            if(lastPresentationSnapshot?.copy(note=snapshot.note,canvas=snapshot.canvas,viewportW=snapshot.viewportW,viewportH=snapshot.viewportH)!=snapshot)
                presentationContentVersion++
            lastPresentationSnapshot=snapshot;presentationVersion=Math.incrementExact(presentationVersion)
        }
    }
    private class UnverifiedSessionOrigin(val model:Document)
    private var unverifiedSessionOrigin:UnverifiedSessionOrigin?=null
    private class UnverifiedCanvasSessionOrigin(val model:com.xnotes.core.infinite.InfiniteDocument)
    private var unverifiedCanvasSessionOrigin:UnverifiedCanvasSessionOrigin?=null
    private var recoveredDiscard:OpenDiscard?=null
    val requiresIndependentSave:Boolean get()=documentOwner.let {owner->
        if(owner.canvasOpen) owner.infiniteOrNull?.document?.let {owner.unverifiedCanvasSessionOrigin?.model===it}==true
        else owner.unverifiedSessionOrigin?.model===owner.state.document
    }
    internal fun authorizeRecoveredDiscard(proof:OpenDiscard) {
        val owner=documentOwner
        if(proof.owner===owner && proof.applies()) owner.recoveredDiscard=proof
    }
    // The disk cache is shared by both panes and remembers which theme produced its pixels.
    private val thumbCache = com.xnotes.platform.NoteThumbnailCache(java.io.File(appContext.filesDir, "note_thumbs"))
    @Volatile private var thumbnailGeneration = -1L
    private var thumbnailTheme: String? = null
    var thumbnailVersion by mutableStateOf(0)
        private set
    private val noteThumbs = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val createdStore = com.xnotes.platform.CreationTimeStore(com.xnotes.platform.JsonStore.createdTimes(appContext))
    private val docMeta = com.xnotes.platform.DocMetaStore(com.xnotes.platform.JsonStore.docMeta(appContext))
    private val thumbDispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "note-thumbs").apply { priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()
    private val pageThumbs = object : LruCache<Page, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Page, value: ImageBitmap) = value.width * value.height * 4
    }
    private var pageThumbsVersion = -1
    private val browseCache = java.util.concurrent.ConcurrentHashMap<String, List<BrowseEntry>>()
    private val rootNameCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private var ownAutosaveUri: String? = null
    var autosaveUri: String?
        get() = sharedOwner?.autosaveUri ?: ownAutosaveUri
        private set(value) { ownAutosaveUri = value }
    private val autosaveScope = kotlinx.coroutines.MainScope()

    private val captureHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var captureWakePosted = false
    private var captureBoundary = kotlinx.coroutines.CompletableDeferred<Unit>()

    private fun contentTransactionChanged() {
        presentationChanged()
        if (captureWakePosted) return
        captureWakePosted = true
        captureHandler.post {
            captureWakePosted = false
            val previous = captureBoundary
            captureBoundary = kotlinx.coroutines.CompletableDeferred()
            previous.complete(Unit)
            sharedPeer()?.let { if (it !== this) it.wakeCaptureWaiters() }
        }
    }

    private fun wakeCaptureWaiters() {
        val previous = captureBoundary
        captureBoundary = kotlinx.coroutines.CompletableDeferred()
        previous.complete(Unit)
    }

    private suspend fun afterInputDispatch() = kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
        captureHandler.post { if (continuation.isActive) continuation.resumeWith(Result.success(Unit)) }
    }

    private fun noteTransactionsPending(doc: Document): Boolean =
        listOfNotNull(this, sharedPeer()).any { pane ->
            pane.state.document === doc && (pane.stylusInContact || pane.controller.hasPendingContentTransaction ||
                pane.tablePreviews.values.any { pane.currentTablePreview(it) && it.table.snapshot() != it.before })
        }

    private fun commitNoteTextForSave() {
        for (pane in listOfNotNull(this, sharedPeer())) {
            pane.commitText()
            pane.flowText.flushPendingEdits()
        }
    }

    private suspend fun awaitNoteCapture(doc: Document,preserveInput:Boolean=false): Boolean {
        afterInputDispatch()
        while (sessionOwner.isCurrent() && noteOpen && !canvasOpen && state.document === doc && documentOwner === this) {
            val boundary = captureBoundary
            val retainedInputBusy=preserveInput && listOfNotNull(this,sharedPeer()).any {pane->
                pane.state.document===doc && mapSourceParkingInputBusy(OpenSlot(pane,this,doc,false,pane.noteOpen))}
            if (!noteTransactionsPending(doc) && !retainedInputBusy) return true
            kotlinx.coroutines.selects.select<Unit> {
                boundary.onAwait { }
                sessionOwner.onRetired { }
            }
        }
        return false
    }

    private suspend fun awaitCanvasCapture(doc: com.xnotes.core.infinite.InfiniteDocument): Boolean {
        afterInputDispatch()
        while (sessionOwner.isCurrent() && noteOpen && canvasOpen && infiniteOrNull?.document === doc && documentOwner === this) {
            val boundary = captureBoundary
            if (infiniteOrNull?.hasPendingContentTransaction != true && !stylusInContact) return true
            kotlinx.coroutines.selects.select<Unit> {
                boundary.onAwait { }
                sessionOwner.onRetired { }
            }
        }
        return false
    }

    private suspend fun awaitSessionEncoders() {
        for (pane in listOfNotNull(this, sharedPeer())) {
            pane.sessionWriteJob?.join()
        }
    }

    private fun replaceWhenSaved(
        explicitlyDiscarded: Set<OpenDiscard> = emptySet(),
        whole: Boolean = false,
        newDraft:Boolean=false,
        replace: () -> Unit,
    ) {
        acceptPresentationIntent()
        val request = ++replacementSequence
        invalidateNativeOpen()
        if (explicitlyDiscarded.none { it.owner === documentOwner && it.applies() }) {
            if (canvasOpen) infiniteOrNull?.commitText() else {
                commitNoteTextForSave()
                flowText.endSession()
            }
        }
        val slots = captureOpenSlots(whole)
        // Discard must also check for unresolved writes, even when all UI transactions are idle.
        if (explicitlyDiscarded.isEmpty() && readyToAdopt(slots, whole, emptySet(), null)) {
            if(!newDraft || sessionOwner.isCurrent()) replace()
            return
        }
        autosaveScope.launch {
            if (settleOpenSlots(slots, whole, explicitlyDiscarded, null) && request == replacementSequence &&
                readyToAdopt(slots, whole, explicitlyDiscarded, null) && sessionOwner.isCurrent()) replace()
        }
    }

    private var noteDebounceJob: kotlinx.coroutines.Job? = null

    private var noteWriteJob: kotlinx.coroutines.Job? = null

    internal val writingNote: Boolean get() = noteWriteJob?.isActive == true

    private val saveLock = Any()

    private val copyBuffer = 1024 * 1024

    var tool by mutableStateOf(Tool.DEFAULT)
        private set
    var toolbarTool by mutableStateOf(Tool.DEFAULT)
        private set
    internal var penMemory = PenMemory()
        private set
    var palette by mutableStateOf(state.palette)
        private set
    var cornerStyle by mutableStateOf(CornerStyle.ROUNDED)
        private set
    var toolbarLook by mutableStateOf(ToolbarLook())
        private set
    override var zoomPercent by mutableStateOf(100)
        private set

    override var zoomPillShown by mutableStateOf(0)
        private set

    override var zoomFit by mutableStateOf<Int?>(null)
        private set
    var pageIndex by mutableStateOf(0)
        private set
    var pageCount by mutableStateOf(state.document.pages.size)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private var settingsDirty = false

    var activeColorIndex by mutableStateOf(0)
        private set
    var toolbarColors by mutableStateOf(InkPalette.dark)
        private set
    private var otherSwatches = InkPalette.light
    private var swatchesDark = true
    var toolbarColorCount by mutableStateOf(5)
        private set
    var toolbarLayout by mutableStateOf(ToolbarLayout.DEFAULT)

    var canvasToolbarLayout by mutableStateOf(ToolbarLayout.CANVAS_DEFAULT)
        private set
    var renderScale by mutableStateOf(1.0)
        private set
    var sidebarVisible by mutableStateOf(false)
    var layerPreviewMode by mutableStateOf(com.xnotes.core.model.LayerPreviewMode.PAGE)
    var browseRoot by mutableStateOf(settings.browseRoot)
        private set
    var pinnedFolders by mutableStateOf(settings.pinnedFolders)
        private set
    var colorNames by mutableStateOf<Map<Rgba, String>>(emptyMap())
        private set
    var explorerView by mutableStateOf(settings.explorerView)
        private set
    var folderViews by mutableStateOf(settings.folderViews)
        private set
    var pendingImport by mutableStateOf<PendingImport?>(null)
        private set
    var importing by mutableStateOf(false)
        private set
    var pendingImports by mutableStateOf<List<PendingImport>>(emptyList())
        private set
    var importProgress by mutableStateOf<ImportProgress?>(null)
        private set
    private val importCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    var batchExport by mutableStateOf<com.xnotes.platform.PdfBatch.Progress?>(null)
        private set
    private var batchCancel: java.util.concurrent.atomic.AtomicBoolean? = null
    private val batchLock = kotlinx.coroutines.sync.Mutex()
    var opening by mutableStateOf(false)
        private set
    var savingNote by mutableStateOf(false)
        private set
    private class NativeOpenRequest {val cancelled=java.util.concurrent.atomic.AtomicBoolean(false)}
    @Volatile private var nativeOpenRequest:NativeOpenRequest?=null
    @Volatile private var pagedPairRequest:Any?=null
    private var noteEditSource:Any = Any()
    // Sticky for this actual model: an ordinary tolerant save cannot launder a dropped payload.
    private var incompleteNoteModel=java.lang.ref.WeakReference<Document>(null)
    private var canvasEditSource:Any = Any()
    @Volatile private var pageIdActivation: Any? = null
    private fun retireNoteEditSource() {
        pageIdActivation = null
        referenceLocator.clear()
        noteEditSource = Any()
    }
    private fun retireCanvasEditSource() {
        canvasEditSource = Any(); canvasSourceIncomplete = false
    }
    private fun invalidateNativeOpen() {
        pageIdActivation = null
        (sibling?.takeIf {it.secondary===this} ?: this).let {it.pagedPairRequest=null}
        nativeOpenRequest?.cancelled?.set(true);nativeOpenRequest=null;opening=false
    }
    private fun nativeOpenCurrent(request:NativeOpenRequest)=nativeOpenRequest===request && !request.cancelled.get()
    private fun nativeOpenPenInContact()=(sibling?.takeIf {it.secondary===this} ?: this).openPanes.any {it.stylusInContact}
    private var canvasSourceIncomplete=false
    private var failedSaveRevision:Pair<Any,Long>?=null
    private fun reopenCleanFile(): Boolean {
        if (!noteOpen || missingDocument != null || requiresIndependentSave) return false
        return if (canvasOpen) infiniteOrNull?.document?.let { !it.dirty && !it.path.isNullOrBlank() } == true
            else !state.document.dirty && !state.document.path.isNullOrBlank()
    }
    private val referenceIssuer=Any()
    private val referenceLocator by lazy {NativeReferenceLocator(state,view) {refreshView()}}

    internal suspend fun enablePageIds(): PageIdEnableResult {
        val owner = documentOwner
        val doc = state.document
        val uri = doc.path ?: return PageIdEnableResult.FAILED
        val peer = owner.sharedPeer()
        val panes = listOfNotNull(owner, peer)
        if (owner.requiresIndependentSave || owner.incompleteNoteModel.get() === doc) return PageIdEnableResult.FAILED
        if (panes.any { it.stylusInContact || it.opening || it.pageIdActivation != null }) return PageIdEnableResult.CHANGED
        val operation = Any()
        panes.forEach { it.pageIdActivation = operation }
        try {
            if (withContext(Dispatchers.IO) { changedUnderneath(uri) || notebookStorage.registry.locations(doc.identity.documentId).size != 1 }) return PageIdEnableResult.CHANGED
            if (!owner.flushSplitDocument()) return if (owner.state.document === doc && doc.dirty) PageIdEnableResult.CHANGED else PageIdEnableResult.FAILED
            val revision = doc.bodyRevision
            fun current() = owner.state.document === doc && doc.path == uri && !doc.dirty &&
                doc.bodyRevision == revision && peer === owner.sharedPeer() && panes.all { it.pageIdActivation === operation }
            if (!current()) return PageIdEnableResult.CHANGED
            val positions = panes.associateWith { it.state.currentPageIndex() to it.readingPosition() }
            withContext(Dispatchers.IO) {
                val caller = kotlinx.coroutines.currentCoroutineContext()
                notebookStorage.enablePageIds(uri, doc.identity.documentId, doc.pages.size) {
                    caller.ensureActive()
                    check(current())
                }
            }
            val opened = owner.openNative(uri, doc.displayName, DocumentKind.NOTE, cleanOnly = true,
                externalFinalProof = ::current, expectedId = doc.identity.documentId, onAdopted = {
                    peer?.attachSharedViewSettled(owner)
                    positions.forEach { (pane, view) -> pane.restoreReadingPosition(view.second); pane.goToPage(view.first) }
                })
            return if (opened) PageIdEnableResult.ENABLED else PageIdEnableResult.CHANGED
        } catch (error: java.util.concurrent.CancellationException) { throw error }
        catch (_: Exception) { return PageIdEnableResult.CHANGED }
        finally {
            panes.forEach { if (it.pageIdActivation === operation) it.pageIdActivation = null }
            if (owner.state.document === doc && doc.dirty) owner.scheduleAutosave()
        }
    }

    private var hostTouching=false
    private var hostInputRevision=0L
    private fun observeHostInput(event:android.view.MotionEvent) {
        when(event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_POINTER_DOWN -> {referenceLocator.cancelPending();hostTouching=true;hostInputRevision++}
            android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL -> {hostTouching=false;hostInputRevision++}
            android.view.MotionEvent.ACTION_MOVE,android.view.MotionEvent.ACTION_POINTER_UP,android.view.MotionEvent.ACTION_SCROLL -> hostInputRevision++
            else -> return
        }
        contentTransactionChanged()
    }
    private fun hostInputLost() {
        hostTouching=false;hostInputRevision++;contentTransactionChanged()
    }
    private fun hostParkingPanes():List<Editor> = listOfNotNull(this,secondary)
    private fun hostParkingSlots()=hostParkingPanes().map {ed->val owner=ed.documentOwner
        OpenSlot(ed,owner,if(owner.canvasOpen) requireNotNull(owner.infiniteOrNull).document else owner.state.document,ed.canvasOpen,ed.noteOpen)}
    private fun sameHostParkingSlots(slots:List<OpenSlot>):Boolean {
        val current=hostParkingSlots()
        return slots.size==current.size && slots.zip(current).all {(a,b)->
            a.pane===b.pane && a.owner===b.owner && a.model===b.model && a.canvas==b.canvas && a.open==b.open &&
                a.pane.sessionOwner.isCurrent() && a.owner.sessionOwner.isCurrent()}
    }
    private fun hostParkingInputBusy(slot:OpenSlot):Boolean {
        val ed=slot.pane
        if(ed.hostTouching || ed.stylusInContact) return true
        return if(slot.canvas) ed.infiniteOrNull?.hasPendingContentTransaction==true
            else ed.controller.hasPendingContentTransaction ||
                ed.tablePreviews.values.any {ed.currentTablePreview(it) && it.table.snapshot()!=it.before}
    }
    private fun mapSourceParkingInputBusy(slot:OpenSlot)=hostParkingInputBusy(slot) ||
        listOf(slot.pane,slot.owner).distinct().any {ed->
            if(slot.canvas) ed.infiniteOrNull?.editingField!=null
            else ed.controller.isEditingText || ed.editingField!=null || ed.flowEditingActive || ed.flowText.active ||
                ed.editingTable!=null || ed.tablePreviews.values.any {ed.currentTablePreview(it)}
        }
    private fun hostParkingWriterBusy(slot:OpenSlot)=listOf(slot.pane,slot.owner).any {
        it.noteWriteJob?.isActive==true || it.canvasWriteJob?.isActive==true || it.sessionWriteJob?.isActive==true}

    private class HostParkingStamp(private val slot:OpenSlot) {
        private val ed=slot.pane
        private val input=ed.hostInputRevision
        private val replacement=ed.replacementSequence
        private val noteWrite=ed.noteWriteJob
        private val canvasWrite=ed.canvasWriteJob
        private val sessionWrite=ed.sessionWriteJob
        private val revision=revision()
        private val path=path()
        private val identity=identity()
        private val pageRects=ed.state.pageRects
        private val nativeView=if(slot.canvas) ed.infiniteOrNull?.view else ed.view
        private val wetPad=if(slot.canvas) ed.infiniteOrNull?.pad else ed.pad
        private val layout=layout()
        private fun revision()=when(val model=slot.model) {
            is Document->model.bodyRevision
            is com.xnotes.core.infinite.InfiniteDocument->model.bodyRevision
            else->error("Unknown native model")
        }
        private fun path()=when(val model=slot.model) {
            is Document->model.path
            is com.xnotes.core.infinite.InfiniteDocument->model.path
            else->error("Unknown native model")
        }
        private fun identity()=when(val model=slot.model) {
            is Document->model.identity
            is com.xnotes.core.infinite.InfiniteDocument->model.identity
            else->error("Unknown native model")
        }
        private fun layout():List<Any?> = if(slot.canvas) ed.infiniteOrNull?.let {canvas->
            val v=canvas.viewport
            listOf(canvas.view.width,canvas.view.height,v.widthPx,v.heightPx,v.zoom,v.scrollX,v.scrollY,
                v.insetLeft,v.insetTop,v.insetRight,v.insetBottom)
        } ?: emptyList() else with(ed.state) {
            listOf(ed.view.width,ed.view.height,viewportW,viewportH,zoom,scrollX,scrollY,rotationDeg,verticalScroll,
                insetLeft,insetTop,insetRight,insetBottom,didInitialFit,pendingInitialView,
                ed.splitSideBySide,ed.splitReversed,ed.focusedPane)
        }
        fun current()=input==ed.hostInputRevision && replacement==ed.replacementSequence &&
            noteWrite===ed.noteWriteJob && canvasWrite===ed.canvasWriteJob && sessionWrite===ed.sessionWriteJob &&
            !ed.opening && ed.nativeOpenRequest==null && revision==revision() && path==path() && identity==identity() &&
            pageRects===ed.state.pageRects && nativeView===(if(slot.canvas) ed.infiniteOrNull?.view else ed.view) &&
            wetPad===(if(slot.canvas) ed.infiniteOrNull?.pad else ed.pad) && layout==layout()
    }

    internal suspend fun awaitHostParking():(() -> Boolean)? = awaitHostParking(commitText=true)

    internal suspend fun awaitMapSourceParking():(() -> Boolean)? = awaitHostParking(commitText=false)

    private suspend fun awaitHostParking(commitText:Boolean):(() -> Boolean)? {
        val workspace=sibling?.takeIf {it.secondary===this} ?: this
        if(workspace!==this) return workspace.awaitHostParking(commitText)
        fun inputBusy(slot:OpenSlot)=if(commitText) hostParkingInputBusy(slot) else mapSourceParkingInputBusy(slot)
        val slots=hostParkingSlots()
        val replacements=slots.map {it.pane.replacementSequence}
        fun current()=sameHostParkingSlots(slots) && slots.zip(replacements).all {(slot,sequence)->
            slot.pane.replacementSequence==sequence && !slot.pane.opening && slot.pane.nativeOpenRequest==null}
        while(current()) {
            for(ed in slots.map {it.pane}.distinct()) {
                ed.noteWriteJob?.join();ed.canvasWriteJob?.join();ed.awaitSessionEncoders()
                if(!current()) return null
            }
            if(commitText) for(slot in slots.filter {it.open}.distinctBy {it.owner}) {
                if(slot.canvas) slot.owner.infiniteOrNull?.commitText()
                else {slot.owner.commitNoteTextForSave();slot.owner.flowText.endSession()}
            }
            afterInputDispatch()
            for(ed in slots.map {it.pane}.distinct()) ed.awaitSessionEncoders()
            if(!current()) return null
            val wakes=slots.map {it.pane.captureBoundary}
            if(slots.any(::hostParkingWriterBusy)) continue
            if(slots.none(::inputBusy)) {
                val stamps=slots.map(::HostParkingStamp)
                return {
                    current() && slots.none(::inputBusy) && slots.none(::hostParkingWriterBusy) && stamps.all {it.current()}
                }
            }
            // A closed physical surface cannot ask the user to finish an invisible transaction.
            if(slots.any {!it.open && inputBusy(it)}) return null
            kotlinx.coroutines.selects.select<Unit> {
                for(wake in wakes) wake.onAwait { }
                for(slot in slots) slot.pane.sessionOwner.onRetired { }
            }
        }
        return null
    }

    class OpenDiscard internal constructor(internal val owner:Editor,private val model:Any,private val revision:Long) {
        private val canvas=model is com.xnotes.core.infinite.InfiniteDocument
        private fun modelPath()=when(model) {is Document->model.path;is com.xnotes.core.infinite.InfiniteDocument->model.path;else->null}
        private fun modelRevision()=when(model) {is Document->model.bodyRevision;is com.xnotes.core.infinite.InfiniteDocument->model.bodyRevision;else->-1L}
        private val path=modelPath()?.let(owner::documentKey)
        internal fun sameModel()=owner.documentOwner===owner && owner.noteOpen && owner.canvasOpen==canvas &&
            (if(canvas) owner.infiniteOrNull?.document===model else owner.state.document===model)
        internal fun afterSaveApplies()=sameModel() && !owner.requiresIndependentSave && when(model) {
            is Document->!model.dirty && !owner.noteTransactionsPending(model)
            is com.xnotes.core.infinite.InfiniteDocument->!model.dirty && !owner.stylusInContact && owner.infiniteOrNull?.hasPendingContentTransaction==false
            else->false
        }
        internal fun applies()=sameModel() && modelRevision()==revision && modelPath()?.let(owner::documentKey)==path
    }
    internal fun discardForOpen():OpenDiscard {
        val owner=documentOwner
        return if(owner.canvasOpen) owner.infinite.document.let {OpenDiscard(owner,it,it.bodyRevision)}
            else OpenDiscard(owner,owner.state.document,owner.state.document.bodyRevision)
    }
    override var zoomLocked by mutableStateOf(false)
        private set

    var viewDefaultsDark by mutableStateOf(resolvedAppearance(settings.prefs) != "light")
        private set

    var viewDefaults by mutableStateOf(settings.viewDefaults(viewDefaultsDark))
        private set

    var viewOverrides by mutableStateOf(com.xnotes.canvas.ViewOverrides())
        private set

    var viewSettings by mutableStateOf(viewDefaults)
        private set

    var autoScrollOn by mutableStateOf(false)
        private set

    var autoScrollSpeed by mutableStateOf(settings.prefs.autoScrollSpeed)
        private set

    private val autoScroll by lazy {
        com.xnotes.canvas.AutoScroll(
            state,
            held = { canvasTouched || controller.isFlinging },
            onMoved = { refreshView(); onRender() },
            onEnded = { setAutoScroll(false) },
        )
    }
    var rulerVisible by mutableStateOf(false)
        private set
    var wandEnabled by mutableStateOf(false)
        private set

    var readOnly by mutableStateOf(false)
        private set

    var onCanvasPress: (() -> Unit)? = null

    var onCanvasTap: (() -> Unit)? = null

    var onCanvasDrag: (() -> Unit)? = null

    val canReadOnly: Boolean get() = AudioRecording.session?.owner !== this

    fun toggleReadOnly() {
        val on = !readOnly
        if (canvasOpen || (on && !canReadOnly)) return
        if (on) {
            commitText()
            flowText.endSession()
            endTableEdit()
            tableMenu = null
            flowContextMenu = null
            markupMenu = null
            dismissContextMenu()
            clearPageSelection()
        }
        expectBarSpace()
        controller.readOnly = on
        readOnly = on
        view.requestRender()
    }

    private fun endReadOnly() {
        controller.readOnly = false
        readOnly = false
        coverReadOnly = false
    }

    private fun expectBarSpace() {
        val look = toolbarLook
        if (look.floating || !noteOpen) return
        val px = barMetrics(look.size).thickness.value * state.devicePxPerDp
        when (look.position) {
            com.xnotes.settings.ToolbarPosition.TOP -> state.expectEdgeMove(top = true, px)
            com.xnotes.settings.ToolbarPosition.LEFT -> state.expectEdgeMove(top = false, px)
            else -> Unit
        }
    }

    var hasSelection by mutableStateOf(false)
        private set
    var shapeConfig by mutableStateOf(ShapeConfig())
        private set
    var message by mutableStateOf<String?>(null)
    var pageLinkRequest by mutableStateOf<Int?>(null)
    var followMapSource:((InfiniteEditor,com.xnotes.map.NodeId,com.xnotes.map.SourceRef)->Unit)?=null
    var messageAction by mutableStateOf<Pair<String, () -> Unit>?>(null)

    fun say(text: String, action: Pair<String, () -> Unit>? = null) {
        messageAction = action
        message = text
    }

    var messageHosts by mutableStateOf(0)

    suspend fun showMessage(host: androidx.compose.material3.SnackbarHostState) {
        val text = message ?: return
        val action = messageAction
        messageAction = null
        val result = host.showSnackbar(
            text, actionLabel = action?.first,
            duration = if (action != null) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short,
        )
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) action?.second?.invoke()
        message = null
    }

    var trashCount by mutableStateOf(0)
        private set

    var treeVersion by mutableStateOf(0)
        private set

    fun refreshStoredFile(uri: String?) {
        uri?.let { invalidateThumb(it) }
        notifyTreeChanged()
    }

    fun notifyTreeChanged() {
        val root = sibling?.takeIf { it.secondary === this } ?: this
        root.treeVersion++
        root.secondary?.let { it.treeVersion++ }
    }

    var prefsVersion by mutableStateOf(0)
        private set
    var editingField by mutableStateOf<EditingField?>(null)
        private set

    override var textBar by mutableStateOf<TextBar?>(null)
        private set
    override val overlayPalette: Palette get() = state.palette

    var selectionMenu by mutableStateOf<com.xnotes.core.geometry.Rect?>(null)
        private set

    override val selectionMenuRect: com.xnotes.core.geometry.Rect? get() = selectionMenu

    var screenshotMenu by mutableStateOf<com.xnotes.core.geometry.Rect?>(null)
        private set

    override var contextMenu by mutableStateOf<ContextMenuTarget?>(null)
        private set
    var title by mutableStateOf(state.document.title)
        private set
    var dirty by mutableStateOf(false)
        private set

    var noteOpen by mutableStateOf(false)
        private set

    var canvasOpen by mutableStateOf(false)
        private set

    private val proPenInput by lazy {
        com.xnotes.pen.ProPenInput(
            { preferences.penShortcuts }, { tool }, ::selectTool, ::dispatchTapGesture,
            { toolbarTool = it; penMemory.selected(it) }, { preferences.penDoublePressMs.toLong() },
        )
    }

    val stylusInContact: Boolean get() = if (canvasOpen) infinite.stylusInContact else proPenInput.stylusInContact

    fun resetPenButtons() {
        proPenInput.reset()
        infiniteOrNull?.resetPenButtons()
    }

    private var infiniteOrNull: InfiniteEditor? = null

    val infinite: InfiniteEditor
        get() = infiniteOrNull ?: InfiniteEditor(appContext).also {
            infiniteOrNull = it
            it.onContentTransactionChanged = ::contentTransactionChanged
            it.onPresentationViewChanged=::presentationChanged
            it.penShortcuts = { preferences.penShortcuts }
            it.penMemory = penMemory
            it.penDoublePressMs = { preferences.penDoublePressMs.toLong() }
            it.otherPenInContact = { sibling?.stylusInContact == true }
            it.beforePenInput = ::focusForPenInput
            val lost=it.view.onInputLost
            it.view.onInputLost={hostInputLost();lost?.invoke()}
            it.applyPalette(palette)
            // Both editors write inserted images into the same purged-on-launch temp dir.
            it.imageDir = imageDir
            val canvas=it
            it.recordingRecoveryTargetProvider={canvasRecordingTarget(canvas)}
            it.onMessage = { m, action -> say(m, action) }
            for (t in ToolDefaults.persistedTools) it.setToolConfig(t, settings.configFor(t))
            it.armShapeConfig(settings.shapeConfig)
            it.toolbarColors = toolbarColors
            it.recentColors = settings.recentColors
            it.toolbarColorCount = toolbarColorCount
            it.toolbarLayout = canvasToolbarLayout
            it.showMinimap(settings.canvasMinimap)
            it.onMinimapToggled = { visible ->
                settings = settings.copy(canvasMinimap = visible)
                settingsRepo.save(settings)
                sibling?.infiniteOrNull?.showMinimap(visible)
            }
            it.pad.frontBuffering = !settings.prefs.disableFrontBuffering
            it.pickColor(activeColorIndex)
            // A style tuned on the canvas is the same style, so it persists through this editor.
            it.onToolStyleChanged = { settingsDirty = true }
            it.onSwatchColorChanged = { index, color -> adoptSwatchColor(index, color) }
            it.onSwatchRecolored = { index, color ->
                recolorSwatch(index, color)
                settingsDirty = true
            }
            // The new-canvas background lives in the settings file this editor owns.
            it.newCanvasBackground = newCanvasBackground
            it.onSaveNewCanvasBackground = { bg -> saveNewCanvasBackground(bg) }
            it.swatchStore = this
            it.onColorRemembered = { color ->
                settings = settings.rememberColor(color)
                it.recentColors = settings.recentColors
            }
            it.onSay = { text -> say(text) }
            it.view.onTwoFingerTap = { dispatchTapGesture(preferences.twoFingerTap) }
            it.view.onThreeFingerTap = { dispatchTapGesture(preferences.threeFingerTap) }
            it.view.onFourFingerTap = { dispatchTapGesture(preferences.fourFingerTap) }
            it.armTool(penMemory.last)
        }

    private fun adoptSwatchColor(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        activeColorIndex = index
        controller.pickInk(color)
        settingsDirty = true
    }

    var canvasAutosaveUri: String? = null
        private set(value) {field=value;presentationChanged()}

    private var canvasDebounceJob: kotlinx.coroutines.Job? = null
    private var canvasWriteJob: kotlinx.coroutines.Job? = null

    fun newCanvas() {
        replaceWhenSaved(newDraft=true) {
            val doc = com.xnotes.core.infinite.InfiniteDocument(created = System.currentTimeMillis())
            settings.newCanvasBackground?.let { doc.background = it }
            openCanvasDocument(doc, uri = null, displayName = null)
        }
    }

    suspend fun saveCanvasBeforeReplacement(stillCurrent:()->Boolean={true}): Boolean {
        if(!stillCurrent()) return false
        if (!canvasOpen) return true
        val canvas=infiniteOrNull ?: return false
        val doc=canvas.document
        val identity=doc.identity
        val path=doc.path
        val adoption=sessionAdoptionSequence
        val uri=canvasAutosaveUri ?: path
        fun current()=stillCurrent() && sessionOwner.isCurrent() && documentOwner===this && noteOpen && canvasOpen &&
            infiniteOrNull===canvas && canvas.document===doc && doc.identity==identity && doc.path==path &&
            sessionAdoptionSequence==adoption && !requiresIndependentSave
        if(!current()) return false
        canvas.commitText()
        canvasDebounceJob?.cancel()
        canvasWriteJob?.join()
        if(!current()) return false
        awaitSessionEncoders()
        if(!current() || !awaitCanvasCapture(doc) || !current()) return false
        if (uri == null) {
            if (doc.dirty) message = appContext.getString(R.string.split_save_before_replace)
            return !doc.dirty
        }
        if (doc.dirty) {
            if(!current()) return false
            startCanvasWrite(uri, doc, doc.displayName ?: doc.title)
            canvasWriteJob?.join()
        }
        if (current() && doc.dirty) message = appContext.getString(R.string.err_save_note)
        return current() && !doc.dirty &&
            infiniteOrNull?.hasPendingContentTransaction != true && !stylusInContact
    }

    private val notebookStorage by lazy { com.xnotes.storage.NotebookStorage.get(appContext) }
    var storageProblemUri by mutableStateOf<String?>(null)
    var storageProblemText by mutableStateOf("")
        private set
    var storageDuplicate by mutableStateOf(false)
    var storageMissingPdf by mutableStateOf<String?>(null)
    private var storageProblemName: String? = null
    private data class StorageOpenProblem(val duplicate: Boolean, val missingPdf: String?)
    private suspend fun registerForOpen(uri: String, name: String?, kind: String, version: ((TabVersion?) -> Unit)? = null, checkActive:()->Unit={}): Boolean {
        return try {
            val capture = version?.takeIf { app.tabCache.contains(uri) }
            withContext(Dispatchers.IO) {
                val coroutine=kotlinx.coroutines.currentCoroutineContext()
                val id = notebookStorage.ensureForOpen(uri, name ?: queryDisplayName(android.net.Uri.parse(uri)).orEmpty(), kind, capture) {coroutine.ensureActive();checkActive()}
                checkActive()
                check(notebookStorage.registry.locations(id.documentId).size <= 1) { appContext.getString(R.string.recovery_duplicate_id) }
            }
            true
        } catch (e: java.util.concurrent.CancellationException) {throw e
        } catch (e: Exception) {
            val diagnostics=withContext(Dispatchers.IO) {
                val coroutine=kotlinx.coroutines.currentCoroutineContext()
                fun active() {coroutine.ensureActive();checkActive()}
                active()
                val duplicate=notebookStorage.registry.idAt(uri)?.let {notebookStorage.registry.locations(it).size>1}==true
                val missing=if(kind=="xnote") {
                    val identity=try {notebookStorage.identity(uri) {active()}}
                        catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
                        catch(_:Exception) {null}
                    identity?.takeIf {it.externalPdf}?.pdfResource?.takeIf {id->
                        active();runCatching {com.xnotes.storage.PdfResources.get(appContext).resolve(id)}.isFailure}
                } else null
                active();StorageOpenProblem(duplicate, missing)
            }
            checkActive();kotlinx.coroutines.currentCoroutineContext().ensureActive()
            storageDuplicate=diagnostics.duplicate;storageMissingPdf=diagnostics.missingPdf
            storageProblemName = name
            storageProblemUri = uri
            storageProblemText = if (e is IllegalStateException || e is IllegalArgumentException) e.message ?: appContext.getString(R.string.recovery_register_failed) else appContext.getString(R.string.recovery_not_writable)
            false
        }
    }
    suspend fun relinkMissingPdf(pdfUri: String): Boolean {
        val uri = storageProblemUri ?: return false
        val id = storageMissingPdf ?: return false
        try {
            withContext(Dispatchers.IO) {
                val picked = android.net.Uri.parse(pdfUri)
                val name = queryDisplayName(picked) ?: "PDF"
                val resources = com.xnotes.storage.PdfResources.get(appContext)
                val open = { requireNotNull(appContext.contentResolver.openInputStream(picked)) { appContext.getString(R.string.recovery_failed) } }
                val zip = open().use { val head = ByteArray(2); it.read(head) == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() }
                // An older or exported .xnote still embeds the original; take it from there, verified the same way.
                if (zip) open().use { raw ->
                    val entries = java.util.zip.ZipInputStream(raw)
                    while (true) {
                        val entry = entries.nextEntry ?: error(com.xnotes.storage.StorageText.t(com.xnotes.storage.StorageMsg.PDF_RESOURCE_MISMATCH))
                        if (entry.name == com.xnotes.format.BundlePdf.ENTRY) { resources.restore(entries, id, name); break }
                    }
                } else open().use { resources.restore(it, id, name) }
            }
        } catch (e: Exception) { storageProblemText = e.message ?: appContext.getString(R.string.recovery_failed); return false }
        storageMissingPdf = null
        storageProblemUri = null
        openAsync(uri, storageProblemName)
        return true
    }
    suspend fun openInkWithoutPdf(): Boolean {
        val uri = storageProblemUri ?: return false
        val doc = try {
            withContext(Dispatchers.IO) {
                // Explicit validated copy: new document/member identities, without the unavailable PDF background.
                requireNotNull(appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))) { appContext.getString(R.string.err_open_that_note) }
                    .use { codec.readInkCopy(it, imageDir) }
            }
        } catch (e: Exception) { storageProblemText = appContext.getString(R.string.recovery_failed); return false }
        doc.path = null
        doc.displayName = appContext.getString(R.string.recovery_ink_only_name, com.xnotes.core.util.DocumentKind.stripSuffix(storageProblemName ?: queryDisplayName(android.net.Uri.parse(uri)) ?: ""))
        doc.dirty = true // nothing is on disk yet; the close guard offers to save it
        storageMissingPdf = null
        storageProblemUri = null
        val slots = captureOpenSlots(false)
        if (!settleOpenSlots(slots, false, emptySet(), null)) return false
        replaceDocument(doc)
        if (doc.omittedOnCopy > 0) say(appContext.resources.getQuantityString(R.plurals.recovery_ink_only_omitted, doc.omittedOnCopy, doc.omittedOnCopy))
        return true
    }
    suspend fun assignDuplicateCopy(): Boolean {
        val uri = storageProblemUri ?: return false
        return try {
            withContext(Dispatchers.IO) { notebookStorage.assignCopy(uri) }
            storageProblemUri = null; true
        } catch (e: Exception) { storageProblemText = e.message ?: appContext.getString(R.string.recovery_failed); false }
    }

    suspend fun openCanvasAsync(uri:String,name:String?):Boolean = openNative(uri,name,DocumentKind.CANVAS)

    internal suspend fun openCanvasAsync(uri: String, request: NativeReferenceRequest, discarded: Set<OpenDiscard>,
                                         current: () -> Boolean, onAdopted: () -> Unit): Boolean {
        if (request.kind != DocumentKind.CANVAS || request.uri != uri || request.keptOwner != null) return false
        return openReference(request, discarded, current, onOpened = { onAdopted() }) is NativeReferenceResult.Opened
    }

    private fun openCanvasDocument(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        uri: String?,
        displayName: String?,
        fromSession: Boolean = false,
    ) {
        invalidateNativeOpen();retireCanvasEditSource();retireNoteEditSource()
        leaveSharedDocument()
        // Replacement callers settle the outgoing owner before adoption. Retire its remaining
        // callbacks without scheduling a second write, especially after an explicit discard.
        noteDebounceJob?.cancel()
        autosaveUri = null
        savedAssets = null
        flowText.endSession()
        controller.resetGestureState()
        tablePreviews.clear()
        doc.path = uri
        doc.displayName = displayName
        val canvas = infinite
        canvas.replaceDocument(doc)
        canvas.applyPalette(palette)
        canvas.applyInputPrefs(
            settings.prefs.fingerDraws,
            controller.penButtonTool,
            controller.penButton2Tool,
            settings.prefs.zoomLockPan,
            settings.prefs.detectShapes,
            settings.prefs.scrollMomentum,
        )
        canvas.applyZoomRange(settings.prefs.canvasMinZoomPercent, settings.prefs.canvasMaxZoomPercent)
        canvas.onContentChanged = { scheduleCanvasAutosave() }
        // Only a canvas living under the granted folder autosaves; anything else is left alone,
        // matching how a note opened from outside the root behaves.
        canvasAutosaveUri = if (unverifiedCanvasSessionOrigin?.model!==doc && uri != null && documentStorageRoot(uri) != null) uri else null
        canvasAutosaveUri?.let { rememberStamp(it) }
        setAutoScroll(false)
        canvasOpen = true
        noteOpen = true
        sessionModelAdopted()
        canvas.recoverRecordings(fromSession)
    }

    private fun writeCanvasSafely(uri: String, doc: com.xnotes.core.infinite.InfiniteDocument): Boolean = synchronized(saveLock) {
        val tmp = java.io.File.createTempFile("save", ".xcanvas", saveTmpDir)
        try {
            saveStats.timed("canvas file encode", saveStats.fileEncodes) { tmp.outputStream().use { canvasCodec.write(doc, it) } }
            val evidence = recordingEvidence(tmp, doc.snapshotOwnerToken)
            notebookStorage.writeBundle(uri, tmp)
            notebookStorage.registry.register(doc.identity.documentId, "xcanvas", doc.displayName ?: doc.title, uri)
            evidence?.let { AudioRecovery.bodyCommitted(AudioRecovery.published(doc.snapshotOwnerToken, it)) }
            rememberStamp(uri)
            true
        } finally { tmp.delete() }
    }

    private fun scheduleCanvasAutosave() {
        val uri = canvasAutosaveUri ?: return
        val doc = infiniteOrNull?.document ?: return
        canvasDebounceJob?.cancel()
        canvasDebounceJob = autosaveScope.launch {
            kotlinx.coroutines.delay(1200L) // debounce: write after a short idle
            canvasWriteJob?.join() // wait out a write already going out rather than racing it
            if (infiniteOrNull?.document !== doc || !doc.dirty) return@launch
            startCanvasWrite(uri, doc, doc.displayName ?: doc.title)
        }
    }

    private fun startCanvasWrite(uri:String,doc:com.xnotes.core.infinite.InfiniteDocument,title:String,
                                 showOverlay:Boolean=false,onDone:((Boolean)->Unit)?=null) {
        val pending = canvasWriteJob
        val requestedPath = doc.path
        canvasWriteJob=autosaveScope.launch {
            var success=false
            var wasDirty=false
            try {
                pending?.join()
                if (!awaitCanvasCapture(doc)) return@launch
                if(unverifiedCanvasSessionOrigin?.model===doc) return@launch
                val target = if (uri == requestedPath && doc.path != requestedPath) doc.path ?: return@launch else uri
                val originalPath=doc.path
                val originalIdentity=doc.identity
                val source=canvasEditSource
                val intent=java.util.UUID.randomUUID().toString()
                val snapshot=doc.snapshotForWrite(fixedItems=true)
                val revision=doc.bodyRevision
                val captureTitle = doc.displayName ?: title
                wasDirty=doc.dirty;doc.dirty=false
                if (showOverlay) savingNote = true
                val res=withContext(Dispatchers.IO) {saveCanvasGuarded(target,snapshot,captureTitle,doc,intent)}
                if(res!=null) {
                    res.fork?.let {fork->
                        savingNote=false
                        infinite.commitText()
                        if(!awaitCanvasCapture(doc) || doc.path!=originalPath || doc.identity!=originalIdentity ||
                            canvasEditSource!==source) {
                            message=appContext.getString(R.string.native_open_changed);return@launch
                        }
                        val unchanged=doc.bodyRevision==revision
                        adoptCanvasFork(fork)
                        doc.dirty=doc.dirty || !unchanged
                    }
                    invalidateThumb(res.uri)
                    success=true
                }
            } catch (cancelled: java.util.concurrent.CancellationException) { throw cancelled
            } catch (_: Throwable) {
                if (canvasOpen && infiniteOrNull?.document === doc) message = appContext.getString(R.string.err_save_note)
            } finally {
                if(!success && wasDirty) doc.dirty=true
                if(canvasOpen && infiniteOrNull?.document===doc) {
                    failedSaveRevision=if(success) null else doc.snapshotOwnerToken to doc.bodyRevision
                    if (!success && wasDirty && !writeSessionCopy()) message = appContext.getString(R.string.err_save_recovery_session)
                    presentationVersion++
                }
                if(canvasOpen && infiniteOrNull?.document===doc) savingNote=false
                contentTransactionChanged()
                if(coroutineContext[kotlinx.coroutines.Job]?.isActive!=false) onDone?.invoke(success)
            }
        }
    }

    fun flushCanvasAutosave() {
        if(requiresIndependentSave) return
        canvasDebounceJob?.cancel() // only the debounce; a write already going out is left to finish
        val uri = canvasAutosaveUri ?: return
        val doc = infiniteOrNull?.document ?: return
        if (!doc.dirty) return
        startCanvasWrite(uri, doc, doc.displayName ?: doc.title)
    }

    private fun flushCanvasThen(showOverlay: Boolean, onDone: () -> Unit) {
        if(requiresIndependentSave) {
            if(recoveredDiscard?.applies()==true) onDone()
            else if(showOverlay) message=appContext.getString(R.string.split_save_before_replace)
            return
        }
        canvasDebounceJob?.cancel()
        val doc = infiniteOrNull?.document
        if (doc == null) { onDone(); return }
        val uri = canvasAutosaveUri ?: doc.path
        val title = doc.displayName ?: doc.title
        val revision = doc.bodyRevision
        autosaveScope.launch {
            canvasWriteJob?.join() // a write already going out finishes first; it may be all there was
            awaitSessionEncoders()
            if (!awaitCanvasCapture(doc)) { savingNote = false; return@launch }
            if (infiniteOrNull?.document !== doc) { savingNote = false; return@launch }
            if (uri == null) {
                savingNote = false
                if (!doc.dirty && doc.bodyRevision == revision) onDone()
                else message = appContext.getString(R.string.split_save_before_replace)
                return@launch
            }
            if (!doc.dirty) { savingNote = false; onDone(); return@launch }
            startCanvasWrite(uri,doc,title,showOverlay) {ok->
                savingNote=false
                if(ok && infiniteOrNull?.document === doc && !doc.dirty && infiniteOrNull?.hasPendingContentTransaction != true) onDone()
                else if (infiniteOrNull?.document === doc) message=appContext.getString(R.string.err_save_note)
            }
        }
    }

    var contentVersion by mutableStateOf(0)
        private set

    var bookmarkVersion by mutableStateOf(0)
        private set

    private var toc: List<com.xnotes.platform.PdfOutlineEntry> = emptyList()
    val tableOfContents: List<com.xnotes.platform.PdfOutlineEntry> get() = toc
    var tocVersion by mutableStateOf(0)
        private set

    var tocFolded by mutableStateOf<Set<Int>>(emptySet())

    var pdfThumbTick by mutableStateOf(0)
        private set

    private val selectedPages = mutableStateListOf<Page>()

    val currentUri: String? get() = state.document.path
    data class MissingDocument(val id: String, val uri: String, val snapshot: org.json.JSONObject, val prefix: String)
    var missingDocument by mutableStateOf<MissingDocument?>(null)
    val visibleDocumentId: String get() = missingDocument?.id ?: if (canvasOpen) infinite.document.identity.documentId else documentOwner.state.document.identity.documentId
    val visibleDocumentUri: String? get() = missingDocument?.uri ?: if (canvasOpen) infinite.document.path else currentUri
    suspend fun rediscoverMissing(): Boolean {
        val missing=missingDocument ?: return false
        return try {
            val uri=withContext(Dispatchers.IO) { notebookStorage.rediscover(missing.id,workspaceRoots()) }
            if(uri==null) { message=appContext.getString(R.string.missing_not_found); false } else relocateMissing(uri)
        } catch(e: java.util.concurrent.CancellationException) {throw e
        } catch(e: Exception) { message=e.message ?: appContext.getString(R.string.missing_search_failed); false }
    }
    suspend fun relocateMissing(uri: String): Boolean {
        val missing = missingDocument ?: return false
        return try {
            withContext(Dispatchers.IO) {
                val coroutine=kotlinx.coroutines.currentCoroutineContext()
                val identity = notebookStorage.ensure(uri, "", if (missing.snapshot.optBoolean(missing.prefix + "Canvas")) "xcanvas" else "xnote") {coroutine.ensureActive()}
                require(missing.id.isBlank() || identity.documentId == missing.id) { appContext.getString(R.string.missing_wrong_file) }
                if (!notebookStorage.registry.sameLocation(missing.uri, uri)) notebookStorage.registry.markUnavailable(missing.uri)
            }
            if (missing.snapshot.optBoolean(missing.prefix + "Canvas")) openCanvasAsync(uri,null) else openAsync(uri)
            if (missingDocument != null) return false
            restorePanePosition(missing.snapshot,missing.prefix)
            true
        } catch(e: java.util.concurrent.CancellationException) {throw e
        } catch (e: Exception) { message = e.message ?: appContext.getString(R.string.missing_relocate_failed); false }
    }
    private fun restorePanePosition(json: org.json.JSONObject, prefix: String) {
        if (missingDocument != null) return
        if (canvasOpen) {
            val v = com.xnotes.core.infinite.Waypoint("",json.optDouble(prefix+"CX",0.0),json.optDouble(prefix+"CY",0.0),json.optDouble(prefix+"CZ",1.0).coerceIn(.05,20.0))
            infinite.document.lastView=v; infinite.viewport.apply(v); infinite.view.publish()
        } else {
            val z=if(prefix=="primary") "primaryZoom" else "zoom"
            val x=if(prefix=="primary") "primaryX" else "x"
            val y=if(prefix=="primary") "primaryY" else "y"
            state.pendingInitialView=InitialView.Restore(json.optDouble(z,1.0).coerceIn(.05,20.0),json.optDouble(x,0.0),json.optDouble(y,0.0))
            state.didInitialFit=false; view.requestLayout(); view.requestRender()
        }
    }

    val bookmarks: List<Bookmark> get() = state.document.bookmarks.sortedBy { it.page }

    val controller: InteractionController = InteractionController(
        state,
        history,
        textMeasurer,
        requestRender = { onRender() },
        onContentChanged = { refreshContent() },
        onViewChanged = { refreshView() },
        onPinchEngaged = { zoomPillShown++ },
        onSelectionChanged = { selected -> hasSelection = selected; flowSelTick++; refreshTextBar() },
        onToolChanged = { t ->
            proPenInput.selected(t)
            tool = t
            if (t != Tool.TEXT) {
                endTableEdit()
                tableMenu = null
            }
        },
        onTextEditStart = { field -> editingField = field; refreshTextBar() },
        onTextEditEnd = { editingField = null; refreshTextBar() },
        onSelectionMenu = { rect -> selectionMenu = rect },
        onScreenshotMenu = { rect -> screenshotMenu = rect },
        onContextMenu = { vp, content, locked -> contextMenu = ContextMenuTarget(vp.x, vp.y, content, locked) },
        onAddPageAtEnd = { addPageAtEnd() },
        onHaptic = { runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } },
    ).also { it.onContentTransactionChanged = ::contentTransactionChanged }

    private val deadKeys = DeadKeyLatch { accent, ch ->
        android.view.KeyCharacterMap.getDeadChar(accent, ch)
    }

    val flowText: FlowTextController = FlowTextController(
        state,
        history,
        flow = { state.document.flow },
        frame = { publishedFlow?.frame },
        slotHeight = { flowLayout.defaultSlotHeight(state.document.flow) },
        onChanged = { live -> onFlowChanged(live) },
        onFlushed = { onFlowFlushed() },
        onSessionChanged = { active -> onFlowSessionChanged(active) },
        onViewChanged = { refreshView() },
        requestRender = { onRender() },
    ).also { ctrl ->
        controller.flowText = ctrl
        ctrl.onTransactionChanged = ::contentTransactionChanged
        controller.boxReveal = { para -> revealedMathIn(para) }
        controller.onBoxTyping = { typing ->
            boxTyping = typing
            boxRevealedMath = -1L
            flowSelTick++
        }
        ctrl.onHaptic = {
            runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
        }
        ctrl.onCaretChanged = {
            flowSelTick++
            flowContextMenu = null
            deadKeys.clear()
            // A dismissal only covers the slash it was made against: stepping back onto
            // or before it means the user is starting over, so the menu may open again.
            slashDismissed = slashDismissed?.takeIf { d ->
                val at = ctrl.selection.normalized().start
                at.para == d.para && at.offset > d.offset
            }
            emojiDismissed = emojiDismissed?.takeIf { d ->
                val at = ctrl.selection.normalized().start
                at.para == d.para && at.offset > d.offset
            }
            // Typing re-filters the menu, so any arrowed-to row stops meaning anything.
            slashSelected = -1
            emojiSelected = -1
            // Walking out of a formula is what releases the edge it was held at.
            if (mathHeld >= 0L && !heldMathHoldsCaret()) mathHeld = -1L
            // Opening or closing a formula changes how the paragraph is shaped,
            // not just where the caret sits, so the frame has to be laid out
            // again. Nothing else here does: a caret move cannot otherwise
            // reshape. The comparison is against what is published rather than
            // what was last asked for, because an edit lays out before it moves
            // the caret and can leave a frame behind that neither one matches.
            val box = ctrl.box
            if (box != null) {
                // A box sets its own text: opening or closing a formula there is its layout's to redo.
                val key = revealedMathKey()
                if (key != boxRevealedMath) {
                    boxRevealedMath = key
                    box.item.reflow()
                    onRender()
                }
            } else if (revealedMathKey() != revealedMath) {
                republishFlow(invalidate = true)
                onRender()
            }
        }
        ctrl.onSlashEnter = { commitSlashMenu() }
        ctrl.onEmojiEnter = { commitEmojiMenu() }
        ctrl.styleAt = { pos -> mathStyleAt(pos) }
        ctrl.onContextMenu = { viewport -> flowContextMenu = flowMenuAnchor(viewport) }
        ctrl.gated = { tableEditLive() }
        ctrl.onTableHold = { table ->
            tableMenu = table
            tableChromeTick++
        }
        ctrl.onGatedTap = { endTableEdit() }
        ctrl.caretMetricsFor = { style ->
            val flow = ctrl.surface.flow
            val para = flow.paragraphs.getOrNull(ctrl.selection.normalized().start.para) ?: Paragraph()
            textMeasurer.metrics(com.xnotes.core.text.resolveFont(flow, para, style))
        }
    }

    var flowSelTick by mutableStateOf(0)
        private set

    private val liveFlow: com.xnotes.core.text.TextFlow get() = flowText.surface.flow

    var boxTyping by mutableStateOf(false)
        private set

    private val flowInput = com.xnotes.canvas.FlowInput(view, flowText, { flowText.surface.flow })
        .also {
            view.flowInput = it
            it.onPaste = { pastePlainAtCaret() }
            it.onBackspaceSpecial = { flowBackspaceSpecial() }
            it.onForwardDeleteSpecial = { flowForwardDeleteSpecial() }
        }

    var flowEditingActive by mutableStateOf(false)
        private set

    private val pdfTexts = object : com.xnotes.canvas.PdfTextSource {
        private fun pdfPageOf(page: Int): Int? = state.document.pages.getOrNull(page)?.pdfKey

        override fun peek(page: Int) = pdfPageOf(page)?.let { pdfSource?.text?.peek(it) }

        override fun prefetch(page: Int) {
            pdfPageOf(page)?.let { pdfSource?.text?.prefetch(it) }
        }

        override fun request(page: Int, onReady: (com.xnotes.core.pdf.PageText?) -> Unit) {
            val src = pdfSource
            val pdf = pdfPageOf(page)
            if (src == null || pdf == null) return onReady(null)
            src.text.request(pdf) { text -> view.post { if (pdfSource === src) onReady(text) } }
        }
    }

    val pdfText = com.xnotes.canvas.PdfTextController(
        state, pdfTexts, onViewChanged = { refreshView() }, requestRender = { onRender() },
    ).also { ctrl ->
        controller.pdfText = ctrl
        ctrl.onHaptic = {
            runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
        }
        ctrl.onSettled = { pdfTextMenu = ctrl.menuAnchor() }
        ctrl.onCleared = { pdfTextMenu = null }
        ctrl.onMarked = { sel -> controller.configFor(Tool.MARKUP).markupMode.type?.let { markSelection(sel, it) } }
        ctrl.drawMark = { r, page, quads ->
            val cfg = controller.configFor(Tool.MARKUP)
            val type = cfg.markupMode.type
            val p = state.document.pages.getOrNull(page)
            if (type != null && p != null) {
                val mark = TextMarkup("", type, controller.inkColor.withAlpha(255), cfg.markupIntensity, quads, "", null, 0L, 0L)
                markupOverlay.paintOn(r, page, p, listOf(mark))
            }
        }
    }

    fun markPdfSelection(type: MarkupType) {
        pdfText.selection?.let { markSelection(it, type) }
    }

    fun markSelection(sel: com.xnotes.core.pdf.TextSelection, type: MarkupType) {
        val intensity = controller.configFor(Tool.MARKUP).markupIntensity
        val color = controller.inkColor
        readPdfTexts(sel.start.page..sel.end.page) { texts ->
            pdfText.clear()
            val made = com.xnotes.core.pdf.Markups.of(sel, { texts[it] }, type, color, intensity, System.currentTimeMillis())
            val pages = state.document.pages
            val steps = made.groupBy({ it.first }, { it.second })
                .mapNotNull { (i, marks) -> pages.getOrNull(i)?.let { AddMarkups(it, marks) } }
            if (steps.isNotEmpty()) applyMarkupEdit(steps.singleOrNull() ?: CompositeCommand(steps))
        }
    }

    class MarkupMenu(val page: Int, val markup: TextMarkup, val anchor: Rect, val openLink: (() -> Unit)?)

    var markupMenu by mutableStateOf<MarkupMenu?>(null)
        private set

    var markupNote by mutableStateOf<MarkupMenu?>(null)
        private set

    private class MarkupHit(val page: Int, val markup: TextMarkup, val local: Pt?)

    private fun markupHit(at: Pt): MarkupHit? {
        noteIcons.at(at)?.let { return MarkupHit(it.page, it.markup, null) }
        val content = state.viewportToContent(at)
        val pageIndex = state.pageIndexAtContent(content) ?: return null
        val page = state.document.pages.getOrNull(pageIndex) ?: return null
        if (page.markups.isEmpty()) return null
        val local = state.toPageSpace(pageIndex, content)
        // Markups lie on the page as it was before room was inserted, and room holds none.
        val at = page.sourcePoint(local) ?: return null
        val ptPerPx = 72.0 / state.document.dpi
        val m = MarkupPainter.markupAt(page.markups, at.x * ptPerPx, at.y * ptPerPx, markupSlopPt()) ?: return null
        return MarkupHit(pageIndex, m, at)
    }

    private fun markupSlopPt(): Double = AUTO_LINK_SLOP_DP * state.devicePxPerDp / state.zoom * 72.0 / state.document.dpi

    private fun tapMarkup(at: Pt, withLink: Boolean): Boolean {
        val hit = markupHit(at) ?: return false
        val anchor = markupAnchor(hit.page, hit.markup) ?: return false
        if (hit.markup.note != null && notePeek?.markup !== hit.markup) {
            markupMenu = null
            notePeekSize = null
            notePeek = NotePeek(hit.page, hit.markup, anchor, state.viewportW, state.viewportH)
            return true
        }
        notePeek = null
        val local = hit.local
        val ptPerPx = 72.0 / state.document.dpi
        val link = if (withLink && local != null) {
            linkOpener(state.document.pages[hit.page], (local.x * ptPerPx).toFloat(), (local.y * ptPerPx).toFloat(), markupSlopPt().toFloat())
        } else {
            null
        }
        markupMenu = MarkupMenu(hit.page, hit.markup, anchor, link)
        return true
    }

    private fun linkOpener(page: Page, x: Float, y: Float, slop: Float): (() -> Unit)? {
        val src = pdfSource ?: return null
        val pdfIdx = page.pdfKey ?: return null
        if (src.hasLinks(pdfIdx)) src.linkAt(pdfIdx, x, y)?.let { return { followLink(it) } }
        val text = src.text.peek(pdfIdx) ?: return null
        val link = com.xnotes.core.pdf.PageLinks.at(text, x, y, slop) ?: return null
        return { openUrl(link.uri) }
    }

    private fun markupAnchor(pageIndex: Int, m: TextMarkup): Rect? {
        val b = MarkupPainter.bounds(m) ?: return null
        if (pageIndex !in state.pageRects.indices) return null
        val s = state.document.dpi / 72.0
        val shown = state.document.pages[pageIndex].displayRects(Rect(b.x * s, b.y * s, b.w * s, b.h * s))
        if (shown.isEmpty()) return null
        val c = state.fromPageSpaceRect(pageIndex, shown.reduce { acc, r -> acc.union(r) })
        val tl = state.contentToViewport(Pt(c.left, c.top))
        val br = state.contentToViewport(Pt(c.right, c.bottom))
        val marks = Rect(tl.x, tl.y, br.x - tl.x, br.y - tl.y)
        if (m.note == null) return marks
        return noteIcons.iconOf(pageIndex, m)?.let { marks.union(noteIcons.bounds(it)) } ?: marks
    }

    fun dismissMarkupMenu() {
        markupMenu = null
    }

    class NotePeek(val page: Int, val markup: TextMarkup, val openedAt: Rect, val viewW: Int, val viewH: Int)

    var notePeek by mutableStateOf<NotePeek?>(null)
        private set

    var notePeekTick by mutableStateOf(0)
        private set

    private var notePeekSize: Pair<Int, Int>? = null

    fun notePeekLaidOut(w: Int, h: Int) {
        notePeekSize = w to h
    }

    fun notePeekRect(w: Int, h: Int): Rect? {
        val peek = notePeek ?: return null
        val now = markupAnchor(peek.page, peek.markup) ?: return null
        val open = peek.openedAt
        val gap = NOTE_PEEK_GAP_DP * state.devicePxPerDp
        val margin = NOTE_PEEK_MARGIN_DP * state.devicePxPerDp
        val above = open.top - gap - h >= margin
        val x = (open.centerX - w / 2.0).coerceIn(margin, maxOf(margin, peek.viewW - w - margin))
        val y = (if (above) open.top - gap - h else open.bottom + gap).coerceIn(margin, maxOf(margin, peek.viewH - h - margin))
        val dy = if (above) now.top - open.top else now.bottom - open.bottom
        return Rect(x + now.centerX - open.centerX, y + dy, w.toDouble(), h.toDouble())
    }

    private fun followNotePeek() {
        val peek = notePeek ?: return
        val page = state.document.pages.getOrNull(peek.page)
        if (page == null || page.markups.none { it === peek.markup } || peek.page !in state.drawablePageRange()) {
            notePeek = null
            return
        }
        notePeekTick++
        val (w, h) = notePeekSize ?: return
        val r = notePeekRect(w, h)
        if (r == null || !r.intersects(Rect(0.0, 0.0, state.viewportW.toDouble(), state.viewportH.toDouble()))) notePeek = null
    }

    private fun tapClosesNotePeek(at: Pt): Boolean {
        val peek = notePeek ?: return false
        if (markupHit(at)?.markup === peek.markup) return false
        notePeek = null
        return true
    }

    private fun replaceMenuMarkup(after: (TextMarkup) -> TextMarkup) {
        val menu = markupMenu ?: markupNote ?: return
        markupMenu = null
        val page = state.document.pages.getOrNull(menu.page) ?: return
        if (page.markups.none { it === menu.markup }) return
        applyMarkupEdit(ReplaceMarkup(page, menu.markup, after(menu.markup)))
    }

    fun recolorMarkup(color: Rgba) = replaceMenuMarkup { it.copy(color = color.withAlpha(255), modified = System.currentTimeMillis()) }

    fun retypeMarkup(type: MarkupType) = replaceMenuMarkup { it.copy(type = type, modified = System.currentTimeMillis()) }

    fun deleteMarkup() {
        val menu = markupMenu ?: return
        markupMenu = null
        val page = state.document.pages.getOrNull(menu.page) ?: return
        if (page.markups.none { it === menu.markup }) return
        applyMarkupEdit(RemoveMarkup(page, menu.markup))
    }

    fun copyMarkupText() {
        val menu = markupMenu ?: return
        markupMenu = null
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(appContext.getString(R.string.copy), menu.markup.text))
    }

    fun openMarkupLink() {
        val open = markupMenu?.openLink ?: return
        markupMenu = null
        open()
    }

    fun editMarkupNote() {
        markupNote = markupMenu ?: return
        markupMenu = null
    }

    fun saveMarkupNote(text: String) {
        val note = text.replace("\r\n", "\n").takeIf { it.isNotBlank() }
        if (note != markupNote?.markup?.note) replaceMenuMarkup { it.copy(note = note, modified = System.currentTimeMillis()) }
        markupNote = null
    }

    fun dismissMarkupNote() {
        markupNote = null
    }

    private fun readPdfTexts(pages: IntRange, then: (Map<Int, com.xnotes.core.pdf.PageText>) -> Unit) {
        val got = HashMap<Int, com.xnotes.core.pdf.PageText>()
        val missing = ArrayList<Int>()
        for (p in pages) {
            val t = pdfTexts.peek(p)
            if (t != null) got[p] = t else if (state.document.pages.getOrNull(p)?.pdfPage != null) missing += p
        }
        if (missing.isEmpty()) return then(got)
        var left = missing.size
        for (p in missing) {
            pdfTexts.request(p) { t ->
                if (t != null) got[p] = t
                if (--left == 0) then(got)
            }
        }
    }

    private val searchTints = com.xnotes.canvas.SearchTints(
        state, pdfTexts, frame = { publishedFlow?.frame }, onViewChanged = { refreshView() }, requestRender = { onRender() },
    ).also { controller.searchTints = it }

    private val markupOverlay = com.xnotes.canvas.MarkupOverlay(state) { pdfPageFilter() }.also {
        controller.markupOverlay = it
        controller.pdfFilter = { pdfPageFilter() }
    }

    private val noteIcons = com.xnotes.canvas.NoteIcons(state).also { controller.noteIcons = it }

    var pdfTextMenu by mutableStateOf<Rect?>(null)
        private set

    private var canvasTouched = false

    private val showPdfTextMenu = Runnable {
        if (!canvasTouched && pdfText.selection != null) pdfTextMenu = pdfText.menuAnchor()
    }

    private fun settlePdfTextMenu() {
        if (pdfText.selection == null) return
        pdfTextMenu = null
        view.removeCallbacks(showPdfTextMenu)
        view.postDelayed(showPdfTextMenu, PDF_TEXT_MENU_SETTLE_MS)
    }

    fun dismissPdfTextMenu() {
        pdfTextMenu = null
    }

    private fun withPdfSelectionText(use: (String) -> Unit) {
        val sel = pdfText.selection ?: return
        val src = pdfSource ?: return
        val pdfPages = (sel.start.page..sel.end.page).associateWith { state.document.pages.getOrNull(it)?.pdfKey }
        if (pdfPages.values.all { it == null || src.text.peek(it) != null }) {
            use(sel.text { page -> pdfPages[page]?.let { src.text.peek(it) } })
            return
        }
        autosaveScope.launch {
            val text = withContext(Dispatchers.IO) { sel.text { page -> pdfPages[page]?.let { src.text.get(it) } } }
            if (pdfSource === src) use(text)
        }
    }

    fun copyPdfText() {
        withPdfSelectionText { text ->
            val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as? android.content.ClipboardManager ?: return@withPdfSelectionText
            runCatching { cm.setPrimaryClip(android.content.ClipData.newPlainText("xnotes text", text)) }
        }
        pdfText.clear()
    }

    fun pdfTextActions(): List<Pair<String, android.content.ComponentName>> {
        val pm = appContext.packageManager
        val query = android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).setType("text/plain")
        val found = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(query, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(query, 0)
        }
        return found.map { it.loadLabel(pm).toString() to android.content.ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    }

    fun processPdfText(app: android.content.ComponentName) {
        withPdfSelectionText { text ->
            val intent = android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .setComponent(app)
                .putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, text.take(PROCESS_TEXT_MAX))
                .putExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            runCatching { viewContext.startActivity(intent) }
        }
        pdfText.clear()
    }

    private fun clipboardText(): String? {
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return null
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        return clip.getItemAt(0).coerceToText(appContext)?.toString()?.takeIf { it.isNotEmpty() }
    }

    fun clipboardHasText(): Boolean = com.xnotes.platform.SystemClipboard.hasText(appContext)

    var flowContextMenu by mutableStateOf<Rect?>(null)
        private set

    fun dismissFlowContextMenu() {
        flowContextMenu = null
    }

    private fun flowMenuAnchor(fallback: Pt): Rect {
        val sel = flowText.selection.normalized()
        val surface = flowText.surface
        val rects = surface.frame?.let { f ->
            val local = if (sel.collapsed) listOfNotNull(f.caretRect(sel.end)) else f.selectionRects(sel)
            local.mapNotNull { (pi, r) -> surface.toContent(pi, r) }
        }.orEmpty()
        if (rects.isEmpty()) return Rect(fallback.x, fallback.y, 0.0, 0.0)
        val tl = state.contentToViewport(Pt(rects.minOf { it.left }, rects.minOf { it.top }))
        val br = state.contentToViewport(Pt(rects.maxOf { it.right }, rects.maxOf { it.bottom }))
        return Rect(tl.x, tl.y, br.x - tl.x, br.y - tl.y)
    }

    fun pastePlainAtCaret() {
        if (!flowText.active) return
        val text = clipboardText() ?: return
        flowText.replaceExternal(flowText.selection, text)
    }

    fun pasteMarkdownAtCaret() {
        if (flowText.box != null) return pastePlainAtCaret() // tables, code and quotes have no place in a box
        if (!flowText.active) return
        val text = clipboardText() ?: return
        val caretSize = flowCaretStyle().sizePt
        val paras = com.xnotes.core.text.MarkdownParser.parse(text, newTableDefaults.style, toolbarInk())
        if (caretSize != null) {
            for (p in paras) {
                if (p.headingLevel > 0) continue // its level sizes it
                for (run in p.runs) {
                    if (run.style.sizePt == null) run.style = run.style.copy(sizePt = caretSize)
                }
            }
        }
        // Pasted tables arrive with their text, so their columns can be fitted up front.
        val frame = publishedFlow?.frame
        val page = frame?.caretRect(flowText.selection.end)?.first ?: 0
        frame?.pages?.getOrNull(page)?.contentRect?.w?.let { width ->
            val cells = CellIndex(paras)
            for (b in cells.tables) {
                b.table.widths = flowLayout.fitColumns(state.document.flow, b.grid(paras), b.table.style, width)
            }
        }
        insertFlowParagraphs(paras)
    }

    fun pasteAsCodeAtCaret() {
        if (flowText.box != null) return pastePlainAtCaret()
        if (!flowText.active) return
        val text = clipboardText() ?: return
        val lang = settings.prefs.defaultCodeLanguage.takeIf { it != "plain" } ?: ""
        val style = CharStyle(sizePt = flowCaretStyle().sizePt)
        insertFlowParagraphs(
            text.split('\n').map { line ->
                Paragraph(
                    if (line.isEmpty()) mutableListOf() else mutableListOf(com.xnotes.core.text.Run(line, style)),
                    codeLang = lang,
                )
            },
        )
    }

    private fun insertFlowParagraphs(input: List<Paragraph>) {
        if (input.isEmpty()) return
        flowText.flushBurst()
        val flow = state.document.flow
        val ed = FlowEditor(flow)
        val cmds = mutableListOf<Command>()
        val sel = flowText.selection.normalized()
        var p = sel.start
        if (!sel.collapsed) {
            val (c, np) = ed.replaceRange(sel, "")
            c?.let(cmds::add)
            p = np
        }
        val caretPara = flow.paragraphs.getOrNull(p.para)
        val cellTable = caretPara?.table
        var paras: List<Paragraph> = if (cellTable == null) input else input.onEach {
            it.table = cellTable
            it.cellStart = false
            it.list = ListKind.NONE
            it.checked = false
            it.codeLang = null
            it.indent = 0
            it.rule = false
            it.breakBefore = false
            it.listStart = null
            it.quote = null
        }
        val lastIndex: Int
        when {
            caretPara == null -> {
                paras = withTableSeparators(paras, null, null)
                cmds.add(ed.insertParagraphs(0, paras))
                lastIndex = paras.size - 1
            }
            cellTable != null && caretPara.length == 0 -> {
                paras.first().cellStart = caretPara.cellStart
                cmds.add(ed.replaceParagraphs(p.para, 1, paras))
                lastIndex = p.para + paras.size - 1
            }
            caretPara.length == 0 && caretPara.isDefaultStyle() -> {
                // Pasting on an empty plain line replaces it, so no stray blank stays above.
                paras = withTableSeparators(paras, flow.paragraphs.getOrNull(p.para - 1), flow.paragraphs.getOrNull(p.para + 1))
                cmds.add(ed.replaceParagraphs(p.para, 1, paras))
                lastIndex = p.para + paras.size - 1
            }
            else -> {
                val (c2, _) = ed.replaceRange(FlowRange.caret(p), "\n")
                c2?.let(cmds::add)
                paras = withTableSeparators(paras, flow.paragraphs.getOrNull(p.para), flow.paragraphs.getOrNull(p.para + 1))
                cmds.add(ed.insertParagraphs(p.para + 1, paras))
                lastIndex = p.para + paras.size
            }
        }
        val cmd = if (cmds.size == 1) cmds[0] else CompositeCommand(cmds)
        val caretTo = FlowPos(lastIndex, flow.paragraphs.getOrNull(lastIndex)?.length ?: 0)
        flowText.commitEdit(cmd, caretTo)
    }

    private fun onFlowChanged(live: Boolean) {
        tableMenu = null
        state.document.dirty = true
        republishFlow(invalidate = !live)
        if (live) onRender() else refreshContent()
    }

    private fun onFlowFlushed() {
        refreshContent()
    }

    private fun onFlowSessionChanged(active: Boolean) {
        flowEditingActive = active
        deadKeys.clear()
        if (active) {
            flowInput.startSession()
        } else {
            flowContextMenu = null
            flowInput.endSession()
            // A session ended from outside (Escape) while a box was being typed in ends that typing too.
            if (controller.editingItem != null) controller.commitTextEdit(select = true)
            refreshContent()
        }
        onRender()
    }

    private fun onRender() {
        view.requestRender()
    }

    private val mathLanded = com.xnotes.platform.MathRendering.Listener { sized, idle -> onMathLanded(sized, idle) }

    @Volatile private var thumbsAwaitMath = false

    // Initialized before rebuildPdfSource() runs in the constructor.
    var numberingVersion by mutableStateOf(0)
        private set
    private var automaticFirstNumber = 1
    private var automaticBodyStart = 0

    init {
        com.xnotes.platform.MathRendering.addListener(mathLanded)
        if (pane == Pane.PRIMARY) reloadTemplateLibrary()
        view.input = { ev ->
            // Any fresh canvas touch quietly retires the flow action bar and still does its job.
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    flowContextMenu = null
                    tableMenu = null
                    pdfTextMenu = null
                    markupMenu = null
                    canvasTouched = true
                    onCanvasPress?.invoke()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    canvasTouched = false
                    settlePdfTextMenu()
                }
            }
            focusForPenInput(ev)
            proPenInput.touch(ev) { controller.onTouch(ev) }
        }
        view.crossPaneTouchGate.shouldBlock = { sibling?.stylusInContact == true }
        view.onTwoFingerTap = { dispatchTapGesture(preferences.twoFingerTap) }
        view.onThreeFingerTap = { dispatchTapGesture(preferences.threeFingerTap) }
        view.onFourFingerTap = { dispatchTapGesture(preferences.fourFingerTap) }
        view.onInputLost = {
            setAutoScroll(false)
            hostInputLost()
            proPenInput.surfaceDetached()
        }
        view.hover = { focusForPenInput(it); proPenInput.motion(it); controller.onHover(it) }
        view.genericMotion = { focusForPenInput(it); proPenInput.motion(it); controller.onGenericMotion(it) }
        view.drawOverlay = { renderer, _ -> controller.drawOverlay(renderer);referenceLocator.draw(renderer) }
        bindFrontInk()
        view.debugOverlay.frontHud = { controller.frontInk?.hud }
        view.debugOverlay.autoScrollHud = { if (autoScrollOn) autoScroll.secondsToEnd() else null }
        view.afterLayout = { refreshView() }
        view.onScrollbarScrolled = { refreshView() }
        // The canvas starts at built-in defaults; push any non-default global View settings
        // (mode/rotation/scroll direction/scrollbar) into it before the first document lands.
        onViewSettingsChanged(com.xnotes.canvas.ViewSettings(), viewSettings)
        view.onKey = { e -> e.action == android.view.KeyEvent.ACTION_DOWN && handleKeyDown(e) }
        controller.clipboardHasImage = { com.xnotes.platform.SystemClipboard.hasImage(appContext) }
        controller.onMarkupTap = { at, withLink -> tapMarkup(at, withLink) }
        controller.onTap = { at -> tapClosesNotePeek(at) }
        controller.onBareTap = { onCanvasTap?.invoke() }
        controller.onBookmarkCorner = { toggleBookmark(it) }
        controller.onUserDraggedView = { onCanvasDrag?.invoke() }
        controller.onAudioTap = { pageIndex, local -> tapAudio(pageIndex, local) }
        controller.onUserMovedView = { AudioPlayback.userMoved(this) }
        // Whatever is added while this note records takes the recording's moment.
        history.onPush = { command ->
            AudioRecording.stamp(this, command.added())
            sharedInkRegions = if (command is com.xnotes.core.history.AddItem || command is com.xnotes.core.history.AddItems) touchedRegions(command) else null
        }
        controller.onLinkTap = onLinkTap@{ pageIndex, pageLocal ->
            flowLinkAt(pageIndex, pageLocal)?.let {
                openUrl(it)
                return@onLinkTap true
            }
            val src = pdfSource ?: return@onLinkTap false
            val page = state.document.pages.getOrNull(pageIndex) ?: return@onLinkTap false
            val pdfIdx = page.pdfKey ?: return@onLinkTap false
            if (page.width <= 0.0 || page.height <= 0.0) return@onLinkTap false
            // Links lie on the page as it was before room was inserted, and room holds none.
            val at = page.sourcePoint(pageLocal) ?: return@onLinkTap false
            // Into PDF points, at the same dpi/72 the page renders with.
            val ptPerPx = 72.0 / state.document.dpi
            val x = (at.x * ptPerPx).toFloat()
            val y = (at.y * ptPerPx).toFloat()
            val slop = (AUTO_LINK_SLOP_DP * state.devicePxPerDp / state.zoom * ptPerPx).toFloat()
            if (src.hasLinks(pdfIdx)) {
                val link = src.linkAt(pdfIdx, x, y) ?: return@onLinkTap openAutoLink(src, pdfIdx, x, y, slop)
                followLink(link)
                true
            } else {
                // Not parsed yet: parse off the main thread, then open on the main thread. The tap
                // is not blocked or consumed; on the first tap of a page the link opens a moment later.
                src.requestLinks(pdfIdx) {
                    view.post {
                        if (pdfSource !== src) return@post
                        val link = src.linkAt(pdfIdx, x, y)
                        if (link != null) followLink(link) else openAutoLink(src, pdfIdx, x, y, slop)
                    }
                }
                false
            }
        }
        maybeAutoEnableFingerDraw()
        applySettings()
        rebuildPdfSource()
    }

    private var audioPage: Page? = null

    private fun pageOfAudio(item: com.xnotes.core.model.AudioItem): Page? {
        audioPage?.takeIf { p -> state.document.pages.any {it===p} && p.items.any { it === item } }?.let { return it }
        return state.document.pages.firstOrNull { p -> p.items.any { it === item } }.also { audioPage = it }
    }

    override fun audioRepaint(item: com.xnotes.core.model.AudioItem) {
        val page = pageOfAudio(item) ?: return
        if (!state.repairRegion(page, item.paintBounds())) state.invalidatePage(page)
        view.requestRender()
    }

    override fun holdsAudio(item: com.xnotes.core.model.AudioItem): Boolean = pageOfAudio(item) != null

    override fun audioPositionKey(rid: Int): String? = state.document.path?.let { "${documentKey(it)}#$rid" }

    override fun audioFailed() {
        message = appContext.getString(R.string.err_audio_unplayable)
    }

    override fun audioBusy() {
        message = appContext.getString(R.string.audio_off_while_recording)
    }

    fun startRecording() {
        if (canvasOpen) AudioRecording.start(infinite) else AudioRecording.start(this)
    }

    override fun freshRecordingId(): Int = com.xnotes.core.audio.RecordingIds.next(state.document.pages.flatMap { it.items })

    override fun placeRecording(audio: com.xnotes.core.model.AudioData, name: String, rid: Int) = placeAudio(audio, name, rid)

    override fun recordingMoved(item: com.xnotes.core.model.AudioItem, audio: com.xnotes.core.model.AudioData) {
        if (pageOfAudio(item) == null) return
        item.audio = audio
        state.document.dirty = true
        audioRepaint(item)
        refreshContent()
    }

    override val recordingKey: String get() = state.document.path?.let { "note|${documentKey(it)}" } ?: "note-session|$pane"

    override fun recordingRecoveryTarget():RecordingRecoveryTarget?=noteRecordingTarget(state.document.path==null)

    private fun noteRecordingTarget(includeSession:Boolean):RecordingRecoveryTarget? {
        val owner=documentOwner
        if(!noteOpen || canvasOpen || !owner.noteOpen || owner.canvasOpen || state.document!==owner.state.document) return null
        val model=owner.state.document;val id=model.identity.documentId
        val adoption=owner.sessionAdoptionSequence;val paneAdoption=sessionAdoptionSequence
        val keys=listOfNotNull(model.path?.let {"note|${owner.documentKey(it)}"},"note-session|$pane".takeIf {includeSession}).toSet()
        return RecordingRecoveryTarget(owner,model,model.snapshotOwnerToken,DocumentKind.NOTE,id,keys,owner.imageDir,owner.title,
            isCurrent={sessionOwner.isCurrent() && owner.sessionOwner.isCurrent() && documentOwner===owner && owner.documentOwner===owner &&
                noteOpen && owner.noteOpen && !canvasOpen && !owner.canvasOpen && state.document===model && owner.state.document===model &&
                sessionAdoptionSequence==paneAdoption && owner.sessionAdoptionSequence==adoption && model.identity.documentId==id},
            recordings={rid->model.pages.flatMap {it.items}.filterIsInstance<com.xnotes.core.model.AudioItem>().filter {it.rid==rid}},
            holds={item->model.pages.any {page->page.items.any {it===item}}})
    }

    private fun canvasRecordingTarget(canvas:InfiniteEditor):RecordingRecoveryTarget? {
        val owner=documentOwner
        if(!noteOpen || !canvasOpen || owner!==this || infiniteOrNull!==canvas) return null
        val model=canvas.document;val id=model.identity.documentId;val adoption=sessionAdoptionSequence
        return RecordingRecoveryTarget(canvas,model,model.snapshotOwnerToken,DocumentKind.CANVAS,id,
            listOfNotNull(model.path?.let {"canvas|$it"},"canvas-session".takeIf {model.path==null}).toSet(),imageDir,canvas.title,
            isCurrent={sessionOwner.isCurrent() && documentOwner===this && noteOpen && canvasOpen && infiniteOrNull===canvas &&
                canvas.document===model && sessionAdoptionSequence==adoption && model.identity.documentId==id},
            recordings={rid->model.items.filterIsInstance<com.xnotes.core.model.AudioItem>().filter {it.rid==rid}},
            holds={item->model.items.any {it===item}})
    }

    private fun recoverRecordings(fromSession: Boolean) {
        val target=noteRecordingTarget(fromSession) ?: return
        fun attempt(tries:Int) {view.postDelayed({
            if(!target.isCurrent()) return@postDelayed
            if (!state.didInitialFit || state.viewportW <= 0) {
                if (tries < 40) attempt(tries + 1)
                return@postDelayed
            }
            AudioRecording.recover(target)
        }, 250L)}
        attempt(0)
    }

    override fun recordingMessage(text: String, action: Pair<String, () -> Unit>?) = say(text, action)

    override val recordingDir: java.io.File get() = imageDir

    override val recordingTitle: String get() = title

    private fun tapAudio(pageIndex: Int, local: com.xnotes.core.geometry.Pt): Boolean {
        val page = state.document.pages.getOrNull(pageIndex) ?: return false
        val item = page.items.lastOrNull { it is com.xnotes.core.model.AudioItem && it.contains(local) } as? com.xnotes.core.model.AudioItem
        if (item != null) {
            AudioPlayback.tap(this, item, local)
            return true
        }
        val s = AudioPlayback.session?.takeIf { it.owner === this } ?: return false
        val reach = INK_TAP_DP * state.devicePxPerDp / state.zoom
        val ink = page.items.lastOrNull { it.sync?.rid == s.item.rid && (it.contains(local) || it.intersectsCircle(local.x, local.y, reach)) }
            ?: return false
        AudioPlayback.playFromMoment(ink.sync!!.ms)
        return true
    }

    private var syncIndex: com.xnotes.core.audio.SyncIndex<Page>? = null
    private var syncIndexVersion = -1

    private fun syncIndexFor(rid: Int): com.xnotes.core.audio.SyncIndex<Page> {
        syncIndex?.takeIf { it.rid == rid && syncIndexVersion == contentVersion }?.let { return it }
        val items = state.document.pages.flatMap { p -> p.items.filter { it.sync?.rid == rid }.map { p to it } }
        return com.xnotes.core.audio.SyncIndex(rid, items).also {
            syncIndex = it
            syncIndexVersion = contentVersion
        }
    }

    override fun audioPlayhead(rid: Int?, from: Int, to: Int) {
        val prev = state.fade
        val next = rid?.let { com.xnotes.core.audio.InkFade(it, to) }
        state.fade = next
        if (prev == null && next == null) return
        if (prev == null || next == null || prev.rid != next.rid) {
            // The fade came, went or moved to another recording: the ink it faded or fades now paints
            // again, rebuilt behind the pages still showing, so nothing blinks.
            val regions = HashMap<Page, Rect>()
            for (page in state.document.pages) for (item in page.items) {
                if (prev?.fades(item) != true && next?.fades(item) != true) continue
                val b = item.paintBounds()
                regions[page] = regions[page]?.union(b) ?: b
            }
            state.refreshInkRegions(regions)
            view.requestRender()
            return
        }
        if (from == to) return
        // Only what the playhead passed changes, either way: repaint just where it lies.
        val crossed = syncIndexFor(next.rid).between(minOf(from, to), maxOf(from, to))
        if (crossed.isEmpty()) return
        val wide = HashMap<Page, Rect>()
        for ((page, entries) in crossed.groupBy { it.place }) {
            val region = entries.map { it.item.paintBounds() }.reduce { a, b -> a.union(b) }
            if (entries.size > MANY_CROSSED) wide[page] = region
            else if (!state.repairRegion(page, region)) state.invalidatePage(page)
        }
        state.refreshInkRegions(wide)
        if (to > from && AudioPlayback.follow && AudioPlayback.session?.playing == true) crossed.last().let { followInk(it.place, it.item) }
        view.requestRender()
    }

    private fun followInk(page: Page, item: com.xnotes.core.model.CanvasItem) {
        val i = state.document.pages.indexOf(page)
        if (i < 0) return
        val bounds = state.fromPageSpaceRect(i, item.paintBounds())
        if (state.visibleContentRect().let { v -> v.contains(bounds.topLeft) && v.contains(com.xnotes.core.geometry.Pt(bounds.right, bounds.bottom)) }) return
        if (!state.verticalScroll || i !in state.drawablePageRange()) state.goToPage(i)
        state.scrollIntoView(bounds, FOLLOW_MARGIN_DP * state.devicePxPerDp)
        refreshView()
    }

    override fun selectedAudio(): com.xnotes.core.model.AudioItem? = controller.selectedItems().singleOrNull() as? com.xnotes.core.model.AudioItem

    override fun playSelectedAudio() {
        val item = selectedAudio() ?: return
        val s = AudioPlayback.session
        if (s != null && s.item === item) AudioPlayback.toggle() else AudioPlayback.open(this, item)
    }

    override fun renameSelectedAudio(name: String) {
        val item = selectedAudio() ?: return
        val next = name.trim()
        if (next.isEmpty() || next == item.name) return
        val command = com.xnotes.core.history.RenameAudio(item, item.name, next)
        command.redo()
        history.push(command)
        audioRepaint(item)
        state.document.dirty = true
        refreshContent()
    }

    override fun unlinkSelectedAudio() {
        val item = selectedAudio() ?: return
        val pages = ArrayList<Page>()
        val marks = ArrayList<Pair<com.xnotes.core.model.CanvasItem, com.xnotes.core.model.SyncMark>>()
        for (page in state.document.pages) {
            var any = false
            for (it in page.items) it.sync?.takeIf { m -> m.rid == item.rid }?.let { m -> marks.add(it to m); any = true }
            if (any) pages.add(page)
        }
        if (marks.isEmpty()) {
            message = appContext.getString(R.string.audio_nothing_linked)
            return
        }
        val command = com.xnotes.core.history.UnlinkSync(marks)
        command.redo()
        history.push(command)
        // A playback of it was fading that ink; it draws plain now.
        if (state.fade?.rid == item.rid) for (page in pages) state.invalidatePage(page)
        state.document.dirty = true
        refreshContent()
        view.requestRender()
        say(appContext.getString(R.string.audio_unlinked), appContext.getString(R.string.undo) to { undo() })
    }

    override val hasClipboardItems: Boolean get() = controller.hasClipboardItems()
    override val clipboardHasImage: Boolean get() = com.xnotes.platform.SystemClipboard.hasImage(appContext)

    override fun copySelection() = controller.copySelection()
    override fun cutSelection() = controller.cutSelection()
    override fun duplicateSelection() = controller.duplicateSelection()
    override fun lockSelection() = controller.lockSelection()
    override fun unlockItem(item: com.xnotes.core.model.CanvasItem) = controller.unlockItem(item)
    override fun dismissSelectionMenu() { selectionMenu = null }
    override fun dismissContextMenu() { contextMenu = null }
    fun dismissScreenshot() = controller.clearScreenshot()

    private fun renderScreenshotBitmap() = controller.screenshotRect?.let { rect ->
        runCatching { renderRegionBitmap(rect) }.getOrNull()
    }

    fun duplicateScreenshot() {
        val rect = controller.screenshotRect ?: return
        val index = state.pageIndexAtContent(rect.center) ?: state.currentPageIndex()
        val page = state.document.pages.getOrNull(index)
        if (page != null && !page.layers.writable) { say(appContext.getString(R.string.layers_not_writable)); return }
        val bmp = runCatching { renderRegionBitmap(rect) }.getOrNull()
        val file = bmp?.let { b ->
            runCatching {
                java.io.File.createTempFile("img", ".png", imageDir).also { f ->
                    java.io.FileOutputStream(f).use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                }
            }.getOrNull()
        }
        controller.clearScreenshot()
        controller.switchBackAfterScreenshot()
        if (file == null || bmp == null || page == null) {
            file?.delete()
            message = appContext.getString(R.string.err_copy_image)
            return
        }
        val cover = state.footprint(page)
        val scale = minOf(1.0, cover.w * 0.9 / rect.w, cover.h * 0.9 / rect.h)
        val w = rect.w * scale
        val h = rect.h * scale
        val at = state.toPageSpace(index, rect.topLeft)
        val gap = 24.0 // content px between the capture and its copy
        val x = when {
            at.x + rect.w + gap + w <= cover.right -> at.x + rect.w + gap
            at.x - gap - w >= cover.left -> at.x - gap - w
            else -> at.x
        }
        val y = if (x == at.x) at.y + rect.h + gap else at.y
        val placed = Rect(
            x.coerceIn(cover.left, (cover.right - w).coerceAtLeast(cover.left)),
            y.coerceIn(cover.top, (cover.bottom - h).coerceAtLeast(cover.top)),
            w, h,
        )
        val item = ImageItem(ImageData(file, bmp.width, bmp.height), placed)
        page.items.add(item)
        state.appendToCache(page, item)
        history.push(AddItem(page, item))
        state.document.dirty = true
        refreshContent()
        controller.selectPlaced(index, listOf(item))
        view.requestRender()
    }

    fun finishScreenshot() {
        controller.clearScreenshot()
        controller.switchBackAfterScreenshot()
    }

    fun copyScreenshotAsImage(): Boolean {
        val bmp = renderScreenshotBitmap()
        val ok = bmp != null && com.xnotes.platform.SystemClipboard.putImage(appContext, bmp, "xnotes capture")
        if (ok) finishScreenshot()
        message = if (ok) appContext.getString(R.string.image_copied) else appContext.getString(R.string.err_copy_image)
        return ok
    }

    fun exportScreenshotImage(): java.io.File? {
        val file = renderScreenshotBitmap()?.let { com.xnotes.platform.ShareFiles.png(appContext, it, state.document.title) }
            ?.takeIf { it.length() > 0 }
        if (file == null) message = appContext.getString(R.string.err_share_image)
        return file
    }

    fun screenshotImageForShare(keepTool: Boolean = false): java.io.File? = exportScreenshotImage()?.also {
        if (keepTool) controller.clearScreenshot() else finishScreenshot()
    }

    override fun canCropSelection(): Boolean = controller.selectedItems().singleOrNull() is ImageItem

    override var cropFrame by mutableStateOf<CropFrame?>(null)
        private set

    private var cropping: ImageItem? = null

    override fun startCrop() {
        val item = controller.selectedItems().singleOrNull() as? ImageItem ?: return
        val index = itemPageLocator()(item)?.let { page -> state.document.pages.indexOfFirst { it === page } }?.takeIf { it >= 0 } ?: return
        controller.clearSelection()
        cropping = item
        val c = state.contentToViewport(state.fromPageSpace(index, item.rect.center))
        cropFrame = CropFrame(
            c.x.toFloat(), c.y.toFloat(), (item.rect.w * state.zoom).toFloat(), (item.rect.h * state.zoom).toFloat(),
            (Math.toDegrees(item.angle) + state.rotationDeg).toFloat(),
        )
    }

    override fun finishCrop(part: Rect?) {
        val item = cropping ?: return
        cropping = null
        cropFrame = null
        if (part == null || com.xnotes.core.model.ImageCrop.isWhole(part)) return
        val image = item.image
        val source = com.xnotes.core.model.ImageCrop.sourceRect(item, image.width, image.height, part)
        autosaveScope.launch {
            val cut = withContext(Dispatchers.IO) { com.xnotes.platform.ImageCropper.crop(image.file, image.width, image.height, source, imageDir) }
            if (cut == null || item.image !== image) {
                if (cut == null) message = appContext.getString(R.string.err_crop)
                return@launch
            }
            val cmd = com.xnotes.core.history.ReplaceImage(item, image to item.rect, cut to com.xnotes.core.model.ImageCrop.croppedRect(item, part))
            val was = touchedRegions(cmd)
            cmd.redo()
            history.push(cmd)
            state.document.dirty = true
            spanning(was, touchedRegions(cmd))?.let { state.repairInkRegions(it) } ?: state.refreshAllInk()
            refreshContent()
            view.requestRender()
        }
    }

    override fun copySelectionAsImage() {
        val bmp = renderSelectionBitmap()
        val ok = bmp != null && com.xnotes.platform.SystemClipboard.putImage(appContext, bmp, "xnotes selection")
        message = appContext.getString(if (ok) R.string.image_copied else R.string.err_copy_image)
    }

    override fun selectionImageForShare(): java.io.File? {
        val file = renderSelectionBitmap()?.let { com.xnotes.platform.ShareFiles.png(appContext, it, state.document.title) }
        if (file == null) message = appContext.getString(R.string.err_share_image)
        return file
    }

    private fun renderSelectionBitmap(): android.graphics.Bitmap? {
        val picked = controller.selectedItems()
        if (picked.isEmpty()) return null
        val locate = itemPageLocator()
        var bounds: com.xnotes.core.geometry.Rect? = null
        for (item in picked) {
            val page = locate(item) ?: continue
            val pr = state.pageRects.getOrNull(state.document.pages.indexOfFirst { it === page }) ?: continue
            val cover = state.footprint(page)
            val box = item.paintBounds().translate(pr.left - cover.left, pr.top - cover.top)
            bounds = bounds?.union(box) ?: box
        }
        return bounds?.let { renderRegionBitmap(it, HashSet(picked)) }
    }

    private fun renderRegionBitmap(
        content: com.xnotes.core.geometry.Rect,
        only: Set<com.xnotes.core.model.CanvasItem>? = null,
    ): android.graphics.Bitmap? {
        if (content.w <= 0.0 || content.h <= 0.0) return null
        // 2x content for crispness, but cap the longest side so a big capture can't blow up memory.
        val maxDim = 4096.0
        val res = minOf(2.0, maxDim / content.w, maxDim / content.h).coerceAtLeast(0.05)
        val w = kotlin.math.ceil(content.w * res).toInt().coerceIn(1, maxDim.toInt())
        val h = kotlin.math.ceil(content.h * res).toInt().coerceIn(1, maxDim.toInt())
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        surface.fill(state.palette.desk) // the canvas/gap colour shows through any off-page area
        val r = surface.renderer()
        r.scale(res, res)
        r.translate(-content.left, -content.top) // content (left, top) -> output (0, 0)
        for (i in state.document.pages.indices) {
            val pr = state.pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(content)) continue
            val page = state.document.pages[i]
            r.withSave {
                r.clipRect(pr)
                val paper = state.paperColor(page)
                r.fillRect(pr, paper)
                val cover = state.footprint(page)
                r.translate(pr.left - cover.left, pr.top - cover.top) // into page space (past the margins)
                paintPaperStrips(r, page.paperStrips(state.document, paper))
                val local = com.xnotes.core.geometry.Rect.ltrb(
                    (content.left - pr.left).coerceAtLeast(0.0) + cover.left,
                    (content.top - pr.top).coerceAtLeast(0.0) + cover.top,
                    (content.right - pr.left).coerceAtMost(cover.w) + cover.left,
                    (content.bottom - pr.top).coerceAtMost(cover.h) + cover.top,
                )
                if (local.w > 0.0 && local.h > 0.0) {
                    // The user is waiting on this capture, so it skips ahead of other PDF renders.
                    com.xnotes.platform.PdfSource.withPriority(com.xnotes.platform.PdfPriority.INTERACTIVE) {
                        state.paintPageBackground?.invoke(page, r, res, local)
                    }
                }
                val showFlow = only == null && local.w > 0.0 && local.h > 0.0
                val items = itemsSnapshot(page).forExport().let { all -> if (only == null) all else all.filter { it in only } }
                PageLayers.paint(items, { if (showFlow) state.paintFlow?.invoke(page, r, local) }) { it.paint(r) }
            }
        }
        return surface.bitmap
    }

    override fun pasteItemsAt(content: com.xnotes.core.geometry.Pt) {
        controller.pasteItemsAt(content)
    }

    override fun pasteClipboardImageAt(content: com.xnotes.core.geometry.Pt) = pasteClipboardImage(content)

    private fun pasteClipboardImage(at: com.xnotes.core.geometry.Pt?) {
        autosaveScope.launch {
            val bytes = withContext(Dispatchers.IO) { com.xnotes.platform.SystemClipboard.imageBytes(appContext) }
            if (bytes != null) insertImageAt(bytes, at) else message = appContext.getString(R.string.err_clipboard_no_image)
        }
    }

    val pageNumbering: com.xnotes.core.model.PageNumbering
        get() {
            numberingVersion
            return com.xnotes.core.model.PageNumbering(pageCount, state.document.bodyStartPage ?: automaticBodyStart,
                if (state.document.bodyStartPage == null) automaticFirstNumber else 1)
        }

    val showBodyPageNumbers: Boolean
        get() {
            prefsVersion
            return settings.prefs.showBodyPageNumbers
        }

    fun setShowBodyPageNumbers(body: Boolean) {
        if (settings.prefs.showBodyPageNumbers == body) return
        val p = settings.prefs.copy(showBodyPageNumbers = body)
        settings = settings.copy(prefs = p)
        prefsVersion++
        sibling?.let { other ->
            other.settings = other.settings.copy(prefs = other.preferences.copy(showBodyPageNumbers = body))
            other.prefsVersion++
        }
        settingsRepo.save(settings)
    }

    fun pageDisplayLabel(index: Int): String {
        val numbering = pageNumbering
        return numbering.displayLabel(index, showBodyPageNumbers && numbering.hasBodyOffset)
    }

    fun pageDisplayTotal(index: Int): String {
        val numbering = pageNumbering
        return numbering.displayTotal(index, showBodyPageNumbers && numbering.hasBodyOffset)
    }

    fun setBodyStartPage(index: Int?): Boolean {
        if (index != null && index !in 0 until pageCount) return false
        state.document.bodyStartPage = index
        state.document.dirty = true
        dirty = true
        numberingVersion++
        scheduleAutosave()
        return true
    }

    private fun loadBodyStartFromPdf() {
        automaticBodyStart = 0
        automaticFirstNumber = 1
        numberingVersion++
        val doc = state.document
        val file = doc.pdfFile ?: return
        autosaveScope.launch {
            val sourceStart = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val memory = com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                        .setTempDir(appContext.cacheDir)
                    com.tom_roush.pdfbox.pdmodel.PDDocument.load(file, memory).use { pdf ->
                        pdf.documentCatalog.pageLabels?.labelsByPageIndices?.withIndex()
                            ?.firstOrNull { (it.value.toIntOrNull() ?: 0) > 0 }
                            ?.let { it.index to it.value.toInt() }
                    }
                }.getOrNull()
            }
            if (state.document === doc) {
                automaticBodyStart = sourceStart?.let { source ->
                    doc.pages.indexOfFirst { it.pdfPage == source.first }.takeIf { it >= 0 }
                } ?: 0
                automaticFirstNumber = sourceStart?.second ?: 1
                numberingVersion++
            }
        }
    }

    private fun rebuildPdfSource() {
        loadBodyStartFromPdf()
        pdfText.clear()
        // Opening never waits, and queued first it runs before the old document's close.
        val old = pdfSource
        pdfSource = state.document.pdfFile?.let { com.xnotes.platform.PdfSource.open(it) }
        old?.close()
        hasPdf = pdfSource != null
        // Asked for again: it rests on a note without a PDF, and wakes on the next one with a PDF.
        if (tool == Tool.MARKUP || (markupResting && tool == Tool.PAN)) selectTool(Tool.MARKUP)
        installPageBackground()
        installFlowPainter()
        installHighlighter()
        republishFlow(invalidate = false)
        state.invalidateAllCaches()
        refreshToc()
        if (search != null) {
            closeSearchSession()
            openSearchSession()
        }
    }

    private fun refreshToc() {
        toc = emptyList()
        tocFolded = emptySet()
        tocVersion++
        val src = pdfSource ?: return
        autosaveScope.launch {
            val entries = withContext(Dispatchers.IO) { src.outline() }
            if (pdfSource === src) {
                toc = entries
                tocVersion++
            }
        }
    }

    fun tocTargets(): IntArray {
        val pages = state.document.pages
        val first = HashMap<Int, Int>()
        pages.forEachIndexed { i, p -> p.pdfPage?.let { first.putIfAbsent(it, i) } }
        return IntArray(toc.size) { k ->
            val dest = toc[k].destPage
            if (dest < 0) -1 else first[dest] ?: pages.indexOfLast { (it.pdfPage ?: -1) in 0..dest }
        }
    }

    fun tableOfContentsPages(): List<Pair<com.xnotes.platform.PdfOutlineEntry, Int>> {
        val targets = tocTargets()
        return toc.indices.mapNotNull { k -> targets[k].takeIf { it >= 0 }?.let { toc[k] to it } }
    }

    private fun adoptOpenPdf(doc: Document) {
        val keep = doc.pdfFile
        // A peer can be the last view releasing this file while its actual owner still encodes it.
        // Capture both physical slots now: adoption may detach that relationship before we resume.
        val encodingPanes = listOfNotNull(this, sibling).distinct()
        val pending = encodingPanes.mapNotNull { it.noteWriteJob }.distinct()
        val sessionWrites = encodingPanes.mapNotNull { it.sessionWriteJob }
        openPdfTemp?.let { old ->
            // A shared private original is the note's only copy of its PDF, never a temp: leave it to reference collection.
            if (old != keep && sibling?.openPdfTemp != old && !com.xnotes.storage.PdfResources.get(appContext).isOwned(old)) autosaveScope.launch {
                pending.forEach { it.join() }
                sessionWrites.forEach { it.join() }
                old.delete()
            }
        }
        openPdfTemp = keep
    }

    private fun installPageBackground() {
        state.paintPageBackground = { page, renderer, res, region -> paintBackground(page, renderer, res, region) }
        state.paintRoomPaper = { view, renderer -> paintRoomPaper(view, renderer) }
    }

    private fun paintRoomPaper(view: com.xnotes.canvas.RoomView, r: Renderer) {
        if (view.shift <= 0.0 || view.sideways) return
        val page = view.page
        // While the pen drags the page has not grown yet, so it is ruled as it will be.
        val shown = state.shownPage(page)
        val cover = state.footprint(shown)
        val region = if (page.pdfPage != null) {
            Rect(cover.left, view.split, cover.w, view.shift)
        } else {
            Rect(cover.left, view.cover.bottom, cover.w, cover.bottom - view.cover.bottom)
        }
        if (region.h <= 0.0) return
        r.withSave {
            r.clipRect(region)
            TemplateLibrary.paint(r, state.document, shown, cover, region)
        }
    }

    private fun paintBackground(page: Page, renderer: Renderer, res: Double, region: Rect, minLine: Double = 0.0) {
        val src = pdfSource
        val pi = page.pdfKey
        val markups = page.markups
        if (src != null && pi != null) {
            // The raster covers the page's content box only; a margin is paper beside it. With room
            // in it, the content box is the page as it was, rendered once and drawn in bands.
            val banded = page.rooms.isNotEmpty()
            val sw = page.sourceWidth
            val sh = page.sourceHeight
            val need = if (banded) com.xnotes.core.model.Rooms.sourceOf(region, page.rooms, sw, sh) else region
            val slice = need?.let { clampToContent(it, sw, sh) }
            if (slice != null) {
                val rx = (slice.left * res).toInt()
                val ry = (slice.top * res).toInt()
                val rw = kotlin.math.ceil(slice.right * res).toInt() - rx
                val rh = kotlin.math.ceil(slice.bottom * res).toInt() - ry
                // A point is dpi/72 content px, not a fit to the paper: older imports stored whole
                // points, so their PDF runs past the paper by under a point, cropped as before.
                val pxPerPt = res * state.document.dpi / 72.0
                src.renderRegion(pi, pxPerPt, rx, ry, rw, rh, pdfPageFilter(), markups)?.let { bg ->
                    // Where those whole pixels lie: drawn there, two slices of a page meet with no seam.
                    val at = Rect(rx / res, ry / res, rw / res, rh / res)
                    if (banded) {
                        com.xnotes.core.model.Rooms.drawBanded(renderer, bg, at, page.rooms, sw, sh)
                    } else {
                        renderer.save()
                        renderer.clipRect(slice)
                        renderer.drawRaster(bg, at)
                        renderer.restore()
                    }
                    bg.recycle()
                }
            }
        }
        // A template covers a blank note page whole; on an imported PDF page it rules the
        // margins only, so the page itself is never drawn over.
        TemplateLibrary.paint(renderer, state.document, page, state.footprint(page), region, minLine)
        if (pi == null) MarkupPainter.paint(renderer, markups, state.document.dpi / 72.0)
    }

    private fun clampToContent(region: com.xnotes.core.geometry.Rect, w: Double, h: Double): com.xnotes.core.geometry.Rect? {
        val l = region.left.coerceAtLeast(0.0)
        val t = region.top.coerceAtLeast(0.0)
        val r = region.right.coerceAtMost(w)
        val b = region.bottom.coerceAtMost(h)
        return if (r > l && b > t) com.xnotes.core.geometry.Rect(l, t, r - l, b - t) else null
    }

    private fun installFlowPainter() {
        state.paintFlow = { page, renderer, region ->
            val pf = publishedFlow
            val idx = pf?.indexOf?.get(page)
            if (pf != null && idx != null) FlowPainter.paintPage(renderer, pf.frame, idx, region, math = false, chrome = true)
        }
        state.paintMath = { page, renderer, region ->
            val pf = publishedFlow
            val idx = pf?.indexOf?.get(page)
            if (pf != null && idx != null) FlowPainter.paintMath(renderer, pf.frame, idx, region)
        }
        state.prefetchMath = prefetch@{ page, scale ->
            val frame = publishedFlow?.frame ?: return@prefetch
            val idx = publishedFlow?.indexOf?.get(page) ?: return@prefetch
            for (line in frame.pages.getOrNull(idx)?.lines.orEmpty()) {
                if (line.mathStarts.isEmpty()) continue
                for (seg in line.segs) {
                    if (!seg.math) continue
                    val color = seg.style.color ?: frame.defaultColor
                    com.xnotes.platform.MathRendering.prefetch(seg.text, seg.font.pointSize, seg.style.mathDisplay, color, scale.toFloat())
                }
            }
        }
    }

    private fun onMathLanded(sized: Boolean, idle: Boolean) {
        if (sized && publishedFlow?.frame?.hasPendingMath == true) republishForMath()
        if (idle && thumbsAwaitMath) {
            thumbsAwaitMath = false
            synchronized(pageThumbs) { pageThumbs.evictAll() }
            pdfThumbTick++
        }
        onRender()
    }

    private fun republishForMath() {
        val old = publishedFlow?.frame
        val oldPages = publishedPageList
        republishFlow(invalidate = false)
        if (state.flowLifted) return
        val new = publishedFlow?.frame ?: return
        val moved = HashSet<Page>()
        for (i in 0 until maxOf(old?.pages?.size ?: 0, new.pages.size)) {
            if (old?.textSignature(i) == new.textSignature(i)) continue
            oldPages.getOrNull(i)?.let(moved::add)
            publishedPageList.getOrNull(i)?.let(moved::add)
        }
        if (moved.isNotEmpty()) state.refreshInk(moved)
    }

    private fun installHighlighter() {
        flowLayout.codeSpans = spans@{ para ->
            val (rev, spans) = highlightCache[para] ?: return@spans null
            if (rev != para.rev) return@spans null
            val theme = activeCodeTheme()
            spans.mapNotNull { s ->
                theme.colorFor(s.capture)?.let { com.xnotes.core.text.CodeSpan(s.start, s.end, it) }
            }
        }
        flowLayout.codeBackground = { activeCodeTheme().background }
        flowLayout.autoColor = { defaultTextColor() }
        flowLayout.accentColor = { palette.accent }
        flowLayout.ruleColor = { tableRuleColor() }
        flowLayout.revealedMath = { revealedMathIn(it) }
        flowLayout.pageBreakLabel = appContext.getString(R.string.page_break)
        val callouts = com.xnotes.core.text.CalloutKind.entries.associateWith { appContext.getString(calloutLabelRes(it)) }
        flowLayout.calloutLabel = { callouts.getValue(it) }
    }

    private fun scheduleHighlight() {
        val hl = highlighter ?: return
        highlightJob?.cancel()
        highlightJob = autosaveScope.launch {
            kotlinx.coroutines.delay(150)
            val flow = state.document.flow
            highlightCache.keys.retainAll(flow.paragraphs.toHashSet())
            class Block(val paras: List<Paragraph>, val revs: IntArray, val text: String, val lang: String)
            val blocks = mutableListOf<Block>()
            var i = 0
            while (i < flow.paragraphs.size) {
                val lang = flow.paragraphs[i].codeLang
                if (lang.isNullOrEmpty() || !hl.supports(lang)) {
                    i++
                    continue
                }
                val start = i
                while (i < flow.paragraphs.size && flow.paragraphs[i].codeLang == lang) i++
                val paras = flow.paragraphs.subList(start, i).toList()
                if (paras.any { highlightCache[it]?.first != it.rev }) {
                    val revs = IntArray(paras.size) { paras[it].rev }
                    blocks.add(Block(paras, revs, paras.joinToString("\n") { it.plainText() }, lang))
                }
            }
            if (blocks.isEmpty()) return@launch
            val results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                blocks.map { it to hl.highlight(it.text, it.lang) }
            }
            var changed = false
            for ((block, spans) in results) {
                if (spans == null) continue
                if (block.paras.withIndex().any { (k, p) -> p.rev != block.revs[k] }) continue
                val sorted = spans.sortedBy { it.start }
                var offset = 0
                for (p in block.paras) {
                    val len = p.length
                    val mine = sorted.mapNotNull { s ->
                        val a = (s.start - offset).coerceAtLeast(0)
                        val b = (s.end - offset).coerceAtMost(len)
                        if (b > a) com.xnotes.core.text.HighlightSpan(a, b, s.capture) else null
                    }
                    highlightCache[p] = p.rev to mine
                    offset += len + 1
                    changed = true
                }
            }
            if (changed) {
                republishFlow(invalidate = !flowText.active)
                onRender()
            }
        }
    }

    private fun flowStamp(): Long {
        val flow = state.document.flow
        var s = flow.rev.toLong()
        for (p in flow.paragraphs) s = s * 31 + p.rev
        return s
    }

    private fun republishFlow(invalidate: Boolean) {
        val doc = state.document
        val oldFlow = publishedFlow
        val oldPages = publishedPageList
        val (addedW, addedH) = doc.blankPageSize(doc.pages.lastOrNull())
        val frame = flowLayout.layout(
            doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight) }, doc.dpi,
            firstPage = flowStart(doc), addedPage = PageBox(addedW, addedH),
        )
        // What this frame actually shows, not what the caller meant it to: an edit
        // republishes before it moves the caret, so a frame can be laid out against
        // a caret the edit has already invalidated. Recording the intent instead
        // let that stale frame stand, because the next check saw nothing new.
        revealedMath = revealedMathKey()
        val index = HashMap<Page, Int>(doc.pages.size * 2)
        doc.pages.forEachIndexed { i, p -> index[p] = i }
        publishedFlow = PublishedFlow(frame, index)
        publishedFlowStamp = flowStamp()
        if (editingTable != null || tableMenu != null) tableChromeTick++
        publishedPageList = doc.pages.toList()
        scheduleHighlight()
        if (invalidate) {
            val stale = HashSet<Page>()
            oldFlow?.frame?.pagesWithLines()?.forEach { i -> oldPages.getOrNull(i)?.let(stale::add) }
            frame.pagesWithLines().forEach { i -> publishedPageList.getOrNull(i)?.let(stale::add) }
            stale.forEach { if (index.containsKey(it)) state.invalidatePage(it) }
        }
    }

    private fun republishFlowIfStale() {
        if (publishedFlowStamp == flowStamp() && publishedPageList == state.document.pages) return
        republishFlow(invalidate = true)
    }

    private fun followLink(link: com.xnotes.platform.PdfLink) {
        val url = link.url
        if (url != null) {
            openUrl(url)
            return
        }
        val dest = link.destPage ?: return
        val docPage = state.document.pages.indexOfFirst { it.pdfPage == dest }
        if (docPage >= 0) goToPage(docPage)
    }

    private fun openAutoLink(src: com.xnotes.platform.PdfSource, pdfIdx: Int, x: Float, y: Float, slop: Float): Boolean {
        val text = src.text.peek(pdfIdx)
        if (text != null) {
            val link = com.xnotes.core.pdf.PageLinks.at(text, x, y, slop) ?: return false
            openUrl(link.uri)
            return true
        }
        src.text.request(pdfIdx) { t ->
            view.post { if (pdfSource === src && t != null) com.xnotes.core.pdf.PageLinks.at(t, x, y, slop)?.let { openUrl(it.uri) } }
        }
        return false
    }

    private fun flowLinkAt(pageIndex: Int, pageLocal: Pt): String? {
        val slop = AUTO_LINK_SLOP_DP * state.devicePxPerDp / state.zoom
        val page = state.document.pages.getOrNull(pageIndex) ?: return null
        // A text box lies over the note's own text, and its links are its own.
        (page.items.lastOrNull { it is TextItem && it.contains(pageLocal) } as? TextItem)?.let { box ->
            box.content.frame.linkAt(0, Pt(pageLocal.x - box.pos.x, pageLocal.y - box.pos.y), slop)?.let { return it }
        }
        val pf = publishedFlow ?: return null
        val idx = pf.indexOf[page] ?: return null
        return pf.frame.linkAt(idx, pageLocal, slop)
    }

    private fun openUrl(url: String) {
        val u = url.trim()
        val ok = u.startsWith("http://", ignoreCase = true) ||
            u.startsWith("https://", ignoreCase = true) ||
            u.startsWith("mailto:", ignoreCase = true)
        if (!ok) return
        runCatching {
            appContext.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun insertImage(bytes: ByteArray) = insertImageAt(bytes, null)

    fun insertImageAt(bytes: ByteArray, atContent: com.xnotes.core.geometry.Pt?) {
        val file = runCatching {
            java.io.File.createTempFile("img", null, imageDir).apply { writeBytes(bytes) }
        }.getOrNull()
        val size = file?.let { imageCodec.probeFile(it.path) }
        if (file == null || size == null || size.width <= 0 || size.height <= 0) {
            file?.delete()
            message = appContext.getString(R.string.err_read_image)
            return
        }
        val index = (atContent?.let { state.pageIndexAtContent(it) } ?: state.currentPageIndex())
            .coerceIn(0, state.document.pages.lastIndex)
        val page = state.document.pages[index]
        val pr = state.pageRects.getOrNull(index)
        // A photo stands the way its camera's EXIF data says, turned in place rather than re-encoded.
        val turn = com.xnotes.platform.ImageDecoder.exifTurn(file.path)
        val (iw, ih) = if (turn % 180 != 0) size.height to size.width else size.width to size.height
        val maxW = page.width * 0.6
        val maxH = page.height * 0.6
        val scale = minOf(1.0, maxW / iw, maxH / ih)
        val w = iw * scale
        val h = ih * scale
        // Placed anywhere on the paper, margins included, but never hanging off it.
        val cover = state.footprint(page)
        val rect = if (atContent != null && pr != null) {
            Rect(
                (atContent.x - pr.left - w / 2 + cover.left).coerceIn(cover.left, cover.right - w),
                (atContent.y - pr.top - h / 2 + cover.top).coerceIn(cover.top, cover.bottom - h),
                w, h,
            )
        } else {
            Rect((page.width - w) / 2.0, (page.height - h) / 2.0, w, h)
        }
        if (!page.layers.writable) { file.delete(); say(appContext.getString(R.string.layers_not_writable)); return }
        val item = ImageItem(ImageData(file, size.width, size.height), rect, orientation = turn)
        page.items.add(item)
        state.appendToCache(page, item)
        history.push(AddItem(page, item))
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    fun attachAudio(uri: android.net.Uri) {
        autosaveScope.launch {
            val result = withContext(Dispatchers.IO) { com.xnotes.platform.AudioFiles.attach(appContext, uri, imageDir) }
            when (result) {
                is com.xnotes.platform.AudioFiles.Result.Ok -> {
                    val data = com.xnotes.core.model.AudioData(result.file, result.ext, result.durationMs, ByteArray(0))
                    val name = result.name.ifBlank { appContext.getString(R.string.insert_group_audio) }
                    val item = if (canvasOpen) infinite.placeAudio(data, name) else placeAudio(data, name)
                    if (item != null) readPeaks(item) else result.file.delete()
                }
                com.xnotes.platform.AudioFiles.Result.TooBig -> message = appContext.getString(R.string.err_audio_too_big)
                com.xnotes.platform.AudioFiles.Result.Unplayable -> message = appContext.getString(R.string.err_audio_unplayable)
                com.xnotes.platform.AudioFiles.Result.Unreadable -> message = appContext.getString(R.string.err_read_audio)
            }
        }
    }

    fun placeAudio(audio: com.xnotes.core.model.AudioData, name: String, rid: Int? = null): com.xnotes.core.model.AudioItem? {
        val doc = state.document
        val centre = state.viewportToContent(com.xnotes.core.geometry.Pt(state.viewportW / 2.0, state.viewportH / 2.0))
        val index = (state.pageIndexAtContent(centre) ?: state.currentPageIndex()).coerceIn(0, doc.pages.lastIndex)
        val page = doc.pages[index]
        if (!page.layers.writable) { say(appContext.getString(R.string.layers_not_writable)); return null }
        val cover = state.footprint(page)
        val local = state.toPageSpace(index, centre)
        val box = com.xnotes.core.model.AudioItem.boxAt(local, doc.dpi)
        // Anywhere on the paper, margins included, but never hanging off it.
        val rect = Rect(
            box.x.coerceIn(cover.left, (cover.right - box.w).coerceAtLeast(cover.left)),
            box.y.coerceIn(cover.top, (cover.bottom - box.h).coerceAtLeast(cover.top)),
            box.w, box.h,
        )
        // A recording keeps its own id, so the ink written during it stays tied, unless a pill took it meanwhile.
        val taken = rid != null && doc.pages.any { p -> p.items.any { it is com.xnotes.core.model.AudioItem && it.rid == rid } }
        val item = com.xnotes.core.model.AudioItem(audio, rect, name, rid?.takeUnless { taken } ?: freshRecordingId(), textMeasurer)
        page.items.add(item)
        state.appendToCache(page, item)
        history.push(AddItem(page, item))
        doc.dirty = true
        refreshContent()
        controller.selectPlaced(index, listOf(item))
        view.requestRender()
        return item
    }

    private fun readPeaks(item: com.xnotes.core.model.AudioItem) {
        val audio = item.audio
        com.xnotes.platform.AudioPeaks.readLater(audio.file, audio.durationMs) { peaks ->
            view.post {
                if (item.audio !== audio) return@post
                // A file nothing could decode still plays; a flat line stands in for its shape.
                item.audio = audio.withPeaks(peaks ?: ByteArray(com.xnotes.core.model.AudioData.PEAK_BINS) { 40 })
                if (canvasOpen && infiniteOrNull?.document?.items?.any { it === item } == true) {
                    infinite.audioChanged(item)
                    return@post
                }
                val page = state.document.pages.firstOrNull { p -> p.items.any { it === item } } ?: return@post
                if (!state.repairRegion(page, item.paintBounds())) state.invalidatePage(page)
                state.document.dirty = true
                refreshContent()
                view.requestRender()
            }
        }
    }

    fun addSticker(bytes: ByteArray) {
        val file = runCatching {
            java.io.File.createTempFile("stamp-${System.currentTimeMillis()}-", null, stickerDir)
                .apply { writeBytes(bytes) }
        }.getOrNull()
        val size = file?.let { imageCodec.probeFile(it.path) }
        if (file == null || size == null || size.width <= 0 || size.height <= 0) {
            file?.delete()
            message = appContext.getString(R.string.err_read_image)
            return
        }
        refreshStickers()
    }

    fun removeSticker(file: java.io.File) {
        file.delete()
        refreshStickers()
    }

    fun insertSticker(file: java.io.File) {
        val bytes = runCatching { file.takeIf { it.isFile }?.readBytes() }.getOrNull()
        if (bytes == null) {
            message = appContext.getString(R.string.err_read_sticker)
            refreshStickers()
            return
        }
        insertImage(bytes)
    }

    fun pasteImage() = pasteClipboardImage(null)

    private data class SnapshotPaint(
        val paper:Rgba=Rgba(255,255,255),val autoText:Rgba=Rgba(28,28,28),
        val accent:Rgba=Rgba(0,0,0),val rule:Rgba=Rgba(100,100,100),
        val codeTheme:com.xnotes.core.text.HighlightTheme=com.xnotes.core.text.HighlightTheme.LIGHT,
    )
    private fun themedFlowLayout(flow: com.xnotes.core.text.TextFlow,style:SnapshotPaint?=null,checkActive:()->Unit={}): FlowLayout {
        val layout = FlowLayout(textMeasurer, com.xnotes.platform.MathRendering.Blocking)
        val theme = style?.codeTheme ?: activeCodeTheme()
        layout.codeBackground = { theme.background }
        layout.autoColor = { style?.autoText ?: defaultTextColor() }
        val accent = style?.accent ?: palette.accent
        layout.accentColor = { accent }
        val rule = style?.rule ?: tableRuleColor()
        layout.ruleColor = { rule }
        val hl = highlighter ?: return layout
        val spans = HashMap<Paragraph, List<com.xnotes.core.text.CodeSpan>>()
        var i = 0
        while (i < flow.paragraphs.size) {
            checkActive()
            val lang = flow.paragraphs[i].codeLang
            if (lang.isNullOrEmpty() || !hl.supports(lang)) {
                i++
                continue
            }
            val start = i
            while (i < flow.paragraphs.size && flow.paragraphs[i].codeLang == lang) i++
            val paras = flow.paragraphs.subList(start, i)
            // Contiguous same-language paragraphs parse as ONE text, like [scheduleHighlight].
            val sorted = hl.highlight(paras.joinToString("\n") { it.plainText() }, lang)
                ?.sortedBy { it.start } ?: continue
            var offset = 0
            for (p in paras) {
                checkActive()
                val len = p.length
                spans[p] = sorted.mapNotNull { s ->
                    val a = (s.start - offset).coerceAtLeast(0)
                    val b = (s.end - offset).coerceAtMost(len)
                    if (b > a) theme.colorFor(s.capture)?.let { com.xnotes.core.text.CodeSpan(a, b, it) } else null
                }
                offset += len + 1
            }
        }
        layout.codeSpans = { spans[it] }
        return layout
    }

    private fun flowExportHooks(doc: Document): com.xnotes.platform.PdfExporter.FlowExport {
        if (doc.flow.isEmpty) return com.xnotes.platform.PdfExporter.FlowExport.NONE
        val frame = themedFlowLayout(doc.flow)
            .layout(doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight) }, doc.dpi, firstPage = flowStart(doc))
        val index = HashMap<Page, Int>(doc.pages.size * 2)
        doc.pages.forEachIndexed { i, p -> index[p] = i }
        return com.xnotes.platform.PdfExporter.FlowExport(doc.flow, frame) { index[it] }
    }

    fun exportPdf(
        out: OutputStream,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ) {
        // A private PdfSource, not the live [pdfSource], which a note switch mid-export would
        // close. A plain note has no PDF and renders identically.
        val src = state.document.pdfFile?.let { com.xnotes.platform.PdfSource.create(it) }
        try {
            com.xnotes.platform.PdfExporter.export(
                appContext, state.document, src, out,
                { exportPaper(state.document, it) },
                { page, r -> paintExportRuling(state.document, page, r) },
                onProgress, isCancelled,
                flow = flowExportHooks(state.document),
                title = title,
                headingBookmarks = settings.prefs.pdfHeadingBookmarks,
            )
        } finally {
            src?.close()
        }
    }

    val preferences: Preferences get() = settings.prefs

    fun setPenShortcuts(bindings: List<com.xnotes.pen.PenShortcut>): Boolean {
        if (!com.xnotes.pen.PenShortcut.valid(bindings)) {
            say(appContext.getString(R.string.pen_shortcuts_invalid))
            return false
        }
        val next = settings.copy(prefs = preferences.copy(penShortcuts = bindings))
        if (!settingsRepo.saveChecked(next)) {
            say(appContext.getString(R.string.pro_pen_save_failed))
            return false
        }
        resetPenButtons()
        sibling?.resetPenButtons()
        settings = next
        prefsVersion++
        sibling?.let { other ->
            other.settings = other.settings.copy(prefs = other.preferences.copy(penShortcuts = bindings))
            other.prefsVersion++
        }
        return true
    }

    fun setPenDoublePressMs(ms: Int) {
        val value = ms.coerceIn(com.xnotes.pen.PenBinding.DOUBLE_PRESS_RANGE)
        if (value == preferences.penDoublePressMs) return
        settings = settings.copy(prefs = preferences.copy(penDoublePressMs = value))
        sibling?.let { other -> other.settings = other.settings.copy(prefs = other.preferences.copy(penDoublePressMs = value)) }
        saveSettingsSoon()
        prefsVersion++
    }

    private fun maybeAutoEnableFingerDraw() {
        if (settings.fingerDrawAutoChecked) return
        var prefs = settings.prefs
        if (!prefs.fingerDraws && !com.xnotes.platform.DeviceCapabilities.hasStylus(appContext)) {
            prefs = prefs.copy(fingerDraws = true)
        }
        settings = settings.copy(prefs = prefs, fingerDrawAutoChecked = true)
        settingsRepo.save(settings)
    }

    private fun applySettings() {
        swatchesDark = resolvedAppearance(settings.prefs) != "light"
        toolbarColors = settings.toolbarColors(swatchesDark)
        otherSwatches = settings.toolbarColors(!swatchesDark)
        toolbarColorCount = settings.toolbarColorCount
        toolbarLayout = settings.toolbarLayout
        canvasToolbarLayout = settings.canvasToolbarLayout
        activeColorIndex = settings.activeColor.coerceIn(0, toolbarColorCount - 1)
        // Render always at 1x (the DPI/supersampling control was removed).
        renderScale = 1.0
        state.renderScale = 1.0
        sidebarVisible = settings.sidebarVisible
        shapeConfig = settings.shapeConfig
        controller.shapeConfig = settings.shapeConfig
        for (t in ToolDefaults.persistedTools) controller.setToolConfig(t, settings.configFor(t))
        controller.inkColor = toolbarColors[activeColorIndex]
        penMemory.selected(settings.lastPen)
        selectTool(settings.lastTool)
        pushToolsToCanvas()
        applyPagePrefsToState(settings.prefs)
    }

    private fun resolvedAppearance(p: Preferences): String =
        if (p.uiAppearance == "system") (if (systemInDarkMode) "dark" else "light") else p.uiAppearance

    private fun buildPalette(p: Preferences): Palette =
        com.xnotes.ui.theme.monochromePalette(resolvedAppearance(p) != "light")

    fun onSystemDarkModeChanged(dark: Boolean) {
        secondary?.onSystemDarkModeChanged(dark) // the other pane rethemes with this one
        if (systemInDarkMode == dark) return
        systemInDarkMode = dark
        if (settings.prefs.uiAppearance != "system") return
        applyPagePrefsToState(settings.prefs)
        republishFlow(invalidate = true)
        state.invalidateAllCaches()
        refreshView()
        prefsVersion++
        view.requestRender()
    }

    private fun useThumbnailTheme() {
        val theme = "$palette|${state.pageColorOverride}|$viewDefaults"
        if (thumbnailTheme == theme) return
        thumbnailTheme = theme
        thumbnailGeneration = thumbCache.useTheme(theme)
        synchronized(noteThumbs) { noteThumbs.evictAll() }
        synchronized(pageThumbs) { pageThumbs.evictAll() }
        thumbnailVersion++
    }

    private fun penButtonTool(id: String, fallback: Tool): Tool? = if (id == "none") null else Tool.fromId(id) ?: fallback

    private fun applyPagePrefsToState(p: Preferences) {
        palette = buildPalette(p)
        com.xnotes.platform.AppNightMode.follow(appContext, p.uiAppearance)
        useSwatchesFor(dark = resolvedAppearance(p) != "light")
        cornerStyle = p.cornerStyle
        toolbarLook = p.toolbarLook
        state.palette = palette
        textMeasurer.autoTextColor = { defaultTextColor() }
        // Boxes following the theme take its text colour afresh.
        for (page in state.document.pages) for (item in page.items) if (item is TextItem) item.reflow()
        com.xnotes.core.model.AudioLook.current = palette.audioLook()
        infiniteOrNull?.applyPalette(palette)
        infiniteOrNull?.applyInputPrefs(
            p.fingerDraws,
            null, // Pro Pen 3 has three independent mappings; disable the legacy combined latch.
            null,
            p.zoomLockPan,
            p.detectShapes,
            p.scrollMomentum,
        )
        infiniteOrNull?.applyZoomRange(p.canvasMinZoomPercent, p.canvasMaxZoomPercent)
        // Both surfaces' pads: the switch is about the device, not about one of them.
        pad.frontBuffering = !p.disableFrontBuffering
        infiniteOrNull?.pad?.frontBuffering = !p.disableFrontBuffering
        state.pageColorOverride = if (p.defaultTemplate == "color") p.pageColor else null
        useViewDefaultsFor(dark = resolvedAppearance(p) != "light")
        useThumbnailTheme()
        controller.fingerDraws = p.fingerDraws
        controller.zoomLockPan = p.zoomLockPan
        controller.flingEnabled = p.scrollMomentum
        controller.detectShapes = p.detectShapes
        flowText.markdownInput = p.markdownInput
        flowText.slashCommands = p.slashCommands
        flowText.highlight = { toolbarInk() }
        controller.penButtonTool = null
        controller.penButton2Tool = null
        controller.penButtonHover = false
        state.sideMargin = p.sideMargin
        state.pageBorders = !p.hidePageBorders
        cacheMemoryMb = p.cacheMemoryMb
        state.cacheLimit = { cacheBudget() }
        state.minZoom = if (p.minZoomEnabled) p.minZoomPercent / 100.0 else CanvasState.MIN_ZOOM
        state.maxZoom = (if (p.maxZoomEnabled) p.maxZoomPercent / 100.0 else CanvasState.MAX_ZOOM)
            .coerceAtLeast(state.minZoom)
        state.clampZoomToLimits()
        state.relayout()
    }

    private var cacheMemoryMb = settings.prefs.cacheMemoryMb

    fun automaticCacheBudget(): Long {
        val m = viewContext.resources.displayMetrics
        val ram = com.xnotes.platform.DeviceMemory.total(viewContext)
        return com.xnotes.canvas.CacheBudget.automatic(m.widthPixels, m.heightPixels, com.xnotes.canvas.CacheBudget.ceiling(ram))
    }

    internal fun string(id: Int, vararg args: Any): String = appContext.getString(id, *args)

    fun maxCacheMemoryMb(): Int = com.xnotes.canvas.CacheBudget.maxMb(com.xnotes.platform.DeviceMemory.total(viewContext))

    private fun cacheBudget(): Long {
        val whole = if (cacheMemoryMb > 0) cacheMemoryMb.toLong() shl 20 else automaticCacheBudget()
        return if (noteOpen && sibling?.noteOpen == true) whole / 2 else whole
    }

    var markdownInput by mutableStateOf(settings.prefs.markdownInput)
        private set

    fun setMarkdownInputPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(markdownInput = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.markdownInput = on
            editor.flowText.markdownInput = on
        }
    }

    var slashCommands by mutableStateOf(settings.prefs.slashCommands)
        private set

    fun setSlashCommandsPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(slashCommands = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.slashCommands = on
            editor.flowText.slashCommands = on
            if (!on) editor.slashDismissed = null
        }
    }

    fun setFullscreenPref(v: Boolean) {
        fullscreen = v
        settings = settings.copy(prefs = settings.prefs.copy(startFullscreen = v))
        settingsRepo.save(settings)
        // An open Preferences pane holds its own copy, which would write the old value back.
        prefsVersion++
    }

    fun toggleFullscreen() = setFullscreenPref(!fullscreen)

    fun applyPreferences(p: Preferences) {
        val marginChanged = p.sideMargin != settings.prefs.sideMargin
        if (p.tabCacheMb != settings.prefs.tabCacheMb) app.retainCachedTabs(emptySet())
        settings = settings.copy(prefs = p)
        for (editor in listOfNotNull(this, sibling)) {
            if (editor !== this) editor.settings = editor.settings.copy(prefs = p)
            editor.fullscreen = p.startFullscreen ?: !editor.deviceHasDisplayCutout
            editor.applyPagePrefsToState(p)
            editor.republishFlow(invalidate = true)
            editor.state.invalidateAllCaches()
            if (marginChanged) {
                if (editor.state.fitHeightActive) editor.state.fitHeight() else editor.state.fitWidth()
            }
            editor.refreshView()
            editor.prefsVersion++
            editor.view.requestRender()
        }
        settingsRepo.save(settings)
        app.tabsOrNull?.turn(settings.prefs.openInTabs)
    }

    fun applyHomePreferences(p: Preferences) {
        settings = settings.copy(prefs = p)
        cornerStyle = p.cornerStyle
        toolbarLook = p.toolbarLook
        saveSettingsSoon()
        prefsVersion++
    }

    fun placeToolbar(position: com.xnotes.settings.ToolbarPosition, floating: Boolean) {
        val look = toolbarLook.copy(position = position, floating = floating)
        if (look != toolbarLook) applyHomePreferences(preferences.copy(toolbarLook = look))
    }

    fun applyToolbarLayout(layout: ToolbarLayout) {
        toolbarLayout = layout
        settings = settings.copy(toolbarLayout = layout)
        settingsRepo.save(settings)
    }

    fun applyCanvasToolbarLayout(layout: ToolbarLayout) {
        canvasToolbarLayout = layout
        infiniteOrNull?.toolbarLayout = layout
        settings = settings.copy(canvasToolbarLayout = layout)
        settingsRepo.save(settings)
    }

    fun applyToolbarColorCount(count: Int) {
        val c = count.coerceIn(1, InkPalette.MAX_SWATCHES)
        toolbarColorCount = c
        infiniteOrNull?.toolbarColorCount = c
        if (activeColorIndex >= c) pickColor(c - 1)
        settings = settings.copy(toolbarColorCount = c)
        settingsRepo.save(settings)
    }

    private fun pushToolsToCanvas() {
        val canvas = infiniteOrNull ?: return
        for (t in ToolDefaults.persistedTools) canvas.setToolConfig(t, settings.configFor(t))
        canvas.armShapeConfig(settings.shapeConfig)
        canvas.toolbarColors = toolbarColors
        canvas.recentColors = settings.recentColors
        canvas.toolbarColorCount = toolbarColorCount
        canvas.toolbarLayout = canvasToolbarLayout
        canvas.pickColor(activeColorIndex)
    }

    fun persist() {
        if (canvasOpen) infiniteOrNull?.commitText() else commitNoteTextForSave()
        if (pane == Pane.PRIMARY && active !== this) {
            active.resetPenButtons()
            copyToolSettingsFrom(active)
        }
        resetPenButtons()
        // A style tuned on the canvas is the same style, so whichever surface was last used wins.
        val fromCanvas = infiniteOrNull
        if (fromCanvas != null && canvasOpen) {
            for (t in ToolDefaults.persistedTools) controller.setToolConfig(t, fromCanvas.toolConfig(t))
            controller.shapeConfig = fromCanvas.shapeConfig
            shapeConfig = fromCanvas.shapeConfig
            activeColorIndex = fromCanvas.activeColorIndex
        }
        // Both panes of a split hold their own live tool state, so only the primary snapshots it
        // back into settings; otherwise the second pane's pens would overwrite the first pane's.
        if (pane == Pane.PRIMARY) {
            val tools = ToolDefaults.persistedTools.associateWith { controller.configFor(it) }
            settings = settings.copy(
                tools = tools,
                shapeConfig = controller.shapeConfig,
                toolbarColorsDark = if (swatchesDark) toolbarColors else otherSwatches,
                toolbarColorsLight = if (swatchesDark) otherSwatches else toolbarColors,
                toolbarColorCount = toolbarColorCount,
                activeColor = activeColorIndex,
                lastTool = tool,
                lastPen = penMemory.last,
                sidebarVisible = sidebarVisible,
                renderScale = renderScale,
            )
        }
        if (noteOpen) saveViewState() // remember this folder note's view for next time
        settingsRepo.save(settings)
        // The note + session writes are heavy for a big note; run them off the main thread so pressing
        // Home never freezes the UI. The process survives to finish them; the debounced autosave during
        // editing bounds any loss on an immediate hard kill.
        if (canvasOpen) flushCanvasAutosave() else flushThen(showOverlay = false) {}
        if (noteOpen) autosaveScope.launch {
            awaitAutosaveWrites()
            checkpointWorkingSession({ sessionOwner.isCurrent() })
        }
        secondary?.persist() // the other pane's note has to be flushed on pause too
        if (pane == Pane.PRIMARY) {
            saveSplitWorkspace()
            tabsOrNull?.persist()
            trayOrNull?.persist()
        }
    }
    internal fun persistPresentationSettings() {
        if(pane==Pane.PRIMARY) {
            val source=active
            val canvas=source.infiniteOrNull?.takeIf {source.canvasOpen}
            val colors = canvas?.toolbarColors ?: source.toolbarColors
            settings=settings.copy(
                tools=ToolDefaults.persistedTools.associateWith {canvas?.toolConfig(it) ?: source.controller.configFor(it)},
                shapeConfig=canvas?.shapeConfig ?: source.controller.shapeConfig,
                toolbarColorsDark = if (source.swatchesDark) colors else source.otherSwatches,
                toolbarColorsLight = if (source.swatchesDark) source.otherSwatches else colors,
                toolbarColorCount=canvas?.toolbarColorCount ?: source.toolbarColorCount,
                activeColor=canvas?.activeColorIndex ?: source.activeColorIndex,
                lastTool=canvas?.toolbarTool ?: source.toolbarTool,
                lastPen=penMemory.last,
                sidebarVisible=sidebarVisible,renderScale=renderScale)
        }
        if(noteOpen && !canvasOpen && !noteTransactionsPending(state.document)) saveViewState(includePendingRestore=true)
        settingsRepo.save(settings)
        secondary?.persistPresentationSettings()
    }

    private fun sessionModelAdopted() {
        if(canvasOpen || unverifiedSessionOrigin?.model!==state.document) unverifiedSessionOrigin=null
        if(!canvasOpen || unverifiedCanvasSessionOrigin?.model!==infiniteOrNull?.document) unverifiedCanvasSessionOrigin=null
        if(!requiresIndependentSave) recoveredDiscard=null
        presentationModelIdentity=Any()
        sessionAdoptionSequence++
        sessionSlotAdopted = true
        sessionLoaded = true
        missingDocument = null
        tablePreviews.entries.removeAll { it.value.document !== state.document }
        contentTransactionChanged()
    }

    internal suspend fun pauseParkedSession(current: () -> Boolean): Boolean {
        if (!current()) return false
        if (noteOpen && missingDocument == null && (if (canvasOpen) infinite.document.dirty else state.document.dirty))
            return checkpointWorkingSession(current) != null
        return withContext(Dispatchers.IO) {
            synchronized(sessionDir.canonicalPath.intern()) {
                if (!current() || !sessionOwner.isCurrent()) false else try {
                    session.deleteBody()
                    canvasSession.deleteBody()
                    true
                } catch (_: java.io.IOException) { false }
            }
        }
    }

    private suspend fun writeSessionCopy(): Boolean {
        val task: () -> Boolean = if (canvasOpen) {
            val doc = infinite.document.snapshotForWrite(fixedItems=true).also { it.lastView = infinite.viewport.toWaypoint() }
            val live = infinite.document
            val metadata = com.xnotes.platform.CanvasSessionStore.Metadata(live.path, live.displayName, live.dirty)
            val save: () -> Boolean = {
                saveStats.workingEncodes.incrementAndGet()
                val written = canvasSession.saveChecked(doc, metadata) == com.xnotes.platform.LegacySessionWrite.SAVED
                if (written) session.deleteBody()
                written
            }
            save
        } else {
            val doc = state.document.fixedWriteSnapshot()
            val metadata = noteSessionMetadata(state.document, checkpointNoteView())
            val save: () -> Boolean = {
                saveStats.workingEncodes.incrementAndGet()
                val written = session.saveChecked(doc, metadata) == com.xnotes.platform.LegacySessionWrite.SAVED
                if (written) canvasSession.deleteBody()
                written
            }
            save
        }
        val previous = sessionWriteJob
        val writer = autosaveScope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            previous?.join()
            withContext(Dispatchers.IO) {
                synchronized(sessionDir.canonicalPath.intern()) { sessionOwner.isCurrent() && task() }
            }
        }
        sessionWriteJob = writer
        writer.start()
        return writer.await()
    }

    internal class WorkingCheckpoint internal constructor(val hint:NativeRestoreHint,
        val noteView:ColdNativeView?,val canvasView:ColdCanvasView?,val reopenFromFile:Boolean=false,private val check:()->Boolean) {
        fun current()=check()
    }
    internal class PreparedNativePresentationCheckpoint internal constructor(val value:LastPresentation.Native,private val check:()->Boolean) {
        fun current()=check()
    }
    private fun checkpointNoteView():ColdNativeView {
        val pending=state.pendingInitialView as? InitialView.Restore
        return ColdNativeView(readingPositionForPersistence(),pending?.fitWidth ?: state.fitWidthActive,zoomLocked)
    }
    private fun noteSessionMetadata(doc:Document,view:ColdNativeView):com.xnotes.platform.SessionStore.Metadata {
        val position=view.position
        return com.xnotes.platform.SessionStore.Metadata(doc.path,doc.displayName,doc.dirty,position.zoom,position.x,position.y,
            requireNotNull(view.zoomLocked),position.overrides)
    }
    private fun installZoomLock(locked:Boolean) {zoomLocked=locked;state.zoomLocked=locked}
    private fun checkpointCanvasView():ColdCanvasView {
        val canvas=infinite
        val point=canvas.viewport.centerContent
        val fallback=canvas.document.lastView
        return if(canvas.view.width>0 && canvas.view.height>0) ColdCanvasView(point.x,point.y,canvas.viewport.zoom)
            else fallback?.let {ColdCanvasView(it.cx,it.cy,it.zoom)} ?: ColdCanvasView(point.x,point.y,canvas.viewport.zoom)
    }
    internal suspend fun checkpointNoteWorkingSession(stillCurrent:()->Boolean):WorkingCheckpoint? {
        if(canvasOpen) return null
        return checkpointWorkingSession(stillCurrent)
    }
    private suspend fun checkpointWorkingSession(stillCurrent:()->Boolean,onIssue:(NativeCheckpointResult)->Unit={}):WorkingCheckpoint? {
        saveStats.checkpointStarted.incrementAndGet()
        if (!noteOpen || !stillCurrent()) return null
        val owner = documentOwner
        if (owner.noteDebounceJob?.isActive == true || owner.canvasDebounceJob?.isActive == true) {
            onIssue(NativeCheckpointResult.Deferred)
            return null
        }
        owner.noteWriteJob?.join()
        owner.canvasWriteJob?.join()
        val canvas = canvasOpen
        if (canvas) {
            if (!owner.awaitCanvasCapture(infinite.document)) return null
        } else if (!owner.awaitNoteCapture(state.document, preserveInput=true)) return null
        val hint = nativeRestoreHint() ?: return null
        val revision = if (canvas) infinite.document.bodyRevision else state.document.bodyRevision
        val clean = reopenCleanFile()
        fun current() = stillCurrent() && nativeRestoreHint() == hint && reopenCleanFile() == clean &&
            revision == (if (canvas) infinite.document.bodyRevision else state.document.bodyRevision)
        if (!current()) return null
        val noteView = if (canvas) null else checkpointNoteView()
        val canvasView = if (canvas) checkpointCanvasView() else null
        checkpointBeforeWriteHook?.invoke()
        if (!current()) return null
        try {
            if (clean) withContext(Dispatchers.IO) {
                synchronized(sessionDir.canonicalPath.intern()) {
                    if (sessionOwner.isCurrent()) { session.deleteBody(); canvasSession.deleteBody() }
                }
            }
            else if (!writeSessionCopy()) throw java.io.IOException("Working session write failed")
        } catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) throw error
            onIssue(NativeCheckpointResult.Failed(error)); return null
        }
        return WorkingCheckpoint(hint, noteView, canvasView, clean, ::current)
    }

    internal suspend fun prepareNativePresentationCheckpoint(homePanes:Set<Pane>,stillCurrent:()->Boolean):PreparedNativePresentationCheckpoint? =
        (prepareNativePresentationCheckpointResult(homePanes,stillCurrent) as? NativeCheckpointResult.Ready)?.checkpoint

    internal suspend fun prepareNativePresentationCheckpointResult(homePanes:Set<Pane>,stillCurrent:()->Boolean):NativeCheckpointResult {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.prepareNativePresentationCheckpointResult(homePanes,stillCurrent)
        val start=System.nanoTime()
        fun recorded(result:NativeCheckpointResult,owner:Editor=this):NativeCheckpointResult {
            val count=when(result) {
                is NativeCheckpointResult.Ready->null
                NativeCheckpointResult.Deferred->owner.saveStats.checkpointDeferred.incrementAndGet()
                NativeCheckpointResult.Superseded->owner.saveStats.checkpointSuperseded.incrementAndGet()
                is NativeCheckpointResult.Failed->owner.saveStats.checkpointFailed.incrementAndGet()
            }
            android.util.Log.i("XNotesSave","checkpoint ${result.javaClass.simpleName} #${count ?: "-"} ${msSince(start)}ms")
            return result
        }
        val panes=listOfNotNull(this,secondary);val identity=captureNativePresentationIdentity()
        fun current()=stillCurrent() && matchesNativePresentationIdentity(identity)
        val slots=ArrayList<ColdNativeSlot>();val proofs=ArrayList<WorkingCheckpoint>()
        for(ed in panes) {
            if(!current()) return recorded(NativeCheckpointResult.Superseded,ed)
            if(ed.pane in homePanes) {slots+=ColdNativeSlot.Home(ed.pane);continue}
            if(!ed.noteOpen || ed.missingDocument!=null) continue
            val shared=ed.documentOwner.takeIf {it!==ed && it.pane !in homePanes}
            if(shared!=null) {slots+=ColdNativeSlot.Shared(ed.pane,shared.pane,ed.checkpointNoteView());continue}
            var issue:NativeCheckpointResult=NativeCheckpointResult.Superseded
            val checkpoint=ed.checkpointWorkingSession(::current) {issue=it} ?: return recorded(issue,ed.documentOwner)
            proofs+=checkpoint
            slots+=if(ed.canvasOpen) ColdNativeSlot.Canvas(ed.pane,checkpoint.hint,checkpoint.canvasView,checkpoint.reopenFromFile)
                else ColdNativeSlot.Note(ed.pane,checkpoint.hint,checkpoint.noteView,checkpoint.reopenFromFile)
        }
        if(slots.none {it is ColdNativeSlot.Note || it is ColdNativeSlot.Canvas}) return recorded(NativeCheckpointResult.Superseded)
        if(slots.any {it is ColdNativeSlot.Canvas} && slots.size!=1) return recorded(NativeCheckpointResult.Superseded)
        val focus=focusedPane.takeIf {p->slots.any {it.pane==p}} ?: slots.first().pane
        val value=LastPresentation.Native(slots,ColdNativeLayout(focus,splitRatio,splitSideBySide,splitReversed))
        fun proof()=current() && proofs.all {it.current()} && slots.filterIsInstance<ColdNativeSlot.Shared>().all {shared->
            val borrower=if(shared.pane==Pane.PRIMARY) this else secondary
            val owner=if(shared.ownerPane==Pane.PRIMARY) this else secondary
            borrower!=null && owner!=null && borrower.sharedOwner===owner && borrower.state.document===owner.state.document && borrower.checkpointNoteView()==shared.view
        }
        return recorded(if(proof()) NativeCheckpointResult.Ready(PreparedNativePresentationCheckpoint(value,::proof)) else NativeCheckpointResult.Superseded)
    }
    internal suspend fun prepareColdNativePresentation(value:LastPresentation.Native,stillCurrent:()->Boolean):PreparedColdNativePresentation? {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.prepareColdNativePresentation(value,stillCurrent)
        return NativeColdRestoreCoordinator(ColdRestoreHost()).prepare(value,stillCurrent)
    }
    private inner class ColdRestoreHost:NativeColdRestoreCoordinator.Host {
        private fun editor(pane:Pane)=if(pane==Pane.PRIMARY) this@Editor else requireNotNull(secondary)
        override fun ensurePanes(slots:List<ColdNativeSlot>) {if(slots.any {it.pane==Pane.SECONDARY}) secondaryPane()}
        override fun captureInitialProof():()->Boolean {
            val identity=captureNativePresentationIdentity()
            return {matchesNativePresentationIdentity(identity) && hostParkingPanes().all {
                !it.noteOpen && !it.sessionSlotAdopted && !it.sessionLoaded && !it.opening && !it.stylusInContact &&
                    !it.noteTransactionsPending(it.state.document) && it.infiniteOrNull?.hasPendingContentTransaction!=true
            }}
        }
        override fun captureAdoptionProof():()->Boolean {
            val identity=captureNativePresentationIdentity()
            return {matchesNativePresentationIdentity(identity) && hostParkingPanes().all {!it.noteOpen && !it.sessionLoaded}}
        }
        override suspend fun prepareNote(slot:ColdNativeSlot.Note) =
            editor(slot.pane).prepareColdSlot(slot.hint, slot.reopenFromFile, slot.view, null)
        override suspend fun prepareCanvas(slot:ColdNativeSlot.Canvas) =
            editor(slot.pane).prepareColdSlot(slot.hint, slot.reopenFromFile, null, slot.view)
        override fun attachShared(slot:ColdNativeSlot.Shared)=editor(slot.pane).adoptColdSharedView(editor(slot.ownerPane),slot.view)
        override fun applyLayout(layout:ColdNativeLayout) {
            splitRatio=layout.ratio;splitSideBySide=layout.sideBySide;splitReversed=layout.reversed
            focusedPane=layout.focusedPane
            for(ed in listOfNotNull(this@Editor,secondary)) ed.presentationChanged()
        }
        private fun participant(onVerify:suspend ()->Boolean,onClaim:()->Boolean,onApply:()->Unit,onClose:suspend ()->Unit)=
            object:NativeColdRestoreCoordinator.Participant {
                override suspend fun verify()=onVerify()
                override fun claim()=onClaim()
                override fun apply()=onApply()
                override suspend fun close()=onClose()
            }
    }
    private fun applyColdNoteView(view:ColdNativeView?) {
        view?.let {v->
            v.zoomLocked?.let(::installZoomLock)
            installViewOverrides(v.position.overrides)
            state.pendingInitialView=InitialView.Restore(v.position.zoom,v.position.x,v.position.y,v.fitWidth)
            state.didInitialFit=false
            if(state.viewportW>0) state.establishInitialView()
        }
    }
    private fun adoptColdSharedView(owner:Editor,view:ColdNativeView?) {
        attachSharedViewSettled(owner)
        applyColdNoteView(view)
    }

    private suspend fun prepareColdSlot(hint: NativeRestoreHint?, fromFile: Boolean, noteView: ColdNativeView?,
        canvasView: ColdCanvasView?): NativeColdRestoreCoordinator.Participant? {
        val initial = sessionAdoptionSequence
        fun current() = !noteOpen && !opening && sessionOwner.isCurrent() && sessionAdoptionSequence == initial
        if (!current()) return null
        var decoded: DecodedFile? = null
        var saved: com.xnotes.platform.SessionStore.Snapshot? = null
        var board: com.xnotes.core.infinite.InfiniteDocument? = null
        var sessionEvidence: com.xnotes.format.RecordingBodyEvidence? = null
        var accepted = false
        var originalStamp: FileStamp? = null
        var originalUri: String? = null
        try {
            withContext(Dispatchers.IO) {
                if (fromFile) {
                    val source = requireNotNull(hint)
                    val uri = notebookStorage.registry.resolve(source.documentId) ?: requireNotNull(source.path)
                    originalUri = uri
                    originalStamp = stampOf(uri)
                    require(notebookStorage.identity(uri)?.documentId == source.documentId)
                    val name = queryDisplayName(android.net.Uri.parse(uri))
                    notebookStorage.ensure(uri, name.orEmpty(), source.kind.extension)
                    val caller = kotlinx.coroutines.currentCoroutineContext()
                    decoded = decodeFile(uri, name, source.kind, source.documentId, DocumentCodec.ReadTiming()) { caller.ensureActive() }
                } else {
                    if (hint?.kind != DocumentKind.CANVAS) saved = session.load()
                    if (saved == null && hint?.kind != DocumentKind.NOTE) board = canvasSession.load()
                    val id = (saved?.document?.identity ?: board?.identity)?.documentId
                    if (id != null && AudioRecovery.needsDurableEvidence(id)) {
                        sessionEvidence = com.xnotes.format.RecordingBodyEvidence.decoded(saved?.document, board)
                    }
                }
            }
            val note = decoded?.note ?: saved?.document
            val canvas = decoded?.canvas ?: board
            val id = (note?.identity ?: canvas?.identity)?.documentId ?: return null
            if (hint != null && hint.documentId != id || !current()) return null
            var adopted = false
            return object : NativeColdRestoreCoordinator.Participant {
                override suspend fun verify(): Boolean {
                    val uri = originalUri
                    val unchanged = uri == null || withContext(Dispatchers.IO) { stampOf(uri) == originalStamp }
                    return unchanged && current()
                }
                override fun claim() = current()
                override fun apply() {
                    if (note != null) {
                        val dirtyBeforeOpen = note.dirty
                        replaceDocument(note)
                        if (fromFile) savedAssets = decoded?.savedAssets
                        note.dirty = dirtyBeforeOpen
                        dirty = dirtyBeforeOpen
                        if (!fromFile) unverifiedSessionOrigin = UnverifiedSessionOrigin(note)
                        maybeBindAutosave(note.path)
                        val view = noteView?.copy(zoomLocked = noteView.zoomLocked ?: saved?.zoomLocked) ?: saved?.let {
                            ColdNativeView(ReadingPosition(it.zoom, it.scrollX, it.scrollY, it.viewOverrides), false, it.zoomLocked)
                        }
                        applyColdNoteView(view)
                        restoredPagedSession = true
                    } else {
                        val doc = requireNotNull(canvas)
                        canvasView?.let { doc.lastView = com.xnotes.core.infinite.Waypoint("", it.centerX, it.centerY, it.zoom) }
                        openCanvasDocument(doc, doc.path, doc.displayName, fromSession = !fromFile)
                        if (!fromFile) unverifiedCanvasSessionOrigin = UnverifiedCanvasSessionOrigin(doc)
                    }
                    adopted = true
                    acknowledgeRecordingRead(decoded?.evidence ?: sessionEvidence)
                }
                override suspend fun close() { if (!adopted) decoded?.assets?.deleteRecursively() }
            }.also { accepted = true }
        } finally { if (!accepted) decoded?.assets?.deleteRecursively() }
    }

    internal suspend fun restoreSession(expectedHint: NativeRestoreHint? = null) {
        val candidate = prepareColdSlot(expectedHint, false, null, null) ?: return
        try { if (candidate.verify() && candidate.claim()) candidate.apply() } finally { candidate.close() }
    }

    private fun refreshView() {
        presentationChanged()
        referenceLocator.applyIfReady()
        if (editingTable != null || tableMenu != null) tableChromeTick++
        followNotePeek()
        if (!canvasTouched) settlePdfTextMenu()
        zoomPercent = (state.zoom * 100).roundToInt()
        zoomFit = when {
            state.fitWidthActive -> R.string.fit_width_short
            state.fitHeightActive -> R.string.fit_height_short
            else -> null
        }
        pageIndex = state.currentPageIndex()
        warmVisibleLinks(pageIndex)
        if (controller.isEditingText) editingField = controller.editingField()
        refreshTextBar()
    }

    private fun warmVisibleLinks(pageIndex: Int) {
        val src = pdfSource ?: return
        val pdfIdx = state.document.pages.getOrNull(pageIndex)?.pdfKey ?: return
        src.warmLinks(pdfIdx)
    }

    private fun refreshTextBar() {
        textBar = controller.computeTextBar()
    }

    override fun setTextFace(face: FontFace) {
        controller.setTextFace(face)
        refreshTextBar()
    }

    override fun setTextPointSize(size: Double) {
        controller.setTextPointSize(size)
        refreshTextBar()
    }

    override fun updateEditingText(text: String) {
        controller.updateEditingText(text)
    }

    override fun commitText(text: String?) {
        controller.commitTextEdit(text, select = true)
    }

    override fun panWhileEditing(dxFinger: Float, dyFinger: Float) {
        controller.panWhileEditing(dxFinger.toDouble(), dyFinger.toDouble())
    }

    val documentStyle: PageStyle get() = state.document.style

    val currentPage: Page? get() = state.document.pages.getOrNull(state.currentPageIndex())

    val currentPageStyle: PageStyle
        get() = currentPage?.style ?: PageStyle()

    var newNoteStyle by mutableStateOf(settings.newNoteStyle)
        private set

    fun saveNewNoteStyle(style: PageStyle) {
        if (newNoteStyle == style) return
        // New notes copy their template from the library, so adopt one only this note carries.
        style.template?.let { if (TemplateLibrary.entry(it) == null) keepNoteTemplate(it) }
        newNoteStyle = style
        settings = settings.copy(newNoteStyle = style)
        settingsRepo.save(settings)
    }

    var newNoteFlow by mutableStateOf(settings.newNoteFlow ?: factoryFlow)
        private set

    val factoryBox: com.xnotes.core.model.BoxDefaults get() = com.xnotes.core.model.BoxDefaults(factoryFlow.face, factoryFlow.sizePt)

    var boxDefaults by mutableStateOf(settings.textBox ?: factoryBox)
        private set

    init {
        controller.boxDefaults = boxDefaults
    }

    fun saveBoxDefaults(defaults: com.xnotes.core.model.BoxDefaults) {
        if (boxDefaults == defaults) return
        boxDefaults = defaults
        controller.boxDefaults = defaults
        settings = settings.copy(textBox = defaults.takeIf { it != factoryBox })
        settingsRepo.save(settings)
    }

    override fun selectedTextBox(): TextItem? = if (hasSelection) controller.selectedItems().singleOrNull() as? TextItem else null

    override fun editSelectedTextBox() {
        selectionMenu = null
        controller.editSelectedText()
    }

    override fun setSelectedBoxStyle(style: com.xnotes.core.model.BoxStyle, preview: Boolean) = controller.restyleSelectedBox(style, preview)

    fun saveNewNoteFlow(defaults: FlowDefaults) {
        if (newNoteFlow == defaults) return
        newNoteFlow = defaults
        settings = settings.copy(newNoteFlow = defaults.takeIf { it != factoryFlow })
        settingsRepo.save(settings)
    }

    var newCanvasBackground by mutableStateOf(settings.newCanvasBackground)
        private set

    fun saveNewCanvasBackground(background: com.xnotes.core.infinite.CanvasBackground?) {
        if (newCanvasBackground == background) return
        newCanvasBackground = background
        settings = settings.copy(newCanvasBackground = background)
        settingsRepo.save(settings)
    }

    override fun swatches(role: SwatchRole): List<Rgba> = settings.swatchesFor(role)

    override fun setSwatch(role: SwatchRole, index: Int, color: Rgba) {
        settings = settings.withSwatch(role, index, color)
        saveSettingsSoon()
    }

    private fun blankDocument(): Document {
        val (w, h) = settings.prefs.newPagePixels()
        return Document.blankPixels(Document.DEFAULT_NEW_PAGES, w, h).also { it.created = System.currentTimeMillis() }
    }

    private fun stampNewNoteDefaults(doc: Document): Document {
        doc.enableReferenceAnchors()
        doc.style = settings.newNoteStyle
        TemplateLibrary.embed(doc, doc.style.template, imageDir)
        // A default whose template left the library falls back to the built-in ruling.
        doc.style.template?.let { key ->
            if (key != PageTemplates.NONE && !PageTemplates.isBuiltIn(key) && key !in doc.templates && key !in doc.templatePackages) {
                doc.style = doc.style.withTemplate(null, PageTemplates.NONE)
            }
        }
        (settings.newNoteFlow ?: factoryFlow).applyTo(doc.flow)
        return doc
    }

    fun setDocumentStyle(style: PageStyle, pages: Map<Page, PageStyle> = emptyMap()) {
        val prev = state.document.style
        if (prev == style && pages.isEmpty()) return
        TemplateLibrary.embed(state.document, style.template, imageDir)
        state.document.style = style
        for ((page, own) in pages) {
            page.style = own
            state.invalidateBackground(page)
        }
        applyStyleChange(prev, style, state.document.pages.toList())
    }

    fun setDocumentTemplate(key: String, memory: TemplateMemory) {
        val change = memory.pickForNote(state.document, key)
        setDocumentStyle(change.style, change.pages)
    }

    fun resetDocumentStyle(memory: TemplateMemory) {
        val change = memory.resetNote(state.document)
        setDocumentStyle(change.style, change.pages)
    }

    fun setCurrentPageTemplate(key: String?, memory: TemplateMemory) {
        val page = currentPage ?: return
        setCurrentPageStyle(memory.pickForPage(state.document, page, key))
    }

    fun setCurrentPageStyle(style: PageStyle) {
        val page = currentPage ?: return
        val prev = page.style
        if (prev == style) return
        TemplateLibrary.embed(state.document, style.template, imageDir)
        page.style = style
        applyStyleChange(prev, style, listOf(page))
    }

    val documentMargins: PageMargins get() = state.document.margins

    val currentPageMargins: PageMargins
        get() = state.document.pages.getOrNull(state.currentPageIndex())?.margins ?: PageMargins()

    fun setDocumentMargins(margins: PageMargins) {
        if (state.document.margins == margins) return
        state.document.margins = margins
        applyMarginChange()
    }

    fun setCurrentPageMargins(margins: PageMargins) {
        val page = state.document.pages.getOrNull(state.currentPageIndex()) ?: return
        if (page.margins == margins) return
        page.margins = margins
        applyMarginChange()
    }

    private fun applyMarginChange() {
        state.invalidatePageGeometry()
        state.relayout()
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    val newPageSize: PageSizeChoice? get() = state.document.newPageSize

    fun setNewPageSize(size: PageSizeChoice?) {
        if (state.document.newPageSize == size) return
        state.document.newPageSize = size
        state.document.dirty = true
        refreshContent()
    }

    private fun applyStyleChange(prev: PageStyle, next: PageStyle, pages: List<Page>) {
        val rulingChanged = prev.template != next.template ||
            prev.patternColor != next.patternColor ||
            prev.spacing != next.spacing ||
            prev.accentColor != next.accentColor ||
            prev.params != next.params ||
            prev.colors != next.colors
        if (rulingChanged) {
            if (pages.size == 1) state.invalidateBackground(pages[0]) else state.invalidateAllBackgrounds()
        } else {
            state.invalidatePaper()
        }
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    //     closed note loaded by URI, or a page subset), not necessarily the open one ---

    private fun exportPaper(doc: Document, page: Page): Rgba =
        page.resolvedPageColor(doc, state.pageColorOverride) ?: state.palette.paper

    private fun paintExportRuling(doc: Document, page: Page, r: Renderer) {
        val cover = exportFootprint(doc, page)
        paintPaperStrips(r, page.paperStrips(doc, exportPaper(doc, page)))
        TemplateLibrary.paint(r, doc, page, cover, cover)
    }

    private fun exportFootprint(doc: Document, page: Page): com.xnotes.core.geometry.Rect {
        val i = page.insets(doc)
        return com.xnotes.core.geometry.Rect(-i.left, -i.top, i.left + page.width + i.right, i.top + page.height + i.bottom)
    }

    private var publishedBackgroundRevision = 0L
    private var sharedInkRegions: List<Pair<Page, Rect>>? = null
    private var sharedLayout: List<Triple<Page, Rect, Int>> = emptyList()
    private fun sharedLayoutSnapshot() = state.document.pages.map { Triple(it, state.footprint(it), it.pdfTurn) }

    private fun refreshContent(notifySharedView: Boolean = true) {
        contentTransactionChanged()
        republishFlowIfStale()
        canUndo = history.canUndo
        canRedo = history.canRedo
        pageCount = state.document.pages.size
        dirty = state.document.dirty
        title = state.document.title
        contentVersion++
        AudioPlayback.closeIfGone(this)
        refreshView()
        refreshSearch()
        if (autosaveUri != null && state.document.dirty) scheduleAutosave()
        if (notifySharedView) sharedPeer()?.let { peer ->
            // This view also changed its layout; record it before the other view becomes the writer.
            sharedLayout = sharedLayoutSnapshot()
            if (peer.pdfSource?.file != state.document.pdfFile) {
                peer.rebuildPdfSource()
                peer.adoptOpenPdf(state.document)
            }
            peer.bookmarkVersion++
            // Keep displayed surfaces until replacement ink is ready. Clearing them made the
            // other pane flash blank on every stroke, including its unchanged PDF background.
            val regions = sharedInkRegions
            if (regions == null) peer.state.refreshAllInk() else peer.state.repairInkRegions(regions)
            if (publishedBackgroundRevision != state.backgroundRevision) {
                peer.state.document.pages.forEach { peer.state.rebakeBackground(it, emptyList()) }
            }
            publishedBackgroundRevision = state.backgroundRevision
            peer.publishedBackgroundRevision = peer.state.backgroundRevision
            val layout = peer.sharedLayoutSnapshot()
            if (layout != peer.sharedLayout) {
                peer.state.relayout()
                peer.sharedLayout = layout
            }
            peer.refreshContent(notifySharedView = false)
            peer.view.requestRender()
        }
        sharedInkRegions = null
    }

    fun pagesSnapshot(): List<Page> = state.document.pages.toList()

    fun pageAt(index: Int): Page? = state.document.pages.getOrNull(index)

    var sidePanelTab by mutableStateOf(SidePanelTab.PAGES)

    var searchFocusTick by mutableStateOf(0)
        private set

    private var tabBeforeSearch = SidePanelTab.PAGES

    val searchOpen: Boolean get() = sidebarVisible && sidePanelTab == SidePanelTab.SEARCH

    fun openSearch() {
        if (sidePanelTab != SidePanelTab.SEARCH) tabBeforeSearch = if (sidebarVisible) sidePanelTab else SidePanelTab.PAGES
        sidePanelTab = SidePanelTab.SEARCH
        sidebarVisible = true
        searchFocusTick++
    }

    fun closeSearch() {
        if (sidePanelTab == SidePanelTab.SEARCH) sidePanelTab = tabBeforeSearch
    }

    fun toggleSearch() {
        if (searchOpen) {
            sidebarVisible = false
            sidePanelTab = tabBeforeSearch
        } else {
            openSearch()
        }
    }

    var searchQuery by mutableStateOf("")
        private set
    var searchMatchCase by mutableStateOf(false)
        private set
    var searchWholeWords by mutableStateOf(false)
        private set

    var searchResults by mutableStateOf<SearchResults?>(null)
        private set

    var searchCurrent by mutableStateOf<SearchHit?>(null)
        private set

    private var search: SearchSession? = null

    private var searchFrom = 0

    private var searchKeep: SearchHit? = null
    private var searchStampSeen = 0L

    private var searchReveal = false

    private val searchUi = object : com.xnotes.core.search.UiThread {
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())

        override fun post(r: Runnable) {
            handler.post(r)
        }

        override fun postDelayed(r: Runnable, delayMs: Long) {
            handler.postDelayed(r, delayMs)
        }

        override fun cancel(r: Runnable) {
            handler.removeCallbacks(r)
        }
    }

    private fun searchCorpus(src: com.xnotes.platform.PdfSource?) = object : SearchCorpus {
        override fun pdfPages(): IntArray = state.document.pages.let { ps -> IntArray(ps.size) { ps[it].pdfKey ?: -1 } }

        override fun typedTexts(): List<TypedText> {
            republishFlowIfStale()
            return TypedTexts.of(state.document.pages, state.document.flow, publishedFlow?.frame)
        }

        override fun pdfText(index: Int): SearchText? = src?.searchText(index)
    }

    fun openSearchSession() {
        if (search != null) return
        search = SearchSession(searchCorpus(pdfSource), searchUi, searchWorker).also { it.onResults = ::onSearchResults }
        searchStampSeen = searchStamp()
        runSearch(now = true)
    }

    fun closeSearchSession() {
        search?.close()
        search = null
        searchResults = null
        searchCurrent = null
        searchKeep = null
        searchTints.show(null, null)
    }

    fun searchFor(text: String) {
        if (text == searchQuery) return
        searchQuery = text
        runSearch(now = false)
    }

    fun toggleSearchMatchCase() {
        searchMatchCase = !searchMatchCase
        runSearch(now = true)
    }

    fun toggleSearchWholeWords() {
        searchWholeWords = !searchWholeWords
        runSearch(now = true)
    }

    fun searchStep(forward: Boolean) {
        val r = searchResults ?: return
        if (r.count == 0) return
        val i = searchCurrent?.let(r::indexOf)?.takeIf { it >= 0 }
        val next = when {
            i == null -> r.firstFrom(state.currentPageIndex())?.takeIf { it >= 0 } ?: 0
            forward -> (i + 1) % r.count
            else -> (i - 1 + r.count) % r.count
        }
        showSearchHit(r.hit(next))
    }

    fun showSearchHit(hit: SearchHit) {
        searchCurrent = hit
        searchReveal = false
        searchTints.show(searchResults, hit)
        searchTints.reveal(hit)
    }

    private fun runSearch(now: Boolean, keep: SearchHit? = null) {
        val s = search ?: return
        searchKeep = keep
        searchReveal = keep == null
        searchFrom = keep?.page ?: state.currentPageIndex()
        s.search(SearchQuery(searchQuery, searchMatchCase, searchWholeWords), searchFrom, now)
    }

    private fun onSearchResults(r: SearchResults?) {
        searchResults = r
        val was = searchCurrent
        if (r == null) {
            searchCurrent = null
        } else if (was == null || r.indexOf(was) < 0) {
            val keep = searchKeep
            val kept = keep?.let { k -> r.hitsOn(k.page).firstOrNull { it.target == k.target && it.sourceStart == k.sourceStart } }
            val i = if (kept != null) r.indexOf(kept) else r.firstFrom(searchFrom)
            searchCurrent = if (i != null && i >= 0) r.hit(i) else null
            if (searchCurrent != null) searchKeep = null
        }
        val current = searchCurrent
        searchTints.show(r, current)
        if (searchReveal && current != null) {
            searchReveal = false
            searchTints.reveal(current)
        }
    }

    private fun searchStamp(): Long {
        var stamp = flowStamp()
        for (p in state.document.pages) {
            stamp = stamp * 31 + System.identityHashCode(p) + (p.pdfKey ?: -1)
            for (item in p.items) {
                if (item is com.xnotes.core.model.TextItem) stamp = stamp * 31 + System.identityHashCode(item) + item.text.hashCode()
            }
        }
        return stamp
    }

    private fun refreshSearch() {
        if (search == null) return
        val stamp = searchStamp()
        if (stamp == searchStampSeen) return
        searchStampSeen = stamp
        runSearch(now = false, keep = searchCurrent)
    }

    fun pageAspectRatio(page: Page): Float = (state.displayH(page) / state.displayW(page)).toFloat()

    fun renderThumbnail(page: Page, widthPx: Int, active: () -> Boolean = { true }, forExport: Boolean = false, lineFloor: Double = 0.0): android.graphics.Bitmap? {
        val cover = state.footprint(page)
        val scale = widthPx / cover.w
        val w = widthPx.coerceAtLeast(1)
        val h = (cover.h * scale).toInt().coerceAtLeast(1)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        val paper = state.paperColor(page)
        surface.fill(paper)
        val r = surface.renderer()
        r.scale(scale, scale)
        r.translate(-cover.left, -cover.top)
        paintPaperStrips(r, page.paperStrips(state.document, paper))
        if (!active()) return null
        // Paints the PDF page too, not just the ruling.
        com.xnotes.platform.PdfSource.withPriority(com.xnotes.platform.PdfPriority.THUMBNAIL) {
            paintBackground(page, r, scale, cover, lineFloor / scale)
        }
        val items = itemsSnapshot(page).let { if (forExport) it.forExport() else it }
        val under = PageLayers.underText(items)
        for (i in 0 until under) items[i].paint(r)
        state.paintFlow?.invoke(page, r, cover)
        (r as? com.xnotes.platform.AndroidRenderer)?.let { ar ->
            ar.mathPace = com.xnotes.platform.MathRendering.Pace.STILL
            state.paintMath?.invoke(page, ar, cover)
            if (ar.standIns > 0) thumbsAwaitMath = true
        }
        for (i in under until items.size) {
            if (!active()) return null
            items[i].paint(r)
        }
        // Painting built this page's ribbons, and the grid renders pages nowhere near the viewport.
        // Register it so the frame loop's sweep reclaims them like any other off-band page.
        state.noteGeometryBuilt(page)
        return surface.bitmap
    }

    private fun itemsSnapshot(page: Page): List<CanvasItem> {
        repeat(8) {
            try {
                return page.layers.ordered(ArrayList(page.items))
            } catch (_: java.util.ConcurrentModificationException) {
                // a main-thread edit landed mid-copy; retry
            }
        }
        return emptyList()
    }

    fun cachedPageThumbnail(page: Page): ImageBitmap? = synchronized(pageThumbs) {
        if (pageThumbsVersion != contentVersion) {
            pageThumbs.evictAll()
            pageThumbsVersion = contentVersion
        }
        pageThumbs.get(page)
    }

    suspend fun pageThumbnail(page: Page, widthPx: Int): ImageBitmap? {
        val generation = thumbnailGeneration
        val version = contentVersion
        cachedPageThumbnail(page)?.let { return it }
        return withContext(Dispatchers.Default) {
            cachedPageThumbnail(page)?.let { return@withContext it }
            // Render in page space sized so the rotated result lands at [widthPx] wide.
            val renderW = (state.outerW(page) * (widthPx / state.displayW(page))).roundToInt().coerceAtLeast(1)
            val bmp = renderThumbnail(page, renderW, active = { isActive && isCurrentThumbnail(generation) }, lineFloor = 1.0)
                ?.let { rotateForView(it) } ?: return@withContext null
            synchronized(pageThumbs) {
                if (!isActive || !isCurrentThumbnail(generation) || version != contentVersion) {
                    bmp.recycle()
                    null
                } else {
                    bmp.asImageBitmap().also { pageThumbs.put(page, it) }
                }
            }
        }
    }

    private fun rotateForView(bmp: android.graphics.Bitmap): android.graphics.Bitmap {
        val deg = viewSettings.rotation
        if (deg == 0) return bmp
        val m = android.graphics.Matrix().apply { postRotate(deg.toFloat()) }
        return android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    fun addBookmark(label: String) {
        state.document.bookmarks.add(Bookmark(state.currentPageIndex(), label))
        bookmarksChanged()
    }

    fun toggleBookmark(index: Int) {
        val marks = state.document.bookmarks
        val taken = marks.withIndex().filter { it.value.page == index }
        if (taken.isEmpty()) {
            marks.add(Bookmark(index, appContext.getString(R.string.page_n, index + 1)))
        } else {
            for ((slot, _) in taken.asReversed()) marks.removeAt(slot)
            say(appContext.getString(R.string.bookmark_removed), appContext.getString(R.string.undo) to {
                for ((slot, mark) in taken) marks.add(slot.coerceAtMost(marks.size), mark)
                bookmarksChanged()
            })
        }
        bookmarksChanged()
    }

    private fun bookmarksChanged() {
        state.document.dirty = true
        bookmarkVersion++
        dirty = true
        view.requestRender()
    }

    fun renameBookmark(mark: Bookmark, label: String) {
        val found = state.document.bookmarks.firstOrNull { it === mark } ?: return
        if (label.isBlank() || label == found.label) return
        found.label = label
        state.document.dirty = true
        bookmarkVersion++
        dirty = true
    }

    fun removeBookmark(mark: Bookmark) {
        val i = state.document.bookmarks.indexOfFirst { it === mark }
        if (i < 0) return
        state.document.bookmarks.removeAt(i)
        bookmarksChanged()
    }

    private fun liveReferenceOwners(documentId:String)=openPanes.filter {it.missingDocument==null}.map {it.documentOwner}.distinct()
        .filter {owner->if(owner.canvasOpen) owner.infiniteOrNull?.document?.identity?.documentId==documentId
            else owner.state.document.identity.documentId==documentId}
    internal suspend fun prepareReference(target:com.xnotes.storage.NativeReferenceTarget,region:Rect?=null,
                                          selectedUri:String?=null,pagedDestination:Editor?=null,
                                          allowCanvasHome:Boolean=false):NativeReferencePreparation {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.prepareReference(target,region,selectedUri,pagedDestination,allowCanvasHome)
        if(region!=null && ((target.pageId==null && target.requiredKind!=DocumentKind.CANVAS) ||
                listOf(region.x,region.y,region.w,region.h).any {!it.isFinite()} || region.w<=0 || region.h<=0))
            return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE)
        val initialSlots=hostParkingSlots();val initialMissing=initialSlots.map {it.pane.missingDocument}
        fun initialCurrent()=sameHostParkingSlots(initialSlots) && initialSlots.zip(initialMissing).all {(slot,m)->slot.pane.missingDocument===m}
        fun freeze(uri:String?,owner:Editor?,name:String?,kind:DocumentKind):NativeReferencePreparation {
            if(!sessionOwner.isCurrent() || opening) return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.BUSY)
            if(target.requiredKind!=null && target.requiredKind!=kind)
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.UNSUPPORTED)
            if(kind==DocumentKind.CANVAS && (target.pageId!=null || region!=null && target.requiredKind!=DocumentKind.CANVAS))
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.UNSUPPORTED)
            val slots=hostParkingSlots();val missing=slots.map {it.pane.missingDocument}
            if(slots.any {!it.pane.sessionOwner.isCurrent() || !it.owner.sessionOwner.isCurrent()})
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            val destination=pagedDestination.takeIf {kind==DocumentKind.NOTE}
            if(destination!=null && (slots.none {it.pane===destination} || destination.canvasOpen && !allowCanvasHome ||
                    owner!=null && owner!==destination))
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            val model=owner?.takeUnless {it.canvasOpen}?.state?.document
            val canvas=owner?.takeIf {it.canvasOpen}?.infiniteOrNull?.document
            if(region!=null && kind==DocumentKind.NOTE && model!=null && owner?.incompleteNoteModel?.get()===model)
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE)
            if(owner!=null && (if(kind==DocumentKind.CANVAS) canvas==null else model==null))
                return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            // A retained source keeps its original strict edit source; this navigation never saves it.
            val page=try {
                canvas?.let {target.canvas(it)}
                model?.let(target::page)
            } catch(error:com.xnotes.storage.NativeReferenceFailure) {
                return NativeReferencePreparation.Failed(error.issue)
            }
            val identity=model?.identity ?: canvas?.identity;val path=model?.path ?: canvas?.path;val scope=model?.pageReferenceScope
            val guards=slots.filter {it.open && (destination==null || it.pane===destination)}.map {it.owner}.distinct().filter {it!==owner}
            val request=NativeReferenceRequest.observe(referenceIssuer,this,target,kind,region,uri,name,owner,guards,model,page,canvas,
                valid={sameHostParkingSlots(slots) && slots.zip(missing).all {(slot,m)->slot.pane.missingDocument===m} &&
                    (owner==null || if(kind==DocumentKind.CANVAS) owner.canvasOpen && owner.infiniteOrNull?.document===canvas &&
                        canvas!!.identity==identity && canvas.path==path && runCatching {target.canvas(canvas);true}.getOrDefault(false)
                    else !owner.canvasOpen && owner.state.document===model && model!!.identity==identity && model.path==path &&
                        model.pageReferenceScope===scope && runCatching {target.page(model)===page}.getOrDefault(false))},
                active={slots.all {it.pane.sessionOwner.isCurrent() && it.owner.sessionOwner.isCurrent()}},
                pagedDestination=destination)
            return NativeReferencePreparation.Ready(request)
        }
        val first=liveReferenceOwners(target.documentId)
        if(first.size>1) return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.DUPLICATE)
        val initialSource=first.singleOrNull()
        val initialKind=initialSource?.let {if(it.canvasOpen) DocumentKind.CANVAS else DocumentKind.NOTE}
        val initialModel=initialSource?.takeUnless {it.canvasOpen}?.state?.document
        val initialCanvas=initialSource?.takeIf {it.canvasOpen}?.infiniteOrNull?.document
        val initialIdentity=initialModel?.identity ?: initialCanvas?.identity
        val initialPath=initialModel?.path ?: initialCanvas?.path
        val initialScope=initialModel?.pageReferenceScope
        val resolved=try {withContext(Dispatchers.IO) {
            val coroutine=kotlinx.coroutines.currentCoroutineContext();val checkActive={coroutine.ensureActive()}
            val registry=notebookStorage.registry
            val knownKind=when(registry.kindForId(target.documentId)) {
                null->null;"xnote"->DocumentKind.NOTE;"xcanvas"->DocumentKind.CANVAS
                else->throw com.xnotes.storage.NativeReferenceFailure(com.xnotes.storage.NativeReferenceIssue.UNSUPPORTED)
            }
            if(initialKind!=null && knownKind!=null && initialKind!=knownKind)
                throw com.xnotes.storage.NativeReferenceFailure(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            if(registry.locations(target.documentId).size>1) throw com.xnotes.storage.NativeReferenceFailure(com.xnotes.storage.NativeReferenceIssue.DUPLICATE)
            val uri=selectedUri ?: registry.resolve(target.documentId)
            val kind=initialKind ?: knownKind ?: uri?.let {
                val catalog = com.xnotes.map.source.AndroidSourceCatalogs(appContext).read(it)
                require(catalog?.documentId == target.documentId)
                when (catalog?.kind) {
                    com.xnotes.map.source.SourceCatalog.Kind.NOTE -> DocumentKind.NOTE
                    com.xnotes.map.source.SourceCatalog.Kind.CANVAS -> DocumentKind.CANVAS
                    else -> null
                }
            }
                ?: throw com.xnotes.storage.NativeReferenceFailure(com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE)
            val actualName=uri?.let {location->runCatching {
                val parsed=android.net.Uri.parse(location)
                if(parsed.scheme=="file") java.io.File(requireNotNull(parsed.path)).name
                else appContext.contentResolver.query(parsed,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                    ?.use {c->if(c.moveToFirst() && !c.isNull(0)) c.getString(0) else null}
            }.getOrNull()?.takeIf {it.isNotBlank()}}
            Triple(uri,actualName ?: registry.nameForId(target.documentId)?.takeIf {it.isNotBlank()},kind)
        }} catch(error:java.util.concurrent.CancellationException) {throw error
        } catch(error:Exception) {return NativeReferencePreparation.Failed(referenceIssue(error))}
        if(!initialCurrent() || initialSource!=null && (if(initialKind==DocumentKind.CANVAS)
                initialSource.infiniteOrNull?.document!==initialCanvas || initialCanvas?.identity!=initialIdentity || initialCanvas?.path!=initialPath
            else initialSource.state.document!==initialModel || initialModel?.identity!=initialIdentity ||
                initialModel?.path!=initialPath || initialModel?.pageReferenceScope!==initialScope))
            return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val uri=resolved.first;val kind=resolved.third
        val after=liveReferenceOwners(target.documentId)
        if(after.size>1) return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.DUPLICATE)
        if(after.size==1) {
            val owner=after.single();val actualKind=if(owner.canvasOpen) DocumentKind.CANVAS else DocumentKind.NOTE
            if(actualKind!=kind) return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            return if(owner.canvasOpen) freeze(owner.infinite.document.path,owner,owner.infinite.document.displayName,kind)
                else freeze(owner.state.document.path,owner,owner.state.document.displayName,kind)
        }
        if(uri==null) return NativeReferencePreparation.Failed(com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE)
        return freeze(uri,null,resolved.second ?: DocumentKind.withSuffix(appContext.getString(R.string.untitled),kind),kind)
    }
    private fun referenceIssue(error:Exception)=when(error) {
        is com.xnotes.storage.NativeReferenceFailure->error.issue
        else->com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE
    }
    private class ReferenceOpenContext(val reference:NativeReferenceRequest,val stillCurrent:()->Boolean,
        val onOpened:(NativeReferenceResult.Opened)->Unit) {
        var result:NativeReferenceResult?=null
        fun current()=reference.current() && stillCurrent()
        fun failed(issue:com.xnotes.storage.NativeReferenceIssue) {result=NativeReferenceResult.Failed(issue)}
    }
    internal suspend fun openReference(request:NativeReferenceRequest,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
        stillCurrent:()->Boolean={true},beforeAdopt:(()->Boolean)?=null,onOpened:(NativeReferenceResult.Opened)->Unit={}):NativeReferenceResult {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.openReference(request,explicitlyDiscarded,stillCurrent,beforeAdopt,onOpened)
        if(!request.issuedBy(referenceIssuer) || request.workspace!==this || !stillCurrent())
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        if(request.keptOwner!=null) return locateReference(request,explicitlyDiscarded,stillCurrent,beforeAdopt,onOpened)
        if(!request.current()) return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        if(liveReferenceOwners(request.target.documentId).isNotEmpty())
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val uri=request.uri ?: return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.UNAVAILABLE)
        val context=ReferenceOpenContext(request,stillCurrent,onOpened)
        val destination=request.pagedDestination ?: this
        val success=destination.openNative(uri,request.displayName,request.kind,request.pagedDestination==null,
            explicitlyDiscarded,reference=context,beforeAdopt=beforeAdopt)
        return if(success) context.result ?: NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
            else (context.result as? NativeReferenceResult.Failed) ?: NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
    }
    internal suspend fun locateReference(request:NativeReferenceRequest,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
        stillCurrent:()->Boolean={true},beforeAdopt:(()->Boolean)?=null,onOpened:(NativeReferenceResult.Opened)->Unit={}):NativeReferenceResult {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.locateReference(request,explicitlyDiscarded,stillCurrent,beforeAdopt,onOpened)
        if(!request.issuedBy(referenceIssuer) || request.workspace!==this || !stillCurrent())
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val keep=request.keptOwner ?: return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        if(beforeAdopt==null) acceptPresentationIntent()
        try {
            if(request.kind==DocumentKind.CANVAS) request.canvasModel?.let {request.target.canvas(it)}
            else if(keep.state.document===request.model) request.target.page(keep.state.document)
        } catch(error:com.xnotes.storage.NativeReferenceFailure) {return NativeReferenceResult.Failed(error.issue)}
        if(!request.current()) return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val destination=request.pagedDestination
        if(destination!=null && (request.kind!=DocumentKind.NOTE || keep!==destination || keep.documentOwner!==keep))
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val receiver=destination ?: this
        val whole=destination==null
        val slots=receiver.captureOpenSlots(whole)
        if(!receiver.settleOpenSlots(slots,whole,explicitlyDiscarded,null,retainedOwner=keep,
                preserveRetainedInput=destination!=null))
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.BUSY)

        val stamps=slots.map(::OpenReadStamp)
        val duplicate=try {withContext(Dispatchers.IO) {notebookStorage.registry.locations(request.target.documentId).size>1}}
            catch(error:java.util.concurrent.CancellationException) {throw error}
            catch(error:Exception) {return NativeReferenceResult.Failed(referenceIssue(error))}
        if(duplicate) return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.DUPLICATE)
        if(!request.current() || !stillCurrent() || !stamps.all {it.isCurrent()} ||
            destination!=null && slots.any {mapSourceParkingInputBusy(it)} ||
            !receiver.readyToAdopt(slots,whole,explicitlyDiscarded,null,keep))
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        val page=try {
            if(request.kind==DocumentKind.CANVAS) {request.target.canvas(requireNotNull(request.canvasModel));null}
            else request.target.page(keep.state.document)
        } catch(error:com.xnotes.storage.NativeReferenceFailure) {return NativeReferenceResult.Failed(error.issue)}
        // No suspension from this final check through the owner's UI handoff.
        if(beforeAdopt?.invoke()==false) return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        if(!(request.current() && stillCurrent() && stamps.all {it.isCurrent()} &&
                receiver.readyToAdopt(slots,whole,explicitlyDiscarded,null,keep)))
            return NativeReferenceResult.Failed(com.xnotes.storage.NativeReferenceIssue.CHANGED)
        if(destination==null) detachReferenceOthers(keep)
        focusedPane=keep.pane
        val region=if(request.kind==DocumentKind.CANVAS) keep.infinite.showReferenceRegion(requireNotNull(request.canvasModel),request.region)
            else keep.referenceLocator.show(keep.state.document,page,request.region)
        val result=NativeReferenceResult.Opened(keep,region)
        if(request.kind==DocumentKind.CANVAS) keep.infinite.view.requestRender() else keep.refreshView()
        onOpened(result)
        return result
    }
    private fun detachReferenceOthers(keep:Editor) {
        for(ed in openPanes.toList().filter {it!==keep}) {
            ed.invalidateNativeOpen();ed.retireNoteEditSource();ed.retireCanvasEditSource();ed.resetPenButtons();AudioPlayback.closeFor(ed)
            ed.infiniteOrNull?.let {AudioPlayback.closeFor(it)}
            if(!ed.canvasOpen) ed.saveViewState()
            if(ed.sharedOwner!=null) ed.leaveSharedDocument()
            ed.noteDebounceJob?.cancel();ed.autosaveUri=null;ed.canvasAutosaveUri=null;ed.canvasOpen=false;ed.noteOpen=false
            ed.missingDocument=null
        }
    }

    suspend fun openAsync(uri:String,name:String?=null) {openNative(uri,name,DocumentKind.NOTE)}

    internal val penInputOwnerToken:Any
        get()=if(canvasOpen) infinite.presentationModelIdentity else presentationModelIdentity

    internal suspend fun prepareNativePairOpen(first:NativeSplitSource,second:NativeSplitSource,
        layout:NativeSplitOpenLayout=NativeSplitOpenLayout(),explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
        stillCurrent:()->Boolean={true},guardOwners:suspend (List<Editor>,()->Boolean)->Set<OpenDiscard>?={_,_->emptySet()}):PreparedNativeSplitOpen? {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.prepareNativePairOpen(first,second,layout,explicitlyDiscarded,stillCurrent,guardOwners)
        val positions=listOfNotNull(layout.firstPosition,layout.secondPosition)
        if(!stillCurrent() || !layout.ratio.isFinite() || positions.any {it.zoom<=0 || !it.zoom.isFinite() || !it.x.isFinite() || !it.y.isFinite()} ||
            hostParkingPanes().any {it.opening || !it.sessionOwner.isCurrent()}) return null
        val other=secondaryPane();val slots=hostParkingSlots();val missing=slots.map {it.pane.missingDocument}
        val operation=Any();pagedPairRequest=operation
        class Candidate(val source:NativeSplitSource,val retained:Editor?) {
            val model=retained?.state?.document
            val timing=DocumentCodec.ReadTiming()
            var decoded: DecodedFile? = null
            var version: TabVersion? = null
            var adopted = false
            var documentId: String? = null
        }
        val candidates=linkedMapOf<String,Candidate>();var handedOff=false
        fun valid()=pagedPairRequest===operation && stillCurrent() && sameHostParkingSlots(slots) &&
            slots.zip(missing).all {(slot,placeholder)->slot.pane.missingDocument===placeholder}
        suspend fun release() {
            if(pagedPairRequest===operation) pagedPairRequest=null
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                candidates.values.filterNot { it.adopted }.forEach { it.decoded?.assets?.deleteRecursively() }
            }
        }
        try {
            val inputs=listOf(first,second)
            for(source in inputs) {
                require(source.uri.isNotBlank())
                source.expectedId?.let {require(java.util.UUID.fromString(it).toString()==it)}
                val key=documentKey(source.uri)
                if(key in candidates) continue
                val owners=slots.filter {it.open && it.pane.missingDocument==null &&
                    it.pane.visibleDocumentUri?.let {uri->documentKey(uri)==key}==true}.map {it.owner}.distinct()
                if(owners.size>1 || owners.any {it.canvasOpen}) return null
                candidates[key]=Candidate(source,owners.singleOrNull())
            }
            val pair=inputs.map {candidates.getValue(documentKey(it.uri))}
            val same=pair[0]===pair[1]
            val firstTarget=pair[0].retained ?: if(pair[1].retained===this) other else this
            val secondTarget=if(same) (if(firstTarget===this) other else this)
                else pair[1].retained ?: if(firstTarget===this) other else this
            if(firstTarget===secondTarget) return null
            val retained=candidates.values.mapNotNull {it.retained}.toSet()
            val leaving=slots.filter {it.open && it.owner !in retained}.map {it.owner}.distinct()
            if (leaving.any { it.stylusInContact }) return null
            // Confirm new sources before asking an active text editor to finish its draft.
            val registered = mutableSetOf<String>()
            if (leaving.any { it.controller.activeTextItem() != null }) {
                for (candidate in candidates.values.filter { it.retained == null }) {
                    val source = candidate.source
                    if (!registerForOpen(source.uri, source.name, "xnote") || !valid()) return null
                    registered += source.uri
                }
            }
            val decision=guardOwners(leaving,::valid) ?: return null
            if(!valid()) return null
            val discards=(explicitlyDiscarded+decision).filter {it.owner !in retained}.toSet()
            if(discards.any {it.owner in leaving && !it.applies()}) return null
            for(owner in slots.filter {it.open}.map {it.owner}.distinct()) {
                val physical=slots.filter {it.open && it.owner===owner}
                for(slot in physical) {slot.pane.noteWriteJob?.join();slot.pane.canvasWriteJob?.join();slot.pane.awaitSessionEncoders()}
                if(!valid()) return null
                if(owner in retained) {
                    if(!owner.awaitNoteCapture(owner.state.document,preserveInput=true)) return null
                } else {
                    if(discards.any {it.owner===owner && !it.applies()}) return null
                    if(discards.any {it.owner===owner && it.applies()}) continue
                    for(slot in physical) {
                        AudioRecording.stopFor(slot.pane)
                        if(slot.canvas) {AudioRecording.stopFor(slot.pane.infinite);slot.pane.infinite.commitText()}
                        else {slot.pane.commitText();slot.pane.flowText.endSession()}
                    }
                    if(!owner.flushSplitDocument()) return null
                }
            }
            for(slot in slots) {slot.pane.noteWriteJob?.join();slot.pane.canvasWriteJob?.join();slot.pane.awaitSessionEncoders()}
            afterInputDispatch();if(!valid()) return null
            val stamps=slots.map(::OpenReadStamp);val inputRevisions=slots.map {it.pane.hostInputRevision}
            val tokens=slots.map {it.pane.penInputOwnerToken}
            for (candidate in candidates.values) {
                val source = candidate.source
                if (source.uri !in registered && !registerForOpen(source.uri, source.name, "xnote", { candidate.version = it })) return null
                val id = withContext(Dispatchers.IO) {
                    val caller = kotlinx.coroutines.currentCoroutineContext()
                    val check = { caller.ensureActive(); check(pagedPairRequest === operation) }
                    if (candidate.retained == null) {
                        candidate.decoded = decodeTab(tabCache, candidate.version, source.uri, source.name, DocumentKind.NOTE, source.expectedId, candidate.timing, check)
                        candidate.decoded?.note?.identity?.documentId
                    } else notebookStorage.registry.idAt(source.uri)
                } ?: return null
                if (!valid() || inputs.any { documentKey(it.uri) == documentKey(source.uri) && it.expectedId != null && it.expectedId != id }) return null
                if (candidate.model != null && candidate.model.identity.documentId != id) return null
                candidate.documentId = id
            }
            if (candidates.values.map { it.documentId }.distinct().size != candidates.size) return null
            val keepPeer=same && pair[0].retained!=null && secondTarget.noteOpen && secondTarget.sharedOwner===firstTarget &&
                secondTarget.state.document===firstTarget.state.document
            val changed=listOfNotNull(firstTarget.takeIf {pair[0].retained==null},
                secondTarget.takeIf {if(same) !keepPeer else pair[1].retained==null}).toSet()
            fun recordingCanStay():Boolean {
                val owner=AudioRecording.session?.owner ?: return true
                return changed.none {owner===it || owner===it.infiniteOrNull}
            }
            fun current()=valid() && recordingCanStay() && stamps.all {it.isCurrent()} &&
                slots.zip(inputRevisions).all {(slot,revision)->slot.pane.hostInputRevision==revision} &&
                slots.zip(tokens).all {(slot,token)->slot.pane.penInputOwnerToken===token} &&
                slots.none {mapSourceParkingInputBusy(it) || hostParkingWriterBusy(it)} &&
                candidates.values.all {candidate->candidate.documentId != null &&
                    (candidate.retained==null || candidate.retained.state.document===candidate.model && !candidate.retained.canvasOpen &&
                        candidate.model!!.identity.documentId==candidate.documentId &&
                        candidate.model.path?.let(::documentKey)==documentKey(candidate.source.uri))} &&
                discards.all {it.applies()} && slots.filter {it.open}.map {it.owner}.distinct().all {owner->
                    owner in retained || discards.any {it.owner===owner && it.applies()} ||
                        !(if(owner.canvasOpen) owner.infinite.document.dirty else owner.state.document.dirty)}
            if(!current()) return null
            val handoffs=if(retained.size==1) slots.filter {it.open && it.pane in changed}.map {it.pane to retained.single()} else emptyList()
            val focus=if(layout.focused==Pane.PRIMARY) firstTarget else secondTarget
            val cap=PreparedNativeSplitOpen(firstTarget,secondTarget,focus.pane,handoffs,::current,adopt={beforeAdopt->
                if(!current() || !beforeAdopt()) false else {
                    val previous=active;val snapshot=previous.penSnapshot
                    pagedPairRequest=null
                    fun adoptFresh(target:Editor,candidate:Candidate) {
                        val prepared=requireNotNull(candidate.decoded);val model=requireNotNull(prepared.note)
                        target.resetPenButtons()
                        try {target.replaceDocument(model)} finally {if(target.state.document===model) {
                            candidate.adopted = true
                            target.savedAssets = prepared.savedAssets
                            target.incompleteNoteModel = java.lang.ref.WeakReference(model.takeUnless { prepared.complete })
                            target.acknowledgeRecordingRead(prepared.evidence)
                        }}
                        target.state.openFileBytes=prepared.byteSize;target.state.lastSaveBytes=prepared.byteSize
                        target.state.lastOpenInflateMs=candidate.timing.inflateMs;target.state.lastOpenParseMs=candidate.timing.parseMs
                        target.state.lastOpenAssetsMs=candidate.timing.assetsMs;target.state.lastOpenCompactMs=candidate.timing.compactMs
                        target.maybeBindAutosave(candidate.source.uri);target.noteOpen=true;target.missingDocument=null
                        target.rememberOpened(candidate.source.uri,candidate.source.name)
                    }
                    if(pair[0].retained==null) adoptFresh(firstTarget,pair[0])
                    if(same) {if(!keepPeer) secondTarget.attachSharedViewSettled(firstTarget)}
                    else if(pair[1].retained==null) adoptFresh(secondTarget,pair[1])
                    if(focus.documentOwner in retained && previous!==focus) focus.inheritPenInput(snapshot)
                    else if(retained.size==1 && previous in changed) retained.single().inheritPenInput(snapshot)
                    layout.firstPosition?.let(firstTarget::restoreReadingPosition)
                    layout.secondPosition?.let(secondTarget::restoreReadingPosition)
                    splitRatio=layout.ratio.coerceIn(.18f,.82f);splitSideBySide=layout.sideBySide
                    splitReversed=layout.reversed xor (firstTarget.pane!=Pane.PRIMARY);focusedPane=focus.pane
                    true
                }
            },release={release()})
            handedOff=true;return cap
        } catch(error:java.util.concurrent.CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive();return null
        } catch(_:Exception) {return null
        } finally {if(!handedOff) release()}
    }

    private fun attachSharedViewSettled(owner:Editor) {
        AudioPlayback.closeFor(this);infiniteOrNull?.let {AudioPlayback.closeFor(it)}
        invalidateNativeOpen();retireNoteEditSource();retireCanvasEditSource();leaveSharedDocument();resetPenButtons()
        noteDebounceJob?.cancel();canvasDebounceJob?.cancel();ownAutosaveUri=null;canvasAutosaveUri=null
        controller.resetGestureState();clearPageSelection()
        state.document=owner.state.document;sharedOwner=owner;history.shareWith(owner.history);canvasOpen=false
        rebuildPdfSource();adoptOpenPdf(state.document);installViewOverrides(owner.viewOverrides)
        state.relayout();state.pendingInitialView=InitialView.Restore(owner.state.zoom,owner.state.scrollX,owner.state.scrollY)
        state.didInitialFit=false;noteOpen=true;missingDocument=null;sessionModelAdopted()
        sibling?.takeIf {it.secondary===this}?.secondaryStarted=true
        sharedLayout=sharedLayoutSnapshot();owner.sharedLayout=owner.sharedLayoutSnapshot()
        publishedBackgroundRevision=state.backgroundRevision;refreshContent();view.requestRender()
    }

    internal fun readSplitArrangement(uri:String?):SplitArrangementRead {
        val store=SplitArrangementStore(appContext.filesDir)
        if(uri==null) return store.readRecent()
        val document=android.net.Uri.parse(uri)
        if(document.scheme!="content") return store.readManaged(uri)
        return try {
            appContext.contentResolver.openInputStream(document)?.use {SplitOpenCodec.read(it)}
                ?.let {SplitArrangementRead.Ready(it)} ?: SplitArrangementRead.Invalid
        } catch(_:Exception) {SplitArrangementRead.Invalid}
    }

    internal suspend fun prepareNativeSplitFile(uri:String?=null,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
        stillCurrent:()->Boolean={true},guardOwners:suspend (List<Editor>,()->Boolean)->Set<OpenDiscard>?={_,_->emptySet()}):PreparedNativeSplitOpen? {
        val read=withContext(Dispatchers.IO) {readSplitArrangement(uri)}
        if(!stillCurrent()) return null
        val entry=(read as? SplitArrangementRead.Ready)?.request ?: return null
        return when(entry) {
            is SplitOpenRequest.Native->prepareNativeSplitRequest(entry.request,explicitlyDiscarded,stillCurrent,guardOwners)
            SplitOpenRequest.LegacyMapSplit->{message=appContext.getString(R.string.legacy_map_unsupported);null}
        }
    }
    internal suspend fun prepareNativeSplitRequest(request:NativeSplitOpenRequest,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),stillCurrent:()->Boolean={true},
        guardOwners:suspend (List<Editor>,()->Boolean)->Set<OpenDiscard>?={_,_->emptySet()}):PreparedNativeSplitOpen? {
        val resolved=try {withContext(Dispatchers.IO) {
            listOf(request.first,request.second).map {source->
                source.expectedId?.let {id->source.copy(uri=notebookStorage.registry.resolve(id) ?: source.uri)} ?: source
            }
        }} catch(error:java.util.concurrent.CancellationException) {throw error} catch(_:Exception) {null} ?: return null
        if(!stillCurrent()) return null
        return prepareNativePairOpen(resolved[0],resolved[1],request.layout,explicitlyDiscarded,stillCurrent,guardOwners)
    }

    private data class DecodedFile(val note: Document?, val canvas: com.xnotes.core.infinite.InfiniteDocument?,
        val complete: Boolean, val byteSize: Long, val assets: java.io.File, val evidence: com.xnotes.format.RecordingBodyEvidence?,
        val savedAssets: SavedAssets? = null)

    private class CachedTab(val version: TabVersion, val file: DecodedFile)
    private val tabCache = TabCache<CachedTab>(autosaveScope) { it.file.assets.deleteRecursively() }

    internal fun retainCachedTabs(uris: Set<String>) = tabCache.retain(uris)

    internal fun prepareTab(uri: String, name: String, kind: DocumentKind) {
        if (kind != DocumentKind.NOTE && kind != DocumentKind.CANVAS) return
        val limit = settings.prefs.tabCacheMb
        tabCache.prepare(uri) { checkActive ->
            checkActive()
            notebookStorage.readTab(uri, limit) { version, stream ->
                checkActive()
                val id = version.identity.documentId
                if (AudioRecovery.needsDurableEvidence(id)) return@readTab null
                val file = decodeFile(uri, name, kind, id, DocumentCodec.ReadTiming(), stream, checkActive)
                if (file.complete) CachedTab(version, file) else {
                    file.assets.deleteRecursively()
                    null
                }
            }
        }
    }

    private fun decodeTab(cache: TabCache<CachedTab>, version: TabVersion?, uri: String, name: String?, kind: DocumentKind, expectedId: String?,
                          timing: DocumentCodec.ReadTiming, checkActive: () -> Unit): DecodedFile {
        val cached = cache.take(uri)
        if (cached != null) {
            val file = cached.file
            var claimed = false
            try {
                val id = version?.identity?.documentId
                if (version != null && cached.version.matches(version) && (expectedId == null || expectedId == id) &&
                    (kind == DocumentKind.NOTE) == (file.note != null) && !AudioRecovery.needsDurableEvidence(version.identity.documentId) &&
                    file.assets.isDirectory) {
                    checkActive()
                    file.note?.let { it.created = settleCreated(uri, it.created); it.displayName = name }
                    file.canvas?.let { it.created = settleCreated(uri, it.created); it.displayName = name }
                    claimed = true
                    return file
                }
            } finally { if (!claimed) file.assets.deleteRecursively() }
        }
        return decodeFile(uri, name, kind, expectedId, timing, checkActive = checkActive)
    }

    private fun decodeFile(uri: String, name: String?, kind: DocumentKind, expectedId: String?,
        timing: DocumentCodec.ReadTiming, input: java.io.InputStream? = null, checkActive: () -> Unit): DecodedFile {
        val directory = java.nio.file.Files.createTempDirectory(imageDir.toPath(), "open-").toFile()
        var note: Document? = null
        var canvas: com.xnotes.core.infinite.InfiniteDocument? = null
        var complete = false
        var byteSize = -1L
        var evidence: com.xnotes.format.RecordingBodyEvidence? = null
        try {
            val local = notebookStorage.ownedFile(uri)
            byteSize = local?.length() ?: fileSizeOf(uri)
            val id = expectedId ?: notebookStorage.registry.idAt(uri)
            val needsEvidence = id != null && AudioRecovery.needsDurableEvidence(id)
            (input ?: notebookStorage.openInput(uri)).use { stream ->
                val guarded = object : java.io.FilterInputStream(stream) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int { checkActive(); return super.read(b, off, len) }
                    override fun read(): Int { checkActive(); return super.read() }
                }
                if (kind == DocumentKind.NOTE) {
                    val loaded = codec.readObserved(guarded, directory, directory, timing)
                    note = loaded.document
                    complete = loaded.complete
                } else {
                    val loaded = canvasCodec.readObserved(guarded, directory)
                    canvas = loaded.document
                    complete = loaded.complete
                }
            }
            require(id == (note?.identity ?: canvas?.identity)?.documentId)
            if (needsEvidence && complete) evidence = com.xnotes.format.RecordingBodyEvidence.decoded(note, canvas, checkActive)
            val knownAssets = note?.let { storedAssets(uri, it) }
            note?.let {
                if (input == null) it.created = settleCreated(uri, it.created)
                it.path = uri; it.displayName = name; it.dirty = false
            }
            canvas?.let {
                if (input == null) it.created = settleCreated(uri, it.created)
                it.path = uri; it.displayName = name; it.dirty = false
            }
            checkActive()
            return DecodedFile(note, canvas, complete, byteSize, directory, evidence, knownAssets)
        } catch (error: Throwable) {
            directory.deleteRecursively()
            throw error
        }
    }

    private suspend fun openNative(uri:String,name:String?,kind:DocumentKind,fromHome:Boolean=false,
                                   explicitlyDiscarded:Set<OpenDiscard> = emptySet(),cleanOnly:Boolean=false,reference:ReferenceOpenContext?=null,
                                   externalFinalProof:()->Boolean={true},beforeAdopt:(()->Boolean)?=null,
                                   expectedId:String?=null,onAdopted:()->Unit={}):Boolean {
        if(!externalFinalProof() || opening || !sessionOwner.isCurrent() || nativeOpenPenInContact()) return false
        if(beforeAdopt==null) acceptPresentationIntent()
        (sibling?.takeIf {it.secondary===this} ?: this).pagedPairRequest=null
        val request=NativeOpenRequest();nativeOpenRequest=request;opening=true
        val slots=captureOpenSlots(fromHome)
        var opened: DecodedFile? = null
        val started=System.nanoTime();var readMs=-1L;var adopted=false;var adoptedModel:Any?=null;var failure:Throwable?=null
        try {
            val sourceName=name ?: withContext(Dispatchers.IO) {queryDisplayName(android.net.Uri.parse(uri))}
            val rejected=when(DocumentKind.ofName(sourceName.orEmpty())) {
                DocumentKind.MIND_MAP->R.string.legacy_map_unsupported
                DocumentKind.SPLIT->if(withContext(Dispatchers.IO) {readSplitArrangement(uri)}==SplitArrangementRead.Ready(SplitOpenRequest.LegacyMapSplit))
                    R.string.legacy_map_unsupported else R.string.native_split_open_failed
                else->null
            }
            if(!nativeOpenCurrent(request) || !externalFinalProof()) return false
            if(rejected!=null) {message=appContext.getString(rejected);return false}
            if(!settleOpenSlots(slots,fromHome,explicitlyDiscarded,request,cleanOnly)) return false

            val stamps=slots.map(::OpenReadStamp)
            val cache = app.tabCache
            var version: TabVersion? = null
            if (!registerForOpen(uri, sourceName, kind.extension, { version = it }) {
                if (!nativeOpenCurrent(request)) throw java.util.concurrent.CancellationException()
            }) return false
            val timing=DocumentCodec.ReadTiming();val readStarted=System.nanoTime()
            withContext(Dispatchers.IO) {
                val coroutine=kotlinx.coroutines.currentCoroutineContext()
                val checkActive={
                    coroutine.ensureActive()
                    if(!nativeOpenCurrent(request) || reference?.reference?.ioCurrent()==false) throw java.util.concurrent.CancellationException("Open request expired")
                }
                opened = decodeTab(cache, version, uri, name, kind, expectedId ?: reference?.reference?.target?.documentId, timing, checkActive)
                checkActive()
            }
            readMs=(System.nanoTime()-readStarted)/1_000_000
            if(!externalFinalProof() || reference!=null && !reference.current()) return false
            // No suspension from the final workspace check through replacement. A close/new action
            // cannot interleave here, and a late prior request cannot clear another spinner.
            if(!externalFinalProof() || !stamps.all {it.isCurrent()} || !readyToAdopt(slots,fromHome,explicitlyDiscarded,request)) {
                if(nativeOpenCurrent(request)) message=appContext.getString(R.string.native_open_changed)
                return false
            }
            val decoded = requireNotNull(opened)
            val note = decoded.note
            val canvas = decoded.canvas
            val complete = decoded.complete
            val byteSize = decoded.byteSize
            if(reference!=null) {
                if(!reference.current()) return false
                if(kind!=reference.reference.kind || !complete) return false
                if(kind==DocumentKind.CANVAS) reference.reference.target.canvas(requireNotNull(canvas))
                else reference.reference.target.page(requireNotNull(note))
            }
            if(!externalFinalProof()) return false
            if(beforeAdopt?.invoke()==false) return false
            if(!(externalFinalProof() && nativeOpenCurrent(request) &&
                    stamps.all {it.isCurrent()} && readyToAdopt(slots,fromHome,explicitlyDiscarded,request) &&
                    (reference==null || reference.current()))) return false
            nativeOpenRequest=null;opening=false
            if(fromHome) {detachSettledWorkspace();abandonSecondary();focusedPane=Pane.PRIMARY}
            if(kind==DocumentKind.CANVAS) {
                val doc=requireNotNull(canvas)
                try {openCanvasDocument(doc,uri,name)} finally {
                    if(infiniteOrNull?.document===doc && canvasOpen) {
                        canvasSourceIncomplete = !complete
                        adopted=true;adoptedModel=doc
                    }
                }
            } else {
                val doc=requireNotNull(note)
                try {replaceDocument(doc)} finally {
                    if(state.document===doc) {
                        savedAssets = decoded.savedAssets
                        incompleteNoteModel = java.lang.ref.WeakReference(doc.takeUnless { complete })
                        adopted=true;adoptedModel=doc
                    }
                }
                state.openFileBytes=byteSize;state.lastSaveBytes=byteSize
                state.lastOpenInflateMs=timing.inflateMs;state.lastOpenParseMs=timing.parseMs
                state.lastOpenAssetsMs=timing.assetsMs;state.lastOpenCompactMs=timing.compactMs
                maybeBindAutosave(uri);noteOpen=true
            }
            missingDocument=null;rememberOpened(uri,name)
            if(reference!=null) {
                val region=if(kind==DocumentKind.CANVAS) infinite.showReferenceRegion(requireNotNull(canvas),reference.reference.region) else {
                    val doc=requireNotNull(note)
                    referenceLocator.show(doc,reference.reference.target.page(doc),reference.reference.region)
                }
                val result=NativeReferenceResult.Opened(this,region)
                reference.result=result
                if(kind==DocumentKind.CANVAS) infinite.view.requestRender() else refreshView()
                reference.onOpened(result)
            }
            acknowledgeRecordingRead(decoded.evidence)
            onAdopted()
        } catch(error:java.util.concurrent.CancellationException) {
            failure=error
            kotlinx.coroutines.currentCoroutineContext().ensureActive() // user Cancel is quiet; coroutine cancellation propagates.
            return false
        } catch(error:Exception) {
            failure=error
            reference?.failed(referenceIssue(error))
            if(reference==null && (nativeOpenCurrent(request) || adopted)) message=when(error) {
                is XNoteFormatException -> appContext.getString(R.string.err_not_xnotes)
                is com.xnotes.storage.ReferenceContractViolation -> error.message
                else -> appContext.getString(R.string.err_open_note)
            }
            return false
        } finally {
            if(nativeOpenRequest===request || adopted) {
                state.lastOpenReadMs=readMs;state.lastOpenTotalMs=(System.nanoTime()-started)/1_000_000
            }
            if(nativeOpenRequest===request) {nativeOpenRequest=null;opening=false}
            if (!adopted) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { opened?.assets?.deleteRecursively() }
        }
        // Releasing a handoff lease runs on IO. A later UI action during that cleanup wins over
        // this old success acknowledgement, just as it wins over an older read or save callback.
        return adopted && noteOpen && visibleDocumentUri?.let(::documentKey)==documentKey(uri) &&
            if(kind==DocumentKind.CANVAS) canvasOpen && infiniteOrNull?.document===adoptedModel
            else !canvasOpen && state.document===adoptedModel
    }

    fun cancelOpenInProgress() {nativeOpenRequest?.cancelled?.set(true)}

    suspend fun awaitStableForSave(): Boolean {
        val owner = documentOwner
        if (owner !== this) return owner.awaitStableForSave()
        return if (canvasOpen) {
            val doc = infinite.document
            infinite.commitText()
            canvasWriteJob?.join()
            awaitCanvasCapture(doc) && canvasOpen && infiniteOrNull?.document === doc
        } else {
            val doc = state.document
            commitNoteTextForSave()
            noteWriteJob?.join()
            awaitNoteCapture(doc) && !canvasOpen && state.document === doc
        }
    }

    private data class CreatedNoteWrite(val error: Exception? = null, val recordingPublication: AudioRecovery.Published? = null)

    private fun recordingEvidence(file:java.io.File,ownerToken:Any,checkActive:()->Unit={}):com.xnotes.format.RecordingBodyEvidence? {
        if(!AudioRecovery.needsBodyEvidence(ownerToken)) return null
        return try {com.xnotes.format.RecordingBodyEvidence.inspect(file,checkActive)}
            catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
            catch(_:Exception) {null} // Unsupported historical audio retains its raw recovery material.
    }
    private fun acknowledgeRecordingRead(evidence:com.xnotes.format.RecordingBodyEvidence?) {
        if(evidence!=null) autosaveScope.launch(Dispatchers.IO) {
            runCatching {AudioRecovery.durableBodyRead(evidence)}
                .onFailure {android.util.Log.w("xnotes.audio","Recording recovery material retained",it)}
        }
    }
    private fun acknowledgeCreatedRecording(ownerToken:Any,oldId:String,newId:String,publication:AudioRecovery.Published?) {
        if(publication!=null) autosaveScope.launch(Dispatchers.IO) {
            runCatching {AudioRecovery.ackCreated(ownerToken,oldId,newId,publication)}
                .onFailure {android.util.Log.w("xnotes.audio","Recording recovery material retained",it)}
        }
    }
    private fun acknowledgeCreatedRecording(model:Document,oldId:String,publication:AudioRecovery.Published?) {
        acknowledgeCreatedRecording(model.snapshotOwnerToken,oldId,model.identity.documentId,publication)
    }

    private fun publishCreatedNote(uri:String,name:String,snapshot:Document,
        documentId:String,checkActive:()->Unit={}):CreatedNoteWrite =
        publishNewDocument(uri,name,documentId,DocumentKind.NOTE,snapshot.snapshotOwnerToken,checkActive) { out ->
            require(snapshot.identity.documentId == documentId)
            pinPdfForWrite(snapshot)
            codec.write(snapshot, out, embedPdf = false, isCancelled = {checkActive();false})
        }

    private fun publishCreatedCanvas(uri:String,name:String,snapshot:com.xnotes.core.infinite.InfiniteDocument,
        documentId:String,checkActive:()->Unit={}):CreatedNoteWrite =
        publishNewDocument(uri,name,documentId,DocumentKind.CANVAS,snapshot.snapshotOwnerToken,checkActive) { out ->
            require(snapshot.identity.documentId == documentId)
            canvasCodec.write(snapshot,out,isCancelled={checkActive();false})
        }

    private fun publishNewDocument(uri:String,name:String,documentId:String,kind:DocumentKind,owner:Any,
        checkActive:()->Unit,encode:(OutputStream)->Unit):CreatedNoteWrite {
        val candidate = java.io.File.createTempFile("new-", kind.suffix, saveTmpDir)
        return try {
            checkActive()
            candidate.outputStream().use(encode)
            val evidence = recordingEvidence(candidate,owner,checkActive)
            checkActive()
            notebookStorage.writeNewBundle(uri,candidate,documentId,kind.extension,name)
            CreatedNoteWrite(recordingPublication=evidence?.let { AudioRecovery.published(owner, it) })
        } catch(error:java.util.concurrent.CancellationException) {throw error}
        catch(error:Exception) {CreatedNoteWrite(error)}
        finally {candidate.delete()}
    }

    fun saveToThen(uri:String,onDone:(Boolean)->Unit)=saveToThen(uri,null,false,onDone)

    internal fun saveAsToThen(uri:String,name:String?,onDone:(Boolean)->Unit) {
        val owner=documentOwner
        if(owner!==this) {owner.saveAsToThen(uri,name,onDone);return}
        acceptPresentationIntent()
        fun save(beforeAdopt:(()->Boolean)?,done:(Boolean)->Unit) {
            if(canvasOpen) saveAsCanvasToThen(uri,name,beforeAdopt,done) else saveToThen(uri,name,true,done,beforeAdopt)
        }
        val identity = captureNativePresentationIdentity()
        save({ sessionOwner.isCurrent() && matchesNativePresentationIdentity(identity) }, onDone)
    }

    private fun saveAsCanvasToThen(uri:String,name:String?,beforeAdopt:(()->Boolean)?,onDone:(Boolean)->Unit) {
        val owner=documentOwner
        if(owner!==this) {owner.saveAsCanvasToThen(uri,name,beforeAdopt,onDone);return}
        val canvas=infiniteOrNull
        if(!noteOpen || !canvasOpen || canvas==null) {onDone(false);return}
        val doc=canvas.document
        if(doc.path?.let(::documentKey)==documentKey(uri)) {onDone(false);return}
        val identity=doc.identity;val path=doc.path;val source=canvasEditSource;val adoption=sessionAdoptionSequence
        val previous=canvasWriteJob
        canvasDebounceJob?.cancel()
        lateinit var job:kotlinx.coroutines.Job
        job=autosaveScope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY) {
            var ok=false
            try {
                previous?.join();awaitSessionEncoders()
                if(!awaitCanvasCapture(doc) || !sessionOwner.isCurrent() || sessionAdoptionSequence!=adoption ||
                    doc.identity!=identity || doc.path!=path || canvasEditSource!==source) return@launch
                val intent=java.util.UUID.randomUUID().toString()
                val revision=doc.bodyRevision
                val snapshot=doc.snapshotForWrite(fixedItems=true).also {
                    it.identity=it.identity.copy(documentId=intent);it.lastView=canvas.viewport.toWaypoint()
                }
                val displayName=name ?: doc.displayName ?: doc.title
                val written=withContext(Dispatchers.IO) {publishCreatedCanvas(uri,displayName,snapshot,intent)}
                if(written.error!=null) {
                    message=appContext.getString(R.string.err_save_note)
                    return@launch
                }
                // The published B remains valid even when this owner has acquired later edits C1.
                if(!awaitCanvasCapture(doc) || !sessionOwner.isCurrent() || sessionAdoptionSequence!=adoption ||
                    canvasWriteJob!==job || !canvasOpen || infiniteOrNull?.document!==doc ||
                    doc.identity!=identity || doc.path!=path || canvasEditSource!==source) return@launch
                if(beforeAdopt?.invoke()==false) return@launch
                val before=doc.bodyRevision;val late=before!=revision
                retireCanvasEditSource();doc.identity=snapshot.identity
                doc.path=uri;doc.displayName=displayName;doc.dirty=late
                unverifiedCanvasSessionOrigin=null;recoveredDiscard=null
                acknowledgeCreatedRecording(doc.snapshotOwnerToken,identity.documentId,doc.identity.documentId,written.recordingPublication)
                canvasAutosaveUri=uri.takeIf {documentStorageRoot(it)!=null}
                invalidateThumb(uri);rememberStamp(uri);contentTransactionChanged()
                ok=true
            } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
            catch(_:Exception) {if(infiniteOrNull?.document===doc) message=appContext.getString(R.string.err_save_note)}
            finally {contentTransactionChanged();if(coroutineContext[kotlinx.coroutines.Job]?.isActive!=false) onDone(ok)}
        }
        canvasWriteJob=job;job.start()
    }

    private fun saveToThen(uri:String,name:String?,forceCreation:Boolean,onDone:(Boolean)->Unit,beforeAdopt:(()->Boolean)?=null) {
        sharedOwner?.let {it.saveToThen(uri,name,forceCreation,onDone,beforeAdopt);return}
        if(requiresIndependentSave && (!forceCreation || state.document.path?.let(::documentKey)==documentKey(uri))) {
            message=appContext.getString(R.string.split_save_before_replace);onDone(false);return
        }
        commitNoteTextForSave()
        noteDebounceJob?.cancel()
        val doc=state.document
        val requestedIdentity=doc.identity
        val requestedPath=doc.path
        val requestedSource=noteEditSource
        val startNs=System.nanoTime()
        val pending=noteWriteJob
        noteWriteJob=autosaveScope.launch {
            var ok=false
            var rejected:String?=null
            try {
                pending?.join()
                if(!awaitNoteCapture(doc)) return@launch
                if(forceCreation && (doc.identity!=requestedIdentity || doc.path!=requestedPath || noteEditSource!==requestedSource)) {
                    rejected=appContext.getString(R.string.native_open_changed);return@launch
                }
                val originalIdentity=doc.identity
                val originalPath=doc.path
                val originalPdf=doc.pdfFile
                val source=noteEditSource
                val creating=forceCreation || originalPath==null || documentKey(originalPath)!=documentKey(uri)
                val intent=if(creating) java.util.UUID.randomUUID().toString() else null
                val copy=intent?.let {com.xnotes.core.model.PageReferenceCopy.prepare(doc,it)}
                val captureStart=System.nanoTime()
                val fixed=doc.fixedWriteSnapshot()
                val originalScope=doc.pageReferenceScope
                val snapshot=copy?.project(fixed) ?: fixed
                val revision=doc.bodyRevision
                val displayName=name ?: doc.displayName ?: doc.title
                state.lastSaveSnapshotMs=msSince(captureStart)
                savingNote=true
                val written=if(intent!=null) withContext(Dispatchers.IO) {publishCreatedNote(uri,displayName,snapshot,intent)}
                    else withContext(Dispatchers.IO) {
                        try {if (writeNoteSafely(uri,snapshot)) CreatedNoteWrite() else CreatedNoteWrite(java.io.IOException())}
                        catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
                        catch(error:Exception) {CreatedNoteWrite(error)}
                    }
                if(written.error!=null) {
                    android.util.Log.w("xnotes.save","Native destination publication did not complete",written.error)
                    rejected=if(isNativeSaveRejection(written.error)) written.error.message
                        else appContext.getString(R.string.err_save_note)
                    return@launch
                }
                // A late input may still be a preview with no revision yet. Let it settle without
                // a modal blocking its confirmation, then adopt only on the original live owner.
                savingNote=false
                commitNoteTextForSave()
                if(!awaitNoteCapture(doc)) return@launch
                if(doc.path!=originalPath || doc.identity!=originalIdentity || doc.pdfFile!==originalPdf || doc.pageReferenceScope!==originalScope ||
                    noteEditSource!==source) {
                    rejected=appContext.getString(R.string.native_open_changed);return@launch
                }
                if(beforeAdopt?.invoke()==false) return@launch
                val unchanged=doc.bodyRevision==revision
                if(copy!=null) {copy.adopt(doc);retireNoteEditSource()}
                doc.pdfFile=snapshot.pdfFile
                doc.identity=snapshot.identity
                doc.path=uri
                if(name!=null) doc.displayName=name
                if(copy!=null) {unverifiedSessionOrigin=null;recoveredDiscard=null}
                doc.dirty=!unchanged
                dirty=doc.dirty
                if(copy!=null) acknowledgeCreatedRecording(doc,originalIdentity.documentId,written.recordingPublication)
                maybeBindAutosave(uri)
                refreshContent()
                invalidateThumb(uri)
                ok=true
            } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
            catch(error:Throwable) {
                android.util.Log.w("xnotes.save","Native destination adoption did not complete",error)
                rejected=appContext.getString(R.string.err_save_note)
            }
            finally {
                if(state.document===doc && !canvasOpen) {
                    savingNote=false
                    if(!ok) message=rejected ?: appContext.getString(R.string.err_save_note)
                }
                state.lastSaveTotalMs=msSince(startNs)
                contentTransactionChanged()
                if(coroutineContext[kotlinx.coroutines.Job]?.isActive!=false) onDone(ok)
            }
        }
    }

    private fun documentKey(uri: String): String = runCatching {
        val u = android.net.Uri.parse(uri)
        "${u.authority}|${android.provider.DocumentsContract.getDocumentId(u)}"
    }.getOrDefault(uri)

    private fun queryDisplayName(uri: android.net.Uri): String? = if(uri.scheme=="file") uri.lastPathSegment else runCatching {
        appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else null
        }
    }.getOrNull()

    private fun renderDocThumbnailSquare(doc: Document, sidePx: Int, filter: com.xnotes.canvas.PdfPageFilter, rotation: Int = 0): android.graphics.Bitmap? {
        val page = doc.pages.firstOrNull() ?: return null
        val side = sidePx.coerceAtLeast(1)
        val cover = exportFootprint(doc, page)
        val turned = rotation == 90 || rotation == 270
        val shownW = if (turned) cover.h else cover.w
        val shownH = if (turned) cover.w else cover.h
        // An upright page shows its top across the whole tile.
        if (!turned && shownW <= shownH) return paintDocPage(doc, 0, side, side, side.toDouble() / cover.w, rotation, filter)
        // Otherwise the page as shown spans the tile's width: centred top to bottom when it's wider than tall.
        val whole = renderDocPage(doc, 0, (side * shownH / shownW).roundToInt().coerceAtLeast(1), filter, rotation) ?: return null
        val tile = com.xnotes.platform.AndroidRasterSurface.create(side, side)
        tile.fill(page.resolvedPageColor(doc, state.pageColorOverride) ?: state.palette.paper)
        android.graphics.Canvas(tile.bitmap).drawBitmap(whole, 0f, if (shownW > shownH) (side - whole.height) / 2f else 0f, null)
        whole.recycle()
        return tile.bitmap
    }

    private fun renderDocPage(doc: Document, index: Int, heightPx: Int, filter: com.xnotes.canvas.PdfPageFilter, rotation: Int = 0,
                              style:SnapshotPaint?=null,maxSidePx:Int?=null,strictPdf:Boolean=false,checkActive:()->Unit={}): android.graphics.Bitmap? {
        checkActive()
        val page = doc.pages.getOrNull(index) ?: return null
        val cover = exportFootprint(doc, page)
        val turned = rotation == 90 || rotation == 270
        val requested = heightPx.coerceAtLeast(1) / (if (turned) cover.w else cover.h)
        val scale = minOf(requested,maxSidePx?.let {it.coerceAtLeast(1)/maxOf(cover.w,cover.h)} ?: Double.POSITIVE_INFINITY)
        val limit=maxSidePx?.coerceAtLeast(1) ?: Int.MAX_VALUE
        val w = (cover.w * scale).roundToInt().coerceIn(1,limit)
        val h = (cover.h * scale).roundToInt().coerceIn(1,limit)
        return paintDocPage(doc,index,w,h,scale,rotation,filter,style,strictPdf,checkActive)
    }

    private fun paintDocPage(
        doc: Document, index: Int, w: Int, h: Int, scale: Double, rotation: Int, filter: com.xnotes.canvas.PdfPageFilter,
        style:SnapshotPaint?=null,strictPdf:Boolean=false,checkActive:()->Unit={},
    ): android.graphics.Bitmap? {
        checkActive()
        val page = doc.pages.getOrNull(index) ?: return null
        val cover = exportFootprint(doc, page)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        var result:android.graphics.Bitmap?=null
        var transferred=false
        try {
            val paper=page.resolvedPageColor(doc,if(style==null) state.pageColorOverride else null) ?: (style?.paper ?: state.palette.paper)
            surface.fill(paper)
            val r = surface.renderer()
            r.scale(scale, scale)
            r.translate(-cover.left, -cover.top)
            paintPaperStrips(r, page.paperStrips(doc, paper))
            checkActive()
            TemplateLibrary.paint(r,doc,page,cover,cover,maxOf(1.0,maxOf(w,h)/300.0)/scale)
            fun paintPdf() {
                val pi=page.pdfKey ?: return
                val file=doc.pdfFile ?: if(strictPdf) throw java.io.IOException(appContext.getString(R.string.layers_preview_failed)) else return
                checkActive()
                // Open first so a failing page-count wait still has a source to close.
                val src=com.xnotes.platform.PdfSource.open(file)
                try {
                    if(src.pageCount<=0) throw java.io.IOException(appContext.getString(R.string.layers_preview_failed))
                    val sw=page.sourceWidth;val sh=page.sourceHeight
                    val pdfScale=if(strictPdf) minOf(scale,maxOf(w,h).toDouble()/maxOf(sw,sh)) else scale
                    val pw=(sw*pdfScale).toInt().coerceAtLeast(1);val ph=(sh*pdfScale).toInt().coerceAtLeast(1)
                    checkActive()
                    val bg=com.xnotes.platform.PdfSource.withPriority(com.xnotes.platform.PdfPriority.THUMBNAIL) {
                        src.renderPage(pi,pw,ph,filter,page.markups)
                    } ?: throw java.io.IOException(appContext.getString(R.string.layers_preview_failed))
                    try {checkActive();com.xnotes.core.model.Rooms.drawBanded(r,bg,Rect(0.0,0.0,sw,sh),page.rooms,sw,sh)}
                    finally {bg.recycle()}
                } finally {src.close()}
            }
            if(strictPdf) paintPdf() else runCatching {paintPdf()}.exceptionOrNull()?.let {
                if(it is java.util.concurrent.CancellationException) throw it
            }
            checkActive()
            if(page.pdfPage==null) MarkupPainter.paint(r,page.markups,doc.dpi/72.0)
            val items=if(style==null) itemsSnapshot(page) else page.layers.ordered(page.items.toList())
            PageLayers.paint(items, {
                checkActive()
                if(!doc.flow.isEmpty) {
                    val frame=themedFlowLayout(doc.flow,style,checkActive)
                        .layout(doc.flow,doc.pages.map {PageBox(it.sourceWidth,it.sourceHeight)},doc.dpi,throughPage=index,firstPage=flowStart(doc))
                    checkActive();FlowPainter.paintPage(r,frame,index,Rect(0.0,0.0,page.width,page.height))
                }
            }) {checkActive();it.paint(r)}
            checkActive()
            val bmp=surface.bitmap
            result=if(rotation==0) bmp else android.graphics.Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,
                android.graphics.Matrix().apply {postRotate(rotation.toFloat())},true)
            checkActive();transferred=true
            return result
        } finally {
            if(!transferred && result!==surface.bitmap) result?.recycle()
            if(!transferred || result!==surface.bitmap) surface.recycle()
        }
    }

    private fun renderCanvasThumbnailSquare(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        sidePx: Int,
    ): android.graphics.Bitmap? = renderCanvasThumbnail(doc, sidePx, sidePx)

    private fun renderCanvasThumbnail(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        wPx: Int,
        hPx: Int,
        style:SnapshotPaint?=null,checkActive:()->Unit={},
    ): android.graphics.Bitmap? {
        checkActive()
        val w = wPx.coerceAtLeast(1)
        val h = hPx.coerceAtLeast(1)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        var transferred=false
        try {
            surface.fill(doc.background.paperColor ?: (style?.paper ?: state.palette.paper))
            val items=com.xnotes.map.ui.MapPaint.ordered(doc,textMeasurer)
            val bounds=items.map {checkActive();it.paintBounds()}.reduceOrNull {a,rect->a.union(rect)}
            if(bounds!=null && bounds.w>0.0 && bounds.h>0.0) {
                val r=surface.renderer();val margin=minOf(w,h)*0.06
                val scale=minOf((w-2*margin)/bounds.w,(h-2*margin)/bounds.h).coerceAtMost(1.0)
                r.translate(margin+(w-2*margin-bounds.w*scale)/2.0,margin+(h-2*margin-bounds.h*scale)/2.0)
                r.scale(scale,scale);r.translate(-bounds.left,-bounds.top)
                for(item in items) {checkActive();item.paint(r)}
            }
            checkActive();transferred=true;return surface.bitmap
        } finally {if(!transferred) surface.recycle()}
    }

    suspend fun canvasTileThumbnail(uri: String): ImageBitmap? {
        val generation = thumbnailGeneration
        synchronized(noteThumbs) { noteThumbs.get(uri)?.let { return it } }
        return withContext(thumbDispatcher) {
            delay(150)
            if (!isActive || !isCurrentThumbnail(generation)) return@withContext null
            synchronized(noteThumbs) { noteThumbs.get(uri)?.let { return@withContext it } }
            val bmp = thumbCache.load(uri, generation) ?: run {
                val doc = runCatching {
                    appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                        canvasCodec.read(it, imageDir)
                    }
                }.getOrNull() ?: return@withContext null
                doc.created?.let { createdStore.put(documentKey(uri), it) }
                try {
                    renderCanvasThumbnailSquare(doc, tilePx)?.also { thumbCache.store(uri, it, generation) }
                        ?: return@withContext null
                } finally {
                    deleteCanvasImageTemps(doc)
                }
            }
            publishThumbnail(uri, bmp, generation)
        }
    }

    private fun isCurrentThumbnail(generation: Long): Boolean =
        generation == thumbnailGeneration && thumbCache.isCurrent(generation)

    private fun publishThumbnail(key: String, bitmap: android.graphics.Bitmap, generation: Long): ImageBitmap? =
        synchronized(noteThumbs) {
            if (!isCurrentThumbnail(generation)) {
                bitmap.recycle()
                null
            } else {
                bitmap.asImageBitmap().also { noteThumbs.put(key, it) }
            }
        }

    suspend fun tileThumbnail(uri: String, name: String): ImageBitmap? =
        if (DocumentKind.ofName(name) in listOf(DocumentKind.MIND_MAP,DocumentKind.SPLIT)) {
            null
        } else if (com.xnotes.core.util.DocumentKind.ofName(name) == com.xnotes.core.util.DocumentKind.CANVAS) {
            canvasTileThumbnail(uri)
        } else {
            noteTileThumbnail(uri)
        }

    private val tilePx = 600

    private val pageThumbPx = 600

    fun cachedNoteTile(uri: String): ImageBitmap? = synchronized(noteThumbs) { noteThumbs.get(uri) }

    suspend fun noteTileThumbnail(uri: String): ImageBitmap? {
        val generation = thumbnailGeneration
        synchronized(noteThumbs) { noteThumbs.get(uri)?.let { return it } }
        return withContext(thumbDispatcher) {
            delay(150) // let a quick scroll-past cancel this before any heavy work begins
            if (!isActive || !isCurrentThumbnail(generation)) return@withContext null
            synchronized(noteThumbs) { noteThumbs.get(uri)?.let { return@withContext it } }
            val bmp = thumbCache.load(uri, generation) ?: run {
                val doc = runCatching {
                    appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { codec.read(it, pdfDir, imageDir) }
                }.getOrNull() ?: return@withContext null
                doc.created?.let { createdStore.put(documentKey(uri), it) }
                try {
                    val vs = viewSettingsFor(uri)
                    renderDocThumbnailSquare(doc, tilePx, pdfPageFilterFor(vs), vs.rotation)?.also { thumbCache.store(uri, it, generation) } ?: return@withContext null
                } finally {
                    doc.pdfFile?.takeUnless { com.xnotes.storage.PdfResources.get(appContext).isOwned(it) }?.delete() // transient doc loaded just for a thumbnail; drop its extracts
                    deleteImageTemps(doc)
                }
            }
            publishThumbnail(uri, bmp, generation)
        }
    }

    private fun pageThumbKey(uri: String): String = "$uri#page"

    fun cachedPageThumb(uri: String): ImageBitmap? = synchronized(noteThumbs) { noteThumbs.get(pageThumbKey(uri)) }

    suspend fun pageThumbnail(uri: String, name: String): ImageBitmap? {
        if (DocumentKind.ofName(name) in listOf(DocumentKind.MIND_MAP,DocumentKind.SPLIT))
            return null
        val generation = thumbnailGeneration
        val key = pageThumbKey(uri)
        synchronized(noteThumbs) { noteThumbs.get(key)?.let { return it } }
        return withContext(thumbDispatcher) {
            delay(150)
            if (!isActive || !isCurrentThumbnail(generation)) return@withContext null
            synchronized(noteThumbs) { noteThumbs.get(key)?.let { return@withContext it } }
            val bmp = thumbCache.load(key, generation) ?: run {
                val u = android.net.Uri.parse(uri)
                val rendered = if (DocumentKind.ofName(name) == DocumentKind.CANVAS) {
                    val doc = runCatching { appContext.contentResolver.openInputStream(u)?.use { canvasCodec.read(it, imageDir) } }.getOrNull()
                        ?: return@withContext null
                    try {
                        renderCanvasThumbnail(doc, (pageThumbPx * 1.414).roundToInt(), pageThumbPx)
                    } finally {
                        deleteCanvasImageTemps(doc)
                    }
                } else {
                    val doc = runCatching { appContext.contentResolver.openInputStream(u)?.use { codec.read(it, pdfDir, imageDir) } }.getOrNull()
                        ?: return@withContext null
                    try {
                        val vs = viewSettingsFor(uri)
                        renderDocPage(doc, 0, pageThumbPx, pdfPageFilterFor(vs), vs.rotation)
                    } finally {
                        doc.pdfFile?.takeUnless { com.xnotes.storage.PdfResources.get(appContext).isOwned(it) }?.delete()
                        deleteImageTemps(doc)
                    }
                } ?: return@withContext null
                rendered.also { thumbCache.store(key, it, generation) }
            }
            publishThumbnail(key, bmp, generation)
        }
    }

    suspend fun pageStrip(uri: String, name: String, max: Int, heightPx: Int): List<ImageBitmap> {
        val generation = thumbnailGeneration
        if (DocumentKind.ofName(name) in listOf(DocumentKind.CANVAS, DocumentKind.MIND_MAP, DocumentKind.SPLIT)) return emptyList()
        return withContext(thumbDispatcher) {
            val doc = runCatching {
                appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { codec.read(it, pdfDir, imageDir) }
            }.getOrNull() ?: return@withContext emptyList()
            try {
                val vs = viewSettingsFor(uri)
                val filter = pdfPageFilterFor(vs)
                (0 until minOf(max, doc.pages.size)).mapNotNull { i ->
                    if (!isActive || !isCurrentThumbnail(generation)) return@withContext emptyList()
                    runCatching { renderDocPage(doc, i, heightPx, filter, vs.rotation) }.getOrNull()?.asImageBitmap()
                }.takeIf { isActive && isCurrentThumbnail(generation) } ?: emptyList()
            } finally {
                doc.pdfFile?.takeUnless { com.xnotes.storage.PdfResources.get(appContext).isOwned(it) }?.delete()
                deleteImageTemps(doc)
            }
        }
    }

    private fun deleteImageTemps(doc: Document) {
        for (page in doc.pages) for (item in page.items) {
            if (item is ImageItem) runCatching { item.image.file.delete() }
            if (item is com.xnotes.core.model.AudioItem) runCatching { item.audio.file.delete() }
        }
        for (file in doc.templatePackages.values) runCatching { file.delete() }
    }

    private fun deleteCanvasImageTemps(doc: com.xnotes.core.infinite.InfiniteDocument) {
        for (item in doc.items) {
            if (item is ImageItem) runCatching { item.image.file.delete() }
            if (item is com.xnotes.core.model.AudioItem) runCatching { item.audio.file.delete() }
        }
    }

    private fun invalidateThumb(uri: String) {
        synchronized(noteThumbs) { noteThumbs.remove(uri); noteThumbs.remove(pageThumbKey(uri)) }
        thumbCache.remove(uri)
        thumbCache.remove(pageThumbKey(uri))
    }

    private suspend fun regenerateClosedNoteThumb(uri: String) {
        val generation = thumbnailGeneration
        val doc = state.document
        // The closing note's own filter + rotation, captured before any swap.
        val filter = pdfPageFilter()
        val rotation = viewSettings.rotation
        withContext(thumbDispatcher) {
            if (state.document !== doc) return@withContext // a new note was opened; don't cache stale pixels
            val bmp = runCatching { renderDocThumbnailSquare(doc, tilePx, filter, rotation) }.getOrNull() ?: return@withContext
            thumbCache.store(uri, bmp, generation)
            // The whole-page tile is drawn again the next time it's shown.
            synchronized(noteThumbs) { noteThumbs.remove(pageThumbKey(uri)) }
            thumbCache.remove(pageThumbKey(uri))
            publishThumbnail(uri, bmp, generation)
        }
    }

    val startOnHome: Boolean get() = settings.startOnHome

    fun setStartOnHome(home: Boolean) {
        if (settings.startOnHome != home) {
            settings = settings.copy(startOnHome = home)
            settingsRepo.save(settings)
        }
    }

    fun updateBrowseRoot(treeUri: String) {
        val next = settings.copy(browseRoot = treeUri)
        if (!settingsRepo.saveChecked(next)) {
            say(appContext.getString(R.string.workspace_save_failed))
            return
        }
        colorNames = emptyMap()
        browseRoot = treeUri
        settings = next
        browseCache.clear()
        rootNameCache.clear()
        reloadTemplateLibrary()
    }

    fun workspaceRoots(): List<String> = buildList {
        add(com.xnotes.platform.AppStorageDocumentsProvider.treeUri(appContext).toString())
        browseRoot?.let { add(it) }
        appContext.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission && android.provider.DocumentsContract.isTreeUri(it.uri) }
            .forEach { add(it.uri.toString()) }
    }.distinct()

    suspend fun switchWorkspace(treeUri: String) {
        val readable = withContext(Dispatchers.IO) {
            runCatching { browseRootName(treeUri) != null }.getOrDefault(false)
        }
        if (readable) updateBrowseRoot(treeUri)
        else say(appContext.getString(R.string.workspace_unavailable))
    }

    fun useInternalStorage() {
        updateBrowseRoot(com.xnotes.platform.AppStorageDocumentsProvider.treeUri(appContext).toString())
    }

    val sidebarPins: List<com.xnotes.settings.PinnedFolder>
        get() = browseRoot?.let { root -> pinnedFolders.filter { isUnderTree(it.uri, root) } }.orEmpty()

    fun isPinned(uri: String): Boolean {
        val key = documentKey(uri)
        return pinnedFolders.any { documentKey(it.uri) == key }
    }

    fun pinFolder(uri: String, name: String) {
        if (!isPinned(uri)) savePins(pinnedFolders + com.xnotes.settings.PinnedFolder(uri, name))
    }

    fun unpinFolder(uri: String) {
        val key = documentKey(uri)
        savePins(pinnedFolders.filterNot { documentKey(it.uri) == key })
    }

    private fun savePins(pins: List<com.xnotes.settings.PinnedFolder>) {
        if (pins == pinnedFolders) return
        pinnedFolders = pins
        settings = settings.copy(pinnedFolders = pins)
        settingsRepo.save(settings)
    }

    fun folderChain(treeUri: String, folderUri: String): List<Pair<String, String>>? {
        val tree = android.net.Uri.parse(treeUri)
        val rootId = browseRootDocId(treeUri)
        val path = runCatching {
            android.provider.DocumentsContract.findDocumentPath(appContext.contentResolver, android.net.Uri.parse(folderUri))?.path
        }.getOrNull()
        // A provider that can't walk the path still lets us jump straight in, one level under the root.
        val ids = path?.indexOf(rootId)?.takeIf { it >= 0 }?.let { path.drop(it + 1) } ?: listOf(browseDocId(folderUri))
        return ids.map { id ->
            val name = queryDisplayName(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)) ?: return null
            id to name
        }
    }

    var backstageRail by mutableStateOf(settings.backstageRail)
        private set

    fun showRail(rail: Boolean) {
        // Settings are shared by both panes but this state is per editor: compare with what this home
        // shows, or a fold made in the other pane's home turns this button into a no-op.
        if (backstageRail == rail && settings.backstageRail == rail) return
        for (editor in listOfNotNull(this, sibling)) editor.backstageRail = rail
        settings = settings.copy(backstageRail = rail)
        // Written after the fold settles: serializing every setting on the tap stalled the fold's first frame.
        saveSettingsSoon()
    }

    private var settingsSaveJob: kotlinx.coroutines.Job? = null

    private fun saveSettingsSoon() {
        settingsSaveJob?.cancel()
        settingsSaveJob = autosaveScope.launch { delay(SETTINGS_SAVE_DELAY_MS); settingsRepo.save(settings) }
    }

    val recentDocs: List<com.xnotes.settings.RecentDoc>
        get() = sharedRecents.value ?: settings.recentDocs.also { sharedRecents.value = it }

    private fun setRecents(list: List<com.xnotes.settings.RecentDoc>) {
        if (list == recentDocs) return
        sharedRecents.value = list
        settings = settings.copy(recentDocs = list)
        saveSettingsSoon()
    }

    private fun rememberOpened(uri: String, name: String?) {
        val key = documentKey(uri)
        val entry = com.xnotes.settings.RecentDoc(uri, name ?: uri.substringAfterLast('/'), System.currentTimeMillis(), visibleDocumentId)
        setRecents((listOf(entry) + recentDocs.filterNot { it.documentId == visibleDocumentId || documentKey(it.uri) == key }).take(RECENT_MAX))
    }

    fun clearRecents() = setRecents(emptyList())

    private fun dropRecentsWithin(docUri: String) {
        val key = documentKey(docUri)
        autosaveScope.launch { setRecents(recentDocs.filterNot { com.xnotes.core.util.DocKeys.within(documentKey(it.uri), key) }) }
    }

    fun recentEntries(treeUri: String): List<RecentEntry> {
        val tree = android.net.Uri.parse(treeUri)
        val colors = HashMap<String, Map<String, Rgba>>()
        val folders = HashMap<String, String?>()
        val out = recentDocs.map { r -> if(r.documentId.isBlank()) r else r.copy(uri = runCatching { notebookStorage.registry.resolve(r.documentId) }.getOrNull() ?: r.uri) }.filter { isUnderTree(it.uri, treeUri) }.mapNotNull { r ->
            val docId = runCatching { android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(r.uri)) }.getOrNull() ?: return@mapNotNull null
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            val stamp = stampOf(uri.toString()) ?: return@mapNotNull null
            val name = queryDisplayName(uri) ?: r.name
            when (DocumentKind.ofName(name)) {
                DocumentKind.MIND_MAP -> return@mapNotNull null
                DocumentKind.SPLIT -> if ((readSplitArrangement(uri.toString()) as? SplitArrangementRead.Ready)?.request !is SplitOpenRequest.Native) return@mapNotNull null
                else -> if (r.documentId.isNotBlank() && runCatching { notebookStorage.identity(r.uri)?.documentId != r.documentId }.getOrDefault(true)) return@mapNotNull null
            }
            val parent = parentDocIdOf(uri.toString())
            val color = parent?.let { p ->
                colors.getOrPut(p) { findChildDocId(tree, p, SIDECAR_DIR, dir = true)?.let { readSidecarColors(tree, it) }.orEmpty() }[name]
            }
            val where = parent?.let { p -> folders.getOrPut(p) { queryDisplayName(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, p)) } }
            val entry = BrowseEntry(
                name, uri.toString(), false, stamp.size.coerceAtLeast(0), stamp.modified.coerceAtLeast(0),
                createdStore.get(documentKey(uri.toString())) ?: 0, parent.orEmpty(), color,
            )
            RecentEntry(entry, r.opened, where)
        }
        // Keep missing recent references so reauthorization or rediscovery can restore them.
        return out.distinctBy { it.entry.documentUri }
    }

    val lastFolder: String? get() = settings.lastFolder

    fun setLastFolder(uri: String?) {
        if (settings.lastFolder == uri) return
        settings = settings.copy(lastFolder = uri)
        saveSettingsSoon()
    }

    fun folderKey(treeUri: String, docId: String): String = "${android.net.Uri.parse(treeUri).authority}|$docId"

    fun viewFor(key: String?): ExplorerView =
        if (settings.prefs.perFolderViews && key != null) folderViews[key] ?: explorerView else explorerView

    fun setView(key: String?, view: ExplorerView?) {
        if (settings.prefs.perFolderViews && key != null) {
            folderViews = if (view == null) folderViews - key else folderViews + (key to view)
            settings = settings.copy(folderViews = folderViews)
        } else {
            explorerView = view ?: ExplorerView()
            settings = settings.copy(explorerView = explorerView)
        }
        saveSettingsSoon()
    }

    fun setDefaultLayout(layout: com.xnotes.explorer.ExplorerLayout) {
        explorerView = explorerView.copy(layout = layout)
        settings = settings.copy(explorerView = explorerView)
        saveSettingsSoon()
    }

    fun clearBrowseRoot() {
        browseRoot?.let { old ->
            runCatching {
                appContext.contentResolver.releasePersistableUriPermission(
                    android.net.Uri.parse(old),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        browseRoot?.let { old -> savePins(pinnedFolders.filterNot { isUnderTree(it.uri, old) }) }
        colorNames = emptyMap()
        browseRoot = null
        settings = settings.copy(browseRoot = null)
        settingsRepo.save(settings)
        browseCache.clear()
        rootNameCache.clear()
        viewStates.clear() // forget every remembered per-note view for the released folder
        createdStore.clear() // and every tracked creation time — the keys only meant anything for that folder
        docMeta.clear()
        synchronized(noteThumbs) { noteThumbs.evictAll() }
        thumbCache.prune(emptySet()) // every cached tile belonged to the released folder
    }

    fun browseRootName(treeUri: String): String? {
        val tree = android.net.Uri.parse(treeUri)
        val root = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            tree, android.provider.DocumentsContract.getTreeDocumentId(tree),
        )
        return queryDisplayName(root)?.also { rootNameCache[treeUri] = it }
    }

    fun cachedRootName(treeUri: String): String? = rootNameCache[treeUri]

    fun createFolder(treeUri: String, parentDocId: String, name: String): Boolean = runCatching {
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), parentDocId)
        android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, name,
        ) != null
    }.getOrDefault(false)

    fun newNoteStem(takenLower: Set<String>): String {
        val template = settings.prefs.newNoteNameTemplate
        val c = java.util.Calendar.getInstance()
        val stem = NameTemplate.expand(
            template,
            c.get(java.util.Calendar.YEAR),
            c.get(java.util.Calendar.MONTH) + 1,
            c.get(java.util.Calendar.DAY_OF_MONTH),
            c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE),
            c.get(java.util.Calendar.SECOND),
        )
        if (!NameTemplate.hasSequence(template)) return stem
        var n = 1
        while (DocumentKind.entries.any { "${NameTemplate.withSequence(stem, n).lowercase()}${it.suffix}" in takenLower }) n++
        return NameTemplate.withSequence(stem, n)
    }

    private fun uniqueDocumentName(
        treeUri: String,
        parentDocId: String,
        raw: String,
        kind: com.xnotes.core.util.DocumentKind,
    ): String {
        val ext = kind.suffix
        val taken = browseChildren(treeUri, parentDocId).map { it.name.lowercase() }.toSet()
        val base = com.xnotes.core.util.DocumentKind.stripSuffix(raw.trim()).trim()
        if (base.isEmpty()) {
            val stem = newNoteStem(taken)
            if ("${stem.lowercase()}$ext" !in taken) return "$stem$ext"
            var n = 1
            while ("${stem.lowercase()}_$n$ext" in taken) n++
            return "${stem}_$n$ext"
        }
        if ("${base.lowercase()}$ext" !in taken) return "$base$ext"
        var n = 1
        while ("${base.lowercase()}_$n$ext" in taken) n++
        return "${base}_$n$ext"
    }

    private fun createDocumentTarget(treeUri:String,parentDocId:String,name:String):android.net.Uri? {
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), parentDocId)
        return try {
            android.provider.DocumentsContract.createDocument(appContext.contentResolver, parent, "application/octet-stream", name)
        } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
        catch(_:Exception) {null}
    }

    private fun createdFileResult(uri:android.net.Uri,written:CreatedNoteWrite):String? {
        if(written.error==null) return uri.toString()
        android.util.Log.w("xnotes.save","New document publication did not complete",written.error)
        return null
    }

    private fun createNoteFile(treeUri:String,parentDocId:String,name:String,document:Document,
                               intent:String?=null,checkActive:()->Unit={},
                               recordingObserved:((AudioRecovery.Published?)->Unit)?=null):String? {
        return try {
            checkActive()
            val creation=intent ?: java.util.UUID.randomUUID().toString()
            val uri=createDocumentTarget(treeUri,parentDocId,name) ?: return null
            val snapshot=if(document.isWriteSnapshot) {
                require(intent!=null && document.identity.documentId==creation)
                document
            } else com.xnotes.core.model.PageReferenceCopy.prepare(document,creation).project(document.fixedWriteSnapshot())
            val written=publishCreatedNote(uri.toString(),name,snapshot,creation,checkActive)
            if(written.error==null) recordingObserved?.invoke(written.recordingPublication)
            createdFileResult(uri,written)
        } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
        catch(error:Exception) {android.util.Log.w("xnotes.save","Could not prepare a new note",error);null}
    }

    private fun createCanvasFile(treeUri:String,parentDocId:String,name:String,snapshot:com.xnotes.core.infinite.InfiniteDocument,
                                 intent:String,
                                 recordingObserved:((AudioRecovery.Published?)->Unit)?=null):String? {
        val uri=createDocumentTarget(treeUri,parentDocId,name) ?: return null
        val written=publishCreatedCanvas(uri.toString(),name,snapshot,intent)
        if(written.error==null) recordingObserved?.invoke(written.recordingPublication)
        return createdFileResult(uri,written)
    }

    fun createBlankCanvasFile(treeUri: String, parentDocId: String, rawName: String): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.CANVAS)
        val intent=java.util.UUID.randomUUID().toString()
        val document = com.xnotes.core.infinite.InfiniteDocument(created = System.currentTimeMillis())
        settings.newCanvasBackground?.let { document.background = it }
        val snapshot = document.snapshotForWrite(fixedItems = true)
        snapshot.identity=snapshot.identity.copy(documentId=intent)
        return createCanvasFile(treeUri,parentDocId,name,snapshot,intent)
    }

    fun createBlankNoteFile(treeUri: String, parentDocId: String, rawName: String): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val blank = blankDocument().also { stampNewNoteDefaults(it) }
        return createNoteFile(treeUri,parentDocId,name,blank)
    }

    class NewNoteSetup(val widthMm: Double, val heightMm: Double, val style: PageStyle, val cover: PageStyle?)

    fun createNoteFile(treeUri: String, parentDocId: String, rawName: String, setup: NewNoteSetup): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val doc = LiteNoteSetup(setup.widthMm, setup.heightMm, setup.style, setup.cover).newDocument { note, key ->
            TemplateLibrary.embed(note, key, imageDir)
        }
        (settings.newNoteFlow ?: factoryFlow).applyTo(doc.flow)
        return createNoteFile(treeUri,parentDocId,name,doc)
    }

    fun createPdfNoteFile(treeUri: String, parentDocId: String, rawName: String, pdfFile: java.io.File): String? {
        val source = com.xnotes.platform.PdfSource.open(pdfFile)
        try {
            lastImportError = source.openError
            if (source.pageCount == 0) {
                return null
            }
            val doc = com.xnotes.platform.PdfImporter.import(source, state.document.dpi) // doc.pdfFile = pdfFile
            stampNewNoteDefaults(doc)
            doc.created = System.currentTimeMillis()
            val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
            return createNoteFile(treeUri,parentDocId,name,doc,checkActive={if(importCancelled.get()) throw DocumentCodec.WriteCancelled()})
        } finally {source.close()}
    }

    fun importZoteroPdf(treeUri: String, folders: List<String>, rawName: String, download: (java.io.OutputStream) -> Unit): Pair<String, String>? {
        val staged = java.io.File.createTempFile("zotero", ".tmp", pdfDir)
        try {
            java.io.FileOutputStream(staged).use(download)
            val tree = android.net.Uri.parse(treeUri)
            fun folderIn(parent: String, name: String): String? {
                childRows(tree, parent).firstOrNull { (_, n, dir) -> dir && n == name }?.let { return it.first }
                childRows(tree, parent).firstOrNull { (_, n, dir) -> dir && n.equals(name, ignoreCase = true) }?.let { return it.first }
                return runCatching {
                    android.provider.DocumentsContract.createDocument(
                        appContext.contentResolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, parent),
                        android.provider.DocumentsContract.Document.MIME_TYPE_DIR, name,
                    )?.let(android.provider.DocumentsContract::getDocumentId)
                }.getOrNull()
            }
            var folder = folderIn(browseRootDocId(treeUri), ZOTERO_FOLDER) ?: return null
            for (name in folders) folder = folderIn(folder, name) ?: break
            importCancelled.set(false)
            val uri = createPdfNoteFile(treeUri, folder, rawName, staged) ?: return null
            val id = notebookStorage.registry.idAt(uri) ?: return null
            return uri to id
        } finally {
            staged.delete()
        }
    }

    fun zoteroNoteLocation(treeUri: String, documentId: String): String? {
        val uri = runCatching { notebookStorage.registry.resolve(documentId) }.getOrNull() ?: return null
        if (!isUnderTree(uri, treeUri)) return null
        val relative = runCatching { android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(uri)) }.getOrNull() ?: return null
        if (relative.split('/', ':').any { it == SIDECAR_DIR }) return null
        return uri.takeIf { queryDisplayName(android.net.Uri.parse(it)) != null }
    }

    fun createMarkdownNoteFile(treeUri: String, parentDocId: String, rawName: String, markdown: String): String? {
        val doc = blankDocument().also { stampNewNoteDefaults(it) }
        doc.flow.paragraphs.addAll(
            com.xnotes.core.text.MarkdownParser.parse(markdown, newTableDefaults.style, toolbarInk()),
        )
        val layout = themedFlowLayout(doc.flow)
        fun frame() = layout.layout(doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight) }, doc.dpi, firstPage = flowStart(doc))
        frame().pages.firstOrNull()?.contentRect?.w?.let { width ->
            for (b in CellIndex(doc.flow.paragraphs).tables) b.table.widths = layout.fitColumns(doc.flow, b.table, width)
        }
        var extra = frame().extraPagesNeeded
        var passes = 0
        while (extra > 0 && passes++ < MARKDOWN_PAGE_PASSES) {
            repeat(extra) {
                val (w, h) = doc.blankPageSize(doc.pages.lastOrNull())
                doc.pages.add(Page(w, h))
            }
            extra = frame().extraPagesNeeded
        }
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        return createNoteFile(treeUri,parentDocId,name,doc,checkActive={if(importCancelled.get()) throw DocumentCodec.WriteCancelled()})
    }

    private fun readMarkdown(uri: String): String? = runCatching {
        appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_MARKDOWN_BYTES) return@use null
            }
            String(out.toByteArray(), Charsets.UTF_8).removePrefix("\uFEFF")
        }
    }.getOrNull()

    var lastImportError: com.xnotes.platform.PdfOpenError? = null
        private set

    private fun stageImport(input: InputStream): java.io.File? {
        val f = runCatching { java.io.File.createTempFile("import", ".tmp", pdfDir) }.getOrNull() ?: return null
        return runCatching {
            java.io.FileOutputStream(f).use { copyStream(input, it) { importCancelled.get() } } // closes input
            f
        }.getOrElse { f.delete(); null } // failed or cancelled mid-copy: drop the partial temp
    }

    private fun copyStream(input: InputStream, out: OutputStream, isCancelled: () -> Boolean) {
        val buf = ByteArray(64 * 1024)
        input.use {
            while (true) {
                if (isCancelled()) throw DocumentCodec.WriteCancelled()
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        }
    }

    fun requestImport(item: PendingImport) {
        pendingImport = item
    }

    fun cancelImport() { pendingImport = null }

    fun commitImport(treeUri: String, parentDocId: String, rawName: String): String? {
        val pending = pendingImport ?: return null
        importCancelled.set(false)
        val uri = if (pending.format == ImportFormat.MARKDOWN) {
            lastImportError = null
            readMarkdown(pending.uri)?.let { createMarkdownNoteFile(treeUri, parentDocId, rawName, it) }
        } else {
            importPagedFile(pending, treeUri, parentDocId, rawName)
        }
        if (uri != null || importCancelled.get()) {
            pendingImport = null
        }
        return uri
    }

    var failedImports = 0
        private set
    var docxConversionFailed = false
        private set

    private fun importPagedFile(item: PendingImport, tree: String, parent: String, name: String): String? {
        lastImportError = null
        docxConversionFailed = false
        val source = runCatching {
            appContext.contentResolver.openInputStream(android.net.Uri.parse(item.uri))?.use { stageImport(it) }
        }.getOrNull() ?: return null
        try {
            if (item.format != ImportFormat.DOCX) return createPdfNoteFile(tree, parent, name, source)
            val pdf = runCatching { java.io.File.createTempFile("docx", ".tmp", pdfDir) }.getOrNull() ?: return null
            try {
                val converted = runCatching {
                    com.xnotes.platform.renderDocx(appContext, source, pdf, importCancelled::get)
                }.getOrDefault(false)
                if (importCancelled.get()) return null
                if (!converted) {
                    docxConversionFailed = true
                    return null
                }
                return createPdfNoteFile(tree, parent, name, pdf)
            } finally {
                pdf.delete()
            }
        } finally {
            source.delete()
        }
    }

    suspend fun commitImportAsync(treeUri: String, parentDocId: String, rawName: String): String? {
        importing = true
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                commitImport(treeUri, parentDocId, rawName)
            }
        } finally {
            importing = false
        }
    }

    fun requestImports(items: List<PendingImport>) {
        pendingImports = items
    }

    suspend fun commitImportsAsync(treeUri: String, parentDocId: String): Int {
        val items = pendingImports
        if (items.isEmpty()) return 0
        importCancelled.set(false)
        importing = true
        failedImports = 0
        importProgress = ImportProgress(0, items.size)
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var done = 0
                for (item in items) {
                    if (importCancelled.get()) break
                    if (importPagedFile(item, treeUri, parentDocId, item.defaultName) != null) done++
                    else if (!importCancelled.get()) failedImports++
                    importProgress = ImportProgress(done + failedImports, items.size)
                }
                done
            }
        } finally {
            pendingImports = emptyList()
            importProgress = null
            importing = false
        }
    }

    fun cancelImportInProgress() { importCancelled.set(true) }

    fun renameDocument(docUri: String, newName: String): Boolean {
        val result = runCatching {
            android.provider.DocumentsContract.renameDocument(appContext.contentResolver, android.net.Uri.parse(docUri), newName)
        }
        if (result.isFailure) return false
        val resultUri = result.getOrNull()?.toString() ?: docUri
        if (state.document.path == docUri) {
            state.document.path = resultUri
            state.document.displayName = newName
            if (autosaveUri == docUri) autosaveUri = resultUri
            title = state.document.title
        }
        onDocumentMoved(docUri, resultUri, newName)
        return true
    }

    private fun onDocumentMoved(oldUri: String, newUri: String, newName: String? = null) {
        notebookStorage.registry.moved(oldUri, newUri)
        val from = documentKey(oldUri)
        val to = documentKey(newUri)
        tabsOrNull?.moved(oldUri, newUri, newName)
        if (oldUri != newUri) repin(oldUri, newUri)
        if (oldUri != newUri) {
            createdStore.rekeyTree(from, to)
            viewStates.rekeyTree(from, to)
            docMeta.rekeyTree(from, to)
            knownStamps.remove(oldUri)?.let { knownStamps[newUri] = it }
            invalidateThumb(oldUri)
        }
        val tree = browseRoot?.let { android.net.Uri.parse(it) } ?: return
        fun follow(uri: String): String? {
            val key = com.xnotes.core.util.DocKeys.moved(documentKey(uri), from, to) ?: return null
            return android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, key.substringAfter('|')).toString()
        }
        for (known in notebookStorage.registry.knownLocations()) follow(known)?.let { moved -> if (known != moved) notebookStorage.registry.moved(known,moved) }
        autosaveScope.launch {
            setRecents(recentDocs.map { r -> follow(r.uri)?.let { r.copy(uri = it) } ?: r })
            val movedViews = folderViews.mapKeys { (k, _) -> com.xnotes.core.util.DocKeys.moved(k, from, to) ?: k }
            if (movedViews != folderViews) {
                folderViews = movedViews
                settings = settings.copy(folderViews = movedViews)
                saveSettingsSoon()
            }
            settings.lastFolder?.let { last -> follow(last)?.let { setLastFolder(it) } }
            savePins(pinnedFolders.map { pin ->
                val key = com.xnotes.core.util.DocKeys.moved(documentKey(pin.uri), from, to) ?: return@map pin
                val uri = if (key == documentKey(pin.uri)) pin.uri
                else android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, key.substringAfter('|')).toString()
                com.xnotes.settings.PinnedFolder(uri, if (key == to && newName != null) newName else pin.name)
            })
        }
    }

    private fun settleCreated(uri: String, own: Long?): Long? {
        val key = documentKey(uri)
        val created = own ?: com.xnotes.core.util.DocKeys.inferCreated(createdStore.get(key), stampOf(uri)?.modified)
        created?.let { createdStore.put(key, it) }
        return created
    }

    fun renameCurrentDocument(rawName: String): Boolean {
        sharedOwner?.let { return it.renameCurrentDocument(rawName) }
        val name = rawName.trim()
        if (name.isEmpty()) return false
        val fileName = if (name.endsWith(".xnote", ignoreCase = true)) name else "$name.xnote"
        val uri = currentUri
        return if (uri != null) {
            renameDocument(uri, fileName)
        } else {
            state.document.displayName = fileName
            refreshContent()
            true
        }
    }

    fun renameCurrentCanvas(rawName: String): Boolean {
        val canvas = infiniteOrNull ?: return false
        // Do not rename a file while a background writer still owns its old URI.
        if (canvasWriteJob?.isActive == true) return false
        val name = rawName.trim()
        if (name.isEmpty()) return false
        val fileName = if (name.endsWith(".xcanvas", ignoreCase = true)) name else "$name.xcanvas"
        val oldUri = canvas.document.path
        if (oldUri != null) {
            val renamed = runCatching {
                android.provider.DocumentsContract.renameDocument(
                    appContext.contentResolver, android.net.Uri.parse(oldUri), fileName)
            }.getOrNull() ?: return false
            val newUri = renamed.toString()
            canvas.document.path = newUri
            if (canvasAutosaveUri == oldUri) {
                canvasDebounceJob?.cancel()
                canvasAutosaveUri = newUri
                rememberStamp(newUri)
            }
            onDocumentMoved(oldUri, newUri, fileName)
        }
        canvas.document.displayName = fileName
        canvas.refreshTitle()
        scheduleCanvasAutosave()
        return true
    }

    fun deleteDocument(docUri: String): Boolean = runCatching {
        val ok = android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.net.Uri.parse(docUri))
        if (ok) purgeDeleted(docUri)
        ok
    }.getOrDefault(false)

    private fun purgeDeleted(docUri: String) {
        val target = android.net.Uri.parse(docUri)
        val delId = runCatching { android.provider.DocumentsContract.getDocumentId(target) }.getOrNull() ?: return
        val auth = target.authority

        // Forget the deleted note's remembered zoom/scroll — and every note's under a deleted folder.
        // View-state and creation-time keys are document identities ("$auth|$id", see documentKey), so
        // match them by prefix. This runs whether or not the note is on screen, so a same-named file later
        // created in this folder (the local provider reuses the path-derived id) starts at fit-width
        // instead of inheriting the dead note's view.
        val keyPrefix = "$auth|$delId"
        for (uri in notebookStorage.registry.knownLocations()) if (com.xnotes.core.util.DocKeys.within(documentKey(uri), keyPrefix)) {
            val id=notebookStorage.registry.idAt(uri)
            notebookStorage.registry.markUnavailable(uri)
            if(id != null && notebookStorage.registry.locations(id).isEmpty()) com.xnotes.storage.PdfResources.get(appContext).pin("note:$id",emptySet())
        }
        viewStates.removeMatching { it == keyPrefix || it.startsWith("$keyPrefix/") }

        detachIfOpen(docUri)

        // Forget the deleted item's tracked creation time (and the whole subtree's, for a folder),
        // matched the same way as the view state, and drop its cached tile.
        createdStore.removeMatching { it == keyPrefix || it.startsWith("$keyPrefix/") }
        docMeta.removeMatching { com.xnotes.core.util.DocKeys.within(it, keyPrefix) }
        invalidateThumb(docUri)
        dropPinsWithin(docUri)
        dropRecentsWithin(docUri)
    }

    private fun dropPinsWithin(docUri: String) {
        val key = documentKey(docUri)
        autosaveScope.launch { savePins(pinnedFolders.filterNot { com.xnotes.core.util.DocKeys.within(documentKey(it.uri), key) }) }
    }

    private fun detachIfOpen(docUri: String) {
        val target = android.net.Uri.parse(docUri)
        val delId = runCatching { android.provider.DocumentsContract.getDocumentId(target) }.getOrNull() ?: return
        val auth = target.authority
        fun matches(uri: String): Boolean {
            val u = android.net.Uri.parse(uri)
            val rid = runCatching { android.provider.DocumentsContract.getDocumentId(u) }.getOrNull() ?: return false
            return u.authority == auth && (rid == delId || rid.startsWith("$delId/"))
        }
        // A deleted file's tab closes; a pane showing it is handled below as before.
        tabsOrNull?.deleted(::matches)
        if (currentUri?.let { matches(it) } == true) {
            val deleted = state.document
            noteDebounceJob?.cancel()
            autosaveUri = null
            deleted.path = null
            deleted.dirty = false
            dirty = false
            // Only reset to a fresh page if the deleted note is actually on screen; while on backstage
            // (noteOpen == false) the detached buffer is left as-is so we don't pop into a blank editor.
            autosaveScope.launch { if (state.document === deleted && noteOpen) newNote() }
        }
    }

    fun copyDocumentInto(treeUri: String, sourceUri: String, targetParentDocId: String): Boolean =
        copyDocumentAs(treeUri, sourceUri, targetParentDocId) != null

    private fun copyDocumentAs(treeUri: String, sourceUri: String, targetParentDocId: String): String? = runCatching {
        val tree = android.net.Uri.parse(treeUri)
        val target = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, targetParentDocId)
        val src = android.net.Uri.parse(sourceUri)
        val srcName = queryDisplayName(src) ?: return@runCatching null
        // Native copy first: it succeeds outright when there's no name clash (e.g. a different folder).
        // Wrapped on its own, because providers *throw* (rather than return null) on a same-name clash —
        // we must catch that here so it falls through to making a renamed duplicate below instead of
        // failing the whole paste.
        val direct = runCatching {
            android.provider.DocumentsContract.copyDocument(appContext.contentResolver, src, target)
        }.getOrNull()
        if (direct != null) {
            if (DocumentKind.ofName(srcName) in listOf(DocumentKind.NOTE, DocumentKind.CANVAS) || appContext.contentResolver.getType(direct) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                try { identifyCopiedTree(direct,treeUri) }
                catch (e: Exception) { runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, direct) }; throw e }
            }
            return@runCatching queryDisplayName(direct) ?: srcName
        }
        // The clash case (usually pasting into the same folder): duplicate under a free "… copy" name.
        val isDir = appContext.contentResolver.getType(src) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
        val taken = browseChildren(treeUri, targetParentDocId).mapTo(HashSet()) { it.name.lowercase() }
        val newName = uniqueCopyName(srcName, taken, splitExtension = !isDir)
        if (isDir) {
            newName.takeIf { copyFolderAs(treeUri, src, target, newName) }
        } else {
            val newUri = android.provider.DocumentsContract.createDocument(
                appContext.contentResolver, target, "application/octet-stream", newName,
            ) ?: return@runCatching null
            val copied = runCatching {
                appContext.contentResolver.openInputStream(src)?.use { input ->
                    appContext.contentResolver.openOutputStream(newUri, "wt")?.use { output -> input.copyTo(output); true } ?: false
                } ?: false
            }.getOrDefault(false)
            if (!copied) { runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, newUri) }; return@runCatching null }
            if (DocumentKind.ofName(srcName) in listOf(DocumentKind.NOTE, DocumentKind.CANVAS)) {
                try { identifyCopiedTree(newUri, treeUri) }
                catch (e: Exception) { runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, newUri) }; throw e }
            }
            queryDisplayName(newUri) ?: newName
        }
    }.getOrNull()

    private fun identifyCopiedTree(uri: android.net.Uri, grantedTree: String) {
        if (appContext.contentResolver.getType(uri) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
            val tree = android.net.Uri.parse(grantedTree)
            childDocumentUris(tree.toString(),android.provider.DocumentsContract.getDocumentId(uri)).forEach { identifyCopiedTree(it,grantedTree) }
        }
        else if (DocumentKind.ofName(queryDisplayName(uri).orEmpty()) in listOf(DocumentKind.NOTE,DocumentKind.CANVAS)) notebookStorage.assignCopy(uri.toString())
    }

    fun copyEntriesInto(treeUri: String, entries: List<BrowseEntry>, targetParentDocId: String): Int {
        val colors = HashMap<String, Rgba?>()
        var copied = 0
        for (e in entries) {
            val name = copyDocumentAs(treeUri, e.documentUri, targetParentDocId) ?: continue
            copied++
            e.color?.let { colors[name] = it }
        }
        setItemColors(treeUri, targetParentDocId, colors)
        return copied
    }

    fun moveEntriesInto(treeUri: String, entries: List<BrowseEntry>, targetParentDocId: String): Int {
        val carried = HashMap<String, Rgba?>()
        val cleared = HashMap<String, HashMap<String, Rgba?>>()
        var moved = 0
        for (e in entries) {
            if (e.parentDocId == targetParentDocId) { moved++; continue }
            if (e.isDir && com.xnotes.core.util.DocKeys.within(targetParentDocId, browseDocId(e.documentUri))) continue
            val name = moveDocumentAs(treeUri, e.documentUri, e.name, e.isDir, e.parentDocId, targetParentDocId) ?: continue
            moved++
            val c = e.color ?: continue
            carried[name] = c
            cleared.getOrPut(e.parentDocId) { HashMap() }[e.name] = null
        }
        for ((parent, changes) in cleared) setItemColors(treeUri, parent, changes)
        setItemColors(treeUri, targetParentDocId, carried)
        return moved
    }

    private fun copyFolderAs(treeUri: String, srcFolder: android.net.Uri, targetParent: android.net.Uri, newName: String): Boolean {
        val dest = android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, targetParent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, newName,
        ) ?: return false
        val srcDocId = android.provider.DocumentsContract.getDocumentId(srcFolder)
        var ok = true
        for (child in childDocumentUris(treeUri, srcDocId)) {
            val copied = runCatching {
                android.provider.DocumentsContract.copyDocument(appContext.contentResolver, child, dest)
            }.getOrNull()
            if (copied == null) ok = false else if (runCatching { identifyCopiedTree(copied,treeUri) }.isFailure) ok = false
        }
        return ok
    }

    private fun childDocumentUris(treeUri: String, folderDocId: String): List<android.net.Uri> {
        val tree = android.net.Uri.parse(treeUri)
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderDocId)
        val out = ArrayList<android.net.Uri>()
        runCatching {
            appContext.contentResolver.query(
                childrenUri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    out.add(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))
                }
            }
        }
        return out
    }

    private fun uniqueCopyName(name: String, taken: Set<String>, splitExtension: Boolean): String {
        if (name.lowercase() !in taken) return name
        val dot = if (splitExtension) name.lastIndexOf('.') else -1
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = "$stem copy$ext"
        var n = 2
        while (candidate.lowercase() in taken) { candidate = "$stem copy $n$ext"; n++ }
        return candidate
    }

    fun moveDocumentInto(treeUri: String, sourceUri: String, sourceParentDocId: String, targetParentDocId: String): Boolean {
        // Pasting a cut into the folder the items already live in is a no-op (and SAF would reject the
        // same-parent move), so report success without touching anything.
        if (sourceParentDocId == targetParentDocId) return true
        val src = android.net.Uri.parse(sourceUri)
        val name = queryDisplayName(src) ?: return false
        val isDir = appContext.contentResolver.getType(src) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
        return moveDocumentAs(treeUri, sourceUri, name, isDir, sourceParentDocId, targetParentDocId) != null
    }

    private fun moveDocumentAs(
        treeUri: String, sourceUri: String, name: String, isDir: Boolean, sourceParentDocId: String, targetParentDocId: String,
    ): String? = runCatching {
        if (sourceParentDocId == targetParentDocId) return@runCatching name
        val tree = android.net.Uri.parse(treeUri)
        val resolver = appContext.contentResolver
        val sourceParent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, sourceParentDocId)
        val target = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, targetParentDocId)
        var uri = android.net.Uri.parse(sourceUri)
        val taken = childRows(tree, targetParentDocId).mapTo(HashSet()) { it.second.lowercase() }
        // The rename happens where the file is now, so the new name has to be free in both folders.
        val free = if (name.lowercase() in taken) {
            freeName(name, taken + childRows(tree, sourceParentDocId).map { it.second.lowercase() }, splitExtension = !isDir)
        } else {
            name
        }
        if (free != name) uri = android.provider.DocumentsContract.renameDocument(resolver, uri, free) ?: return@runCatching null
        val newUri = runCatching { android.provider.DocumentsContract.moveDocument(resolver, uri, sourceParent, target) }.getOrNull()
        if (newUri == null) {
            if (free != name) runCatching { android.provider.DocumentsContract.renameDocument(resolver, uri, name) }
            return@runCatching null
        }
        // A provider may still have picked a name of its own, so the one it gave is the one kept.
        val landed = if (free != name) queryDisplayName(newUri) ?: free else name
        if (state.document.path == sourceUri) {
            state.document.path = newUri.toString()
            if (autosaveUri == sourceUri) autosaveUri = newUri.toString()
            if (landed != name) { state.document.displayName = landed; title = state.document.title }
        }
        onDocumentMoved(sourceUri, newUri.toString(), landed.takeIf { it != name })
        landed
    }.getOrNull()

    private fun isUnderTree(fileUri: String, treeUri: String): Boolean = runCatching {
        val f = android.net.Uri.parse(fileUri)
        val t = android.net.Uri.parse(treeUri)
        if (f.authority != t.authority) return false
        val treeId = android.provider.DocumentsContract.getTreeDocumentId(t)
        val fileId = android.provider.DocumentsContract.getDocumentId(f)
        fileId == treeId || fileId.startsWith(if (treeId.endsWith(':')) treeId else "$treeId/")
    }.getOrDefault(false)

    private fun documentStorageRoot(uri: String): String? =
        workspaceRoots().filter { isUnderTree(uri, it) }.maxByOrNull { browseRootDocId(it).length }

    private val builtInWorkspaceUri by lazy {com.xnotes.platform.AppStorageDocumentsProvider.treeUri(appContext).toString()}
    private fun inDocumentWorkspace(uri:String)=browseRoot?.let {isUnderTree(uri,it)}==true ||
        isUnderTree(uri,builtInWorkspaceUri) || documentStorageRoot(uri)!=null

    private val knownStamps = java.util.concurrent.ConcurrentHashMap<String, FileStamp>()

    private class NoteForkDraft(val intent:String,val copy:Result<com.xnotes.core.model.PageReferenceCopy>)
    private class Fork(val uri:String,val name:String,val identity:com.xnotes.format.BundleIdentity,
                       val originalTarget:String,val base:String,val pageCopy:com.xnotes.core.model.PageReferenceCopy?=null,
                       val pdfFile:java.io.File?=null,
                       val recordingPublication:AudioRecovery.Published?=null)

    private class SaveResult(val uri: String, val fork: Fork?)

    private val forks = com.xnotes.core.util.ForkLedger()

    private fun stampOf(uri: String): FileStamp? = runCatching {
        appContext.contentResolver.query(
            android.net.Uri.parse(uri),
            arrayOf(
                android.provider.OpenableColumns.SIZE,
                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null, null, null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            val size = if (c.isNull(0)) -1L else c.getLong(0)
            val modified = if (c.isNull(1)) -1L else c.getLong(1)
            if (size < 0L && modified < 0L) null else FileStamp(size, modified)
        }
    }.getOrNull()

    private fun rememberStamp(uri: String) {
        val stamp = stampOf(uri)
        if (stamp != null) knownStamps[uri] = stamp else knownStamps.remove(uri)
    }

    private fun changedUnderneath(uri: String): Boolean {
        val known = knownStamps[uri] ?: return false
        val now = stampOf(uri) ?: return false
        return !known.matches(now)
    }

    private fun parentDocIdOf(uri: String): String? {
        val id = runCatching {
            android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(uri))
        }.getOrNull() ?: return null
        return id.substringBeforeLast('/', "").ifEmpty {
            if (':' in id && !id.endsWith(':')) id.substringBefore(':') + ":" else null
        }
    }

    private fun forkName(root: String, parentId: String, title: String, kind: com.xnotes.core.util.DocumentKind): String =
        uniqueDocumentName(root, parentId, com.xnotes.core.util.DocumentKind.stripSuffix(title), kind)

    private fun forkNote(uri:String,doc:Document,title:String,draft:NoteForkDraft):Fork? {
        val root = documentStorageRoot(uri) ?: return null
        val parentId = parentDocIdOf(uri) ?: return null
        val name = forkName(root, parentId, title, com.xnotes.core.util.DocumentKind.NOTE)
        val copy=draft.copy.getOrThrow()
        val projected=copy.project(doc)
        var audio:AudioRecovery.Published?=null
        val forked=createNoteFile(root,parentId,name,projected,draft.intent,recordingObserved={audio=it}) ?: return null
        rememberStamp(forked)
        return Fork(forked,name,projected.identity,uri,DocumentKind.stripSuffix(title),copy,projected.pdfFile,audio)
    }

    private fun forkCanvas(uri:String,doc:com.xnotes.core.infinite.InfiniteDocument,title:String,
                           intent:String):Fork? {
        val root = documentStorageRoot(uri) ?: return null
        val parentId = parentDocIdOf(uri) ?: return null
        val name = forkName(root, parentId, title, com.xnotes.core.util.DocumentKind.CANVAS)
        doc.identity=doc.identity.copy(documentId=intent)
        var audio:AudioRecovery.Published?=null
        val forked=createCanvasFile(root,parentId,name,doc,intent,recordingObserved={audio=it}) ?: return null
        rememberStamp(forked)
        return Fork(forked,name,doc.identity,uri,DocumentKind.stripSuffix(title),recordingPublication=audio)
    }

    private fun isNativeSaveRejection(error:Throwable)=error is com.xnotes.storage.ReferenceContractViolation ||
        error is com.xnotes.storage.PdfResources.Unavailable

    private fun saveNoteGuarded(uri:String,doc:Document,title:String,owner:Document,draft:NoteForkDraft):SaveResult? = synchronized(saveLock) {
        try {
            val target=forks.target(uri,owner)
            if(changedUnderneath(target)) {
                val base=forks.base(target,DocumentKind.stripSuffix(title))
                val fork=forkNote(target,doc,base,draft) ?: return null
                return SaveResult(fork.uri,fork)
            }
            if (writeNoteSafely(target,doc)) SaveResult(target,null) else null
        } catch(error:Exception) {
            if(!isNativeSaveRejection(error)) throw error
            if(state.document===owner) message=error.message ?: appContext.getString(R.string.err_save_note)
            null
        }
    }
    private fun saveCanvasGuarded(uri:String,doc:com.xnotes.core.infinite.InfiniteDocument,title:String,
                                  owner:com.xnotes.core.infinite.InfiniteDocument,intent:String):SaveResult? = synchronized(saveLock) {
        try {
            val target=forks.target(uri,owner)
            if(changedUnderneath(target)) {
                val base=forks.base(target,DocumentKind.stripSuffix(title))
                val fork=forkCanvas(target,doc,base,intent) ?: return null
                return SaveResult(fork.uri,fork)
            }
            if (writeCanvasSafely(target,doc)) SaveResult(target,null) else null
        } catch(error:Exception) {
            if(!isNativeSaveRejection(error)) throw error
            if(infiniteOrNull?.document===owner) message=error.message ?: appContext.getString(R.string.err_save_note)
            null
        }
    }

    private fun adoptNoteFork(fork:Fork) {
        val oldId=state.document.identity.documentId
        requireNotNull(fork.pageCopy).adopt(state.document)
        retireNoteEditSource()
        state.document.pdfFile=fork.pdfFile
        state.document.identity = fork.identity
        state.document.path = fork.uri
        state.document.displayName = fork.name
        unverifiedSessionOrigin=null;recoveredDiscard=null
        acknowledgeCreatedRecording(state.document,oldId,fork.recordingPublication)
        autosaveUri = fork.uri
        forks.record(fork.originalTarget,fork.uri,state.document,DocumentKind.stripSuffix(fork.name),fork.base)
        refreshContent()
        message = appContext.getString(R.string.note_forked, com.xnotes.core.util.DocumentKind.stripSuffix(fork.name))
    }

    private fun adoptCanvasFork(fork: Fork) {
        val oldId=infinite.document.identity.documentId
        infinite.document.identity = fork.identity
        retireCanvasEditSource()
        val canvas = infiniteOrNull ?: return
        canvas.document.path = fork.uri
        canvas.document.displayName = fork.name
        acknowledgeCreatedRecording(canvas.document.snapshotOwnerToken,oldId,canvas.document.identity.documentId,fork.recordingPublication)
        canvasAutosaveUri = fork.uri
        forks.record(fork.originalTarget,fork.uri,canvas.document,DocumentKind.stripSuffix(fork.name),fork.base)
        refreshContent()
        message = appContext.getString(R.string.canvas_forked, com.xnotes.core.util.DocumentKind.stripSuffix(fork.name))
    }

    private fun maybeBindAutosave(uri: String?) {
        autosaveUri = if (!requiresIndependentSave && uri != null && documentStorageRoot(uri) != null) uri else null
        uri?.let { rememberStamp(it) }
        presentationChanged()
    }

    private fun pinPdfForWrite(doc: Document) {
        doc.pdfFile?.let { pdf ->
            val resources=com.xnotes.storage.PdfResources.get(appContext)
            val shared=resources.admit(pdf,doc.displayName ?: "原始PDF")
            doc.pdfFile=shared
            resources.resolve(shared.nameWithoutExtension)
            doc.identity=doc.identity.copy(pdfResource=shared.nameWithoutExtension, externalPdf=true)
            resources.pin("note:${doc.identity.documentId}",resources.references("note:${doc.identity.documentId}")+shared.nameWithoutExtension)
        }
    }
    private fun writeLocalNote(doc: Document, out: OutputStream, timing: DocumentCodec.WriteTiming? = null, cancelled: () -> Boolean = { false }) {
        pinPdfForWrite(doc)
        codec.write(doc, out, timing = timing, embedPdf = false, isCancelled = cancelled)
    }
    private fun writeNoteSafely(uri: String, doc: Document): Boolean = synchronized(saveLock) {
        if(runCatching { pinPdfForWrite(doc) }.isFailure) return false
        // Replace only the manifest when everything ahead of it is already right. A splice that
        // fails part way leaves a file that is not a valid zip, and falling through to the full
        // rewrite below is what puts it right, so this must stay ordered this way.
        if (!AudioRecovery.needsBodyEvidence(doc.snapshotOwnerToken) && writeNoteInPlace(uri, doc)) {
            notebookStorage.registry.register(doc.identity.documentId, "xnote", doc.displayName ?: doc.title, uri)
            return true
        }
        runCatching {
            val tmp = java.io.File.createTempFile("save", ".xnote", saveTmpDir)
            try {
                val encodeStart = System.nanoTime()
                val timing = com.xnotes.format.DocumentCodec.WriteTiming()
                saveStats.timed("note file encode", saveStats.fileEncodes) { tmp.outputStream().use { codec.write(doc, it, timing = timing, embedPdf = false) } }
                val copyStart = System.nanoTime()
                val bytes = tmp.length()
                val evidence = recordingEvidence(tmp, doc.snapshotOwnerToken)
                notebookStorage.writeBundle(uri, tmp)
                notebookStorage.registry.register(doc.identity.documentId, "xnote", doc.displayName ?: doc.title, uri)
                evidence?.let { AudioRecovery.bodyCommitted(AudioRecovery.published(doc.snapshotOwnerToken, it)) }
                savedAssets = storedAssets(uri, doc)
                state.lastSaveEncodeMs = msBetween(encodeStart, copyStart) // all four for the debug overlay
                state.lastSaveCopyMs = msSince(copyStart)
                state.lastSaveManifestMs = timing.manifestMs
                state.lastSaveAssetsMs = timing.assetsMs
                state.lastSaveDeflateMs = timing.deflateMs
                state.lastSaveManifestBytes = timing.manifestBytes
                state.lastSaveBytes = bytes // live file size for the debug overlay
                rememberStamp(uri) // read back what the provider reports, not what we wrote
                true
            } finally {
                tmp.delete()
            }
        }.getOrDefault(false)
    }

    private data class StoredAsset(val name: String, val file: java.io.File, val length: Long, val modified: Long)
    private data class SavedAssets(val uri: String, val documentId: String, val assets: List<StoredAsset>)

    @Volatile private var savedAssets: SavedAssets? = null

    private fun storedAssets(uri: String, doc: Document): SavedAssets {
        val entries = codec.storedEntries(doc, codec.imageAssets(doc), codec.audioAssets(doc))
        return SavedAssets(uri, doc.identity.documentId, entries.filter { it.first != "assets/source.pdf" }.map { (name, file) ->
            StoredAsset(name, file, file.length(), file.lastModified())
        })
    }

    private fun writeNoteInPlace(uri: String, doc: Document): Boolean = runCatching {
        val assets = codec.imageAssets(doc)
        val audio = codec.audioAssets(doc)
        val expected = codec.storedEntries(doc, assets, audio).filter { it.first != "assets/source.pdf" }.map { (name, file) -> name to file.length() }
        if (expected.isEmpty() || savedAssets != storedAssets(uri, doc)) return@runCatching false

        val target = android.net.Uri.parse(uri)
        // Streams built on a descriptor the provider owns are never closed here: closing one closes
        // that descriptor, and the ParcelFileDescriptor would then close a number the system may
        // already have handed to something else. Only the descriptor itself is closed, once.
        val existing = appContext.contentResolver.openFileDescriptor(target, "r")?.use { pfd ->
            com.xnotes.format.ZipTail.read(java.io.FileInputStream(pfd.fileDescriptor).channel)
        } ?: return@runCatching false

        // Every asset has to still be the same file in the same place, or the manifest is not the
        // only thing that changed and the whole bundle has to be rebuilt.
        val ordered = existing.entries.sortedBy { it.localOffset }
        if (ordered.size <= expected.size) return@runCatching false
        for (i in expected.indices) {
            val e = ordered[i]
            if (e.name != expected[i].first || e.size != expected[i].second) return@runCatching false
            if (e.method != java.util.zip.ZipEntry.STORED) return@runCatching false
        }
        if (ordered.drop(expected.size).any { it.method == java.util.zip.ZipEntry.STORED }) return@runCatching false
        val tailStart = ordered[expected.size].localOffset
        if (tailStart < 1024L * 1024L) return@runCatching false

        val encodeStart = System.nanoTime()
        val timing = com.xnotes.format.DocumentCodec.WriteTiming()
        val tmp = java.io.File.createTempFile("tail", ".zip", saveTmpDir)
        try {
            // The new tail is built as an ordinary little zip of its own, so java.util.zip keeps
            // doing the deflating, the checksums and the entry headers.
            java.io.FileOutputStream(tmp).use { out ->
                java.util.zip.ZipOutputStream(out).use { zos ->
                    zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
                    codec.writeTail(zos, doc, assets, timing, audio, externalPdf = doc.pdfFile != null)
                }
            }
            val spliceStart = System.nanoTime()
            val length = java.io.FileInputStream(tmp).use { tail ->
                val tailDir = com.xnotes.format.ZipTail.read(tail.channel)
                    ?: return@runCatching false
                appContext.contentResolver.openFileDescriptor(target, "rw")?.use { pfd ->
                    val channel = java.io.FileOutputStream(pfd.fileDescriptor).channel
                    com.xnotes.format.ZipTail.splice(
                        channel,
                        tailStart,
                        ordered.subList(0, expected.size),
                        tail.channel,
                        tailDir,
                    ).also { if (it >= 0) channel.force(false) }
                } ?: -1L
            }
            if (length < 0L) return@runCatching false
            state.lastSaveEncodeMs = msBetween(encodeStart, spliceStart) // all six for the overlay
            state.lastSaveCopyMs = msSince(spliceStart)
            state.lastSaveManifestMs = msBetween(encodeStart, spliceStart)
            state.lastSaveAssetsMs = 0L // the whole point: nothing ahead of the manifest is touched
            state.lastSaveDeflateMs = timing.deflateMs
            state.lastSaveManifestBytes = timing.manifestBytes
            state.lastSaveBytes = length
            rememberStamp(uri) // read back what the provider reports, not what we wrote
            true
        } finally {
            tmp.delete()
        }
    }.getOrDefault(false)

    private fun msSince(startNs: Long): Long = msBetween(startNs, System.nanoTime())

    private fun msBetween(startNs: Long, endNs: Long): Long = (endNs - startNs) / 1_000_000L

    private fun fileSizeOf(uri: String): Long = runCatching {
        appContext.contentResolver.query(
            android.net.Uri.parse(uri),
            arrayOf(android.provider.OpenableColumns.SIZE),
            null, null, null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L
    }.getOrDefault(-1L)

    private fun scheduleAutosave() {
        sharedOwner?.let { it.scheduleAutosave(); return }
        if(pageIdActivation != null) {noteDebounceJob?.cancel();return}
        val uri = autosaveUri ?: return
        val doc = state.document
        noteDebounceJob?.cancel()
        state.autosaveStatus = "pending" // debounce running; drives the debug overlay
        noteDebounceJob = autosaveScope.launch {
            kotlinx.coroutines.delay(1200L) // debounce: write after a short idle
            val startNs = System.nanoTime() // the debug overlay's save timings start once the debounce fires
            if (state.document === doc && doc.dirty) startNoteWrite(uri, doc, doc.displayName ?: doc.title, startNs)
        }
    }

    private fun startNoteWrite(uri:String,doc:Document,title:String,startNs:Long,
                               showOverlay:Boolean=false,onDone:((Boolean)->Unit)?=null) {
        if(unverifiedSessionOrigin?.model===doc) {onDone?.invoke(false);return}
        val requestedPath = doc.path
        val pending=noteWriteJob
        noteWriteJob=autosaveScope.launch {
            var success=false
            var wasDirty=false
            try {
                pending?.join()
                if (!awaitNoteCapture(doc)) return@launch
                val target = if (uri == requestedPath && doc.path != requestedPath) doc.path ?: return@launch else uri
                val originalPath=doc.path
                val originalIdentity=doc.identity
                val originalPdf=doc.pdfFile
                val source=noteEditSource
                val intent=java.util.UUID.randomUUID().toString()
                // Reaching the copy-lineage limit may reject a new fork, but never an ordinary save.
                val forkCopy=try {Result.success(com.xnotes.core.model.PageReferenceCopy.prepare(doc,intent))}
                    catch(error:IllegalArgumentException) {Result.failure(error)}
                val captureStart = System.nanoTime()
                val snapshot = doc.fixedWriteSnapshot()
                val originalScope=doc.pageReferenceScope
                val revision=doc.bodyRevision
                val captureTitle = doc.displayName ?: title
                state.lastSaveSnapshotMs = msSince(captureStart)
                wasDirty=doc.dirty
                doc.dirty=false;dirty=false;state.autosaveStatus="in progress"
                if (showOverlay) savingNote = true
                val res=withContext(Dispatchers.IO) {saveNoteGuarded(target,snapshot,captureTitle,doc,NoteForkDraft(intent,forkCopy))}
                if(res!=null) {
                    res.fork?.let {fork->
                        savingNote=false
                        commitNoteTextForSave()
                        if(!awaitNoteCapture(doc) || doc.path!=originalPath || doc.identity!=originalIdentity ||
                            doc.pdfFile!==originalPdf || doc.pageReferenceScope!==originalScope || noteEditSource!==source) {
                            message=appContext.getString(R.string.native_open_changed);return@launch
                        }
                        val unchanged=doc.bodyRevision==revision
                        adoptNoteFork(fork)
                        doc.dirty=doc.dirty || !unchanged
                        dirty=doc.dirty
                    }
                    invalidateThumb(res.uri)
                    success=true
                }
            } catch (cancelled: java.util.concurrent.CancellationException) { throw cancelled
            } catch (_: Throwable) {
                if (noteOpen && !canvasOpen && state.document === doc) message = appContext.getString(R.string.err_save_note)
            } finally {
                if(!success && wasDirty) {
                    doc.dirty=true
                    if(state.document===doc) dirty=true
                }
                if(state.document===doc && !canvasOpen) savingNote=false
                if(state.document===doc && !canvasOpen) {
                    failedSaveRevision=if(success) null else doc.snapshotOwnerToken to doc.bodyRevision
                    if (!success && wasDirty && !writeSessionCopy()) message = appContext.getString(R.string.err_save_recovery_session)
                    presentationVersion++
                }
                state.autosaveStatus=if(success) "done" else "failed"
                state.lastSaveTotalMs=msSince(startNs)
                contentTransactionChanged()
                android.util.Log.i("xnotes.save","save ${state.lastSaveTotalMs}ms = snapshot ${state.lastSaveSnapshotMs}"+
                    " + encode ${state.lastSaveEncodeMs} (json ${state.lastSaveManifestMs}"+
                    " of which deflate ${state.lastSaveDeflateMs} over ${state.lastSaveManifestBytes} raw bytes, assets ${state.lastSaveAssetsMs})"+
                    " + saf ${state.lastSaveCopyMs}, ${state.lastSaveBytes} bytes, $success")
                if(coroutineContext[kotlinx.coroutines.Job]?.isActive!=false) onDone?.invoke(success)
            }
        }
    }

    fun flushAutosave() {
        sharedOwner?.let { it.flushAutosave(); return }
        if(requiresIndependentSave) return
        noteDebounceJob?.cancel() // only the debounce; a write already going out is left to finish
        val uri = autosaveUri ?: return
        if (!state.document.dirty) return
        val startNs = System.nanoTime()
        startNoteWrite(uri, state.document, state.document.displayName ?: state.document.title, startNs)
    }

    internal fun flushAutosaveAll() {
        for(owner in openPanes.filter {it.missingDocument==null}.map {it.documentOwner}.distinct()) {
            if(owner.canvasOpen) owner.flushCanvasAutosave() else owner.flushAutosave()
        }
    }

    internal suspend fun awaitAutosaveWrites() {
        val writes=openPanes.map {it.documentOwner}.distinct().flatMap {listOfNotNull(it.noteWriteJob,it.canvasWriteJob)}
        writes.forEach {it.join()}
    }

    private fun flushThen(showOverlay: Boolean, onDone: () -> Unit) {
        sharedOwner?.let { it.flushThen(showOverlay, onDone); return }
        if(requiresIndependentSave) {
            if(recoveredDiscard?.applies()==true) onDone()
            else if(showOverlay) message=appContext.getString(R.string.split_save_before_replace)
            return
        }
        noteDebounceJob?.cancel()
        val uri = autosaveUri
        val doc = state.document
        val revision = doc.bodyRevision
        autosaveScope.launch {
            noteWriteJob?.join() // a write already going out finishes first; it may be all there was
            awaitSessionEncoders()
            if (!awaitNoteCapture(doc)) { savingNote = false; return@launch }
            if (state.document !== doc) { savingNote = false; return@launch }
            if (uri == null) {
                savingNote = false
                if (doc.bodyRevision == revision) onDone() else message = appContext.getString(R.string.split_save_before_replace)
                return@launch
            }
            if (!doc.dirty) { savingNote = false; onDone(); return@launch }
            val startNs = System.nanoTime()
            startNoteWrite(uri, doc, doc.displayName ?: doc.title, startNs, showOverlay) { ok ->
                savingNote = false
                if (ok && state.document === doc && !doc.dirty && !noteTransactionsPending(doc)) onDone()
                else if (state.document === doc) message = appContext.getString(R.string.err_save_note)
            }
        }
    }

    private fun viewKey(uri: String?): String? {
        val u = uri ?: return null
        return if (documentStorageRoot(u) != null) documentKey(u) else null
    }

    private fun saveViewState(includePendingRestore:Boolean=false) {
        if (sharedOwner != null) return // split positions are saved separately, never over the owner

        if ((!includePendingRestore || state.pendingInitialView !is InitialView.Restore) &&
            (!state.didInitialFit || state.viewportW <= 0)) return // nothing meaningful established yet
        val key = viewKey(currentUri) ?: return
        val position=if(includePendingRestore) readingPositionForPersistence() else readingPosition()
        // Remember whether the view was riding the fit-width magnet, so a pane of another width
        // (a split, say) refits instead of reapplying a zoom that no longer fits it.
        val pending=(state.pendingInitialView as? InitialView.Restore)?.takeIf {includePendingRestore}
        val fitWidth=pending?.fitWidth ?: state.fitWidthActive
        viewStates.put(key, position.zoom, position.x, position.y, position.overrides, fitWidth)
    }

    fun updateViewDefaults(new: com.xnotes.canvas.ViewSettings) {
        if (viewDefaults == new) return
        settings = settings.withViewDefaults(viewDefaultsDark, new)
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.useViewDefaultsFor(editor.viewDefaultsDark)
            editor.useThumbnailTheme()
        }
    }

    val factoryViewDefaults: com.xnotes.canvas.ViewSettings
        get() = com.xnotes.canvas.ViewSettings.factory(viewDefaultsDark)

    private fun useViewDefaultsFor(dark: Boolean) {
        viewDefaultsDark = dark
        val d = settings.viewDefaults(dark)
        if (d == viewDefaults) return
        viewDefaults = d
        applyResolvedViewSettings()
    }

    fun updateViewOverrides(new: com.xnotes.canvas.ViewOverrides) {
        if (viewOverrides == new) return
        viewOverrides = new
        applyResolvedViewSettings()
        saveViewState()
        // An override equal to the default still persists; resolved settings may not have moved.
        presentationChanged()
    }

    private fun installViewOverrides(o: com.xnotes.canvas.ViewOverrides) {
        viewOverrides = o
        applyResolvedViewSettings()
    }

    fun setAutoScroll(on: Boolean) {
        val run = on && viewSettings.verticalScroll
        if (run == autoScrollOn) return
        autoScrollOn = run
        view.keepScreenOn = run
        if (run) {
            autoScroll.mmPerSec = autoScrollSpeed / 10.0
            autoScroll.start()
        } else {
            autoScroll.stop()
        }
    }

    fun pickAutoScrollSpeed(tenths: Int) {
        val v = tenths.coerceIn(Preferences.AUTOSCROLL_MIN, Preferences.AUTOSCROLL_MAX)
        if (v == autoScrollSpeed) return
        autoScrollSpeed = v
        autoScroll.mmPerSec = v / 10.0
        settings = settings.copy(prefs = settings.prefs.copy(autoScrollSpeed = v))
        saveSettingsSoon()
    }

    private fun applyResolvedViewSettings() {
        val prev = viewSettings
        val resolved = viewOverrides.resolve(viewDefaults)
        if (prev == resolved) return
        viewSettings = resolved
        onViewSettingsChanged(prev, resolved)
    }

    private fun onViewSettingsChanged(prev: com.xnotes.canvas.ViewSettings, new: com.xnotes.canvas.ViewSettings) {
        val beforeOrigin = state.origin()
        state.freeMovement = new.freeMovement
        if (prev.mode != new.mode || prev.rotation != new.rotation || prev.verticalScroll != new.verticalScroll) {
            // Re-group / re-orient / re-flow the pages, keep the reader on the same page, and
            // re-fit a fit-width view to the new row width (a Double spread is about twice as
            // wide; a 90 degree turn swaps every page's footprint).
            val cur = if (state.didInitialFit) state.currentPageIndex() else 0
            state.viewingMode = new.mode
            state.rotationDeg = new.rotation
            state.verticalScroll = new.verticalScroll
            state.flipOffsetX = 0.0
            if (new.verticalScroll) state.fitHeightActive = false // a paginated-only magnet
            state.relayout()
            if (state.didInitialFit) {
                state.currentRow = state.rowIndexOf(cur) // paginated fits read the row
                when {
                    state.fitWidthActive -> state.zoom = state.fitWidthZoom()
                    state.fitHeightActive -> state.fitHeightZoom().takeIf { it > 0.0 }?.let { state.zoom = it }
                }
                state.invalidateCachesForZoom()
                state.goToPage(cur)
                refreshView()
            }
        } else if (prev.freeMovement != new.freeMovement && state.didInitialFit) {
            if (new.freeMovement) {
                state.fitWidthActive = false // free pinches never hold a fit
                state.fitHeightActive = false
            }
            if (!new.verticalScroll) {
                state.goToPage(state.currentPageIndex()) // the page lands where the new rules put it
            } else {
                if (new.freeMovement) {
                    state.scrollX = -beforeOrigin.x - state.flipOffsetX
                    state.scrollY = -beforeOrigin.y - state.overscrollY
                }
                state.clampScroll()
            }
            refreshView()
        }
        if (prev.rotation != new.rotation) {
            // Every thumbnail mirrors the canvas orientation: drop them all to re-render.
            synchronized(pageThumbs) { pageThumbs.evictAll() }
            pdfThumbTick++
            currentUri?.let { invalidateThumb(it) }
        }
        val filterChanged = prev.contrast != new.contrast || prev.invert != new.invert ||
            prev.brightness != new.brightness || prev.sepia != new.sepia ||
            prev.multiply != new.multiply || prev.screen != new.screen ||
            prev.keepImages != new.keepImages
        if (filterChanged) {
            state.invalidateAllBackgrounds()
            if (evictPdfPageThumbnails()) pdfThumbTick++
            currentUri?.let { invalidateThumb(it) } // the recents tile re-renders with the new filter
        }
        if (!new.verticalScroll && autoScrollOn) setAutoScroll(false)
        view.scrollbarEnabled = new.scrollbar
        view.requestRender()
    }

    private fun pdfPageFilter(): com.xnotes.canvas.PdfPageFilter = pdfPageFilterFor(viewSettings)

    private fun pdfPageFilterFor(vs: com.xnotes.canvas.ViewSettings): com.xnotes.canvas.PdfPageFilter =
        com.xnotes.canvas.PdfPageFilter.of(
            vs.contrast, vs.invert, vs.brightness, vs.sepia, vs.multiply, vs.screen,
            keepImages = vs.keepImages,
        )

    private fun viewSettingsFor(uri: String?): com.xnotes.canvas.ViewSettings = when {
        uri != null && uri == currentUri -> viewSettings
        else -> (viewKey(uri)?.let { viewStates.get(it)?.overrides } ?: com.xnotes.canvas.ViewOverrides())
            .resolve(viewDefaults)
    }

    private fun evictPdfPageThumbnails(): Boolean = synchronized(pageThumbs) {
        var evicted = false
        state.document.pages.forEach { if (it.pdfPage != null && pageThumbs.remove(it) != null) evicted = true }
        evicted
    }

    private fun installInitialView(path: String?) {
        setAutoScroll(false)
        val saved = viewKey(path)?.let { viewStates.get(it) }
        installViewOverrides(saved?.overrides ?: com.xnotes.canvas.ViewOverrides())
        state.pendingInitialView =
            if (saved != null) InitialView.Restore(saved.zoom, saved.scrollX, saved.scrollY, saved.fitWidth) else InitialView.FitWidth
        state.didInitialFit = false
        if (state.viewportW > 0) state.establishInitialView()
    }

    fun browseRootDocId(treeUri: String): String =
        android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(treeUri))

    fun browseDocId(documentUri: String): String =
        android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(documentUri))

    fun browseChildren(treeUri: String, parentDocId: String): List<BrowseEntry> {
        val tree = android.net.Uri.parse(treeUri)
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        val out = ArrayList<BrowseEntry>()
        var sidecarDocId: String? = null
        runCatching {
            appContext.contentResolver.query(
                childrenUri,
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                    android.provider.DocumentsContract.Document.COLUMN_SIZE,
                    android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val id = c.getString(1) ?: continue
                    val isDir = c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDir) {
                        // The colour sidecar is captured (read below) but never listed; other
                        // dot-folders stay hidden from the explorer too.
                        if (name == SIDECAR_DIR) { sidecarDocId = id; continue }
                        if (name.startsWith(".")) continue
                    } else if (!com.xnotes.core.util.DocumentKind.isDocument(name)) {
                        continue
                    }
                    val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    val size = if (!c.isNull(3)) c.getLong(3) else 0L
                    val modified = if (!c.isNull(4)) c.getLong(4) else 0L
                    out.add(BrowseEntry(name, docUri, isDir, size, modified, parentDocId = parentDocId))
                }
            }
        }
        val colors = sidecarDocId?.let { readSidecarColors(tree, it) }.orEmpty()
        // SAF reports no creation time, so an item seen for the first time is stamped with the earlier of
        // now and its modified time: nothing was created after its last edit, and a fresh item gets now.
        val now = System.currentTimeMillis()
        createdStore.stampMissing(out.associate { documentKey(it.documentUri) to (com.xnotes.core.util.DocKeys.inferCreated(now, it.modified) ?: now) })
        val withCreated = out.map {
            it.copy(created = createdStore.get(documentKey(it.documentUri)) ?: now, color = colors[it.name])
        }
        val result = withCreated.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending))
        browseCache["$treeUri|$parentDocId"] = result
        return result
    }

    private fun findChildDocId(tree: android.net.Uri, parentDocId: String, name: String, dir: Boolean): String? = runCatching {
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        appContext.contentResolver.query(
            childrenUri,
            arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val isDir = c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                if (isDir == dir && c.getString(0) == name) return@use c.getString(1)
            }
            null
        }
    }.getOrNull()

    private fun readSidecarColors(tree: android.net.Uri, sidecarDocId: String): Map<String, Rgba> {
        val fileId = findChildDocId(tree, sidecarDocId, SIDECAR_FILE, dir = false) ?: return emptyMap()
        val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        val text = runCatching {
            appContext.contentResolver.openInputStream(fileUri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(text).optJSONObject("colors") ?: return emptyMap()
            val map = HashMap<String, Rgba>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                Rgba.fromHex(obj.optString(k))?.let { map[k] = it }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun writeSidecarColors(tree: android.net.Uri, sidecarDocId: String, map: Map<String, Rgba>): Boolean {
        var fileId = findChildDocId(tree, sidecarDocId, SIDECAR_FILE, dir = false)
        if (fileId == null) {
            val dirUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, sidecarDocId)
            val created = android.provider.DocumentsContract.createDocument(
                appContext.contentResolver, dirUri, "application/octet-stream", SIDECAR_FILE,
            ) ?: return false
            fileId = android.provider.DocumentsContract.getDocumentId(created)
        }
        val colors = org.json.JSONObject()
        for ((k, v) in map) colors.put(k, Rgba.toHex(v))
        val obj = org.json.JSONObject().put("version", 1).put("colors", colors)
        val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        return runCatching {
            appContext.contentResolver.openOutputStream(fileUri, "wt")?.use { it.write(obj.toString().toByteArray(Charsets.UTF_8)) }
            true
        }.getOrDefault(false)
    }

    fun setItemColor(treeUri: String, parentDocId: String, itemName: String, color: Rgba?): Boolean =
        setItemColors(treeUri, parentDocId, mapOf(itemName to color))

    fun setItemColors(treeUri: String, parentDocId: String, changes: Map<String, Rgba?>): Boolean = runCatching {
        if (changes.isEmpty()) return@runCatching true
        val tree = android.net.Uri.parse(treeUri)
        val sidecarId = sidecarDir(tree, parentDocId, create = changes.values.any { it != null })
            ?: return@runCatching true // nothing stored, nothing to clear
        val map = readSidecarColors(tree, sidecarId).toMutableMap()
        for ((name, c) in changes) if (c == null) map.remove(name) else map[name] = c
        writeSidecarColors(tree, sidecarId, map)
    }.getOrDefault(false)

    private fun sidecarDir(tree: android.net.Uri, parentDocId: String, create: Boolean): String? {
        findChildDocId(tree, parentDocId, SIDECAR_DIR, dir = true)?.let { return it }
        if (!create) return null
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId)
        val made = android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, SIDECAR_DIR,
        ) ?: return null
        return android.provider.DocumentsContract.getDocumentId(made)
    }

    var notePins by mutableStateOf<List<String>>(emptyList())
        private set

    fun loadNotePins() {
        notePins = browseRoot?.let { readNotePins(it) }.orEmpty()
    }

    private fun readNotePins(root: String): List<String> = runCatching {
        val tree = android.net.Uri.parse(root)
        val sidecarId = sidecarDir(tree, browseRootDocId(root), create = false) ?: return@runCatching emptyList()
        val fileId = findChildDocId(tree, sidecarId, PINS_FILE, dir = false) ?: return@runCatching emptyList()
        val text = appContext.contentResolver.openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId))
            ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@runCatching emptyList()
        val pins = org.json.JSONObject(text).optJSONArray("pins") ?: return@runCatching emptyList()
        (0 until pins.length()).mapNotNull { i -> pins.optString(i).takeIf { it.isNotBlank() } }.distinct()
    }.getOrDefault(emptyList())

    private fun writeNotePins(root: String, pins: List<String>): Boolean = runCatching {
        val tree = android.net.Uri.parse(root)
        val sidecarId = sidecarDir(tree, browseRootDocId(root), create = pins.isNotEmpty()) ?: return@runCatching pins.isEmpty()
        writeSidecarJson(tree, sidecarId, PINS_FILE, org.json.JSONObject().put("version", 1).put("pins", org.json.JSONArray(pins)))
    }.getOrDefault(false).also { if (it) notePins = pins }

    private fun pinPath(root: String, uri: String): String? = runCatching {
        val rootId = browseRootDocId(root)
        val id = browseDocId(uri)
        id.removePrefix("$rootId/").takeIf { id.startsWith("$rootId/") && it.isNotEmpty() }
    }.getOrNull()

    fun isNotePinned(uri: String): Boolean = browseRoot?.let { pinPath(it, uri) }?.let { it in notePins } == true

    fun setNotePinned(uri: String, pin: Boolean): Boolean {
        val root = browseRoot ?: return false
        val path = pinPath(root, uri) ?: return false
        return writeNotePins(root, readNotePins(root).filter { it != path } + listOfNotNull(path.takeIf { pin }))
    }

    private fun repin(fromUri: String, toUri: String) {
        val root = browseRoot ?: return
        val from = pinPath(root, fromUri) ?: return
        val pins = readNotePins(root)
        if (pins.none { it == from || it.startsWith("$from/") }) return
        val to = pinPath(root, toUri)?.takeIf { !it.startsWith("$SIDECAR_DIR/") }
        val next = pins.mapNotNull { p ->
            when {
                p == from -> to
                p.startsWith("$from/") -> to?.let { it + p.removePrefix(from) }
                else -> p
            }
        }.distinct()
        writeNotePins(root, next)
    }

    fun pinnedEntries(root: String): List<BrowseEntry> {
        val pins = notePins
        if (pins.isEmpty()) return emptyList()
        val tree = android.net.Uri.parse(root)
        val rootId = browseRootDocId(root)
        val colours = HashMap<String, Map<String, Rgba>>()
        val kept = ArrayList<String>()
        val out = ArrayList<BrowseEntry>()
        for (path in pins) {
            val id = "$rootId/$path"
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val entry = runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                        android.provider.DocumentsContract.Document.COLUMN_SIZE,
                        android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    ),
                    null, null, null,
                )?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    val name = c.getString(0) ?: return@use null
                    if (c.getString(1) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR || !com.xnotes.core.util.DocumentKind.isDocument(name)) return@use null
                    val parentId = id.substringBeforeLast('/')
                    val colour = colours.getOrPut(parentId) { sidecarDir(tree, parentId, create = false)?.let { readSidecarColors(tree, it) }.orEmpty() }[name]
                    val modified = if (!c.isNull(3)) c.getLong(3) else 0L
                    BrowseEntry(
                        name, uri.toString(), false, if (!c.isNull(2)) c.getLong(2) else 0L, modified,
                        created = createdStore.get(documentKey(uri.toString())) ?: modified, parentDocId = parentId, color = colour,
                    )
                }
            }.getOrNull() ?: continue
            kept += path
            out += entry
        }
        if (kept.size < pins.size) writeNotePins(root, kept)
        return out
    }

    fun loadColorNames() {
        val root = browseRoot ?: run { colorNames = emptyMap(); return }
        val tree = android.net.Uri.parse(root)
        colorNames = runCatching {
            sidecarDir(tree, browseRootDocId(root), create = false)?.let { readColorNames(tree, it) }
        }.getOrNull().orEmpty()
    }

    fun setColorName(color: Rgba, name: String?): Boolean = runCatching {
        val root = browseRoot ?: return@runCatching false
        val tree = android.net.Uri.parse(root)
        val clear = name.isNullOrBlank()
        val sidecarId = sidecarDir(tree, browseRootDocId(root), create = !clear) ?: return@runCatching clear
        val map = readColorNames(tree, sidecarId).toMutableMap()
        if (clear) map.remove(color) else map[color] = name!!.trim()
        writeSidecarJson(tree, sidecarId, COLOR_NAMES_FILE, org.json.JSONObject().put("version", 1).put(
            "names", org.json.JSONObject().apply { for ((c, n) in map) put(Rgba.toHex(c), n) },
        )).also { if (it) colorNames = map }
    }.getOrDefault(false)

    private fun readColorNames(tree: android.net.Uri, sidecarDocId: String): Map<Rgba, String> {
        val fileId = findChildDocId(tree, sidecarDocId, COLOR_NAMES_FILE, dir = false) ?: return emptyMap()
        val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        val text = runCatching {
            appContext.contentResolver.openInputStream(fileUri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(text).optJSONObject("names") ?: return emptyMap()
            val map = HashMap<Rgba, String>()
            for (k in obj.keys()) {
                val color = Rgba.fromHex(k) ?: continue
                obj.optString(k).trim().takeIf { it.isNotEmpty() }?.let { map[color] = it }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun writeSidecarJson(tree: android.net.Uri, sidecarDocId: String, fileName: String, obj: org.json.JSONObject): Boolean {
        val fileId = findChildDocId(tree, sidecarDocId, fileName, dir = false) ?: run {
            val dirUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, sidecarDocId)
            val made = android.provider.DocumentsContract.createDocument(
                appContext.contentResolver, dirUri, "application/octet-stream", fileName,
            ) ?: return false
            android.provider.DocumentsContract.getDocumentId(made)
        }
        val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        return runCatching {
            appContext.contentResolver.openOutputStream(fileUri, "wt")?.use { it.write(obj.toString().toByteArray(Charsets.UTF_8)) }
            true
        }.getOrDefault(false)
    }

    fun findByColor(treeUri: String, color: Rgba): List<BrowseEntry> {
        val out = ArrayList<BrowseEntry>()
        val seen = HashSet<String>()
        val stack = ArrayDeque<String>().apply { addLast(browseRootDocId(treeUri)) }
        while (stack.isNotEmpty()) {
            val docId = stack.removeLast()
            if (!seen.add(docId)) continue // guard against any cyclic SAF links
            for (e in browseChildren(treeUri, docId)) {
                if (e.color == color) out.add(e)
                if (e.isDir) stack.addLast(browseDocId(e.documentUri))
            }
        }
        return out.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending))
    }

    fun moveItemColor(treeUri: String, parentDocId: String, oldName: String, newName: String): Boolean = runCatching {
        val tree = android.net.Uri.parse(treeUri)
        val sidecarId = findChildDocId(tree, parentDocId, SIDECAR_DIR, dir = true) ?: return@runCatching true
        val map = readSidecarColors(tree, sidecarId).toMutableMap()
        val c = map.remove(oldName) ?: return@runCatching true
        map[newName] = c
        writeSidecarColors(tree, sidecarId, map)
    }.getOrDefault(false)

    fun cachedMeta(entry: BrowseEntry): com.xnotes.platform.DocMetaStore.Meta? =
        docMeta.get(documentKey(entry.documentUri), entry.modified)

    fun docMetaFor(entry: BrowseEntry): com.xnotes.platform.DocMetaStore.Meta? {
        if (entry.isDir) return null
        val kind = DocumentKind.ofName(entry.name) ?: return null
        val key = documentKey(entry.documentUri)
        docMeta.get(key, entry.modified)?.let { return it }
        val meta = if (kind == DocumentKind.SPLIT || kind == DocumentKind.MIND_MAP) {
            com.xnotes.platform.DocMetaStore.Meta(0, false, entry.modified)
        } else if (kind == DocumentKind.CANVAS) {
            val peek = peekFile(entry.documentUri, { canvasCodec.peek(it) }, { canvasCodec.peek(it) }) ?: return null
            peek.created?.let { createdStore.put(key, it) }
            // A canvas has no pages or PDF; the entry just marks it read at this modified time.
            com.xnotes.platform.DocMetaStore.Meta(0, false, entry.modified)
        } else {
            val peek = peekFile(entry.documentUri, { codec.peek(it) }, { codec.peek(it) }) ?: return null
            peek.created?.let { createdStore.put(key, it) }
            com.xnotes.platform.DocMetaStore.Meta(peek.pages, peek.hasPdf, entry.modified)
        }
        return meta.also { docMeta.put(key, it) }
    }

    fun createdOf(entry: BrowseEntry): Long = createdStore.get(documentKey(entry.documentUri)) ?: entry.created

    fun knownPdf(entry: BrowseEntry): Boolean = docMeta.latest(documentKey(entry.documentUri))?.pdf == true

    private fun <T> peekFile(uri: String, viaChannel: (java.nio.channels.FileChannel) -> T?, viaStream: (java.io.InputStream) -> T?): T? {
        val u = android.net.Uri.parse(uri)
        runCatching {
            appContext.contentResolver.openFileDescriptor(u, "r")?.use { pfd -> viaChannel(java.io.FileInputStream(pfd.fileDescriptor).channel) }
        }.getOrNull()?.let { return it }
        return runCatching { appContext.contentResolver.openInputStream(u)?.use { viaStream(it) } }.getOrNull()
    }

    private val folderCounts = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()

    fun folderItemCount(treeUri: String, folder: BrowseEntry): Int {
        folderCounts[folder.documentUri]?.takeIf { it.first == folder.modified && folder.modified > 0 }?.let { return it.second }
        val tree = android.net.Uri.parse(treeUri)
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, browseDocId(folder.documentUri))
        var n = 0
        runCatching {
            appContext.contentResolver.query(
                childrenUri,
                arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME, android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val isDir = c.getString(1) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    if (if (isDir) !name.startsWith(".") else DocumentKind.isDocument(name)) n++
                }
            }
        }
        folderCounts[folder.documentUri] = folder.modified to n
        return n
    }

    fun cachedChildren(treeUri: String, parentDocId: String): List<BrowseEntry>? = browseCache["$treeUri|$parentDocId"]

    fun searchNotes(treeUri: String, startDocId: String, query: String): List<BrowseEntry> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val out = ArrayList<BrowseEntry>()
        val seen = HashSet<String>()
        val stack = ArrayDeque<String>().apply { addLast(startDocId) }
        while (stack.isNotEmpty()) {
            val docId = stack.removeLast()
            if (!seen.add(docId)) continue // guard against any cyclic SAF links
            for (e in browseChildren(treeUri, docId)) {
                if (e.isDir) {
                    stack.addLast(browseDocId(e.documentUri))
                } else {
                    val display = com.xnotes.core.util.DocumentKind.stripSuffix(e.name)
                    if (display.contains(needle, ignoreCase = true)) out.add(e)
                }
            }
        }
        return out.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending))
    }

    private fun trashDir(treeUri: String, create: Boolean): String? {
        val tree = android.net.Uri.parse(treeUri)
        val side = sidecarDir(tree, browseRootDocId(treeUri), create) ?: return null
        findChildDocId(tree, side, TRASH_DIR, dir = true)?.let { return it }
        if (!create) return null
        val made = android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, side),
            android.provider.DocumentsContract.Document.MIME_TYPE_DIR, TRASH_DIR,
        ) ?: return null
        return android.provider.DocumentsContract.getDocumentId(made)
    }

    private fun namesTo(treeUri: String, folderDocId: String): List<String>? {
        if (folderDocId == browseRootDocId(treeUri)) return emptyList()
        val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), folderDocId).toString()
        return folderChain(treeUri, uri)?.map { it.second }
    }

    private fun childRows(tree: android.net.Uri, docId: String): List<Triple<String, String, Boolean>> {
        val out = ArrayList<Triple<String, String, Boolean>>()
        runCatching {
            appContext.contentResolver.query(
                android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId),
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    out.add(Triple(id, c.getString(1) ?: continue, c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR))
                }
            }
        }
        return out
    }

    fun trashEntries(treeUri: String, entries: List<BrowseEntry>): Pair<List<TrashItem>, List<BrowseEntry>> {
        val tree = android.net.Uri.parse(treeUri)
        val resolver = appContext.contentResolver
        val trash = runCatching { trashDir(treeUri, create = true) }.getOrNull() ?: return emptyList<TrashItem>() to entries
        val trashed = ArrayList<TrashItem>()
        val failed = ArrayList<BrowseEntry>()
        val cleared = HashMap<String, HashMap<String, Rgba?>>()
        for (e in entries) {
            val item = runCatching {
                val now = System.currentTimeMillis()
                val wrapper = android.provider.DocumentsContract.createDocument(
                    resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, trash),
                    android.provider.DocumentsContract.Document.MIME_TYPE_DIR, "$now-${java.util.UUID.randomUUID().toString().take(6)}",
                ) ?: return@runCatching null
                val wrapperId = android.provider.DocumentsContract.getDocumentId(wrapper)
                val path = namesTo(treeUri, e.parentDocId).orEmpty()
                val info = org.json.JSONObject()
                    .put("version", 1)
                    .put("name", e.name)
                    .put("path", org.json.JSONArray(path))
                    .put("deleted", java.time.Instant.ofEpochMilli(now).toString())
                    .apply { e.color?.let { put("colour", Rgba.toHex(it)) } }
                val moved = if (writeSidecarJson(tree, wrapperId, TRASH_INFO, info)) {
                    runCatching {
                        android.provider.DocumentsContract.moveDocument(
                            resolver, android.net.Uri.parse(e.documentUri),
                            android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, e.parentDocId), wrapper,
                        )
                    }.getOrNull()
                } else null
                if (moved == null) {
                    runCatching { android.provider.DocumentsContract.deleteDocument(resolver, wrapper) }
                    return@runCatching null
                }
                // The open note stops writing to where it was; what's keyed by its identity follows it in.
                detachIfOpen(e.documentUri)
                onDocumentMoved(e.documentUri, moved.toString())
                dropPinsWithin(moved.toString())
                dropRecentsWithin(moved.toString())
                TrashItem(wrapperId, e.copy(documentUri = moved.toString(), parentDocId = wrapperId), path, now)
            }.getOrNull()
            if (item == null) {
                failed.add(e)
            } else {
                trashed.add(item)
                if (e.color != null) cleared.getOrPut(e.parentDocId) { HashMap() }[e.name] = null
            }
        }
        for ((parent, changes) in cleared) setItemColors(treeUri, parent, changes)
        refreshTrashCount(treeUri)
        return trashed to failed
    }

    fun listTrash(treeUri: String): List<TrashItem> {
        val tree = android.net.Uri.parse(treeUri)
        val trash = trashDir(treeUri, create = false) ?: run { trashCount = 0; return emptyList() }
        val out = ArrayList<TrashItem>()
        for ((wrapperId, wrapperName, isDir) in childRows(tree, trash)) {
            if (!isDir) continue
            val children = childRows(tree, wrapperId)
            val info = children.firstOrNull { !it.third && it.second == TRASH_INFO }?.let { (id, _, _) ->
                runCatching {
                    appContext.contentResolver.openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))
                        ?.use { org.json.JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
                }.getOrNull()
            }
            val (itemId, itemName, itemIsDir) = children.firstOrNull { it.third || it.second != TRASH_INFO } ?: run {
                runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, wrapperId)) }
                continue
            }
            val itemUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, itemId).toString()
            val stamp = stampOf(itemUri)
            val deleted = info?.optString("deleted")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: wrapperName.substringBefore('-').toLongOrNull() ?: 0L
            val path = info?.optJSONArray("path")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifEmpty { null } } }.orEmpty()
            val entry = BrowseEntry(
                name = itemName, documentUri = itemUri, isDir = itemIsDir,
                size = stamp?.size?.coerceAtLeast(0) ?: 0, modified = stamp?.modified?.coerceAtLeast(0) ?: 0,
                created = createdStore.get(documentKey(itemUri)) ?: 0, parentDocId = wrapperId,
                color = info?.optString("colour")?.let { Rgba.fromHex(it) },
            )
            out.add(TrashItem(wrapperId, entry, path, deleted))
        }
        trashCount = out.size
        return out.sortedByDescending { it.deleted }
    }

    fun refreshTrashCount(treeUri: String) {
        val trash = trashDir(treeUri, create = false)
        trashCount = if (trash == null) 0 else childRows(android.net.Uri.parse(treeUri), trash).count { it.third }
    }

    fun restoreTrash(treeUri: String, item: TrashItem): Boolean = runCatching {
        val tree = android.net.Uri.parse(treeUri)
        val resolver = appContext.contentResolver
        val rootId = browseRootDocId(treeUri)
        val dest = item.path.fold<String, String?>(rootId) { at, name -> at?.let { findChildDocId(tree, it, name, dir = true) } } ?: rootId
        var uri = android.net.Uri.parse(item.entry.documentUri)
        var name = item.entry.name
        val taken = childRows(tree, dest).mapTo(HashSet()) { it.second.lowercase() }
        if (name.lowercase() in taken) {
            name = freeName(name, taken, splitExtension = !item.entry.isDir)
            uri = android.provider.DocumentsContract.renameDocument(resolver, uri, name) ?: return@runCatching false
        }
        val moved = android.provider.DocumentsContract.moveDocument(
            resolver, uri, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, item.wrapperDocId),
            android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, dest),
        ) ?: return@runCatching false
        onDocumentMoved(item.entry.documentUri, moved.toString(), name.takeIf { it != item.entry.name })
        item.entry.color?.let { setItemColor(treeUri, dest, name, it) }
        runCatching { android.provider.DocumentsContract.deleteDocument(resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, item.wrapperDocId)) }
        refreshTrashCount(treeUri)
        true
    }.getOrDefault(false)

    private fun freeName(name: String, taken: Set<String>, splitExtension: Boolean): String {
        val dot = if (splitExtension) name.lastIndexOf('.') else -1
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        var candidate = "$stem ($n)$ext"
        while (candidate.lowercase() in taken) candidate = "$stem (${++n})$ext"
        return candidate
    }

    fun undoTrash(treeUri: String, items: List<TrashItem>) {
        autosaveScope.launch {
            withContext(Dispatchers.IO) { items.forEach { restoreTrash(treeUri, it) } }
            notifyTreeChanged()
        }
    }

    fun deleteTrash(treeUri: String, item: TrashItem, recount: Boolean = true): Boolean = runCatching {
        val wrapper = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), item.wrapperDocId)
        val ok = android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, wrapper)
        if (ok) purgeDeleted(item.entry.documentUri)
        if (recount) refreshTrashCount(treeUri)
        ok
    }.getOrDefault(false)

    fun emptyTrash(treeUri: String): Int {
        val gone = listTrash(treeUri).count { deleteTrash(treeUri, it, recount = false) }
        refreshTrashCount(treeUri)
        return gone
    }

    fun purgeExpiredTrash(treeUri: String, days: Int) {
        if (days <= 0) { refreshTrashCount(treeUri); return }
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        listTrash(treeUri).filter { it.deleted in 1 until cutoff }.forEach { deleteTrash(treeUri, it, recount = false) }
        refreshTrashCount(treeUri)
    }

    fun filesUnder(treeUri: String, startDocId: String, recursive: Boolean): TreeFiles {
        val tree = android.net.Uri.parse(treeUri)
        val files = ArrayList<BrowseEntry>()
        val names = HashMap<String, String>()
        queryDisplayName(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, startDocId))?.let { names[startDocId] = it }
        val seen = HashSet<String>()
        val stack = ArrayDeque<String>().apply { addLast(startDocId) }
        while (stack.isNotEmpty()) {
            val docId = stack.removeLast()
            if (!seen.add(docId)) continue // guard against any cyclic SAF links
            for (e in browseChildren(treeUri, docId)) {
                if (!e.isDir) files.add(e)
                else if (recursive) {
                    val id = browseDocId(e.documentUri)
                    names[id] = e.name
                    stack.addLast(id)
                }
            }
        }
        return TreeFiles(files, names)
    }

    fun isSameDocument(a: String, b: String): Boolean = documentKey(a) == documentKey(b)

    fun prewarmBackstage() {
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    browseRoot?.let { root ->
                        browseRootName(root)
                        browseChildren(root, browseRootDocId(root))
                    }
                }
            }
        }
    }

    private fun <T> withStoredNativeSource(srcUri:String,kind:DocumentKind,checkActive:()->Unit,
                                          action:(java.io.File,com.xnotes.format.BundleIdentity,java.io.File?)->T):T {
        checkActive()
        val local = notebookStorage.ownedFile(srcUri)
        val source = local ?: java.io.File.createTempFile("export-source-", kind.suffix, saveTmpDir)
        try {
            if (local == null) notebookStorage.openInput(srcUri).use { input ->
                source.outputStream().use { com.xnotes.format.cancellableInput(input) { checkActive(); false }.copyTo(it) }
            }
            java.util.zip.ZipFile(source).use { zip ->
                val format = zip.getInputStream(requireNotNull(zip.getEntry("manifest.json"))).use {
                    com.xnotes.format.bundleFormat(it) { checkActive(); false }
                }
                require((format == "xnote") == (kind == DocumentKind.NOTE))
            }
            val header = com.xnotes.format.BundleHeader.read(source) { checkActive(); false }
            val identity = header.identity ?: com.xnotes.format.BundleIdentity()
            if (notebookStorage.registry.expectationForId(identity.documentId).requiresPages) require(header.anchors != null)
            val id = identity.pdfResource?.takeIf { identity.externalPdf }
            val resources = notebookStorage.pdfResources
            return resources.holdResolved(setOfNotNull(id), checkActive).use {
                action(source, identity, id?.let(resources::resolve))
            }
        } finally { if (local == null) source.delete() }
    }

    fun copyFileTo(srcUri:String,out:OutputStream,newIdentity:Boolean=false) {
        val kind=DocumentKind.ofName(queryDisplayName(android.net.Uri.parse(srcUri)).orEmpty())
        if(kind==DocumentKind.MIND_MAP || kind==DocumentKind.SPLIT) {
            checkNotNull(appContext.contentResolver.openInputStream(android.net.Uri.parse(srcUri))).use {it.copyTo(out)}
            return
        }
        require(kind==DocumentKind.NOTE || kind==DocumentKind.CANVAS) {"Unsupported stored document"}
        withStoredNativeSource(srcUri,kind,{}) {snapshot,original,pdf->
            val identity=if(newIdentity) original.copy(documentId=java.util.UUID.randomUUID().toString()) else original
            com.xnotes.format.BundlePdf.write(snapshot,out,identity,pdf,external=false)
        }
    }

    internal suspend fun copyStoredFileTo(srcUri:String,destinationUri:String,name:String?):Boolean {
        val caller=kotlinx.coroutines.currentCoroutineContext()
        val result=withContext(Dispatchers.IO) {
            val working=kotlinx.coroutines.currentCoroutineContext()
            val checkActive={caller.ensureActive();working.ensureActive()}
            var candidate:java.io.File?=null
            checkActive()
            val sourceName=queryDisplayName(android.net.Uri.parse(srcUri)).orEmpty()
            val displayName=name ?: queryDisplayName(android.net.Uri.parse(destinationUri)) ?: sourceName
            try {
                checkActive()
                require(notebookStorage.registry.locationKey(srcUri)!=notebookStorage.registry.locationKey(destinationUri)) {"Copy destination is the source"}
                val kind=DocumentKind.ofName(sourceName)
                require(kind==DocumentKind.NOTE || kind==DocumentKind.CANVAS) {"Unsupported stored document"}
                val creation=java.util.UUID.randomUUID().toString()

                withStoredNativeSource(srcUri,kind,checkActive) {snapshot,identity,pdf->
                    val file=java.io.File.createTempFile("stored-copy-",kind.suffix,saveTmpDir).also {candidate=it}
                    java.io.FileOutputStream(file).use {output->
                        val sink=object:java.io.FilterOutputStream(output) {
                            override fun write(bytes:ByteArray,offset:Int,length:Int)=output.write(bytes,offset,length)
                            override fun close() {flush()}
                        }
                        com.xnotes.format.BundlePdf.write(snapshot,sink,identity.copy(documentId=creation),pdf,external=false) {checkActive();false}
                        output.fd.sync()
                    }
                    checkActive();notebookStorage.writeNewBundle(destinationUri,file,creation,kind.extension,displayName,checkActive)
                }
                CreatedNoteWrite()
            } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
            catch(error:Exception) {
                CreatedNoteWrite(error)
            } finally {candidate?.delete()}
        }
        return withContext(Dispatchers.Main) {
            if(result.error==null) {invalidateThumb(destinationUri);true}
            else {
                message=if(isNativeSaveRejection(result.error)) result.error.message ?: appContext.getString(R.string.err_save_copy)
                    else appContext.getString(R.string.err_save_copy)
                false
            }
        }
    }

    fun exportFileToPdf(
        srcUri: String,
        out: OutputStream,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ) {
        val name = queryDisplayName(android.net.Uri.parse(srcUri)).orEmpty()
        val title = com.xnotes.core.util.Paths.stem(name)
        require(DocumentKind.ofName(name) in listOf(DocumentKind.NOTE,DocumentKind.CANVAS))
        if (com.xnotes.core.util.DocumentKind.ofName(name) == com.xnotes.core.util.DocumentKind.CANVAS) {
            exportCanvasFileToPdf(srcUri, out, onProgress, isCancelled, title)
            return
        }
        val doc = appContext.contentResolver.openInputStream(android.net.Uri.parse(srcUri))?.use { codec.read(it, pdfDir, imageDir) } ?: return
        val src = doc.pdfFile?.let { com.xnotes.platform.PdfSource.create(it) }
        try {
            com.xnotes.platform.PdfExporter.export(
                appContext, doc, src, out,
                { exportPaper(doc, it) },
                { page, r -> paintExportRuling(doc, page, r) },
                onProgress, isCancelled,
                flow = flowExportHooks(doc),
                title = title.ifEmpty { doc.title },
                headingBookmarks = settings.prefs.pdfHeadingBookmarks,
            )
        } finally {
            src?.close()
            doc.pdfFile?.takeUnless { com.xnotes.storage.PdfResources.get(appContext).isOwned(it) }?.delete() // transient doc loaded just for export; drop its extracts
            deleteImageTemps(doc)
        }
    }

    private fun exportCanvasFileToPdf(
        srcUri: String,
        out: OutputStream,
        onProgress: (Int, Int) -> Unit,
        isCancelled: () -> Boolean,
        title: String,
    ) {
        val doc = appContext.contentResolver.openInputStream(android.net.Uri.parse(srcUri))
            ?.use { canvasCodec.read(it, imageDir) } ?: return
        try {
            com.xnotes.platform.CanvasPdfExporter.export(
                appContext, doc, out,
                doc.background.paperColor ?: state.palette.paper,
                onProgress, isCancelled,
                title = title.ifEmpty { doc.title },
            )
        } finally {
            deleteCanvasImageTemps(doc) // transient doc loaded just for export; drop its extracts
        }
    }

    suspend fun exportPdfsAsync(treeUri: String, picked: List<BrowseEntry>, dest: String): com.xnotes.platform.PdfBatch.Result {
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        batchCancel = cancel
        batchExport = lonePdf(picked)?.let { com.xnotes.platform.PdfBatch.Progress(0, 1, it.name, 0, 0) }
            ?: com.xnotes.platform.PdfBatch.Progress.GATHERING
        try {
            return batchLock.withLock {
                withContext(Dispatchers.IO) {
                    val job = coroutineContext[kotlinx.coroutines.Job]
                    val stop = { cancel.get() || job?.isActive == false }
                    // Under the flag's lock, so a tick racing the dialog's Cancel can't bring the dialog back.
                    val batch = com.xnotes.platform.PdfBatch(batchDir, ::exportFileToPdf, stop) { p -> synchronized(cancel) { if (!cancel.get()) batchExport = p } }
                    val target = exportDestination(dest)
                    val lone = lonePdf(picked)
                    if (lone != null) {
                        batch.single(lone.documentUri, lone.name, target)
                    } else {
                        batch.zip(com.xnotes.core.util.ExportZip.plan(picked.map { exportNode(treeUri, it, stop) }), target)
                    }
                }
            }
        } finally {
            if (batchCancel === cancel) {
                batchCancel = null
                batchExport = null
            }
        }
    }

    fun cancelBatchExport() {
        val cancel = batchCancel ?: run { batchExport = null; return }
        synchronized(cancel) {
            cancel.set(true)
            batchExport = null
        }
    }

    private fun exportNode(treeUri: String, e: BrowseEntry, stop: () -> Boolean, seen: MutableSet<String> = HashSet()): com.xnotes.core.util.ExportZip.Node {
        val key = documentKey(e.documentUri)
        val children = if (e.isDir && seen.add(key) && !stop()) {
            runCatching { browseChildren(treeUri, browseDocId(e.documentUri)) }.getOrDefault(emptyList())
                .filter { it.isDir || it.storedDocument }
                .map { exportNode(treeUri, it, stop, seen) }
        } else {
            emptyList()
        }
        return com.xnotes.core.util.ExportZip.Node(e.name, key, e.documentUri, e.isDir, children)
    }

    private fun exportDestination(uri: String) = object : com.xnotes.platform.PdfBatch.Destination {
        private val u = android.net.Uri.parse(uri)
        private val resolver = appContext.contentResolver

        // The picker can hand back an existing file the user chose to overwrite; untouched, it stays as it was.
        private val existed = runCatching {
            resolver.query(u, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> c.moveToFirst() && c.getLong(0) > 0 }
        }.getOrNull() == true
        private var opened = false

        override fun open(): OutputStream {
            opened = true
            return resolver.openOutputStream(u) ?: throw java.io.FileNotFoundException(uri)
        }

        override fun discard() {
            if (existed && !opened) return
            val gone = runCatching { android.provider.DocumentsContract.deleteDocument(resolver, u) }.getOrDefault(false)
            if (!gone) runCatching { resolver.openOutputStream(u, "wt")?.close() }
        }
    }

    private fun replaceDocument(doc: Document) {
        invalidateNativeOpen();retireNoteEditSource()
        if (canvasOpen) {
            retireCanvasEditSource()
            infinite.commitText()
            AudioRecording.stopFor(infinite)
            AudioPlayback.closeFor(infinite)
            canvasDebounceJob?.cancel()
            canvasAutosaveUri = null
            canvasOpen = false
        }
        leaveSharedDocument()
        AudioRecording.stopFor(this) // closing the note places its recording
        AudioPlayback.closeFor(this)
        endReadOnly()
        saveViewState() // remember the outgoing folder note's view before switching away
        noteDebounceJob?.cancel()
        autosaveUri = null
        savedAssets = null
        flowText.endSession()
        // File readouts belong to the outgoing note; a file-backed open re-sets them after the swap.
        state.lastOpenCompacted = doc.compactedOnLoad
        state.openFileBytes = -1L
        state.lastSaveBytes = -1L
        controller.commitTextEdit()
        controller.clearSelection()
        controller.resetGestureState() // drop the outgoing note's fling/elastic so it can't bleed in
        clearPageSelection()
        state.document = doc
        rebuildPdfSource()
        adoptOpenPdf(doc) // outgoing note's PDF source is now closed; delete its temp file
        history.clear()
        state.invalidateAllCaches()
        state.relayout()
        installInitialView(doc.path) // this note's remembered view, or fit width — never the last note's
        refreshContent()
        view.requestRender()
        noteOpen = true
        sessionModelAdopted()
        recoverRecordings(fromSession = false)
    }

    fun selectTool(t: Tool) {
        proPenInput.selected(t)
        // The markup tool marks a PDF's text: a note without one gets Pan, and the next with one gets it back.
        markupResting = t == Tool.MARKUP && !hasPdf
        val armed = if (markupResting) Tool.PAN else t
        controller.setTool(armed)
        tool = armed
    }

    private fun dispatchTapGesture(action: String) = when {
        action == "hide_tabs" -> tabs.toggleHidden()
        action == "debug" -> if (canvasOpen) infinite.toggleDebug() else view.toggleDebug()
        // The pen's taps arrive here whichever surface is up; a canvas on top must not edit the note under it.
        canvasOpen -> infinite.dispatchTapGesture(action)
        readOnly -> Unit
        action == "undo" -> undo()
        action == "redo" -> redo()
        action == "toggle_pan" -> toggleTool(Tool.PAN)
        action == "toggle_eraser" -> toggleTool(Tool.ERASER)
        action == "toggle_lasso" -> toggleTool(Tool.LASSO)
        action == "toggle_previous" -> toggleToPreviousTool()
        else -> Unit
    }

    private fun toggleTool(target: Tool) {
        if (controller.tool == target) controller.previousTool?.let { selectTool(it) }
        else selectTool(target)
    }

    private fun toggleToPreviousTool() {
        controller.previousTool?.let { selectTool(it) }
    }

    private fun useSwatchesFor(dark: Boolean) {
        if (dark == swatchesDark) return
        otherSwatches = toolbarColors.also { toolbarColors = otherSwatches }
        swatchesDark = dark
        controller.inkColor = toolbarInk()
        infiniteOrNull?.adoptSwatches(toolbarColors)
    }

    private fun toolbarInk(): Rgba = toolbarColors[activeColorIndex.coerceIn(0, toolbarColors.lastIndex)]

    fun pickColor(index: Int) {
        activeColorIndex = index
        // pickInk also recolours the active text box (editing or selected), so the 5 toolbar
        // swatches double as the text colour control.
        controller.pickInk(toolbarColors[index.coerceIn(0, toolbarColors.lastIndex)])
        refreshTextBar()
    }

    override fun setSwatchColor(index: Int, color: Rgba) {
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        pickColor(index)
    }

    override fun recolorSwatch(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        if (index == activeColorIndex) controller.inkColor = color
    }

    override val hostToolbarColorCount: Int get() = toolbarColorCount

    override fun rememberSwatchColor(index: Int) {
        toolbarColors.getOrNull(index)?.let { settings = settings.rememberColor(it) }
    }

    private val colorDropper = ColorDropper(object : DropSurface {
        override fun beginDrop() {
            controller.escape()
        }

        override fun spotAt(view: Pt): DropSpot? {
            if (view.x < 0.0 || view.y < 0.0 || view.x >= state.viewportW || view.y >= state.viewportH) return null
            val content = state.viewportToContent(view)
            val pi = state.drawablePageRange().firstOrNull { state.pageRects.getOrNull(it)?.contains(content) == true } ?: return null
            val page = state.document.pages[pi]
            val grid = FillGrid.fitting(state.footprint(page), DROP_CELLS_PER_PX, DROP_CELL_BUDGET)
            return DropSpot(
                frame = pi,
                key = page,
                at = state.toPageSpace(pi, content),
                items = page.items.toList(),
                grid = grid,
                reach = DROP_REACH_DP * state.devicePxPerDp / state.zoom,
                smallHole = (dropSmallHolePx() / state.zoom * grid.scale).toInt(),
            )
        }

        override fun applyDrop(spot: DropSpot, action: DropAction, color: Rgba) = applyColorDrop(spot, action, color)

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
        val page = state.document.pages.getOrNull(frame) ?: return
        val pr = state.pageRects.getOrNull(frame) ?: return
        val o = state.origin()
        r.translate(o.x, o.y)
        r.scale(state.zoom, state.zoom)
        r.translate(pr.left, pr.top)
        state.applyPageTransform(r, page)
    }

    private fun dropSmallHolePx(): Double = DROP_SMALL_HOLE_MM / 25.4 * appContext.resources.displayMetrics.xdpi

    private fun applyColorDrop(spot: DropSpot, action: DropAction, color: Rgba) {
        val page = state.document.pages.getOrNull(spot.frame)?.takeIf { it === spot.key } ?: return
        fun onPage(item: CanvasItem) = page.items.any { it === item }
        val command: Command = when (action) {
            is DropAction.Recolour -> {
                val item = action.item.takeIf(::onPage) ?: return
                if (item is TextItem) {
                    // A colour dropped on a box becomes its base text colour, which undo hands back as it was.
                    val before = com.xnotes.core.history.BoxBase.of(item)
                    com.xnotes.core.history.BoxEdit(item, com.xnotes.core.history.RebaseBox(item, before, before.copy(color = color)))
                } else {
                    val before = DrawStyle.of(item) ?: return
                    RestyleItems(listOf(RestyleItems.Entry(item, before, before.copy(color = color))))
                }
            }
            is DropAction.FillShape -> RefillShapes(listOf(ColorDrop.refill(action.shape.takeIf(::onPage) ?: return, color)))
            is DropAction.Refill -> RefillShapes(listOf(ColorDrop.refill(action.fill.takeIf(::onPage) ?: return, color)))
            is DropAction.AddFill -> {
                val gone = action.replaced.filter(::onPage)
                val after = page.items.filter { item -> gone.none { it === item } }
                val at = action.above?.let { a -> after.indexOfFirst { it === a } + 1 }?.takeIf { it > 0 } ?: PageLayers.underText(after)
                val insert = InsertItem(page, action.fill, at)
                if (gone.isEmpty()) insert else CompositeCommand(listOf(EraseItems(gone.map { page to it }), insert))
            }
            DropAction.NotClosed -> {
                say(appContext.getString(R.string.colour_drop_not_closed))
                return
            }
            DropAction.None -> return
        }
        command.redo()
        history.push(command)
        afterHistory(state.document.pages, null, regions = touchedRegions(command))
    }

    fun setShapeKind(kind: com.xnotes.core.shapes.ShapeKind) {
        shapeConfig = shapeConfig.choose(com.xnotes.core.shapes.ShapePresets.forKind(kind))
        controller.shapeConfig = shapeConfig
    }

    override fun updateShapeConfig(config: ShapeConfig) {
        shapeConfig = config
        controller.shapeConfig = config
    }

    override fun toolConfig(tool: Tool): com.xnotes.core.tools.ToolConfig = controller.configFor(tool)

    override val hostShapeConfig: ShapeConfig get() = shapeConfig
    override val hostToolbarColors: List<Rgba> get() = toolbarColors
    override val hostActiveColorIndex: Int get() = activeColorIndex
    override val hostRecentColors: List<Rgba> get() = recentColors
    override val hostHasPdf: Boolean get() = hasPdf
    override val hostPaperColor: Rgba get() = currentPage?.let { state.paperColor(it) } ?: state.palette.paper
    override val hostZoom: Double get() = state.zoom

    override fun updateToolConfig(tool: Tool, config: com.xnotes.core.tools.ToolConfig) {
        controller.setToolConfig(tool, config.copy(rgba = controller.inkColor))
    }

    val recentColors: List<Rgba> get() = recentsWith(settings.recentColors, toolbarColors)

    var layerVersion by mutableStateOf(0)
        private set

    fun editLayers(page: Page, change: () -> Unit): Boolean {
        if (!beginLayerChange(page)) return false
        history.push(com.xnotes.core.history.EditLayers.capture(page, change))
        layersChanged(page)
        afterHistory(state.document.pages.toList(), null, null, layerPage = page)
        return true
    }

    fun editLayerStack(page: Page, change: () -> Unit): Boolean {
        if (!beginLayerChange(page)) return false
        history.push(com.xnotes.core.history.EditLayers.captureStack(page.layers, page, change))
        layersChanged(page)
        repaintLayerPage(page)
        return true
    }

    fun selectLayer(page: Page, id: String): Boolean {
        if (page.layers.activeId == id || page.layers.entries.none { it.id == id }) return false
        if (!beginLayerChange(page)) return false
        page.layers.select(id)
        // The current layer is written with the next real edit: a tap alone does not start a save.
        layersChanged(page, save = false)
        return true
    }

    private fun beginLayerChange(page: Page): Boolean {
        if (!controller.layerGestureIdle || sharedPeer()?.controller?.layerGestureIdle == false || state.document.pages.none { it === page }) return false
        controller.commitTextEdit()
        flowText.flushBurst()
        return true
    }

    private fun layersChanged(page: Page, save: Boolean = true) {
        val peer = sharedPeer()
        for (editor in listOfNotNull(this, peer)) {
            editor.controller.clearSelection()
            editor.controller.frontInk?.layersChanged()
            editor.layerVersion++
            editor.view.requestRender()
        }
        canUndo = history.canUndo
        canRedo = history.canRedo
        peer?.let { it.canUndo = history.canUndo; it.canRedo = history.canRedo }
        if (!save) return
        state.document.dirty = true
        dirty = true
        peer?.dirty = true
        contentTransactionChanged()
        if (autosaveUri != null) scheduleAutosave()
    }

    private fun repaintLayerPage(page: Page, stackOnly: Boolean = true) {
        for (editor in listOfNotNull(this, sharedPeer())) {
            if (stackOnly) editor.state.layerStackChanged(page) else editor.state.refreshInk(listOf(page))
            editor.forgetPageThumbnail(page)
            editor.view.requestRender()
        }
    }

    private fun forgetPageThumbnail(page: Page) {
        synchronized(pageThumbs) { pageThumbs.remove(page) }
        pdfThumbTick++
    }

    fun moveSelectionToLayer(page: Page, id: String) = editLayers(page) {
        require(page.layers.entries.any { it.id == id && it.visible && !it.locked })
        controller.layerSelection(page).forEach { it.layerId = id }
    }

    fun undo() {
        finishTablePreviews()
        sharedPeer()?.finishTablePreviews()
        controller.finishSelectionPreviews()
        sharedPeer()?.controller?.finishSelectionPreviews()
        flowText.flushPendingEdits() // the open edit is the first thing Ctrl+Z takes back
        if (controller.isEditingLabel) controller.commitTextEdit() // and so is a label being typed
        val command = history.nextUndo
        val pagesBefore = state.document.pages.toList()
        val viewed = viewedPage()
        val was = touchedRegions(command)
        history.undo()
        finishUndoRedo(command, pagesBefore, viewed, was)
    }

    fun redo() {
        finishTablePreviews()
        sharedPeer()?.finishTablePreviews()
        controller.finishSelectionPreviews()
        sharedPeer()?.controller?.finishSelectionPreviews()
        flowText.flushPendingEdits()
        if (controller.isEditingLabel) controller.commitTextEdit()
        val command = history.nextRedo
        val pagesBefore = state.document.pages.toList()
        val viewed = viewedPage()
        val was = touchedRegions(command)
        history.redo()
        finishUndoRedo(command, pagesBefore, viewed, was)
    }

    private fun finishUndoRedo(
        command: Command?, pagesBefore: List<Page>, viewed: Pair<Page, Rect>?, was: List<Pair<Page, Rect>>?,
    ) {
        val layerEdit = command as? com.xnotes.core.history.EditLayers
        val page = layerEdit?.page
        if (page != null) {
            layersChanged(page)
            if (layerEdit.stackOnly) {
                repaintLayerPage(page)
                return
            }
        }
        bakeMarkups(command)
        afterHistory(pagesBefore, viewed, spanning(was, touchedRegions(command)), command?.reshaped().orEmpty(), page)
    }

    fun applyMarkupEdit(command: Command) {
        command.redo()
        history.push(command)
        bakeMarkups(command)
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    private fun bakeMarkups(command: Command?) {
        val touched = command?.touchedMarkups().orEmpty()
        for (page in touched.map { it.first }.distinct()) {
            val now = page.markups
            val added = touched.filter { (p, m) -> p === page && now.any { it === m } }.map { it.second }
            state.rebakeBackground(page, added)
        }
    }

    private fun touchedRegions(command: Command?): List<Pair<Page, Rect>>? {
        if (command == null) return emptyList()
        return command.touched(itemPageLocator())?.map { (page, item) -> page to item.paintBounds() }
    }

    private fun spanning(
        before: List<Pair<Page, Rect>>?,
        after: List<Pair<Page, Rect>>?,
    ): List<Pair<Page, Rect>>? = if (before == null || after == null) null else before + after

    private fun itemPageLocator(): (CanvasItem) -> Page? {
        var index: HashMap<CanvasItem, Page>? = null
        return { item ->
            val built = index ?: HashMap<CanvasItem, Page>().also { map ->
                for (page in state.document.pages) for (it in page.items) map[it] = page
                index = map
            }
            built[item]
        }
    }

    private fun afterHistory(
        pagesBefore: List<Page>,
        viewed: Pair<Page, Rect>?,
        regions: List<Pair<Page, Rect>>?,
        reshaped: List<Page> = emptyList(),
        layerPage: Page? = null,
    ) {
        controller.clearSelection()
        val pages = state.document.pages
        if (reshaped.isNotEmpty()) {
            for (page in reshaped) {
                state.invalidatePage(page)
                state.invalidateBackground(page)
            }
            state.invalidatePageGeometry()
            state.relayout()
            republishFlow(invalidate = true)
        }
        if (pages != pagesBefore) {
            state.relayout() // page add/remove/move shifts layout; page-keyed caches survive
            bookmarkVersion++ // bookmarks went with their pages
            // Only the order changed: the page in view stays put.
            if (pages.size == pagesBefore.size) viewed?.let { (page, was) -> state.keepPageInPlace(page, was) }
        }
        // The in-place repaint below reads the published flow snapshot: republish it first
        // so an undone/redone flow edit repaints at its post-history layout.
        republishFlowIfStale()
        // Repair the ink caches rather than dropping them — dropping blanked every visible page to
        // bare paper for a frame (the undo/redo flicker). Only the page commands change the page
        // list, so relayout (which re-renders the sharp viewport) is gated on that. A command that
        // named its regions repairs just those, here and now; one that couldn't hands every cached
        // page to the cache thread instead, because repainting them all inline is a stall long
        // enough to time out input on a dense note.
        when {
            // A layer edit changes one page as a whole: rebuild that page off-thread, in both panes.
            layerPage != null -> { repaintLayerPage(layerPage, stackOnly = false); regions?.let(state::repairInkRegions) }
            regions == null -> state.refreshAllInk()
            else -> state.repairInkRegions(regions)
        }
        controller.dropTypingIfGone() // undo took the box being typed in off its page
        if (flowText.active) flowInput.reconcile() // undone/redone text must reach the IME mirror
        state.document.dirty = true
        state.clampScroll()
        sharedInkRegions = if (layerPage != null) regions.orEmpty() else regions
        refreshContent()
        view.requestRender()
    }

    private fun afterView() {
        refreshView()
        view.requestRender()
    }

    fun zoomIn() { state.zoomByStep(true); afterView() }
    fun zoomOut() { state.zoomByStep(false); afterView() }
    fun fitWidth() { state.fitWidth(); afterView() }
    fun fitHeight() { state.fitHeight(); afterView() }
    fun fitPage() { state.fitPage(); afterView() }
    fun prevPage() { state.goToPage(state.prevPageIndex(state.currentPageIndex())); afterView() }
    fun nextPage() { state.goToPage(state.nextPageIndex(state.currentPageIndex())); afterView() }
    fun goToPage(index: Int) { state.goToPage(index); afterView() }

    override fun toggleZoomLock() {
        installZoomLock(!zoomLocked)
        presentationChanged()
    }

    fun toggleRuler() {
        controller.toggleRuler()
        rulerVisible = controller.rulerVisible()
    }

    fun toggleWand() {
        controller.toggleWand()
        wandEnabled = controller.wandEnabled()
    }

    override fun setAllTapePeeled(peeled: Boolean) = controller.setAllTapePeeled(peeled)

    private fun flowStart(doc: Document): Int = if (doc.pages.size > 1 && doc.pages[0].cover) 1 else 0

    private fun insertBlankPageAt(index: Int, refIndex: Int): Int {
        val pages = state.document.pages
        val ref = pages.getOrNull(refIndex) ?: pages.getOrNull(index) ?: pages.lastOrNull()
        val (w, h) = state.document.blankPageSize(ref)
        val at = index.coerceIn(0, pages.size)
        val page = Page(w, h)
        controller.clearSelection() // inserting shifts later page indices; drop any stale item selection
        history.push(AddPage(state.document, page, at).also { it.redo() })
        bookmarkVersion++
        state.document.dirty = true
        state.relayout()
        refreshContent()
        view.requestRender()
        return at
    }

    val hasCover: Boolean get() = state.document.pages.firstOrNull()?.cover == true

    val coverStyle: PageStyle? get() = state.document.pages.firstOrNull()?.takeIf { it.cover }?.style

    val currentPageIsCover: Boolean get() = state.document.pages.getOrNull(state.currentPageIndex())?.cover == true

    val firstPageMm: Pair<Double, Double>
        get() {
            val p = state.document.pages.firstOrNull() ?: return 210.0 to 297.0
            val k = 25.4 / state.document.dpi
            return p.width * k to p.height * k
        }

    fun setCover(style: PageStyle) {
        val pages = state.document.pages
        TemplateLibrary.embed(state.document, style.template, imageDir)
        val current = pages.firstOrNull()?.takeIf { it.cover }
        if (current != null) {
            val prev = current.style
            if (prev == style) return
            current.style = style
            applyStyleChange(prev, style, listOf(current))
            return
        }
        val ref = pages.firstOrNull()
        val (w, h) = if (ref != null) ref.width to ref.height else PageSize.A4.pixels(Orientation.PORTRAIT, state.document.dpi)
        // The cover's design runs to the paper's edge, whatever margins the pages have.
        val page = Page(w, h, style = style, margins = PageMargins(0.0, 0.0, 0.0, 0.0)).also { it.cover = true }
        controller.clearSelection()
        history.push(AddPage(state.document, page, 0).also { it.redo() })
        afterPageEdit()
        goToPage(0)
    }

    fun removeCover() {
        if (hasCover) deletePages(listOf(0))
    }

    private fun afterPageEdit() {
        controller.clearSelection()
        bookmarkVersion++
        state.document.dirty = true
        state.relayout()
        state.clampScroll()
        refreshContent()
        view.requestRender()
    }

    fun addPage() {
        val current = state.currentPageIndex()
        val at = insertBlankPageAt(current + 1, current)
        goToPage(at)
    }

    fun addPageAtEnd() {
        insertBlankPageAt(state.document.pages.size, state.document.pages.lastIndex)
    }

    fun deleteCurrentPage() {
        if (state.document.pages.size <= 1) {
            message = appContext.getString(R.string.err_keep_one_page)
            return
        }
        val index = state.currentPageIndex()
        val page = state.document.pages[index]
        history.push(DeletePage(state.document, page, index).also { it.redo() })
        bookmarkVersion++
        state.document.dirty = true
        state.invalidatePage(page)
        state.relayout()
        refreshContent()
        view.requestRender()
    }

    fun insertPageAfter(index: Int) {
        goToPage(insertBlankPageAt(index + 1, index))
    }

    private class JoinedPdf(val file: java.io.File, val first: Int, val sizes: FloatArray)

    suspend fun insertPdfAfter(index: Int, uri: String) {
        val doc = state.document
        val base = doc.pdfFile
        val baseSource = pdfSource
        importCancelled.set(false)
        importing = true
        val joined = try {
            withContext(Dispatchers.IO) { joinPdf(uri, base, baseSource) }
        } finally {
            importing = false
        }
        if (joined == null || importCancelled.get() || state.document !== doc || doc.pdfFile != base) {
            joined?.file?.delete()
            if (joined == null && !importCancelled.get()) {
                val password = lastImportError == com.xnotes.platform.PdfOpenError.PASSWORD
                message = appContext.getString(if (password) R.string.err_pdf_password else R.string.err_insert_pdf)
            }
            return
        }
        doc.pdfFile = joined.file
        adoptOpenPdf(doc)
        rebuildPdfSource()
        val pages = com.xnotes.platform.PdfImporter.pages(joined.sizes, joined.first, doc.dpi, doc.pages.getOrNull(index))
        val at = (index + 1).coerceIn(0, doc.pages.size)
        val cmds = pages.mapIndexed { i, page -> AddPage(doc, page, at + i).also { it.redo() } }
        history.push(CompositeCommand(cmds))
        afterPageEdit()
        goToPage(at)
    }

    private fun joinPdf(uri: String, base: java.io.File?, baseSource: com.xnotes.platform.PdfSource?): JoinedPdf? {
        lastImportError = null
        val staged = runCatching {
            appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.let { stageImport(it) }
        }.getOrNull() ?: return null
        val extra = com.xnotes.platform.PdfSource.open(staged)
        val sizes = extra.allPageSizePoints()?.takeIf { it.isNotEmpty() }
        lastImportError = extra.openError
        extra.close()
        if (sizes == null) {
            staged.delete()
            return null
        }
        if (base == null) return JoinedPdf(staged, 0, sizes) // a plain note takes the PDF as it is
        try {
            return joinFile(staged, sizes, base, baseSource)
        } finally {
            staged.delete()
        }
    }

    private fun joinFile(extra: java.io.File, sizes: FloatArray, base: java.io.File?, baseSource: com.xnotes.platform.PdfSource?): JoinedPdf? {
        val out = runCatching { java.io.File.createTempFile("source", ".pdf", pdfDir) }.getOrNull() ?: return null
        if (base == null) {
            if (runCatching { extra.copyTo(out, overwrite = true) }.isSuccess) return JoinedPdf(out, 0, sizes)
            out.delete()
            return null
        }
        val baseSizes = baseSource?.takeIf { it.file == base }?.allPageSizePoints()
        if (baseSizes != null && com.xnotes.platform.PdfJoin.append(appContext, base, extra, out, baseSizes, sizes) { importCancelled.get() }) {
            return JoinedPdf(out, baseSizes.size / 2, sizes)
        }
        out.delete()
        return null
    }

    private fun cargoPdf(cargo: com.xnotes.core.model.PageCargo, source: java.io.File?): java.io.File? = synchronized(cargo) {
        cargo.pdf?.takeIf { it.exists() }?.let { return it }
        if (cargo.pdfIndices.isEmpty() || source == null) return null
        val out = runCatching { java.io.File.createTempFile("pages", ".pdf", pdfDir) }.getOrNull() ?: return null
        if (!com.xnotes.platform.PdfJoin.subset(appContext, source, cargo.pdfIndices, out)) {
            out.delete()
            return null
        }
        cargo.pdf = out
        out
    }

    fun erasePages(indices: List<Int>) {
        val pages = indices.distinct().sorted().mapNotNull { pageAt(it) }
        val removals = pages.flatMap { page -> page.items.map { page to it } }
        if (removals.isEmpty()) {
            message = appContext.getString(if (pages.size > 1) R.string.pages_already_empty else R.string.page_already_empty)
            return
        }
        for (page in pages) {
            page.items.clear()
            state.invalidatePage(page)
        }
        history.push(EraseItems(removals))
        afterPageEdit()
    }

    fun copyPages(indices: List<Int>) = putPagesBy(indices, cut = false)

    fun cutPages(indices: List<Int>) {
        if (indices.isEmpty()) return
        if (indices.distinct().size >= state.document.pages.size) {
            message = appContext.getString(R.string.err_keep_one_page)
            return
        }
        putPagesBy(indices, cut = true)
        deletePages(indices)
    }

    private fun putPagesBy(indices: List<Int>, cut: Boolean) {
        val doc = state.document
        val cargo = com.xnotes.core.model.PageCargo.pack(doc, indices, textMeasurer)
        if (cargo.size == 0) return
        val pdf = doc.pdfFile?.takeIf { cargo.pdfIndices.isNotEmpty() }?.let { keepPdf(it) }
        PageClipboard.put(PageClipboard.Clip(cargo, java.lang.ref.WeakReference(doc), pdf, cut))
    }

    private fun keepPdf(file: java.io.File): java.io.File? {
        val to = runCatching { java.io.File.createTempFile("clip", ".pdf", pdfDir).also { it.delete() } }.getOrNull() ?: return null
        if (runCatching { android.system.Os.link(file.path, to.path) }.isSuccess) return to
        return runCatching { file.copyTo(to, overwrite = true) }.getOrNull() ?: run { to.delete(); null }
    }

    fun pastePagesAfter(index: Int) {
        val clip = PageClipboard.clip ?: return
        val doc = state.document
        val cargo = clip.cargo
        when {
            clip.isFrom(doc) -> landPages(cargo.unpackHome(doc, textMeasurer), index, if (clip.cut) cargo.bookmarks else emptyList())
            cargo.pdfIndices.isEmpty() || clip.sourcePdf == null -> landPages(cargo.unpack(doc, null, textMeasurer), index, cargo.bookmarks)
            else -> autosaveScope.launch { pasteWithPdf(clip, index) }
        }
    }

    private suspend fun pasteWithPdf(clip: PageClipboard.Clip, index: Int) {
        val doc = state.document
        val base = doc.pdfFile
        val baseSource = pdfSource
        importCancelled.set(false)
        busyWith = R.string.pasting_pages
        importing = true
        PageClipboard.use(clip)
        val joined = try {
            withContext(Dispatchers.IO) {
                val extra = cargoPdf(clip.cargo, clip.sourcePdf) ?: return@withContext null
                val read = com.xnotes.platform.PdfSource.open(extra)
                val sizes = try { read.allPageSizePoints() } finally { read.close() } ?: return@withContext null
                joinFile(extra, sizes, base, baseSource)
            }
        } finally {
            importing = false
            busyWith = null
            PageClipboard.done(clip)
        }
        if (joined == null || importCancelled.get() || state.document !== doc || doc.pdfFile != base) {
            joined?.file?.delete()
            if (joined == null && !importCancelled.get()) message = appContext.getString(R.string.err_paste_pages)
            return
        }
        doc.pdfFile = joined.file
        adoptOpenPdf(doc)
        rebuildPdfSource()
        landPages(clip.cargo.unpack(doc, joined.first, textMeasurer), index, clip.cargo.bookmarks)
    }

    private fun landPages(pages: List<Page>, index: Int, marks: List<Bookmark>) {
        if (pages.isEmpty()) return
        val doc = state.document
        var taken = doc.pages.flatMap { it.items }
        for (page in pages) {
            com.xnotes.core.model.Groups.refresh(page.items, taken)
            taken = taken + page.items
        }
        val firstAt = (index + 1).coerceIn(0, doc.pages.size)
        val cmds = pages.mapIndexed { n, page -> AddPage(doc, page, firstAt + n).also { it.redo() } }
        for (b in marks) doc.bookmarks.add(Bookmark(firstAt + b.page, b.label))
        history.push(CompositeCommand(cmds))
        afterPageEdit()
        goToPage(firstAt)
    }

    var busyWith by mutableStateOf<Int?>(null)
        private set

    var openInPane: ((String) -> Unit)? = null

    class MadeFile(val uri: String, val name: String)

    fun extractPages(indices: List<Int>, name: String, move: Boolean) {
        val root=browseRoot ?: run {message=appContext.getString(R.string.err_extract_pages);return}
        val doc=state.document
        val leaving=indices.filter {it in doc.pages.indices}.distinct().sorted().map {doc.pages[it]}
        if(leaving.isEmpty()) return
        autosaveScope.launch {
            // Do not capture an unconfirmed selection/table preview or block its confirmation with a modal.
            if(!awaitStableForSave() || state.document!==doc || canvasOpen) return@launch
            val picked=leaving.map {page->doc.pages.indexOfFirst {it===page}}
            if(picked.any {it<0}) {message=appContext.getString(R.string.native_open_changed);return@launch}
            if(move && picked.size>=doc.pages.size) {message=appContext.getString(R.string.err_keep_one_page);return@launch}
            val from=doc.fixedWriteSnapshot()
            val revision=doc.bodyRevision
            val sourceIdentity=doc.identity
            val sourcePath=doc.path
            val sourceScope=doc.pageReferenceScope
            val cargo=com.xnotes.core.model.PageCargo.pack(from,picked,textMeasurer)
            val sourcePdf=from.pdfFile?.takeIf {cargo.pdfIndices.isNotEmpty()}?.let {keepPdf(it)}
            val parentId=doc.path?.takeIf {isUnderTree(it,root)}?.let {parentDocIdOf(it)} ?: browseRootDocId(root)
            importCancelled.set(false)
            busyWith=R.string.making_note
            importing=true
            val made=try {
                withContext(Dispatchers.IO) {writeCargoNote(root,parentId,name,from,cargo,sourcePdf)}
            } finally {
                importing=false
                busyWith=null
                sourcePdf?.delete()
                cargo.pdf?.delete()
            }
            if(importCancelled.get()) return@launch
            if(made==null) {message=appContext.getString(R.string.err_extract_pages);return@launch}
            if(move) {
                commitNoteTextForSave()
                if(!awaitNoteCapture(doc) || doc.bodyRevision!=revision || doc.identity!=sourceIdentity ||
                    doc.path!=sourcePath || doc.pageReferenceScope!==sourceScope) {
                    say(appContext.getString(R.string.extract_copy_kept_source_changed),
                        appContext.getString(R.string.open) to {openInPane?.invoke(made.uri)})
                    return@launch
                }
                deletePages(leaving.map {page->doc.pages.indexOfFirst {it===page}}.filter {it>=0})
            }
            val folder=withContext(Dispatchers.IO) {
                queryDisplayName(android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(root),parentId))
            } ?: ""
            say(appContext.getString(R.string.pages_now_in,DocumentKind.stripSuffix(made.name),folder),
                appContext.getString(R.string.open) to {openInPane?.invoke(made.uri)})
        }
    }

    private fun writeCargoNote(
        root: String, parentId: String, rawName: String, from: Document,
        cargo: com.xnotes.core.model.PageCargo, sourcePdf: java.io.File?,
    ): MadeFile? {
        val note = Document(dpi = cargo.dpi, created = System.currentTimeMillis())
        note.style = from.style
        note.margins = from.margins
        note.newPageSize = from.newPageSize
        from.style.template?.let { key ->
            from.templates[key]?.let { note.templates = note.templates + (key to it) }
            from.templatePackages[key]?.let { note.templatePackages = note.templatePackages + (key to it) }
        }
        (settings.newNoteFlow ?: factoryFlow).applyTo(note.flow)
        val pdf = cargoPdf(cargo, sourcePdf)
        if (cargo.pdfIndices.isNotEmpty() && pdf == null) return null
        note.pdfFile = pdf
        val pages = cargo.unpack(note, if (pdf != null) 0 else null, textMeasurer)
        if (cargo.cover) pages.firstOrNull()?.cover = true
        note.pages.addAll(pages)
        note.bookmarks.addAll(cargo.bookmarks.map { Bookmark(it.page, it.label) })
        if(from.hasReferenceAnchors) note.enableReferenceAnchors()
        val name = uniqueDocumentName(root, parentId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val uri=createNoteFile(root,parentId,name,note,checkActive={if(importCancelled.get()) throw DocumentCodec.WriteCancelled()}) ?: return null
        return MadeFile(uri, name)
    }

    fun mergeNotes(uris: List<String>, rawName: String, onDone: (MadeFile?) -> Unit) {
        val root = browseRoot ?: return onDone(null)
        val parentId = parentDocIdOf(uris.first()) ?: browseRootDocId(root)
        autosaveScope.launch {
            importCancelled.set(false)
            busyWith = R.string.merging_notes
            importing = true
            val made = try {
                withContext(Dispatchers.IO) {
                    writeMergedNote(root,parentId,rawName,uris)
                }
            } finally {
                importing = false
                busyWith = null
            }
            if (importCancelled.get()) return@launch onDone(null)
            if (made == null) message = appContext.getString(R.string.err_merge_notes)
            else viewStates.get(documentKey(uris.first()))?.let { v -> viewStates.put(documentKey(made.uri), v.zoom, v.scrollX, v.scrollY, v.overrides, v.fitWidth) }
            onDone(made)
        }
    }

    private fun writeMergedNote(root: String, parentId: String, rawName: String, uris: List<String>): MadeFile? {
        val docs = ArrayList<Document>()
        val temps = ArrayList<java.io.File>()
        val leases=ArrayList<AutoCloseable>()
        try {
            for (u in uris) {
                if (importCancelled.get()) return null
                val doc=try {
                    withStoredNativeSource(u,DocumentKind.NOTE,{if(importCancelled.get()) throw DocumentCodec.WriteCancelled()}) {snapshot,identity,_->
                        // Transfer one additional lease to the whole merge before the source holder closes.
                        val ids=identity.takeIf {it.externalPdf}?.pdfResource?.let {setOf(it)} ?: emptySet()
                        val held=notebookStorage.pdfResources.holdResolved(ids)
                        try {
                            snapshot.inputStream().use {codec.read(it,pdfDir,imageDir)}.also {leases+=held}
                        } catch(error:Throwable) {try {held.close()} catch(close:Throwable) {error.addSuppressed(close)};throw error}
                    }
                } catch(cancelled:java.util.concurrent.CancellationException) {throw cancelled}
                catch(_:Exception) {return null}
                docs += doc
                doc.pdfFile?.takeUnless { com.xnotes.storage.PdfResources.get(appContext).isOwned(it) }?.let { temps += it }
            }
            val merged = docs.first()
            merged.path = null
            merged.displayName = null
            merged.created = System.currentTimeMillis()
            var pdf = merged.pdfFile
            var pdfPages = pdf?.let { pdfSizesOf(it) ?: return null }?.size?.div(2) ?: 0
            for (doc in docs.drop(1)) {
                if (importCancelled.get()) return null
                val cargo = com.xnotes.core.model.PageCargo.pack(doc, doc.pages.indices.toList(), textMeasurer)
                var base: Int? = null
                if (cargo.pdfIndices.isNotEmpty() && doc.pdfFile != null) {
                    val sub = cargoPdf(cargo, doc.pdfFile) ?: return null
                    temps += sub
                    val sizes = pdfSizesOf(sub) ?: return null
                    val current = pdf
                    if (current == null) {
                        pdf = sub
                    } else {
                        val out = runCatching { java.io.File.createTempFile("merge", ".pdf", pdfDir) }.getOrNull() ?: return null
                        temps += out
                        val baseSizes = pdfSizesOf(current) ?: return null
                        if (!com.xnotes.platform.PdfJoin.append(appContext, current, sub, out, baseSizes, sizes) { importCancelled.get() }) return null
                        pdf = out
                    }
                    base = pdfPages
                    pdfPages += sizes.size / 2
                }
                val offset = merged.pages.size
                merged.pages.addAll(cargo.unpack(merged, base, textMeasurer))
                for (b in cargo.bookmarks) merged.bookmarks.add(Bookmark(offset + b.page, b.label))
                com.xnotes.core.text.FlowMerge.append(merged.flow, doc.flow, offset + flowStart(doc))
            }
            merged.pdfFile = pdf
            // Merging authorizes a new PDF composition; fork/save continue to require the original hash.
            merged.identity=merged.identity.copy(pdfResource=null,externalPdf=false)
            if(docs.any {it.hasReferenceAnchors} && !merged.hasReferenceAnchors) merged.enableReferenceAnchors()
            if (importCancelled.get()) return null
            val name = uniqueDocumentName(root, parentId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
            val uri=createNoteFile(root,parentId,name,merged,checkActive={if(importCancelled.get()) throw DocumentCodec.WriteCancelled()}) ?: return null
            return MadeFile(uri, name)
        } finally {
            for (file in temps) file.delete()
            for (doc in docs) deleteImageTemps(doc)
            for(lease in leases.asReversed()) try {lease.close()}
                catch(error:Exception) {android.util.Log.w("xnotes.storage","Retained PDF lease after merge",error)}
        }
    }

    private fun pdfSizesOf(file: java.io.File): FloatArray? {
        val read = com.xnotes.platform.PdfSource.open(file)
        return try { read.allPageSizePoints() } finally { read.close() }
    }

    fun extractName(indices: List<Int>): String {
        val picked = indices.distinct().sorted()
        val title = state.document.title
        val run = picked.isNotEmpty() && picked.last() - picked.first() == picked.size - 1
        return when {
            picked.size == 1 -> appContext.getString(R.string.extract_name_page, title, picked[0] + 1)
            run -> appContext.getString(R.string.extract_name_run, title, picked.first() + 1, picked.last() + 1)
            else -> appContext.getString(R.string.extract_name_count, title, picked.size)
        }
    }

    fun duplicatePages(indices: List<Int>) {
        val pages = state.document.pages
        val picked = indices.filter { it in pages.indices }.distinct().sorted()
        if (picked.isEmpty()) return
        val clones = picked.map { pages[it].deepCopy(textMeasurer) }
        var taken = pages.flatMap { it.items }
        for (clone in clones) {
            com.xnotes.core.model.Groups.refresh(clone.items, taken)
            taken = taken + clone.items
        }
        // Adopted together, so ink tied to a recording on another copied page follows that copy.
        com.xnotes.core.audio.RecordingIds.adopt(clones.flatMap { it.items }, pages.flatMap { it.items }, moves = true)
        val firstAt = picked.last() + 1
        val cmds = clones.mapIndexed { n, clone -> AddPage(state.document, clone, firstAt + n).also { it.redo() } }
        history.push(CompositeCommand(cmds))
        clearPageSelection()
        afterPageEdit()
        goToPage(firstAt)
    }

    fun rotatePages(indices: List<Int>, turns: Int) {
        val pages = indices.distinct().sorted().mapNotNull { pageAt(it) }
        if (pages.isEmpty()) return
        pdfText.clear()
        val before = pages.map { PageShape.of(it) }
        for (page in pages) PageTurn.turn(page, state.document, turns)
        history.push(ReshapePages(pages, before, pages.map { PageShape.of(it) }))
        afterReshape(pages)
    }

    fun pageIndexOf(page: Page): Int = state.document.pages.indexOfFirst { it === page }

    fun pageSizeChoice(index: Int): PageSizeChoice? = pageAt(index)?.let { PageSizeChoice.of(it.width, it.height, state.document.dpi) }

    fun resizePages(indices: List<Int>, choice: PageSizeChoice) {
        val all = indices.distinct().sorted().mapNotNull { pageAt(it) }
        val plain = all.filter { it.pdfPage == null }
        if (plain.size < all.size) message = appContext.getString(R.string.pdf_pages_keep_size)
        val (w, h) = choice.pixels(state.document.dpi)
        val pages = plain.filter { it.width != w || it.height != h || it.rooms.isNotEmpty() }
        if (pages.isEmpty()) return
        val before = pages.map { PageShape.of(it) }
        for (page in pages) {
            page.width = w
            page.height = h
            page.rooms = emptyList()
        }
        history.push(ReshapePages(pages, before, pages.map { PageShape.of(it) }))
        afterReshape(pages)
    }

    private fun afterReshape(pages: List<Page>) {
        controller.clearSelection()
        for (page in pages) {
            state.invalidatePage(page)
            state.invalidateBackground(page)
        }
        state.invalidatePageGeometry()
        state.relayout()
        republishFlow(invalidate = true)
        state.clampScroll()
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    fun deletePages(indices: List<Int>) {
        val pages = state.document.pages
        val targets = indices.filter { it in pages.indices }.distinct().sortedDescending()
        if (targets.isEmpty()) return
        if (targets.size >= pages.size) {
            message = appContext.getString(R.string.err_keep_one_page)
            return
        }
        val cmds = ArrayList<Command>()
        for (i in targets) { // descending, so each removeAt index stays valid and DeletePage stores the original index
            val page = pages[i]
            cmds.add(DeletePage(state.document, page, i).also { it.redo() })
            state.invalidatePage(page)
        }
        history.push(CompositeCommand(cmds))
        clearPageSelection()
        afterPageEdit()
    }

    fun movePages(moving: List<Page>, gap: Int): Boolean {
        val pages = state.document.pages
        val cover = pages.firstOrNull()?.takeIf { it.cover }
        val carried = moving.filter { p -> p !== cover && pages.any { it === p } }
        if (carried.isEmpty()) return false
        val before = pages.toList()
        val after = MovePages.order(before, carried, gap.coerceIn(if (cover != null) 1 else 0, before.size))
        if (after == before) return false
        val viewed = viewedPage()
        val cmd = MovePages(state.document, before, after)
        cmd.redo()
        history.push(cmd)
        state.relayout()
        viewed?.let { (page, was) -> state.keepPageInPlace(page, was) }
        afterPageEdit()
        return true
    }

    private fun viewedPage(): Pair<Page, Rect>? {
        val i = state.currentPageIndex()
        val page = state.document.pages.getOrNull(i) ?: return null
        return state.pageRects.getOrNull(i)?.let { page to it }
    }

    val canPastePages: Boolean get() = PageClipboard.clip != null
    val pageSelectionCount: Int get() = selectedPages.size
    val inPageSelectionMode: Boolean get() = selectedPages.isNotEmpty()

    fun isPageSelected(index: Int): Boolean {
        val p = pageAt(index) ?: return false
        return isPageSelected(p)
    }

    fun isPageSelected(page: Page): Boolean = selectedPages.any { it === page }

    fun selectedPageIndices(): List<Int> =
        state.document.pages.mapIndexedNotNull { i, p -> if (selectedPages.any { it === p }) i else null }

    fun selectedPagesInOrder(): List<Page> = state.document.pages.filter { p -> selectedPages.any { it === p } }

    fun togglePageSelection(index: Int) {
        val p = pageAt(index) ?: return
        val at = selectedPages.indexOfFirst { it === p }
        if (at >= 0) selectedPages.removeAt(at) else selectedPages.add(p)
    }

    fun clearPageSelection() {
        if (selectedPages.isNotEmpty()) selectedPages.clear()
    }

    fun selectAllPages() {
        val pages = state.document.pages
        if (selectedPages.size == pages.size) return
        selectedPages.clear()
        selectedPages.addAll(pages)
    }

    fun exportPagesToPdf(
        indices: List<Int>,
        out: OutputStream,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ) {
        val pages = indices.distinct().sorted().mapNotNull { pageAt(it) }
        if (pages.isEmpty()) return
        val sub = Document(dpi = state.document.dpi, pdfFile = state.document.pdfFile)
        sub.pages.addAll(pages) // share the page objects; export only reads them
        sub.style = state.document.style // carry the note's "all pages" style into the subset export
        sub.templates = state.document.templates
        sub.templatePackages = state.document.templatePackages
        // A private source per export, see [exportPdf]. The shared PDF file is read-only and owned
        // by the open document, so closing src won't delete it.
        val src = sub.pdfFile?.let { com.xnotes.platform.PdfSource.create(it) }
        try {
            com.xnotes.platform.PdfExporter.export(
                appContext, sub, src, out,
                { exportPaper(sub, it) },
                { page, r -> paintExportRuling(sub, page, r) },
                onProgress, isCancelled,
                // The subset shares the open note's page objects, so its flow lines map through.
                flow = flowExportHooks(state.document),
                title = title,
                headingBookmarks = settings.prefs.pdfHeadingBookmarks,
            )
        } finally {
            src?.close()
        }
    }

    fun pageImagePng(index: Int): ByteArray? {
        val page = pageAt(index) ?: return null
        val bmp = renderThumbnail(page, state.outerW(page).toInt().coerceAtLeast(1), forExport = true) ?: return null
        return java.io.ByteArrayOutputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    override fun deleteSelection() = controller.deleteSelection()
    fun selectAll() = controller.selectAll()
    override fun arrange(how: com.xnotes.core.model.Arrange) = controller.arrange(how)
    override fun canGroupSelection(): Boolean = controller.canGroupSelection()
    override fun canUngroupSelection(): Boolean = controller.canUngroupSelection()
    override fun groupSelection() = controller.groupSelection()
    override fun ungroupSelection() = controller.ungroupSelection()
    override fun selectionStyles() = controller.selectionStyles()

    override fun selectionFills() = controller.selectionFills()

    override fun selectionTapePattern() = controller.selectionTapePattern()

    override fun setSelectionTapePattern(pattern: com.xnotes.core.model.TapePattern) = controller.setSelectionTapePattern(pattern)

    override fun refillSelection(color: Rgba?, preview: Boolean) {
        controller.refillSelection(color, preview)
        if (!preview) color?.let { settings = settings.rememberColor(it) }
    }

    override fun selectionCount() = ShapeCount.of(controller.countedShape())

    override fun setSelectionCount(n: Int) = controller.setSelectionCount(n)

    override fun canLabelSelection() = controller.canLabelSelection()

    override fun labelSelection() = controller.labelSelection()

    override fun canRerouteSelection() = controller.canRerouteSelection()

    override fun rerouteSelection() = controller.rerouteSelection()

    override fun canMirrorSelection() = controller.canMirrorSelection()

    override fun mirrorSelection(upsideDown: Boolean) = controller.mirrorSelection(upsideDown)

    override fun restyleSelection(color: Rgba?, width: Double?, preview: Boolean) {
        controller.restyleSelection(color, width, preview)
        if (!preview) color?.let { settings = settings.rememberColor(it) }
    }

    fun escape() {
        when {
            pdfText.selection != null -> pdfText.clear()
            editingTable != null -> endTableEdit()
            else -> controller.escape()
        }
    }

    fun toggleLayersSidebar() {
        sidebarVisible = !(sidebarVisible && sidePanelTab == SidePanelTab.LAYERS)
        sidePanelTab = SidePanelTab.LAYERS
    }

    fun toggleSidebar() {
        if (!sidebarVisible) sidePanelTab = SidePanelTab.PAGES
        sidebarVisible = !sidebarVisible
    }

    class KeyActions(
        val newNote: () -> Unit = {},
        val open: () -> Unit = {},
        val save: () -> Unit = {},
        val saveAs: () -> Unit = {},
        val exportPdf: () -> Unit = {},
        val preferences: () -> Unit = {},
        val fullscreen: () -> Unit = {},
    )

    var keyActions = KeyActions()

    var panelFieldFocused = false

    fun handleKeyDown(e: android.view.KeyEvent): Boolean {
        // A canvas is on top: it owns the keyboard, and understands only its own shortcuts.
        if (canvasOpen) return infinite.handleKeyDown(e)
        if (panelFieldFocused && (!e.isCtrlPressed || e.keyCode in FIELD_CTRL_KEYS)) return false
        // A live flow caret session owns the keyboard first (Ctrl+B means bold here).
        if (flowText.active && handleFlowKey(e)) return true
        // While editing a text box, let the field consume keys (only Escape commits).
        if (editingField != null) {
            if (e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) { escape(); return true }
            return false
        }
        val ctrl = e.isCtrlPressed
        val shift = e.isShiftPressed
        if (readOnly && e.keyCode in (if (ctrl) CTRL_EDIT_KEYS else EDIT_KEYS)) return false
        when {
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Z && shift -> redo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Z -> undo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_N -> keyActions.newNote()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_O -> keyActions.open()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_S && shift -> keyActions.saveAs()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_S -> keyActions.save()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_E -> keyActions.exportPdf()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_C && pdfText.selection != null -> copyPdfText()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_C -> controller.copySelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_X -> controller.cutSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_V -> controller.pasteAtViewCentre()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_D -> controller.duplicateSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_G -> if (shift) ungroupSelection() else groupSelection()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_A -> selectAll()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_B -> toggleSidebar()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_F -> openSearch()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_COMMA -> keyActions.preferences()
            ctrl && (e.keyCode == android.view.KeyEvent.KEYCODE_PLUS || e.keyCode == android.view.KeyEvent.KEYCODE_EQUALS) -> zoomIn()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_MINUS -> zoomOut()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_0 -> fitWidth()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_9 -> fitPage()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_8 -> fitHeight()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_RIGHT_BRACKET ->
                arrange(if (shift) com.xnotes.core.model.Arrange.FRONT else com.xnotes.core.model.Arrange.FORWARD)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_LEFT_BRACKET ->
                arrange(if (shift) com.xnotes.core.model.Arrange.BACK else com.xnotes.core.model.Arrange.BACKWARD)
            ctrl -> return false
            e.keyCode == android.view.KeyEvent.KEYCODE_DEL || e.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL -> deleteSelection()
            e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE -> escape()
            e.keyCode == android.view.KeyEvent.KEYCODE_PAGE_UP || e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
                e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP -> prevPage()
            e.keyCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN || e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ||
                e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN -> nextPage()
            e.keyCode == android.view.KeyEvent.KEYCODE_SPACE -> if (shift) prevPage() else nextPage()
            e.keyCode == android.view.KeyEvent.KEYCODE_F11 -> keyActions.fullscreen()
            e.keyCode == android.view.KeyEvent.KEYCODE_P -> selectTool(Tool.PEN)
            e.keyCode == android.view.KeyEvent.KEYCODE_C -> selectTool(Tool.CALLIGRAPHY)
            e.keyCode == android.view.KeyEvent.KEYCODE_H -> selectTool(Tool.HIGHLIGHTER)
            e.keyCode == android.view.KeyEvent.KEYCODE_E -> selectTool(Tool.ERASER)
            e.keyCode == android.view.KeyEvent.KEYCODE_V -> selectTool(Tool.SELECT)
            e.keyCode == android.view.KeyEvent.KEYCODE_L -> selectTool(Tool.LASSO)
            e.keyCode == android.view.KeyEvent.KEYCODE_S -> selectTool(Tool.SHAPE)
            e.keyCode == android.view.KeyEvent.KEYCODE_T -> selectTool(Tool.TEXT)
            else -> return false
        }
        return true
    }

    fun onVolumeKey(e: android.view.KeyEvent): Boolean {
        val up = e.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
        if (!up && e.keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (!settings.prefs.volumeKeysTurnPages || !noteOpen || canvasOpen) return false
        if (AudioPlayback.session?.playing == true) return false
        if (e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            if (up) prevPage() else nextPage()
        }
        return true
    }

    private fun handleFlowKey(e: android.view.KeyEvent): Boolean {
        val ctrl = e.isCtrlPressed
        val shift = e.isShiftPressed
        // A physical keyboard AltGr carries no flag of its own: it arrives as Alt (and often as
        // Ctrl too), and the layout has already composed what the chord stands for - AltGr+Q on a
        // QWERTZ board comes back as "@" before any rule below reads the modifiers as commands.
        // Ctrl on its own still means a shortcut, so an unbound Ctrl chord stays global.
        if (e.isAltPressed && e.unicodeChar != 0) {
            val composed = deadKeys.accept(e.unicodeChar) ?: return true // a dead key waiting for its letter
            flowText.applyReplace(flowText.selection, composed)
            return true
        }

        when {
            // Escape backs out of the slash menu first; a second one ends the session.
            e.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE ->
                when {
                    slashQuery() != null -> dismissSlashMenu()
                    emojiQuery() != null -> dismissEmojiMenu()
                    else -> flowText.endSession()
                }
            ctrl && shift && e.keyCode == android.view.KeyEvent.KEYCODE_Z -> redo()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_Z -> undo()
            ctrl && shift && e.keyCode == android.view.KeyEvent.KEYCODE_X ->
                flowToggleStyle({ it.strike }) { s, v -> s.copy(strike = v) }
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_B ->
                flowToggleStyle({ it.bold }) { s, v -> s.copy(bold = v) }
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_I ->
                flowToggleStyle({ it.italic }) { s, v -> s.copy(italic = v) }
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_U ->
                flowToggleStyle({ it.underline }) { s, v -> s.copy(underline = v) }
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_A -> flowText.selectAll()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_C -> flowCopySelection(cut = false)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_X -> flowCopySelection(cut = true)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_V -> pastePlainAtCaret()
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> flowMoveWord(forward = false, extend = shift)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> flowMoveWord(forward = true, extend = shift)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_DEL -> flowDeleteWord(forward = false)
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL -> flowDeleteWord(forward = true)
            ctrl && (e.keyCode == android.view.KeyEvent.KEYCODE_ENTER || e.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) ->
                flowInsertPageBreak()
            ctrl -> return false // other Ctrl combos (save, zoom...) stay global
            e.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                e.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ->
                flowText.applyReplace(flowText.selection, "\n")
            e.keyCode == android.view.KeyEvent.KEYCODE_DEL -> flowDeleteKey(forward = false)
            e.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL -> flowDeleteKey(forward = true)
            e.keyCode == android.view.KeyEvent.KEYCODE_TAB ->
                if (!flowTabCell(back = shift) && !flowTabIndent(back = shift)) {
                    flowText.applyReplace(flowText.selection, "\t")
                }
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> flowMoveHorizontal(-1, shift)
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> flowMoveHorizontal(1, shift)
            // With the menu open the arrows walk it; Shift still means select text.
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP ->
                if (shift || (!moveSlashSelection(-1) && !moveEmojiSelection(-1))) flowMoveVertical(-1, shift)
            e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN ->
                if (shift || (!moveSlashSelection(1) && !moveEmojiSelection(1))) flowMoveVertical(1, shift)
            e.keyCode == android.view.KeyEvent.KEYCODE_MOVE_HOME -> flowLineEdge(start = true, extend = shift)
            e.keyCode == android.view.KeyEvent.KEYCODE_MOVE_END -> flowLineEdge(start = false, extend = shift)
            else -> {
                val ch = e.unicodeChar
                if (ch == 0) return false
                val typed = deadKeys.accept(ch) ?: return true // a dead key waiting for its letter
                flowText.applyReplace(flowText.selection, typed)
            }
        }
        return true
    }

    private fun styledBox(): TextItem? =
        if (flowText.active || tool != Tool.TEXT_BOX) null else controller.activeTextItem()

    val boxBar: Boolean get() = tool == Tool.TEXT_BOX && (boxTyping || (hasSelection && controller.activeTextItem() != null))

    private fun barFlow(): com.xnotes.core.text.TextFlow = styledBox()?.flow ?: liveFlow

    private fun barRange(): FlowRange =
        styledBox()?.let { FlowRange(FlowPos.START, it.flow.endPos()) } ?: flowText.selection.normalized()

    private fun commitBarEdit(cmd: Command?, boxWas: Rect?) {
        val box = styledBox()
        if (box == null) {
            flowText.commitEdit(cmd, null)
            return
        }
        cmd ?: return
        box.retype()
        controller.recordBoxChange(box, controller.activeTextPage(), boxWas ?: box.paintBounds(), com.xnotes.core.history.BoxEdit(box, cmd))
    }

    private fun rebaseBox(box: TextItem, change: (com.xnotes.core.history.BoxBase) -> com.xnotes.core.history.BoxBase) {
        val old = com.xnotes.core.history.BoxBase.of(box)
        val new = change(old)
        if (new == old) return
        val was = box.paintBounds()
        val all = FlowRange(FlowPos.START, box.flow.endPos())
        val clear = FlowEditor(box.flow).setCharStyle(all) {
            it.copy(
                color = if (new.color != old.color) null else it.color,
                sizePt = if (new.sizePt != old.sizePt) null else it.sizePt,
                face = if (new.face != old.face) null else it.face,
            )
        }
        val base = com.xnotes.core.history.RebaseBox(box, old, new).also { it.redo() }
        commitBarEdit(CompositeCommand(listOfNotNull(clear, base)), was)
        flowSelTick++
    }

    fun flowCaretStyle(): CharStyle {
        val sel = barRange()
        val editor = FlowEditor(barFlow())
        return if (sel.collapsed) {
            flowText.pendingStyle ?: editor.charStyleAt(sel.start)
        } else {
            editor.styleAtRangeStart(sel)
        }
    }

    fun flowCaretParagraph(): Paragraph? =
        barFlow().paragraphs.getOrNull(barRange().start.para)

    fun flowDefaultSizePt(): Double = barFlow().defaultSizePt
    private fun defaultTextColor(): Rgba =
        if (palette.isDark) com.xnotes.core.text.TextFlow.DEFAULT_COLOR else Rgba(28, 28, 28, 255)

    fun flowDefaultColor(): Rgba = barFlow().defaultColor ?: defaultTextColor()
    fun flowDefaultFace(): FontFace = barFlow().defaultFace

    fun flowSetChar(apply: (CharStyle) -> CharStyle) {
        styledBox()?.let { box ->
            val was = box.paintBounds()
            commitBarEdit(FlowEditor(box.flow).setCharStyle(barRange()) { apply(it) }, was)
            flowSelTick++
            return
        }
        if (!flowText.active) return
        val sel = flowText.selection.normalized()
        if (sel.collapsed) {
            flowText.pendingStyle = apply(flowCaretStyle())
            flowSelTick++
            onRender() // the caret previews the pending style (e.g. its new size)
            return
        }
        flowText.flushBurst()
        flowText.commitEdit(FlowEditor(liveFlow).setCharStyle(sel) { apply(it) }, null)
        flowSelTick++
    }

    private fun flowToggleStyle(prop: (CharStyle) -> Boolean, apply: (CharStyle, Boolean) -> CharStyle) {
        val target = !prop(flowCaretStyle())
        flowSetChar { apply(it, target) }
    }

    fun flowToggleBold() = flowToggleStyle({ it.bold }) { s, v -> s.copy(bold = v) }
    fun flowToggleItalic() = flowToggleStyle({ it.italic }) { s, v -> s.copy(italic = v) }
    fun flowToggleUnderline() = flowToggleStyle({ it.underline }) { s, v -> s.copy(underline = v) }
    fun flowToggleStrike() = flowToggleStyle({ it.strike }) { s, v -> s.copy(strike = v) }
    fun flowSetCharColor(c: Rgba?) {
        styledBox()?.let { box -> return rebaseBox(box) { it.copy(color = c) } }
        flowSetChar { it.copy(color = c) }
    }

    fun flowSetCharHighlight(c: Rgba?) = flowSetChar { it.copy(highlight = c) }

    fun flowSetCharFace(f: FontFace?) {
        styledBox()?.let { box -> return if (f != null) rebaseBox(box) { it.copy(face = f) } else flowSetChar { it.copy(face = null) } }
        flowSetChar { it.copy(face = f) }
    }

    fun flowShownSizePt(): Double =
        flowCaretStyle().sizePt ?: flowCaretParagraph()?.textSizePt(barFlow()) ?: flowDefaultSizePt()

    fun flowAdjustSize(delta: Double) {
        styledBox()?.let { box ->
            val target = (box.pointSize + delta).coerceIn(6.0, 96.0)
            return rebaseBox(box) { it.copy(sizePt = target) }
        }
        val target = (flowShownSizePt() + delta).coerceIn(6.0, 96.0)
        flowSetChar { it.copy(sizePt = target) }
    }

    private fun flowParaOp(mutate: (Paragraph) -> Unit) {
        val box = styledBox()
        if (!flowText.active && box == null) return
        flowText.flushBurst()
        val was = box?.paintBounds()
        commitBarEdit(FlowEditor(barFlow()).setParaStyle(barRange(), mutate), was)
        flowSelTick++
    }

    fun flowToggleList(kind: ListKind) =
        flowSetList(if (flowCaretParagraph()?.list == kind) ListKind.NONE else kind)

    fun flowSetList(target: ListKind) {
        flowParaOp {
            it.list = target
            if (target != ListKind.CHECK) it.checked = false
            if (target != ListKind.NONE) it.codeLang = null
        }
    }

    fun flowSetHeading(level: Int) {
        val box = styledBox()
        if (!flowText.active && box == null) return
        val flow = barFlow()
        val sel = barRange()
        val boxWas = box?.paintBounds()
        val last = sel.end.para.coerceAtMost(flow.paragraphs.size - 1)
        if (sel.start.para > last) return
        // Read before the flag moves: only a paragraph that *was* a heading gets its
        // runs reset, so choosing Body never strips hand-applied bold from body text.
        val were = (sel.start.para..last).map { flow.paragraphs[it].headingLevel > 0 }
        if (level == 0 && were.none { it }) return
        flowText.flushBurst()
        val ed = FlowEditor(flow)
        val cmds = mutableListOf<Command>()
        ed.setParaStyle(sel) { it.headingLevel = level }?.let { cmds += it }
        for (i in sel.start.para..last) {
            val para = flow.paragraphs[i]
            if (para.length == 0 || para.table != null) continue
            if (level == 0 && !were[i - sel.start.para]) continue
            ed.setCharStyle(FlowRange(FlowPos(i, 0), FlowPos(i, para.length))) {
                it.copy(bold = level > 0, sizePt = null)
            }?.let { cmds += it }
        }
        commitBarEdit(ed.combined(cmds), boxWas)
        if (box == null && sel.collapsed) flowText.pendingStyle = if (level > 0) Paragraph.HEADING_STYLE else CharStyle.DEFAULT
        flowSelTick++
    }

    internal var emojiDismissed: FlowPos? = null

    var emojiSelected by mutableStateOf(-1)
        private set

    fun emojiQuery(): com.xnotes.core.text.EmojiShortcodes.Query? {
        if (!markdownInput || !flowText.active) return null
        val sel = flowText.selection
        if (!sel.collapsed || slashQuery() != null) return null
        val q = com.xnotes.core.text.EmojiShortcodes.queryAt(liveFlow, sel.start) ?: return null
        val d = emojiDismissed
        if (d != null && d.para == q.para && d.offset == q.colon) return null
        return q
    }

    fun dismissEmojiMenu() {
        val q = emojiQuery() ?: return
        emojiDismissed = FlowPos(q.para, q.colon)
        emojiSelected = -1
        flowSelTick++
    }

    private fun moveEmojiSelection(delta: Int): Boolean {
        val q = emojiQuery() ?: return false
        val count = com.xnotes.core.text.EmojiShortcodes.complete(q.text).size
        if (count == 0) return false
        val from = if (emojiSelected in 0 until count) emojiSelected else if (delta > 0) -1 else 0
        emojiSelected = ((from + delta) % count + count) % count
        flowSelTick++
        return true
    }

    private fun commitEmojiMenu(): Boolean {
        val q = emojiQuery() ?: return false
        val list = com.xnotes.core.text.EmojiShortcodes.complete(q.text)
        val pick = list.getOrNull(emojiSelected) ?: list.firstOrNull() ?: return false
        pickEmoji(q, pick.second)
        return true
    }

    fun pickEmoji(q: com.xnotes.core.text.EmojiShortcodes.Query, emoji: String) {
        if (!flowText.active) return
        flowText.flushBurst()
        // The IME still holds the shortcode the edit is about to replace.
        flowText.mirrorStale = true
        val (cmd, caret) = com.xnotes.core.text.EmojiShortcodes.replace(liveFlow, q, emoji)
        flowText.commitEdit(cmd, caret)
        emojiSelected = -1
        flowSelTick++
    }

    internal var slashDismissed: FlowPos? = null

    var slashSelected by mutableStateOf(-1)
        private set

    fun slashQuery(): SlashCommands.Query? {
        if (!slashCommands || !flowText.active) return null
        val sel = flowText.selection
        if (!sel.collapsed) return null
        val q = SlashCommands.queryAt(liveFlow, sel.start) ?: return null
        val d = slashDismissed
        if (d != null && d.para == q.para && d.offset == q.slash) return null
        return q
    }

    fun slashAnchor(): Rect? = flowText.caretViewportRect()

    fun viewportSize(): Pt = Pt(state.viewportW.toDouble(), state.viewportH.toDouble())

    private var coverReadOnly = false

    private val barCover = DoubleArray(4)

    private var panelCover = 0.0

    fun setToolbarCover(left: Double, top: Double, right: Double, bottom: Double) {
        barCover[0] = left
        barCover[1] = top
        barCover[2] = right
        barCover[3] = bottom
        applyCover()
    }

    fun setPanelCover(left: Double) {
        panelCover = left
        applyCover()
    }

    private fun applyCover() {
        val left = barCover[0] + panelCover
        val top = barCover[1]
        val right = barCover[2]
        val bottom = barCover[3]
        val st = state
        // A cover that comes or goes with read-only leaves the pages where they are on screen.
        val keepPages = coverReadOnly != readOnly
        coverReadOnly = readOnly
        if (st.insetLeft == left && st.insetTop == top && st.insetRight == right && st.insetBottom == bottom) return
        val widthChanged = left + right != st.insetLeft + st.insetRight
        if (!keepPages) {
            st.scrollX -= left - st.insetLeft
            st.scrollY -= top - st.insetTop
        }
        st.insetLeft = left
        st.insetTop = top
        st.insetRight = right
        st.insetBottom = bottom
        if (widthChanged && st.didInitialFit) st.reflowFitWidthForResize()
        st.clampScroll()
        refreshView()
        view.requestRender()
    }

    fun dismissSlashMenu() {
        val q = slashQuery() ?: return
        slashDismissed = FlowPos(q.para, q.slash)
        slashSelected = -1
        flowSelTick++
    }

    fun slashArmed(query: SlashCommands.Query, entries: List<SlashCommands.Entry>): SlashCommands.Entry? {
        entries.getOrNull(slashSelected)?.let { return it }
        if (query.text.isEmpty()) return null
        return entries.firstOrNull { SlashCommands.ready(query, it) }
    }

    private fun moveSlashSelection(delta: Int): Boolean {
        val query = slashQuery() ?: return false
        val count = SlashCommands.candidates(query).size
        if (count == 0) return false
        val from = if (slashSelected in 0 until count) slashSelected else if (delta > 0) -1 else 0
        slashSelected = ((from + delta) % count + count) % count
        flowSelTick++
        return true
    }

    private fun commitSlashMenu(): Boolean {
        val q = slashQuery() ?: return false
        val entry = slashArmed(q, SlashCommands.candidates(q)) ?: return false
        return runSlash(q, entry)
    }

    fun runSlash(q: SlashCommands.Query, entry: SlashCommands.Entry): Boolean {
        if (!flowText.active || !SlashCommands.ready(q, entry)) return false
        val arg = q.arg
        val size = if (entry.kind == SlashCommands.Kind.SIZE) arg.toDoubleOrNull() ?: return false else 0.0
        val color = if (entry.kind == SlashCommands.Kind.COLOR) SvgColors.parse(arg) ?: return false else null
        val stamp = when (entry.kind) {
            SlashCommands.Kind.DATE -> dateStamp(java.time.format.FormatStyle.MEDIUM, time = false)
            SlashCommands.Kind.TIME -> dateStamp(java.time.format.FormatStyle.SHORT, time = true)
            else -> null
        }
        flowText.flushBurst()
        // The IME still holds the query text the strip is about to remove.
        flowText.mirrorStale = true
        val flow = liveFlow
        val (cmd, caret) = if (stamp != null) {
            SlashCommands.replace(flow, q, stamp)
        } else {
            SlashCommands.strip(flow, q)
        }
        // The strip rides along with whatever the command does next, so the pair is a
        // single undo: one step puts the whole query back as the text that was typed.
        flowText.placeCaret(caret)
        flowText.pendingPrefix = cmd
        slashDismissed = null
        when (entry.kind) {
            SlashCommands.Kind.HEADING -> flowSetHeading(entry.level)
            SlashCommands.Kind.BODY -> flowSetHeading(0)
            SlashCommands.Kind.BULLET -> flowSetList(ListKind.BULLET)
            SlashCommands.Kind.ORDERED -> flowSetList(ListKind.ORDERED)
            SlashCommands.Kind.TODO -> flowSetList(ListKind.CHECK)
            SlashCommands.Kind.QUOTE -> flowStartQuote(null)
            SlashCommands.Kind.CALLOUT -> flowStartQuote(com.xnotes.core.text.CalloutKind.entries[entry.level])
            SlashCommands.Kind.CODE -> flowSetCodeLanguage(slashCodeLanguage(arg))
            SlashCommands.Kind.TABLE -> slashInsertTable(arg)
            SlashCommands.Kind.PAGE_BREAK -> flowInsertPageBreak()
            SlashCommands.Kind.SIZE -> flowSetChar { it.copy(sizePt = size.coerceIn(6.0, 96.0)) }
            SlashCommands.Kind.COLOR -> flowSetCharColor(color)
            SlashCommands.Kind.MATH -> flowInsertMath(arg)
            SlashCommands.Kind.DATE, SlashCommands.Kind.TIME -> Unit
        }
        // A command that changed nothing (already a bullet, say) leaves the strip
        // unpushed, so push it alone rather than lose the undo for it.
        flowText.pendingPrefix?.let { leftover ->
            flowText.pendingPrefix = null
            flowText.commitEdit(leftover, null)
        }
        flowSelTick++
        return true
    }

    private fun dateStamp(style: java.time.format.FormatStyle, time: Boolean): String {
        val fmt = if (time) {
            java.time.format.DateTimeFormatter.ofLocalizedTime(style)
        } else {
            java.time.format.DateTimeFormatter.ofLocalizedDate(style)
        }
        return java.time.LocalDateTime.now().format(fmt)
    }

    private fun slashCodeLanguage(arg: String): String =
        codeLanguageChoices().firstOrNull { it.equals(arg, ignoreCase = true) } ?: lastCodeLanguage()

    fun flowStartQuote(kind: com.xnotes.core.text.CalloutKind?) {
        if (flowText.box != null) return // a text box holds none of these
        val flow = liveFlow
        val sel = flowText.selection.normalized()
        val paras = (sel.start.para..sel.end.para).mapNotNull { flow.paragraphs.getOrNull(it) }
        if (paras.any { it.quote != null }) return
        val quote = com.xnotes.core.text.FlowQuote(kind)
        flowParaOp { if (it.table == null && it.codeLang == null && !it.rule) it.quote = quote }
    }

    fun flowInsertPageBreak() {
        if (flowText.box != null) return // a text box holds none of these
        if (!flowText.active) return
        val flow = liveFlow
        val sel = flowText.selection.normalized()
        if (flow.paragraphs.getOrNull(sel.start.para)?.table != null) return
        flowText.flushBurst()
        flowText.mirrorStale = true
        val ed = FlowEditor(flow)
        val (split, caret) = ed.replaceRange(sel, "\n")
        val mark = ed.setParaStyle(FlowRange.caret(caret)) { it.breakBefore = true }
        flowText.commitEdit(ed.combined(listOfNotNull(split, mark)), caret)
    }

    private fun slashInsertTable(arg: String) {
        val m = Regex("^(\\d{1,2})\\s*[x×*]\\s*(\\d{1,2})$").find(arg.trim())
        val rows = m?.groupValues?.get(1)?.toIntOrNull() ?: newTableDefaults.rows
        val cols = m?.groupValues?.get(2)?.toIntOrNull() ?: newTableDefaults.cols
        flowInsertTable(rows, cols, newTableDefaults.style)
    }

    fun flowToggleCode() {
        if (flowText.box != null) return // a text box holds none of these
        if (flowCaretParagraph()?.codeLang != null) {
            flowParaOp { it.codeLang = null }
        } else {
            flowStartCode(lastCodeLanguage())
        }
    }

    fun lastCodeLanguage(): String =
        settings.prefs.lastCodeLanguage.ifEmpty { settings.prefs.defaultCodeLanguage }

    fun codeLanguageChoices(): List<String> =
        listOf("plain") + (if (treeSitterAvailable) scmLanguages() else emptyList())

    fun flowSetCodeLanguage(token: String) {
        if (flowText.box != null) return // a text box holds none of these
        if (!flowText.active) return
        if (flowCaretParagraph()?.codeLang != null) {
            val lang = if (token == "plain") "" else token
            val flow = liveFlow
            val sel = flowText.selection.normalized()
            var first = sel.start.para
            while (first > 0 && flow.paragraphs[first - 1].codeLang != null) first--
            var last = sel.end.para.coerceAtMost(flow.paragraphs.size - 1)
            while (last + 1 < flow.paragraphs.size && flow.paragraphs[last + 1].codeLang != null) last++
            flowText.flushBurst()
            flowText.commitEdit(
                FlowEditor(flow).setParaStyle(FlowRange(FlowPos(first, 0), FlowPos(last, 0))) {
                    if (it.codeLang != null) it.codeLang = lang
                },
                null,
            )
            flowSelTick++
        } else {
            flowStartCode(token)
        }
        settings = settings.copy(prefs = settings.prefs.copy(lastCodeLanguage = token))
        settingsRepo.save(settings)
    }

    private fun flowStartCode(token: String) {
        val lang = if (token == "plain") "" else token
        flowParaOp {
            it.codeLang = lang
            it.list = ListKind.NONE
            it.checked = false
        }
    }

    fun flowCycleAlign() {
        val next = when (flowCaretParagraph()?.align ?: ParaAlign.LEFT) {
            ParaAlign.LEFT -> ParaAlign.CENTER
            ParaAlign.CENTER -> ParaAlign.RIGHT
            ParaAlign.RIGHT -> ParaAlign.JUSTIFY
            ParaAlign.JUSTIFY -> ParaAlign.LEFT
        }
        flowParaOp { it.align = next }
    }

    fun flowIndent(delta: Int) = flowParaOp { it.indent += delta }

    private fun flowTabIndent(back: Boolean): Boolean {
        val para = flowCaretParagraph() ?: return false
        if (para.list == ListKind.NONE) return false
        if (back && para.indent == 0) return true
        flowIndent(if (back) -1 else 1)
        return true
    }

    var newTableDefaults by mutableStateOf(settings.newTable)
        private set

    fun saveNewTableDefaults(d: TableDefaults) {
        if (newTableDefaults == d) return
        newTableDefaults = d
        settings = settings.copy(newTable = d)
        settingsRepo.save(settings)
    }

    fun tableRuleColor(): Rgba = if (palette.isDark) Rgba(140, 140, 140) else Rgba(100, 100, 100)

    fun flowCaretTable(): FlowTable? = flowCaretParagraph()?.table

    fun flowInsertTable(rows: Int, cols: Int, style: TableStyle) {
        if (flowText.box != null) return // a text box holds none of these
        if (!flowText.active) return
        flowText.flushBurst()
        val (cmd, caret) = TableEditor(liveFlow).insertTable(
            flowText.selection.normalized().end,
            rows.coerceIn(1, TableDefaults.MAX_ROWS),
            cols.coerceIn(1, TableDefaults.MAX_COLS),
            style.clamped(),
        ) ?: return
        flowText.commitEdit(cmd, caret)
        flowText.requestIme() // the dialog took the keyboard; the new first cell wants it back
        flowSelTick++
    }

    var tableStyling by mutableStateOf<FlowTable?>(null)
        private set

    fun openTableStyle(table: FlowTable) {
        dismissTableMenus()
        tableStyling = table
    }

    fun dismissTableMenu() {
        tableMenu = null
    }

    private fun dismissTableMenus() {
        flowContextMenu = null
        tableMenu = null
    }

    fun closeTableStyle() {
        tableStyling = null
        flowReshowIme()
    }

    fun flowReshowIme() {
        if (flowText.active) flowText.requestIme()
    }

    fun startTableEdit(table: FlowTable) {
        dismissTableMenus()
        flowText.endSession()
        editingTable = table
        setFlowLifted(true)
        tableChromeTick++
    }

    fun endTableEdit() {
        if (editingTable == null) return
        editingTable = null
        if (!flowText.active) setFlowLifted(false)
        contentTransactionChanged()
    }

    private fun setFlowLifted(lifted: Boolean) {
        if (state.flowLifted == lifted) return
        state.flowLifted = lifted
        publishedFlow?.frame?.pagesWithLines()?.forEach { i ->
            state.document.pages.getOrNull(i)?.let(state::invalidatePage)
        }
        onRender()
    }

    private fun tableEditLive(): Boolean {
        val t = editingTable ?: return false
        if (CellIndex(state.document.flow.paragraphs).blockOf(t) != null) return true
        endTableEdit()
        return false
    }

    fun tableFrags(table: FlowTable): List<Pair<Int, com.xnotes.core.text.TableFrag>> =
        publishedFlow?.frame?.fragsOf(table).orEmpty()

    fun pageRectToViewport(pageIndex: Int, r: Rect): Rect? {
        if (state.pageRects.getOrNull(pageIndex) == null) return null
        val c = state.fromPageSpaceRect(pageIndex, r)
        val tl = state.contentToViewport(Pt(c.left, c.top))
        val br = state.contentToViewport(Pt(c.right, c.bottom))
        return Rect(tl.x, tl.y, br.x - tl.x, br.y - tl.y)
    }

    val viewZoom: Double get() = state.zoom

    private fun tableEdit(build: (TableEditor) -> Pair<Command, FlowPos?>?) {
        flowText.flushBurst()
        val (cmd, caret) = build(TableEditor(state.document.flow)) ?: return
        flowText.commitEdit(cmd, caret)
        tableEditLive()
        tableChromeTick++
        flowSelTick++
    }

    fun tableInsertRow(table: FlowTable, at: Int) = tableEdit { it.insertRow(table, at) }
    fun tableInsertCol(table: FlowTable, at: Int) = tableEdit { it.insertCol(table, at) }
    fun tableDeleteRow(table: FlowTable, row: Int) = tableEdit { it.deleteRow(table, row) }
    fun tableDeleteCol(table: FlowTable, col: Int) = tableEdit { it.deleteCol(table, col) }
    fun tableMoveRow(table: FlowTable, from: Int, to: Int) = tableEdit { ed -> ed.moveRow(table, from, to)?.let { it to null } }
    fun tableMoveCol(table: FlowTable, from: Int, to: Int) = tableEdit { ed -> ed.moveCol(table, from, to)?.let { it to null } }

    fun tableDelete(table: FlowTable) {
        dismissTableMenus()
        tableEdit { it.deleteTable(table) }
        endTableEdit()
    }

    class TablePreview internal constructor(
        internal val document: Document, internal val table: FlowTable, val before: TableSnapshot,
    )
    private val tablePreviews = java.util.IdentityHashMap<FlowTable, TablePreview>()

    private fun finishTablePreviews() {
        tablePreviews.values.toList().forEach { finishTablePreview(it, commit = true) }
    }

    fun beginTablePreview(table: FlowTable): TablePreview? {
        if (!noteOpen || canvasOpen || state.document.flow.paragraphs.none { it.table === table }) return null
        return tablePreviews[table]?.takeIf { it.document === state.document }
            ?: TablePreview(state.document, table, table.snapshot()).also { tablePreviews[table] = it }
    }

    private fun currentTablePreview(preview: TablePreview): Boolean =
        noteOpen && !canvasOpen && preview.document === state.document && tablePreviews[preview.table] === preview &&
            state.document.flow.paragraphs.any { it.table === preview.table }

    fun tablePreview(preview: TablePreview, snapshot: TableSnapshot) {
        if (!currentTablePreview(preview) || preview.table.snapshot() == snapshot) return
        snapshot.applyTo(preview.table)
        state.document.flow.touch()
        republishFlow(invalidate = !state.flowLifted)
        onRender()
        contentTransactionChanged()
    }

    fun finishTablePreview(preview: TablePreview, commit: Boolean) {
        val current = currentTablePreview(preview)
        if (tablePreviews[preview.table] === preview) tablePreviews.remove(preview.table)
        if (current) {
            val after = preview.table.snapshot()
            if (after != preview.before) {
                preview.before.applyTo(preview.table)
                if (commit) tableEdit { ed -> ed.setSnapshot(preview.table, after)?.let { it to null } }
                else {
                    state.document.flow.touch()
                    republishFlow(invalidate = !state.flowLifted)
                    onRender()
                }
            }
        }
        contentTransactionChanged()
    }

    fun tableAutoFit(table: FlowTable) {
        dismissTableMenus()
        val frag = tableFrags(table).firstOrNull()?.second ?: return
        val widths = flowLayout.fitColumns(state.document.flow, table, frag.right - frag.left)
        tableEdit { ed -> ed.setSnapshot(table, table.snapshot().copy(widths = widths))?.let { it to null } }
    }

    fun flowConfigValue(): FlowDefaults = FlowDefaults.of(state.document.flow)

    fun setFlowConfig(config: FlowDefaults) {
        val next = config.copy(
            sizePt = config.sizePt.coerceIn(6.0, 96.0),
            margins = FlowMargins(
                config.margins.leftMm.coerceIn(FlowMargins.MIN_MM, FlowMargins.MAX_MM),
                config.margins.topMm.coerceIn(FlowMargins.MIN_MM, FlowMargins.MAX_MM),
                config.margins.rightMm.coerceIn(FlowMargins.MIN_MM, FlowMargins.MAX_MM),
                config.margins.bottomMm.coerceIn(FlowMargins.MIN_MM, FlowMargins.MAX_MM),
            ),
        )
        if (next == FlowDefaults.of(state.document.flow)) return
        next.applyTo(state.document.flow)
        flowConfigChanged()
    }

    private fun flowConfigChanged() {
        state.document.dirty = true
        republishFlow(invalidate = true)
        if (flowText.active) flowText.ensureCaretVisible()
        refreshContent()
        onRender()
    }

    val treeSitterAvailable: Boolean get() = highlighter != null

    fun scmLanguages(): List<String> = com.xnotes.platform.TreeSitterHighlighter.SUPPORTED.sorted()

    val hasCustomCodeTheme: Boolean get() = customCodeTheme != null

    fun importCodeTheme(bytes: ByteArray, sourceName: String? = null) {
        val parsed = com.xnotes.format.HelixTheme.parse(String(bytes, Charsets.UTF_8))
        if (parsed == null) {
            message = appContext.getString(R.string.err_helix_theme)
            return
        }
        val file = java.io.File(java.io.File(appContext.filesDir, "theme").apply { mkdirs() }, "code.toml")
        runCatching { file.writeBytes(bytes) }.onFailure {
            message = appContext.getString(R.string.err_store_theme)
            return
        }
        customCodeTheme = parsed
        applyPreferences(settings.prefs.copy(codeThemePath = file.path, codeThemeName = sourceName))
        retheme()
        message = appContext.getString(R.string.code_theme_imported)
    }

    class SettingsBackup internal constructor(
        internal val settings: org.json.JSONObject,
        internal val fonts: List<Pair<String, ByteArray>>,
        internal val codeTheme: Pair<String?, ByteArray>?,
        internal val keepsBuiltInCodeTheme: Boolean,
    )

    fun exportSettings(out: OutputStream) {
        val json = com.xnotes.settings.SettingsBackup.portable(settings.toJson())
        val theme = settings.prefs.codeThemePath?.let { java.io.File(it) }?.takeIf { it.isFile }
        val root = org.json.JSONObject()
            .put("format", com.xnotes.settings.SettingsBackup.FORMAT)
            .put("version", com.xnotes.settings.SettingsBackup.VERSION)
            .put("settings", json)
            .put("code_theme", theme != null)
            .apply { if (theme != null) settings.prefs.codeThemeName?.let { put("code_theme_name", it) } }
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("settings.json"))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (font in com.xnotes.platform.FontCatalog.customFontFiles()) {
                zip.putNextEntry(java.util.zip.ZipEntry("fonts/${font.name}"))
                font.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            if (theme != null) {
                zip.putNextEntry(java.util.zip.ZipEntry("code-theme.toml"))
                theme.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun readSettingsBackup(input: InputStream): SettingsBackup? = runCatching {
        var root: org.json.JSONObject? = null
        val fonts = ArrayList<Pair<String, ByteArray>>()
        var theme: ByteArray? = null
        java.util.zip.ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                val wanted = name == "settings.json" || name == "code-theme.toml" ||
                    (name.startsWith("fonts/") && name.count { it == '/' } == 1 && name.length > 6)
                if (!wanted || entry.isDirectory) continue
                val bytes = readAtMost(zis, SETTINGS_ENTRY_MAX) ?: return@runCatching null
                when {
                    name == "settings.json" -> root = org.json.JSONObject(bytes.toString(Charsets.UTF_8))
                    name == "code-theme.toml" -> theme = bytes
                    else -> fonts += name.removePrefix("fonts/") to bytes
                }
            }
        }
        val r = root?.takeIf { it.optString("format") == com.xnotes.settings.SettingsBackup.FORMAT } ?: return@runCatching null
        val json = r.optJSONObject("settings") ?: return@runCatching null
        SettingsBackup(json, fonts, theme?.let { r.optString("code_theme_name").ifEmpty { null } to it }, !r.optBoolean("code_theme", true))
    }.getOrNull()

    private fun readAtMost(zis: java.util.zip.ZipInputStream, max: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = zis.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun applySettingsBackup(backup: SettingsBackup) {
        val merged = com.xnotes.settings.SettingsBackup.merged(settings.toJson(), backup.settings)
        val next = runCatching { Settings.fromJson(merged) }.getOrNull() ?: run {
            message = appContext.getString(R.string.err_import_settings)
            return
        }
        settings = next
        settingsRepo.save(next)
        for (editor in listOfNotNull(this, sibling)) {
            editor.applySettings()
            editor.explorerView = next.explorerView
            editor.markdownInput = next.prefs.markdownInput
            editor.slashCommands = next.prefs.slashCommands
            editor.infiniteOrNull?.let { c ->
                c.toolbarLayout = next.canvasToolbarLayout
                c.toolbarColorCount = next.toolbarColorCount
                c.showMinimap(next.canvasMinimap)
            }
            editor.republishFlow(invalidate = true)
            editor.state.invalidateAllCaches()
            editor.refreshView()
            editor.prefsVersion++
            editor.view.requestRender()
        }
        for ((name, bytes) in backup.fonts) com.xnotes.platform.FontCatalog.importFont(appContext, bytes, name)
        fontsChanged()
        backup.codeTheme?.let { (name, bytes) -> importCodeTheme(bytes, name) } ?: run { if (backup.keepsBuiltInCodeTheme) resetCodeTheme() }
        message = appContext.getString(R.string.settings_imported)
    }

    fun resetCodeTheme() {
        settings.prefs.codeThemePath?.let { runCatching { java.io.File(it).delete() } }
        customCodeTheme = null
        applyPreferences(settings.prefs.copy(codeThemePath = null, codeThemeName = null))
        retheme()
    }

    private fun retheme() {
        republishFlow(invalidate = true)
        onRender()
    }

    val customFonts = mutableStateListOf<com.xnotes.platform.FontCatalog.Choice>().apply {
        addAll(com.xnotes.platform.FontCatalog.customFonts())
    }

    fun importFont(bytes: ByteArray, sourceName: String?) {
        com.xnotes.platform.FontCatalog.importFont(appContext, bytes, sourceName)
            .onSuccess { message = appContext.getString(R.string.font_imported, it.id) }
            .onFailure { message = it.message ?: appContext.getString(R.string.err_import_font) }
        fontsChanged()
    }

    fun importTemplate(uri: android.net.Uri) {
        val name = runCatching {
            appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.let { com.xnotes.core.util.Paths.stem(it) }
        adoptTemplate {
            val tmp = java.io.File.createTempFile("imp", ".xtemplate", appContext.cacheDir)
            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw com.xnotes.format.TemplateFormatException(appContext.getString(R.string.err_read_file))
                input.use { src ->
                    java.io.FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = src.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > com.xnotes.format.TemplatePackage.MAX_BYTES) {
                                throw com.xnotes.format.TemplateFormatException("template package is larger than 16 MiB")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                TemplateLibrary.import(tmp, name)
            } finally {
                tmp.delete()
            }
        }
    }

    fun templateFromImage(uri: android.net.Uri, kind: com.xnotes.core.template.TemplateKind) {
        val name = runCatching {
            appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.let { com.xnotes.core.util.Paths.stem(it) } ?: "Picture"
        adoptTemplate {
            val image = java.io.File.createTempFile("img", null, appContext.cacheDir)
            try {
                appContext.contentResolver.openInputStream(uri)?.use { src -> java.io.FileOutputStream(image).use { src.copyTo(it) } }
                    ?: throw com.xnotes.format.TemplateFormatException(appContext.getString(R.string.err_read_file))
                val pkg = TemplateLibrary.packageFromImage(image, kind, name)
                try {
                    TemplateLibrary.import(pkg, name)
                } finally {
                    pkg.delete()
                }
            } finally {
                image.delete()
            }
        }
    }

    var adoptedTemplate by mutableStateOf<String?>(null)
        private set

    private fun adoptTemplate(work: () -> TemplateCatalog.Entry) {
        autosaveScope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching(work) }
            result
                .onSuccess {
                    message = appContext.getString(R.string.template_imported, it.template.name)
                    TemplateLibraryUi.version++
                    adoptedTemplate = it.key
                }
                .onFailure { message = appContext.getString(R.string.err_import_template, it.message ?: "") }
        }
    }

    fun removeTemplate(key: String) {
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TemplateLibrary.remove(key) }
            TemplateLibraryUi.version++
        }
    }

    fun importGeneratedTemplate(made: com.xnotes.ai.AiTemplateGen.Generated) {
        val picture = made.picture ?: return adoptTemplate { TemplateLibrary.importText(made.json) }
        adoptTemplate {
            val dir = appContext.cacheDir
            val image = java.io.File.createTempFile("ai-cover", "." + picture.extension, dir)
            val pkg = java.io.File.createTempFile("ai-cover", ".xtemplate", dir)
            try {
                image.writeBytes(picture.bytes)
                com.xnotes.format.TemplatePackage.write(pkg, made.json, listOf(made.src to image))
                TemplateLibrary.import(pkg, null)
            } finally {
                image.delete(); pkg.delete()
            }
        }
    }

    fun keepNoteTemplate(key: String) {
        val pkg = state.document.templatePackages[key]
        val text = state.document.templates[key]
        when {
            pkg != null -> adoptTemplate { TemplateLibrary.import(pkg, null) }
            text != null -> adoptTemplate { TemplateLibrary.importText(text) }
        }
    }

    fun templateChoices(kind: com.xnotes.core.template.TemplateKind = com.xnotes.core.template.TemplateKind.PAGE): List<TemplateCatalog.Entry> {
        val lib = TemplateLibrary.all().filter { it.template.kind == kind }
        val known = TemplateLibrary.all().mapTo(HashSet()) { it.key }
        val doc = state.document
        val carried = (doc.templates.keys + doc.templatePackages.keys).mapNotNull { key ->
            if (key in known) return@mapNotNull null
            val t = TemplateLibrary.template(doc, key)?.takeIf { it.kind == kind } ?: return@mapNotNull null
            TemplateCatalog.Entry(key, t, doc.templates[key].orEmpty(), TemplateCatalog.Source.NOTE, doc.templatePackages[key])
        }
        return lib + carried.sortedBy { it.template.name.lowercase() }
    }

    private fun reloadTemplateLibrary() {
        val root = browseRoot
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                TemplateLibrary.reload(root?.let { TemplateStore(it) })
            }
            TemplateLibraryUi.version++
        }
    }

    private inner class TemplateStore(private val root: String) : TemplateLibrary.Store {
        private val tree = android.net.Uri.parse(root)
        private val resolver get() = appContext.contentResolver

        private fun dir(create: Boolean): String? {
            val side = sidecarDir(tree, browseRootDocId(root), create) ?: return null
            findChildDocId(tree, side, TEMPLATES_DIR, dir = true)?.let { return it }
            if (!create) return null
            val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, side)
            val made = android.provider.DocumentsContract.createDocument(
                resolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, TEMPLATES_DIR,
            ) ?: return null
            return android.provider.DocumentsContract.getDocumentId(made)
        }

        override fun list(): List<TemplateLibrary.StoredFile> {
            val dirId = dir(create = false) ?: return emptyList()
            val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
            val out = ArrayList<TemplateLibrary.StoredFile>()
            resolver.query(
                childrenUri,
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val id = c.getString(1)
                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    out += TemplateLibrary.StoredFile(id, c.getString(0) ?: continue) { resolver.openInputStream(uri) }
                }
            }
            return out
        }

        override fun write(name: String, from: java.io.File): String? {
            val dirId = dir(create = true) ?: return null
            val made = android.provider.DocumentsContract.createDocument(
                resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, dirId), "application/octet-stream", name,
            ) ?: return null
            resolver.openOutputStream(made, "wt")?.use { out -> from.inputStream().use { it.copyTo(out) } } ?: return null
            return android.provider.DocumentsContract.getDocumentId(made)
        }

        override fun delete(handle: String): Boolean =
            android.provider.DocumentsContract.deleteDocument(resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, handle))
    }

    fun templateFor(key: String): com.xnotes.core.template.Template? = TemplateLibrary.template(state.document, key)

    val documentDpi: Int get() = state.document.dpi

    val currentPageMm: Pair<Double, Double>
        get() {
            val p = state.document.pages.getOrNull(state.currentPageIndex()) ?: return 210.0 to 297.0
            val k = 25.4 / state.document.dpi
            return p.width * k to p.height * k
        }

    fun removeCustomFont(face: FontFace) {
        com.xnotes.platform.FontCatalog.removeCustomFont(face)
        fontsChanged()
    }

    fun flowToggleMath() {
        if (!flowText.active) return
        val sel = flowText.selection.normalized()
        if (sel.collapsed) {
            say(appContext.getString(R.string.select_latex_first))
            return
        }
        val on = !flowCaretStyle().math
        flowText.flushBurst()
        flowText.commitEdit(
            FlowEditor(liveFlow).setCharStyle(sel) { it.copy(math = on) },
            null,
        )
        flowSelTick++
    }

    fun flowInsertMath(latex: String) {
        if (!flowText.active) return
        val text = latex.trim()
        if (text.isEmpty() || '\n' in text) return
        flowText.flushBurst()
        flowText.mirrorStale = true
        val at = flowText.selection.normalized().start
        val (cmd, caret) = FlowEditor(liveFlow).insertText(at, text, CharStyle(math = true))
        flowText.commitEdit(cmd, caret)
        flowText.pendingStyle = CharStyle.DEFAULT
        flowSelTick++
    }

    private var revealedMath = -1L

    private var boxRevealedMath = -1L

    private var mathHeld = -1L

    private fun packMath(para: Int, start: Int): Long = (para.toLong() shl 32) or start.toLong()

    private fun revealedMathKey(): Long {
        if (!flowText.active) return -1L
        val sel = flowText.selection.normalized()
        // Selecting over a formula is not editing it, and a drag whose end walks
        // through one would otherwise re-shape the flow on every pointer move.
        if (!sel.collapsed) return -1L
        val para = liveFlow.paragraphs.getOrNull(sel.start.para) ?: return -1L
        val held = if ((mathHeld ushr 32).toInt() == sel.start.para) (mathHeld and 0xFFFFFFFFL).toInt() else -1
        val start = MathCaret.revealed(para, sel.start.offset, held)
        return if (start < 0) -1L else packMath(sel.start.para, start)
    }

    private fun revealedMathIn(para: Paragraph): Int {
        val key = revealedMathKey()
        if (key < 0L) return -1
        if (liveFlow.paragraphs.getOrNull((key ushr 32).toInt()) !== para) return -1
        return (key and 0xFFFFFFFFL).toInt()
    }

    private fun heldMathHoldsCaret(): Boolean {
        if (mathHeld < 0L) return false
        val sel = flowText.selection
        if (!sel.collapsed || (mathHeld ushr 32).toInt() != sel.start.para) return false
        val para = liveFlow.paragraphs.getOrNull(sel.start.para) ?: return false
        return MathCaret.holds(para, sel.start.offset, (mathHeld and 0xFFFFFFFFL).toInt())
    }

    private fun stepIntoMath(delta: Int): Boolean {
        if (!flowText.active) return false
        val sel = flowText.selection
        if (!sel.collapsed) return false
        val para = liveFlow.paragraphs.getOrNull(sel.start.para) ?: return false
        val start = MathCaret.edgeAt(para, sel.start.offset, delta)
        if (start < 0) return false
        val key = packMath(sel.start.para, start)
        // Already inside: the press belongs to walking through the LaTeX.
        if (mathHeld == key) return false
        settleMathEdge(key)
        return true
    }

    private fun stepOutOfMath(delta: Int): Boolean {
        if (mathHeld < 0L || !flowText.active) return false
        val sel = flowText.selection
        if (!sel.collapsed || (mathHeld ushr 32).toInt() != sel.start.para) return false
        val para = liveFlow.paragraphs.getOrNull(sel.start.para) ?: return false
        val held = (mathHeld and 0xFFFFFFFFL).toInt()
        if (MathCaret.exitAt(para, sel.start.offset, delta, held) < 0) return false
        settleMathEdge(-1L)
        return true
    }

    private fun settleMathEdge(held: Long) {
        mathHeld = held
        flowText.pendingStyle = null
        republishFlow(invalidate = true)
        flowSelTick++
        onRender()
    }

    private fun mathStyleAt(pos: FlowPos): CharStyle? {
        if (mathHeld < 0L || (mathHeld ushr 32).toInt() != pos.para) return null
        val para = liveFlow.paragraphs.getOrNull(pos.para) ?: return null
        return MathCaret.heldStyle(para, pos.offset, (mathHeld and 0xFFFFFFFFL).toInt())
    }

    fun refreshFlowMath() {
        if (state.document.flow.paragraphs.none { p -> p.runs.any { it.style.math } }) return
        state.document.flow.reshapeAll()
        republishFlow(invalidate = true)
        state.invalidateAllCaches()
        onRender()
    }

    private fun fontsChanged() {
        customFonts.clear()
        customFonts.addAll(com.xnotes.platform.FontCatalog.customFonts())
        invalidateComposeFamilies()
        state.document.flow.reshapeAll()
        republishFlow(invalidate = true)
        state.invalidateAllCaches()
        refreshContent()
        onRender()
    }

    val flowHasSelection: Boolean get() = !flowText.selection.collapsed

    fun flowCut() = flowCopySelection(cut = true)

    fun flowCopy() = flowCopySelection(cut = false)

    fun flowDeleteSelection() {
        val sel = flowText.selection.normalized()
        if (!sel.collapsed) flowText.replaceExternal(sel, "")
    }

    private fun flowCopySelection(cut: Boolean) {
        val sel = flowText.selection.normalized()
        if (sel.collapsed) return
        val flow = liveFlow
        val text = CellIndex(flow.paragraphs).textOf(flow.paragraphs, sel)
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText("xnotes text", text))
        if (cut) flowText.replaceExternal(sel, "")
    }

    fun flowBackspaceSpecial(): Boolean {
        if (!flowText.active) return false
        val sel = flowText.selection.normalized()
        if (!sel.collapsed || sel.start.offset != 0) return false
        val flow = liveFlow
        if (sel.start.para !in flow.paragraphs.indices) return false
        val rule = InputRules.forBackspace(flow, sel.start)
            ?: return flowTableEdge(sel.start.para, forward = false)
        flowText.flushBurst()
        val result = InputRules.apply(flow, sel.start, rule)
        flowText.commitEdit(result.command, result.caret)
        flowText.pendingStyle = result.pending
        return true
    }

    fun flowForwardDeleteSpecial(): Boolean {
        if (!flowText.active) return false
        val sel = flowText.selection.normalized()
        if (!sel.collapsed) return false
        val flow = liveFlow
        val para = flow.paragraphs.getOrNull(sel.start.para) ?: return false
        if (sel.start.offset < para.length) return false
        if (flowTableEdge(sel.start.para, forward = true)) return true
        if (para.list != ListKind.NONE || para.codeLang != null) return false
        val next = flow.paragraphs.getOrNull(sel.start.para + 1) ?: return false
        if (next.list == ListKind.NONE && next.codeLang == null) return false
        flowText.flushBurst()
        val range = FlowRange(FlowPos(sel.start.para, para.length), FlowPos(sel.start.para + 1, 0))
        val (cmd, caret) = FlowEditor(flow).replaceRange(range, "", adoptEndProps = true)
        flowText.commitEdit(cmd, caret)
        return true
    }

    private fun flowTableEdge(p: Int, forward: Boolean): Boolean {
        val flow = liveFlow
        val cells = CellIndex(flow.paragraphs)
        val block = cells.blockAt(p)
        if (block != null) {
            val cell = cells.cellAt(p)
            return p == if (forward) block.cellLastPara(cell) else block.cellFirstPara(cell)
        }
        val neighbour = if (forward) p + 1 else p - 1
        if (!cells.inTable(neighbour)) return false
        flowText.placeCaret(FlowPos(neighbour, if (forward) 0 else flow.paragraphs[neighbour].length))
        return true
    }

    private fun flowTabCell(back: Boolean): Boolean {
        val flow = liveFlow
        val cells = CellIndex(flow.paragraphs)
        val p = flowText.selection.end.para
        val block = cells.blockAt(p) ?: return false
        val target = cells.cellAt(p) + if (back) -1 else 1
        if (target < 0) return true
        flowText.flushBurst()
        if (target >= block.cellCount) {
            val (cmd, caret) = TableEditor(flow).insertRow(block.table, block.rows) ?: return true
            flowText.commitEdit(cmd, caret)
            return true
        }
        val last = block.cellLastPara(target)
        flowText.setSelection(FlowRange(FlowPos(block.cellFirstPara(target), 0), FlowPos(last, flow.paragraphs[last].length)))
        flowText.ensureCaretVisible()
        return true
    }

    private fun flowDeleteKey(forward: Boolean) {
        if (!forward && flowBackspaceSpecial()) return
        if (forward && flowForwardDeleteSpecial()) return
        val sel = flowText.selection.normalized()
        if (!sel.collapsed) {
            flowText.applyReplace(sel, "")
            return
        }
        // Deleting into a drawn formula opens it first. The key travels the same
        // way an arrow does, so it steps onto the edge the same way: otherwise it
        // would eat a character of LaTeX with nothing on screen to show for it,
        // and the equation would quietly become a different one.
        if (stepIntoMath(if (forward) 1 else -1)) return
        val flow = liveFlow
        val g = flow.globalOffset(sel.start)
        val range = if (forward) {
            if (g >= flow.globalOffset(flow.endPos())) return
            FlowRange(sel.start, flow.posAtGlobal(g + 1))
        } else {
            if (g <= 0) return
            FlowRange(flow.posAtGlobal(g - 1), sel.start)
        }
        flowText.applyReplace(range, "")
    }

    private fun flowMoveHorizontal(delta: Int, extend: Boolean) {
        // A formula's edges are stepped onto, not over: one press to come out of
        // the source, one to go in. Out is tried first, or a caret held at an edge
        // shared with the next formula would step straight from one into the other.
        if (!extend && stepOutOfMath(delta)) return
        if (!extend && stepIntoMath(delta)) return
        val flow = liveFlow
        val at = flowText.selection.end
        val text = flow.paragraphs.getOrNull(at.para)?.plainText()
        if (text != null && (if (delta > 0) at.offset < text.length else at.offset > 0)) {
            flowMoveTo(FlowPos(at.para, com.xnotes.core.text.Graphemes.step(text, at.offset, delta)), extend)
            return
        }
        val g = (flow.globalOffset(at) + delta)
            .coerceIn(0, flow.globalOffset(flow.endPos()))
        flowMoveTo(flow.posAtGlobal(g), extend)
    }

    private fun flowMoveWord(forward: Boolean, extend: Boolean) {
        val flow = liveFlow
        flowMoveTo(wordBoundary(flow, flowText.selection.end, forward), extend)
    }

    private fun flowDeleteWord(forward: Boolean) {
        val sel = flowText.selection.normalized()
        if (!sel.collapsed) {
            flowText.applyReplace(sel, "")
            return
        }
        val flow = liveFlow
        val to = wordBoundary(flow, sel.start, forward)
        if (to == sel.start) return
        val range = if (forward) FlowRange(sel.start, to) else FlowRange(to, sel.start)
        flowText.applyReplace(range, "")
    }

    private fun flowMoveVertical(dir: Int, extend: Boolean) {
        val pos = flowText.surface.frame?.moveVertical(flowText.selection.end, dir) ?: return
        flowMoveTo(pos, extend)
    }

    private fun flowLineEdge(start: Boolean, extend: Boolean) {
        val pos = flowText.surface.frame?.lineEdge(flowText.selection.end, start) ?: return
        flowMoveTo(pos, extend)
    }

    private fun flowMoveTo(pos: FlowPos, extend: Boolean) {
        if (extend) {
            flowText.setSelection(FlowRange(flowText.selection.start, pos))
        } else {
            flowText.placeCaret(pos)
        }
        flowText.ensureCaretVisible()
    }

    fun onRecordedPenKey(e: android.view.KeyEvent): Boolean =
        if (canvasOpen) infinite.onRecordedPenKey(e) else proPenInput.key(e)

    fun onStylusButtonKey(e: android.view.KeyEvent): Boolean {
        val down = when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> true
            android.view.KeyEvent.ACTION_UP -> false
            else -> return false
        }
        // A canvas is on top: the same key stream drives its pen, so a Bluetooth or USI side
        // button behaves there exactly as it does on a note.
        return if (canvasOpen) infinite.onStylusButtonKey(e.keyCode, down) else controller.onStylusButtonKey(e.keyCode, down)
    }

    fun newNote(explicitlyDiscarded: Set<OpenDiscard> = emptySet()) {
        replaceWhenSaved(explicitlyDiscarded,newDraft=true) { newNoteSettled() }
    }

    private fun newNoteSettled() {
        resetPenButtons()
        replaceDocument(blankDocument().also { stampNewNoteDefaults(it) })
    }

    private var sharedOwner: Editor? = null
    val documentOwner: Editor get() = sharedOwner ?: this
    val isSharedView: Boolean get() = sharedOwner != null || sharedPeer() != null
    var splitSideBySide by mutableStateOf<Boolean?>(null)
    var splitReversed by mutableStateOf(false)

    data class ReadingPosition(val zoom: Double, val x: Double, val y: Double, val overrides: com.xnotes.canvas.ViewOverrides)
    fun readingPosition() = ReadingPosition(state.zoom, state.scrollX, state.scrollY, viewOverrides)
    private fun readingPositionForPersistence():ReadingPosition {
        val pending=state.pendingInitialView as? InitialView.Restore
        return if(pending==null) readingPosition() else ReadingPosition(pending.zoom,pending.scrollX,pending.scrollY,viewOverrides)
    }
    fun restoreReadingPosition(position: ReadingPosition) {
        installViewOverrides(position.overrides)
        state.pendingInitialView = InitialView.Restore(position.zoom, position.x, position.y)
        state.didInitialFit = false
        presentationChanged()
        view.requestRender()
    }

    private fun sharedPeer(): Editor? = sibling?.takeIf {
        it.noteOpen && noteOpen && !it.canvasOpen && !canvasOpen &&
            it.state.document === state.document && (sharedOwner === it || it.sharedOwner === this)
    }

    fun openSharedView(source: Editor,beforeAdopt:()->Boolean={true}): Boolean {
        val owner = source.documentOwner
        require(owner !== this && !owner.canvasOpen && owner.noteOpen)
        if (sharedOwner === owner && state.document === owner.state.document) return beforeAdopt()
        if (!readyToAdopt(captureOpenSlots(false), false, emptySet(), null)) {
            message = appContext.getString(R.string.split_save_before_replace)
            return false
        }
        if(!beforeAdopt()) return false
        invalidateNativeOpen();retireNoteEditSource()
        leaveSharedDocument()
        noteDebounceJob?.cancel()
        canvasDebounceJob?.cancel()
        ownAutosaveUri = null
        owner.commitText()
        owner.flowText.endSession()
        controller.clearSelection()
        controller.resetGestureState()
        clearPageSelection()
        state.document = owner.state.document
        sharedOwner = owner
        history.shareWith(owner.history)
        canvasOpen = false
        rebuildPdfSource()
        adoptOpenPdf(state.document)
        installViewOverrides(source.viewOverrides)
        state.relayout()
        state.pendingInitialView = InitialView.Restore(source.state.zoom, source.state.scrollX, source.state.scrollY)
        state.didInitialFit = false
        copyToolSettingsFrom(source)
        noteOpen = true
        sibling?.takeIf { it.secondary === this }?.secondaryStarted = true
        sessionModelAdopted()
        sharedLayout = sharedLayoutSnapshot()
        owner.sharedLayout = owner.sharedLayoutSnapshot()
        publishedBackgroundRevision = state.backgroundRevision
        owner.publishedBackgroundRevision = owner.state.backgroundRevision
        refreshContent()
        view.requestRender()
        return true
    }

    private fun leaveSharedDocument() {
        sharedOwner?.let {
            invalidateNativeOpen()
            sharedOwner = null
            ownAutosaveUri = null
            history.detach()
            openPdfTemp = null // the owner retains and eventually deletes this asset
            return
        }
        sibling?.takeIf { it.sharedOwner === this }?.let {
            it.leaveSharedDocument()
            it.noteOpen = false

        }
    }

    private val splitWorkspace by lazy {
        com.xnotes.platform.JsonStore(java.io.File(appContext.filesDir, "split-workspace.json"))
    }

    private fun splitSnapshot(): org.json.JSONObject {
        val second = secondary
        val json = org.json.JSONObject().put("format", "xnotes-split").put("version", 2).put("secondOpen", second?.noteOpen == true)
            .put("primaryOpen", noteOpen).put("ratio", splitRatio.toDouble())
            .put("focused", focusedPane.name).put("reversed", splitReversed)
        splitSideBySide?.let { json.put("sideBySide", it) }
        if (second?.noteOpen == true) {
            val primaryPosition=readingPositionForPersistence();val secondPosition=second.readingPositionForPersistence()
            json.put("shared", isSharedView)
            json.put("primaryPath", visibleDocumentUri ?: "")
            json.put("secondPath", second.visibleDocumentUri ?: "")
            json.put("primaryId", visibleDocumentId).put("secondId", second.visibleDocumentId)
            json.put("zoom", secondPosition.zoom).put("x", secondPosition.x).put("y", secondPosition.y)
            json.put("primaryZoom", primaryPosition.zoom).put("primaryX", primaryPosition.x).put("primaryY", primaryPosition.y)
            json.put("primaryView", com.xnotes.platform.ViewOverridesJson.write(org.json.JSONObject(), viewOverrides))
            json.put("secondView", com.xnotes.platform.ViewOverridesJson.write(org.json.JSONObject(), second.viewOverrides))
        }
        for ((ed, prefix) in listOfNotNull(this to "primary", second?.let { it to "second" })) {
            json.put(prefix + "Canvas", ed.canvasOpen)
            if (ed.canvasOpen) {
                val v = ed.infinite.viewport.toWaypoint()
                json.put(prefix + "CX", v.cx).put(prefix + "CY", v.cy).put(prefix + "CZ", v.zoom)
            }
        }
        for ((ed,prefix) in listOfNotNull(this to "primary",second?.let { it to "second" })) ed.missingDocument?.let { missing ->
            val keys = listOf(prefix+"Canvas",prefix+"CX",prefix+"CY",prefix+"CZ",prefix+"View") +
                if(prefix=="primary") listOf("primaryZoom","primaryX","primaryY") else listOf("zoom","x","y")
            keys.forEach { key -> if(missing.snapshot.has(key)) json.put(key,missing.snapshot.get(key)) }
        }
        return json
    }

    private fun nativeRecentRequest():SplitOpenRequest.Native? {
        val other=secondary ?: return null
        if(!noteOpen || !other.noteOpen || canvasOpen || other.canvasOpen || missingDocument!=null || other.missingDocument!=null) return null
        val firstUri=visibleDocumentUri ?: return null;val secondUri=other.visibleDocumentUri ?: return null
        return SplitOpenRequest.Native(NativeSplitOpenRequest(
            NativeSplitSource(firstUri,expectedId=visibleDocumentId),NativeSplitSource(secondUri,expectedId=other.visibleDocumentId),
            NativeSplitOpenLayout(splitRatio,splitSideBySide,splitReversed,focusedPane,readingPositionForPersistence(),other.readingPositionForPersistence())))
    }

    private fun saveSplitWorkspace(publishRecent:Boolean=true) {
        if(!sessionOwner.isCurrent()) return
        val json = splitSnapshot()
        splitWorkspace.write(json)
        if(publishRecent && !opening && nativeOpenRequest==null && hostParkingPanes().all {it.sessionOwner.isCurrent()}) {
            nativeRecentRequest()?.let {request->
                val ticket=splitRecentWriter.reserve(explicit=false)
                splitRecentWriter.submit(ticket,request)
            }
        }
    }

    internal fun persistNativeSplitPresentation(publishRecent:Boolean=true) {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) {root.persistNativeSplitPresentation(publishRecent);return}
        if(!inSplit || openPanes.any {it.canvasOpen || it.missingDocument!=null}) return
        for(ed in openPanes) {ed.saveViewState(includePendingRestore=true)}
        saveSplitWorkspace(publishRecent)
    }

    private val splitRecentWriter by lazy {SplitRecentWriter.forFilesDir(appContext.filesDir)}
    val hasSavedSplit:Boolean get()=splitRecentWriter.state.value.let {it.loaded && (it.read as? SplitArrangementRead.Ready)?.request is SplitOpenRequest.Native}

    suspend fun flushSplitDocument(): Boolean {
        if(requiresIndependentSave) return false
        if (missingDocument != null) return true
        if (canvasOpen) return saveCanvasBeforeReplacement()
        if (documentOwner !== this) return documentOwner.flushSplitDocument()
        val doc = state.document
        commitNoteTextForSave()
        flowText.endSession()
        noteDebounceJob?.cancel()
        noteWriteJob?.join()
        if (!awaitNoteCapture(doc)) return false
        if (doc.dirty) {
            val uri = currentUri ?: return false
            startNoteWrite(uri, doc, doc.displayName ?: doc.title, System.nanoTime())
            noteWriteJob?.join()
        }
        awaitSessionEncoders()
        return state.document === doc && !doc.dirty && !noteTransactionsPending(doc)
    }

    fun startFreshSplit(current: Pane) {
        val position = preferences.newSplitPosition
        splitSideBySide = position == "left" || position == "right"
        val currentFirst = position == "right" || position == "bottom"
        splitReversed = (current == Pane.PRIMARY) != currentFirst
        splitRatio = 0.5f
    }

    suspend fun deleteSplitFile(uri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { managedSplitFile(uri).let { it.isFile && it.delete() } }.getOrDefault(false)
    }

    private val splitDirectory get() = java.io.File(appContext.filesDir, "splits")

    fun storedSplitFiles(): List<java.io.File> = splitDirectory.listFiles()?.filter {
        it.isFile && it.extension == "xsplit"
    }?.sortedWith(compareByDescending<java.io.File> { it.lastModified() }.thenBy { it.name }) ?: emptyList()

    private fun managedSplitFile(uri: String): java.io.File {
        val parsed = android.net.Uri.parse(uri)
        require(parsed.scheme == "file")
        val file = java.io.File(requireNotNull(parsed.path)).canonicalFile
        require(file.parentFile == splitDirectory.canonicalFile && file.extension == "xsplit")
        return file
    }

    suspend fun openSplitFile(uri:String?=null,explicitlyDiscarded:Set<OpenDiscard> = emptySet()):Boolean {
        acceptPresentationIntent()
        val cap=prepareNativeSplitFile(uri,explicitlyDiscarded) ?: return false
        return try {
            cap.commit {cap.current()}.also {if(it) persistNativeSplitPresentation()}
        } finally {cap.close()}
    }

    suspend fun openSingleFromHome(uri:String,name:String?,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
                                   stillCurrent:()->Boolean={true},beforeAdopt:(()->Boolean)?=null,onAdopted:()->Unit={}):Boolean {
        val kind=if(DocumentKind.ofName(name ?: "")==DocumentKind.CANVAS) DocumentKind.CANVAS else DocumentKind.NOTE
        return openNative(uri,name,kind,true,explicitlyDiscarded,externalFinalProof=stillCurrent,beforeAdopt=beforeAdopt,onAdopted=onAdopted)
    }

    private class OpenSlot(val pane:Editor,val owner:Editor,val model:Any,val canvas:Boolean,val open:Boolean)
    private class OpenReadStamp(private val slot:OpenSlot) {
        private val revision=revision()
        private val path=path()
        private val noteWrite=slot.owner.noteWriteJob
        private val canvasWrite=slot.owner.canvasWriteJob
        private fun revision()=when(val model=slot.model) {
            is Document->model.bodyRevision
            is com.xnotes.core.infinite.InfiniteDocument->model.bodyRevision
            else->error("Unknown open document model")
        }
        private fun path()=when(val model=slot.model) {
            is Document->model.path
            is com.xnotes.core.infinite.InfiniteDocument->model.path
            else->error("Unknown open document model")
        }
        fun isCurrent()=slot.pane.sessionOwner.isCurrent() && slot.owner.sessionOwner.isCurrent() &&
            revision()==revision && path()==path && slot.owner.noteWriteJob===noteWrite &&
            slot.owner.canvasWriteJob===canvasWrite
    }
    private fun captureOpenSlots(whole:Boolean):List<OpenSlot> {
        val panes=if(whole) (listOf(this)+openPanes).distinct() else listOf(this)
        return panes.map {ed->val owner=ed.documentOwner
            OpenSlot(ed,owner,if(owner.canvasOpen) owner.infinite.document else owner.state.document,ed.canvasOpen,ed.noteOpen)}
    }
    private fun sameOpenSlots(slots:List<OpenSlot>,whole:Boolean):Boolean {
        val current=captureOpenSlots(whole)
        return slots.size==current.size && slots.zip(current).all {(a,b)->
            a.pane===b.pane && a.owner===b.owner && a.model===b.model && a.canvas==b.canvas && a.open==b.open}
    }
    private fun readyToAdopt(slots:List<OpenSlot>,whole:Boolean,discarded:Set<OpenDiscard>,request:NativeOpenRequest?,retainedOwner:Editor?=null):Boolean {
        if(request!=null && !nativeOpenCurrent(request) || !sameOpenSlots(slots,whole) || nativeOpenPenInContact()) return false
        if (slots.any { it.pane.sessionWriteJob?.isActive == true || it.pane.noteWriteJob?.isActive == true || it.pane.canvasWriteJob?.isActive == true }) return false
        for(slot in slots.filter {it.open}.distinctBy {it.owner}) {
            val ed=slot.owner
            if(ed.noteWriteJob?.isActive==true || ed.canvasWriteJob?.isActive==true) return false
            val explicit=ed!==retainedOwner && discarded.any {it.owner===ed && it.applies()}
            if (ed.sessionWriteJob?.isActive == true || ed.sharedPeer()?.sessionWriteJob?.isActive == true) return false
            if (!explicit && if (ed.canvasOpen) ed.infiniteOrNull?.hasPendingContentTransaction == true
                else ed.noteTransactionsPending(ed.state.document)) return false
            if(ed!==retainedOwner && !explicit && (ed.requiresIndependentSave || if(ed.canvasOpen) ed.infinite.document.dirty else ed.state.document.dirty)) return false
        }
        return true
    }
    private suspend fun settleOpenSlots(slots:List<OpenSlot>,whole:Boolean,discarded:Set<OpenDiscard>,request:NativeOpenRequest?,
                                        cleanOnly:Boolean=false,retainedOwner:Editor?=null,preserveRetainedInput:Boolean=false):Boolean {
        fun current()=(request==null || nativeOpenCurrent(request)) && sameOpenSlots(slots,whole)
        if(!current() || nativeOpenPenInContact()) return false
        for (ed in slots.map { it.pane }.distinct()) {
            ed.noteWriteJob?.join()
            ed.canvasWriteJob?.join()
            ed.awaitSessionEncoders()
            if (!current()) return false
        }
        val panes=slots.filter {it.open}.map {it.pane}
        val owners = panes.map { it.documentOwner }.toSet()
        if (discarded.any { it.owner!==retainedOwner && it.owner in owners && !it.applies() }) {
            say(appContext.getString(R.string.native_open_changed)); return false
        }
        val discardOwners = discarded.filter { it.owner!==retainedOwner && it.owner in owners && it.applies() }.map { it.owner }.toSet()
        for(ed in panes) {
            if (ed.documentOwner in discardOwners) continue
            if(preserveRetainedInput && ed.documentOwner===retainedOwner) continue
            AudioRecording.stopFor(ed)
            if(ed.canvasOpen) {AudioRecording.stopFor(ed.infinite);ed.infinite.commitText()}
            else {ed.commitText();ed.flowText.endSession()}
        }
        for(ed in panes.map {it.documentOwner}.distinct()) {
            if(!current()) return false
            if(ed===retainedOwner) {
                val stable=if(ed.canvasOpen) ed.awaitCanvasCapture(ed.infinite.document)
                    else ed.awaitNoteCapture(ed.state.document,preserveInput=preserveRetainedInput)
                if(!stable) return false
                continue
            }
            if(discarded.any {it.owner===ed && it.applies()}) continue
            if(cleanOnly) {
                ed.noteDebounceJob?.cancel()
                if(ed.canvasOpen || !ed.awaitNoteCapture(ed.state.document) || ed.state.document.dirty || ed.requiresIndependentSave) return false
            } else if(!ed.flushSplitDocument()) {say(appContext.getString(R.string.err_save_note));return false}
        }
        for (ed in panes) ed.awaitSessionEncoders()
        // No policy for discarding an already-written/pending save is guessed here.
        if(!readyToAdopt(slots,whole,discarded,request,retainedOwner)) {if(current()) say(appContext.getString(R.string.native_open_changed));return false}
        return true
    }
    private suspend fun detachWorkspaceForOpen(explicitlyDiscarded:Set<OpenDiscard>):Boolean {
        val slots=captureOpenSlots(true)
        if(!settleOpenSlots(slots,true,explicitlyDiscarded,null)) return false
        if(!readyToAdopt(slots,true,explicitlyDiscarded,null)) return false
        detachSettledWorkspace();return true
    }
    private fun detachSettledWorkspace() {
        val closing=openPanes.toList()
        if(inSplit) saveSplitWorkspace()
        for(ed in closing) {
            ed.invalidateNativeOpen();ed.retireNoteEditSource();ed.retireCanvasEditSource();ed.resetPenButtons();AudioPlayback.closeFor(ed)
            ed.infiniteOrNull?.let {AudioPlayback.closeFor(it)}
            if(!ed.canvasOpen) ed.saveViewState()
            if(ed.sharedOwner!=null) ed.leaveSharedDocument()
            ed.noteDebounceJob?.cancel();ed.autosaveUri=null;ed.canvasAutosaveUri=null;ed.canvasOpen=false;ed.noteOpen=false
        }
    }

    suspend fun openSavedSplit(snapshot:org.json.JSONObject?=null):Boolean {
        if(openPanes.isNotEmpty()) return false
        acceptPresentationIntent()
        val cap=if(snapshot==null) prepareNativeSplitFile() else {
            when(val entry=SplitOpenCodec.parse(snapshot.toString().toByteArray(Charsets.UTF_8),allowLegacyFormat=true)) {
                is SplitOpenRequest.Native->prepareNativeSplitRequest(entry.request)
                SplitOpenRequest.LegacyMapSplit->{message=appContext.getString(R.string.legacy_map_unsupported);null}
                null->null
            }
        } ?: return false
        return try {
            cap.commit {cap.current()}.also {if(it) persistNativeSplitPresentation()}
        } finally {cap.close()}
    }

    suspend fun restoreSplitWorkspace() {
        val json = splitWorkspace.read()
        if (!json.optBoolean("secondOpen")) return
        // An old arrangement cannot replace a protected actual cache with its remembered file.
        if(requiresIndependentSave && (json.optString("primaryId")!=visibleDocumentId ||
                json.optString("primaryPath").takeIf {it.isNotBlank()}?.let(::documentKey)!=visibleDocumentUri?.let(::documentKey))) return
        if (json.optBoolean("primaryOpen") && restoredPagedSession) noteOpen = true
        // A workspace that paired a canvas reopens only the primary pane's own session.
        if (splitIncludesCanvas(json)) return
        splitReversed = json.optBoolean("reversed")
        splitRatio = json.optDouble("ratio", 0.5).toFloat().coerceIn(0.18f, 0.82f)
        splitSideBySide = if (json.has("sideBySide")) json.optBoolean("sideBySide") else null
        if (json.optBoolean("primaryOpen") && json.optString("primaryId").isNotBlank() && json.optString("primaryId") != visibleDocumentId) {
            missingDocument=MissingDocument(json.optString("primaryId"),json.optString("primaryPath"),json,"primary")
            noteOpen=true
        }
        val second = secondaryPane()
        if (json.optBoolean("shared")) {
            if (missingDocument != null || !noteOpen || canvasOpen || (if(json.optString("primaryId").isNotBlank()) json.optString("primaryId") != visibleDocumentId else json.optString("primaryPath") != (visibleDocumentUri ?: ""))) {
                second.missingDocument = MissingDocument(json.optString("secondId"),json.optString("secondPath"),json,"second")
                second.noteOpen=true
                return
            }
            second.openSharedView(this)
            json.optJSONObject("primaryView")?.let { installViewOverrides(com.xnotes.platform.ViewOverridesJson.read(it)) }
            json.optJSONObject("secondView")?.let { second.installViewOverrides(com.xnotes.platform.ViewOverridesJson.read(it)) }
            state.pendingInitialView = InitialView.Restore(
                json.optDouble("primaryZoom", 1.0).coerceIn(0.05, 20.0),
                json.optDouble("primaryX", 0.0), json.optDouble("primaryY", 0.0),
            )
            state.didInitialFit = false
            second.state.pendingInitialView = InitialView.Restore(
                json.optDouble("zoom", 1.0).coerceIn(0.05, 20.0),
                json.optDouble("x", 0.0), json.optDouble("y", 0.0),
            )
            second.state.didInitialFit = false
        } else {
            second.restoreSession()
            if (second.restoredPagedSession) second.noteOpen = true
            if(second.requiresIndependentSave && (json.optString("secondId")!=second.visibleDocumentId ||
                    json.optString("secondPath").takeIf {it.isNotBlank()}?.let(::documentKey)!=second.visibleDocumentUri?.let(::documentKey))) return
            if (if(json.optString("secondId").isNotBlank()) json.optString("secondId") != second.visibleDocumentId else json.optString("secondPath") != (second.visibleDocumentUri ?: "")) second.noteOpen = false
        }
        if (!second.noteOpen) {
            second.missingDocument = MissingDocument(json.optString("secondId"),json.optString("secondPath"),json,"second")
            second.noteOpen=true
        }
        focusedPane = if (json.optString("focused") == Pane.SECONDARY.name) Pane.SECONDARY else Pane.PRIMARY
    }

    var secondary: Editor? by mutableStateOf(null)
        private set

    var sibling: Editor? = null
        private set

    var splitRatio by mutableStateOf(0.5f)

    var focusedPane by mutableStateOf(Pane.PRIMARY)

    private fun splitIncludesCanvas(json: org.json.JSONObject): Boolean =
        json.optBoolean("primaryCanvas") || json.optBoolean("secondCanvas")

    val inSplit: Boolean get() = secondary?.noteOpen == true && noteOpen

    val active: Editor
        get() {
            val other = secondary ?: return this
            if (focusedPane == Pane.SECONDARY && other.noteOpen) return other
            if (!noteOpen && other.noteOpen) return other
            return this
        }

    val openPanes: List<Editor>
        get() = listOfNotNull(takeIf { it.noteOpen }, secondary?.takeIf { it.noteOpen })

    fun secondaryPane(): Editor = secondary ?: Editor(viewContext, Pane.SECONDARY).also {
        it.keyActions = keyActions // the shortcuts already resolve their target pane themselves
        it.penMemory = penMemory
        it.sibling = this
        sibling = it
        secondaryStarted = false
        secondary = it
    }

    fun abandonSecondary() {
        val other = secondary ?: return
        if (other.noteOpen) return
        secondaryStarted = true // it is not coming, so let the release go through
        releaseClosedSecondary()
    }

    fun copyToolSettingsFrom(source: Editor) {
        if (source === this) return
        val sourceCanvas = source.infiniteOrNull?.takeIf { source.canvasOpen }
        val selected = sourceCanvas?.tool ?: source.tool
        val colors = sourceCanvas?.toolbarColors ?: source.toolbarColors
        val colorIndex = sourceCanvas?.activeColorIndex ?: source.activeColorIndex
        val color = sourceCanvas?.inkColor ?: source.controller.inkColor
        val shape = sourceCanvas?.shapeConfig ?: source.shapeConfig
        val configs = ToolDefaults.persistedTools.associateWith { sourceCanvas?.toolConfig(it) ?: source.controller.configFor(it) }
        toolbarColors = colors.toList()
        otherSwatches = source.otherSwatches
        swatchesDark = source.swatchesDark
        toolbarColorCount = sourceCanvas?.toolbarColorCount ?: source.toolbarColorCount
        activeColorIndex = colorIndex
        configs.forEach { (tool, config) -> controller.setToolConfig(tool, config) }
        controller.inkColor = color
        shapeConfig = shape
        controller.shapeConfig = shape
        if (canvasOpen) {
            val canvas = infinite
            canvas.toolbarColors = colors.toList()
            canvas.toolbarColorCount = toolbarColorCount
            configs.forEach { (tool, config) -> canvas.setToolConfig(tool, config) }
            canvas.useWorkspaceInk(colorIndex, color)
            canvas.armShapeConfig(shape)
            val supported = selected.isStroke || selected in setOf(Tool.ERASER, Tool.PAN, Tool.SELECT, Tool.LASSO, Tool.SHAPE, Tool.TAPE, Tool.TEXT, Tool.TEXT_BOX, Tool.SCREENSHOT)
            canvas.armTool(if (supported) selected else Tool.PAN)
        } else selectTool(if (selected == Tool.MARKUP && !hasPdf) Tool.PAN else selected)
    }

    fun closePane(target: Editor) {
        if (openPanes.any { it.stylusInContact }) return
        if (inSplit) saveSplitWorkspace()
        val remaining = openPanes.firstOrNull { it !== target }
        val source = active
        val snapshot = source.penSnapshot
        // Closing a shared owner retains its editor and retires the peer instead.
        val receiver = if (remaining != null && target.sharedOwner == null && target.sharedPeer() === remaining) target else remaining
        source.resetPenButtons()
        target.resetPenButtons()
        receiver?.copyToolSettingsFrom(source)
        target.goHome()
        receiver?.let {
            it.inheritPenInput(snapshot)
            focusedPane = it.pane
        }
    }

    internal fun nativeRestoreHint():NativeRestoreHint? {
        val owner=documentOwner
        if(!noteOpen || missingDocument!=null || !sessionOwner.isCurrent() || !owner.sessionOwner.isCurrent()) return null
        return if(canvasOpen) {
            if(!owner.canvasOpen) return null
            val model=owner.infinite.document
            NativeRestoreHint(model.identity.documentId,model.path,DocumentKind.CANVAS)
        } else {
            if(owner.canvasOpen || state.document!==owner.state.document) return null
            val model=owner.state.document
            NativeRestoreHint(model.identity.documentId,model.path,DocumentKind.NOTE)
        }
    }
    private fun matchesRestoreIdentity(hint:NativeRestoreHint,documentId:String,path:String?,kind:DocumentKind):Boolean {
        val original=hint.path
        return hint.documentId==documentId && hint.kind==kind &&
            (if(original==null || path==null) original==path else documentKey(original)==documentKey(path))
    }
    internal fun matchesNativeRestoreHint(hint:NativeRestoreHint):Boolean {
        val actual=nativeRestoreHint() ?: return false
        return matchesRestoreIdentity(hint,actual.documentId,actual.path,actual.kind)
    }

    private fun nativePresentationSlots():List<PaneIdentity> = hostParkingPanes().map {slot->
        val owner=slot.documentOwner
        val canvas=owner.infiniteOrNull?.takeIf {owner.canvasOpen}
        val modelToken=if(slot.canvasOpen) slot.infinite.presentationModelIdentity else slot.presentationModelIdentity
        val ownerModelToken=canvas?.presentationModelIdentity ?: owner.presentationModelIdentity
        PaneIdentity(slot.pane,slot.presentationRuntimeIdentity,owner.presentationRuntimeIdentity,
            modelToken,ownerModelToken,slot.noteOpen,if(slot.canvasOpen) DocumentKind.CANVAS else DocumentKind.NOTE,
            canvas?.document?.identity?.documentId ?: owner.state.document.identity.documentId,
            (if(owner.canvasOpen) canvas?.document?.path else owner.state.document.path)?.let(::documentKey),
            slot.sessionAdoptionSequence,owner.sessionAdoptionSequence,
            slot.sessionOwner.isCurrent() && owner.sessionOwner.isCurrent() &&
                slot.canvasOpen==owner.canvasOpen && (slot.canvasOpen || slot.state.document===owner.state.document))
    }
    internal fun captureNativePresentationIdentity():List<PaneIdentity> {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        return root.nativePresentationSlots()
    }
    internal fun matchesNativePresentationIdentity(ticket:List<PaneIdentity>):Boolean {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        val actual=root.nativePresentationSlots()
        return ticket.all {it.current} && actual.all {it.current} && ticket==actual
    }

    internal suspend fun prepareDetachPane(target:Editor,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
                                                stillCurrent:()->Boolean={true},allowCanvasHome:Boolean=false):PreparedPaneDetach? {
        val root=sibling?.takeIf {it.secondary===this} ?: this
        if(root!==this) return root.prepareDetachPane(target,explicitlyDiscarded,stillCurrent,allowCanvasHome)
        if(!stillCurrent() || target!==this && target!==secondary || target.canvasOpen && !allowCanvasHome) return null
        val all=hostParkingSlots()
        val ownedPeer=target.sharedPeer()?.takeIf {target.sharedOwner==null}
        val retired=ownedPeer ?: target
        val remaining=if(ownedPeer!=null) target else openPanes.firstOrNull {it!==target}
        val retainedOwner=target.documentOwner.takeIf {ownedPeer!=null || target.sharedOwner!=null}
        val slots=target.captureOpenSlots(false)
        if(!target.settleOpenSlots(slots,false,explicitlyDiscarded,null,retainedOwner=retainedOwner)) return null
        val stamps=all.map(::OpenReadStamp)
        fun current()=stillCurrent() && sameHostParkingSlots(all) && stamps.all {it.isCurrent()} &&
            all.none {mapSourceParkingInputBusy(it)} &&
            target.readyToAdopt(slots,false,explicitlyDiscarded,null,retainedOwner)
        if(!current()) return null
        return PreparedPaneDetach(PaneDetach(remaining?.pane,retired.pane),::current) {
            // Closing an owner keeps the same model/history and adopts the peer's physical reading position.
            val position=ownedPeer?.readingPosition()
            retired.invalidateNativeOpen();retired.retireNoteEditSource();retired.retireCanvasEditSource()
            retired.resetPenButtons();AudioPlayback.closeFor(retired)
            retired.infiniteOrNull?.let {AudioPlayback.closeFor(it)}
            if(!retired.canvasOpen) retired.saveViewState()
            if(retired.sharedOwner!=null) retired.leaveSharedDocument()
            retired.noteDebounceJob?.cancel();retired.autosaveUri=null;retired.canvasAutosaveUri=null
            retired.canvasOpen=false;retired.noteOpen=false;retired.missingDocument=null
            if(position!=null) target.restoreReadingPosition(position)
            remaining?.let {focusedPane=it.pane}
        }
    }
    internal suspend fun detachPane(target:Editor,explicitlyDiscarded:Set<OpenDiscard> = emptySet(),
                                         stillCurrent:()->Boolean={true},allowCanvasHome:Boolean=false):PaneDetach? =
        prepareDetachPane(target,explicitlyDiscarded,stillCurrent,allowCanvasHome)?.commit()

    private val penSnapshot: com.xnotes.pen.PenInputSnapshot
        get() = if (canvasOpen) infinite.penSnapshot else proPenInput.snapshot

    private fun inheritPenInput(snapshot: com.xnotes.pen.PenInputSnapshot) {
        if (canvasOpen) infinite.inheritPenInput(snapshot) else proPenInput.inherit(snapshot)
    }

    private fun focusForPenInput(event: android.view.MotionEvent) {
        observeHostInput(event)
        if (!noteOpen || event.actionMasked !in listOf(android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_POINTER_DOWN, android.view.MotionEvent.ACTION_HOVER_ENTER,
                android.view.MotionEvent.ACTION_HOVER_MOVE, android.view.MotionEvent.ACTION_BUTTON_PRESS,
                android.view.MotionEvent.ACTION_BUTTON_RELEASE)) return
        if (!com.xnotes.pen.PenSignals.isPen(event)) return
        val workspace = sibling?.takeIf { it.secondary === this } ?: this
        if (workspace.active === this || workspace.openPanes.any { it.stylusInContact }) return
        workspace.focusPane(pane)
    }

    fun focusPane(pane: Pane) {
        if (focusedPane != pane) {
            if (active.stylusInContact) return
            val previous = active
            if (previous.canvasOpen) previous.infinite.commitText() else previous.commitText()
            previous.flowText.endSession()
            previous.controller.clearSelection()
            if (previous.canvasOpen) previous.infinite.clearHover() else previous.controller.clearHover()
            val snapshot = previous.penSnapshot
            previous.resetPenButtons()
            val next = if (pane == Pane.SECONDARY) secondary else this
            next?.copyToolSettingsFrom(previous)
            next?.inheritPenInput(snapshot)
            focusedPane = pane
        }
    }

    private var secondaryStarted = false

    fun releaseClosedSecondary() {
        val other = secondary ?: return
        if (other.noteOpen) { secondaryStarted = true; return }
        if (!secondaryStarted) return
        secondaryStarted = false
        other.invalidateNativeOpen();other.retireNoteEditSource();other.retireCanvasEditSource()
        com.xnotes.platform.MathRendering.removeListener(other.mathLanded)
        other.closeSearchSession()
        other.pdfSource?.close()
        other.pdfSource = null
        other.state.invalidateAllCaches()
        other.pageThumbs.evictAll()
        other.noteThumbs.evictAll()
        other.sibling = null
        sibling = null
        secondary = null
        focusedPane = Pane.PRIMARY
    }

    private val app: Editor get() = presentationRoot()

    internal val filesDir: java.io.File get() = appContext.filesDir

    private var tabsOrNull: OpenTabs? = null

    val tabs: OpenTabs get() = app.let { p -> p.tabsOrNull ?: OpenTabs(p).also { p.tabsOrNull = it; it.enabled = p.settings.prefs.openInTabs } }

    private var trayOrNull: Tray? = null

    val tray: Tray get() = app.let { p -> p.trayOrNull ?: Tray(com.xnotes.platform.JsonStore(java.io.File(p.filesDir, "tray.json"))).also { p.trayOrNull = it } }

    fun displayNameOf(uri: String): String? = queryDisplayName(android.net.Uri.parse(uri))

    val holdsUnsavedEdits: Boolean get() = noteOpen && missingDocument == null &&
        if (canvasOpen) infinite.document.dirty && canvasAutosaveUri == null
        else documentOwner.state.document.dirty && documentOwner.autosaveUri == null

    fun folderUriOf(uri: String): String? {
        val root = browseRoot ?: return null
        if (!isUnderTree(uri, root)) return null
        val parent = parentDocIdOf(uri) ?: return null
        return android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(root), parent).toString()
    }

    fun goHomeAll(explicitlyDiscarded: Set<OpenDiscard> = emptySet()) {
        replaceWhenSaved(explicitlyDiscarded, whole = true) {
            detachSettledWorkspace()
        }
    }

    fun goHome() {
        acceptPresentationIntent()
        if (presentationRoot().onPresentationIntent != null) {
            val root = presentationRoot()
            val request = ++replacementSequence
            val discard = documentOwner.recoveredDiscard?.takeIf { it.applies() }
            autosaveScope.launch {
                fun current() = replacementSequence == request && sessionOwner.isCurrent()
                val pane = root.prepareDetachPane(this@Editor, setOfNotNull(discard), ::current, allowCanvasHome = canvasOpen)
                pane?.commit { current() && pane.current() }
            }
            return
        }
        goHomeLegacy()
    }

    private fun goHomeLegacy() {
        invalidateNativeOpen()
        resetPenButtons()
        AudioRecording.stopFor(this)
        infiniteOrNull?.let { AudioRecording.stopFor(it) }
        AudioPlayback.closeFor(this)
        infiniteOrNull?.let { AudioPlayback.closeFor(it) }
        if (sharedOwner != null) {
            val owner = documentOwner
            val closing = state.document
            commitText()
            flowText.endSession()
            fun closeBorrowedView() {
                if (sharedOwner !== owner || state.document !== closing || !owner.noteOpen || owner.state.document!==closing) return
                leaveSharedDocument()
                noteOpen = false

            }
            if(owner.requiresIndependentSave) owner.autosaveScope.launch {
                owner.noteWriteJob?.join()
                owner.awaitSessionEncoders()
                if(owner.awaitNoteCapture(closing)) closeBorrowedView()
            } else owner.flushThen(showOverlay = true) {closeBorrowedView()}
            return
        }
        val linked = sharedPeer()
        if (linked != null) {
            linked.commitText()
            linked.flowText.endSession()
            val position = InitialView.Restore(linked.state.zoom, linked.state.scrollX, linked.state.scrollY)
            val overrides = linked.viewOverrides
            linked.goHome()
            installViewOverrides(overrides)
            state.pendingInitialView = position
            state.didInitialFit = false
            view.requestRender()
            return // retain the remaining view using the same save owner
        }
        resetPenButtons()
        if (!noteOpen) return
        setAutoScroll(false)
        // Closing the note places a recording still going, before the note is saved.
        AudioRecording.stopFor(this)
        infiniteOrNull?.let { AudioRecording.stopFor(it) }
        AudioPlayback.closeFor(this)
        infiniteOrNull?.let { AudioPlayback.closeFor(it) }
        if (canvasOpen) {
            val closing=infinite.document
            infinite.commitText() // an open label goes down with what was typed
            flushCanvasThen(showOverlay = true) {
                if(!canvasOpen || infiniteOrNull?.document!==closing) return@flushCanvasThen
                invalidateNativeOpen();retireCanvasEditSource()
                canvasAutosaveUri = null
                canvasOpen = false
                noteOpen = false

            }
            return
        }
        commitText() // commit an open text box before leaving (also hides its keyboard)
        flowText.endSession() // end any live flow caret (flushes typing, hides the keyboard)
        saveViewState() // remember this folder note's view before leaving
        val closing=state.document
        flushThen(showOverlay = true) {
            if(canvasOpen || state.document!==closing) return@flushThen
            invalidateNativeOpen();retireNoteEditSource()
            // Regenerate this folder note's grid tile now that editing is done (off-thread, low priority);
            // a non-folder note (no autosave binding) isn't in the explorer, so there's nothing to do.
            autosaveUri?.let { uri -> autosaveScope.launch { regenerateClosedNoteThumb(uri) } }
            autosaveUri = null
            noteOpen = false
            endReadOnly()

        }
    }
}

internal data class PaneIdentity(
    val pane:Pane,
    val runtimeToken:Any,
    val ownerToken:Any,
    val modelToken:Any,
    val ownerModelToken:Any,
    val open:Boolean,
    val kind:DocumentKind,
    val documentId:String,
    val path:String?,
    val adoptionGeneration:Long,
    val ownerAdoptionGeneration:Long,
    val current:Boolean,
)
