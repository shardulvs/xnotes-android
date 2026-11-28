package com.xnotes.ui

import com.xnotes.sync.OpenNotes
import com.xnotes.sync.SyncManager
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
import com.xnotes.core.model.FunctionSpec
import com.xnotes.core.model.Document
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.MarkupType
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
import com.xnotes.core.model.deepCopyAll
import com.xnotes.core.model.snapshot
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
import com.xnotes.core.text.PlainMath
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
import com.xnotes.format.FileWindow
import com.xnotes.format.SvgColors
import com.xnotes.format.XNoteFormatException
import com.xnotes.format.XnotesPdf
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidSurfaceFactory
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.settings.ExplorerSortKey
import com.xnotes.settings.ExplorerView
import com.xnotes.sync.LocalNoteStore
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
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.xnotes.core.model.sourcePoint
import com.xnotes.core.model.displayRects
import com.xnotes.core.model.displayMarkup

/**
 * The app-side glue between the imperative canvas (CanvasView + CanvasState +
 * InteractionController + History) and the Compose chrome. Exposes Compose-
 * observable state and the actions the toolbar/menus invoke.
 */
/** Target of the long-press paste context menu (viewport position + paste point). */
/**
 * Where a long press landed. [locked] is the pinned item under it, if there was one, and it turns
 * the menu into a single offer to release that item.
 */
data class ContextMenuTarget(
    val viewportX: Double,
    val viewportY: Double,
    val content: com.xnotes.core.geometry.Pt,
    val locked: com.xnotes.core.model.CanvasItem? = null,
)

/**
 * One entry (folder or .xnote file) in the in-app explorer. [documentUri] is a SAF document URI.
 * [modified] is SAF's last-modified time; [created] is the app-tracked creation time used for grid
 * ordering (SAF exposes no creation time — see [CreationTimeStore]). [parentDocId] is the listing
 * folder (where colour writes go), and [color] is the item's explorer colour code, if any.
 */
/** An item link to another stored file: this prefix, then the file's path below the top folder. */
const val DOCUMENT_LINK = TextItem.DOCUMENT_LINK

/** What a document link shows when its label is hidden: a page with an arrow out of it. */
private const val DOCUMENT_LINK_ICON = """<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="#1E88E5" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><path d="M14 3v6h6"/><path d="M9 15l6-6M11 9h4v4"/></svg>"""

data class BrowseEntry(
    val name: String,
    val documentUri: String,
    val isDir: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
    val created: Long = 0,
    val parentDocId: String = "",
    val color: Rgba? = null,
    val description: String? = null,
)

/**
 * How a picked file should be imported: as a PDF-backed note, an image note, a text note (extracted
 * from txt/csv/rtf/html/docx/xlsx/epub), or an existing `.xnote`/`.xcanvas` opened as-is.
 */
enum class ImportKind {
    PDF, IMAGE, TEXT, OPEN,

    /** An e-book, copied in as it is and read in the reader. */
    BOOK;

    companion object {
        /** The document extensions the "Import file" action understands (for the picker + UI hint). */
        val IMPORT_EXTENSIONS = listOf("pdf", "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg",
            "tex", "txt", "md", "markdown", "csv", "rtf", "html", "htm", "xml", "epub", "fb2", "mobi", "azw", "azw3", "prc", "docx", "xlsx", "pptx", "ppt", "odt")

        private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "heif")
        private val TEXT_EXT = setOf("tex", "txt", "md", "markdown", "csv", "rtf", "html", "htm", "xml", "docx", "xlsx", "pptx", "ppt", "odt")

        /** Classify a picked file by extension (then mime) into the importer that should handle it. */
        fun classify(name: String, mime: String?): ImportKind {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext == "xnote" || ext == "xcanvas" -> OPEN
                ext == "pdf" || mime == "application/pdf" -> PDF
                com.xnotes.core.util.ReaderKind.isBook(name) -> BOOK
                ext in IMAGE_EXT || mime?.startsWith("image/") == true -> IMAGE
                ext in TEXT_EXT || mime?.startsWith("text/") == true -> TEXT
                else -> TEXT // best effort for unknown types
            }
        }
    }
}

/** Every note and canvas under a folder, and the names of the folders they sit in, by document id. */
class TreeFiles(val files: List<BrowseEntry>, val folderNames: Map<String, String>)

/** The document an export of [picked] writes as a plain PDF; null when it takes a zip, for several items or any folder. */
fun lonePdf(picked: List<BrowseEntry>): BrowseEntry? = picked.singleOrNull()?.takeIf { !it.isDir }

/**
 * A deleted note, canvas or folder waiting in Trash. [entry] is the item where it now lies; [path] names the
 * folders it was deleted from, below the top folder, so it can go back even on another device.
 */
class TrashItem(val wrapperDocId: String, val entry: BrowseEntry, val path: List<String>, val deleted: Long)

/** A document from Recent as the explorer shows it: the file now, when it was opened and the folder it sits in. */
class RecentEntry(val entry: BrowseEntry, val opened: Long, val where: String?)

/** A picked file awaiting a name before it's saved into the explorer's current folder. */
data class PendingImport(
    val kind: ImportKind,
    val defaultName: String,
    val uri: String,
    /** Original file name (with extension) and MIME, kept so the text importer can pick a parser. */
    val sourceName: String = "",
    val mime: String = "",
    /** The folder to save into instead of the explorer's current one, and the name prompt's title (Convert to note). */
    val parentDocId: String? = null,
    val title: String? = null,
    /** A .md opened or shared from another app, read as Paste as Markdown reads it. */
    val markdown: Boolean = false,
)

/** How far a multi-file PDF import has got; drives the count in the import dialog. */
data class ImportProgress(val done: Int, val total: Int)

/** Which version of a PDF changed in another app a note is made from: the note xnotes left in it, or its pages now. */
enum class PdfVersion { OURS, THEIRS }

/** Per-folder colour sidecar: a hidden ".xnote" dir holding "colors.json" (item name -> hex). */
private const val SIDECAR_DIR = ".xnote"
private const val SIDECAR_FILE = "colors.json"
/** In the root folder's sidecar only: the names given to colour codes, so they sync with the notes. */
private const val COLOR_NAMES_FILE = "color-names.json"
/** Beside colors.json: the user's short description of each folder in it (item name -> text). */
private const val DESCRIPTIONS_FILE = "descriptions.json"

/** The most a settings backup's entry may hold: fonts are the largest thing in one. */
private const val SETTINGS_ENTRY_MAX = 32L * 1024 * 1024

/** The math models' training inside a settings backup. */
private const val MATH_TRAINING_ENTRY = "math-training.json"

/** The top folder's sidecar file naming the notes pinned to the top of it. */
private const val PINS_FILE = "pins.json"

/** Inside the top folder's sidecar: deleted items, each in a folder of its own with a [TRASH_INFO] beside it. */
private const val TRASH_DIR = "trash"
private const val TRASH_INFO = "trash.json"

/** Inside the top folder's sidecar: the template library, made on the first import. */
private const val TEMPLATES_DIR = "templates"

/** Notes saved as templates, in the top folder's sidecar so they sync but never list among notes. */
private const val NOTE_TEMPLATES_DIR = "note-templates"

/** How long after a tap its settings change is written, clear of the 150 ms animations it starts. */
private const val SETTINGS_SAVE_DELAY_MS = 400L

/** How many opened documents Recent remembers. */
private const val RECENT_MAX = 40

/** How long the view must sit still before a PDF text selection's menu shows again. */
private const val PDF_TEXT_MENU_SETTLE_MS = 250L

/** Text handed to another app's text action at most, well inside what an intent can carry. */
private const val PROCESS_TEXT_MAX = 100_000

/** Ctrl shortcuts a focused text field keeps for itself (select, clipboard, undo, word moves). */
private val FIELD_CTRL_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_A, android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_V,
    android.view.KeyEvent.KEYCODE_X, android.view.KeyEvent.KEYCODE_Z, android.view.KeyEvent.KEYCODE_Y,
    android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    android.view.KeyEvent.KEYCODE_DEL, android.view.KeyEvent.KEYCODE_FORWARD_DEL,
)

/** Ctrl shortcuts that change a note, which a read-only note leaves alone. */
private val CTRL_EDIT_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_Z, android.view.KeyEvent.KEYCODE_X, android.view.KeyEvent.KEYCODE_V,
    android.view.KeyEvent.KEYCODE_D, android.view.KeyEvent.KEYCODE_G, android.view.KeyEvent.KEYCODE_A,
    android.view.KeyEvent.KEYCODE_LEFT_BRACKET, android.view.KeyEvent.KEYCODE_RIGHT_BRACKET,
)

/** Plain keys that change a note or arm a tool, left alone while it is read-only. */
private val EDIT_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DEL, android.view.KeyEvent.KEYCODE_FORWARD_DEL,
    android.view.KeyEvent.KEYCODE_P, android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_H,
    android.view.KeyEvent.KEYCODE_E, android.view.KeyEvent.KEYCODE_V, android.view.KeyEvent.KEYCODE_L,
    android.view.KeyEvent.KEYCODE_S, android.view.KeyEvent.KEYCODE_T,
)

/** How far off an address written in a PDF's text a tap may land and still open it. */
private const val AUTO_LINK_SLOP_DP = 4.0

/** How near ink a finger tap during playback may land to play from it. */
private const val INK_TAP_DP = 8.0

/** Room kept round ink the view follows to. */
private const val FOLLOW_MARGIN_DP = 64.0

/** Past this many on one page, ink the playhead crossed rebuilds off-thread rather than repainting inline. */
private const val MANY_CROSSED = 64

/** A markdown file bigger than this is not notes; the import refuses it rather than lay out a book. */
private const val MAX_MARKDOWN_BYTES = 8 * 1024 * 1024

/** Page-adding passes for an imported markdown note; one is exact unless the pages differ in size. */
private const val MARKDOWN_PAGE_PASSES = 4

/** How far a markup's note window stands off the markup. */
private const val NOTE_PEEK_GAP_DP = 10.0

/** How far in from the view's edges a markup's note window opens, at least. */
private const val NOTE_PEEK_MARGIN_DP = 8.0

/** The one thread every pane's search scans on, at background priority. */
private val searchWorker: java.util.concurrent.Executor by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "xnotes-search").apply { isDaemon = true }
    }
}


/** Recent as last set here, read only so both panes of a split recompose on a change; the list itself lives in settings. */
private val sharedRecents = androidx.compose.runtime.mutableStateOf<List<com.xnotes.settings.RecentDoc>?>(null)

/** Saved zooms as last set here, read only so both panes recompose on a change; the list lives in settings. */
private val sharedFavoriteZooms = androidx.compose.runtime.mutableStateOf<List<Float>?>(null)

/** The pencilcase as last set here, read only so both panes recompose on a change; the list lives in settings. */
private val sharedPencilcase = androidx.compose.runtime.mutableStateOf<List<com.xnotes.core.tools.PencilcaseItem>?>(null)

/** The tabs as last set here, read only so both panes recompose on a change; the list lives in settings. */
private val sharedTabs = androidx.compose.runtime.mutableStateOf<List<com.xnotes.settings.OpenTab>?>(null)

/**
 * Which pane of a split view an editor drives. [PRIMARY] is the app's one editor in the ordinary
 * single-note case and the first pane of a split; [SECONDARY] is the second pane, built only when a
 * split opens. The two differ in the app-level chrome they own, not in what they can edit: the
 * secondary never purges the shared temp dirs (the primary may have a note live in them), keeps its
 * session in its own slot, and leaves the tool/toolbar preference snapshot to the primary.
 */
enum class Pane { PRIMARY, SECONDARY }

/** How far each next image of a batch steps down-right, as a share of the page or view width. */
internal const val IMAGE_BATCH_STEP = 0.04

@Stable
class Editor(context: Context, val pane: Pane = Pane.PRIMARY) : ToolPopupHost, SelectionMenuHost, LongPressMenuHost, TextEditHost, ToastHost, SwatchStore, ColorDropHost, AudioHost, CropHost {

    private val appContext = context.applicationContext

    /** The context the views are built from, kept so a second pane can be built the same way. The
     *  application context will not do: it is not attached to a display, so the cutout probe throws
     *  on it and any View made from it misses the activity's theme. */
    private val viewContext = context
    private val settingsRepo = SettingsRepository(context)

    /** Read and written through the process-wide [LiveSettings] so both split panes share one copy. */
    private var settings: Settings
        get() = LiveSettings.get(settingsRepo)
        set(value) { LiveSettings.set(value) }
    private var pdfSource: com.xnotes.platform.PdfSource? = null

    /** Whether the open note has a PDF, which the text markup tool needs. Set by the init block, so declared before it. */
    var hasPdf by mutableStateOf(false)
        private set

    /** The markup tool was asked for while the note had no PDF; it comes back with the next note that has one. */
    private var markupResting = false

    private val deviceHasDisplayCutout = com.xnotes.deviceHasDisplayCutout(context)

    /** The flow defaults a new note starts with when none are saved: text sized for this screen. */
    val factoryFlow = FlowDefaults(sizePt = FlowDefaults.sizeForScreen(com.xnotes.deviceShortSideDp(context)))

    /** Whether the OS is in dark mode right now; resolves the "system" appearance. */
    private var systemInDarkMode = (context.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** Whether the window runs in fullscreen. Persisted via [Preferences.startFullscreen]; when unset
     *  it defaults to on unless the display has a camera cutout. The activity observes this and drives
     *  the window. */
    var fullscreen by mutableStateOf(settings.prefs.startFullscreen ?: !deviceHasDisplayCutout)
        private set

    /** Prepares one of the shared temp dirs. The launch purge drops temps orphaned by a crash, which
     *  is safe for the primary editor because no real note is open yet at construction: an activity
     *  rebuilt in a living process waits out the editor it replaces first ([RetiredEditors]). A
     *  secondary pane is built mid-session, with the primary's note already live in these dirs, so
     *  it only takes the handle. */
    private fun tempDir(name: String): java.io.File =
        java.io.File(appContext.filesDir, name).apply {
            mkdirs()
            if (pane == Pane.PRIMARY) listFiles()?.forEach { it.delete() }
        }

    /** Private dir holding each note's source PDF as a file, so a large PDF is never held whole in
     *  RAM (the renderer memory-maps it). Under filesDir, not the reclaimable cacheDir: the OS could
     *  evict a cacheDir copy mid-session, and the next autosave would then fail to re-embed the PDF.
     *  Both panes share it; the files inside carry unique temp names. */
    private val pdfDir = tempDir("pdfsrc")

    /** Encoded inserted images, streamed to disk so a note full of large images never loads all their
     *  bytes into the heap; the renderer decodes from these files on demand. Under filesDir (not the
     *  reclaimable cacheDir). */
    private val imageDir = tempDir("noteimg")

    /** Scratch dir for [writeNoteSafely]: a note is encoded here in full before any SAF file is
     *  touched, so a failed encode can never truncate a good note. Lives under filesDir (not the
     *  reclaimable cacheDir). */
    private val saveTmpDir = tempDir("savetmp")

    /** Where a batch export renders each document before it joins the zip; one file at a time. */
    private val batchDir = tempDir("batchpdf")

    init {
        // The purge above took the files of what an earlier editor in this process copied.
        if (pane == Pane.PRIMARY) {
            PageClipboard.put(null)
            com.xnotes.canvas.ItemClipboard.clip = null
        }
    }

    /** A commit put a whole new file where this editor may be tracking one: what it knew of the old file is let go. */
    private val pdfReplaced = com.xnotes.platform.PdfExports.Listener { uri, name, before, after ->
        pdfTails.remove(uri)
        if (knownStamps.containsKey(uri)) rememberStamp(uri) // the next save starts from the new file, not a fork
        if (pane == Pane.PRIMARY) {
            carryTile(uri, name, before, after)
            SyncManager.syncOnNoteExit(appContext, uri) // sync skipped it while its pages were behind
        }
    }

    init {
        com.xnotes.platform.PdfExports.init(appContext)
        com.xnotes.platform.PdfExports.listen(pdfReplaced)
        // The exports the queue runs are drawn by the primary editor, in its theme and with its fonts.
        if (pane == Pane.PRIMARY) {
            com.xnotes.platform.PdfExports.exporter = com.xnotes.platform.PdfExports.Exporter { note, pdfName, to, temp, onProgress, isCancelled ->
                // Pages first, then the write: half the ring each, since only one of the two is slow for any one note.
                exportNoteFile(note, pdfName, to, { done, total ->
                    onProgress(if (total < 0) 0.5f + done / 2000f else if (total > 0) done / (2f * total) else 0f)
                }, isCancelled, temp)
            }
        }
    }

    /** The sticker library: encoded image files kept under filesDir across sessions (never purged).
     *  Only [java.io.File] handles are held in memory; thumbnails and inserts decode from disk. */
    // The directory keeps its old "stamps" name so libraries saved before the rename still load.
    private val stickerDir = java.io.File(appContext.filesDir, "stamps").apply { mkdirs() }

    /** Sticker files, oldest first (names embed the add time so a plain name sort is stable). */
    var stickers: List<java.io.File> by mutableStateOf(listStickers())
        private set

    // A saved selection is a one-page .xnote with a same-named .png beside it as its thumbnail.
    private fun listStickers(): List<java.io.File> = stickerDir.listFiles()
        ?.filterNot { it.extension == "png" && java.io.File(stickerDir, it.nameWithoutExtension + ".xnote").exists() }
        ?.sortedBy { it.name }.orEmpty()

    /** Re-read the library into both panes: they browse one shared directory, so a sticker added
     *  or removed on one toolbar has to show up on the other. */
    private fun refreshStickers() {
        stickers = listStickers()
        sibling?.let { it.stickers = it.listStickers() }
    }

    /** The temp PDF file backing the currently open document, tracked so it's deleted when the note
     *  is swapped out (transient docs used for export/thumbnails manage their own files locally). */
    private var openPdfTemp: java.io.File? = null

    val state = CanvasState(
        blankDocument().also { stampNewNoteDefaults(it) },
        AndroidSurfaceFactory(),
        buildPalette(settings.prefs),
    )
    val history = History()
    val view = CanvasView(context).also { it.state = state }

    /** The front buffer wet ink goes into, above [view] and transparent whenever no pen is down. */
    val pad = com.xnotes.gl.GlWetPad(context, onTop = true)

    /**
     * The two surfaces, in order. The pad is a sibling above the canvas rather than part of it: the
     * canvas paints into the window and the front buffer has to be a surface of its own.
     */
    val surfaces = android.widget.FrameLayout(context).apply {
        addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        addView(pad, android.widget.FrameLayout.LayoutParams(-1, -1))
    }
    private val textMeasurer = AndroidTextMeasurer()
    private val imageCodec = AndroidImageCodec()
    private val codec = DocumentCodec(imageCodec, textMeasurer) { doc, pdfPage ->
        pdfSource?.takeIf { doc.pdfFile != null && it.file == doc.pdfFile }?.pageGeometry(pdfPage)
    }
    private val canvasCodec = com.xnotes.format.CanvasCodec(imageCodec, textMeasurer)

    /** One flow layout + snapshot: repainted from cache threads, so only the published frame is read. */
    private class PublishedFlow(val frame: FlowFrame, val indexOf: Map<Page, Int>)
    private val flowLayout = FlowLayout(textMeasurer, com.xnotes.platform.MathRendering)

    private val treeSitter = com.xnotes.platform.TreeSitterHighlighter(appContext)
    private val highlighter: com.xnotes.core.text.CodeHighlighter? =
        treeSitter.takeIf { com.xnotes.platform.TreeSitterNative.loaded }

    /** A user-imported Helix code theme (parsed once); null = the built-in dark/light pair. */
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

    /** Derived spans per code paragraph, keyed by its revision (main thread only). */
    private val highlightCache = HashMap<Paragraph, Pair<Int, List<com.xnotes.core.text.HighlightSpan>>>()
    private var highlightJob: kotlinx.coroutines.Job? = null

    @Volatile private var publishedFlow: PublishedFlow? = null

    // Declared this early because the constructor already republishes the flow, which reads them.

    /** The table in structure-edit mode (handles and row/column chrome over it), or null. */
    var editingTable by mutableStateOf<FlowTable?>(null)
        private set

    /** Bumped whenever the table chrome must re-place itself (layout or view moved). */
    var tableChromeTick by mutableStateOf(0)
        private set

    /** The table whose action bar is up (a long press landed in it), or null. */
    var tableMenu by mutableStateOf<FlowTable?>(null)
        private set
    private var publishedFlowStamp = -1L
    private var publishedPageList: List<Page> = emptyList()
    /** Each pane keeps its working session in its own slot, so two open notes never overwrite
     *  each other's saved document. */
    private val sessionDir = java.io.File(appContext.filesDir, if (pane == Pane.PRIMARY) "session" else "session-b")
    private val session = com.xnotes.platform.SessionStore(sessionDir, codec, pdfDir, imageDir)
    private val canvasSession = com.xnotes.platform.CanvasSessionStore(sessionDir, canvasCodec, imageDir)
    private val viewStates = com.xnotes.platform.ViewStateStore(com.xnotes.platform.JsonStore.viewStates(appContext))
    private var lastSessionContentVersion = -1
    private var sessionLoaded = false

    // The disk cache is shared by both panes and remembers which theme produced its pixels.
    private val thumbCache = com.xnotes.platform.NoteThumbnailCache(java.io.File(appContext.filesDir, "note_thumbs"))
    @Volatile private var thumbnailGeneration = -1L
    private var thumbnailTheme: String? = null
    var thumbnailVersion by mutableStateOf(0)
        private set
    /** Bumped when a PDF's page count is learnt behind the listing, so tiles showing it look again. */
    var pageCountVersion by mutableStateOf(0)
        private set
    /** In-memory note-tile thumbnails keyed by SAF URI, bounded by bytes (Compose owns the pixels —
     *  no manual recycle). */
    private val noteThumbs = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    /** App-tracked creation times for explorer ordering (SAF exposes only last-modified). */
    private val createdStore = com.xnotes.platform.CreationTimeStore(com.xnotes.platform.JsonStore.createdTimes(appContext))
    private val docMeta = com.xnotes.platform.DocMetaStore(com.xnotes.platform.JsonStore.docMeta(appContext))
    /** A single lowest-priority background thread renders explorer thumbnails one at a time, so a
     *  folder of many notes fills in gradually without ever competing with the UI/render threads. */
    private val thumbDispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "note-thumbs").apply { priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()
    /**
     * Side-panel page thumbnails, rendered once and reused so scrolling the panel doesn't re-render.
     * Keyed by [Page] **identity** (not index) so a drag-reorder keeps each page's bitmap instead of
     * re-rendering every row; the whole cache is dropped when [contentVersion] moves (a real edit).
     */
    private val pageThumbs = object : LruCache<Page, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Page, value: ImageBitmap) = value.width * value.height * 4
    }
    private var pageThumbsVersion = -1
    /** In-memory caches so reopening the backstage paints instantly (seed first, refresh after). */
    private val browseCache = java.util.concurrent.ConcurrentHashMap<String, List<BrowseEntry>>()
    private val rootNameCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** When non-null, the current note lives in the granted folder and autosaves to this URI. */
    var autosaveUri: String? = null
        private set(value) { field = value; OpenNotes.set(this, value) }
    /** Parent of everything this editor runs in the background; [RetiredEditors] completes it once the editor is retired. */
    private val background = kotlinx.coroutines.SupervisorJob()
    private val autosaveScope = kotlinx.coroutines.CoroutineScope(background + kotlinx.coroutines.Dispatchers.Main)

    /** The note autosave's debounce timer. Cancelled freely: nothing has been written yet. */
    private var noteDebounceJob: kotlinx.coroutines.Job? = null

    /**
     * The note write itself, from snapshot to bookkeeping. Never cancelled. The write blocks with
     * no suspension point, so cancelling it does not stop the bytes; it only skips everything after
     * them, leaving the note dirty, the thumbnail stale and a fork unadopted (so the next save forks
     * again). Callers [kotlinx.coroutines.Job.join] it instead, which also keeps at most one write
     * in flight and one waiting behind it.
     */
    private var noteWriteJob: kotlinx.coroutines.Job? = null

    /** Serializes every write to a note file so an autosave and a flush/Save-As can't truncate and
     *  copy the same destination at once (which would corrupt it). */
    private val saveLock = Any()

    /** Buffer for the temp-to-storage copy every save ends with. `copyTo`'s 8 KB default turns a
     *  large note into thousands of round trips through the provider; a megabyte at a time doesn't. */
    private val copyBuffer = 1024 * 1024

    /** Below this much ahead of the manifest, a note is rebuilt whole rather than spliced: writing
     *  in place is only worth its (brief) window of an invalid file when the assets are the save. */
    private val MIN_SPLICE_BYTES = 1024L * 1024L

    private val PDF_MIME = "application/pdf"

    var tool by mutableStateOf(Tool.DEFAULT)
        private set

    var palette by mutableStateOf(state.palette)
        private set
    /** How round the chrome is, [Preferences.cornerStyle]. */
    var cornerStyle by mutableStateOf(CornerStyle.ROUNDED)
        private set
    /** How the toolbar is drawn, [Preferences.toolbarLook]. */
    var toolbarLook by mutableStateOf(ToolbarLook())
        private set
    var zoomPercent by mutableStateOf(100)
        private set

    /** Bumped each time a pinch snaps to fit-to-width; the toolbar's transient lock hint observes
     *  this to (re)show itself and re-arm its auto-dismiss timer. */
    var zoomLockHint by mutableStateOf(0)
        private set

    /** Bumped when a pinch breaks past the fit-to-width magnet; the lock hint observes this to
     *  dismiss itself immediately. */
    var zoomLockHintDismiss by mutableStateOf(0)
        private set
    var pageIndex by mutableStateOf(0)
        private set
    var pageCount by mutableStateOf(state.document.pages.size)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /** Set when a canvas edit changed a persisted style, so the next pause writes it out. */
    private var settingsDirty = false

    var activeColorIndex by mutableStateOf(0)
        private set
    /** The swatches of the appearance in use; the other appearance's wait in [otherSwatches]. */
    var toolbarColors by mutableStateOf(InkPalette.dark)
        private set
    private var otherSwatches = InkPalette.light
    private var swatchesDark = true
    var toolbarColorCount by mutableStateOf(5)
        private set
    var toolbarLayout by mutableStateOf(ToolbarLayout.DEFAULT)
    var selectionBarLayout by mutableStateOf(com.xnotes.core.tools.SelectionBarLayout.DEFAULT)
        private set

    /** The infinite canvas's own bar. Its own layout: the two surfaces hold different items. */
    var canvasToolbarLayout by mutableStateOf(ToolbarLayout.CANVAS_DEFAULT)
        private set
    var renderScale by mutableStateOf(1.0)
        private set
    var sidebarVisible by mutableStateOf(false)
    /** Granted explorer root (a SAF tree URI), or null until the user picks a folder. */
    var browseRoot by mutableStateOf(settings.browseRoot)
        private set
    /** Folders pinned to the home sidebar on this device, in pin order. */
    var pinnedFolders by mutableStateOf(settings.pinnedFolders)
        private set
    /** Names given to colour codes (only named colours reach the sidebar), read from the root's sidecar. */
    var colorNames by mutableStateOf<Map<Rgba, String>>(emptyMap())
        private set
    /** The view every folder shares, and the fallback for folders without one of their own. */
    var explorerView by mutableStateOf(settings.explorerView)
        private set
    /** Views set in a single folder, by folder key; consulted only while views are per folder. */
    var folderViews by mutableStateOf(settings.folderViews)
        private set
    /** A picked PDF awaiting a name before it's imported into the explorer; drives the inline name field. */
    var pendingImport by mutableStateOf<PendingImport?>(null)
        private set
    /** True while a committed import is being written off-thread; drives the "Importing…" dialog. */
    var importing by mutableStateOf(false)
        private set
    /** PDFs picked together, awaiting a batch import into the current folder; each keeps its own name. */
    var pendingImports by mutableStateOf<List<PendingImport>>(emptyList())
        private set
    /** Files finished so far in a batch import; null for a single-file import. */
    var importProgress by mutableStateOf<ImportProgress?>(null)
        private set
    /** Flipped by the import dialog's Cancel so the in-flight stream-copy aborts at its next buffer. */
    private val importCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    /** How far an export of explorer picks has got; drives its dialog, null while none runs. */
    var batchExport by mutableStateOf<com.xnotes.platform.PdfBatch.Progress?>(null)
        private set
    /** The running batch export's own cancel flag, so a later batch never un-cancels an earlier one. */
    private var batchCancel: java.util.concurrent.atomic.AtomicBoolean? = null
    /** Holds a batch export back until the one before it has cleaned up, so two never render at once. */
    private val batchLock = kotlinx.coroutines.sync.Mutex()
    /** True while a tapped note is being read off-thread; drives the "Opening note…" dialog. */
    var opening by mutableStateOf(false)
        private set
    /** True while a dirty note is being flushed to its folder file off-thread on close; drives the
     *  "Saving your notes…" dialog so quitting a large note never freezes the UI (ANR). */
    var savingNote by mutableStateOf(false)
        private set
    /** Flipped by the open dialog's Cancel so a slow open is discarded instead of swapped in. */
    private val openCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    var zoomLocked by mutableStateOf(false)
        private set

    /** Whether [viewDefaults] is the dark and OLED set rather than the light one. */
    var viewDefaultsDark by mutableStateOf(resolvedAppearance(settings.prefs) != "light")
        private set

    /** The theme's global View-menu defaults every note without overrides follows (persisted in settings.json). */
    var viewDefaults by mutableStateOf(settings.viewDefaults(viewDefaultsDark))
        private set

    /** The open note's View-menu overrides (stored app-side like zoom/scroll). */
    var viewOverrides by mutableStateOf(com.xnotes.canvas.ViewOverrides())
        private set

    /** The open note's effective View settings: [viewOverrides] resolved over [viewDefaults].
     *  This is what the canvas, caches and thumbnails all consume. */
    var viewSettings by mutableStateOf(viewDefaults)
        private set

    /** Reader mode's own display settings, the same for every note. */
    var readerSettings by mutableStateOf(settings.readerSettings)
        private set

    /** The View menu's autoscroll. Never a View setting: it starts off in every note, and only its speed is remembered. */
    var autoScrollOn by mutableStateOf(false)
        private set

    /** Autoscroll speed in tenths of a paper millimetre per second. */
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

    /**
     * While true the open note is only read: the toolbar gives way to the reading islands, every
     * pointer pans, and only bookmarks change. Its tab remembers it, so the note reopens the way it was left.
     */
    var readOnly by mutableStateOf(false)
        private set

    /** Told of every press on the pages, so chrome over them can put away what a tap elsewhere should. */
    var onCanvasPress: (() -> Unit)? = null

    /** Told of a tap on the pages that nothing on them took. */
    var onCanvasTap: (() -> Unit)? = null

    /** Told once a touch has dragged or pinched the pages past tap range. */
    var onCanvasDrag: (() -> Unit)? = null

    /** Read-only waits while this note records, since a recording stamps what is written. */
    val canReadOnly: Boolean get() = AudioRecording.session?.owner !== this

    /** Turn read-only on or off; on, whatever was being edited is let go of first. */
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
        shownUri?.let { uri -> tabIndex(uri).takeIf { it >= 0 }?.let { at -> setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(reading = on) }) } }
        applyResolvedViewSettings()
        view.requestRender()
    }

    /** One page at a time and read-only, a tap at viewport [at] in the outer third turns the page, like an e-ink reader. */
    private fun readerTapTurns(at: Pt): Boolean {
        if (!readOnly || !readerSettings.tapToTurn || state.verticalScroll) return false
        val third = state.viewportW / 3.0
        when {
            at.x < third -> prevPage()
            at.x > state.viewportW - third -> nextPage()
            else -> return false
        }
        return true
    }

    /** Closing or swapping a note ends read-only; its tab turns it back on when the note opens again. */
    private fun endReadOnly() {
        val was = readOnly
        controller.readOnly = false
        readOnly = false
        coverReadOnly = false
        if (was) applyResolvedViewSettings()
    }

    /** A docked bar on the top or left gives its room to the pages or takes it back: they keep their place on screen. */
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
    /** A button the next [message] carries, such as Undo, with what it does. */
    var messageAction by mutableStateOf<Pair<String, () -> Unit>?>(null)

    /** Show [text], with [action] as a button on it. */
    fun say(text: String, action: Pair<String, () -> Unit>? = null) {
        messageAction = action
        message = text
    }

    /** Windows over the main screen that show [message] themselves, such as New note, which would hide it. */
    var messageHosts by mutableStateOf(0)

    /** Show [message] on [host], then clear it; its action, when it has one, runs if tapped. */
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

    /** How many items wait in Trash in the current folder tree. */
    var trashCount by mutableStateOf(0)
        private set

    /** Bumped when files change behind the explorer's back (an undone trash, say), so it lists again. */
    var treeVersion by mutableStateOf(0)
        private set

    /** Has the explorer list again after files changed on disk behind it (a sync, say). */
    fun relistTree() {
        treeVersion++
        sharedRecents.value = settings.recentDocs // a sync may have merged in another device's recents
        sharedFavoriteZooms.value = settings.favoriteZooms
        sharedPencilcase.value = settings.pencilcase
    }

    override var toastText by mutableStateOf<String?>(null)
        private set
    override var toastToken by mutableStateOf(0)
        private set

    /** Flash a brief themed pill at the bottom of the canvas (delete/copy/cut/paste feedback). */
    fun showToast(text: String) {
        toastText = text
        toastToken++
    }

    /** Bumped on every preferences change so open panes refresh (e.g. after an .scm import). */
    var prefsVersion by mutableStateOf(0)
        private set
    var editingField by mutableStateOf<EditingField?>(null)
        private set

    /** The floating text style bar's target (active box rect + style), or null when no box is active. */
    override var textBar by mutableStateOf<TextBar?>(null)
        private set
    override val editAccent: Rgba get() = state.selectionAccent()

    /** Viewport rect to anchor the on-selection menu, or null when hidden. */
    var selectionMenu by mutableStateOf<com.xnotes.core.geometry.Rect?>(null)
        private set

    override val selectionMenuRect: com.xnotes.core.geometry.Rect? get() = selectionMenu


    override val selectionFunction: FunctionSpec? get() = controller.singleSelectedFunction()?.function
    override fun setSelectionFunction(spec: FunctionSpec): Boolean = controller.setSelectedFunction(spec)

    // Gates the Crop action; vector (SVG) sources have no bitmap to bake, so crop is not offered.
    override val selectionIsText: Boolean get() = controller.singleSelectedText() != null
    override fun editSelectionText() = controller.editSelectedText()

    override val selectionMath: String? get() = controller.singleSelectedText()?.takeIf { it.math }?.text
    override fun setSelectionMath(latex: String): Boolean = controller.setSelectedMath(latex)

    override val selectionCanLink: Boolean get() = controller.singleSelectedItem() != null
    override val selectionLink: String? get() = controller.singleSelectedItem()?.link
    override fun setSelectionLink(url: String?) = controller.setSelectedLink(url?.trim()?.ifEmpty { null })

    override val selectionCanCaption: Boolean get() = controller.canCaptionSelection()
    override val selectionHasCaption: Boolean get() = controller.selectionHasCaption()

    override fun captionSelection() = controller.captionSelection()

    override val selectionHasInk: Boolean get() = controller.inkSelection() != null

    /** Recognize the selected handwriting off-thread, then swap it for a text box (undoable). */
    override fun convertSelectionToText() {
        val sel = controller.inkSelection() ?: return
        val lang = settings.prefs.ocrLanguage
        android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_recognizing_handwriting), android.widget.Toast.LENGTH_SHORT).show()
        autosaveScope.launch {
            val text = try {
                withContext(Dispatchers.IO) { com.xnotes.platform.HandwritingOcr.recognize(sel.strokes, lang) }
            } catch (e: Exception) {
                android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_handwriting_failed, e.message), android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            if (text.isBlank()) {
                android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_no_text), android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            controller.replaceInkWithText(sel, text)
        }
    }

    override val canConvertToMath: Boolean get() = com.xnotes.BuildConfig.OCR && com.xnotes.platform.MathOcr.isInstalled(appContext, settings.prefs.mathModel)

    /** How many Convert to math runs are still recognizing; the note shows a small progress pill meanwhile. */
    var mathConverting by mutableStateOf(0)
        private set

    /** The other readings of the formula Convert to math last made, shown under it while it stays selected. */
    class MathChoices(val item: com.xnotes.core.model.TextItem, val variants: List<String>)

    var mathChoices by mutableStateOf<MathChoices?>(null)
        private set

    /** Why the last Convert to math failed, shown on the note until dismissed or a few seconds pass. */
    var mathError by mutableStateOf<String?>(null)
        private set

    fun dismissMathError() {
        mathError = null
    }

    private fun showMathError(message: String) {
        mathError = message
        autosaveScope.launch {
            kotlinx.coroutines.delay(8_000)
            if (mathError == message) mathError = null
        }
    }

    /**
     * Recognize the selected ink (and drawn shapes) in the background while the user keeps working,
     * then put the best reading in its place, selected, with the other readings offered below it.
     */
    override fun convertSelectionToMath() {
        val sel = controller.mathInkSelection() ?: return
        val model = settings.prefs.let { p ->
            p.mathLlmOffline.takeIf {
                p.mathModel == com.xnotes.platform.MathOcr.CUSTOM_LLM && it.isNotEmpty() &&
                    com.xnotes.platform.MathLlm.offline(appContext) && com.xnotes.platform.MathOcr.isInstalled(appContext, it)
            } ?: p.mathModel
        }
        mathConverting++
        autosaveScope.launch {
            try {
                val suggestion = try {
                    withContext(Dispatchers.Default) {
                        val readings = com.xnotes.platform.MathOcr.recognize(appContext, model, sel.strokes, sel.bounds)
                        com.xnotes.platform.MathTraining.corrections(appContext, model)
                            .suggest(readings, renders = { com.xnotes.platform.MathRendering.measure(it, 12.0, display = true) != null })
                    }
                } catch (e: Throwable) {
                    // The runtime's own message runs to paragraphs; its first line says enough.
                    val reason = (e.message ?: e.javaClass.simpleName).lineSequence().first().take(160)
                    val name = com.xnotes.platform.MathOcr.catalog.value.firstOrNull { it.id == model }?.name
                        ?: if (model == com.xnotes.platform.MathOcr.CUSTOM_LLM) appContext.getString(R.string.math_llm_option) else model
                    showMathError(appContext.getString(R.string.math_convert_failed, name, reason))
                    return@launch
                }
                if (suggestion == null) {
                    showMathError(appContext.getString(R.string.ocr_no_math))
                    return@launch
                }
                val box = controller.replaceInkWithMath(sel, suggestion.best, com.xnotes.core.model.MathOrigin(model, suggestion.raw)) ?: return@launch
                mathChoices = MathChoices(box, suggestion.variants).takeIf { suggestion.variants.isNotEmpty() }
            } finally {
                mathConverting--
            }
        }
    }

    /** Swap the offered formula for [latex]: an ordinary formula edit, so it undoes and teaches like one. */
    fun chooseMath(latex: String) {
        val c = mathChoices ?: return
        if (controller.singleSelectedText() === c.item) controller.setSelectedMath(latex)
        mathChoices = null
    }

    fun dismissMathChoices() {
        mathChoices = null
    }

    /** [mathChoices] while its formula is still the lone selection, else null. */
    val shownMathChoices: MathChoices? get() = mathChoices?.takeIf { selectionMenu != null && controller.singleSelectedText() === it.item }

    /** Viewport rect to anchor the screenshot tool's "copy as image" menu, or null when hidden. */
    var screenshotMenu by mutableStateOf<com.xnotes.core.geometry.Rect?>(null)
        private set

    /** Long-press paste context menu target, or null when hidden. */
    override var contextMenu by mutableStateOf<ContextMenuTarget?>(null)
        private set
    var title by mutableStateOf(state.document.title)
        private set
    var dirty by mutableStateOf(false)
        private set

    /** True when a note is open (the editor is pushed on top of backstage); false = backstage is the
     *  bare root of the stack. Starts false so every launch lands on home with no phantom note. */
    var noteOpen by mutableStateOf(false)
        private set

    /** True when the open document is an infinite canvas rather than a paged note, so the editor
     *  layer hosts the GL canvas and its own chrome. Meaningful only while [noteOpen]. */
    var canvasOpen by mutableStateOf(false)
        private set

    private var infiniteOrNull: InfiniteEditor? = null

    /** The infinite canvas's orchestrator, built on first use. It hangs off this editor rather
     *  than standing beside it so it can never race the temp-directory purge in this constructor,
     *  which would delete an open note's live PDF and image files out from under it. */
    val infinite: InfiniteEditor
        get() = infiniteOrNull ?: InfiniteEditor(appContext).also {
            infiniteOrNull = it
            it.applyPalette(palette)
            // Both editors write inserted images into the same purged-on-launch temp dir.
            it.imageDir = imageDir
            it.onMessage = { m, action -> say(m, action) }
            it.onSaveSticker = { items, dpi, thumb -> saveSticker(items, dpi, thumb) }
            for (t in ToolDefaults.persistedTools) it.setToolConfig(t, settings.configFor(t))
            it.armShapeConfig(settings.shapeConfig)
            it.onDetectShapesChanged = { v -> snapHeldToShapes = v }
            it.toolbarColors = toolbarColors
            it.recentColors = settings.recentColors
            it.toolbarColorCount = toolbarColorCount
            it.toolbarLayout = canvasToolbarLayout
            it.pad.frontBuffering = !settings.prefs.disableFrontBuffering
            it.pickColor(activeColorIndex)
            it.armTool(settings.lastCanvasTool)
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
        }

    /** Take on a swatch the canvas recoloured, so both bars show it and the next save keeps it. */
    private fun adoptSwatchColor(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        activeColorIndex = index
        controller.pickInk(color)
        settingsDirty = true
    }

    /** The canvas's autosave binding, the sibling of [autosaveUri] for the paged note. */
    var canvasAutosaveUri: String? = null
        private set

    /** The canvas siblings of [noteDebounceJob] / [noteWriteJob], for the same reasons. */
    private var canvasDebounceJob: kotlinx.coroutines.Job? = null
    private var canvasWriteJob: kotlinx.coroutines.Job? = null

    /**
     * Read the `.xcanvas` at [uri] and push its editor on top of backstage. IO, so call it off the
     * main thread; the model swap itself hops back to the main thread.
     */
    suspend fun openCanvasAsync(uri: String, name: String?): Boolean {
        val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                    canvasCodec.read(it, imageDir)
                }?.also { it.created = settleCreated(uri, it.created) }
            }.getOrNull()
        } ?: return false
        openCanvasDocument(doc, uri, name)
        rememberOpened(uri, name)
        return true
    }

    private fun openCanvasDocument(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        uri: String?,
        displayName: String?,
        fromSession: Boolean = false,
    ) {
        if (noteOpen && !canvasOpen) leaveNoteInPlace()
        flushAutosave() // a paged note may be open underneath; do not leave its edits unwritten
        // A canvas swapped for another in place (a tab) writes its edits out first.
        if (canvasOpen) infiniteOrNull?.let { it.commitText(); flushCanvasAutosave() }
        doc.path = uri
        doc.displayName = displayName
        shownUri = uri
        val canvas = infinite
        canvas.replaceDocument(doc)
        canvas.applyPalette(palette)
        canvas.applyInputPrefs(settings.prefs.fingerDraws, controller.penButtonTool, settings.prefs.zoomLockPan, settings.prefs.detectShapes, settings.prefs.snapRotation90, controller.fingerTool, controller.twoFingerTool)
        canvas.applyZoomRange(settings.prefs.canvasMinZoomPercent, settings.prefs.canvasMaxZoomPercent)
        canvas.hiddenShapes = { settings.prefs.hiddenShapes }
        canvas.shapeOrder = { settings.prefs.shapeOrder }
        canvas.onContentChanged = { scheduleCanvasAutosave() }
        // Only a canvas living under the granted folder autosaves; anything else is left alone,
        // matching how a note opened from outside the root behaves.
        canvasAutosaveUri = if (uri != null && browseRoot?.let { isUnderTree(uri, it) } == true) uri else null
        canvasAutosaveUri?.let { rememberStamp(it) }
        setAutoScroll(false)
        canvasOpen = true
        noteOpen = true
        canvas.recoverRecordings(fromSession)
    }

    /** Write [doc] to [uri] through a private temp, so a failed encode never truncates a good file. */
    private fun writeCanvasSafely(uri: String, doc: com.xnotes.core.infinite.InfiniteDocument): Boolean =
        synchronized(saveLock) {
            runCatching {
                val tmp = java.io.File.createTempFile("save", ".xcanvas", saveTmpDir)
                try {
                    java.io.FileOutputStream(tmp).use { canvasCodec.write(doc, it) }
                    // Opening the canvas truncates it, so the temp is opened first; see [copyOver].
                    val copied = com.xnotes.core.util.copyOver(tmp, copyBuffer) {
                        appContext.contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")
                    }
                    if (!copied) return@runCatching false
                    rememberStamp(uri, entriesIn(tmp))
                    true
                } finally {
                    tmp.delete()
                }
            }.getOrDefault(false)
        }

    private fun scheduleCanvasAutosave() {
        val uri = canvasAutosaveUri ?: return
        canvasDebounceJob?.cancel()
        canvasDebounceJob = autosaveScope.launch {
            kotlinx.coroutines.delay(1200L) // debounce: write after a short idle
            canvasWriteJob?.join() // wait out a write already going out rather than racing it
            val canvas = infiniteOrNull ?: return@launch
            val doc = canvas.document
            if (!doc.dirty) return@launch
            startCanvasWrite(uri, doc, doc.displayName ?: doc.title)
        }
    }

    /**
     * The canvas sibling of [startNoteWrite], tracked as [canvasWriteJob] and never cancelled. The
     * writer gets its own item list over the live items ([InfiniteDocument.snapshotForWrite]), taken
     * here on the main thread; the bookkeeping stays on the live [doc].
     */
    private fun startCanvasWrite(
        uri: String,
        doc: com.xnotes.core.infinite.InfiniteDocument,
        title: String,
        onDone: (() -> Unit)? = null,
    ) {
        val snapshot = doc.snapshotForWrite()
        val wasDirty = doc.dirty
        doc.dirty = false // the snapshot holds these edits; see [startNoteWrite]
        canvasWriteJob = autosaveScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                saveCanvasGuarded(uri, snapshot, title, doc)
            }
            if (res != null) {
                if (infiniteOrNull?.document === doc) res.fork?.let { adoptCanvasFork(it) }
                invalidateThumb(res.uri)
            } else if (wasDirty && infiniteOrNull?.document === doc) {
                doc.dirty = true // nothing was written; the edits are still unsaved
            }
            onDone?.invoke()
        }
    }

    /** Start writing the open canvas to its file; a no-op when it is not a folder canvas or not
     *  dirty. The sibling of [flushAutosave]: [startCanvasWrite] snapshots on the main thread and
     *  puts the bytes out on IO, so pausing over a dense canvas never blocks on SAF. */
    fun flushCanvasAutosave() {
        canvasDebounceJob?.cancel() // only the debounce; a write already going out is left to finish
        val uri = canvasAutosaveUri ?: return
        val doc = infiniteOrNull?.document ?: return
        if (!doc.dirty) return
        startCanvasWrite(uri, doc, doc.displayName ?: doc.title)
    }

    /**
     * Flush the open canvas to its folder file off the main thread, then run [onDone] on the main
     * thread. Shows the "Saving your notes…" overlay while it runs when [showOverlay]. Runs [onDone]
     * at once (no save) when the canvas isn't a folder canvas or isn't dirty, so the common case
     * stays instant. The sibling of [flushThen], for the same reason: a dense canvas takes long
     * enough to write that doing it on the main thread freezes the UI on close.
     */
    private fun flushCanvasThen(showOverlay: Boolean, onDone: () -> Unit) {
        canvasDebounceJob?.cancel()
        val uri = canvasAutosaveUri
        val doc = infiniteOrNull?.document
        if (uri == null || doc == null || !doc.dirty) { onDone(); return }
        val title = doc.displayName ?: doc.title
        if (showOverlay) savingNote = true
        autosaveScope.launch {
            canvasWriteJob?.join() // a write already going out finishes first; it may be all there was
            if (!doc.dirty) { savingNote = false; onDone(); return@launch }
            startCanvasWrite(uri, doc, title) {
                savingNote = false
                onDone()
            }
        }
    }

    /** Bumped whenever page content changes, to refresh thumbnails. */
    var contentVersion by mutableStateOf(0)
        private set

    /** Bumped when the bookmark list changes. */
    var bookmarkVersion by mutableStateOf(0)
        private set

    /** The open PDF's extracted outline (its table of contents), empty for non-PDF notes or PDFs with
     *  no outline. Parsed off-thread on document open; [tocVersion] bumps when it arrives. */
    private var toc: List<com.xnotes.platform.PdfOutlineEntry> = emptyList()
    val tableOfContents: List<com.xnotes.platform.PdfOutlineEntry> get() = toc
    var tocVersion by mutableStateOf(0)
        private set

    /** The outline entries folded shut in the Contents tab, by index; a new outline opens unfolded. */
    var tocFolded by mutableStateOf<Set<Int>>(emptySet())

    /** Bumped when the side-panel thumbnails must re-render (rotation or PDF filter change).
     *  Observed by the thumbnail producer. */
    var pdfThumbTick by mutableStateOf(0)
        private set

    /** Pages the side panel has selected, by **identity** so reorder/delete never breaks the set. */
    private val selectedPages = mutableStateListOf<Page>()

    /** Deep-cloned pages held for paste (cleared when the document changes). A snapshot list so
     *  paste affordances recompose when it gains/loses contents. */

    /** The current document's storage location (a SAF content URI string), or null. */
    val currentUri: String? get() = state.document.path

    /** The bookmarks in page order; ones on the same page keep the order they were made in. */
    val bookmarks: List<Bookmark> get() = state.document.bookmarks.sortedBy { it.page }

    val controller: InteractionController = InteractionController(
        state,
        history,
        textMeasurer,
        requestRender = { onRender() },
        onContentChanged = { refreshContent() },
        onViewChanged = { refreshView() },
        onFitWidthSnapped = { showZoomLockHint() },
        onFitWidthReleased = { hideZoomLockHint() },
        onSelectionChanged = { selected -> hasSelection = selected; flowSelTick++; refreshTextBar() },
        onToolChanged = { t ->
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
        onAddPageAtEnd = { if (!readOnly) addPageAtEnd() },
        onHaptic = { runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } },
    )

    /**
     * Accents from a physical keyboard's dead keys, composed through the layout the user
     * selected. Declared ahead of [flowText] because its caret callback clears the latch.
     */
    private val deadKeys = DeadKeyLatch { accent, ch ->
        android.view.KeyCharacterMap.getDeadChar(accent, ch)
    }

    val flowText: FlowTextController = FlowTextController(
        state,
        history,
        flow = { state.document.flow },
        frame = { publishedFlow?.frame },
        slotHeight = { flowLayout.defaultSlotHeight(state.document.flow) },
        blankPageSize = { state.document.blankPageSize(preferences.defaultPageChoice) },
        onChanged = { live -> onFlowChanged(live) },
        onFlushed = { onFlowFlushed() },
        onSessionChanged = { active -> onFlowSessionChanged(active) },
        onViewChanged = { refreshView() },
        requestRender = { onRender() },
    ).also { ctrl ->
        controller.flowText = ctrl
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

    /** Bumped whenever the flow caret/selection or pending style moves (the format bar keys on it). */
    var flowSelTick by mutableStateOf(0)
        private set

    /** The text the caret is in: a text box's while one is being typed in, else the note's own. */
    private val liveFlow: com.xnotes.core.text.TextFlow get() = flowText.surface.flow

    /** True while a text box is being typed in (drives the format strip and Back). */
    var boxTyping by mutableStateOf(false)
        private set

    private val flowInput = com.xnotes.canvas.FlowInput(view, flowText, { flowText.surface.flow })
        .also {
            view.flowInput = it
            it.onPaste = { pasteAtCaret() }
            it.onBackspaceSpecial = { flowBackspaceSpecial() }
            it.onForwardDeleteSpecial = { flowForwardDeleteSpecial() }
        }

    /** True while the inline text caret session is live (drives the bottom format bar/IME). */
    var flowEditingActive by mutableStateOf(false)
        private set

    /** The PDF text of note pages, read through the open PDF's text cache. */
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

    /** Marks the PDF text selection as [type]: the selection bar's mark buttons. */
    fun markPdfSelection(type: MarkupType) {
        pdfText.selection?.let { markSelection(it, type) }
    }

    /** Marks [sel] as [type] in the active ink colour, a markup on each page it covers, as one undo step. */
    fun markSelection(sel: com.xnotes.core.pdf.TextSelection, type: MarkupType) {
        if (readOnly) return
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

    /** A markup's tap menu: the markup on note page [page], where it shows in the viewport, and the link under the tap. */
    class MarkupMenu(val page: Int, val markup: TextMarkup, val anchor: Rect, val openLink: (() -> Unit)?)

    /** The open markup menu, or null. */
    var markupMenu by mutableStateOf<MarkupMenu?>(null)
        private set

    /** The markup whose note is being written, or null. */
    var markupNote by mutableStateOf<MarkupMenu?>(null)
        private set

    /** What a tap lands on: [markup] on note page [page], and the tap in its page space when it is on the markup itself. */
    private class MarkupHit(val page: Int, val markup: TextMarkup, val local: Pt?)

    /** The markup a tap at viewport [at] lands on: a note icon first, being drawn on top, then the topmost markup there. */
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

    /** How far off a markup or a written address a tap may land, in points at the current zoom. */
    private fun markupSlopPt(): Double = AUTO_LINK_SLOP_DP * state.devicePxPerDp / state.zoom * 72.0 / state.document.dpi

    /**
     * A tap at viewport [at] on a markup: one with a note shows the note first and its menu on the
     * next tap; any other opens its menu, with "Open link" when [withLink] and a link lies under the
     * tap. False when no markup is there.
     */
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

    /** Opens the link at ([x], [y]) in points on [page]'s PDF page, an annotation's or an address in its text; null for none known yet. */
    private fun linkOpener(page: Page, x: Float, y: Float, slop: Float): (() -> Unit)? {
        val src = pdfSource ?: return null
        val pdfIdx = page.pdfKey ?: return null
        if (src.hasLinks(pdfIdx)) src.linkAt(pdfIdx, x, y)?.let { return { followLink(it) } }
        val text = src.text.peek(pdfIdx) ?: return null
        val link = com.xnotes.core.pdf.PageLinks.at(text, x, y, slop) ?: return null
        return { openUrl(link.uri) }
    }

    /** [m] on note page [pageIndex] in viewport px, its note icon included, for its menu to stand by; null when off the layout. */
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

    /** A markup's note shown by a tap: the markup on note page [page], and where it and the view stood then, in px. */
    class NotePeek(val page: Int, val markup: TextMarkup, val openedAt: Rect, val viewW: Int, val viewH: Int)

    /** The note on show, or null. */
    var notePeek by mutableStateOf<NotePeek?>(null)
        private set

    /** Bumped as the view moves, so the note's window moves with its markup. */
    var notePeekTick by mutableStateOf(0)
        private set

    /** The note window's size in px as last laid out; null until it is. */
    private var notePeekSize: Pair<Int, Int>? = null

    fun notePeekLaidOut(w: Int, h: Int) {
        notePeekSize = w to h
    }

    /**
     * Where the note's window goes in viewport px, [w] by [h]: above its markup and icon as the menu
     * goes (below when there was no room above), centred on it but on screen, as it opened; from then
     * on it moves with the markup. Null when the markup is not laid out.
     */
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

    /** Keeps the note's window with its markup as the view moves; it goes with the markup, or once out of view. */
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

    /** A tap anywhere at viewport [at]: the note on show goes unless the tap is on its markup. */
    private fun tapClosesNotePeek(at: Pt): Boolean {
        val peek = notePeek ?: return false
        if (markupHit(at)?.markup === peek.markup) return false
        notePeek = null
        return true
    }

    /** Puts [after] in the menu markup's place as one undo step, and closes the menu. */
    private fun replaceMenuMarkup(after: (TextMarkup) -> TextMarkup) {
        val menu = markupMenu ?: markupNote ?: return
        markupMenu = null
        val page = state.document.pages.getOrNull(menu.page) ?: return
        if (page.markups.none { it === menu.markup }) return
        applyMarkupEdit(ReplaceMarkup(page, menu.markup, after(menu.markup)))
    }

    /** Recolours the menu's markup; the toolbar's colour stays as it is. */
    fun recolorMarkup(color: Rgba) = replaceMenuMarkup { it.copy(color = color.withAlpha(255), modified = System.currentTimeMillis()) }

    fun retypeMarkup(type: MarkupType) = replaceMenuMarkup { it.copy(type = type, modified = System.currentTimeMillis()) }

    fun deleteMarkup() {
        val menu = markupMenu ?: return
        markupMenu = null
        val page = state.document.pages.getOrNull(menu.page) ?: return
        if (page.markups.none { it === menu.markup }) return
        applyMarkupEdit(RemoveMarkup(page, menu.markup))
    }

    /** Copies the text the menu's markup marks, as it was when marked. */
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

    /** Opens the menu markup's note to read or write. */
    fun editMarkupNote() {
        markupNote = markupMenu ?: return
        markupMenu = null
    }

    /** Keeps [text] as the note being written (none when blank) and closes it. */
    fun saveMarkupNote(text: String) {
        val note = text.replace("\r\n", "\n").takeIf { it.isNotBlank() }
        if (note != markupNote?.markup?.note) replaceMenuMarkup { it.copy(note = note, modified = System.currentTimeMillis()) }
        markupNote = null
    }

    fun dismissMarkupNote() {
        markupNote = null
    }

    /** The PDF text of note [pages], read where the cache let it go, handed to [then] on the main thread once all is in. */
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

    private val markupOverlay = com.xnotes.canvas.MarkupOverlay(state) { pdfPageFilter(it) }.also { controller.markupOverlay = it }

    private val noteIcons = com.xnotes.canvas.NoteIcons(state).also { controller.noteIcons = it }

    /** Viewport bounds the PDF text selection's menu anchors to, or null when it is hidden. */
    var pdfTextMenu by mutableStateOf<Rect?>(null)
        private set

    /** Whether a pointer is on the canvas; the PDF text menu waits for none before it shows again. */
    private var canvasTouched = false

    private val showPdfTextMenu = Runnable {
        if (!canvasTouched && pdfText.selection != null) pdfTextMenu = pdfText.menuAnchor()
    }

    /** Hides the PDF text menu while the view moves under it, showing it again once it settles. */
    private fun settlePdfTextMenu() {
        if (pdfText.selection == null) return
        pdfTextMenu = null
        view.removeCallbacks(showPdfTextMenu)
        view.postDelayed(showPdfTextMenu, PDF_TEXT_MENU_SETTLE_MS)
    }

    fun dismissPdfTextMenu() {
        pdfTextMenu = null
    }

    /**
     * Hands the PDF text selection to [use] on the main thread, as copied (see [TextSelection.text]).
     * Pages whose text the cache let go are read again off the main thread first.
     */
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

    /** Copies the PDF text selection, raw: the PDF's own order, line breaks and hyphens. */
    fun copyPdfText() {
        withPdfSelectionText { text ->
            val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as? android.content.ClipboardManager ?: return@withPdfSelectionText
            runCatching { cm.setPrimaryClip(android.content.ClipData.newPlainText("xnotes text", text)) }
        }
        pdfText.clear()
    }

    /** The apps that act on selected text ("Translate", "Search" and the like): label and activity. */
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

    /** Hands the PDF text selection to [app] read-only, as a read-only text field would. */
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

    /** The clipboard's text content, or null. */
    private fun clipboardText(): String? {
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return null
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        return clip.getItemAt(0).coerceToText(appContext)?.toString()?.takeIf { it.isNotEmpty() }
    }

    fun clipboardHasText(): Boolean = com.xnotes.platform.SystemClipboard.hasText(appContext)

    private fun clipboardHtml(): String? {
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return null
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.htmlText?.takeIf { it.isNotBlank() }
    }

    /** Viewport bounds the flow-editing action bar anchors to, or null when closed. */
    var flowContextMenu by mutableStateOf<Rect?>(null)
        private set

    fun dismissFlowContextMenu() {
        flowContextMenu = null
    }

    /** The flow selection's viewport bounds (the caret's rect when collapsed). */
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

    /** Paste the clipboard's text verbatim at the flow caret. */
    fun pastePlainAtCaret() {
        if (!flowText.active) return
        val text = clipboardText() ?: return
        flowText.replaceExternal(flowText.selection, text)
    }

    /**
     * Paste keeping what the clipboard's formatting says: raw markdown (AI chats), rich text
     * (headings, emphasis, lists, tables, maths) from another app, or plain text with TeX maths or
     * bullet lines in it; anything else verbatim.
     */
    fun pasteAtCaret() {
        if (!flowText.active) return
        val text = clipboardText()
        val chunks = text?.takeIf(com.xnotes.core.text.RichPaste::looksLikeMarkdown)?.let(::listOf)
            ?: clipboardHtml()?.let(com.xnotes.core.text.RichPaste::fromHtml)?.takeIf { it.isNotEmpty() }
            ?: text?.let(com.xnotes.core.text.RichPaste::fromPlain)
            ?: return pastePlainAtCaret()
        pasteParagraphsAtCaret(
            chunks.flatMap {
                if (it.isBlank()) listOf(Paragraph()) else com.xnotes.core.text.MarkdownParser.parse(it, newTableDefaults.style, toolbarInk())
            },
        )
    }

    /** Parse the clipboard's text as markdown and paste it at the caret's font size. */
    fun pasteMarkdownAtCaret() {
        if (flowText.box != null) return pastePlainAtCaret() // tables, code and quotes have no place in a box
        if (!flowText.active) return
        val text = clipboardText() ?: return
        pasteParagraphsAtCaret(com.xnotes.core.text.MarkdownParser.parse(text, newTableDefaults.style, toolbarInk()))
    }

    private fun pasteParagraphsAtCaret(paras: List<Paragraph>) {
        val caretSize = flowCaretStyle().sizePt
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

    /** Paste the clipboard's text as a code block, at the caret's font size. */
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

    /**
     * Splice ready-made paragraphs at the caret as one undo step (rich paste). Inside a
     * table cell they join the cell as plain rich text (a pasted table flattens); in body
     * text any pasted table gets the empty lines it needs around it.
     */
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

    /**
     * A flow mutation landed. While the session is live the flow is lifted out of the
     * caches, so keystrokes only republish the layout snapshot and repaint; everything
     * else (checkbox taps, menu pastes, session-less edits) takes the full invalidate +
     * refresh path so the baked layer and chrome follow.
     */
    private fun onFlowChanged(live: Boolean) {
        tableMenu = null
        state.document.dirty = true
        republishFlow(invalidate = !live)
        if (live) onRender() else refreshContent()
    }

    /** A burst landed. */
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
            setMathKeyboard(false)
            flowInput.endSession()
            // A session ended from outside (Escape) while a box was being typed in ends that typing too.
            if (controller.editingItem != null) controller.commitTextEdit(select = true)
            refreshContent()
        }
        onRender()
    }

    /**
     * A repaint was asked for. While the front buffer owns the stroke under the pen the canvas is not
     * drawing that ink and keeps its last recording, but the window still posts a frame: some devices
     * only composite the pad when another layer queues a buffer, and show nothing until pen up
     * otherwise. Invalidating the container re-renders the canvas without calling its onDraw.
     */
    private fun onRender() {
        if (controller.frontInk?.live == true) surfaces.postInvalidateOnAnimation() else view.requestRender()
    }

    /** Formulas set off the main thread landing: a box moves the layout, a raster only repaints. */
    private val mathLanded = com.xnotes.platform.MathRendering.Listener { sized, idle -> onMathLanded(sized, idle) }

    /** Set when a side-panel thumbnail stood in for a formula, so they render again once it lands. */
    @Volatile private var thumbsAwaitMath = false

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
            controller.onTouch(ev)
        }
        view.onTwoFingerTap = { dispatchTapGesture(preferences.twoFingerTap) }
        view.onThreeFingerTap = { dispatchTapGesture(preferences.threeFingerTap) }
        view.hover = { controller.onHover(it) }
        view.genericMotion = { controller.onGenericMotion(it) }
        view.drawOverlay = { renderer, _ -> controller.drawOverlay(renderer) }
        controller.frontInk = com.xnotes.canvas.FrontInk(state, view, pad)
        pad.onSurfaceLost = { controller.frontInk?.surfaceLost() }
        view.debugOverlay.frontHud = { controller.frontInk?.hud }
        view.debugOverlay.autoScrollHud = { if (autoScrollOn) autoScroll.secondsToEnd() else null }
        view.afterLayout = { refreshView() }
        view.onScrollbarScrolled = { refreshView() }
        // The canvas starts at built-in defaults; push any non-default global View settings
        // (mode/rotation/scroll direction/scrollbar) into it before the first document lands.
        onViewSettingsChanged(com.xnotes.canvas.ViewSettings(), viewSettings)
        view.onKey = { e -> e.action == android.view.KeyEvent.ACTION_DOWN && handleKeyDown(e) }
        controller.clipboardHasImage = { com.xnotes.platform.SystemClipboard.hasImage(appContext) }
        controller.onMathRelearn = { origin, from, to ->
            autosaveScope.launch(Dispatchers.IO) { com.xnotes.platform.MathTraining.relearn(appContext, origin, from, to) }
        }
        controller.onMarkupTap = { at, withLink -> tapMarkup(at, withLink) }
        controller.onTap = { at -> tapClosesNotePeek(at) }
        controller.onBareTap = { at -> if (!readerTapTurns(at)) onCanvasTap?.invoke() }
        controller.onUserDraggedView = { onCanvasDrag?.invoke() }
        controller.onItemLinkTap = onItemLinkTap@{ pageIndex, pageLocal ->
            val page = state.document.pages.getOrNull(pageIndex) ?: return@onItemLinkTap false
            // A canvas item with a hyperlink wins over everything under the same point (it sits on top).
            page.items.lastOrNull { it.link != null && it.contains(pageLocal) }
                ?.link?.let { openUrl(it); return@onItemLinkTap true }
            false
        }
        controller.onAudioTap = { pageIndex, local -> tapAudio(pageIndex, local) }
        controller.onUserMovedView = { AudioPlayback.userMoved(this) }
        // Whatever is added while this note records takes the recording's moment.
        history.onPush = { command -> AudioRecording.stamp(this, command.added()) }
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

    // --- audio ---

    /** The page that last held a pill the player asked about: the player asks about one pill, ten times a second. */
    private var audioPage: Page? = null

    private fun pageOfAudio(item: com.xnotes.core.model.AudioItem): Page? {
        audioPage?.takeIf { p -> p.items.any { it === item } }?.let { return it }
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

    /** Start recording in this pane, on the canvas when one is open; the microphone is already granted. */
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

    /**
     * Place recordings a crash left behind for the note now open, once it is laid out, so they land
     * where the view is. [fromSession]: this is the session the app came back to, which a recording
     * in an unsaved note can only be found by.
     */
    private fun recoverRecordings(fromSession: Boolean, tries: Int = 0) {
        view.postDelayed({
            if (!state.didInitialFit || state.viewportW <= 0) {
                if (tries < 40) recoverRecordings(fromSession, tries + 1)
                return@postDelayed
            }
            val keys = listOfNotNull(state.document.path?.let { "note|${documentKey(it)}" }, "note-session|$pane".takeIf { fromSession })
            AudioRecording.recover(this, keys)
        }, 250L)
    }

    override fun recordingMessage(text: String, action: Pair<String, () -> Unit>?) = say(text, action)

    override val recordingDir: java.io.File get() = imageDir

    override val recordingTitle: String get() = title

    /**
     * A finger tap on a pill plays it (see [AudioPlayback.tap]); during playback a tap on ink written
     * during that recording plays from a little before it. Anything else is left to links and markups.
     */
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

    /** The playing recording's items in moment order, kept until the note changes. */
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

    /** Bring ink the playback just reached into view, turning to its page if need be; nothing when it is on screen. */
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

    // --- selection menu / clipboard ---

    override val hasClipboardItems: Boolean get() = controller.hasClipboardItems()
    override val clipboardHasImage: Boolean get() = com.xnotes.platform.SystemClipboard.hasImage(appContext)

    override fun copySelection() {
        if (hasSelection) showToast(appContext.getString(R.string.copied))
        controller.copySelection()
    }
    override fun cutSelection() {
        if (hasSelection) showToast(appContext.getString(R.string.toast_cut))
        controller.cutSelection()
    }
    override fun duplicateSelection() = controller.duplicateSelection()
    override fun lockSelection() = controller.lockSelection()
    override fun unlockItem(item: com.xnotes.core.model.CanvasItem) = controller.unlockItem(item)
    override fun dismissSelectionMenu() { selectionMenu = null }
    override fun dismissContextMenu() { contextMenu = null }
    fun dismissScreenshot() = controller.clearScreenshot()

    /** Render the screenshot tool's capture rectangle to a PNG and put it on the system clipboard. */
    fun copyScreenshotAsImage() {
        val rect = controller.screenshotRect ?: return
        val bmp = renderRegionBitmap(rect)
        val ok = bmp != null && com.xnotes.platform.SystemClipboard.putImage(appContext, bmp, "xnotes capture")
        controller.clearScreenshot()
        controller.switchBackAfterScreenshot() // return to the previous pen, like the eraser
        message = if (ok) appContext.getString(R.string.image_copied) else appContext.getString(R.string.err_copy_image)
    }

    /** The screenshot tool's capture as a PNG for the share sheet, putting the capture away; null when it failed. */
    fun screenshotImageForShare(): java.io.File? {
        val rect = controller.screenshotRect ?: return null
        val file = renderRegionBitmap(rect)?.let { com.xnotes.platform.ShareFiles.png(appContext, it, state.document.title) }
        controller.clearScreenshot()
        controller.switchBackAfterScreenshot()
        if (file == null) message = appContext.getString(R.string.err_share_image)
        return file
    }

    // --- crop: a lone picture cut down to part of itself, for good ---

    override fun canCropSelection(): Boolean = controller.selectedItems().singleOrNull() is ImageItem

    override var cropFrame by mutableStateOf<CropFrame?>(null)
        private set

    /** The picture in crop mode, or null outside it. */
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

    /** The selected items alone over the pages beneath them, cut to their bounds; null with nothing selected. */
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

    /** Render a content-space rectangle (whatever it overlaps: pages, backgrounds, ink, the gap)
     *  into a bitmap, the screenshot tool's "what I see" capture. With [only], just those items
     *  are drawn over the pages, and no typed text. */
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
        surface.fill(state.palette.bg) // the canvas/gap colour shows through any off-page area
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
        if (hasClipboardItems) showToast(appContext.getString(R.string.toast_inserted))
        controller.pasteItemsAt(content)
    }

    override fun pasteClipboardImageAt(content: com.xnotes.core.geometry.Pt) = pasteClipboardImage(content)

    /** Insert the clipboard's image at [at] (the current page when null), read off the main thread. */
    private fun pasteClipboardImage(at: com.xnotes.core.geometry.Pt?) {
        autosaveScope.launch {
            val bytes = withContext(Dispatchers.IO) { com.xnotes.platform.SystemClipboard.imageBytes(appContext) }
            if (bytes != null) {
                insertImageAt(bytes, at)
                showToast(appContext.getString(R.string.toast_inserted))
            } else {
                message = appContext.getString(R.string.err_clipboard_no_image)
            }
        }
    }

    private fun rebuildPdfSource() {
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

    /** Read the open PDF's outline off-thread, publishing it to the Contents tab when it lands. Clears
     *  the TOC immediately so a non-PDF note or a document swap never shows the previous note's
     *  outline; a read that finishes after another swap is dropped by the source-identity guard. */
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

    /** The note page each outline entry opens, or -1: the page whose [Page.pdfPage] is the entry's
     *  source PDF page, falling back to the nearest preceding imported page so an entry into a
     *  trimmed import still lands somewhere. */
    fun tocTargets(): IntArray {
        val pages = state.document.pages
        val first = HashMap<Int, Int>()
        pages.forEachIndexed { i, p -> p.pdfPage?.let { first.putIfAbsent(it, i) } }
        return IntArray(toc.size) { k ->
            val dest = toc[k].destPage
            if (dest < 0) -1 else first[dest] ?: pages.indexOfLast { (it.pdfPage ?: -1) in 0..dest }
        }
    }

    /** The outline's entries with the note page each opens on, in outline order; one that leads nowhere is left out. */
    fun tableOfContentsPages(): List<Pair<com.xnotes.platform.PdfOutlineEntry, Int>> {
        val targets = tocTargets()
        return toc.indices.mapNotNull { k -> targets[k].takeIf { it >= 0 }?.let { toc[k] to it } }
    }

    /** Records [doc] as the open note for source-PDF temp-file lifetime: deletes the previously open
     *  note's temp PDF (unless [doc] reuses the same file) and tracks [doc]'s. Call on every document
     *  swap so a closed note's (possibly huge) cached PDF doesn't linger on disk. */
    private fun adoptOpenPdf(doc: Document) {
        val keep = doc.pdfFile
        // The outgoing note's flush is still streaming this file into its bundle, so the delete waits
        // that write out rather than pulling the source out from under it.
        val pending = noteWriteJob
        openPdfTemp?.let { old ->
            if (old != keep) autosaveScope.launch { pending?.join(); old.delete() }
        }
        openPdfTemp = keep
    }

    /**
     * Installs the page-background painter: the source-PDF raster (when the page links one) plus the
     * page-style ruling (lines/dots/grid) on top. Always non-null — so plain notes get rulings too —
     * and reads [pdfSource] live, so a single install survives document swaps; [CanvasState.hasPageBackground]
     * gates which pages actually allocate a background surface (a plain colour page allocates none).
     * Text markups go into the PDF raster, under its colour filter; a page without a PDF draws them last.
     */
    private fun installPageBackground() {
        state.paintPageBackground = { page, renderer, res, region -> paintBackground(page, renderer, res, region) }
        state.paintRoomPaper = { view, renderer -> paintRoomPaper(view, renderer) }
    }

    /**
     * The paper [view]'s old layers leave bare on its page, ruled as the page will be: the room
     * opening on a PDF page, ruled as its margins are, or the page a plain page grew by. Closing
     * room leaves nothing bare.
     */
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

    /** The open note's page background over [region] at [res]; [minLine] is the template's thinnest line in content px. */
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
                src.renderRegion(pi, pxPerPt, rx, ry, rw, rh, pdfPageFilter(page), markups)?.let { bg ->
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

    /** [region] cropped to a [w] by [h] content box, a page's own size before any room, or null when it misses it. */
    private fun clampToContent(region: com.xnotes.core.geometry.Rect, w: Double, h: Double): com.xnotes.core.geometry.Rect? {
        val l = region.left.coerceAtLeast(0.0)
        val t = region.top.coerceAtLeast(0.0)
        val r = region.right.coerceAtMost(w)
        val b = region.bottom.coerceAtMost(h)
        return if (r > l && b > t) com.xnotes.core.geometry.Rect(l, t, r - l, b - t) else null
    }

    /**
     * Installs the flow-text painter: it draws the PUBLISHED layout snapshot for the page
     * (never the live model — cache threads call this), under the ink and over the page
     * background via [CanvasState.paintFlow]. A page unknown to the snapshot paints nothing.
     * Formulas go through [CanvasState.paintMath] instead, painted live rather than cached.
     */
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
                    val color = seg.style.color ?: frame.pages[idx].defaultColor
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

    /**
     * Formula boxes landed: lay the flow out again and rebuild just the pages whose text moved,
     * their old surfaces still up meanwhile, so nothing blinks while a note's maths settles.
     */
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

    /** Feed the layout derived highlight colours (published on the main thread only). */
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
        flowLayout.autoColor = { defaultTextColor(state.document, it) }
        flowLayout.pageTextColor = { state.document.pages.getOrNull(it)?.style?.textColor }
        flowLayout.accentColor = { palette.accent }
        flowLayout.ruleColor = { tableRuleColor() }
        flowLayout.revealedMath = { revealedMathIn(it) }
        flowLayout.pageBreakLabel = appContext.getString(R.string.page_break)
        val callouts = com.xnotes.core.text.CalloutKind.entries.associateWith { appContext.getString(calloutLabelRes(it)) }
        flowLayout.calloutLabel = { if (settings.prefs.translateCallouts) callouts.getValue(it) else it.title }
    }

    /**
     * Debounced async highlighting: snapshot the dirty contiguous same-language code
     * blocks on the main thread, parse each block as ONE text off-thread (so
     * multi-line strings/comments highlight right), then publish spans per paragraph
     * only when its revision still matches, and republish the layout.
     */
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

    /** A cheap content fingerprint of the flow (structure + every paragraph revision). */
    private fun flowStamp(): Long {
        val flow = state.document.flow
        var s = flow.rev.toLong()
        for (p in flow.paragraphs) s = s * 31 + p.rev
        return s
    }

    /**
     * Recompute and publish the flow layout for the current document. With [invalidate]
     * the pages the flow covered before or after the change drop their ink caches, so
     * the baked layer follows the text; the undo path instead repaints in place.
     */
    private fun republishFlow(invalidate: Boolean) {
        val doc = state.document
        val oldFlow = publishedFlow
        val oldPages = publishedPageList
        val (addedW, addedH) = doc.blankPageSize(preferences.defaultPageChoice)
        val frame = flowLayout.layout(
            doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight, it.textMargins) }, doc.dpi,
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

    /** Republish the flow when its content or the page list moved (cheap no-op otherwise). */
    private fun republishFlowIfStale() {
        if (publishedFlowStamp == flowStamp() && publishedPageList == state.document.pages) return
        republishFlow(invalidate = true)
    }

    /** Act on a tapped PDF link: open a web/mail URL externally, or jump to an internal destination
     *  page (mapped from the source-PDF page index to whichever document page carries it). */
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

    /**
     * Opens the address written out in the text of [src]'s page [pdfIdx] at ([x], [y]) in points,
     * where no link annotation is. True when it opened at once; a page whose text is not held yet is
     * read first and its link opens a moment later, as an annotation's does on a page's first tap.
     */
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

    /** The address of a link in the text at [pageLocal] on page [pageIndex], within a finger's reach. */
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

    /** Open an external web/mail URL in the system handler. Restricted to safe schemes; never throws. */
    private fun openUrl(url: String) {
        val u = url.trim()
        if (u.startsWith(DOCUMENT_LINK)) return openDocumentLink(u.removePrefix(DOCUMENT_LINK))
        // A [[link]] in a Markdown file, as its printed pages carry it.
        val wiki = "${com.xnotes.platform.ReaderHtml.WIKI_SCHEME}:"
        if (u.startsWith(wiki, ignoreCase = true)) return openDocumentLink(android.net.Uri.decode(u.substring(wiki.length)))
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

    fun insertImage(bytes: ByteArray) {
        insertImageAt(bytes, null)
    }

    /** Insert an image, centred on [atContent] (or on the current page when null), stepped [nudge] times down-right
     *  so a batch fans out; null when it would not read. */
    fun insertImageAt(bytes: ByteArray, atContent: com.xnotes.core.geometry.Pt?, nudge: Int = 0): ImageItem? {
        val file = runCatching {
            java.io.File.createTempFile("img", null, imageDir).apply { writeBytes(bytes) }
        }.getOrNull()
        val size = file?.let { imageCodec.probeFile(it.path) }
        if (file == null || size == null || size.width <= 0 || size.height <= 0) {
            file?.delete()
            message = appContext.getString(R.string.err_read_image)
            return null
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
        val step = nudge * page.width * IMAGE_BATCH_STEP
        val rect = if (atContent != null && pr != null) {
            Rect(
                (atContent.x - pr.left - w / 2 + cover.left + step).coerceIn(cover.left, cover.right - w),
                (atContent.y - pr.top - h / 2 + cover.top + step).coerceIn(cover.top, cover.bottom - h),
                w, h,
            )
        } else if (nudge > 0) {
            Rect(((page.width - w) / 2.0 + step).coerceIn(cover.left, cover.right - w), ((page.height - h) / 2.0 + step).coerceIn(cover.top, cover.bottom - h), w, h)
        } else {
            Rect((page.width - w) / 2.0, (page.height - h) / 2.0, w, h)
        }
        val item = ImageItem(ImageData(file, size.width, size.height), rect, orientation = turn)
        page.items.add(item)
        state.appendToCache(page, item)
        history.push(AddItem(page, item))
        state.document.dirty = true
        refreshContent()
        view.requestRender()
        return item
    }

    /**
     * Place a link to the stored file at [path] (below the top folder) on the current page and select
     * it so it can be dragged into place: its [label] as underlined text, or a small icon when null.
     */
    fun insertDocumentLink(path: String, label: String?) {
        val link = DOCUMENT_LINK + path
        val index = state.currentPageIndex().coerceIn(0, state.document.pages.lastIndex)
        val page = state.document.pages[index]
        val item: CanvasItem = if (label == null) {
            insertImageAt(DOCUMENT_LINK_ICON.toByteArray(), null) ?: return
        } else {
            val font = com.xnotes.core.pal.FontSpec(TextItem.DEFAULT_POINT_SIZE, TextItem.DEFAULT_FACE)
            val width = textMeasurer.measure(label, font, page.width * 0.8).w + 8.0 + TextItem.docLinkInset(font.pointSize)
            TextItem(Pt(0.0, 0.0), width = width, text = label, rgba = palette.accent, measurer = textMeasurer).also {
                for (run in it.flow.paragraphs.flatMap { p -> p.runs }) run.style = run.style.copy(underline = true)
                it.reflow()
                it.link = link
                it.translate((page.width - width) / 2.0, (page.height - it.bounds().h) / 2.0)
                page.items.add(it)
                state.appendToCache(page, it)
                history.push(AddItem(page, it))
                refreshContent()
            }
        }
        item.link = link
        state.document.dirty = true
        selectTool(Tool.SELECT)
        controller.selectSingle(index, item)
        view.requestRender()
    }

    /** Open the stored file a document link names, found by its name anywhere under the top folder. */
    private fun openDocumentLink(path: String) {
        val root = browseRoot ?: return
        autosaveScope.launch {
            val hit = withContext(Dispatchers.IO) { runCatching { findLinkedFile(root, path) }.getOrNull() }
            if (hit == null) {
                message = appContext.getString(R.string.reader_link_missing, path)
            } else {
                val from = currentUri
                if (from != null) linkBack = LinkBack(from, state.document.displayName?.let { com.xnotes.core.util.Paths.stem(it) } ?: title, hit.documentUri)
                openInPane?.invoke(hit.documentUri)
            }
        }
    }

    /** Where a followed document link came from: the note at [uri] titled [title], shown as a back pill while [to] is open. */
    class LinkBack(val uri: String, val title: String, val to: String)

    var linkBack by mutableStateOf<LinkBack?>(null)
        private set

    /** Go back to the note the open document link was followed from. */
    fun followLinkBack() {
        val back = linkBack ?: return
        linkBack = null
        openInPane?.invoke(back.uri)
    }

    // --- table tool ---

    /** Column/row counts and line width for the next table drawn with the table tool (set in the
     *  tool's config popup). The table is then dragged onto the page like a shape. Not persisted. */
    var tableToolCols by mutableStateOf(3)
    var tableToolRows by mutableStateOf(3)
    var tableToolLook by mutableStateOf(com.xnotes.core.tools.PencilcaseItem.DEFAULT_TABLE.look)

    /** The next table's line colour; null follows the toolbar's ink colour. */
    var tableToolColor by mutableStateOf<Rgba?>(null)

    /**
     * Attach the audio file at [uri] as a pill where the view is, on the canvas when one is open.
     * The file is copied and checked off the main thread, and its waveform is read after it lands.
     */
    fun attachAudio(uri: android.net.Uri) {
        autosaveScope.launch {
            val result = withContext(Dispatchers.IO) { com.xnotes.platform.AudioFiles.attach(appContext, uri, imageDir) }
            when (result) {
                is com.xnotes.platform.AudioFiles.Result.Ok -> {
                    val data = com.xnotes.core.model.AudioData(result.file, result.ext, result.durationMs, ByteArray(0))
                    val name = result.name.ifBlank { appContext.getString(R.string.insert_group_audio) }
                    val item = if (canvasOpen) infinite.placeAudio(data, name) else placeAudio(data, name)
                    readPeaks(item)
                }
                com.xnotes.platform.AudioFiles.Result.TooBig -> message = appContext.getString(R.string.err_audio_too_big)
                com.xnotes.platform.AudioFiles.Result.Unplayable -> message = appContext.getString(R.string.err_audio_unplayable)
                com.xnotes.platform.AudioFiles.Result.Unreadable -> message = appContext.getString(R.string.err_read_audio)
            }
        }
    }

    /** Place [audio] as a pill on the page in view, centred where the view is, selected so it can be dragged at once. */
    fun placeAudio(audio: com.xnotes.core.model.AudioData, name: String, rid: Int? = null): com.xnotes.core.model.AudioItem {
        val doc = state.document
        val centre = state.viewportToContent(com.xnotes.core.geometry.Pt(state.viewportW / 2.0, state.viewportH / 2.0))
        val index = (state.pageIndexAtContent(centre) ?: state.currentPageIndex()).coerceIn(0, doc.pages.lastIndex)
        val page = doc.pages[index]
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

    /** Read [item]'s waveform in the background, then show it and keep it with the note. */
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

    /** Save an encoded image into the on-disk sticker library (validated by a probe decode). */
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
        if (file.extension == "xnote") stickerThumb(file).delete()
        refreshStickers()
    }

    fun stickerThumb(file: java.io.File): java.io.File =
        if (file.extension == "xnote") java.io.File(file.parentFile, file.nameWithoutExtension + ".png") else file

    /** Keep [items] (already copies) as an item sticker: placed again later, they stay editable. */
    fun saveSticker(items: List<CanvasItem>, dpi: Int, thumb: android.graphics.Bitmap?) {
        val box = items.map { it.bounds() }.reduceOrNull { a, b -> a.union(b) } ?: return
        for (item in items) item.translate(-box.left, -box.top)
        val doc = Document(dpi = dpi)
        doc.pages.add(Page(box.w.coerceAtLeast(1.0), box.h.coerceAtLeast(1.0), items.toMutableList()))
        val base = "stamp-${System.currentTimeMillis()}"
        val note = java.io.File(stickerDir, "$base.xnote")
        autosaveScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    note.outputStream().use { codec.write(doc, it) }
                    thumb?.let { b -> java.io.File(stickerDir, "$base.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
                }.onFailure { note.delete() }.isSuccess
            }
            message = appContext.getString(if (ok) R.string.sticker_saved else R.string.err_save_sticker)
            refreshStickers()
        }
    }

    override fun saveSelectionAsSticker() {
        val picked = controller.selectedItems()
        if (picked.isEmpty()) return
        saveSticker(picked.deepCopyAll(textMeasurer), state.document.dpi, renderSelectionBitmap())
    }

    /** Insert a sticker as a fresh copy, so the note never references the library file itself. */
    fun insertSticker(file: java.io.File) {
        if (file.extension == "xnote") {
            val doc = runCatching { java.io.FileInputStream(file).use { codec.read(it, null, imageDir) } }.getOrNull()
            val items = doc?.pages?.firstOrNull()?.items
            if (items.isNullOrEmpty()) {
                message = appContext.getString(R.string.err_read_sticker)
                refreshStickers()
            } else {
                controller.pasteItemsAtViewCentre(items, doc.dpi)
            }
            return
        }
        val bytes = runCatching { file.takeIf { it.isFile }?.readBytes() }.getOrNull()
        if (bytes == null) {
            message = appContext.getString(R.string.err_read_sticker)
            refreshStickers()
            return
        }
        insertImage(bytes)
    }

    fun pasteImage() = pasteClipboardImage(null)

    /**
     * A [FlowLayout] carrying the active code theme, for transient layout passes (PDF
     * export, explorer tiles). The async [highlightCache] only feeds the live published
     * layout, so [flow]'s code blocks are parsed synchronously here — cheap (blocks are
     * small) and safe off-thread (the highlighter is stateless per call).
     */
    private fun themedFlowLayout(doc: Document): FlowLayout {
        val flow = doc.flow
        val layout = FlowLayout(textMeasurer, com.xnotes.platform.MathRendering.Blocking)
        val theme = activeCodeTheme()
        layout.codeBackground = { theme.background }
        layout.autoColor = { defaultTextColor(doc, it) }
        layout.pageTextColor = { doc.pages.getOrNull(it)?.style?.textColor }
        val accent = palette.accent
        layout.accentColor = { accent }
        val rule = tableRuleColor()
        layout.ruleColor = { rule }
        val hl = highlighter ?: return layout
        val spans = HashMap<Paragraph, List<com.xnotes.core.text.CodeSpan>>()
        var i = 0
        while (i < flow.paragraphs.size) {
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

    /**
     * The flow layer for a PDF export of [doc]: a private layout pass over its own pages
     * (exports run off-thread and may target transient/subset documents, so the published
     * on-screen snapshot is never reused). Pages foreign to [doc] carry no flow.
     */
    private fun flowExportHooks(doc: Document): com.xnotes.platform.PdfExporter.FlowExport {
        if (doc.flow.isEmpty) return com.xnotes.platform.PdfExporter.FlowExport.NONE
        val frame = themedFlowLayout(doc)
            .layout(doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight, it.textMargins) }, doc.dpi, firstPage = flowStart(doc))
        val index = HashMap<Page, Int>(doc.pages.size * 2)
        doc.pages.forEachIndexed { i, p -> index[p] = i }
        return com.xnotes.platform.PdfExporter.FlowExport(doc.flow, frame) { index[it] }
    }

    /**
     * Flatten the open note to a PDF written to [out], reporting per-page progress and
     * polling [isCancelled] so a long export can show a dialog and be aborted. The caller
     * runs this off the main thread; it throws on failure (no message side-effects) so the
     * caller can tell success / failure / cancel apart.
     */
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
                expand = settings.prefs.pdfIncludeExpand,
            )
        } finally {
            src?.close()
        }
    }

    val preferences: Preferences get() = settings.prefs

    /**
     * First-run only: a device with no stylus/pen cannot draw at all under the default
     * finger-pans behaviour, so turn finger-draw on automatically. Runs once per install
     * (guarded by [Settings.fingerDrawAutoChecked]); only ever flips the default off→on,
     * never on a device that has a pen — so a stylus tablet keeps finger-pans and any
     * later choice in the Preferences dialog is preserved.
     */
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
        selectionBarLayout = settings.selectionBarLayout
        activeColorIndex = settings.activeColor.coerceIn(0, toolbarColorCount - 1)
        // Render always at 1x (the DPI/supersampling control was removed).
        renderScale = 1.0
        state.renderScale = 1.0
        sidebarVisible = settings.sidebarVisible
        shapeConfig = settings.shapeConfig
        controller.shapeConfig = settings.shapeConfig
        controller.tableToolDefaults = { com.xnotes.canvas.TableToolDefaults(tableToolCols, tableToolRows, tableToolLook, tableToolColor) }
        for (t in ToolDefaults.persistedTools) controller.setToolConfig(t, settings.configFor(t))
        controller.inkColor = toolbarColors[activeColorIndex]
        selectTool(settings.lastTool)
        pushToolsToCanvas()
        applyPagePrefsToState(settings.prefs)
    }

    /** The appearance mode to render: "system" follows the OS dark/light state. */
    private fun resolvedAppearance(p: Preferences): String =
        if (p.uiAppearance == "system") (if (systemInDarkMode) "dark" else "light") else p.uiAppearance

    /** The chrome palette for [p]: the system scheme (default-seeded below Android 12) or a custom seed. */
    private fun buildPalette(p: Preferences, appearance: String = resolvedAppearance(p)): Palette {
        val dark = appearance != "light"
        val m = when (p.materialMode) {
            MaterialColourMode.DUAL -> MaterialColors.seeded(p.materialDualSeed, dark, p.materialStyle, p.materialSurfaceSeed, p.materialContrast)
            MaterialColourMode.SINGLE -> MaterialColors.seeded(p.materialSingleSeed, dark, p.materialStyle, contrast = p.materialContrast)
            MaterialColourMode.SYSTEM -> dynamicMaterialColors(appContext, dark = dark)
                ?: MaterialColors.seeded(Preferences.DEFAULT_MATERIAL_DUAL, dark, surfaceSeed = Preferences.DEFAULT_MATERIAL_SURFACE)
        }
        return Palette.material(appearance, m, p.backgroundBrightness)
    }

    /** The app's theme in its light or dark variant, for the reader; the current mode (OLED included) when it already matches. */
    fun readerPalette(dark: Boolean): Palette {
        val p = settings.prefs
        val appearance = resolvedAppearance(p)
        if ((appearance != "light") == dark) return buildPalette(p, appearance)
        return buildPalette(p, if (dark) "dark" else "light")
    }

    /** The OS dark/light state flipped (uiMode arrives via onConfigurationChanged, no activity
     *  recreation): under the "system" appearance, rebuild the chrome and themed content live. */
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

    /** Thumbnails render with the theme, the page colour and the View defaults: a change to any starts a fresh cache. */
    private fun useThumbnailTheme() {
        val theme = "$palette|${state.pageColorOverride}|$viewDefaults"
        if (thumbnailTheme == theme) return
        thumbnailTheme = theme
        thumbnailGeneration = thumbCache.useTheme(theme)
        synchronized(noteThumbs) { noteThumbs.evictAll() }
        synchronized(pageThumbs) { pageThumbs.evictAll() }
        thumbnailVersion++
    }

    private fun applyPagePrefsToState(p: Preferences) {
        palette = buildPalette(p)
        com.xnotes.platform.AppNightMode.follow(appContext, p.uiAppearance)
        useSwatchesFor(dark = resolvedAppearance(p) != "light")
        cornerStyle = p.cornerStyle
        toolbarLook = p.toolbarLook
        state.palette = palette
        textMeasurer.autoTextColor = { defaultTextColor(state.document) }
        // Boxes following the theme take its text colour afresh.
        for (page in state.document.pages) for (item in page.items) if (item is TextItem) item.reflow()
        state.cornerScale = p.cornerStyle.scale.toDouble()
        com.xnotes.core.model.AudioLook.current = palette.audioLook()
        infiniteOrNull?.applyPalette(palette)
        infiniteOrNull?.applyInputPrefs(
            p.fingerDraws,
            if (p.penButtonTool == "none") null else (Tool.fromId(p.penButtonTool) ?: Tool.ERASER),
            p.zoomLockPan,
            p.detectShapes,
            p.snapRotation90,
            Tool.fromId(p.oneFingerDrag) ?: Tool.PAN,
            Tool.fromId(p.twoFingerDrag),
        )
        infiniteOrNull?.applyZoomRange(p.canvasMinZoomPercent, p.canvasMaxZoomPercent)
        // Both surfaces' pads: the switch is about the device, not about one of them.
        pad.frontBuffering = !p.disableFrontBuffering
        infiniteOrNull?.pad?.frontBuffering = !p.disableFrontBuffering
        state.pageColorOverride = if (p.defaultTemplate == "color") p.pageColor else null
        useViewDefaultsFor(dark = resolvedAppearance(p) != "light")
        useThumbnailTheme()
        controller.fingerDraws = p.fingerDraws
        controller.fingerTool = Tool.fromId(p.oneFingerDrag) ?: Tool.PAN
        controller.twoFingerTool = Tool.fromId(p.twoFingerDrag)
        controller.zoomLockPan = p.zoomLockPan
        controller.detectShapes = p.detectShapes
        controller.snapRotation90 = p.snapRotation90
        flowText.markdownInput = p.markdownInput
        flowText.mathInput = p.mathInput
        flowText.slashCommands = p.slashCommands
        flowText.highlight = { toolbarInk() }
        controller.penButtonTool = if (p.penButtonTool == "none") null else (Tool.fromId(p.penButtonTool) ?: Tool.ERASER)
        controller.penButtonHover = p.penButtonHover
        state.sideMargin = viewSettings.pageGap.toDouble()
        state.pageBorders = !p.hidePageBorders
        cacheMemoryMb = p.cacheMemoryMb
        state.cacheLimit = { cacheBudget() }
        controller.showMargins = p.showMargins
        state.minZoom = if (p.minZoomEnabled) p.minZoomPercent / 100.0 else CanvasState.MIN_ZOOM
        state.maxZoom = (if (p.maxZoomEnabled) p.maxZoomPercent / 100.0 else CanvasState.MAX_ZOOM)
            .coerceAtLeast(state.minZoom)
        state.clampZoomToLimits()
        state.relayout()
    }

    private var cacheMemoryMb = settings.prefs.cacheMemoryMb

    /** What an automatic page-cache budget comes to in this window, in bytes. */
    fun automaticCacheBudget(): Long {
        val m = viewContext.resources.displayMetrics
        val ram = com.xnotes.platform.DeviceMemory.total(viewContext)
        return com.xnotes.canvas.CacheBudget.automatic(m.widthPixels, m.heightPixels, com.xnotes.canvas.CacheBudget.ceiling(ram))
    }

    /** The most cache memory a user may set on this device, in MB. */
    fun maxCacheMemoryMb(): Int = com.xnotes.canvas.CacheBudget.maxMb(com.xnotes.platform.DeviceMemory.total(viewContext))

    /** This pane's page-cache budget in bytes: the user's figure or the automatic one, halved while two panes show. */
    private fun cacheBudget(): Long {
        val whole = if (cacheMemoryMb > 0) cacheMemoryMb.toLong() shl 20 else automaticCacheBudget()
        return if (noteOpen && sibling?.noteOpen == true) whole / 2 else whole
    }

    /** Whether typed markdown markers convert; the text tool's config popup toggles it. */
    var markdownInput by mutableStateOf(settings.prefs.markdownInput)
        private set

    /** Set the Markdown shortcuts preference, applying it to both panes and persisting it. */
    fun setMarkdownInputPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(markdownInput = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.markdownInput = on
            editor.flowText.markdownInput = on
        }
    }

    /** Whether typed "$...$" turns into an equation; the text tool's config popup toggles it. */
    var mathInput by mutableStateOf(settings.prefs.mathInput)
        private set

    fun setMathInputPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(mathInput = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.mathInput = on
            editor.flowText.mathInput = on
        }
    }

    /** Whether "/" opens the command menu; the text tool's config popup toggles it. */
    var slashCommands by mutableStateOf(settings.prefs.slashCommands)
        private set

    /** Set the Slash commands preference, applying it to both panes and persisting it. */
    fun setSlashCommandsPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(slashCommands = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.slashCommands = on
            editor.flowText.slashCommands = on
            if (!on) editor.slashDismissed = null
        }
    }

    /** Whether callout titles follow the app language; the text tool's config popup toggles it. */
    var translateCallouts by mutableStateOf(settings.prefs.translateCallouts)
        private set

    /** Set the callout title preference, relaying out both panes and persisting it. */
    fun setTranslateCalloutsPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(translateCallouts = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.translateCallouts = on
            editor.republishFlow(invalidate = true)
        }
    }

    /** Set fullscreen and persist it as an explicit choice (used by the toolbar, F11, and the
     *  Preferences toggle); lightweight, no canvas refresh. */
    fun setFullscreenPref(v: Boolean) {
        fullscreen = v
        settings = settings.copy(prefs = settings.prefs.copy(startFullscreen = v))
        settingsRepo.save(settings)
    }

    fun toggleFullscreen() = setFullscreenPref(!fullscreen)

    /** Apply edited preferences live and persist (used by the Preferences dialog). */
    fun applyPreferences(p: Preferences) {
        settings = settings.copy(prefs = p)
        for (editor in listOfNotNull(this, sibling)) {
            editor.fullscreen = p.startFullscreen ?: !editor.deviceHasDisplayCutout
            editor.applyPagePrefsToState(p)
            editor.republishFlow(invalidate = true)
            editor.state.invalidateAllCaches()
            editor.refreshView()
            editor.prefsVersion++
            editor.view.requestRender()
        }
        settingsRepo.save(settings)
    }

    /** Apply preferences only the home screen reads, without the canvas refresh [applyPreferences] does. */
    fun applyHomePreferences(p: Preferences) {
        settings = settings.copy(prefs = p)
        cornerStyle = p.cornerStyle
        state.cornerScale = p.cornerStyle.scale.toDouble()
        toolbarLook = p.toolbarLook
        saveSettingsSoon()
        prefsVersion++
    }

    /** Put the toolbar on [position], floating or docked there, as a carry of the bar chose. */
    fun placeToolbar(position: com.xnotes.settings.ToolbarPosition, floating: Boolean) {
        val look = toolbarLook.copy(position = position, floating = floating)
        if (look != toolbarLook) applyHomePreferences(preferences.copy(toolbarLook = look))
    }

    /** Apply an edited toolbar layout live and persist (used by the toolbar customiser). */
    fun applyToolbarLayout(layout: ToolbarLayout) {
        toolbarLayout = layout
        settings = settings.copy(toolbarLayout = layout)
        settingsRepo.save(settings)
    }

    fun applySelectionBarLayout(layout: com.xnotes.core.tools.SelectionBarLayout) {
        selectionBarLayout = layout
        settings = settings.copy(selectionBarLayout = layout)
        settingsRepo.save(settings)
    }

    /** The same, for the infinite canvas's bar. */
    fun applyCanvasToolbarLayout(layout: ToolbarLayout) {
        canvasToolbarLayout = layout
        infiniteOrNull?.toolbarLayout = layout
        settings = settings.copy(canvasToolbarLayout = layout)
        settingsRepo.save(settings)
    }

    /** Set how many colour swatches the toolbar shows (1-15) and persist. */
    fun applyToolbarColorCount(count: Int) {
        val c = count.coerceIn(1, InkPalette.MAX_SWATCHES)
        toolbarColorCount = c
        infiniteOrNull?.toolbarColorCount = c
        if (activeColorIndex >= c) pickColor(c - 1)
        settings = settings.copy(toolbarColorCount = c)
        settingsRepo.save(settings)
    }

    /**
     * Hand the canvas the same persisted pen styles, shape style and ink the paged editor uses, so
     * a pen tuned on one surface is that pen on the other rather than a second one that happens to
     * look similar.
     */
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

    /** Snapshot live state into settings and save (call on pause/stop). */
    fun persist() {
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
                lastCanvasTool = fromCanvas?.tool ?: settings.lastCanvasTool,
                sidebarVisible = sidebarVisible,
                renderScale = renderScale,
            )
        }
        if (noteOpen) saveViewState() // remember this folder note's view for next time
        settingsRepo.save(settings)
        // The note + session writes are heavy for a big note; run them off the main thread so pressing
        // Home never freezes the UI. The process survives to finish them; the debounced autosave during
        // editing bounds any loss on an immediate hard kill.
        flushThen(showOverlay = false) {}
        flushCanvasAutosave()
        saveSession()
        saveCanvasSession()
        secondary?.persist() // the other pane's note has to be flushed on pause too
    }

    /**
     * The activity that owned this editor is gone. Its background work, the save and the session
     * write from its pause among it, is handed to [RetiredEditors]: the next activity lets it run
     * to its end, closes it to anything new, and only then builds its own editor.
     */
    fun retire() {
        secondary?.retire()
        com.xnotes.platform.PdfExports.forget(pdfReplaced)
        RetiredEditors.inProcess.add(background)
    }

    /** Persist the open canvas, or clear the stored one when a canvas is not what is open. */
    private fun saveCanvasSession() {
        val canvas = infiniteOrNull
        if (!canvasOpen || canvas == null) {
            canvasSession.clear()
            return
        }
        canvasSession.save(canvas.document, writeDocument = true)
    }

    /** Persist the working session (open document + zoom/scroll) so the next launch
     *  reopens this note where the user left off, unsaved edits included. */
    private fun saveSession() {
        if (!sessionLoaded) return // don't overwrite the saved note before restore has applied
        if (!noteOpen || canvasOpen) { session.clear(); return } // nothing paged on top: wipe any stale session
        val contentChanged = contentVersion != lastSessionContentVersion
        lastSessionContentVersion = contentVersion
        // Snapshot on the main thread, then write the session off-thread, so saving a big note's
        // session never freezes the UI. Unconditionally, even for a view-state-only refresh: the
        // store re-encodes whatever it is handed when the session file is missing, and handing it
        // the live document would put the writer back on the mutating model.
        val snapshot = state.document.snapshot()
        val zoom = state.zoom
        val sx = state.scrollX
        val sy = state.scrollY
        val locked = zoomLocked
        val vo = viewOverrides
        val reader = readOnly
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                session.save(snapshot, zoom, sx, sy, locked, vo, reader, writeDocument = contentChanged)
            }
        }
    }

    /** Reopen the last session (document + view state). The heavy load runs off the
     *  main thread; the apply runs on the caller's (main) dispatcher. A no-op when
     *  there is no saved session. Drives the launch loader, so it's safe to await. */
    suspend fun restoreSession() {
        // A canvas was open last time: it takes precedence, since only one document is ever on top.
        val canvasDoc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (canvasSession.exists()) canvasSession.load() else null
        }
        if (canvasDoc != null) {
            openCanvasDocument(canvasDoc, canvasDoc.path, canvasDoc.displayName, fromSession = true)
            sessionLoaded = true
            return
        }
        val snap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.load() }
        if (snap != null) {
            state.document = snap.document
            shownUri = snap.document.path
            rebuildPdfSource()
            adoptOpenPdf(snap.document) // track the restored note's temp PDF for later cleanup
            history.clear()
            controller.resetGestureState()
            state.invalidateAllCaches()
            // Prefer this note's own remembered view (folder notes); fall back to the session's
            // saved view for a non-folder/unsaved note; otherwise fit width.
            val saved = viewKey(snap.document.path)?.let { viewStates.get(it) }
            installViewOverrides(saved?.overrides ?: snap.viewOverrides)
            state.pendingInitialView = when {
                saved != null -> InitialView.Restore(saved.zoom, saved.scrollX, saved.scrollY)
                snap.zoom > 0.0 -> InitialView.Restore(snap.zoom, snap.scrollX, snap.scrollY)
                else -> InitialView.FitWidth
            }
            state.didInitialFit = false
            zoomLocked = snap.zoomLocked
            state.zoomLocked = snap.zoomLocked
            state.relayout()
            if (state.viewportW > 0) state.establishInitialView()
            // Resume autosave if the restored note is in the folder. A PDF another app has appended to
            // since is left alone: its edits stay unsaved until the user says to save over it.
            val path = state.document.path
            if (path == null || !isPdfFile(path) || inspectPdf(path) !is XnotesPdf.Inspection.Appended) maybeBindAutosave(path)
            refreshContent()
            view.requestRender()
            recoverRecordings(fromSession = true)
            if (snap.reader && !readOnly) toggleReadOnly()
        }
        sessionLoaded = true
    }

    private fun refreshView() {
        if (editingTable != null || tableMenu != null) tableChromeTick++
        followNotePeek()
        if (!canvasTouched) settlePdfTextMenu()
        zoomPercent = (state.zoom * 100).roundToInt()
        pageIndex = state.currentPageIndex()
        warmVisibleLinks(pageIndex)
        if (controller.isEditingText) editingField = controller.editingField()
        refreshTextBar()
        controller.followSelectionMenu()
    }

    /** Proactively parse the current page's PDF links off-thread (coalesce + cancel-stale) so a tap
     *  lands on a warm cache. Cheap and idempotent; a fast scroll keeps moving the target, so only the
     *  page it settles on is parsed, never a backlog. The on-tap parse stays as a fallback. */
    private fun warmVisibleLinks(pageIndex: Int) {
        val src = pdfSource ?: return
        val pdfIdx = state.document.pages.getOrNull(pageIndex)?.pdfKey ?: return
        src.warmLinks(pdfIdx)
    }

    /** Recompute the floating text style bar's anchor + values (it follows pan/zoom/selection). */
    private fun refreshTextBar() {
        textBar = controller.computeTextBar()
    }

    /** Set the active text box's font family (and the family new boxes are created with). */
    override fun setTextFace(face: FontFace) {
        controller.setTextFace(face)
        refreshTextBar()
    }

    /** Set the active text box's point size (and the size new boxes are created with). */
    override fun setTextPointSize(size: Double) {
        controller.setTextPointSize(size)
        refreshTextBar()
    }

    /** Set the active text box's colour (and the ink new boxes are created with). */
    fun setTextColor(color: Rgba) {
        controller.pickInk(color)
        refreshTextBar()
    }

    override fun updateEditingText(text: String) {
        controller.updateEditingText(text)
    }

    override fun commitText(text: String?) {
        controller.commitTextEdit(text, select = true)
    }

    /** A one-finger drag over the editor scrolls the page (edit stays open), not the box's own text. */
    override fun panWhileEditing(dxFinger: Float, dyFinger: Float) {
        controller.panWhileEditing(dxFinger.toDouble(), dyFinger.toDouble())
    }

    // --- page styles (paper colour + ruling): document-wide ("All Pages") and per-page ---

    /** The document-wide style override; per-page styles layer on top (see [PageStyle]). */
    val documentStyle: PageStyle get() = state.document.style

    /** The page in view, or null when there is none. */
    val currentPage: Page? get() = state.document.pages.getOrNull(state.currentPageIndex())

    /** The current page's own style override (an empty [PageStyle] when there is no page). */
    val currentPageStyle: PageStyle
        get() = currentPage?.style ?: PageStyle()

    /** The saved All Pages style stamped onto newly created notes (empty ⇒ app built-ins). */
    var newNoteStyle by mutableStateOf(settings.newNoteStyle)
        private set

    /** Save (or, passing an empty style, forget) the All Pages style new notes start with. */
    fun saveNewNoteStyle(style: PageStyle) {
        if (newNoteStyle == style) return
        // New notes copy their template from the library, so adopt one only this note carries.
        style.template?.let { if (TemplateLibrary.entry(it) == null) keepNoteTemplate(it) }
        newNoteStyle = style
        settings = settings.copy(newNoteStyle = style)
        settingsRepo.save(settings)
    }

    /** The flow defaults stamped onto newly created notes: the saved ones, else [factoryFlow]. */
    var newNoteFlow by mutableStateOf(settings.newNoteFlow ?: factoryFlow)
        private set

    /** Save (or, passing [factoryFlow], forget) the flow defaults new notes start with. */
    /** What a new text box starts as before anyone sets it: the note text's own font and size, bare. */
    val factoryBox: com.xnotes.core.model.BoxDefaults get() = com.xnotes.core.model.BoxDefaults(factoryFlow.face, factoryFlow.sizePt)

    /** What a new text box starts as: the Text box tool's popup. App-wide. */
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

    /** The page expand stamped onto newly created notes (empty means none). */
    var newNoteMargins by mutableStateOf(settings.newNoteMargins)
        private set

    /** Save (or, passing an empty [page] and the factory [text] margins, forget) the margins new notes start with. */
    fun saveNewNoteMargins(page: PageMargins, text: FlowMargins) {
        newNoteMargins = page
        settings = settings.copy(newNoteMargins = page)
        saveNewNoteFlow(newNoteFlow.copy(margins = text))
        settingsRepo.save(settings)
    }

    fun saveNewNoteFlow(defaults: FlowDefaults) {
        if (newNoteFlow == defaults) return
        newNoteFlow = defaults
        settings = settings.copy(newNoteFlow = defaults.takeIf { it != factoryFlow })
        settingsRepo.save(settings)
    }

    /** The saved background stamped onto newly created canvases (null ⇒ app built-ins). */
    var newCanvasBackground by mutableStateOf(settings.newCanvasBackground)
        private set

    /** Save (or, passing null, forget) the background new canvases start with. */
    fun saveNewCanvasBackground(background: com.xnotes.core.infinite.CanvasBackground?) {
        if (newCanvasBackground == background) return
        newCanvasBackground = background
        settings = settings.copy(newCanvasBackground = background)
        settingsRepo.save(settings)
    }

    override fun swatches(role: SwatchRole): List<Rgba> = settings.swatchesFor(role)

    /** Recolour one circle; notes keep the colours they already use. */
    override fun setSwatch(role: SwatchRole, index: Int, color: Rgba) {
        settings = settings.withSwatch(role, index, color)
        saveSettingsSoon()
    }

    /** A blank document at the user's default page size, custom dimensions included. */
    private fun blankDocument(): Document {
        val (w, h) = settings.prefs.newPagePixels()
        return Document.blankPixels(Document.DEFAULT_NEW_PAGES, w, h).also { it.created = System.currentTimeMillis() }
    }

    /** Stamp the saved new-note defaults (page style + flow config) onto a fresh [doc]. */
    private fun stampNewNoteDefaults(doc: Document): Document {
        doc.style = settings.newNoteStyle
        TemplateLibrary.embed(doc, doc.style.template, imageDir)
        // A default whose template left the library falls back to the built-in ruling.
        doc.style.template?.let { key ->
            if (key != PageTemplates.NONE && !PageTemplates.isBuiltIn(key) && key !in doc.templates && key !in doc.templatePackages) {
                doc.style = doc.style.withTemplate(null, PageTemplates.NONE)
            }
        }
        (settings.newNoteFlow ?: factoryFlow).applyTo(doc.flow)
        doc.margins = settings.newNoteMargins
        return doc
    }

    /** Replace the document-wide ("All Pages") style override, and with it the own styles in [pages]. */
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

    /** Set the All Pages template to [key]; [memory] keeps what the note and the pages following it had for the one left. */
    fun setDocumentTemplate(key: String, memory: TemplateMemory) {
        val change = memory.pickForNote(state.document, key)
        setDocumentStyle(change.style, change.pages)
    }

    /** All Pages back to Default: [memory] forgets everything, and the pages following the note lose their settings. */
    fun resetDocumentStyle(memory: TemplateMemory) {
        val change = memory.resetNote(state.document)
        setDocumentStyle(change.style, change.pages)
    }

    /** Set the current page's template to [key] (null follows All Pages); [memory] keeps what it had for the one left. */
    fun setCurrentPageTemplate(key: String?, memory: TemplateMemory) {
        val page = currentPage ?: return
        setCurrentPageStyle(memory.pickForPage(state.document, page, key))
    }

    /** Replace the current page's style override. */
    fun setCurrentPageStyle(style: PageStyle) {
        val page = currentPage ?: return
        val prev = page.style
        if (prev == style) return
        TemplateLibrary.embed(state.document, style.template, imageDir)
        page.style = style
        applyStyleChange(prev, style, listOf(page))
    }

    // --- text margins (the toolbar's margins popup): the document's flow margins, in mm ---

    val flowMargins: FlowMargins get() = state.document.flow.margins

    fun setFlowMargins(m: FlowMargins) = setFlowConfig(flowConfigValue().copy(margins = m))

    /** The current page's own text margins, or null when it follows the note's. */
    val currentPageTextMargins: FlowMargins?
        get() = state.document.pages.getOrNull(state.currentPageIndex())?.textMargins

    /** Give the current page its own text margins, or null to follow the note's again. */
    fun setCurrentPageTextMargins(m: FlowMargins?) {
        val page = state.document.pages.getOrNull(state.currentPageIndex()) ?: return
        if (page.textMargins == m) return
        page.textMargins = m
        flowConfigChanged()
    }

    // --- expand page (extra paper on any edge): document-wide ("All Pages") and per-page ---

    /** The document-wide expand override; per-page values layer on top (see [PageMargins]). */
    val documentMargins: PageMargins get() = state.document.margins

    /** The current page's own expand override (an empty [PageMargins] when there is no page). */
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

    /** Persisted but not undoable, like a style change. The paper resizes, so caches are dropped and pages laid out again. */
    private fun applyMarginChange() {
        state.invalidatePageGeometry()
        state.relayout()
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    /** Show the margin lines while the popup's slider is held, on top of the "Show margins" pref. */
    fun setMarginPreview(on: Boolean) {
        if (controller.marginPreview == on) return
        controller.marginPreview = on
        view.requestRender()
    }

    var showMargins by mutableStateOf(settings.prefs.showMargins)
        private set

    fun setShowMarginsPref(on: Boolean) {
        settings = settings.copy(prefs = settings.prefs.copy(showMargins = on))
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.showMargins = on
            editor.controller.showMargins = on
            editor.view.requestRender()
        }
    }

    /** The size pages added to the note take, or null when each takes the size of the page before it. */
    val newPageSize: PageSizeChoice? get() = state.document.newPageSize

    /** Replace [newPageSize]; saved with the note but, like a style change, not an undo step. */
    fun setNewPageSize(size: PageSizeChoice?) {
        if (state.document.newPageSize == size) return
        state.document.newPageSize = size
        state.document.dirty = true
        refreshContent()
    }

    /**
     * Apply a style change to the caches and persist it (dirty -> autosave) — deliberately **not**
     * onto the undo stack. The paper colour is filled live each frame, so a colour-only change just
     * repaints; a ruling change ([pages] are the pages it may affect) rebuilds their background caches.
     */
    private fun applyStyleChange(prev: PageStyle, next: PageStyle, pages: List<Page>) {
        val rulingChanged = prev.template != next.template ||
            prev.patternColor != next.patternColor ||
            prev.spacing != next.spacing ||
            prev.accentColor != next.accentColor ||
            prev.params != next.params ||
            prev.colors != next.colors ||
            // A PDF page is drawn with its page colour as its white.
            (prev.pageColor != next.pageColor && pages.any { it.pdfPage != null })
        if (rulingChanged) {
            if (pages.size == 1) state.invalidateBackground(pages[0]) else state.invalidateAllBackgrounds()
        } else {
            state.invalidatePaper()
        }
        if (prev.pageColor != next.pageColor || prev.textColor != next.textColor) republishFlow(invalidate = true)
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    // --- export-time style resolution: resolved against the document being exported (which may be a
    //     closed note loaded by URI, or a page subset), not necessarily the open one ---

    private fun exportPaper(doc: Document, page: Page): Rgba =
        page.resolvedPageColor(doc, state.pageColorOverride) ?: state.palette.paper

    private fun paintExportRuling(doc: Document, page: Page, r: Renderer) {
        val cover = exportFootprint(doc, page)
        paintPaperStrips(r, page.paperStrips(doc, exportPaper(doc, page)))
        TemplateLibrary.paint(r, doc, page, cover, cover)
    }

    /** [page]'s whole paper in page space, margins included, resolved against [doc] (export/thumbnails). */
    private fun exportFootprint(doc: Document, page: Page): com.xnotes.core.geometry.Rect {
        val i = page.insets(doc)
        return com.xnotes.core.geometry.Rect(-i.left, -i.top, i.left + page.width + i.right, i.top + page.height + i.bottom)
    }

    private fun refreshContent() {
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
    }

    // --- side panel ---

    /** A live snapshot of the document's pages, for the side panel (recompose keyed on [contentVersion]). */
    fun pagesSnapshot(): List<Page> = state.document.pages.toList()

    fun pageAt(index: Int): Page? = state.document.pages.getOrNull(index)

    /** The side panel's tab; the panel's own button opens it on Pages. */
    var sidePanelTab by mutableStateOf(SidePanelTab.PAGES)

    /** Bumped to send focus to the search field, its tab open already or not. */
    var searchFocusTick by mutableStateOf(0)
        private set

    /** Shows the Search tab with its field focused (Ctrl+F). */
    fun openSearch() {
        sidePanelTab = SidePanelTab.SEARCH
        sidebarVisible = true
        searchFocusTick++
    }

    // --- search (the side panel's Search tab) ---

    var searchQuery by mutableStateOf("")
        private set
    var searchMatchCase by mutableStateOf(false)
        private set
    var searchWholeWords by mutableStateOf(false)
        private set

    /** The open search's matches so far; null while the tab is closed or the query empty. */
    var searchResults by mutableStateOf<SearchResults?>(null)
        private set

    /** The match prev and next step from, tinted stronger on its page. */
    var searchCurrent by mutableStateOf<SearchHit?>(null)
        private set

    private var search: SearchSession? = null

    /** The page a scan started from, which its first match is picked after. */
    private var searchFrom = 0

    /** The match to stay on when a scan reruns because the note changed. */
    private var searchKeep: SearchHit? = null
    private var searchStampSeen = 0L

    /** A fresh query's first match is brought into view once it is known (an edit's rerun stays put). */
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

    /** What a search of this note reads: [src] for the PDF, the live model for the rest. */
    private fun searchCorpus(src: com.xnotes.platform.PdfSource?) = object : SearchCorpus {
        override fun pdfPages(): IntArray = state.document.pages.let { ps -> IntArray(ps.size) { ps[it].pdfKey ?: -1 } }

        override fun typedTexts(): List<TypedText> {
            republishFlowIfStale()
            return TypedTexts.of(state.document.pages, state.document.flow, publishedFlow?.frame)
        }

        override fun pdfText(index: Int): SearchText? = src?.searchText(index)
    }

    /** The Search tab came into view: a session starts, looking for the query it last had. */
    fun openSearchSession() {
        if (search != null) return
        search = SearchSession(searchCorpus(pdfSource), searchUi, searchWorker).also { it.onResults = ::onSearchResults }
        searchStampSeen = searchStamp()
        runSearch(now = true)
    }

    /** The Search tab went away: the session ends, letting go of the texts it read and its tints. */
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

    /** Steps to the next match, or back to the one before, round the ends. */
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

    /** Makes [hit] the current match and brings it into view. */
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

    /** Changes whenever what a search reads does: the flow, the page list, a text box. */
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

    /** Looks again when an edit changed what the open search reads, staying on the match it was on. */
    private fun refreshSearch() {
        if (search == null) return
        val stamp = searchStamp()
        if (stamp == searchStampSeen) return
        searchStampSeen = stamp
        runSearch(now = false, keep = searchCurrent)
    }

    /**
     * A page's display height/width ratio (rotation-aware). The side panel reserves each thumbnail
     * row's height from this so rows don't grow when their bitmap finishes loading — that resizing
     * was what made the scrollbar thumb wobble while scrolling (its size is derived from the
     * visible rows' heights).
     */
    fun pageAspectRatio(page: Page): Float = (state.displayH(page) / state.displayW(page)).toFloat()

    /**
     * Renders a page to a thumbnail bitmap (paper + PDF/template background + items). [active] is
     * polled before the costly steps (PDF background, each item) so a render abandoned mid-flight —
     * the side-panel row scrolled out of view — bails out instead of burning CPU the scroll needs.
     * [lineFloor] is the template's thinnest line in output px.
     */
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

    /**
     * A defensive copy of a page's items: thumbnails render off the main thread, so iterating
     * [Page.items] directly can race a main-thread edit and throw [ConcurrentModificationException].
     * Retries a few times (an edit is momentary), then gives up rather than crash — a dropped frame
     * re-renders on the next [contentVersion] bump.
     */
    private fun itemsSnapshot(page: Page): List<CanvasItem> {
        repeat(8) {
            try {
                return ArrayList(page.items)
            } catch (_: java.util.ConcurrentModificationException) {
                // a main-thread edit landed mid-copy; retry
            }
        }
        return emptyList()
    }

    /** An already-rendered side-panel thumbnail for [page] at the current content, or null. */
    fun cachedPageThumbnail(page: Page): ImageBitmap? = synchronized(pageThumbs) {
        if (pageThumbsVersion != contentVersion) {
            pageThumbs.evictAll()
            pageThumbsVersion = contentVersion
        }
        pageThumbs.get(page)
    }

    /**
     * The side-panel thumbnail for [page], rendered off the main thread and cached so scrolling the
     * panel reuses bitmaps instead of re-rendering each page on every pass — that re-render churn
     * (heap allocation + GC) was what made the panel scroll janky. Keyed by page identity, so a
     * reorder keeps it; dropped wholesale when [contentVersion] moves (see [cachedPageThumbnail]).
     */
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

    /** Rotate a page-space bitmap by the view rotation, for thumbnails that mirror the canvas. */
    private fun rotateForView(bmp: android.graphics.Bitmap): android.graphics.Bitmap {
        val deg = viewSettings.rotation
        if (deg == 0) return bmp
        val m = android.graphics.Matrix().apply { postRotate(deg.toFloat()) }
        return android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    fun addBookmark(label: String) {
        state.document.bookmarks.add(Bookmark(state.currentPageIndex(), label))
        state.document.dirty = true
        bookmarkVersion++
        dirty = true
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
        state.document.dirty = true
        bookmarkVersion++
        dirty = true
    }

    /** The button the reading islands show left of the gear, "auto" resolved: a bookmark when pages turn one at a time, else search. */
    val readingQuickTool: String
        get() {
            prefsVersion
            val chosen = preferences.readingQuickTool
            if (chosen != "auto") return chosen
            return if (readerSettings.pageMode == com.xnotes.canvas.ReaderPageMode.VERTICAL) "search" else "bookmark"
        }

    /** The bookmark on the page in view, if it has one. */
    val bookmarkHere: Bookmark?
        get() { bookmarkVersion; val page = pageIndex; return state.document.bookmarks.firstOrNull { it.page == page } }

    /** Bookmark the page in view as [label], or take its bookmark off again. */
    fun toggleBookmarkHere(label: String) {
        bookmarkHere?.let { removeBookmark(it); return }
        addBookmark(label)
    }

    // --- file operations (SAF streams provided by the activity) ---

    /**
     * Open the note at [uri], driving the "Opening note…" dialog via [opening]. The heavy part is
     * [DocumentCodec.read] streaming a (possibly large) embedded PDF out to a temp file; on the main
     * thread that would freeze the UI and stall the spinner, so only the read runs on IO and the
     * document swap ([replaceDocument], which only invalidates caches and requests an off-thread
     * render) stays on the caller's main thread. A mid-read Cancel ([cancelOpenInProgress]) discards
     * the loaded note and leaves the explorer as it was. A second tap while one open is in flight is
     * ignored, so two reads never race to swap in a document.
     */
    suspend fun openAsync(uri: String, name: String? = null) =
        openFrom(uri, name) { timing -> readStoredNote(uri, name, timing, ask = true) }

    /**
     * [openAsync]'s work, with the note read by [read]. [unsaved] opens it as holding changes its
     * file does not have yet, so the next save writes them.
     */
    private suspend fun openFrom(
        uri: String,
        name: String?,
        unsaved: Boolean = false,
        read: (com.xnotes.format.DocumentCodec.ReadTiming) -> Document?,
    ) {
        if (opening) return
        openCancelled.set(false)
        opening = true
        val t0 = System.nanoTime()
        var readMs = -1L
        var opened = false
        var holding: String? = null
        try {
            val readStart = System.nanoTime()
            var fileBytes = -1L
            val timing = com.xnotes.format.DocumentCodec.ReadTiming()
            val pdf = DocumentKind.ofName(name.orEmpty()) == DocumentKind.PDF
            // On screen from here: an export of this file that is running is dropped, and none starts.
            if (pdf) com.xnotes.platform.PdfExports.hold(uri)
            opened = false
            holding = uri.takeIf { pdf }
            val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                fileBytes = fileSizeOf(uri)
                read(timing)?.also {
                    it.created = settleCreated(uri, it.created)
                    // Pages already behind their note, from another session or device, are drawn when this one closes.
                    if (pdf && pagesBehind(uri)) com.xnotes.platform.PdfExports.stale(uri, name.orEmpty())
                }
            }
            readMs = (System.nanoTime() - readStart) / 1_000_000
            state.lastOpenInflateMs = timing.inflateMs
            state.lastOpenParseMs = timing.parseMs
            state.lastOpenAssetsMs = timing.assetsMs
            state.lastOpenCompactMs = timing.compactMs
            android.util.Log.i(
                "xnotes.save",
                "open read ${readMs}ms = inflate ${timing.inflateMs} + parse ${timing.parseMs}" +
                    " + assets ${timing.assetsMs} + compact ${timing.compactMs}, $fileBytes bytes",
            )
            if (doc == null) { message = appContext.getString(R.string.err_open_that_note); return }
            if (openCancelled.get()) { doc.pdfFile?.delete(); deleteImageTemps(doc); return } // tapped Cancel mid-read; stay put
            doc.path = uri
            doc.displayName = name
            doc.dirty = false
            if (linkBack?.to != uri) linkBack = null
            if (noteOpen && canvasOpen) leaveCanvasInPlace()
            replaceDocument(doc)
            state.openFileBytes = fileBytes
            state.lastSaveBytes = fileBytes // the on-disk size, until the first autosave rewrites it
            maybeBindAutosave(uri) // resume autosaving if this note lives in the granted folder
            noteOpen = true // push the editor on top of backstage (only on a successful open)
            opened = true
            rememberOpened(uri, name)
            if (openTabs.getOrNull(tabIndex(uri))?.reading == true && !readOnly) toggleReadOnly()
            if (unsaved) {
                state.document.dirty = true
                refreshContent() // which starts the save, for a note that autosaves
            }
        } catch (e: PdfChangedElsewhere) {
            // Not opened yet: which version it opens as is the user's to say.
            pdfConflict = PdfConflict(uri, name, e.staged)
        } catch (e: XNoteFormatException) {
            message = appContext.getString(R.string.err_not_xnotes)
        } catch (e: PdfUnreadable) {
            val locked = e.error == com.xnotes.platform.PdfOpenError.PASSWORD
            message = appContext.getString(if (locked) R.string.err_pdf_password else R.string.err_open_note)
        } catch (e: Exception) {
            message = appContext.getString(R.string.err_open_note)
        } finally {
            // Record the timings for the debug overlay, so a genuinely fast open (read < 160ms, no
            // spinner) can be told apart from a bug where the spinner is wrongly skipped.
            state.lastOpenReadMs = readMs
            state.lastOpenTotalMs = (System.nanoTime() - t0) / 1_000_000
            opening = false
            // An open that did not put the note on screen lets its file go again.
            if (!opened) holding?.let { com.xnotes.platform.PdfExports.release(it) }
        }
    }

    /** [goHome] for the paged note while a canvas takes its place on screen, with no stop at backstage between. */
    private fun leaveNoteInPlace() {
        setAutoScroll(false)
        AudioRecording.stopFor(this)
        AudioPlayback.closeFor(this)
        commitText()
        flowText.endSession()
        saveViewState()
        flushAutosave()
        val closed = autosaveUri
        autosaveUri = null
        endReadOnly()
        releaseOpenPdf()
        com.xnotes.platform.PdfExports.kick()
        autosaveScope.launch {
            noteWriteJob?.join()
            closed?.let { regenerateClosedNoteThumb(it) }
            SyncManager.syncOnNoteExit(appContext, closed)
        }
    }

    /** [goHome] for the canvas while a paged note takes its place on screen. */
    private fun leaveCanvasInPlace() {
        val canvas = infinite
        AudioRecording.stopFor(canvas)
        AudioPlayback.closeFor(canvas)
        canvas.commitText()
        flushCanvasAutosave()
        val closed = canvasAutosaveUri
        canvasAutosaveUri = null
        canvasOpen = false
        autosaveScope.launch {
            canvasWriteJob?.join()
            SyncManager.syncOnNoteExit(appContext, closed)
        }
    }

    /** Aborts an in-flight open (the dialog's Cancel) so the loaded note is discarded, not shown. */
    fun cancelOpenInProgress() { openCancelled.set(true) }

    /** A stored PDF that PDFium would not open, and why. */
    private class PdfUnreadable(val error: com.xnotes.platform.PdfOpenError?) : Exception()

    /**
     * The note the stored file at [uri] holds; [name] is the file's, when the caller has it. A
     * `.pdf` gives the note inside it when it is an xnotes PDF, and otherwise a note of its pages
     * with nothing on them yet. Every reader of a stored note comes through here, so none of them
     * can take a PDF for a bundle. The document's files are temps the caller owns. IO.
     *
     * With [ask], a PDF that another app has written to since xnotes last did is not read at all:
     * [PdfChangedElsewhere] is thrown, for the user to be asked which version to keep.
     */
    private fun readStoredNote(uri: String, name: String? = null, timing: DocumentCodec.ReadTiming? = null, ask: Boolean = false): Document? {
        val u = android.net.Uri.parse(uri)
        if (DocumentKind.ofName(name ?: queryDisplayName(u).orEmpty()) != DocumentKind.PDF) {
            return appContext.contentResolver.openInputStream(u)?.use { codec.read(it, pdfDir, imageDir, timing) }
        }
        // Under the file's lock, so a read never meets an export being copied over the file.
        return com.xnotes.platform.PdfExports.locked(uri) {
            // Another app's bytes after ours. An open asks which to keep; a tile or an export takes ours.
            if (ask && inspectPdf(uri) is XnotesPdf.Inspection.Appended) throw PdfChangedElsewhere(null)
            withNoteInside(u) { note ->
                val input = java.io.BufferedInputStream(java.nio.channels.Channels.newInputStream(note), 64 * 1024)
                codec.read(input, pdfDir, imageDir, timing)
            } ?: pagesOfPdf(u, ask)
        }
    }

    /**
     * Hand [read] the note inside the PDF at [uri], as a window of the open file; null when it holds
     * none of ours. A PDF another app has appended to still holds ours underneath, and gives that.
     */
    private fun <T> withNoteInside(uri: android.net.Uri, read: (FileWindow) -> T): T? =
        appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            // As in [entriesOf], the stream built on the descriptor is never closed.
            val ch = java.io.FileInputStream(pfd.fileDescriptor).channel
            val note = when (val found = XnotesPdf.inspect(ch)) {
                is XnotesPdf.Inspection.Ours -> XnotesPdf.embedded(ch, found)
                is XnotesPdf.Inspection.Appended -> XnotesPdf.embedded(FileWindow(ch, 0L, found.ownLength), found.own)
                // A save that never finished: the note as it was before that save is whole underneath.
                is XnotesPdf.Inspection.Torn -> XnotesPdf.embedded(FileWindow(ch, 0L, found.ownLength), found.own)
                XnotesPdf.Inspection.Plain, XnotesPdf.Inspection.Unreadable -> null
            }
            note?.let(read)
        }

    /** Whether the pages of the PDF at [uri] are behind the note inside it. IO. */
    private fun pagesBehind(uri: String): Boolean = when (val found = inspectPdf(uri)) {
        is XnotesPdf.Inspection.Ours -> found.stale
        is XnotesPdf.Inspection.Torn -> true
        else -> false
    }

    /**
     * Bring the pages of the PDF at [uri] level with its note, when they are behind, before the
     * file is handed to another app. True when they are level; false when the export was
     * cancelled or failed. IO.
     */
    fun freshenPdf(uri: String, onProgress: (Float) -> Unit = {}, isCancelled: () -> Boolean = { false }): Boolean {
        if (!pagesBehind(uri)) return true
        val name = queryDisplayName(android.net.Uri.parse(uri)) ?: return false
        return com.xnotes.platform.PdfExports.exportNow(uri, name, onProgress, isCancelled)
    }

    /** Whether the stored file at [uri] is a PDF whose pages are behind its note. IO. */
    fun pdfNeedsExport(uri: String): Boolean = isPdfFile(uri) && pagesBehind(uri)

    /** Whether the PDF at [uri] holds a note of ours. IO. */
    private fun holdsNote(uri: String): Boolean =
        runCatching { withNoteInside(android.net.Uri.parse(uri)) { true } }.getOrNull() == true

    /**
     * A note of the plain PDF at [uri]: its pages, on the new-note defaults, with nothing drawn yet.
     * PDFium opens a path, not a provider's file, so the pages are read from a private copy, which
     * becomes the note's [Document.pdfFile]. The user's file is only read.
     */
    private fun pagesOfPdf(uri: android.net.Uri, ask: Boolean = false): Document? {
        val staged = java.io.File.createTempFile("src", ".pdf", pdfDir)
        var kept = false
        try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                java.io.FileOutputStream(staged).use { input.copyTo(it, 64 * 1024) }
            } ?: return null
            val source = com.xnotes.platform.PdfSource.open(staged)
            try {
                if (source.pageCount == 0) throw PdfUnreadable(source.openError)
                // A note of ours attached to a PDF that does not read as ours: another app wrote the file whole.
                if (ask && source.attachmentNames().any { com.xnotes.platform.PdfNote.isNote(it) }) {
                    kept = true
                    throw PdfChangedElsewhere(staged)
                }
                val doc = stampNewNoteDefaults(com.xnotes.platform.PdfImporter.import(source))
                kept = true
                return doc
            } finally {
                source.close()
            }
        } finally {
            if (!kept) staged.delete()
        }
    }

    /** A PDF another app has written to since xnotes last did; [staged] is the private copy made of it, when finding out took one. */
    private class PdfChangedElsewhere(val staged: java.io.File?) : Exception()

    /** A PDF that was changed in another app, waiting for the user to say which version to keep. */
    class PdfConflict internal constructor(val uri: String, val name: String?, internal val staged: java.io.File?)

    /** Set when an open met a PDF changed in another app; the activity asks, and answers through one of the three below. */
    var pdfConflict by mutableStateOf<PdfConflict?>(null)
        private set

    /** Cancel: back to the explorer, the file untouched. */
    fun leavePdfConflict() {
        pdfConflict?.staged?.delete()
        pdfConflict = null
    }

    /**
     * Keep editing in xnotes: the note of ours inside the PDF opens, as holding changes the file
     * does not have, so the next save writes the PDF whole and the other app's changes go with it.
     */
    suspend fun keepOurPdf() {
        val conflict = pdfConflict ?: return
        pdfConflict = null
        try {
            openFrom(conflict.uri, conflict.name, unsaved = true) { timing ->
                val staged = conflict.staged
                // Appended to: our file is whole underneath. Rewritten: the note is wherever that app put it, and PdfBox reads it out.
                if (staged == null) return@openFrom readStoredNote(conflict.uri, conflict.name, timing)
                val note = java.io.File.createTempFile("ours", ".xnote", saveTmpDir)
                try {
                    if (!com.xnotes.platform.PdfNote.extract(staged, note, exportMemory())) return@openFrom null
                    java.io.FileInputStream(note).use { codec.read(it, pdfDir, imageDir, timing) }
                } finally {
                    note.delete()
                }
            }
        } finally {
            conflict.staged?.delete()
        }
    }

    /**
     * Keep the other app's changes: the PDF as it stands, without our note, becomes a plain PDF
     * again and opens as one. The ink of ours it shows is part of its pages from here on.
     */
    suspend fun keepTheirPdf() {
        val conflict = pdfConflict ?: return
        pdfConflict = null
        opening = true
        val plain = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    com.xnotes.platform.PdfExports.locked(conflict.uri) {
                        val current = conflict.staged ?: java.io.File.createTempFile("theirs", ".pdf", saveTmpDir).also { copy ->
                            appContext.contentResolver.openInputStream(android.net.Uri.parse(conflict.uri))!!.use { input ->
                                java.io.FileOutputStream(copy).use { input.copyTo(it, 64 * 1024) }
                            }
                        }
                        val stripped = java.io.File.createTempFile("plain", ".pdf", saveTmpDir)
                        try {
                            com.xnotes.platform.PdfNote.strip(current, stripped, exportMemory())
                            val name = conflict.name ?: queryDisplayName(android.net.Uri.parse(conflict.uri)).orEmpty()
                            com.xnotes.platform.PdfExports.replace(conflict.uri, name, stripped).also {
                                if (it) com.xnotes.platform.PdfExports.fresh(conflict.uri)
                            }
                        } finally {
                            stripped.delete()
                            current.delete()
                        }
                    }
                }.getOrDefault(false)
            }
        } finally {
            opening = false
        }
        if (plain) openAsync(conflict.uri, conflict.name) else message = appContext.getString(R.string.err_open_note)
    }

    /** A note being made of a PDF changed in another app, waiting for the user to say which version; [several] in a batch. */
    class PdfVersionQuestion internal constructor(val several: Boolean, internal val reply: kotlinx.coroutines.CompletableDeferred<PdfVersion?>)

    /** Set while Make a note or Convert to note waits on that answer; the activity asks, and answers through [answerPdfVersion]. */
    var pdfVersionQuestion by mutableStateOf<PdfVersionQuestion?>(null)
        private set

    /** The user's answer; null is Cancel, which makes no note. */
    fun answerPdfVersion(version: PdfVersion?) {
        pdfVersionQuestion?.reply?.complete(version)
    }

    /**
     * The version notes are made from in one job. The user is asked the first time a PDF changed in
     * another app is met ([PdfChangedElsewhere]), and the answer stands for the rest of the job.
     */
    private inner class VersionPick(private val several: Boolean) {
        private var picked: PdfVersion? = null

        /** Runs [work] with the pick. Null when it makes nothing, or the user cancels, which cancels the job. */
        suspend fun <T> make(work: (PdfVersion?) -> T?): T? = try {
            work(picked)
        } catch (e: PdfChangedElsewhere) {
            val reply = kotlinx.coroutines.CompletableDeferred<PdfVersion?>()
            pdfVersionQuestion = PdfVersionQuestion(several, reply)
            picked = try {
                reply.await()
            } finally {
                pdfVersionQuestion = null
            }
            if (picked == null) {
                importCancelled.set(true)
                null
            } else {
                work(picked)
            }
        }
    }

    /** PdfBox's working memory for reading a whole PDF: a few tens of MB, then temp files. */
    private fun exportMemory(): com.tom_roush.pdfbox.io.MemoryUsageSetting =
        com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(appContext.cacheDir)

    fun save(output: OutputStream, uri: String, name: String? = null) {
        try {
            synchronized(saveLock) { codec.write(state.document, output) }
            state.document.path = uri
            shownUri = uri
            if (name != null) state.document.displayName = name
            state.document.dirty = false
            maybeBindAutosave(uri) // saving into the folder makes it autosave thereafter
            refreshContent()
            invalidateThumb(uri) // content changed; re-render its tile next time it's shown
        } catch (e: Throwable) {
            // Throwable, not Exception: an OutOfMemoryError mid-encode must surface a message, not crash.
            message = appContext.getString(R.string.err_save_note)
        }
    }

    /**
     * Save the current document over its existing SAF file at [uri] via [writeNoteSafely], so a
     * failed encode never truncates the note, then run [onDone] on the main thread with whether the
     * bytes landed. A failure shows a message, and lets the caller fall back to a Save-As picker.
     *
     * The write goes out on [autosaveScope] + IO like every other save here. Doing it inline was an
     * ANR: an explicit save targets whatever the system picker handed over, and openOutputStream on
     * a cloud provider is an untimed binder call into that provider's process.
     */
    fun saveToThen(uri: String, onDone: (Boolean) -> Unit) {
        noteDebounceJob?.cancel() // this write supersedes a pending debounce
        val doc = state.document
        val startNs = System.nanoTime()
        // Pointers, on the main thread: the writer gets its own page lists over the live items.
        val snapshot = doc.snapshot()
        state.lastSaveSnapshotMs = msSince(startNs)
        // Clean from here, not once the bytes land; see [startNoteWrite] for why.
        val wasDirty = doc.dirty
        doc.dirty = false
        dirty = false
        savingNote = true
        val pending = noteWriteJob // captured, so the join below is on the previous write, not itself
        noteWriteJob = autosaveScope.launch {
            pending?.join() // a write already going out finishes first rather than racing this one
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                writeNoteSafely(uri, snapshot)
            }
            savingNote = false
            if (ok) {
                // The note may have been switched while the bytes were going out; only the document
                // this save belongs to may have its path and autosave binding touched.
                if (state.document === doc) {
                    doc.path = uri
                    maybeBindAutosave(uri)
                    refreshContent()
                }
                invalidateThumb(uri)
            } else {
                if (wasDirty && state.document === doc) { doc.dirty = true; dirty = true }
                message = appContext.getString(R.string.err_save_note)
            }
            state.lastSaveTotalMs = msSince(startNs)
            onDone(ok)
        }
    }

    /** Whether the open note's file is a `.pdf`. */
    val openIsPdf: Boolean get() = DocumentKind.ofName(state.document.displayName.orEmpty()) == DocumentKind.PDF

    /** The open note's file, when it is a PDF, is off the screen: its export may run. */
    private fun releaseOpenPdf(afterMs: Long = 0L) {
        val uri = state.document.path ?: return
        if (openIsPdf) com.xnotes.platform.PdfExports.release(uri, afterMs)
    }

    /**
     * The app has left the screen. A PDF open here may have its pages drawn again, after a moment:
     * a system picker over the app looks the same as leaving it, and is gone again in seconds.
     * Called from the activity's `onStop`, the last point at which Android lets the export's
     * service start.
     */
    fun leftApp() {
        secondary?.leftApp()
        setAutoScroll(false)
        val uri = state.document.path ?: return
        if (!noteOpen || canvasOpen || !openIsPdf) return
        releaseOpenPdf(com.xnotes.platform.PdfExports.LEAVE_HOLD_MS)
        // The save the pause began may still be on its way to leaving the pages behind.
        val saving = state.document.dirty || noteWriteJob?.isActive == true
        if (saving || com.xnotes.platform.PdfExports.isWaiting(uri)) com.xnotes.platform.PdfExports.kick(expecting = true)
    }

    /** The app is back on screen, and with it the PDF open here: an export of it that is running is dropped. */
    fun returnedToApp() {
        secondary?.returnedToApp()
        val uri = state.document.path ?: return
        if (noteOpen && !canvasOpen && openIsPdf) com.xnotes.platform.PdfExports.hold(uri)
    }

    /** Set once, by the first save into a PDF: the activity then asks whether saving PDFs may show a notification. */
    var askPdfNotifications by mutableStateOf(false)
        private set

    /** The question [askPdfNotifications] stands for has been put, or needed no putting. */
    fun pdfNotificationsAsked() {
        askPdfNotifications = false
        if (!settings.pdfNotificationsAsked) settings = settings.copy(pdfNotificationsAsked = true)
    }

    /**
     * Save as, for a note whose file is a PDF: the copy at [uri], named [name], is an xnotes PDF
     * too, written whole, and the open note follows it there. [onDone] gets whether it landed.
     */
    fun savePdfAs(uri: String, name: String?, onDone: (Boolean) -> Unit = {}) {
        noteDebounceJob?.cancel()
        val doc = state.document
        val snapshot = doc.snapshot() // main thread: its own page lists over the live items
        val wasDirty = doc.dirty
        doc.dirty = false
        dirty = false
        savingNote = true
        val pending = noteWriteJob
        noteWriteJob = autosaveScope.launch {
            pending?.join()
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                synchronized(saveLock) {
                    com.xnotes.platform.PdfExports.locked(uri) { runCatching { writePdfWhole(uri, snapshot, name) }.getOrDefault(false) }
                }
            }
            savingNote = false
            if (ok) {
                if (state.document === doc) {
                    doc.path = uri
                    if (name != null) doc.displayName = name
                    maybeBindAutosave(uri)
                    refreshContent()
                }
            } else {
                if (wasDirty && state.document === doc) { doc.dirty = true; dirty = true }
                message = appContext.getString(R.string.err_save_note)
            }
            onDone(ok)
        }
    }

    // --- explorer thumbnails & document identity ---

    /**
     * Canonical identity of a document — provider authority + document id — so the same file
     * reached as a tree URI (the in-app explorer / a folder note) and as a plain document URI
     * (the system "Open…" picker) maps to one key. Shared by the per-note view state ([viewKey])
     * and the creation-time store. Falls back to the raw string for non-document URIs.
     */
    private fun documentKey(uri: String): String = com.xnotes.platform.PdfExports.keyOf(uri)

    /** The storage display name for a document/tree URI (no extension stripped), or null. */
    private fun queryDisplayName(uri: android.net.Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else null
        }
    }.getOrNull()

    /** The first page of a loaded document rendered to a [sidePx]×[sidePx] tile, cropped to the page
     *  top (the square surface clips the overflow). Uses [itemsSnapshot] because the close-hook renders
     *  the live document off-thread, which a main-thread edit can mutate underneath it. [filter] and
     *  [rotation] are the note's own View settings resolved against the global defaults. */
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

    /** Page [index] whole, [heightPx] tall once turned by [rotation], at the page's own shape. */
    private fun renderDocPage(doc: Document, index: Int, heightPx: Int, filter: com.xnotes.canvas.PdfPageFilter, rotation: Int = 0): android.graphics.Bitmap? {
        val page = doc.pages.getOrNull(index) ?: return null
        val cover = exportFootprint(doc, page)
        val turned = rotation == 90 || rotation == 270
        val scale = heightPx.coerceAtLeast(1) / (if (turned) cover.w else cover.h)
        val w = (cover.w * scale).roundToInt().coerceAtLeast(1)
        val h = (cover.h * scale).roundToInt().coerceAtLeast(1)
        return paintDocPage(doc, index, w, h, scale, rotation, filter)
    }

    /** Page [index] painted from its top-left corner at [scale] onto a [w]×[h] surface, then turned by [rotation]. */
    private fun paintDocPage(
        doc: Document, index: Int, w: Int, h: Int, scale: Double, rotation: Int, filter: com.xnotes.canvas.PdfPageFilter,
    ): android.graphics.Bitmap? {
        val page = doc.pages.getOrNull(index) ?: return null
        val cover = exportFootprint(doc, page)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        // Resolve the paper colour against this note's own document/page style (not the open note's).
        val paper = page.resolvedPageColor(doc, state.pageColorOverride) ?: state.palette.paper
        surface.fill(paper)
        val r = surface.renderer()
        r.scale(scale, scale)
        r.translate(-cover.left, -cover.top)
        paintPaperStrips(r, page.paperStrips(doc, paper))
        // A pixel per 300 px of tile, so the ruling survives the disk cache's half-size decode.
        TemplateLibrary.paint(r, doc, page, cover, cover, maxOf(1.0, maxOf(w, h) / 300.0) / scale)
        doc.pdfFile?.let { file ->
            runCatching {
                com.xnotes.platform.PdfSource.create(file)?.let { src ->
                    page.pdfKey?.let { pi ->
                        // The page as it was, before any room: drawn in bands through the room inserted since.
                        val sw = page.sourceWidth
                        val sh = page.sourceHeight
                        val pw = (sw * scale).toInt().coerceAtLeast(1)
                        val ph = (sh * scale).toInt().coerceAtLeast(1)
                        com.xnotes.platform.PdfSource.withPriority(com.xnotes.platform.PdfPriority.THUMBNAIL) {
                            src.renderPage(pi, pw, ph, filter.onPaper(page.resolvedPageColor(doc, state.pageColorOverride)), page.markups)
                        }?.let { bg ->
                            com.xnotes.core.model.Rooms.drawBanded(r, bg, Rect(0.0, 0.0, sw, sh), page.rooms, sw, sh)
                            bg.recycle()
                        }
                    }
                    src.close()
                }
            }
        }
        if (page.pdfPage == null) MarkupPainter.paint(r, page.markups, doc.dpi / 72.0)
        // A closed note's flow is laid out locally (the published snapshot serves the open note only),
        // and only as far as this page, so a tile never sets the formulas further on.
        PageLayers.paint(itemsSnapshot(page), {
            if (!doc.flow.isEmpty) {
                val frame = themedFlowLayout(doc)
                    .layout(doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight, it.textMargins) }, doc.dpi, throughPage = index, firstPage = flowStart(doc))
                FlowPainter.paintPage(r, frame, index, Rect(0.0, 0.0, page.width, page.height))
            }
        }) { it.paint(r) }
        val bmp = surface.bitmap
        if (rotation == 0) return bmp
        val m = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
        return android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    /**
     * The square tile for an infinite canvas: its content framed with a little margin, drawn with
     * the ordinary CPU renderer rather than through GL. The items are the same [CanvasItem]s the
     * paged note holds, so they paint themselves, and doing it here keeps thumbnails off the render
     * thread entirely, with no readback and nothing that needs a live EGL context.
     */
    private fun renderCanvasThumbnailSquare(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        sidePx: Int,
    ): android.graphics.Bitmap? = renderCanvasThumbnail(doc, sidePx, sidePx)

    /** A canvas's content framed with a little margin in a [wPx]×[hPx] tile. */
    private fun renderCanvasThumbnail(
        doc: com.xnotes.core.infinite.InfiniteDocument,
        wPx: Int,
        hPx: Int,
    ): android.graphics.Bitmap? {
        val w = wPx.coerceAtLeast(1)
        val h = hPx.coerceAtLeast(1)
        val surface = com.xnotes.platform.AndroidRasterSurface.create(w, h)
        surface.fill(doc.background.paperColor ?: state.palette.paper)
        val bounds = doc.contentBounds()
        if (bounds != null && bounds.w > 0.0 && bounds.h > 0.0) {
            val r = surface.renderer()
            val margin = minOf(w, h) * 0.06
            val scale = minOf((w - 2 * margin) / bounds.w, (h - 2 * margin) / bounds.h).coerceAtMost(1.0)
            // Centre the content in the tile, whichever way round it is.
            r.translate(
                margin + (w - 2 * margin - bounds.w * scale) / 2.0,
                margin + (h - 2 * margin - bounds.h * scale) / 2.0,
            )
            r.scale(scale, scale)
            r.translate(-bounds.left, -bounds.top)
            for (item in doc.items.toList()) item.paint(r)
        }
        return surface.bitmap
    }

    /** The square thumbnail for the canvas at [uri]; null when it is not a readable canvas. */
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

    /** The square tile for the document at [uri], whichever kind it is; [modified] is its file's, as listed. */
    suspend fun tileThumbnail(uri: String, name: String, modified: Long): ImageBitmap? =
        if (!com.xnotes.core.util.DocumentKind.isDocument(name)) {
            readerThumbnail(uri, name)
        } else if (com.xnotes.core.util.DocumentKind.ofName(name) == com.xnotes.core.util.DocumentKind.CANVAS) {
            canvasTileThumbnail(uri)
        } else {
            noteTileThumbnail(uri, name, modified)
        }

    /**
     * What the tile of the file at [uri] is cached under. A PDF's carries the modified time of the
     * file it was drawn from: other apps write PDFs, and a tile must not outlive the pages it shows.
     */
    private fun thumbKey(uri: String, name: String?, modified: Long): String =
        if (DocumentKind.ofName(name.orEmpty()) == DocumentKind.PDF) "$uri@$modified" else uri
    /** A Markdown file's or image's first page, or a book's cover else its first page (memory-cached only); null for the other reader kinds, which tile as text. */
    private suspend fun readerThumbnail(uri: String, name: String): ImageBitmap? {
        val kind = com.xnotes.core.util.ReaderKind.ofName(name)
        val book = com.xnotes.core.util.ReaderKind.isBook(name)
        if (kind != com.xnotes.core.util.ReaderKind.MARKDOWN && kind != com.xnotes.core.util.ReaderKind.IMAGE && !book) return null
        val key = "reader|$uri"
        synchronized(noteThumbs) { noteThumbs.get(key)?.let { return it } }
        return withContext(thumbDispatcher) {
            delay(150)
            if (!isActive) return@withContext null
            // A book without a cover shows its first page, as any other reader file does.
            val bmp = ((if (book) runCatching { bookCover(uri, kind) }.getOrNull() else null) ?: run {
                // Printed the way the reader shows it, then its first page drawn like a PDF's.
                val pdf = java.io.File.createTempFile("preview", ".pdf", appContext.cacheDir)
                try {
                    readerFileToPdf(appContext, this@Editor, ReaderFile(uri, name), pdf, preview = true)
                        ?.let { com.xnotes.platform.ReaderPdf.renderFirstPage(appContext, android.net.Uri.fromFile(it), pageThumbPx) }
                } finally {
                    pdf.delete()
                }
            })?.asImageBitmap() ?: return@withContext null
            synchronized(noteThumbs) { noteThumbs.put(key, bmp) }
            bmp
        }
    }

    /** A book's cover image, decoded down to about a page thumbnail's height; null when it has none. IO. */
    private fun bookCover(uri: String, kind: com.xnotes.core.util.ReaderKind?): android.graphics.Bitmap? {
        val u = android.net.Uri.parse(uri)
        fun bytes() = appContext.contentResolver.openInputStream(u)?.use { it.readBytes() }
        val cover = when (kind) {
            com.xnotes.core.util.ReaderKind.EPUB -> {
                // A zip is read from a file, so the book is copied out first.
                val temp = java.io.File.createTempFile("cover", ".epub", appContext.cacheDir)
                try {
                    appContext.contentResolver.openInputStream(u)?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: return null
                    java.util.zip.ZipFile(temp).use { zip ->
                        com.xnotes.platform.BookHtml.epubCover(com.xnotes.platform.ReaderHtml.ZipRead { path -> zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } })
                    }
                } finally {
                    temp.delete()
                }
            }
            com.xnotes.core.util.ReaderKind.FB2 -> bytes()?.let { com.xnotes.platform.BookHtml.fb2Cover(it) }
            com.xnotes.core.util.ReaderKind.MOBI -> bytes()?.let { com.xnotes.platform.BookHtml.mobiCover(it) }
            else -> null
        } ?: return null
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(cover, 0, cover.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = com.xnotes.platform.sampleSize(bounds.outWidth, bounds.outHeight, pageThumbPx, pageThumbPx)
        return android.graphics.BitmapFactory.decodeByteArray(cover, 0, cover.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** The square side (px) explorer tiles render at — fixed so rotation/column changes don't re-render. */
    private val tilePx = 600

    /** The height (px) whole-page thumbnails render at. */
    private val pageThumbPx = 600

    /** An already-loaded tile for [uri] at its current content, to seed the grid instantly. */
    fun cachedNoteTile(uri: String, name: String, modified: Long): ImageBitmap? =
        synchronized(noteThumbs) { noteThumbs.get(thumbKey(uri, name, modified)) }

    /**
     * The square thumbnail for the note at [uri], for the explorer grid. Returns a cached hit
     * (memory, then disk) as-is; otherwise renders off the main thread on the single low-priority
     * [thumbDispatcher] (one note at a time) so a folder of many notes fills in gradually without
     * stalling the UI. The cache is authoritative — a cached tile is shown unconditionally; a content
     * change drops it ([invalidateThumb]) so it re-renders, and closing a note regenerates it.
     */
    private suspend fun noteTileThumbnail(uri: String, name: String, modified: Long): ImageBitmap? {
        val generation = thumbnailGeneration
        val key = thumbKey(uri, name, modified)
        synchronized(noteThumbs) { noteThumbs.get(key)?.let { return it } }
        return withContext(thumbDispatcher) {
            delay(150) // let a quick scroll-past cancel this before any heavy work begins
            if (!isActive || !isCurrentThumbnail(generation)) return@withContext null
            synchronized(noteThumbs) { noteThumbs.get(key)?.let { return@withContext it } }
            val bmp = thumbCache.load(key, generation) ?: run {
                val doc = runCatching { readStoredNote(uri, name) }.getOrNull() ?: return@withContext null
                doc.created?.let { createdStore.put(documentKey(uri), it) }
                if (key != uri) countPages(uri, doc, modified)
                try {
                    val vs = viewSettingsFor(uri)
                    renderDocThumbnailSquare(doc, tilePx, pdfPageFilterFor(vs), vs.rotation)?.also { thumbCache.store(key, it, generation) } ?: return@withContext null
                } finally {
                    doc.pdfFile?.delete() // transient doc loaded just for a thumbnail; drop its extracts
                    deleteImageTemps(doc)
                }
            }
            publishThumbnail(key, bmp, generation)
        }
    }

    /**
     * An export draws the same first page the tile already shows, under a new modified time: the
     * cached tile is carried over to it, where drawing it again would mean reading the whole note.
     */
    private fun carryTile(uri: String, name: String, before: Long, after: Long) {
        if (before < 0L || after < 0L || before == after) return
        val generation = thumbnailGeneration
        val old = thumbKey(uri, name, before)
        val new = thumbKey(uri, name, after)
        if (old == new) return
        for ((from, to) in listOf(old to new, pageThumbKey(old) to pageThumbKey(new))) {
            val bmp = runCatching { thumbCache.load(from, generation) }.getOrNull() ?: continue
            thumbCache.store(to, bmp, generation)
            publishThumbnail(to, bmp, generation)
        }
    }

    /** A converted file shows the first page it showed before: its cached tile goes with it to the new file. */
    private fun carryTileAcross(oldUri: String, oldName: String, oldModified: Long, newUri: String, newName: String) {
        val generation = thumbnailGeneration
        val newModified = stampOf(newUri)?.modified ?: return
        val old = thumbKey(oldUri, oldName, oldModified)
        val new = thumbKey(newUri, newName, newModified)
        for ((from, to) in listOf(old to new, pageThumbKey(old) to pageThumbKey(new))) {
            val bmp = runCatching { thumbCache.load(from, generation) }.getOrNull() ?: continue
            thumbCache.store(to, bmp, generation)
            publishThumbnail(to, bmp, generation)
        }
    }

    /** The key a document's whole-page thumbnail is cached under, beside its square tile's, [tile]. */
    private fun pageThumbKey(tile: String): String = "$tile#page"

    /** An already-rendered whole-page thumbnail for [uri], to seed a tile instantly. */
    fun cachedPageThumb(uri: String, name: String, modified: Long): ImageBitmap? =
        synchronized(noteThumbs) { noteThumbs.get(pageThumbKey(thumbKey(uri, name, modified))) }

    /**
     * The first page whole, for Gallery and the "Whole page" tiles: [pageThumbPx] tall at the page's own shape,
     * or for a canvas its content in a landscape frame of the same size. Cached like the square tiles, and dropped
     * with them when the document changes.
     */
    suspend fun pageThumbnail(uri: String, name: String, modified: Long): ImageBitmap? {
        if (!com.xnotes.core.util.DocumentKind.isDocument(name)) return readerThumbnail(uri, name)
        val generation = thumbnailGeneration
        val key = pageThumbKey(thumbKey(uri, name, modified))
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
                    val doc = runCatching { readStoredNote(uri, name) }.getOrNull() ?: return@withContext null
                    try {
                        val vs = viewSettingsFor(uri)
                        renderDocPage(doc, 0, pageThumbPx, pdfPageFilterFor(vs), vs.rotation)
                    } finally {
                        doc.pdfFile?.delete()
                        deleteImageTemps(doc)
                    }
                } ?: return@withContext null
                rendered.also { thumbCache.store(key, it, generation) }
            }
            publishThumbnail(key, bmp, generation)
        }
    }

    /** The first [max] pages of the note at [uri], each [heightPx] tall, for a preview's page strip; empty for a canvas. */
    suspend fun pageStrip(uri: String, name: String, max: Int, heightPx: Int): List<ImageBitmap> {
        val generation = thumbnailGeneration
        if (DocumentKind.ofName(name) == DocumentKind.CANVAS) return emptyList()
        return withContext(thumbDispatcher) {
            val doc = runCatching { readStoredNote(uri, name) }.getOrNull() ?: return@withContext emptyList()
            try {
                val vs = viewSettingsFor(uri)
                val filter = pdfPageFilterFor(vs)
                (0 until minOf(max, doc.pages.size)).mapNotNull { i ->
                    if (!isActive || !isCurrentThumbnail(generation)) return@withContext emptyList()
                    runCatching { renderDocPage(doc, i, heightPx, filter, vs.rotation) }.getOrNull()?.asImageBitmap()
                }.takeIf { isActive && isCurrentThumbnail(generation) } ?: emptyList()
            } finally {
                doc.pdfFile?.delete()
                deleteImageTemps(doc)
            }
        }
    }

    /** Delete the temp image files backing a transient document (thumbnail/export/cancelled open), so
     *  they don't pile up in [imageDir] until the next launch purge. Never called on the open note. */
    private fun deleteImageTemps(doc: Document) {
        for (page in doc.pages) for (item in page.items) {
            if (item is ImageItem) runCatching { item.image.file.delete() }
            if (item is com.xnotes.core.model.AudioItem) runCatching { item.audio.file.delete() }
        }
        for (file in doc.templatePackages.values) runCatching { file.delete() }
    }

    /** [deleteImageTemps] for a canvas, whose items are one flat list rather than per page. */
    private fun deleteCanvasImageTemps(doc: com.xnotes.core.infinite.InfiniteDocument) {
        for (item in doc.items) {
            if (item is ImageItem) runCatching { item.image.file.delete() }
            if (item is com.xnotes.core.model.AudioItem) runCatching { item.audio.file.delete() }
        }
    }

    /** Drop a note's cached tile (memory + disk) so it re-renders with fresh content next time it's shown. */
    private fun invalidateThumb(uri: String) {
        synchronized(noteThumbs) { noteThumbs.remove(uri); noteThumbs.remove(pageThumbKey(uri)) }
        thumbCache.remove(uri)
        thumbCache.remove(pageThumbKey(uri))
    }

    /**
     * Render the just-closed note's tile from the in-memory document and cache it (memory + disk), so
     * the grid shows it instantly and current. Runs on the low-priority [thumbDispatcher]; identity-
     * guarded so that if the user has already opened another note (state.document changed) it bails
     * rather than caching the wrong pixels. Called from [goHome] — never during editing.
     */
    private suspend fun regenerateClosedNoteThumb(uri: String) {
        val generation = thumbnailGeneration
        val doc = state.document
        // A PDF's tile is asked for by the file's modified time, which the save just made has set.
        val key = thumbKey(uri, doc.displayName, knownStamps[uri]?.modified ?: -1L)
        // The closing note's own filter + rotation, captured before any swap.
        val filter = pdfPageFilter()
        val rotation = viewSettings.rotation
        withContext(thumbDispatcher) {
            if (state.document !== doc) return@withContext // a new note was opened; don't cache stale pixels
            val bmp = runCatching { renderDocThumbnailSquare(doc, tilePx, filter, rotation) }.getOrNull() ?: return@withContext
            thumbCache.store(key, bmp, generation)
            // A cached tile is never drawn again, and drawing is where a PDF's pages get counted.
            knownStamps[uri]?.modified?.let { if (key != uri) countPages(uri, doc, it) }
            // The whole-page tile is drawn again the next time it's shown.
            synchronized(noteThumbs) { noteThumbs.remove(pageThumbKey(key)) }
            thumbCache.remove(pageThumbKey(key))
            publishThumbnail(key, bmp, generation)
        }
    }

    /** Whether the next launch should open the home screen (true) or the last-open note (false). */
    val startOnHome: Boolean get() = settings.startOnHome

    /** Record whether the home screen is the current surface, so relaunch returns to it. */
    fun setStartOnHome(home: Boolean) {
        if (settings.startOnHome != home) {
            settings = settings.copy(startOnHome = home)
            settingsRepo.save(settings)
        }
    }

    // --- in-app file explorer (a user-granted SAF tree) ---

    fun updateBrowseRoot(treeUri: String) {
        colorNames = emptyMap()
        browseRoot = treeUri
        settings = settings.copy(browseRoot = treeUri)
        settingsRepo.save(settings)
        browseCache.clear()
        rootNameCache.clear()
        reloadTemplateLibrary()
    }

    /** Browse the app's own private storage instead of a granted folder; no SAF grant needed. */
    fun useInternalStorage() {
        updateBrowseRoot(com.xnotes.platform.AppStorageDocumentsProvider.treeUri(appContext).toString())
    }

    var onboardingOpen by mutableStateOf(!settings.onboardingDone)
        private set

    /** Saved as not done, so a language switch that rebuilds the activity comes back to the setup. */
    fun restartOnboarding() {
        onboardingOpen = true
        settings = settings.copy(onboardingDone = false)
        settingsRepo.save(settings)
    }

    fun finishOnboarding() {
        onboardingOpen = false
        settings = settings.copy(onboardingDone = true)
        settingsRepo.save(settings)
    }

    /**
     * Copies everything under [fromTree]'s root into [toTree]'s root and keeps the originals. Byte streams,
     * not DocumentsContract.copyDocument, because the two trees usually live in different providers.
     * Returns (copied, failed) counts. IO, call off-thread.
     */
    fun copyStorage(fromTree: String, toTree: String): Pair<Int, Int> {
        val resolver = appContext.contentResolver
        var copied = 0
        var failed = 0
        fun copyChildren(fromDocId: String, toParent: android.net.Uri) {
            val taken = childDocumentUris(toTree, android.provider.DocumentsContract.getDocumentId(toParent))
                .mapNotNullTo(HashSet()) { queryDisplayName(it)?.lowercase() }
            for (src in childDocumentUris(fromTree, fromDocId)) {
                val ok = runCatching {
                    val name = queryDisplayName(src) ?: return@runCatching false
                    val isDir = resolver.getType(src) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    val newName = uniqueCopyName(name, taken, splitExtension = !isDir).also { taken += it.lowercase() }
                    val mime = if (isDir) android.provider.DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                    val dest = android.provider.DocumentsContract.createDocument(resolver, toParent, mime, newName)
                        ?: return@runCatching false
                    if (isDir) {
                        copyChildren(android.provider.DocumentsContract.getDocumentId(src), dest)
                        true
                    } else {
                        resolver.openInputStream(src)?.use { input ->
                            resolver.openOutputStream(dest, "wt")?.use { output -> input.copyTo(output); true }
                        } ?: false
                    }
                }.getOrDefault(false)
                if (ok) copied++ else failed++
            }
        }
        val from = android.net.Uri.parse(fromTree)
        val to = android.net.Uri.parse(toTree)
        copyChildren(
            android.provider.DocumentsContract.getTreeDocumentId(from),
            android.provider.DocumentsContract.buildDocumentUriUsingTree(to, android.provider.DocumentsContract.getTreeDocumentId(to)),
        )
        browseCache.clear()
        return copied to failed
    }

    /** The pins under the current explorer root; the rest wait for their folder to be the root again. */
    val sidebarPins: List<com.xnotes.settings.PinnedFolder>
        get() = browseRoot?.let { root -> pinnedFolders.filter { isUnderTree(it.uri, root) } }.orEmpty()

    /** Explorer colour of each pinned folder, by pin uri. */
    var pinColors by mutableStateOf<Map<String, Rgba>>(emptyMap())
        private set

    /** Re-reads [pinColors] from each pin's parent sidecar, one read per parent. IO. */
    fun loadPinColors() {
        val root = browseRoot ?: run { pinColors = emptyMap(); return }
        val tree = android.net.Uri.parse(root)
        val colors = HashMap<String, Map<String, Rgba>>()
        pinColors = sidebarPins.mapNotNull { pin ->
            val parent = parentDocIdOf(pin.uri) ?: return@mapNotNull null
            val name = queryDisplayName(android.net.Uri.parse(pin.uri)) ?: pin.name
            val color = colors.getOrPut(parent) { findChildDocId(tree, parent, SIDECAR_DIR, dir = true)?.let { readSidecarColors(tree, it) }.orEmpty() }[name]
            color?.let { pin.uri to it }
        }.toMap()
    }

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

    /** The explorer's (doc id, name) stack from [treeUri]'s root down to [folderUri], or null when it can't be reached. IO. */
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

    /** On wide screens, whether the home sidebar is collapsed to its icon rail. */
    var backstageRail by mutableStateOf(settings.backstageRail)
        private set

    fun showRail(rail: Boolean) {
        if (settings.backstageRail == rail) return
        backstageRail = rail
        settings = settings.copy(backstageRail = rail)
        // Written after the fold settles: serializing every setting on the tap stalled the fold's first frame.
        saveSettingsSoon()
    }

    private var settingsSaveJob: kotlinx.coroutines.Job? = null

    /** Persist [settings] a moment after the tap that changed them; changes in between share the one write. */
    private fun saveSettingsSoon() {
        settingsSaveJob?.cancel()
        settingsSaveJob = autosaveScope.launch { delay(SETTINGS_SAVE_DELAY_MS); settingsRepo.save(settings) }
    }

    /** Notes and canvases opened, newest first; read from the live settings, which cloud sync may merge into. */
    val recentDocs: List<com.xnotes.settings.RecentDoc>
        get() { sharedRecents.value; return settings.recentDocs }

    private fun setRecents(list: List<com.xnotes.settings.RecentDoc>) {
        if (list == recentDocs) return
        sharedRecents.value = list
        settings = settings.copy(recentDocs = list)
        saveSettingsSoon()
    }

    /** Put [uri] at the front of Recent. Main thread. */
    private fun rememberOpened(uri: String, name: String?) {
        val key = documentKey(uri)
        val entry = com.xnotes.settings.RecentDoc(uri, name ?: uri.substringAfterLast('/'), System.currentTimeMillis())
        setRecents((listOf(entry) + recentDocs.filterNot { documentKey(it.uri) == key }).take(RECENT_MAX))
        val at = tabIndex(uri)
        setTabs(
            if (at < 0) openTabs + com.xnotes.settings.OpenTab(uri, entry.name)
            else openTabs.toMutableList().also { it[at] = it[at].copy(uri = uri, name = entry.name) },
        )
        shownUri = uri
    }

    /** The notes and canvases kept as tabs, in strip order; both panes share them. */
    val openTabs: List<com.xnotes.settings.OpenTab>
        get() { sharedTabs.value; return settings.openTabs }

    /** The document this pane shows, as the tabs know it; null for an unsaved note. Meaningful only while [noteOpen]. */
    var shownUri by mutableStateOf<String?>(null)
        private set

    private fun setTabs(tabs: List<com.xnotes.settings.OpenTab>) {
        // A split tab whose second half closed or moved away is a tab on its own again.
        val list = tabs.mapIndexed { i, t ->
            if (t.pair != null && tabs.getOrNull(i + 1)?.let { documentKey(it.uri) == documentKey(t.pair) } != true) t.copy(pair = null) else t
        }
        if (list == openTabs) return
        sharedTabs.value = list
        settings = settings.copy(openTabs = list)
        saveSettingsSoon()
    }

    private fun tabIndex(uri: String): Int {
        val key = documentKey(uri)
        return openTabs.indexOfFirst { documentKey(it.uri) == key }
    }

    fun closeTab(uri: String) {
        val key = documentKey(uri)
        setTabs(openTabs.filterNot { documentKey(it.uri) == key })
    }

    fun moveTabFirst(uri: String) = moveTab(uri, 0)

    /** Move the tab of [uri], with the other half of its split tab, to [to] in the list without them. */
    fun moveTab(uri: String, to: Int) {
        val tabs = openTabs.toMutableList()
        var at = tabIndex(uri)
        if (at < 0) return
        if (at > 0 && tabs[at - 1].pair != null) at--
        val moved = List(if (tabs[at].pair != null) 2 else 1) { tabs.removeAt(at) }
        var dest = to.coerceIn(0, tabs.size)
        if (dest > 0 && tabs[dest - 1].pair != null) dest-- // never between a split tab's halves
        tabs.addAll(dest, moved)
        setTabs(tabs)
    }

    /** The split tab [uri] is half of, as its first and second pane's uris and its divider; null for a tab on its own. */
    fun tabPair(uri: String): Triple<String, String, Float>? {
        val tabs = openTabs
        val at = tabIndex(uri)
        val lead = tabs.getOrNull(at)?.takeIf { it.pair != null } ?: tabs.getOrNull(at - 1)?.takeIf { at > 0 && it.pair != null } ?: return null
        return Triple(lead.uri, tabs[tabs.indexOf(lead) + 1].uri, lead.ratio)
    }

    /** Keep [first] and [second] as one split tab, [second] moved right after [first]. */
    fun pairTabs(first: String, second: String, ratio: Float) {
        if (documentKey(first) == documentKey(second)) return
        val tabs = unpaired(unpaired(openTabs, first), second).toMutableList()
        val b = tabs.indexOfFirst { documentKey(it.uri) == documentKey(second) }
        if (b < 0) return
        val partner = tabs.removeAt(b)
        val a = tabs.indexOfFirst { documentKey(it.uri) == documentKey(first) }
        if (a < 0) return
        tabs[a] = tabs[a].copy(pair = partner.uri, ratio = ratio, swapped = false)
        tabs.add(a + 1, partner)
        setTabs(tabs)
    }

    /** Split the split tab [uri] is half of back into two tabs. */
    fun unpairTab(uri: String) = setTabs(unpaired(openTabs, uri))

    /** Whether the split tab [uri] is half of shows its second pane first. */
    fun tabPairSwapped(uri: String): Boolean = tabPair(uri)?.let { openTabs.getOrNull(tabIndex(it.first))?.swapped } == true

    /** Trade the sides of the split tab [uri] is half of. */
    fun swapTabPair(uri: String) {
        val at = tabPair(uri)?.let { tabIndex(it.first) } ?: return
        setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(swapped = !it[at].swapped) })
    }

    /** Remember [ratio] as the divider of the split tab [uri] leads. */
    fun setPairRatio(uri: String, ratio: Float) {
        val at = tabIndex(uri)
        if (openTabs.getOrNull(at)?.pair != null) setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(ratio = ratio) })
    }

    private fun unpaired(tabs: List<com.xnotes.settings.OpenTab>, uri: String): List<com.xnotes.settings.OpenTab> {
        val key = documentKey(uri)
        return tabs.map { t -> if (t.pair != null && (documentKey(t.uri) == key || documentKey(t.pair) == key)) t.copy(pair = null) else t }
    }

    fun colorTab(uri: String, color: Rgba?) {
        val at = tabIndex(uri)
        if (at >= 0) setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(color = color) })
    }

    /** Close every tab but those of [uris], the documents on screen. */
    fun keepOnlyTabs(uris: List<String>) {
        val keys = uris.map(::documentKey).toSet()
        setTabs(openTabs.filter { documentKey(it.uri) in keys })
    }

    /** Forget everything in Recent. */
    fun clearRecents() = setRecents(emptyList())

    /** Drop from Recent everything at or under [docUri], a deleted or trashed document. */
    private fun dropRecentsWithin(docUri: String) {
        val key = documentKey(docUri)
        autosaveScope.launch {
            setRecents(recentDocs.filterNot { com.xnotes.core.util.DocKeys.within(documentKey(it.uri), key) })
            setTabs(openTabs.filterNot { com.xnotes.core.util.DocKeys.within(documentKey(it.uri), key) })
        }
    }

    /**
     * What Recent shows under [treeUri]: each document as it is now, when it was opened and the folder it's in.
     * A document that has gone is dropped from Recent. One query per document; IO.
     */
    fun recentEntries(treeUri: String): List<RecentEntry> {
        val tree = android.net.Uri.parse(treeUri)
        val colors = HashMap<String, Map<String, Rgba>>()
        val folders = HashMap<String, String?>()
        val gone = ArrayList<String>()
        val hidden = if (preferences.showHidden) emptySet() else preferences.hiddenItems
        val out = recentDocs.filter { r ->
            isUnderTree(r.uri, treeUri) && hidden.none { com.xnotes.core.util.DocKeys.within(documentKey(r.uri), it) }
        }.mapNotNull { r ->
            val docId = runCatching { android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(r.uri)) }.getOrNull() ?: return@mapNotNull null
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            val stamp = stampOf(uri.toString()) ?: run { gone.add(r.uri); return@mapNotNull null }
            val name = queryDisplayName(uri) ?: r.name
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
        if (gone.isNotEmpty()) autosaveScope.launch { setRecents(recentDocs.filterNot { it.uri in gone }) }
        return out.distinctBy { it.entry.documentUri }
    }

    /** The folder the explorer last showed, for Home to open on again. */
    val lastFolder: String? get() = settings.lastFolder

    fun setLastFolder(uri: String?) {
        if (settings.lastFolder == uri) return
        settings = settings.copy(lastFolder = uri)
        saveSettingsSoon()
    }

    /** The key a folder's own view is kept under: the same identity [documentKey] gives its document uri. */
    fun folderKey(treeUri: String, docId: String): String = "${android.net.Uri.parse(treeUri).authority}|$docId"

    /** The view folder [key] shows in. */
    fun viewFor(key: String?): ExplorerView =
        if (settings.prefs.perFolderViews && key != null) folderViews[key] ?: explorerView else explorerView

    /** Changes folder [key]'s view, or every folder's while views are shared; a null [view] resets it. */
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

    /** Sets the layout every folder without a view of its own opens in (Preferences' default layout). */
    fun setDefaultLayout(layout: com.xnotes.settings.ExplorerLayout) {
        explorerView = explorerView.copy(layout = layout)
        settings = settings.copy(explorerView = explorerView)
        saveSettingsSoon()
    }

    /** Forget the granted folder: release its SAF permission and clear the root. */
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

    /** The granted root folder's display name (e.g. "Documents"), or null. */
    fun browseRootName(treeUri: String): String? {
        val tree = android.net.Uri.parse(treeUri)
        val root = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            tree, android.provider.DocumentsContract.getTreeDocumentId(tree),
        )
        return queryDisplayName(root)?.also { rootNameCache[treeUri] = it }
    }

    /** Cached root-folder name, to seed the breadcrumb instantly before the refresh. */
    fun cachedRootName(treeUri: String): String? = rootNameCache[treeUri]

    /** Creates a subfolder [name] under [parentDocId] in tree [treeUri]; IO, call off-thread. */
    fun createFolder(treeUri: String, parentDocId: String, name: String): Boolean = runCatching {
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), parentDocId)
        android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, name,
        ) != null
    }.getOrDefault(false)

    /**
     * The stem a new note gets from the filename template, expanded against the current moment.
     * A template carrying `#` advances its number past every name in [takenLower] (lowercased,
     * with extension); one that doesn't is returned as-is, for the caller to de-duplicate.
     */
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

    /** Resolves a document file name: blank -> the filename template; else ensures the extension
     *  for [kind] and avoids conflicts with a "_N" suffix. */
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

    /** Creates a new `.xnote` named [name] under [parentDocId], written by [write]; returns its URI, or null.
     *  If [write] throws (an IO error, or a cancelled import), the half-written file is deleted so a failed
     *  import never leaves an empty/partial note behind. */
    private fun createNoteFile(
        treeUri: String,
        parentDocId: String,
        name: String,
        mime: String = "application/octet-stream",
        write: (OutputStream) -> Unit,
    ): String? {
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), parentDocId)
        val uri = runCatching {
            android.provider.DocumentsContract.createDocument(appContext.contentResolver, parent, mime, name)
        }.getOrNull() ?: return null
        return runCatching {
            appContext.contentResolver.openOutputStream(uri, "wt")?.use { write(it) }
            uri.toString()
        }.getOrElse {
            runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
            null
        }
    }

    /** Creates a blank `.xcanvas` under [parentDocId]; returns its URI, or null. IO — call off-thread. */
    fun createBlankCanvasFile(treeUri: String, parentDocId: String, rawName: String): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.CANVAS)
        return createNoteFile(treeUri, parentDocId, name) {
            val doc = com.xnotes.core.infinite.InfiniteDocument(created = System.currentTimeMillis())
            settings.newCanvasBackground?.let { bg -> doc.background = bg }
            canvasCodec.write(doc, it)
        }
    }

    /** Creates a blank `.xnote` under [parentDocId]; returns its URI, or null. IO — call off-thread. */
    fun createBlankNoteFile(treeUri: String, parentDocId: String, rawName: String): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val blank = blankDocument().also { stampNewNoteDefaults(it) }
        return createNoteFile(treeUri, parentDocId, name) { codec.write(blank, it) }
    }

    /** What the New note screen chose: the page size in mm, every page's style, and the cover's when there is one. */
    class NewNoteSetup(val widthMm: Double, val heightMm: Double, val style: PageStyle, val cover: PageStyle?)

    /** Creates a `.xnote` under [parentDocId] as [setup] describes, a cover first when it has one; returns its URI, or null. IO. */
    fun createNoteFile(treeUri: String, parentDocId: String, rawName: String, setup: NewNoteSetup): String? {
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val dpi = PageSize.DEFAULT_DPI
        val w = PageSize.mmToPx(setup.widthMm, dpi)
        val h = PageSize.mmToPx(setup.heightMm, dpi)
        val doc = Document.blankPixels(Document.DEFAULT_NEW_PAGES, w, h, dpi).also { it.created = System.currentTimeMillis() }
        doc.style = setup.style
        TemplateLibrary.embed(doc, setup.style.template, imageDir)
        (settings.newNoteFlow ?: factoryFlow).applyTo(doc.flow)
        setup.cover?.let { style ->
            // The cover's design runs to the paper's edge, whatever margins the pages get later.
            val cover = Page(w, h, style = style, margins = PageMargins(0.0, 0.0, 0.0, 0.0)).also { it.cover = true }
            TemplateLibrary.embed(doc, style.template, imageDir)
            doc.pages.add(0, cover)
        }
        return createNoteFile(treeUri, parentDocId, name) { codec.write(doc, it) }
    }

    /** Imports the PDF at [pdfFile] into a new `.xnote` under [parentDocId] (named after [rawName]);
     *  returns its URI, or null. The PDF is streamed straight into the bundle, never held in RAM.
     *  [version] is as for [noteToMake], which throws for the user to be asked. IO. */
    fun createPdfNoteFile(treeUri: String, parentDocId: String, rawName: String, pdfFile: java.io.File, version: PdfVersion? = null): String? {
        val source = com.xnotes.platform.PdfSource.open(pdfFile)
        lastImportError = source.openError
        if (source.pageCount == 0) {
            source.close()
            return null
        }
        // An xnotes PDF made into a note is the note inside it, ink still editable, not its pages with the ink baked in.
        if (source.attachmentNames().any { com.xnotes.platform.PdfNote.isNote(it) }) {
            source.close()
            noteToMake(pdfFile, version)?.let { note ->
                try {
                    val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
                    return createNoteFile(treeUri, parentDocId, name) { out -> java.io.FileInputStream(note).use { it.copyTo(out, copyBuffer) } }
                } finally {
                    note.delete()
                }
            }
            // The pages are taken instead, without the note riding along inside them.
            val plain = java.io.File.createTempFile("plain", ".pdf", pdfDir)
            try {
                com.xnotes.platform.PdfNote.strip(pdfFile, plain, exportMemory())
                return createPdfNoteFile(treeUri, parentDocId, rawName, plain)
            } catch (e: Exception) {
                return null
            } finally {
                plain.delete()
            }
        }
        val doc = com.xnotes.platform.PdfImporter.import(source, state.document.dpi) // doc.pdfFile = pdfFile
        stampNewNoteDefaults(doc)
        doc.created = System.currentTimeMillis()
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val uri = createNoteFile(treeUri, parentDocId, name) { codec.write(doc, it) { importCancelled.get() } }
        source.close()
        return uri
    }

    /** Saves the picked `.xnote` or `.xcanvas` ([sourceName] tells which) at [file] into a new file under [parentDocId]
     *  (named after [rawName]); returns its URI, or null. Streamed copy, so a big embedded PDF never loads into RAM. IO. */
    fun createNoteFileFromFile(treeUri: String, parentDocId: String, rawName: String, file: java.io.File, sourceName: String = ""): String? {
        val kind = com.xnotes.core.util.DocumentKind.ofName(sourceName)?.takeIf { it == com.xnotes.core.util.DocumentKind.CANVAS }
            ?: com.xnotes.core.util.DocumentKind.NOTE
        val reads = runCatching { // validate it reads (no PDF extraction)
            java.io.FileInputStream(file).use { if (kind == com.xnotes.core.util.DocumentKind.CANVAS) canvasCodec.read(it) else codec.read(it) }
        }.isSuccess
        if (!reads) return null
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, kind)
        return createNoteFile(treeUri, parentDocId, name) { out -> copyStream(java.io.FileInputStream(file), out) { importCancelled.get() } }
    }

    /** Imports the image at [imgFile] into a new single-page `.xnote` whose page matches the image,
     *  the image filling it edge to edge. Returns its URI, or null. IO — call off-thread. */
    fun createImageNoteFile(treeUri: String, parentDocId: String, rawName: String, imgFile: java.io.File): String? {
        val doc = imageDocument(imgFile) ?: return null
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        return createNoteFile(treeUri, parentDocId, name) { codec.write(doc, it) { importCancelled.get() } }
    }

    /**
     * The note to make of the PDF in [pdf], which lists a note of ours: the one it carries, as
     * [noteCarriedBy] gives it, or null when the note is to be made of its pages. That is when it
     * carries none that reads, and when another app has changed it and [version] says theirs.
     * Changed, with no [version] yet, it throws [PdfChangedElsewhere] for the user to be asked.
     */
    private fun noteToMake(pdf: java.io.File, version: PdfVersion?): java.io.File? {
        val changed = changedElsewhere(pdf)
        if (changed && version == PdfVersion.THEIRS) return null
        val note = noteCarriedBy(pdf) ?: return null
        if (changed && version == null) {
            note.delete()
            throw PdfChangedElsewhere(null)
        }
        return note
    }

    /** Whether another app has written to the PDF in [pdf], which lists a note of ours, since xnotes last did. */
    private fun changedElsewhere(pdf: java.io.File): Boolean = runCatching {
        java.io.RandomAccessFile(pdf, "r").use { raf ->
            when (XnotesPdf.inspect(raf.channel)) {
                is XnotesPdf.Inspection.Ours, is XnotesPdf.Inspection.Torn -> false
                // Bytes after ours, or an end that is not ours on a file that still lists our note.
                else -> true
            }
        }
    }.getOrDefault(false)

    /**
     * The note the PDF in [pdf] carries, as a bundle in a temp file the caller deletes; null when it
     * carries none that reads as one. A PDF that is ours, or ours underneath, gives it straight from
     * its bytes; one another app wrote out whole gives it through PdfBox.
     */
    private fun noteCarriedBy(pdf: java.io.File): java.io.File? {
        val note = java.io.File.createTempFile("carried", ".xnote", saveTmpDir)
        val found = runCatching {
            val direct = java.io.RandomAccessFile(pdf, "r").use { raf ->
                val ch = raf.channel
                val inside = when (val seen = XnotesPdf.inspect(ch)) {
                    is XnotesPdf.Inspection.Ours -> XnotesPdf.embedded(ch, seen)
                    is XnotesPdf.Inspection.Appended -> XnotesPdf.embedded(FileWindow(ch, 0L, seen.ownLength), seen.own)
                    is XnotesPdf.Inspection.Torn -> XnotesPdf.embedded(FileWindow(ch, 0L, seen.ownLength), seen.own)
                    else -> null
                } ?: return@use false
                java.io.FileOutputStream(note).use { out ->
                    var at = 0L
                    while (at < inside.size()) at += inside.transferTo(at, inside.size() - at, out.channel).also { if (it <= 0L) throw java.io.IOException("short read") }
                }
                true
            }
            (direct || com.xnotes.platform.PdfNote.extract(pdf, note, exportMemory())) &&
                java.io.FileInputStream(note).use { codec.peek(it.channel) } != null
        }.getOrDefault(false)
        if (!found) note.delete()
        return note.takeIf { found }
    }

    /**
     * Keeps the PDF in [pdfFile] as a PDF: a copy named after [rawName] under [parentDocId].
     * Returns its URI, or null, with [lastImportError] saying why when the PDF would not open.
     */
    fun createPdfCopy(treeUri: String, parentDocId: String, rawName: String, pdfFile: java.io.File): String? {
        val source = com.xnotes.platform.PdfSource.open(pdfFile)
        lastImportError = source.openError
        val opens = source.pageCount > 0
        source.close()
        if (!opens) return null
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, DocumentKind.PDF)
        return createNoteFile(treeUri, parentDocId, name, PDF_MIME) { out ->
            java.io.FileInputStream(pdfFile).use { copyStream(it, out) { importCancelled.get() } }
        }
    }

    /**
     * Creates a `.xnote` under [parentDocId] whose text is [markdown], read the way Paste as
     * Markdown reads it, on the new-note defaults with as many pages as the text fills; returns
     * its URI, or null. IO.
     */
    fun createMarkdownNoteFile(treeUri: String, parentDocId: String, rawName: String, markdown: String): String? {
        val doc = blankDocument().also { stampNewNoteDefaults(it) }
        doc.flow.paragraphs.addAll(
            com.xnotes.core.text.MarkdownParser.parse(markdown, newTableDefaults.style, toolbarInk()),
        )
        val layout = themedFlowLayout(doc)
        fun frame() = layout.layout(doc.flow, doc.pages.map { PageBox(it.sourceWidth, it.sourceHeight, it.textMargins) }, doc.dpi, firstPage = flowStart(doc))
        frame().pages.firstOrNull()?.contentRect?.w?.let { width ->
            for (b in CellIndex(doc.flow.paragraphs).tables) b.table.widths = layout.fitColumns(doc.flow, b.table, width)
        }
        var extra = frame().extraPagesNeeded
        var passes = 0
        while (extra > 0 && passes++ < MARKDOWN_PAGE_PASSES) {
            repeat(extra) {
                val (w, h) = doc.blankPageSize(preferences.defaultPageChoice)
                doc.pages.add(Page(w, h))
            }
            extra = frame().extraPagesNeeded
        }
        val name = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        return createNoteFile(treeUri, parentDocId, name) { codec.write(doc, it) { importCancelled.get() } }
    }

    /** A page [pageW] wide as tall as the image at [imgFile] needs (within 1:4 either way), the image
     *  filling it edge to edge; null when the file is not an image. IO. */
    private fun imagePage(imgFile: java.io.File, pageW: Double): Page? {
        val size = imageCodec.probeFile(imgFile.path) ?: return null
        if (size.width <= 0 || size.height <= 0) return null
        val pageH = (pageW * size.height.toDouble() / size.width).coerceIn(pageW * 0.25, pageW * 4.0)
        val page = Page(pageW, pageH)
        page.items.add(ImageItem(ImageData(imgFile, size.width, size.height), Rect(0.0, 0.0, pageW, pageH)).also { it.paper = true })
        return page
    }

    /** A new single-page note holding the image at [imgFile] edge to edge. IO. */
    private fun imageDocument(imgFile: java.io.File): Document? {
        val page = imagePage(imgFile, settings.prefs.newPagePixels().first) ?: return null
        val doc = Document(dpi = state.document.dpi)
        doc.pages.add(page)
        stampNewNoteDefaults(doc)
        return doc
    }

    /** Imports [file] (txt/csv/rtf/html/md/docx/xlsx/epub) as a new `.xnote` whose flow text holds the
     *  content, laid out across as many pages as it needs. Markdown is parsed into rich text (headings,
     *  bold/italic, lists, code); the other formats are extracted as plain paragraphs. Returns its URI. IO. */
    fun createTextNoteFile(treeUri: String, parentDocId: String, rawName: String, file: java.io.File, sourceName: String, mime: String): String? {
        val doc = textDocument(file, sourceName.ifEmpty { rawName }, mime)
        val docName = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        return createNoteFile(treeUri, parentDocId, docName) { codec.write(doc, it) { importCancelled.get() } }
    }

    /** A new note whose flow text holds [file]'s content (named [name] for its type), paginated. IO. */
    private fun textDocument(file: java.io.File, name: String, mime: String): Document {
        val ext = name.substringAfterLast('.', "").lowercase()
        val isMarkdown = ext == "md" || ext == "markdown" || mime == "text/markdown" || mime == "text/x-markdown"
        val doc = blankDocument()
        stampNewNoteDefaults(doc)
        val paragraphs: List<com.xnotes.core.text.Paragraph> = if (isMarkdown) {
            val text = runCatching { file.readText() }.getOrDefault("")
            com.xnotes.core.text.MarkdownParser.parse(text, newTableDefaults.style)
        } else {
            com.xnotes.platform.DocImport.extract(file, name, mime)
                .map { com.xnotes.core.text.Paragraph().apply { runs.add(com.xnotes.core.text.Run(it)) } }
        }
        if (paragraphs.isNotEmpty()) {
            doc.flow.paragraphs.clear()
            doc.flow.paragraphs.addAll(paragraphs)
            paginateFlow(doc)
        }
        return doc
    }

    /** Append pages (sized like the last) until [doc]'s flow text stops overflowing past the real pages. */
    private fun paginateFlow(doc: Document) {
        if (doc.flow.isEmpty) return
        var guard = 0
        while (guard++ < 4000) {
            val frame = flowLayout.layout(doc.flow, doc.pages.map { com.xnotes.core.text.PageBox(it.width, it.height, it.textMargins) }, doc.dpi)
            val need = frame.extraPagesNeeded
            if (need <= 0) break
            val last = doc.pages.last()
            repeat(need) { doc.pages.add(Page(last.width, last.height)) }
        }
    }

    // --- putting one note or file into another ---

    /**
     * The picked [staged] file built into a note whose files (source PDF, images) live in this
     * editor's own dirs, so they outlive the staged copy; null when it will not read. IO.
     */
    private fun buildImportedDocument(kind: ImportKind, staged: java.io.File, sourceName: String, mime: String): Document? {
        fun keep(dir: java.io.File, suffix: String) =
            java.io.File.createTempFile("imp", suffix, dir).also { staged.copyTo(it, overwrite = true) }
        return when (kind) {
            ImportKind.PDF -> {
                val file = keep(pdfDir, ".pdf")
                val source = com.xnotes.platform.PdfSource.open(file)
                lastImportError = source.openError
                if (source.pageCount == 0) {
                    source.close()
                    file.delete()
                    return null
                }
                try { com.xnotes.platform.PdfImporter.import(source, state.document.dpi) } finally { source.close() }
            }
            ImportKind.IMAGE -> imageDocument(keep(imageDir, "." + sourceName.substringAfterLast('.', "img")))
            ImportKind.TEXT, ImportKind.BOOK -> textDocument(staged, sourceName, mime)
            ImportKind.OPEN -> runCatching { java.io.FileInputStream(staged).use { codec.read(it, pdfDir, imageDir) } }.getOrNull()
        }
    }

    /** Where [appendDocument] finds the source's PDF pages: [file] becomes the note's PDF (the source's,
     *  or both merged, the source's pages [offset] on). */
    private class PdfPlan(val file: java.io.File?, val offset: Int)

    /** Join [src]'s PDF onto [target]'s when both have one; when that fails, bake [src]'s PDF pages into images. IO. */
    private fun planPdf(target: java.io.File?, src: Document): PdfPlan {
        val srcPdf = src.pdfFile
        if (srcPdf == null || src.pages.none { it.pdfPage != null }) return PdfPlan(null, 0)
        if (target == null) return PdfPlan(srcPdf, 0)
        val baseSizes = pdfPageSizes(target)
        val extraSizes = pdfPageSizes(srcPdf)
        val out = java.io.File.createTempFile("merged", ".pdf", pdfDir)
        if (baseSizes == null || extraSizes == null ||
            !com.xnotes.platform.PdfJoin.append(appContext, target, srcPdf, out, baseSizes, extraSizes) { false }
        ) {
            out.delete()
            flattenForeignPdfPages(src.pages, srcPdf)
            return PdfPlan(null, 0)
        }
        return PdfPlan(out, baseSizes.size / 2)
    }

    /** Every page's size in points (width, height pairs) of the PDF at [file]; null when it will not open. IO. */
    private fun pdfPageSizes(file: java.io.File): FloatArray? {
        val source = com.xnotes.platform.PdfSource.open(file)
        return try { source.allPageSizePoints() } finally { source.close() }
    }

    /** Add the image read from [uri] (named [name]) as a page of its own before page [at], undoably. */
    suspend fun insertImagePage(uri: android.net.Uri, name: String, at: Int): Boolean {
        val doc = state.document
        val width = doc.pages.getOrNull((at - 1).coerceAtLeast(0))?.width ?: settings.prefs.newPagePixels().first
        val page = withContext(Dispatchers.IO) {
            runCatching {
                val file = java.io.File.createTempFile("page", "." + name.substringAfterLast('.', "img"), imageDir)
                appContext.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: return@runCatching null
                imagePage(file, width)
            }.getOrNull()
        } ?: return false
        if (state.document !== doc) return false
        val i = at.coerceIn(0, doc.pages.size)
        doc.pages.add(i, page)
        history.push(AddPage(doc, page, i))
        afterPageEdit()
        goToPage(i)
        return true
    }

    /** Copy the picked file at [uri] in and build it as a note; null when it will not read. IO. */
    private fun readImport(uri: String, name: String, mime: String): Document? {
        lastImportError = null
        val staged = runCatching {
            appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.let { stageImport(it) }
        }.getOrNull() ?: return null
        return try {
            buildImportedDocument(ImportKind.classify(name, mime), staged, name, mime)
        } finally {
            staged.delete()
        }
    }

    /** Put the file at [uri] into the open note before page [at], as one undoable step. */
    suspend fun importIntoOpenNote(uri: String, name: String, mime: String, at: Int): Boolean {
        // A PDF joins the note's own source PDF, which reports its own errors.
        if (ImportKind.classify(name, mime) == ImportKind.PDF) {
            insertPdfAfter(at - 1, uri)
            return true
        }
        importCancelled.set(false)
        importing = true
        val doc = state.document
        val prepared = try {
            withContext(Dispatchers.IO) { readImport(uri, name, mime)?.let { it to planPdf(doc.pdfFile, it) } }
        } finally {
            importing = false
        }
        val (src, plan) = prepared ?: return false
        if (state.document !== doc) return false
        val pdfBefore = doc.pdfFile
        history.push(appendDocument(doc, src, at, plan) { rebuildPdfSource() })
        if (doc.pdfFile != pdfBefore) rebuildPdfSource()
        afterPageEdit()
        goToPage(at.coerceIn(0, doc.pages.lastIndex))
        return true
    }

    /** Append the file at [uri] to the end of the note at [noteUri], open or not. */
    suspend fun importIntoNoteFile(noteUri: String, uri: String, name: String, mime: String): Boolean {
        val open = state.document.path
        if (open != null && isSameDocument(open, noteUri)) return importIntoOpenNote(uri, name, mime, state.document.pages.size)
        importCancelled.set(false)
        importing = true
        return try {
            withContext(Dispatchers.IO) {
                val target = readNote(noteUri) ?: return@withContext false
                val src = readImport(uri, name, mime) ?: return@withContext false
                appendDocument(target, src, target.pages.size, planPdf(target.pdfFile, src)) {}
                writeDocument(noteUri, target)
            }
        } finally {
            importing = false
        }
    }

    private val porter by lazy {
        com.xnotes.platform.NotePorter(appContext, imageCodec, textMeasurer, tempDir("port"), java.io.File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "port-backups"))
    }

    /** The notes under the browse root that still hold shapes from earlier n-notes versions; null without a root. */
    suspend fun scanForkShapes(): List<com.xnotes.platform.NotePorter.Found>? {
        val root = browseRoot ?: return null
        return withContext(Dispatchers.IO) { porter.scan(root) }
    }

    /** Rewrite [found] in today's shape kinds, leaving alone what [isOpen] says is open somewhere. */
    suspend fun portForkShapes(
        found: List<com.xnotes.platform.NotePorter.Found>,
        isOpen: (String) -> Boolean,
        onProgress: (Int, Int) -> Unit,
    ): com.xnotes.platform.NotePorter.Result = withContext(Dispatchers.IO) { porter.port(found, isOpen, onProgress) }

    /** True when this editor shows the note or canvas at [uri]. */
    fun hasOpen(uri: String): Boolean {
        val shown = if (canvasOpen) infiniteOrNull?.document?.path else state.document.path.takeIf { noteOpen }
        return shown != null && isSameDocument(shown, uri)
    }

    private fun readNote(uri: String): Document? = runCatching {
        appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { codec.read(it, pdfDir, imageDir) }
    }.getOrNull()

    /** Encode [doc] in full first, then replace the file at [uri], so a failed encode never truncates it. IO. */
    private fun writeDocument(uri: String, doc: Document): Boolean = runCatching {
        val tmp = java.io.File.createTempFile("merge", ".xnote", saveTmpDir)
        try {
            java.io.FileOutputStream(tmp).use { codec.write(doc, it) }
            appContext.contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")?.use { out ->
                java.io.FileInputStream(tmp).use { it.copyTo(out) }
            } ?: return@runCatching false
            true
        } finally {
            tmp.delete()
        }
    }.getOrDefault(false)

    /**
     * Put [src]'s pages into [target] before page [at], as one undoable command (already applied).
     * A source PDF is merged into the target's so its pages stay vector; the source's flowing text
     * follows the target's and is pushed down to start on the first page put in. IO for PDF merges.
     */
    private fun appendDocument(target: Document, src: Document, at: Int, plan: PdfPlan, onPdfSwap: () -> Unit): Command {
        val cmds = ArrayList<Command>()
        val insertAt = at.coerceIn(0, target.pages.size)
        if (plan.file != null && plan.file != target.pdfFile) {
            cmds.add(com.xnotes.core.history.SetPdfFile(target, target.pdfFile, plan.file, onPdfSwap))
            target.pdfFile = plan.file
        }
        src.pages.forEachIndexed { k, p ->
            val page = p.deepCopy(textMeasurer)
            page.style = page.style.over(src.style)
            page.pdfPage = page.pdfPage?.let { it + plan.offset }
            target.pages.add(insertAt + k, page)
            cmds.add(AddPage(target, page, insertAt + k))
        }
        for (b in target.bookmarks) if (b.page >= insertAt) b.page += src.pages.size
        src.bookmarks.forEach { target.bookmarks.add(Bookmark(it.page + insertAt, it.label)) }
        target.templates = src.templates + target.templates
        if (!src.flow.isEmpty) cmds.addAll(appendFlow(target, src, insertAt))
        return CompositeCommand(cmds)
    }

    /** Follow [target]'s flowing text with [src]'s, padded with blank lines so it starts on page
     *  [firstPage], then add pages for whatever overflows. Returns the applied commands. */
    private fun appendFlow(target: Document, src: Document, firstPage: Int): List<Command> {
        val flow = target.flow
        val paras = flow.paragraphs
        val removed = if (flow.isEmpty) paras.toList() else emptyList()
        val index = paras.size - removed.size
        val incoming = src.flow.paragraphs.map { it.deepCopy() }
        // Try the text in place and add blank lines ahead of it until its first line reaches its page:
        // most of a page at a time while it is pages short, then a line at a time.
        repeat(removed.size) { paras.removeAt(index) }
        paras.addAll(index, incoming)
        flow.touch()
        val pad = ArrayList<com.xnotes.core.text.Paragraph>()
        var guard = 0
        while (guard++ < 400) {
            val frame = flowLayout.layout(flow, target.pages.map { com.xnotes.core.text.PageBox(it.width, it.height, it.textMargins) }, target.dpi)
            val (page, caret) = frame.caretRect(FlowPos(index + pad.size, 0)) ?: break
            if (page >= firstPage) break
            val pageH = target.pages.getOrNull(page)?.height ?: break
            val lines = if (page < firstPage - 1) ((pageH / caret.h.coerceAtLeast(1.0)) * 0.9).toInt().coerceAtLeast(1) else 1
            val blanks = List(lines) { com.xnotes.core.text.Paragraph() }
            paras.addAll(index, blanks)
            pad.addAll(blanks)
            flow.touch()
        }
        // Put the flow back and apply it all as one splice, so one undo takes the padding with the text.
        repeat(pad.size + incoming.size) { paras.removeAt(index) }
        paras.addAll(index, removed)
        val splice = com.xnotes.core.history.FlowSplice(flow, index, removed, pad + incoming).also { it.redo() }
        val cmds = arrayListOf<Command>(splice)
        val before = target.pages.size
        paginateFlow(target)
        for (i in before until target.pages.size) cmds.add(AddPage(target, target.pages[i], i))
        return cmds
    }

    private fun PageStyle.over(base: PageStyle) = PageStyle(
        pageColor = pageColor ?: base.pageColor,
        template = template ?: base.template,
        patternColor = patternColor ?: base.patternColor,
        spacing = spacing ?: base.spacing,
        accentColor = accentColor ?: base.accentColor,
        params = params ?: base.params,
        colors = colors ?: base.colors,
        textColor = textColor,
    )

    /** The text of the markdown file at [uri], or null when it cannot be read or is too big to be one. IO. */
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

    /** Why the last PDF given to [createPdfNoteFile] or [insertPdfAfter] did not open, null when it did. */
    var lastImportError: com.xnotes.platform.PdfOpenError? = null
        private set

    /** Streams [input] to a private temp file for a pending import; returns it, or null. The caller
     *  owns the file (it's handed to [requestImport]). Copies in small buffers so a large pick never
     *  loads into RAM. IO — call off the main thread. */
    private fun stageImport(input: InputStream): java.io.File? {
        val f = runCatching { java.io.File.createTempFile("import", ".tmp", pdfDir) }.getOrNull() ?: return null
        return runCatching {
            java.io.FileOutputStream(f).use { copyStream(input, it) { importCancelled.get() } } // closes input
            f
        }.getOrElse { f.delete(); null } // failed or cancelled mid-copy: drop the partial temp
    }

    /** Copies [input] to [out] in small buffers, polling [isCancelled] so a long copy can abort
     *  (throwing [DocumentCodec.WriteCancelled], which [createNoteFile] turns into a discarded file). */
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

    /** A picked PDF (referenced by content [uri]) now awaits a name before being saved into the
     *  folder. The file is deliberately **not** copied yet — that happens at [commitImport], under the
     *  import loader — so the name dialog can appear instantly instead of after a big copy. */
    fun requestImport(
        kind: ImportKind, defaultName: String, uri: String, sourceName: String = "", mime: String = "",
        parentDocId: String? = null, title: String? = null,
        markdown: Boolean = false,
    ) {
        pendingImport = PendingImport(kind, defaultName, uri, sourceName, mime, parentDocId, title, markdown)
    }

    /** Discards a pending import (the user cancelled the name prompt). Nothing was copied yet. */
    fun cancelImport() { pendingImport = null }

    /** Saves a pending import into [parentDocId] under [treeUri] as [rawName]; returns its URI, or null.
     *  Copies the picked file to a local temp first (the slow part, shown under the import loader), then
     *  builds the note and drops the temp. Clears the request on success or cancel; keeps it on a genuine
     *  failure so the user can retry the name. IO — call off-thread. */
    suspend fun commitImport(treeUri: String, parentDocId: String, rawName: String, asPdf: Boolean = false): String? {
        val pending = pendingImport ?: return null
        importCancelled.set(false)
        val uri = if (pending.markdown) {
            lastImportError = null
            readMarkdown(pending.uri)?.let { createMarkdownNoteFile(treeUri, parentDocId, rawName, it) }
        } else if (asPdf && isUnderTree(pending.uri, treeUri)) {
            lastImportError = null
            pending.uri // already a PDF in the folder: there is nothing to copy
        } else {
            lastImportError = null
            val staged = runCatching {
                appContext.contentResolver.openInputStream(android.net.Uri.parse(pending.uri))?.let { stageImport(it) }
            }.getOrNull()
            if (staged == null) null else try {
                createImportedNoteFile(treeUri, parentDocId, rawName, staged, pending, VersionPick(several = false), asPdf)
            } finally {
                staged.delete()
            }
        }
        if (uri != null || importCancelled.get()) {
            pendingImport = null
        }
        return uri
    }

    private suspend fun createImportedNoteFile(
        treeUri: String, parentDocId: String, rawName: String, staged: java.io.File, item: PendingImport,
        pick: VersionPick, asPdf: Boolean,
    ): String? =
        when (item.kind) {
            ImportKind.PDF ->
                if (asPdf) createPdfCopy(treeUri, parentDocId, rawName, staged)
                else pick.make { createPdfNoteFile(treeUri, parentDocId, rawName, staged, it) }
            ImportKind.IMAGE -> createImageNoteFile(treeUri, parentDocId, rawName, staged)
            ImportKind.TEXT -> createTextNoteFile(treeUri, parentDocId, rawName, staged, item.sourceName, item.mime)
            ImportKind.OPEN -> createNoteFileFromFile(treeUri, parentDocId, rawName, staged, item.sourceName)
            ImportKind.BOOK -> createFileCopy(treeUri, parentDocId, rawName, staged, item.sourceName.substringAfterLast('.', "").lowercase())
        }

    /** Copies [file] under [parentDocId] as it is, named [rawName] with the [ext] it came with; returns its URI, or null. IO. */
    private fun createFileCopy(treeUri: String, parentDocId: String, rawName: String, file: java.io.File, ext: String): String? {
        val taken = browseChildren(treeUri, parentDocId).map { it.name.lowercase() }.toSet()
        val base = rawName.trim().removeSuffix(".$ext").ifEmpty { file.nameWithoutExtension }
        var name = "$base.$ext"
        var n = 1
        while (name.lowercase() in taken) name = "${base}_${n++}.$ext"
        return createNoteFile(treeUri, parentDocId, name) { out ->
            java.io.FileInputStream(file).use { copyStream(it, out) { importCancelled.get() } }
        }
    }

    /** Commits the pending import off the main thread while driving the "Importing…" dialog via
     *  [importing]. Returns the new note's URI, or null on failure/cancel. On cancel [pendingImport]
     *  is cleared (dialog dismisses); on a genuine failure it's kept so the caller can show an error
     *  and let the user retry. */
    suspend fun commitImportAsync(treeUri: String, parentDocId: String, rawName: String, asPdf: Boolean = false): String? {
        importing = true
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                commitImport(treeUri, parentDocId, rawName, asPdf)
            }
        } finally {
            importing = false
        }
    }

    /** Queues a multi-file PDF pick; the explorer commits it into whichever folder it is showing. */
    fun requestImports(items: List<PendingImport>) {
        pendingImports = items
    }

    /** Imports every queued PDF into [parentDocId] one at a time; returns how many landed. Each file
     *  is staged to its own temp, written into its `.xnote`, then dropped before the next is opened,
     *  so a batch costs the same memory as a single import however long the list is. Names come from
     *  the source files. Cancel stops after the file in flight, discarding only that one; whatever
     *  already landed stays. [importProgress] drives the dialog's count. IO — runs off-thread. */
    suspend fun commitImportsAsync(treeUri: String, parentDocId: String, asPdf: Boolean = false): Int {
        val items = pendingImports
        if (items.isEmpty() || importing) return 0 // a second tap while the first lot is landing
        importCancelled.set(false)
        importing = true
        importProgress = ImportProgress(0, items.size)
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var done = 0
                val pick = VersionPick(several = items.size > 1)
                for (item in items) {
                    if (importCancelled.get()) break
                    if (asPdf && item.kind == ImportKind.PDF && isUnderTree(item.uri, treeUri)) {
                        done++ // already a PDF in the folder: there is nothing to copy
                    } else {
                        val staged = runCatching {
                            appContext.contentResolver.openInputStream(android.net.Uri.parse(item.uri))?.let { stageImport(it) }
                        }.getOrNull()
                        if (staged != null) {
                            try {
                                if (createImportedNoteFile(treeUri, parentDocId, item.defaultName, staged, item, pick, asPdf) != null) done++
                            } finally {
                                staged.delete()
                            }
                        }
                    }
                    importProgress = ImportProgress(done, items.size)
                }
                done
            }
        } finally {
            pendingImports = emptyList()
            importProgress = null
            importing = false
        }
    }

    /** Aborts an in-flight import (the dialog's Cancel) so its stream-copy stops at the next buffer. */
    fun cancelImportInProgress() { importCancelled.set(true) }

    /**
     * Convert the stored file at [uri] in place: a note into an xnotes PDF, or a PDF into a note.
     * The new file takes the old one's place in its folder under the other extension, and all that
     * is remembered about the old one goes with it. Runs behind the progress dialog, which can
     * cancel it until the new file is written; [onDone] gets the new file's uri, or null.
     */
    fun convertDocument(uri: String, onDone: (String?) -> Unit = {}) {
        val root = browseRoot ?: return onDone(null)
        autosaveScope.launch {
            importCancelled.set(false)
            val name = withContext(Dispatchers.IO) { queryDisplayName(android.net.Uri.parse(uri)) }.orEmpty()
            val toPdf = when (DocumentKind.ofName(name)) {
                DocumentKind.NOTE -> true
                DocumentKind.PDF -> false
                else -> return@launch onDone(null)
            }
            noteWriteJob?.join() // a save of this very file may still be going out
            busyWith = if (toPdf) R.string.converting_to_pdf else R.string.converting_to_note
            importing = true
            val made = try {
                // The question is asked between two runs of the work, since the first holds the file's lock.
                withContext(Dispatchers.IO) { runCatching { VersionPick(several = false).make { convertFile(root, uri, name, toPdf, it) } }.getOrNull() }
            } finally {
                importing = false
                busyWith = null
            }
            if (made == null && !importCancelled.get()) message = appContext.getString(R.string.err_convert)
            onDone(made)
        }
    }

    /** [convertDocument]'s work; [version] is as for [noteToMake], which throws for the user to be asked. IO. */
    private fun convertFile(root: String, uri: String, name: String, toPdf: Boolean, version: PdfVersion?): String? {
        val parentId = parentDocIdOf(uri) ?: return null
        val kind = if (toPdf) DocumentKind.PDF else DocumentKind.NOTE
        val newName = uniqueDocumentName(root, parentId, DocumentKind.stripSuffix(name), kind)
        val made = java.io.File.createTempFile("convert", kind.suffix, saveTmpDir)
        var newUri: String? = null
        try {
            // The new file's bytes first, in private storage: nothing in the folder changes until they are whole.
            val whole = if (toPdf) {
                val note = java.io.File.createTempFile("note", ".xnote", saveTmpDir)
                try {
                    java.io.FileOutputStream(note).use { copyFileTo(uri, it) }
                    exportNoteFile(note, newName, made, isCancelled = { importCancelled.get() })
                } finally {
                    note.delete()
                }
            } else {
                com.xnotes.platform.PdfExports.hold(uri) // no export of it while its note is read out
                com.xnotes.platform.PdfExports.locked(uri) { noteOfPdf(uri, made, version) }
            }
            if (!whole || importCancelled.get()) return null
            val oldModified = stampOf(uri)?.modified ?: -1L
            newUri = createNoteFile(root, parentId, newName, if (toPdf) PDF_MIME else "application/octet-stream") { out ->
                java.io.FileInputStream(made).use { it.copyTo(out, copyBuffer) }
            } ?: return null
            // All that is remembered about the file goes to the new one, and then the old one goes.
            runCatching { moveItemColor(root, parentId, name, newName) }
            carryTileAcross(uri, name, oldModified, newUri, newName)
            if (state.document.path == uri) {
                state.document.path = newUri
                state.document.displayName = newName
                if (autosaveUri == uri) autosaveUri = newUri
            }
            onDocumentMoved(uri, newUri, newName)
            com.xnotes.platform.PdfExports.fresh(newUri) // a new PDF's pages are level with its note; a note has none to draw
            runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.net.Uri.parse(uri)) }
            return newUri
        } finally {
            made.delete()
            if (!toPdf) {
                com.xnotes.platform.PdfExports.release(uri)
                newUri?.let { com.xnotes.platform.PdfExports.release(it) }
            }
        }
    }

    /**
     * Write the note the PDF at [uri] stands for into [to]: the one it carries, or for a plain PDF
     * a new one of its pages, as Make a note makes. False when the PDF cannot be read. [version]
     * is as for [noteToMake], which throws for the user to be asked.
     */
    private fun noteOfPdf(uri: String, to: java.io.File, version: PdfVersion?): Boolean {
        val staged = appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.let { stageImport(it) } ?: return false
        var pages = staged
        try {
            val peek = com.xnotes.platform.PdfSource.open(staged)
            val carries = try {
                peek.attachmentNames().any { com.xnotes.platform.PdfNote.isNote(it) }
            } finally {
                peek.close()
            }
            if (carries) {
                noteToMake(staged, version)?.let { note ->
                    try {
                        note.copyTo(to, overwrite = true)
                    } finally {
                        note.delete()
                    }
                    return true
                }
                // The pages are taken instead, without the note riding along inside them.
                pages = java.io.File.createTempFile("plain", ".pdf", pdfDir)
                com.xnotes.platform.PdfNote.strip(staged, pages, exportMemory())
            }
            val source = com.xnotes.platform.PdfSource.open(pages)
            try {
                lastImportError = source.openError
                if (source.pageCount == 0) return false
                val doc = stampNewNoteDefaults(com.xnotes.platform.PdfImporter.import(source, state.document.dpi))
                doc.created = createdStore.get(documentKey(uri)) ?: System.currentTimeMillis()
                java.io.FileOutputStream(to).use { codec.write(doc, it) { importCancelled.get() } }
                return true
            } finally {
                source.close()
            }
        } finally {
            staged.delete()
            if (pages !== staged) pages.delete()
        }
    }

    /** Renames a document (file or folder) to [newName]; follows the open note. IO, call off-thread. */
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

    /** Carry everything keyed by a document's identity across a rename or move; [newName] is set for a rename. */
    private fun onDocumentMoved(oldUri: String, newUri: String, newName: String? = null) {
        val from = documentKey(oldUri)
        val to = documentKey(newUri)
        if (oldUri != newUri) repin(oldUri, newUri)
        if (oldUri != newUri) {
            createdStore.rekeyTree(from, to)
            viewStates.rekeyTree(from, to)
            docMeta.rekeyTree(from, to)
            knownStamps.remove(oldUri)?.let { knownStamps[newUri] = it }
            knownEntries.remove(oldUri)?.let { knownEntries[newUri] = it }
            knownEnds.remove(oldUri)?.let { knownEnds[newUri] = it }
            pdfTails.remove(oldUri)?.let { pdfTails[newUri] = it }
            com.xnotes.platform.PdfExports.moved(oldUri, newUri, newName ?: queryDisplayName(android.net.Uri.parse(newUri)).orEmpty())
            invalidateThumb(oldUri)
        }
        val tree = browseRoot?.let { android.net.Uri.parse(it) } ?: return
        fun follow(uri: String): String? {
            val key = com.xnotes.core.util.DocKeys.moved(documentKey(uri), from, to) ?: return null
            return android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, key.substringAfter('|')).toString()
        }
        autosaveScope.launch {
            setRecents(recentDocs.map { r -> follow(r.uri)?.let { r.copy(uri = it) } ?: r })
            setTabs(
                openTabs.map { t ->
                    val moved = follow(t.uri)?.let { t.copy(uri = it, name = if (newName != null && documentKey(t.uri) == from) newName else t.name) } ?: t
                    moved.copy(pair = t.pair?.let { follow(it) ?: it })
                },
            )
            shownUri = shownUri?.let { follow(it) ?: it }
            val movedViews = folderViews.mapKeys { (k, _) -> com.xnotes.core.util.DocKeys.moved(k, from, to) ?: k }
            if (movedViews != folderViews) {
                folderViews = movedViews
                settings = settings.copy(folderViews = movedViews)
                saveSettingsSoon()
            }
            settings.lastFolder?.let { last -> follow(last)?.let { setLastFolder(it) } }
            val movedHidden = preferences.hiddenItems.map { com.xnotes.core.util.DocKeys.moved(it, from, to) ?: it }.toSet()
            if (movedHidden != preferences.hiddenItems) applyHomePreferences(preferences.copy(hiddenItems = movedHidden))
            savePins(pinnedFolders.map { pin ->
                val key = com.xnotes.core.util.DocKeys.moved(documentKey(pin.uri), from, to) ?: return@map pin
                val uri = if (key == documentKey(pin.uri)) pin.uri
                else android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, key.substringAfter('|')).toString()
                com.xnotes.settings.PinnedFolder(uri, if (key == to && newName != null) newName else pin.name)
            })
        }
    }

    /** The created time for a file just read: its own when it records one, else the earliest clue; cached either way. IO. */
    private fun settleCreated(uri: String, own: Long?): Long? {
        val key = documentKey(uri)
        val created = own ?: com.xnotes.core.util.DocKeys.inferCreated(createdStore.get(key), stampOf(uri)?.modified)
        created?.let { createdStore.put(key, it) }
        return created
    }

    /**
     * Renames the currently open note. With a backing file it renames the file (and
     * follows it, like [renameDocument]); with none it just sets the in-memory title
     * the next save will use. Main thread — touches Compose state; the file rename is
     * a quick provider call. Returns false on a blank name or a failed file rename.
     */
    fun renameCurrentDocument(rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty()) return false
        // The file keeps the kind it has: renaming an open PDF must not turn its name into a note's.
        val kind = DocumentKind.ofName(state.document.displayName.orEmpty())?.takeIf { it != DocumentKind.CANVAS } ?: DocumentKind.NOTE
        val fileName = DocumentKind.withSuffix(DocumentKind.stripSuffix(name), kind)
        val uri = currentUri
        return if (uri != null) {
            renameDocument(uri, fileName)
        } else {
            state.document.displayName = fileName
            title = state.document.title
            true
        }
    }

    /** Deletes a document (file or folder), then erases every trace of it. IO, call off-thread. */
    fun deleteDocument(docUri: String): Boolean = runCatching {
        val ok = android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.net.Uri.parse(docUri))
        if (ok) purgeDeleted(docUri)
        ok
    }.getOrDefault(false)

    /**
     * Erase every trace of a just-deleted document — or, when it's a folder, everything beneath
     * it: discard the open note if it was the deleted file, drop matching recents, and discard
     * their cached thumbnails and remembered views. Matching is by document identity (authority +
     * id), not the raw URI string, so a file reached through more than one URI form is fully
     * purged. Discarding the open note is what stops it from coming back — via [persist] re-adding
     * it to recents, autosave rewriting its file, or the unsaved-changes guard offering to save it.
     */
    private fun purgeDeleted(docUri: String) {
        com.xnotes.platform.PdfExports.gone(docUri)
        val target = android.net.Uri.parse(docUri)
        val delId = runCatching { android.provider.DocumentsContract.getDocumentId(target) }.getOrNull() ?: return
        val auth = target.authority

        // Forget the deleted note's remembered zoom/scroll — and every note's under a deleted folder.
        // View-state and creation-time keys are document identities ("$auth|$id", see documentKey), so
        // match them by prefix. This runs whether or not the note is on screen, so a same-named file later
        // created in this folder (the local provider reuses the path-derived id) starts at fit-width
        // instead of inheriting the dead note's view.
        val keyPrefix = "$auth|$delId"
        viewStates.removeMatching { it == keyPrefix || it.startsWith("$keyPrefix/") }

        detachIfOpen(docUri)

        // Forget the deleted item's tracked creation time (and the whole subtree's, for a folder),
        // matched the same way as the view state, and drop its cached tile.
        createdStore.removeMatching { it == keyPrefix || it.startsWith("$keyPrefix/") }
        docMeta.removeMatching { com.xnotes.core.util.DocKeys.within(it, keyPrefix) }
        invalidateThumb(docUri)
        dropPinsWithin(docUri)
        dropRecentsWithin(docUri)
        autosaveScope.launch {
            val kept = preferences.hiddenItems.filterNot { com.xnotes.core.util.DocKeys.within(it, keyPrefix) }.toSet()
            if (kept != preferences.hiddenItems) applyHomePreferences(preferences.copy(hiddenItems = kept))
        }
    }

    /** Drop every pin at or under [docUri], a deleted or trashed folder. */
    private fun dropPinsWithin(docUri: String) {
        val key = documentKey(docUri)
        autosaveScope.launch { savePins(pinnedFolders.filterNot { com.xnotes.core.util.DocKeys.within(documentKey(it.uri), key) }) }
    }

    /**
     * The note on screen was just deleted or trashed. Detach it at once (cancel autosave, drop its path, mark it
     * clean) so nothing can rewrite the file or prompt to "save" it back, then drop the document itself for a
     * fresh blank note on the main thread. The identity guard skips that reset if another note opened meanwhile.
     */
    private fun detachIfOpen(docUri: String) {
        val target = android.net.Uri.parse(docUri)
        val delId = runCatching { android.provider.DocumentsContract.getDocumentId(target) }.getOrNull() ?: return
        val auth = target.authority
        fun matches(uri: String): Boolean {
            val u = android.net.Uri.parse(uri)
            val rid = runCatching { android.provider.DocumentsContract.getDocumentId(u) }.getOrNull() ?: return false
            return u.authority == auth && (rid == delId || rid.startsWith("$delId/"))
        }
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

    /**
     * Copies [sourceUri] into the folder [targetParentDocId] within [treeUri]. On a name clash — most
     * often pasting a copy into the same folder — a file is duplicated under a free "… copy" name
     * rather than failing. (A folder can't be byte-streamed, so a folder name clash still fails.)
     * IO, call off-thread.
     */
    fun copyDocumentInto(treeUri: String, sourceUri: String, targetParentDocId: String): Boolean =
        copyDocumentAs(treeUri, sourceUri, targetParentDocId) != null

    /** [copyDocumentInto], returning the copy's name, or null when it failed. */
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
        if (direct != null) return@runCatching queryDisplayName(direct) ?: srcName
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
            queryDisplayName(newUri) ?: newName
        }
    }.getOrNull()

    /** Copies [entries] into [targetParentDocId], colour codes included; returns how many were copied. IO. */
    fun copyEntriesInto(treeUri: String, entries: List<BrowseEntry>, targetParentDocId: String): Int {
        val colors = HashMap<String, Rgba?>()
        val descriptions = HashMap<String, String?>()
        var copied = 0
        for (e in entries) {
            val name = copyDocumentAs(treeUri, e.documentUri, targetParentDocId) ?: continue
            copied++
            e.color?.let { colors[name] = it }
            e.description?.let { descriptions[name] = it }
        }
        setItemColors(treeUri, targetParentDocId, colors)
        setItemDescriptions(treeUri, targetParentDocId, descriptions)
        return copied
    }

    /**
     * Moves [entries] into [targetParentDocId], each from the folder it was listed in, carrying their colour
     * codes from the old folder's sidecar to the new one's. A folder never moves into itself. Returns how many
     * ended up in the target. IO.
     */
    fun moveEntriesInto(treeUri: String, entries: List<BrowseEntry>, targetParentDocId: String): Int {
        val carried = HashMap<String, Rgba?>()
        val cleared = HashMap<String, HashMap<String, Rgba?>>()
        val carriedText = HashMap<String, String?>()
        val clearedText = HashMap<String, HashMap<String, String?>>()
        var moved = 0
        for (e in entries) {
            if (e.parentDocId == targetParentDocId) { moved++; continue }
            if (e.isDir && com.xnotes.core.util.DocKeys.within(targetParentDocId, browseDocId(e.documentUri))) continue
            if (!moveDocumentInto(treeUri, e.documentUri, e.parentDocId, targetParentDocId)) continue
            moved++
            e.description?.let {
                carriedText[e.name] = it
                clearedText.getOrPut(e.parentDocId) { HashMap() }[e.name] = null
            }
            val c = e.color ?: continue
            carried[e.name] = c
            cleared.getOrPut(e.parentDocId) { HashMap() }[e.name] = null
        }
        for ((parent, changes) in cleared) setItemColors(treeUri, parent, changes)
        setItemColors(treeUri, targetParentDocId, carried)
        for ((parent, changes) in clearedText) setItemDescriptions(treeUri, parent, changes)
        setItemDescriptions(treeUri, targetParentDocId, carriedText)
        return moved
    }

    /**
     * Duplicates folder [srcFolder] into [targetParent] under [newName]. The new folder starts empty, so
     * each child copies in with no name clash and the provider's native copy recurses into subfolders.
     * Best-effort: returns false if any child failed (a partial copy is left in place). IO, call off-thread.
     */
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
            if (copied == null) ok = false
        }
        return ok
    }

    /** Every child document URI under [folderDocId] in tree [treeUri] (all kinds, not just notes/folders). */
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

    /** A free name for a duplicate: the original if it's free, else "<stem> copy<.ext>" then "copy 2", "copy 3", … */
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

    /** Moves [sourceUri] from [sourceParentDocId] into [targetParentDocId] within [treeUri]; follows the open note. IO. */
    fun moveDocumentInto(treeUri: String, sourceUri: String, sourceParentDocId: String, targetParentDocId: String): Boolean = runCatching {
        // Pasting a cut into the folder the items already live in is a no-op (and SAF would reject the
        // same-parent move), so report success without touching anything.
        if (sourceParentDocId == targetParentDocId) return@runCatching true
        val tree = android.net.Uri.parse(treeUri)
        val sourceParent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, sourceParentDocId)
        val target = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, targetParentDocId)
        val newUri = android.provider.DocumentsContract.moveDocument(appContext.contentResolver, android.net.Uri.parse(sourceUri), sourceParent, target)
        if (newUri != null && state.document.path == sourceUri) {
            state.document.path = newUri.toString()
            if (autosaveUri == sourceUri) autosaveUri = newUri.toString()
        }
        newUri?.let { onDocumentMoved(sourceUri, it.toString()) }
        newUri != null
    }.getOrDefault(false)

    // --- autosave (notes living in the granted folder write back automatically) ---

    private fun isUnderTree(fileUri: String, treeUri: String): Boolean = runCatching {
        val f = android.net.Uri.parse(fileUri)
        val t = android.net.Uri.parse(treeUri)
        if (f.authority != t.authority) return false
        val treeId = android.provider.DocumentsContract.getTreeDocumentId(t)
        val fileId = android.provider.DocumentsContract.getDocumentId(f)
        fileId == treeId || fileId.startsWith("$treeId/")
    }.getOrDefault(false)

    // --- divergence guard (something else rewrote the file underneath the open editor) ---

    /** The stamp each file carried after this editor last opened or wrote it, by uri. */
    private val knownStamps = java.util.concurrent.ConcurrentHashMap<String, FileStamp>()

    /** Each file's zip directory as this editor last read or wrote it, by uri: what a moved stamp is checked against. */
    private val knownEntries = java.util.concurrent.ConcurrentHashMap<String, com.xnotes.format.ZipTail.Directory>()

    /** The last bytes of each PDF as this editor last read or wrote it, by uri: a PDF's stand-in for [knownEntries]. */
    private val knownEnds = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** The tail this editor has written into each PDF since that file was last whole, by uri: the one a save may rewrite. */
    private val pdfTails = java.util.concurrent.ConcurrentHashMap<String, XnotesPdf.Tail>()

    /** Where a fork landed: the new file's uri, and the name to show the user. */
    private class Fork(val uri: String, val name: String)

    /** Where a guarded save landed; [fork] is null when it wrote the file in place as usual. */
    private class SaveResult(val uri: String, val fork: Fork?)

    /** The forks made here, so a save queued before its document forked follows it into the fork. */
    private val forks = com.xnotes.core.util.ForkLedger()

    /** Size + mtime of the document at [uri], or null when the provider will not report either. */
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

    /**
     * The zip directory of the document at [uri], or null when it cannot be read as one.
     *
     * The stream built on the descriptor is never closed: closing it closes that descriptor, and the
     * ParcelFileDescriptor would then close a number the system may already have handed to something
     * else. Only the descriptor itself is closed, once.
     */
    private fun entriesOf(uri: String): com.xnotes.format.ZipTail.Directory? = runCatching {
        appContext.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "r")?.use { pfd ->
            com.xnotes.format.ZipTail.read(java.io.FileInputStream(pfd.fileDescriptor).channel)
        }
    }.getOrNull()

    /** The zip directory of [temp], the file a save was just copied from, or null when it cannot be read. */
    private fun entriesIn(temp: java.io.File): com.xnotes.format.ZipTail.Directory? =
        runCatching { java.io.FileInputStream(temp).use { com.xnotes.format.ZipTail.read(it.channel) } }.getOrNull()

    /**
     * Keep what [uri] holds now as the file this editor knows: the stamp its provider reports, and
     * its zip directory, which is [entries] when the caller has just written the file and is read
     * back from it otherwise. Forgets both when the provider reports no stamp.
     */
    private fun rememberStamp(uri: String, entries: com.xnotes.format.ZipTail.Directory? = null) {
        if (isPdfFile(uri)) {
            // A PDF is no zip to read a directory from: its last bytes stand in, and move with every save.
            val end = endOfPdf(uri)
            val stamp = stampOf(uri)
            if (stamp != null) knownStamps[uri] = stamp else knownStamps.remove(uri)
            if (stamp != null && end != null) knownEnds[uri] = end else knownEnds.remove(uri)
            return
        }
        val dir = entries ?: entriesOf(uri)
        val stamp = stampOf(uri)
        if (stamp != null) knownStamps[uri] = stamp else knownStamps.remove(uri)
        if (stamp != null && dir != null) knownEntries[uri] = dir else knownEntries.remove(uri)
    }

    /**
     * Has something else rewritten [uri] since this editor last wrote it? A folder-sync app pulling
     * in the other device's copy does exactly that, and so does the other split pane holding the same
     * note. Writing in place would then throw away whatever they put there, with no error and no
     * conflict copy, so the caller forks instead.
     *
     * An unreadable stamp is **not** evidence. A provider that won't report size or mtime must never
     * trigger a fork: a spurious duplicate file is a worse default than the plain write. Nor is an
     * mtime that drifted under two seconds at the same size, which SD cards do on their own.
     *
     * A stamp that did move is only a reason to look. Some storage reports a modified time that
     * settles later with nobody writing, so the file counts as changed only when its zip directory
     * no longer matches the one this editor knows, or cannot be compared with it.
     */
    private fun changedUnderneath(uri: String): Boolean {
        val known = knownStamps[uri] ?: return false
        val now = stampOf(uri) ?: return false
        if (known.matches(now)) return false
        knownEnds[uri]?.let { end ->
            if (endOfPdf(uri)?.contentEquals(end) != true) return true
            knownStamps[uri] = now // the same save under a new stamp
            return false
        }
        val entries = knownEntries[uri] ?: return true
        if (entriesOf(uri)?.let { entries.sameAs(it) } != true) return true
        knownStamps[uri] = now // the same save under a new stamp; the stamp is what was wrong
        return false
    }

    /** Whether the stored file at [uri] is a `.pdf`, by its name. */
    private fun isPdfFile(uri: String): Boolean {
        val u = android.net.Uri.parse(uri)
        // The open note's own name, else the name a path-like document id ends in; the provider is only asked when neither says.
        val name = state.document.displayName?.takeIf { uri == state.document.path }
            ?: u.lastPathSegment?.takeIf { DocumentKind.isDocument(it) }
            ?: queryDisplayName(u)
        return DocumentKind.ofName(name.orEmpty()) == DocumentKind.PDF
    }

    /** The PDF at [uri] as one channel that reads and writes, handed to [block]; null when its provider will not open it so. */
    private fun <T> withPdfFile(uri: String, block: (java.nio.channels.FileChannel) -> T): T? =
        appContext.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "rw")?.use { pfd ->
            // As in [entriesOf], the streams built on the descriptor are never closed.
            block(
                com.xnotes.format.ReadWriteChannel(
                    java.io.FileInputStream(pfd.fileDescriptor).channel,
                    java.io.FileOutputStream(pfd.fileDescriptor).channel,
                ),
            )
        }

    /** What the PDF at [uri] is as it stands, or null when it cannot be read. */
    private fun inspectPdf(uri: String): XnotesPdf.Inspection? = runCatching {
        appContext.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "r")?.use { pfd ->
            XnotesPdf.inspect(java.io.FileInputStream(pfd.fileDescriptor).channel)
        }
    }.getOrNull()

    /** The last bytes of the PDF at [uri], or null when they cannot be read. */
    private fun endOfPdf(uri: String): ByteArray? = runCatching {
        appContext.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "r")?.use { pfd ->
            XnotesPdf.ending(java.io.FileInputStream(pfd.fileDescriptor).channel)
        }
    }.getOrNull()

    /** The parent folder's document id for the file at [uri], or null when it has none. */
    private fun parentDocIdOf(uri: String): String? {
        val id = runCatching {
            android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(uri))
        }.getOrNull() ?: return null
        return id.substringBeforeLast('/', "").ifEmpty { null }
    }

    /** The name a fork numbered from [title] takes, de-duplicated the usual way (`title_1`, `title_2`, ...). */
    private fun forkName(root: String, parentId: String, title: String, kind: com.xnotes.core.util.DocumentKind): String =
        uniqueDocumentName(root, parentId, com.xnotes.core.util.DocumentKind.stripSuffix(title), kind)

    /**
     * Write [doc] to a new sibling of [uri], leaving the file that changed underneath us untouched.
     * Both versions survive and both sync onward; nothing is merged and nothing is overwritten.
     */
    private fun forkNote(uri: String, doc: Document, title: String): Fork? {
        val root = browseRoot ?: return null
        val parentId = parentDocIdOf(uri) ?: return null
        if (isPdfFile(uri)) return forkPdf(root, parentId, doc, title)
        val name = forkName(root, parentId, title, com.xnotes.core.util.DocumentKind.NOTE)
        val forked = createNoteFile(root, parentId, name) { codec.write(doc, it) } ?: return null
        rememberStamp(forked)
        return Fork(forked, name)
    }

    /** [forkNote] for an xnotes PDF. Its fork is one too, so it is written as an export with the note inside. */
    private fun forkPdf(root: String, parentId: String, doc: Document, title: String): Fork? {
        val name = forkName(root, parentId, title, DocumentKind.PDF)
        val pdf = java.io.File.createTempFile("fork", ".pdf", saveTmpDir)
        try {
            if (!writeXnotesPdf(doc, name, pdf)) return null
            val forked = createNoteFile(root, parentId, name, PDF_MIME) { out ->
                java.io.FileInputStream(pdf).use { it.copyTo(out, copyBuffer) }
            } ?: return null
            rememberStamp(forked)
            return Fork(forked, name)
        } finally {
            pdf.delete()
        }
    }

    /** The canvas sibling of [forkNote]. */
    private fun forkCanvas(uri: String, doc: com.xnotes.core.infinite.InfiniteDocument, title: String): Fork? {
        val root = browseRoot ?: return null
        val parentId = parentDocIdOf(uri) ?: return null
        val name = forkName(root, parentId, title, com.xnotes.core.util.DocumentKind.CANVAS)
        val forked = createNoteFile(root, parentId, name) { canvasCodec.write(doc, it) } ?: return null
        rememberStamp(forked)
        return Fork(forked, name)
    }

    /** Autosave [owner]'s [doc] to [uri], or to the fork [owner] already moved to, forking when that file moved under us. IO. */
    private fun saveNoteGuarded(uri: String, doc: Document, title: String, owner: Document): SaveResult? = synchronized(saveLock) {
        val target = forks.target(uri, owner)
        fun save(): SaveResult? {
            // A PDF whose end does not read is not one to write into either: the save goes beside it.
            if (changedUnderneath(target) || unreadablePdf(target)) {
                val base = forks.base(target, DocumentKind.stripSuffix(title))
                val fork = forkNote(target, doc, base) ?: return null
                forks.record(target, fork.uri, owner, DocumentKind.stripSuffix(fork.name), base)
                return SaveResult(fork.uri, fork)
            }
            if (!writeNoteSafely(target, doc)) return null
            return SaveResult(target, null)
        }
        // A PDF's export commits under the file's lock, so the check for a change and the write share it:
        // a commit landing between the two would look like someone else's change, and fork.
        if (isPdfFile(target)) com.xnotes.platform.PdfExports.locked(target) { save() } else save()
    }

    /** The canvas sibling of [saveNoteGuarded]. IO. */
    private fun saveCanvasGuarded(
        uri: String,
        doc: com.xnotes.core.infinite.InfiniteDocument,
        title: String,
        owner: com.xnotes.core.infinite.InfiniteDocument,
    ): SaveResult? = synchronized(saveLock) {
        val target = forks.target(uri, owner)
        if (changedUnderneath(target)) {
            val base = forks.base(target, DocumentKind.stripSuffix(title))
            val fork = forkCanvas(target, doc, base) ?: return null
            forks.record(target, fork.uri, owner, DocumentKind.stripSuffix(fork.name), base)
            return SaveResult(fork.uri, fork)
        }
        if (!writeCanvasSafely(target, doc)) return null
        SaveResult(target, null)
    }

    /** Point the open note at the copy it just forked into, and say so. Main thread. */
    private fun adoptNoteFork(fork: Fork) {
        state.document.path = fork.uri
        state.document.displayName = fork.name
        shownUri = fork.uri
        autosaveUri = fork.uri
        refreshContent()
        message = appContext.getString(R.string.note_forked, com.xnotes.core.util.DocumentKind.stripSuffix(fork.name))
    }

    /** The canvas sibling of [adoptNoteFork]. Main thread. */
    private fun adoptCanvasFork(fork: Fork) {
        val canvas = infiniteOrNull ?: return
        canvas.document.path = fork.uri
        canvas.document.displayName = fork.name
        shownUri = fork.uri
        canvasAutosaveUri = fork.uri
        refreshContent()
        message = appContext.getString(R.string.canvas_forked, com.xnotes.core.util.DocumentKind.stripSuffix(fork.name))
    }

    private fun maybeBindAutosave(uri: String?) {
        autosaveUri = if (uri != null && browseRoot?.let { isUnderTree(uri, it) } == true) uri else null
        autosaveUri?.let { rememberStamp(it) }
    }

    /**
     * Write [doc] into its SAF file at [uri] without ever truncating a good note on a failed encode.
     * The bytes are serialized to a private temp first, so a missing embedded PDF, an OOM, or any
     * codec error aborts *before* the destination is opened; only a complete temp is copied over.
     * The old path opened the destination in "wt" (truncate) and encoded straight into it, so a
     * throw mid-encode left the note as 0 bytes. Returns true only when [uri] now holds the note.
     */
    private fun writeNoteSafely(uri: String, doc: Document): Boolean = synchronized(saveLock) {
        // A bundle's bytes must never land in a PDF.
        if (isPdfFile(uri)) return com.xnotes.platform.PdfExports.locked(uri) { writePdf(uri, doc) }
        // Replace only the manifest when everything ahead of it is already right. A splice that
        // fails part way leaves a file that is not a valid zip, and falling through to the full
        // rewrite below is what puts it right, so this must stay ordered this way.
        if (writeNoteInPlace(uri, doc)) return true
        runCatching {
            val tmp = java.io.File.createTempFile("save", ".xnote", saveTmpDir)
            try {
                val encodeStart = System.nanoTime()
                val timing = com.xnotes.format.DocumentCodec.WriteTiming()
                java.io.FileOutputStream(tmp).use { codec.write(doc, it, timing = timing) }
                val copyStart = System.nanoTime()
                // Opening the note truncates it, so the temp is opened first; see [copyOver].
                val copied = com.xnotes.core.util.copyOver(tmp, copyBuffer) {
                    appContext.contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")
                }
                if (!copied) return@runCatching false
                state.lastSaveEncodeMs = msBetween(encodeStart, copyStart) // all four for the debug overlay
                state.lastSaveCopyMs = msSince(copyStart)
                state.lastSaveManifestMs = timing.manifestMs
                state.lastSaveAssetsMs = timing.assetsMs
                state.lastSaveDeflateMs = timing.deflateMs
                state.lastSaveManifestBytes = timing.manifestBytes
                state.lastSaveBytes = tmp.length() // live file size for the debug overlay
                // The stamp is read back from the provider; the directory is the temp's, whose bytes the file now is.
                rememberStamp(uri, entriesIn(tmp))
                true
            } finally {
                tmp.delete()
            }
        }.getOrDefault(false)
    }

    /** Elapsed milliseconds since a [System.nanoTime] mark, for the debug overlay's save timings. */
    private fun msSince(startNs: Long): Long = msBetween(startNs, System.nanoTime())

    private fun msBetween(startNs: Long, endNs: Long): Long = (endNs - startNs) / 1_000_000L

    /**
     * Save by replacing only the tail of the note already at [uri]: its manifest, and the flow
     * entry with it. Everything ahead of them is left exactly where it lies, which for a note built
     * from a PDF is nearly the whole file. See [com.xnotes.format.ZipTail].
     *
     * Returns false, having written nothing, when this is not a bundle it can patch: a different
     * set of assets, a provider that will not hand out a writable handle, a zip with anything
     * unexpected in it, or too little ahead of the manifest for the splice to be worth its risk.
     */
    private fun writeNoteInPlace(uri: String, doc: Document): Boolean = runCatching {
        val assets = codec.imageAssets(doc)
        val audio = codec.audioAssets(doc)
        val expected = codec.storedEntries(doc, assets, audio).map { (name, file) -> name to file.length() }
        if (expected.isEmpty()) return@runCatching false

        val target = android.net.Uri.parse(uri)
        val existing = entriesOf(uri) ?: return@runCatching false
        val (keep, tailStart) = splicePoint(existing, expected) ?: return@runCatching false

        val encodeStart = System.nanoTime()
        val timing = com.xnotes.format.DocumentCodec.WriteTiming()
        val tmp = tailZip(doc, assets, audio, timing)
        try {
            val spliceStart = System.nanoTime()
            var entries: com.xnotes.format.ZipTail.Directory? = null
            val length = java.io.FileInputStream(tmp).use { tail ->
                val tailDir = com.xnotes.format.ZipTail.read(tail.channel)
                    ?: return@runCatching false
                // As in [entriesOf], the streams built on the provider's descriptor are never closed.
                appContext.contentResolver.openFileDescriptor(target, "rw")?.use { pfd ->
                    val written = com.xnotes.format.ZipTail.splice(
                        java.io.FileOutputStream(pfd.fileDescriptor).channel,
                        tailStart,
                        keep,
                        tail.channel,
                        tailDir,
                    )
                    // The directory the file now ends in, read while its descriptor is still open.
                    if (written >= 0L) entries = runCatching {
                        com.xnotes.format.ZipTail.read(java.io.FileInputStream(pfd.fileDescriptor).channel)
                    }.getOrNull()
                    written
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
            rememberStamp(uri, entries) // the stamp is read back from the provider, not taken from what we wrote
            true
        } finally {
            tmp.delete()
        }
    }.getOrDefault(false)

    /**
     * Where a save can splice into a bundle whose directory is [existing]: the entries it keeps,
     * and where its tail starts. Null when [expected], the assets the note holds now, are not what
     * leads the bundle, or when too little leads it for a splice to be worth its risk.
     */
    private fun splicePoint(
        existing: com.xnotes.format.ZipTail.Directory,
        expected: List<Pair<String, Long>>,
    ): Pair<List<com.xnotes.format.ZipTail.Entry>, Long>? {
        // Every asset has to still be the same file in the same place, or the manifest is not the
        // only thing that changed and the whole bundle has to be rebuilt.
        val ordered = existing.entries.sortedBy { it.localOffset }
        if (ordered.size <= expected.size) return null
        for (i in expected.indices) {
            val e = ordered[i]
            if (e.name != expected[i].first || e.size != expected[i].second) return null
            if (e.method != java.util.zip.ZipEntry.STORED) return null
        }
        val tailStart = ordered[expected.size].localOffset
        if (tailStart < MIN_SPLICE_BYTES) return null
        return ordered.subList(0, expected.size) to tailStart
    }

    /**
     * [doc]'s tail entries as an ordinary little zip of its own, in a temp file the caller deletes,
     * so java.util.zip keeps doing the deflating, the checksums and the entry headers.
     */
    private fun tailZip(
        doc: Document,
        assets: List<Pair<String, java.io.File>>,
        audio: List<Pair<String, java.io.File>>,
        timing: com.xnotes.format.DocumentCodec.WriteTiming,
    ): java.io.File {
        val tmp = java.io.File.createTempFile("tail", ".zip", saveTmpDir)
        try {
            java.io.FileOutputStream(tmp).use { out ->
                java.util.zip.ZipOutputStream(out).use { zos ->
                    zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
                    codec.writeTail(zos, doc, assets, timing, audio)
                }
            }
            return tmp
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    // --- saving into a PDF ---

    private enum class PdfSave { SAVED, FAILED, NOT_OURS }

    /**
     * Save [doc] into the PDF at [uri]. A file that is ours takes a tail: the first save since the
     * file was last whole appends one holding the whole note, and each save after that splices it
     * in place, which costs about what saving a bundle costs. A PDF that is not ours as it stands
     * has nothing to append to, so it is written whole, as an export with the note inside.
     */
    private fun writePdf(uri: String, doc: Document): Boolean = runCatching {
        val start = System.nanoTime()
        val timing = com.xnotes.format.DocumentCodec.WriteTiming()
        // A provider that will not open the file to be written in place still takes it whole,
        // and so does a file a failed tail left unfinished. One whose end never read is left alone.
        val tailed = runCatching { withPdfFile(uri) { ch -> writePdfTail(uri, ch, doc, timing) } }.getOrNull()
            ?: if (inspectPdf(uri) is XnotesPdf.Inspection.Unreadable) PdfSave.FAILED else PdfSave.NOT_OURS
        val saved = when (tailed) {
            PdfSave.SAVED -> true
            PdfSave.FAILED -> false
            PdfSave.NOT_OURS -> writePdfWhole(uri, doc)
        }
        if (saved) {
            if (!settings.pdfNotificationsAsked && !askPdfNotifications) autosaveScope.launch { askPdfNotifications = true }
            state.lastSaveEncodeMs = msSince(start)
            state.lastSaveCopyMs = 0L
            state.lastSaveManifestMs = timing.manifestMs
            state.lastSaveAssetsMs = timing.assetsMs
            state.lastSaveDeflateMs = timing.deflateMs
            state.lastSaveManifestBytes = timing.manifestBytes
            state.lastSaveBytes = knownStamps[uri]?.size ?: -1L
        }
        saved
    }.getOrDefault(false)

    /** The tail half of [writePdf], on the open file [ch]. */
    private fun writePdfTail(uri: String, ch: java.nio.channels.FileChannel, doc: Document, timing: com.xnotes.format.DocumentCodec.WriteTiming): PdfSave {
        val found = XnotesPdf.inspect(ch)
        // The tail this editor wrote may be rewritten only while it is still what the file ends in.
        val session = pdfTails.remove(uri)?.takeIf {
            found is XnotesPdf.Inspection.Ours && found.tailStart == it.start && it.end == ch.size()
        }
        val tail = if (session != null) {
            spliceIntoTail(ch, session, doc, timing) ?: wholeNote(doc, timing) { XnotesPdf.rewriteTail(ch, session, it) }
        } else {
            when (found) {
                is XnotesPdf.Inspection.Ours -> wholeNote(doc, timing) { XnotesPdf.appendTail(ch, it) }
                is XnotesPdf.Inspection.Torn -> {
                    // A save that never finished: cut back to what is whole, then save as onto any file of ours.
                    ch.truncate(found.ownLength)
                    wholeNote(doc, timing) { XnotesPdf.appendTail(ch, it) }
                }
                is XnotesPdf.Inspection.Appended, XnotesPdf.Inspection.Plain -> return PdfSave.NOT_OURS
                XnotesPdf.Inspection.Unreadable -> return PdfSave.FAILED
            }
        } ?: return PdfSave.FAILED
        pdfTails[uri] = tail
        rememberStamp(uri)
        // The pages are behind the note from here until an export draws them again.
        com.xnotes.platform.PdfExports.stale(uri, doc.displayName ?: queryDisplayName(android.net.Uri.parse(uri)).orEmpty())
        return PdfSave.SAVED
    }

    /** The whole of [doc] as a bundle in a temp file, handed to [put] as a channel. */
    private fun wholeNote(
        doc: Document,
        timing: com.xnotes.format.DocumentCodec.WriteTiming,
        put: (java.nio.channels.FileChannel) -> XnotesPdf.Tail?,
    ): XnotesPdf.Tail? {
        // Encoded before the file is touched, as in [writeNoteSafely]: a failed encode leaves it be.
        val tmp = java.io.File.createTempFile("save", ".xnote", saveTmpDir)
        try {
            java.io.FileOutputStream(tmp).use { codec.write(doc, it, timing = timing) }
            return java.io.FileInputStream(tmp).use { put(it.channel) }
        } finally {
            tmp.delete()
        }
    }

    /**
     * [writeNoteInPlace] for the note in [tail]: only its manifest and flow are replaced, through a
     * window of the PDF, and the tail closed again. Null, with the file as it was or cut open for
     * [XnotesPdf.rewriteTail] to put right, when the note's assets are not the ones the tail holds.
     */
    private fun spliceIntoTail(
        ch: java.nio.channels.FileChannel,
        tail: XnotesPdf.Tail,
        doc: Document,
        timing: com.xnotes.format.DocumentCodec.WriteTiming,
    ): XnotesPdf.Tail? {
        val assets = codec.imageAssets(doc)
        val audio = codec.audioAssets(doc)
        val expected = codec.storedEntries(doc, assets, audio).map { (name, file) -> name to file.length() }
        if (expected.isEmpty()) return null
        val existing = com.xnotes.format.ZipTail.read(tail.window(ch)) ?: return null
        val (keep, tailStart) = splicePoint(existing, expected) ?: return null
        val tmp = tailZip(doc, assets, audio, timing)
        try {
            return java.io.FileInputStream(tmp).use { zip ->
                val tailDir = com.xnotes.format.ZipTail.read(zip.channel) ?: return null
                // From here until the tail is closed the file has no end, which is how a save cut short is told.
                val note = XnotesPdf.openTail(ch, tail)
                val length = com.xnotes.format.ZipTail.splice(note, tailStart, keep, zip.channel, tailDir)
                if (length < 0L) null else XnotesPdf.closeTail(ch, tail, length)
            }
        } finally {
            tmp.delete()
        }
    }

    /** Write the PDF at [uri], named [name] when the caller knows it, whole: [doc] exported with its note inside, copied over the file. */
    private fun writePdfWhole(uri: String, doc: Document, name: String? = null): Boolean {
        val pdfName = name ?: doc.displayName ?: queryDisplayName(android.net.Uri.parse(uri)) ?: return false
        val pdf = java.io.File.createTempFile("save", ".pdf", saveTmpDir)
        try {
            if (!writeXnotesPdf(doc, pdfName, pdf)) return false
            // Kept in app storage until the copy over the file is seen whole; see [PdfExports.replace].
            if (!com.xnotes.platform.PdfExports.replace(uri, pdfName, pdf)) return false
            pdfTails.remove(uri) // whole again: the next save starts a tail of its own
            rememberStamp(uri)
            com.xnotes.platform.PdfExports.fresh(uri)
            return true
        } finally {
            pdf.delete()
        }
    }

    /** [doc] as an xnotes PDF named [pdfName] in [to]. False when it could not be written, with nothing left in [to]. */
    private fun writeXnotesPdf(doc: Document, pdfName: String, to: java.io.File): Boolean {
        val note = java.io.File.createTempFile("note", ".xnote", saveTmpDir)
        try {
            java.io.FileOutputStream(note).use { codec.write(doc, it) }
            return exportNoteFile(note, pdfName, to)
        } finally {
            note.delete()
        }
    }

    /**
     * The bundle [note] as an xnotes PDF named [pdfName] in [to]: its pages drawn the way Export PDF
     * draws them, and [note] itself attached. The pages come from a private read of the bundle, so
     * a note being edited is never drawn from while it changes. False when [isCancelled] stopped it.
     */
    private fun exportNoteFile(
        note: java.io.File,
        pdfName: String,
        to: java.io.File,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        temp: java.io.File? = null,
    ): Boolean {
        // What the bundle unpacks to goes in [temp] when the caller brings one: an export that outlives
        // this editor's activity must not sit in the dirs the next editor empties.
        val doc = java.io.FileInputStream(note).use { codec.read(it, temp ?: pdfDir, temp ?: imageDir) }
        val src = doc.pdfFile?.let { com.xnotes.platform.PdfSource.create(it) }
        try {
            val stem = DocumentKind.stripSuffix(pdfName)
            return com.xnotes.platform.PdfExporter.exportWithNote(
                appContext, doc, src, to,
                com.xnotes.platform.PdfNote(note, DocumentKind.withSuffix(stem, DocumentKind.NOTE)),
                { exportPaper(doc, it) },
                { page, r -> paintExportRuling(doc, page, r) },
                onProgress, isCancelled,
                flow = flowExportHooks(doc),
                title = stem,
                headingBookmarks = settings.prefs.pdfHeadingBookmarks,
                expand = settings.prefs.pdfIncludeExpand,
            )
        } finally {
            src?.close()
            doc.pdfFile?.delete()
            deleteImageTemps(doc)
        }
    }

    /** Whether [uri] is a PDF this editor has no tail in whose end does not read: one a save must not be written into. */
    private fun unreadablePdf(uri: String): Boolean =
        pdfTails[uri] == null && isPdfFile(uri) && inspectPdf(uri) is XnotesPdf.Inspection.Unreadable

    /** The on-disk size of the SAF document at [uri] in bytes, or -1 when the provider won't say. */
    private fun fileSizeOf(uri: String): Long = runCatching {
        appContext.contentResolver.query(
            android.net.Uri.parse(uri),
            arrayOf(android.provider.OpenableColumns.SIZE),
            null, null, null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L
    }.getOrDefault(-1L)

    private fun scheduleAutosave() {
        val uri = autosaveUri ?: return
        noteDebounceJob?.cancel()
        state.autosaveStatus = "pending" // debounce running; drives the debug overlay
        noteDebounceJob = autosaveScope.launch {
            kotlinx.coroutines.delay(1200L) // debounce: write after a short idle
            noteWriteJob?.join() // wait out a write already going out rather than racing it
            val startNs = System.nanoTime() // the debug overlay's save timings start once the debounce fires
            // Pointers, on the main thread: the writer gets its own page lists over the live items
            // (see [snapshot]), so it never iterates a list the pen is adding to.
            val snapshot = state.document.snapshot()
            state.lastSaveSnapshotMs = msSince(startNs)
            startNoteWrite(uri, snapshot, state.document.displayName ?: state.document.title, startNs)
        }
    }

    /**
     * Write [snapshot] to [uri] off the main thread and do the bookkeeping after it, tracked as
     * [noteWriteJob]. Launched into [autosaveScope] rather than as a child of the caller, so that
     * cancelling a debounce (or a flush) can never cancel a write that is already going out.
     * [startNs] is when the caller began the save, for the debug overlay's total.
     */
    private fun startNoteWrite(
        uri: String,
        snapshot: Document,
        title: String,
        startNs: Long,
        onDone: (() -> Unit)? = null,
    ) {
        val doc = state.document
        // Clean from here, not once the bytes land: [snapshot] already holds these edits, so an edit
        // arriving mid-write has to mark the document again and be carried by the next autosave.
        // Clearing the flag afterwards instead would swallow that edit until something else set it.
        val wasDirty = doc.dirty
        doc.dirty = false
        dirty = false
        state.autosaveStatus = "in progress"
        noteWriteJob = autosaveScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                saveNoteGuarded(uri, snapshot, title, doc)
            }
            if (res != null) {
                // The note may have been closed or switched while the bytes were going out. The write
                // still counts, but only the document it belongs to may have its flags touched.
                if (state.document === doc) res.fork?.let { adoptNoteFork(it) }
                invalidateThumb(res.uri) // file changed on disk; drop the stale tile so the grid re-renders it
                com.xnotes.platform.PdfExports.kick() // nothing to do while the note is on screen, which holds its file
            } else if (wasDirty && state.document === doc) {
                doc.dirty = true; dirty = true // nothing was written; the edits are still unsaved
            }
            state.autosaveStatus = if (res != null) "done" else "failed"
            state.lastSaveTotalMs = msSince(startNs)
            android.util.Log.i(
                "xnotes.save",
                "save ${state.lastSaveTotalMs}ms = snapshot ${state.lastSaveSnapshotMs}" +
                    " + encode ${state.lastSaveEncodeMs} (json ${state.lastSaveManifestMs}" +
                    " of which deflate ${state.lastSaveDeflateMs} over" +
                    " ${state.lastSaveManifestBytes} raw bytes, assets ${state.lastSaveAssetsMs})" +
                    " + saf ${state.lastSaveCopyMs}" +
                    ", ${state.lastSaveBytes} bytes, ${res != null}",
            )
            onDone?.invoke()
        }
    }

    /**
     * Start writing the current note to its autosave file; a no-op when not autosaving or clean.
     * Returns as soon as the snapshot is taken, so a document swap never blocks the main thread on
     * SAF; the bytes go out through [startNoteWrite]. That is safe for the swap callers because the
     * snapshot already holds every edit. Callers that must see the write *finish* use [flushThen].
     *
     * No join on a write already going out: [saveLock] serializes the two, so this one cannot land
     * before the earlier one has finished with the file.
     */
    fun flushAutosave() {
        noteDebounceJob?.cancel() // only the debounce; a write already going out is left to finish
        val uri = autosaveUri ?: return
        if (!state.document.dirty) return
        val startNs = System.nanoTime()
        val snapshot = state.document.snapshot() // main thread: its own page lists over the live items
        state.lastSaveSnapshotMs = msSince(startNs)
        startNoteWrite(uri, snapshot, state.document.displayName ?: state.document.title, startNs)
    }

    /**
     * Flush the open note to its folder file off the main thread, then run [onDone] on the main thread.
     * Shows the "Saving your notes…" overlay while it runs when [showOverlay]. Runs [onDone] at once
     * (no save) when the note isn't a folder note or isn't dirty, so the common case stays instant.
     * Off-threading the write is what stops a large note from freezing the UI (ANR) on close/pause.
     */
    private fun flushThen(showOverlay: Boolean, onDone: () -> Unit) {
        noteDebounceJob?.cancel()
        val uri = autosaveUri
        if (uri == null || !state.document.dirty) { onDone(); return }
        if (showOverlay) savingNote = true
        autosaveScope.launch {
            noteWriteJob?.join() // a write already going out finishes first; it may be all there was
            if (!state.document.dirty) { savingNote = false; onDone(); return@launch }
            val startNs = System.nanoTime()
            val snapshot = state.document.snapshot() // main thread: its own page lists over the live items
            state.lastSaveSnapshotMs = msSince(startNs)
            startNoteWrite(uri, snapshot, state.document.displayName ?: state.document.title, startNs) {
                savingNote = false
                onDone()
            }
        }
    }

    // --- per-document view state (folder notes remember their own zoom + scroll) ---

    /**
     * The view-state key for a note in the granted folder — its document identity, shared with
     * [documentKey] — or null when it isn't a folder document, so only folder notes remember a view.
     */
    private fun viewKey(uri: String?): String? {
        val u = uri ?: return null
        val root = browseRoot ?: return null
        return if (isUnderTree(u, root)) documentKey(u) else null
    }

    /** Remember the current note's view (zoom + scroll); a no-op unless it's a laid-out folder note. */
    private fun saveViewState() {
        if (!state.didInitialFit || state.viewportW <= 0) return // nothing meaningful established yet
        val key = viewKey(currentUri) ?: return
        viewStates.put(key, state.zoom, state.scrollX, state.scrollY, viewOverrides)
    }

    /** Update the theme's View-menu defaults (the menu's "Default for all notes" checkbox),
     *  persist them, and re-resolve the open note in both panes; a note only follows the change
     *  where it has no override of its own. The layout half is shared with the other theme. */
    fun updateViewDefaults(new: com.xnotes.canvas.ViewSettings) {
        if (viewDefaults == new) return
        settings = settings.withViewDefaults(viewDefaultsDark, new)
        settingsRepo.save(settings)
        for (editor in listOfNotNull(this, sibling)) {
            editor.useViewDefaultsFor(editor.viewDefaultsDark)
            editor.useThumbnailTheme()
        }
    }

    /** The theme's View defaults before the user saved any. */
    val factoryViewDefaults: com.xnotes.canvas.ViewSettings
        get() = com.xnotes.canvas.ViewSettings.factory(viewDefaultsDark)

    /** Follow the [dark] theme's View defaults (dark and OLED share one set). */
    private fun useViewDefaultsFor(dark: Boolean) {
        viewDefaultsDark = dark
        val d = settings.viewDefaults(dark)
        if (d == viewDefaults) return
        viewDefaults = d
        applyResolvedViewSettings()
    }

    /** Update reader mode's display settings and persist them; notes' own View settings stay as they are. */
    fun updateReaderSettings(new: com.xnotes.canvas.ReaderSettings) {
        if (readerSettings == new) return
        readerSettings = new
        settings = settings.copy(readerSettings = new)
        settingsRepo.save(settings)
        applyResolvedViewSettings()
    }

    /** Update the open note's View-menu overrides and persist them. */
    fun updateViewOverrides(new: com.xnotes.canvas.ViewOverrides) {
        if (viewOverrides == new) return
        viewOverrides = new
        applyResolvedViewSettings()
        saveViewState()
    }

    /** Install a just-opened note's View-menu overrides (no persistence — nothing changed yet). */
    private fun installViewOverrides(o: com.xnotes.canvas.ViewOverrides) {
        viewOverrides = o
        applyResolvedViewSettings()
    }

    /** Start or stop autoscroll; it only runs in vertical scrolling, and keeps the screen awake while it does. */
    fun setAutoScroll(on: Boolean) {
        val run = on && viewSettings.verticalScroll && !state.horizontalStrip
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

    /** Re-resolve the effective settings and react to whatever actually changed. */
    private fun applyResolvedViewSettings() {
        val prev = viewSettings
        val resolved = if (readOnly) readerSettings.resolved else viewOverrides.resolve(viewDefaults)
        val strip = resolved.verticalScroll && resolved.horizontal
        controller.animateTurns = resolved.turnAnimation
        state.pageCurl = resolved.pageCurl && resolved.turnAnimation
        if (prev == resolved && state.horizontalStrip == strip) return
        viewSettings = resolved
        onViewSettingsChanged(prev, resolved, strip)
    }

    /** Push a settings change into the canvas/caches; each View-menu feature reacts here. */
    private fun onViewSettingsChanged(
        prev: com.xnotes.canvas.ViewSettings,
        new: com.xnotes.canvas.ViewSettings,
        strip: Boolean = state.horizontalStrip,
    ) {
        val beforeOrigin = state.origin()
        state.freeMovement = new.freeMovement
        state.sideMargin = new.pageGap.toDouble()
        if (prev.mode != new.mode || prev.rotation != new.rotation || prev.verticalScroll != new.verticalScroll || state.horizontalStrip != strip || prev.pageGap != new.pageGap) {
            // Re-group / re-orient / re-flow the pages, keep the reader on the same page, and
            // re-fit a fit-width view to the new row width (a Double spread is about twice as
            // wide; a 90 degree turn swaps every page's footprint).
            val cur = if (state.didInitialFit) state.currentPageIndex() else 0
            state.viewingMode = new.mode
            state.rotationDeg = new.rotation
            state.verticalScroll = new.verticalScroll
            state.horizontalStrip = strip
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

    /** The open note's PDF colour filter (its resolved View-menu settings). */
    private fun pdfPageFilter(): com.xnotes.canvas.PdfPageFilter = pdfPageFilterFor(viewSettings)

    /** The open note's PDF colour filter on [page], whose own page colour, if it has one, its white takes. */
    private fun pdfPageFilter(page: Page): com.xnotes.canvas.PdfPageFilter =
        pdfPageFilter().onPaper(state.effectivePageColor(page))

    private fun pdfPageFilterFor(vs: com.xnotes.canvas.ViewSettings): com.xnotes.canvas.PdfPageFilter =
        com.xnotes.canvas.PdfPageFilter.of(
            vs.contrast, vs.invert, vs.brightness, vs.sepia, vs.multiply, vs.screen,
            keepImages = vs.keepImages,
        )

    /** A note's resolved View-menu settings by URI: the open note's live value, a folder note's
     *  remembered overrides over the global defaults, else the defaults themselves. */
    private fun viewSettingsFor(uri: String?): com.xnotes.canvas.ViewSettings = when {
        uri != null && uri == currentUri -> viewSettings
        else -> (viewKey(uri)?.let { viewStates.get(it)?.overrides } ?: com.xnotes.canvas.ViewOverrides())
            .resolve(viewDefaults)
    }

    /** Drop every cached side-panel thumbnail backed by a PDF page (the filter changed). */
    private fun evictPdfPageThumbnails(): Boolean = synchronized(pageThumbs) {
        var evicted = false
        state.document.pages.forEach { if (it.pdfPage != null && pageThumbs.remove(it) != null) evicted = true }
        evicted
    }

    /**
     * Choose a just-installed document's initial view — its remembered view for a folder note,
     * else fit-width — and apply it now if the viewport is sized, else on the next layout. Setting
     * it explicitly is what stops the previous document's zoom/scroll from carrying over. The
     * note's View-menu settings ride along (folder notes remember them; anything else resets).
     */
    private fun installInitialView(path: String?) {
        setAutoScroll(false)
        val saved = viewKey(path)?.let { viewStates.get(it) }
        installViewOverrides(saved?.overrides ?: com.xnotes.canvas.ViewOverrides())
        state.pendingInitialView =
            if (saved != null) InitialView.Restore(saved.zoom, saved.scrollX, saved.scrollY) else InitialView.FitWidth
        state.didInitialFit = false
        if (state.viewportW > 0) state.establishInitialView()
    }

    /** The document id of the explorer root, for listing its top-level children. */
    fun browseRootDocId(treeUri: String): String =
        android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(treeUri))

    /** The document id of a folder entry, for descending into it. */
    fun browseDocId(documentUri: String): String =
        android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(documentUri))

    private fun hiddenByDot(name: String): Boolean = name.startsWith(".") && preferences.hideDotItems

    private fun hiddenByUser(key: String): Boolean = !preferences.showHidden && key in preferences.hiddenItems

    fun isHidden(docUri: String): Boolean = documentKey(docUri) in preferences.hiddenItems

    /** Hides or shows one file or folder on this device only; the list never syncs. */
    fun setHidden(docUri: String, hide: Boolean) {
        val key = documentKey(docUri)
        val items = if (hide) preferences.hiddenItems + key else preferences.hiddenItems - key
        if (items == preferences.hiddenItems) return
        applyHomePreferences(preferences.copy(hiddenItems = items))
        relistAll()
    }

    /** Every item hidden on this device under [root], as it is now; ones that have gone are skipped. IO. */
    fun hiddenEntries(root: String): List<BrowseEntry> {
        val tree = android.net.Uri.parse(root)
        val rootId = browseRootDocId(root)
        return preferences.hiddenItems.mapNotNull { key ->
            val id = key.substringAfter('|')
            if (key.substringBefore('|') != tree.authority || !com.xnotes.core.util.DocKeys.within(id, rootId)) return@mapNotNull null
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)
            runCatching {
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
                    val modified = if (!c.isNull(3)) c.getLong(3) else 0L
                    BrowseEntry(
                        name, uri.toString(), c.getString(1) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
                        if (!c.isNull(2)) c.getLong(2) else 0L, modified,
                        created = createdStore.get(key) ?: modified, parentDocId = parentDocIdOf(uri.toString()).orEmpty(),
                    )
                }
            }.getOrNull()
        }.sortedBy { it.name.lowercase() }
    }

    private fun noteTemplatesDir(root: String, create: Boolean): String? {
        val tree = android.net.Uri.parse(root)
        val side = sidecarDir(tree, browseRootDocId(root), create) ?: return null
        findChildDocId(tree, side, NOTE_TEMPLATES_DIR, dir = true)?.let { return it }
        if (!create) return null
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, side)
        val made = android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, NOTE_TEMPLATES_DIR,
        ) ?: return null
        return android.provider.DocumentsContract.getDocumentId(made)
    }

    /** Doc id of the folder note templates are kept in, made when missing; null on failure. IO. */
    fun noteTemplatesDocId(root: String): String? = runCatching { noteTemplatesDir(root, create = true) }.getOrNull()

    /** The notes saved as templates under [root]. IO. */
    fun noteTemplateEntries(root: String): List<BrowseEntry> =
        runCatching { noteTemplatesDir(root, create = false)?.let { browseChildren(root, it) } }.getOrNull().orEmpty()

    /** Copy the note at [uri] into the templates; false when it failed. IO. */
    fun saveAsNoteTemplate(root: String, uri: String): Boolean =
        runCatching { noteTemplatesDir(root, create = true)?.let { copyDocumentInto(root, uri, it) } }.getOrNull() == true

    /** A new note under [parentDocId], a copy of [template] named by the filename template; its URI, or null. IO. */
    fun createFromNoteTemplate(root: String, parentDocId: String, template: BrowseEntry): String? {
        val kind = com.xnotes.core.util.DocumentKind.ofName(template.name) ?: return null
        val name = uniqueDocumentName(root, parentDocId, "", kind)
        return createNoteFile(root, parentDocId, name) { out ->
            appContext.contentResolver.openInputStream(android.net.Uri.parse(template.documentUri))!!.use { it.copyTo(out, copyBuffer) }
        }
    }

    fun setShowHidden(show: Boolean) {
        if (show == preferences.showHidden) return
        applyHomePreferences(preferences.copy(showHidden = show))
        relistAll()
    }

    private fun relistAll() {
        browseCache.clear()
        folderCounts.clear()
        treeVersion++
    }

    /** Flips the dot-item filter and re-lists every open folder. */
    fun setHideDotItems(hide: Boolean) {
        if (hide == preferences.hideDotItems) return
        applyHomePreferences(preferences.copy(hideDotItems = hide))
        relistAll()
    }

    /** Flips listing files the app cannot open and re-lists every open folder. */
    fun setShowUnsupported(show: Boolean) {
        if (show == preferences.showUnsupported) return
        applyHomePreferences(preferences.copy(showUnsupported = show))
        relistAll()
    }

    private fun listedFile(name: String): Boolean = preferences.showUnsupported || com.xnotes.core.util.ReaderKind.isListed(name)

    /** Lists folders, documents and reader files under [parentDocId] within tree [treeUri]; IO, call off-thread. */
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
                        // The colour sidecar is captured (read below) but never listed, whatever the dot setting.
                        if (name == SIDECAR_DIR) { sidecarDocId = id; continue }
                        if (hiddenByDot(name)) continue
                    } else if (!listedFile(name) || hiddenByDot(name)) {
                        continue
                    }
                    if (hiddenByUser("${tree.authority}|$id")) continue
                    val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    val size = if (!c.isNull(3)) c.getLong(3) else 0L
                    val modified = if (!c.isNull(4)) c.getLong(4) else 0L
                    out.add(BrowseEntry(name, docUri, isDir, size, modified, parentDocId = parentDocId))
                }
            }
        }
        val colors = sidecarDocId?.let { readSidecarColors(tree, it) }.orEmpty()
        val descriptions = sidecarDocId?.let { readSidecarDescriptions(tree, it) }.orEmpty()
        // SAF reports no creation time, so an item seen for the first time is stamped with the earlier of
        // now and its modified time: nothing was created after its last edit, and a fresh item gets now.
        val now = System.currentTimeMillis()
        createdStore.stampMissing(out.associate { documentKey(it.documentUri) to (com.xnotes.core.util.DocKeys.inferCreated(now, it.modified) ?: now) })
        val withCreated = out.map {
            it.copy(created = createdStore.get(documentKey(it.documentUri)) ?: now, color = colors[it.name], description = descriptions[it.name])
        }
        val result = withCreated.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending) { it.created })
        browseCache["$treeUri|$parentDocId"] = result
        return result
    }

    // --- per-folder colour sidecar (a hidden ".xnote/colors.json" beside the items it colours) ---

    /** Doc id of the child named [name] under [parentDocId] (a dir when [dir], else a file), or null. */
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

    /** Reads the colour map (item name -> colour) from sidecar dir [sidecarDocId]. Forgiving. */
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

    /** Overwrites sidecar dir [sidecarDocId]'s colors.json with [map], creating the file if needed. */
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

    /** Sets (or clears, when [color] is null) the explorer colour for [itemName] in folder [parentDocId];
     *  persisted to that folder's hidden ".xnote/colors.json". IO, call off-thread. */
    fun setItemColor(treeUri: String, parentDocId: String, itemName: String, color: Rgba?): Boolean =
        setItemColors(treeUri, parentDocId, mapOf(itemName to color))

    /** Applies [changes] (item name to colour, null clears it) to [parentDocId]'s sidecar in one read and one write. IO. */
    fun setItemColors(treeUri: String, parentDocId: String, changes: Map<String, Rgba?>): Boolean = runCatching {
        if (changes.isEmpty()) return@runCatching true
        val tree = android.net.Uri.parse(treeUri)
        val sidecarId = sidecarDir(tree, parentDocId, create = changes.values.any { it != null })
            ?: return@runCatching true // nothing stored, nothing to clear
        val map = readSidecarColors(tree, sidecarId).toMutableMap()
        for ((name, c) in changes) if (c == null) map.remove(name) else map[name] = c
        writeSidecarColors(tree, sidecarId, map).also { loadPinColors() }
    }.getOrDefault(false)

    /** Reads the description map (item name -> text) from sidecar dir [sidecarDocId]. Forgiving. */
    private fun readSidecarDescriptions(tree: android.net.Uri, sidecarDocId: String): Map<String, String> {
        val fileId = findChildDocId(tree, sidecarDocId, DESCRIPTIONS_FILE, dir = false) ?: return emptyMap()
        val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        return runCatching {
            val text = appContext.contentResolver.openInputStream(fileUri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return emptyMap()
            val obj = org.json.JSONObject(text).optJSONObject("descriptions") ?: return emptyMap()
            obj.keys().asSequence().associateWith { obj.optString(it) }.filterValues { it.isNotBlank() }
        }.getOrDefault(emptyMap())
    }

    /** Applies [changes] (item name to description, null or blank clears it) to [parentDocId]'s sidecar. IO. */
    fun setItemDescriptions(treeUri: String, parentDocId: String, changes: Map<String, String?>): Boolean = runCatching {
        if (changes.isEmpty()) return@runCatching true
        val tree = android.net.Uri.parse(treeUri)
        val sidecarId = sidecarDir(tree, parentDocId, create = changes.values.any { !it.isNullOrBlank() })
            ?: return@runCatching true
        val map = readSidecarDescriptions(tree, sidecarId).toMutableMap()
        for ((name, d) in changes) if (d.isNullOrBlank()) map.remove(name) else map[name] = d.trim()
        writeSidecarJson(tree, sidecarId, DESCRIPTIONS_FILE, org.json.JSONObject().put("version", 1).put("descriptions", org.json.JSONObject(map as Map<*, *>)))
    }.getOrDefault(false)

    /** Carries a description across a rename: moves key [oldName] -> [newName] in [parentDocId]'s sidecar. IO. */
    fun moveItemDescription(treeUri: String, parentDocId: String, oldName: String, newName: String, description: String): Boolean =
        setItemDescriptions(treeUri, parentDocId, mapOf(oldName to null, newName to description))

    /** Doc id of [parentDocId]'s hidden sidecar dir, made on demand when [create]; null when absent or on failure. */
    private fun sidecarDir(tree: android.net.Uri, parentDocId: String, create: Boolean): String? {
        findChildDocId(tree, parentDocId, SIDECAR_DIR, dir = true)?.let { return it }
        if (!create) return null
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId)
        val made = android.provider.DocumentsContract.createDocument(
            appContext.contentResolver, parent, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, SIDECAR_DIR,
        ) ?: return null
        return android.provider.DocumentsContract.getDocumentId(made)
    }

    // --- notes pinned to the top of the top folder, kept in its sidecar so they sync with the notes ---

    /** The notes pinned to the top of the explorer's top folder, as their paths under it, oldest pin first. */
    var notePins by mutableStateOf<List<String>>(emptyList())
        private set

    /** Re-reads [notePins] for the current root, which another device may have changed. IO. */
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

    /** Where the document at [uri] lies under the top folder [root], as a pin names it; null outside it. */
    private fun pinPath(root: String, uri: String): String? = runCatching {
        val rootId = browseRootDocId(root)
        val id = browseDocId(uri)
        id.removePrefix("$rootId/").takeIf { id.startsWith("$rootId/") && it.isNotEmpty() }
    }.getOrNull()

    fun isNotePinned(uri: String): Boolean = browseRoot?.let { pinPath(it, uri) }?.let { it in notePins } == true

    /** What sync recorded about the conflict copy at [uri]; null when it recorded nothing (an older copy). IO. */
    fun syncConflictRecord(uri: String): com.xnotes.sync.SyncConflict.Record? = runCatching {
        val root = browseRoot ?: return null
        val path = pinPath(root, uri) ?: return null
        val tree = android.net.Uri.parse(root)
        val sidecarId = sidecarDir(tree, browseRootDocId(root), create = false) ?: return null
        val name = com.xnotes.sync.SyncConflict.RECORDS_PATH.substringAfterLast('/')
        val fileId = findChildDocId(tree, sidecarId, name, dir = false) ?: return null
        val text = appContext.contentResolver.openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, fileId))
            ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return null
        com.xnotes.sync.SyncConflict.recordOf(text, path)
    }.getOrNull()

    /** Pin the note at [uri] to the top of the top folder, or unpin it. IO. */
    fun setNotePinned(uri: String, pin: Boolean): Boolean {
        val root = browseRoot ?: return false
        val path = pinPath(root, uri) ?: return false
        return writeNotePins(root, readNotePins(root).filter { it != path } + listOfNotNull(path.takeIf { pin }))
    }

    /** Keep the pins on what went from [fromUri] to [toUri], a note or a folder and all in it; one moved into the sidecar (Trash) loses its pin. IO. */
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

    /** The pinned notes and canvases as the explorer lists them, dropping pins whose file is gone. IO. */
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

    /** Re-reads [colorNames] for the current root, which another device may have changed. IO. */
    fun loadColorNames() {
        val root = browseRoot ?: run { colorNames = emptyMap(); return }
        val tree = android.net.Uri.parse(root)
        colorNames = runCatching {
            sidecarDir(tree, browseRootDocId(root), create = false)?.let { readColorNames(tree, it) }
        }.getOrNull().orEmpty()
    }

    /** Names [color] for the whole folder tree; a blank [name] forgets it. IO. */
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

    /** Overwrites [fileName] in sidecar dir [sidecarDocId] with [obj], creating the file if needed. */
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

    /** Every folder and note in the tree carrying [color], in the explorer's sort order. One query per folder; IO. */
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
        return out.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending) { it.created })
    }

    /** Carries a colour across a rename: moves key [oldName] -> [newName] in [parentDocId]'s sidecar. */
    fun moveItemColor(treeUri: String, parentDocId: String, oldName: String, newName: String): Boolean = runCatching {
        val tree = android.net.Uri.parse(treeUri)
        val sidecarId = findChildDocId(tree, parentDocId, SIDECAR_DIR, dir = true) ?: return@runCatching true
        val map = readSidecarColors(tree, sidecarId).toMutableMap()
        val c = map.remove(oldName) ?: return@runCatching true
        map[newName] = c
        writeSidecarColors(tree, sidecarId, map)
    }.getOrDefault(false)

    /** The page count and PDF flag [entry]'s tile shows, if they're known for the file as it is now. Instant. */
    fun cachedMeta(entry: BrowseEntry): com.xnotes.platform.DocMetaStore.Meta? =
        docMeta.get(documentKey(entry.documentUri), entry.modified)

    /** [cachedMeta], reading the file's manifest when the cache has nothing current, and taking the created time it records; null for folders. IO. */
    fun docMetaFor(entry: BrowseEntry): com.xnotes.platform.DocMetaStore.Meta? {
        if (entry.isDir) return null
        val kind = DocumentKind.ofName(entry.name) ?: return null
        val key = documentKey(entry.documentUri)
        docMeta.get(key, entry.modified)?.let { return it }
        val meta = when (kind) {
            DocumentKind.CANVAS -> {
                val peek = peekFile(entry.documentUri, { canvasCodec.peek(it) }, { canvasCodec.peek(it) }) ?: return null
                peek.created?.let { createdStore.put(key, it) }
                // A canvas has no pages or PDF; the entry just marks it read at this modified time.
                com.xnotes.platform.DocMetaStore.Meta(0, false, entry.modified)
            }
            DocumentKind.PDF -> {
                // The note inside says how many pages; a PDF without one is asked, else counted when its tile is drawn.
                val uri = android.net.Uri.parse(entry.documentUri)
                val peek = runCatching { withNoteInside(uri) { codec.peek(it) } }.getOrNull()
                peek?.created?.let { createdStore.put(key, it) }
                com.xnotes.platform.DocMetaStore.Meta(peek?.pages ?: plainPdfPages(uri) ?: 0, false, entry.modified)
            }
            DocumentKind.NOTE -> {
                val peek = peekFile(entry.documentUri, { codec.peek(it) }, { codec.peek(it) }) ?: return null
                peek.created?.let { createdStore.put(key, it) }
                com.xnotes.platform.DocMetaStore.Meta(peek.pages, peek.hasPdf, entry.modified)
            }
        }
        return meta.also { docMeta.put(key, it) }
    }

    /** How many pages the PDF at [uri] has, read from its header without loading it; null when it can't be opened. IO. */
    private fun plainPdfPages(uri: android.net.Uri): Int? = runCatching {
        appContext.contentResolver.openFileDescriptor(uri, "r")?.let { pfd -> android.graphics.pdf.PdfRenderer(pfd).use { it.pageCount } }
    }.getOrNull()?.takeIf { it > 0 }

    /** Record how many pages [doc] has, just read from the PDF at [uri] as it was at [modified]: a PDF without a note inside is only counted by opening it. */
    private fun countPages(uri: String, doc: Document, modified: Long) {
        docMeta.put(documentKey(uri), com.xnotes.platform.DocMetaStore.Meta(doc.pages.size, false, modified))
        pageCountVersion++
    }

    /** [entry]'s created time as known now, which its file's own record, read after the listing, may have replaced. Instant. */
    fun createdOf(entry: BrowseEntry): Long = createdStore.get(documentKey(entry.documentUri)) ?: entry.created

    /** Whether a note annotates a PDF, from whatever was last read of it, however old. */
    fun knownPdf(entry: BrowseEntry): Boolean = docMeta.latest(documentKey(entry.documentUri))?.pdf == true

    private fun <T> peekFile(uri: String, viaChannel: (java.nio.channels.FileChannel) -> T?, viaStream: (java.io.InputStream) -> T?): T? {
        val u = android.net.Uri.parse(uri)
        runCatching {
            appContext.contentResolver.openFileDescriptor(u, "r")?.use { pfd -> viaChannel(java.io.FileInputStream(pfd.fileDescriptor).channel) }
        }.getOrNull()?.let { return it }
        return runCatching { appContext.contentResolver.openInputStream(u)?.use { viaStream(it) } }.getOrNull()
    }

    private val folderCounts = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()

    /** How many notes, canvases and folders [folder] holds, as the explorer would list them. IO, cached by the folder's mtime. */
    fun folderItemCount(treeUri: String, folder: BrowseEntry): Int {
        folderCounts[folder.documentUri]?.takeIf { it.first == folder.modified && folder.modified > 0 }?.let { return it.second }
        val tree = android.net.Uri.parse(treeUri)
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, browseDocId(folder.documentUri))
        var n = 0
        runCatching {
            appContext.contentResolver.query(
                childrenUri,
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val isDir = c.getString(1) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                    if (hiddenByUser("${tree.authority}|${c.getString(2)}")) continue
                    if (name != SIDECAR_DIR && !hiddenByDot(name) && (isDir || listedFile(name))) n++
                }
            }
        }
        folderCounts[folder.documentUri] = folder.modified to n
        return n
    }

    /** Last-listed children for a folder, to seed the explorer instantly before the refresh. */
    fun cachedChildren(treeUri: String, parentDocId: String): List<BrowseEntry>? = browseCache["$treeUri|$parentDocId"]

    /**
     * Recursively finds notes at or below [startDocId] in tree [treeUri] whose name (sans `.xnote`)
     * contains [query], case-insensitively. Folders are descended into but not themselves returned;
     * results follow the explorer's chosen sort order. Does one provider query per folder, so it's IO
     * and can be slow on deep trees — call off-thread (and debounce the keystrokes that drive it).
     */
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
        return out.sortedWith(explorerComparator(explorerView.sortKey, explorerView.descending) { it.created })
    }

    // --- Trash (a hidden folder in the top folder's sidecar, so it travels with the notes) ---

    /** The Trash folder under [treeUri]'s top folder, made on demand when [create]; null when there is none. */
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

    /** The folder names from the top folder down to [folderDocId], or null when the provider can't say. IO. */
    private fun namesTo(treeUri: String, folderDocId: String): List<String>? {
        if (folderDocId == browseRootDocId(treeUri)) return emptyList()
        val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), folderDocId).toString()
        return folderChain(treeUri, uri)?.map { it.second }
    }

    /** (id, name, is a folder) for each child of [docId]. */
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

    /**
     * Moves [entries] into Trash, each into a folder of its own with a note of where it was, when and in what
     * colour. Returns what went in, for an undo, and what couldn't (a provider that can't move, say). IO.
     */
    fun trashEntries(treeUri: String, entries: List<BrowseEntry>): Pair<List<TrashItem>, List<BrowseEntry>> {
        val tree = android.net.Uri.parse(treeUri)
        val resolver = appContext.contentResolver
        val trash = runCatching { trashDir(treeUri, create = true) }.getOrNull() ?: return emptyList<TrashItem>() to entries
        val trashed = ArrayList<TrashItem>()
        val failed = ArrayList<BrowseEntry>()
        val cleared = HashMap<String, HashMap<String, Rgba?>>()
        val clearedText = HashMap<String, HashMap<String, String?>>()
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
                    .apply { e.description?.let { put("description", it) } }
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
                if (e.description != null) clearedText.getOrPut(e.parentDocId) { HashMap() }[e.name] = null
            }
        }
        for ((parent, changes) in cleared) setItemColors(treeUri, parent, changes)
        for ((parent, changes) in clearedText) setItemDescriptions(treeUri, parent, changes)
        refreshTrashCount(treeUri)
        return trashed to failed
    }

    /** What waits in Trash, newest first. A wrapper whose item has gone is cleared away. IO. */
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
                description = info?.optString("description")?.ifBlank { null },
            )
            out.add(TrashItem(wrapperId, entry, path, deleted))
        }
        trashCount = out.size
        return out.sortedByDescending { it.deleted }
    }

    /** Recount Trash for the sidebar. IO. */
    fun refreshTrashCount(treeUri: String) {
        val trash = trashDir(treeUri, create = false)
        trashCount = if (trash == null) 0 else childRows(android.net.Uri.parse(treeUri), trash).count { it.third }
    }

    /**
     * Puts [item] back in the folder it came from, or in the top folder when that one is gone, under a free
     * name if its own is taken there, colour code and all. IO.
     */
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
        item.entry.description?.let { setItemDescriptions(treeUri, dest, mapOf(name to it)) }
        runCatching { android.provider.DocumentsContract.deleteDocument(resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, item.wrapperDocId)) }
        refreshTrashCount(treeUri)
        true
    }.getOrDefault(false)

    /** "Name (2).xnote": [name] made free among [taken] (lowercased). */
    private fun freeName(name: String, taken: Set<String>, splitExtension: Boolean): String {
        val dot = if (splitExtension) name.lastIndexOf('.') else -1
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        var candidate = "$stem ($n)$ext"
        while (candidate.lowercase() in taken) candidate = "$stem (${++n})$ext"
        return candidate
    }

    /** Takes [items] back out of Trash, off the screen that trashed them, and has the explorer list again. */
    fun undoTrash(treeUri: String, items: List<TrashItem>) {
        autosaveScope.launch {
            withContext(Dispatchers.IO) { items.forEach { restoreTrash(treeUri, it) } }
            treeVersion++
        }
    }

    /** Deletes [item] for good. IO. */
    fun deleteTrash(treeUri: String, item: TrashItem, recount: Boolean = true): Boolean = runCatching {
        val wrapper = android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(treeUri), item.wrapperDocId)
        val ok = android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, wrapper)
        if (ok) purgeDeleted(item.entry.documentUri)
        if (recount) refreshTrashCount(treeUri)
        ok
    }.getOrDefault(false)

    /** Deletes everything in Trash for good; returns how many items went. IO. */
    fun emptyTrash(treeUri: String): Int {
        val gone = listTrash(treeUri).count { deleteTrash(treeUri, it, recount = false) }
        refreshTrashCount(treeUri)
        return gone
    }

    /** Deletes for good whatever has waited in Trash longer than [days]; nothing when Trash keeps things until emptied. IO. */
    fun purgeExpiredTrash(treeUri: String, days: Int) {
        if (days <= 0) { refreshTrashCount(treeUri); return }
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        listTrash(treeUri).filter { it.deleted in 1 until cutoff }.forEach { deleteTrash(treeUri, it, recount = false) }
        refreshTrashCount(treeUri)
    }

    /** Every note and canvas in [startDocId], and in its subfolders too when [recursive]. One query per folder; IO. */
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

    /**
     * The file an Obsidian [[link]] points at: [target] by name (a bare name also matches "name.md"), nearest the
     * top folder first, since links name files, not paths. Null when nothing matches. IO.
     */
    fun findLinkedFile(treeUri: String, target: String): BrowseEntry? {
        val base = target.substringAfterLast('/').trim().lowercase()
        if (base.isEmpty()) return null
        val wanted = setOf(base, "$base.md")
        val seen = HashSet<String>()
        val queue = ArrayDeque<String>().apply { addLast(browseRootDocId(treeUri)) }
        while (queue.isNotEmpty()) {
            val docId = queue.removeFirst()
            if (!seen.add(docId)) continue
            val children = browseChildren(treeUri, docId)
            children.firstOrNull { !it.isDir && it.name.lowercase() in wanted }?.let { return it }
            children.filter { it.isDir }.forEach { queue.addLast(browseDocId(it.documentUri)) }
        }
        return null
    }

    /** Whether two uris name the same document, however each was reached. */
    fun isSameDocument(a: String, b: String): Boolean = documentKey(a) == documentKey(b)

    /** Warm the backstage caches off-thread (after launch) so its first open paints instantly. */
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

    // --- per-file actions in the explorer (operate on a stored note URI, not the open document) ---

    /** Streams a stored note's raw bytes to [out] (share-as-.xnote / save-a-copy). */
    fun copyFileTo(srcUri: String, out: OutputStream) {
        appContext.contentResolver.openInputStream(android.net.Uri.parse(srcUri))?.use { it.copyTo(out) }
    }

    /**
     * Loads the document at [srcUri] and writes it flattened to a PDF in [out] (share-as-PDF /
     * export). Dispatches on the stored file's kind, because a canvas is a different bundle read by a
     * different codec and flattened by a different exporter. The decision lives here rather than at
     * the call sites so neither of them can forget it and export an `.xcanvas` as a paged note.
     */
    fun exportFileToPdf(
        srcUri: String,
        out: OutputStream,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ) {
        val name = queryDisplayName(android.net.Uri.parse(srcUri)).orEmpty()
        val title = com.xnotes.core.util.Paths.stem(name)
        if (com.xnotes.core.util.DocumentKind.ofName(name) == com.xnotes.core.util.DocumentKind.CANVAS) {
            exportCanvasFileToPdf(srcUri, out, onProgress, isCancelled, title)
            return
        }
        // A PDF nothing has been written on is its own export.
        if (com.xnotes.core.util.DocumentKind.ofName(name) == com.xnotes.core.util.DocumentKind.PDF && !holdsNote(srcUri)) {
            onProgress(0, 1)
            copyFileTo(srcUri, out)
            onProgress(1, 1)
            return
        }
        val doc = readStoredNote(srcUri, name) ?: return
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
                expand = settings.prefs.pdfIncludeExpand,
            )
        } finally {
            src?.close()
            doc.pdfFile?.delete() // transient doc loaded just for export; drop its extracts
            deleteImageTemps(doc)
        }
    }

    /**
     * The canvas half of [exportFileToPdf]: one page cut to the drawing. The paper is the canvas's own
     * colour where it set one, else the theme's, which is what the explorer tile and the live canvas
     * both show.
     */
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

    /**
     * Exports explorer picks under [treeUri] as PDFs into [dest], a file the user just created: a [lonePdf] as itself, else a
     * zip of every document the picks hold. A cancel, from the dialog or the caller's scope going away, discards [dest].
     */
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

    /** Stops the running batch export (the dialog's Cancel); it cleans up behind the dialog, which goes at once. */
    fun cancelBatchExport() {
        val cancel = batchCancel ?: run { batchExport = null; return }
        synchronized(cancel) {
            cancel.set(true)
            batchExport = null
        }
    }

    /** [e] as a batch export sees it: a folder carries everything under it, as the explorer lists it. IO. */
    private fun exportNode(treeUri: String, e: BrowseEntry, stop: () -> Boolean, seen: MutableSet<String> = HashSet()): com.xnotes.core.util.ExportZip.Node {
        val key = documentKey(e.documentUri)
        val children = if (e.isDir && seen.add(key) && !stop()) {
            runCatching { browseChildren(treeUri, browseDocId(e.documentUri)) }.getOrDefault(emptyList())
                .filter { it.isDir || !com.xnotes.core.util.ReaderKind.isUnsupported(it.name) } // nothing to print them with
                .map { exportNode(treeUri, it, stop, seen) }
        } else {
            emptyList()
        }
        return com.xnotes.core.util.ExportZip.Node(e.name, key, e.documentUri, e.isDir, children)
    }

    /** The file a batch export was asked to fill; deleted when the export doesn't keep it, or at least emptied. IO. */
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
        AudioRecording.stopFor(this) // closing the note places its recording
        AudioPlayback.closeFor(this)
        endReadOnly()
        saveViewState() // remember the outgoing folder note's view before switching away
        flowText.endSession() // flushes the typing burst so the autosave below carries it
        flushAutosave() // save the outgoing note if it was autosaving to the folder
        autosaveUri = null
        if (state.document.path != doc.path) releaseOpenPdf() // its export starts once that save has landed
        // File readouts belong to the outgoing note; a file-backed open re-sets them after the swap.
        state.lastOpenCompacted = doc.compactedOnLoad
        state.openFileBytes = -1L
        state.lastSaveBytes = -1L
        controller.commitTextEdit()
        controller.clearSelection()
        controller.resetGestureState() // drop the outgoing note's fling/elastic so it can't bleed in
        clearPageSelection()
        state.document = doc
        shownUri = doc.path
        rebuildPdfSource()
        adoptOpenPdf(doc) // outgoing note's PDF source is now closed; delete its temp file
        history.clear()
        state.invalidateAllCaches()
        state.relayout()
        installInitialView(doc.path) // this note's remembered view, or fit width — never the last note's
        refreshContent()
        view.requestRender()
        recoverRecordings(fromSession = false)
    }

    // --- tools & colour ---

    fun selectTool(t: Tool) {
        // The markup tool marks a PDF's text: a note without one gets Pan, and the next with one gets it back.
        markupResting = t == Tool.MARKUP && !hasPdf
        val armed = if (markupResting) Tool.PAN else t
        controller.setTool(armed)
        tool = armed
    }


    /** Run the action a two/three-finger tap or stylus double-tap is mapped to; "none" does nothing. */
    private fun dispatchTapGesture(action: String) = when {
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

    /** Arm [target], or if it is already armed, return to the previous tool (no-op if none yet). */
    private fun toggleTool(target: Tool) {
        if (controller.tool == target) controller.previousTool?.let { selectTool(it) }
        else selectTool(target)
    }

    /** Switch to the single previous tool; no-op on a fresh launch with no previous tool. */
    private fun toggleToPreviousTool() {
        controller.previousTool?.let { selectTool(it) }
    }

    /** Show the light or the dark appearance's swatches; the armed slot stays, so the ink becomes its partner. */
    private fun useSwatchesFor(dark: Boolean) {
        if (dark == swatchesDark) return
        otherSwatches = toolbarColors.also { toolbarColors = otherSwatches }
        swatchesDark = dark
        controller.inkColor = toolbarInk()
        infiniteOrNull?.adoptSwatches(toolbarColors)
    }

    /** The colour selected on the toolbar, which typed and pasted ==text== highlights in. */
    private fun toolbarInk(): Rgba = toolbarColors[activeColorIndex.coerceIn(0, toolbarColors.lastIndex)]

    fun pickColor(index: Int) {
        activeColorIndex = index
        // pickInk also recolours the active text box (editing or selected), so the 5 toolbar
        // swatches double as the text colour control.
        controller.pickInk(toolbarColors[index.coerceIn(0, toolbarColors.lastIndex)])
        refreshTextBar()
    }

    /** Live swatch recolour while the picker is open: applies to the canvas but does *not* yet
     *  commit to recents (a spectrum drag fires this on every sample and would flood the list). */
    override fun setSwatchColor(index: Int, color: Rgba) {
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        pickColor(index)
    }

    /** Recolour a swatch from a fill row's picker without arming it; the ink follows when it is the active one. */
    override fun recolorSwatch(index: Int, color: Rgba) {
        if (index !in toolbarColors.indices) return
        toolbarColors = toolbarColors.toMutableList().also { it[index] = color }
        if (index == activeColorIndex) controller.inkColor = color
    }

    override val hostToolbarColorCount: Int get() = toolbarColorCount

    /** Commit the swatch's current colour to the recent-colours list — called once the picker closes. */
    override fun rememberSwatchColor(index: Int) {
        toolbarColors.getOrNull(index)?.let { settings = settings.rememberColor(it) }
    }

    // --- colour drop ---

    /** The selection as the drag began, by page: a drop on it recolours it whole rather than one item. */
    private var dropSelection: Map<Int, List<CanvasItem>> = emptyMap()

    private val colorDropper = ColorDropper(object : DropSurface {
        override fun beginDrop() {
            // A selection stays out through the drag: the swatch travels from the bar, the canvas is
            // never touched, and dropping the colour back on the selection recolours all of it.
            dropSelection = controller.selectionByPage()
            if (dropSelection.isEmpty()) return controller.escape()
            controller.flowText?.endSession()
            controller.commitTextEdit()
        }

        override fun spotAt(view: Pt): DropSpot? {
            if (view.x < 0.0 || view.y < 0.0 || view.x >= state.viewportW || view.y >= state.viewportH) return null
            val content = state.viewportToContent(view)
            val pi = state.drawablePageRange().firstOrNull { state.pageRects.getOrNull(it)?.contains(content) == true } ?: return null
            val page = state.document.pages[pi]
            val grid = FillGrid.fitting(state.footprint(page), DROP_CELLS_PER_PX, DROP_CELL_BUDGET)
            val reach = DROP_REACH_DP * state.devicePxPerDp / state.zoom
            val at = state.toPageSpace(pi, content)
            // The drop decides over the drawing's ink; a PDF page's text markups paint under it, so
            // the topmost one under the point is the fallback a drop finds when nothing drawn is
            // there. Their quads live in points; the test and its reach are folded into that space.
            val ptPerPx = 72.0 / state.document.dpi
            // Markups lie on the page as it was before room was inserted, and room holds none.
            val source = page.sourcePoint(at)
            val markup = if (source == null || page.markups.isEmpty()) null
            else MarkupPainter.markupAt(page.markups, source.x * ptPerPx, source.y * ptPerPx, reach * ptPerPx)
            return DropSpot(
                frame = pi,
                key = page,
                at = at,
                items = page.items.toList(),
                grid = grid,
                reach = reach,
                smallHole = (dropSmallHolePx() / state.zoom * grid.scale).toInt(),
                selection = dropSelection[pi]?.let(::boundsOf),
                markup = markup,
                markupBox = markup?.let { m ->
                    MarkupPainter.bounds(page.displayMarkup(m, 1.0 / ptPerPx))?.let { b ->
                        Rect.ltrb(b.left / ptPerPx, b.top / ptPerPx, b.right / ptPerPx, b.bottom / ptPerPx)
                    }
                },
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

    /** A closed bit this wide on screen, in px, fills along with the area round it. */
    private fun dropSmallHolePx(): Double = DROP_SMALL_HOLE_MM / 25.4 * appContext.resources.displayMetrics.xdpi

    /** Carry out a colour drop on page [spot]'s frame as one undo step, or say why nothing happened. */
    private fun applyColorDrop(spot: DropSpot, action: DropAction, color: Rgba) {
        val page = state.document.pages.getOrNull(spot.frame)?.takeIf { it === spot.key } ?: return
        fun onPage(item: CanvasItem) = page.items.any { it === item }
        // Nothing drawn to take the colour and the point sits on a PDF text markup: recolour it
        // the way its menu does: one undo step, the page's background rebaked after.
        if (action === DropAction.RecolourMarkup) {
            val m = spot.markup?.takeIf { mark -> page.markups.any { it === mark } } ?: return
            applyMarkupEdit(ReplaceMarkup(page, m, m.copy(color = color.withAlpha(255), modified = System.currentTimeMillis())))
            return
        }
        // A drop on the selection recolours what is still selected on this page, as one undo step.
        val live = controller.selectedItems()
        val selected = dropSelection[spot.frame].orEmpty().filter { item -> onPage(item) && live.any { it === item } }
        val onSelection = boundsOf(selected)?.outset(spot.reach)?.contains(spot.at) == true
        val command: Command = if (onSelection) {
            val entries = selected.mapNotNull { item -> DrawStyle.of(item)?.let { RestyleItems.Entry(item, it, it.copy(color = color)) } }
            RestyleItems(entries.ifEmpty { return })
        } else when (action) {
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
            // Ruled earlier, before this when: the point sat on a markup and its colour is done.
            DropAction.RecolourMarkup -> return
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

    /** The live config for a stroke tool (read by its config popup). */
    override fun toolConfig(tool: Tool): com.xnotes.core.tools.ToolConfig = controller.configFor(tool)

    override var snapHeldToShapes: Boolean
        get() = settings.prefs.detectShapes
        set(v) {
            // The canvas reports its own switch back here; once the prefs agree there is nothing left to do.
            if (v == settings.prefs.detectShapes) return
            settings = settings.copy(prefs = settings.prefs.copy(detectShapes = v))
            controller.detectShapes = v
            infiniteOrNull?.snapHeldToShapes = v
            settingsRepo.save(settings)
        }

    override val hostShapeConfig: ShapeConfig get() = shapeConfig
    override val hostToolbarColors: List<Rgba> get() = toolbarColors
    override val hostActiveColorIndex: Int get() = activeColorIndex
    override val hostRecentColors: List<Rgba> get() = recentColors
    override val hostHasPdf: Boolean get() = hasPdf
    override val hostPaperColor: Rgba
        get() {
            val page = currentPage ?: return state.palette.paper
            val paper = state.paperColor(page)
            // A PDF page shows its paper through the View menu's filter, an invert turning white dark.
            // With a page colour of its own, its white shows as that colour.
            val filter = if (page.pdfPage != null && state.effectivePageColor(page) == null) pdfPageFilter().pageMatrix else null
            return filter?.let { com.xnotes.canvas.PdfColorFilter.apply(it, paper) } ?: paper
        }
    override val hostZoom: Double get() = state.zoom
    override val hostIsPaged: Boolean get() = true

    override val hostHiddenShapes: Set<String> get() = settings.prefs.hiddenShapes
    override val hostShapeOrder: List<String> get() = settings.prefs.shapeOrder

    override val hostZoomLocked: Boolean get() = zoomLocked
    override fun toggleHostZoomLock() = toggleZoomLock()

    override fun updateToolConfig(tool: Tool, config: com.xnotes.core.tools.ToolConfig) {
        controller.setToolConfig(tool, config.copy(rgba = controller.inkColor))
    }

    /** The colours a picker offers as recent: the ones used, then the toolbar's own. */
    val recentColors: List<Rgba> get() = recentsWith(settings.recentColors, toolbarColors)

    // --- history ---

    fun undo() {
        flowText.flushBurst() // the open typing burst is the first thing Ctrl+Z takes back
        if (controller.isEditingLabel) controller.commitTextEdit() // and so is a label being typed
        val command = history.nextUndo
        val pagesBefore = state.document.pages.toList()
        val viewed = viewedPage()
        val was = touchedRegions(command)
        history.undo()
        bakeMarkups(command)
        afterHistory(pagesBefore, viewed, regions = spanning(was, touchedRegions(command)), reshaped = command?.reshaped().orEmpty())
    }

    fun redo() {
        flowText.flushBurst()
        if (controller.isEditingLabel) controller.commitTextEdit()
        val command = history.nextRedo
        val pagesBefore = state.document.pages.toList()
        val viewed = viewedPage()
        val was = touchedRegions(command)
        history.redo()
        bakeMarkups(command)
        afterHistory(pagesBefore, viewed, regions = spanning(was, touchedRegions(command)), reshaped = command?.reshaped().orEmpty())
    }

    /** Applies a markup edit (built, not yet applied) as one undo step. */
    fun applyMarkupEdit(command: Command) {
        command.redo()
        history.push(command)
        bakeMarkups(command)
        state.document.dirty = true
        refreshContent()
        view.requestRender()
    }

    /** Paints afresh the backgrounds of the pages [command]'s markups lie on; the overlay shows new ones meanwhile. */
    private fun bakeMarkups(command: Command?) {
        val touched = command?.touchedMarkups().orEmpty()
        for (page in touched.map { it.first }.distinct()) {
            val now = page.markups
            val added = touched.filter { (p, m) -> p === page && now.any { it === m } }.map { it.second }
            state.rebakeBackground(page, added)
        }
    }

    /**
     * Where [command]'s items sit right now, page-local. Read on both sides of an undo/redo so an
     * item that moved, resized or reflowed is repaired where it was *and* where it landed; null
     * (the command can't say) asks for the old full repaint of every cached page.
     */
    private fun touchedRegions(command: Command?): List<Pair<Page, Rect>>? {
        if (command == null) return emptyList()
        return command.touched(itemPageLocator())?.map { (page, item) -> page to item.paintBounds() }
    }

    private fun spanning(
        before: List<Pair<Page, Rect>>?,
        after: List<Pair<Page, Rect>>?,
    ): List<Pair<Page, Rect>>? = if (before == null || after == null) null else before + after

    /**
     * Finds the page an item sits on, for commands that hold items but not pages. The index is built
     * on first use and only then: most commands carry their own page and never ask.
     */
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
        if (regions == null) state.refreshAllInk() else state.repairInkRegions(regions)
        controller.dropTypingIfGone() // undo took the box being typed in off its page
        if (flowText.active) flowInput.reconcile() // undone/redone text must reach the IME mirror
        state.document.dirty = true
        state.clampScroll()
        refreshContent()
        view.requestRender()
    }

    // --- view ---

    private fun afterView() {
        refreshView()
        view.requestRender()
    }

    fun zoomIn() { state.zoomByStep(true); afterView() }
    fun zoomOut() { state.zoomByStep(false); afterView() }
    fun fitWidth() { state.fitWidth(); afterView() }
    fun fitHeight() { state.fitHeight(); afterView() }
    fun fitPage() { state.fitPage(); afterView() }
    fun prevPage() = turnTo(state.prevPageIndex(state.currentPageIndex()))
    fun nextPage() = turnTo(state.nextPageIndex(state.currentPageIndex()))

    /** Page-nav stepping: a paginated view turns (sliding when set to), a scrolling one jumps. */
    private fun turnTo(index: Int) {
        if (state.verticalScroll) state.goToPage(index) else controller.turnToRow(state.rowIndexOf(index))
        afterView()
    }
    fun goToPage(index: Int) { state.goToPage(index); afterView() }

    fun toggleZoomLock() {
        zoomLocked = !zoomLocked
        state.zoomLocked = zoomLocked
    }

    fun setZoom(scale: Float) {
        if (zoomLocked) return
        state.setZoomAnchored(state.clearCenter(), scale.toDouble())
        afterView()
    }

    /** Saved zooms, ascending. Settings rather than note state, so every note offers the same ones. */
    val favoriteZooms: List<Float>
        get() { sharedFavoriteZooms.value; return settings.favoriteZooms }

    val showZoomBar: Boolean
        get() { prefsVersion; return preferences.showZoomBar }

    fun setShowZoomBar(on: Boolean) = applyHomePreferences(preferences.copy(showZoomBar = on))

    /** Whether PDF exports keep the room pages are expanded by, for every note. */
    val pdfIncludeExpand: Boolean
        get() { prefsVersion; return preferences.pdfIncludeExpand }

    fun setPdfIncludeExpand(on: Boolean) = applyHomePreferences(preferences.copy(pdfIncludeExpand = on))

    /** Saved tools, shared by every note and canvas. */
    val pencilcase: List<com.xnotes.core.tools.PencilcaseItem>
        get() { sharedPencilcase.value; return settings.pencilcase }

    val showPencilcase: Boolean
        get() { prefsVersion; return preferences.showPencilcase }

    fun setShowPencilcase(on: Boolean) = applyHomePreferences(preferences.copy(showPencilcase = on))

    val pencilcaseWidthMark: String
        get() { prefsVersion; return preferences.pencilcaseWidthMark }

    fun setPencilcaseWidthMark(mark: String) = applyHomePreferences(preferences.copy(pencilcaseWidthMark = mark))

    fun clearPencilcase() = setPencilcase(emptyList())

    /** Save [item] at the end of the pencilcase; one already in it is not saved twice. */
    fun addToPencilcase(item: com.xnotes.core.tools.PencilcaseItem) {
        if (pencilcase.none { it.copy(name = null) == item }) setPencilcase(pencilcase + item)
    }

    fun removeFromPencilcase(item: com.xnotes.core.tools.PencilcaseItem) = setPencilcase(pencilcase - item)

    fun renamePencilcaseItem(index: Int, name: String?) =
        setPencilcase(pencilcase.toMutableList().also { it[index] = it[index].copy(name = name) })

    fun updatePencilcaseItem(index: Int, item: com.xnotes.core.tools.PencilcaseItem) =
        setPencilcase(pencilcase.toMutableList().also { it[index] = item })

    fun movePencilcaseItem(from: Int, to: Int) = setPencilcase(pencilcase.toMutableList().apply { add(to, removeAt(from)) })

    private fun setPencilcase(list: List<com.xnotes.core.tools.PencilcaseItem>) {
        settings = settings.copy(pencilcase = list)
        sharedPencilcase.value = list
        saveSettingsSoon()
    }

    /** The armed tool as a pencilcase item, or null when it is not one the pencilcase holds. */
    fun pencilcaseSnapshot(): com.xnotes.core.tools.PencilcaseItem? = tool.takeIf { it in com.xnotes.core.tools.PencilcaseItem.TOOLS }
        ?.let { com.xnotes.core.tools.PencilcaseItem.of(
            it, controller.configFor(it), shapeConfig, controller.inkColor,
            com.xnotes.canvas.TableToolDefaults(tableToolCols, tableToolRows, tableToolLook, tableToolColor),
        ) }

    /** Arm [item]'s tool with its saved setup and ink; the ink goes through its swatch when one matches. */
    fun armPencilcase(item: com.xnotes.core.tools.PencilcaseItem) {
        selectTool(item.tool)
        if (item.tool == Tool.TABLE) {
            tableToolCols = item.table.cols
            tableToolRows = item.table.rows
            tableToolLook = item.table.look
            tableToolColor = item.color
            return
        }
        if (item.tool == Tool.SHAPE) updateShapeConfig(item.shape) else controller.setToolConfig(item.tool, item.config)
        if (item.tool == Tool.ERASER) return
        val swatch = toolbarColors.take(toolbarColorCount).indexOf(item.color)
        if (swatch >= 0) pickColor(swatch) else controller.inkColor = item.color
    }

    /** Save [zoom] if it is not saved yet, remove it if it is. */
    fun toggleFavoriteZoom(zoom: Float) {
        val next = settings.toggleFavoriteZoom(zoom).favoriteZooms
        settings = settings.copy(favoriteZooms = next)
        sharedFavoriteZooms.value = next
        saveSettingsSoon()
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

    /** Show (or re-arm) the transient "lock zoom" hint after a pinch snaps to fit-to-width. */
    fun showZoomLockHint() { zoomLockHint += 1 }

    /** Dismiss the "lock zoom" hint when a pinch breaks past the fit-to-width magnet. */
    fun hideZoomLockHint() { zoomLockHintDismiss += 1 }

    // --- pages ---

    /** The page typed text starts on: past the cover, when the note has one. */
    private fun flowStart(doc: Document): Int = if (doc.pages.size > 1 && doc.pages[0].cover) 1 else 0

    /**
     * Insert a blank page at [index] (clamped into range), at the note's new page size or else the
     * Preferences default. Undoable; relayouts and refreshes. Returns the new page's final index.
     */
    private fun insertBlankPageAt(index: Int): Int {
        val pages = state.document.pages
        val (w, h) = state.document.blankPageSize(preferences.defaultPageChoice)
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

    // --- the cover: always the first page, marked so, and only ever added, restyled or removed ---

    /** Whether the note starts with a cover. */
    val hasCover: Boolean get() = state.document.pages.firstOrNull()?.cover == true

    /** The cover's style, null without one. */
    val coverStyle: PageStyle? get() = state.document.pages.firstOrNull()?.takeIf { it.cover }?.style

    /** Whether the page in view is the cover. */
    val currentPageIsCover: Boolean get() = state.document.pages.getOrNull(state.currentPageIndex())?.cover == true

    /** The first page's size in mm, which a cover takes. */
    val firstPageMm: Pair<Double, Double>
        get() {
            val p = state.document.pages.firstOrNull() ?: return 210.0 to 297.0
            val k = 25.4 / state.document.dpi
            return p.width * k to p.height * k
        }

    /** Give the note a cover of [style], or restyle the one it has. Adding one is undoable like adding a page. */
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

    /** Take the cover away, as deleting its page would. */
    fun removeCover() {
        if (hasCover) deletePages(listOf(0))
    }

    /** Common tail for a side-panel page edit: re-layout, refresh the chrome, repaint. */
    private fun afterPageEdit() {
        controller.clearSelection()
        bookmarkVersion++
        state.document.dirty = true
        state.relayout()
        state.clampScroll()
        refreshContent()
        view.requestRender()
    }

    /** Toolbar "Add page": insert a blank page right after the current one and go to it. */
    fun addPage() {
        val current = state.currentPageIndex()
        val at = insertBlankPageAt(current + 1)
        goToPage(at)
    }

    /**
     * Append a blank page at the very end — used by the pull-past-the-end gesture. Stays at the
     * current scroll position so the user is not yanked to the new page; they can scroll to it.
     */
    fun addPageAtEnd() {
        insertBlankPageAt(state.document.pages.size)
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

    // --- side-panel page operations (operate on explicit page indices) ---

    /** Insert a blank page right after [index] and reveal it. */
    fun insertPageAfter(index: Int) {
        goToPage(insertBlankPageAt(index + 1))
    }

    /** A PDF joined onto the note's source: the source to keep, where its pages start in it, and their sizes. */
    private class JoinedPdf(val file: java.io.File, val first: Int, val sizes: FloatArray)

    /**
     * Insert the pages of the PDF at [uri] right after page [index], as one undoable step, behind
     * the import dialog. They join the note's source PDF, so the note still embeds a single PDF.
     */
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

    /** Stage the PDF at [uri] and join it onto [base], the note's source, read by [baseSource]. IO. */
    private fun joinPdf(uri: String, base: java.io.File?, baseSource: com.xnotes.platform.PdfSource?): JoinedPdf? {
        lastImportError = null
        val staged = runCatching {
            appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.let { stageImport(it) }
        }.getOrNull() ?: return null
        val extra = com.xnotes.platform.PdfSource.open(staged)
        val sizes = extra.allPageSizePoints()?.takeIf { it.isNotEmpty() }
        lastImportError = extra.openError
        val carries = sizes != null && extra.attachmentNames().any { com.xnotes.platform.PdfNote.isNote(it) }
        extra.close()
        if (sizes == null) {
            staged.delete()
            return null
        }
        // An xnotes PDF goes in as its pages: the note it carries would only ride along inside this one's source.
        if (carries) {
            val plain = java.io.File.createTempFile("plain", ".pdf", pdfDir)
            val stripped = runCatching { com.xnotes.platform.PdfNote.strip(staged, plain, exportMemory()) }.isSuccess
            if (stripped) plain.copyTo(staged, overwrite = true)
            plain.delete()
        }
        if (base == null) return JoinedPdf(staged, 0, sizes) // a plain note takes the PDF as it is
        try {
            return joinFile(staged, sizes, base, baseSource)
        } finally {
            staged.delete()
        }
    }

    /**
     * Join [extra], whose pages measure [sizes], onto [base] as [baseSource] reads it, into a new
     * source file; with no [base], [extra] is copied to be the source. [extra] is left as it was.
     * Null when it failed or was cancelled. IO.
     */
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

    /**
     * [cargo]'s own PDF of the PDF pages it shows, made from [source], its note's PDF, the first
     * time it is asked for. Null when it shows none or it could not be made. IO.
     */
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

    /** Clear every item off the pages at [indices] but keep the pages and their backgrounds, as one undo step. */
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

    /** Put copies of the pages at [indices] (note order) on the page clipboard, for a paste in any note. */
    fun copyPages(indices: List<Int>) = putPagesBy(indices, cut = false)

    /** Copy [indices] to the clipboard then delete them (kept ≥ 1 page). */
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

    /** [file] under a second name in the PDF temp dir, else a copy, so it outlives its note; null when neither worked. */
    private fun keepPdf(file: java.io.File): java.io.File? {
        val to = runCatching { java.io.File.createTempFile("clip", ".pdf", pdfDir).also { it.delete() } }.getOrNull() ?: return null
        if (runCatching { android.system.Os.link(file.path, to.path) }.isSuccess) return to
        return runCatching { file.copyTo(to, overwrite = true) }.getOrNull() ?: run { to.delete(); null }
    }

    /**
     * Put fresh copies of the clipboard's pages right after [index], as one undo step, and reveal
     * the first. Back in their own note they paste as they were. In another note they keep their
     * look and bring their bookmarks, and PDF pages first join their PDF onto this note's, behind
     * the progress dialog.
     */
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

    /** Put [pages] in after page [index] as one undo step, [marks] (bookmarks by place in [pages]) on them, and reveal the first. */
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

    /**
     * Bake each of [pages] backed by [srcPdf], a PDF the current note does not share, into a background
     * image with its markups, and drop the [Page.pdfPage] link so the page stands alone. A page that
     * will not render just loses its background, leaving the copied items. IO.
     */
    private fun flattenForeignPdfPages(pages: List<Page>, srcPdf: java.io.File?) {
        val linked = pages.filter { it.pdfPage != null }
        if (linked.isEmpty()) return
        val src = srcPdf?.let { runCatching { com.xnotes.platform.PdfSource.create(it) }.getOrNull() }
        try {
            for (page in linked) {
                val pi = page.pdfPage ?: continue
                val markups = page.markups
                page.pdfPage = null
                page.markups = emptyList()
                if (src != null) bakePdfBackground(page, src, pi, markups)
            }
        } finally {
            src?.close()
        }
    }

    private fun bakePdfBackground(page: Page, src: com.xnotes.platform.PdfSource, pi: Int, markups: List<TextMarkup>) {
        val bg = runCatching {
            val w = page.width.toInt().coerceAtLeast(1)
            val h = page.height.toInt().coerceAtLeast(1)
            val surface = src.renderPage(pi, w, h, markups = markups) ?: return@runCatching null
            val bytes = java.io.ByteArrayOutputStream().use { out ->
                surface.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
            surface.recycle()
            bytes
        }.getOrNull() ?: return
        val file = runCatching {
            java.io.File.createTempFile("pdfpg", null, imageDir).apply { writeBytes(bg) }
        }.getOrNull() ?: return
        val size = imageCodec.probeFile(file.path)
        if (size == null || size.width <= 0 || size.height <= 0) { file.delete(); return }
        val img = ImageItem(ImageData(file, size.width, size.height), Rect(0.0, 0.0, page.width, page.height)).also { it.paper = true }
        page.items.add(0, img) // behind the copied ink/items
    }

    /** What the progress dialog says while [importing] is not an import: a paste of pages, a note being made. */
    var busyWith by mutableStateOf<Int?>(null)
        private set

    /** Opens a stored note in this pane, guarded like a tap in the explorer; the screen around it installs it. */
    var openInPane: ((String) -> Unit)? = null

    /** A file this editor made: its uri and the name it got. */
    class MadeFile(val uri: String, val name: String)

    /**
     * Copy the pages at [indices] and their typed text into a new note named [name]; with [move] they
     * then leave this note as one undo step. A message names the new note with a button to open it.
     */
    fun extractPages(indices: List<Int>, name: String, move: Boolean) {
        val root = browseRoot ?: run { message = appContext.getString(R.string.err_extract_pages); return }
        val doc = state.document
        val picked = indices.filter { it in doc.pages.indices }.distinct().sorted()
        if (picked.isEmpty()) return
        if (move && picked.size >= doc.pages.size) {
            message = appContext.getString(R.string.err_keep_one_page)
            return
        }
        val leaving = picked.map { doc.pages[it] }
        val cargo = com.xnotes.core.model.PageCargo.pack(doc, picked, textMeasurer)
        val ranges = flowRangesOn(picked)
        val stamp = flowStamp()
        val pagesBefore = doc.pages.toList()
        val text = ranges.map { (page, range) ->
            picked.indexOf(page) to com.xnotes.core.text.FlowMerge.slice(doc.flow, range).also { slice ->
                for (para in slice.paragraphs) para.breakToPage = para.breakToPage?.let { picked.indexOf(it).takeIf { i -> i >= 0 } }
            }
        }.filter { !it.second.isEmpty }
        // A name of its own for the PDF, which a note switched away from meanwhile would delete.
        val sourcePdf = doc.pdfFile?.takeIf { cargo.pdfIndices.isNotEmpty() }?.let { keepPdf(it) }
        val parentId = currentUri?.takeIf { isUnderTree(it, root) }?.let { parentDocIdOf(it) } ?: browseRootDocId(root)
        autosaveScope.launch {
            importCancelled.set(false)
            busyWith = R.string.making_note
            importing = true
            val made = try {
                withContext(Dispatchers.IO) {
                    writeCargoNote(root, parentId, name, doc, cargo, sourcePdf, text)?.also { made ->
                        if (importCancelled.get()) {
                            runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.net.Uri.parse(made.uri)) }
                        }
                    }
                }
            } finally {
                importing = false
                busyWith = null
                sourcePdf?.delete()
                cargo.pdf?.delete()
            }
            if (importCancelled.get()) return@launch
            if (made == null) {
                message = appContext.getString(R.string.err_extract_pages)
                return@launch
            }
            if (move && state.document === doc) {
                val at = leaving.map { p -> doc.pages.indexOfFirst { it === p } }.filter { it >= 0 }
                flowText.endSession()
                // The text leaves too only when it is still what was copied; otherwise it stays here, never lost.
                val same = flowStamp() == stamp && doc.pages == pagesBefore && at.size < doc.pages.size
                val cut = if (!same || ranges.any { touchesTable(doc.flow, it.second) }) emptyList()
                else ranges.asReversed().mapNotNull { cutParagraphs(doc.flow, it.second) }
                deletePages(at, cut)
            }
            val folder = withContext(Dispatchers.IO) {
                queryDisplayName(android.provider.DocumentsContract.buildDocumentUriUsingTree(android.net.Uri.parse(root), parentId))
            } ?: ""
            say(
                appContext.getString(R.string.pages_now_in, com.xnotes.core.util.DocumentKind.stripSuffix(made.name), folder),
                appContext.getString(R.string.open) to { openInPane?.invoke(made.uri) },
            )
        }
    }

    /**
     * Write [cargo], pages from [from], as a new note named [rawName] under [parentId], with [text]
     * starting on its page of the cargo and [from]'s note-wide look. IO.
     */
    private fun writeCargoNote(
        root: String, parentId: String, rawName: String, from: Document,
        cargo: com.xnotes.core.model.PageCargo, sourcePdf: java.io.File?,
        text: List<Pair<Int, com.xnotes.core.text.TextFlow>>,
    ): MadeFile? {
        val note = Document(dpi = cargo.dpi, created = System.currentTimeMillis())
        note.style = from.style
        note.margins = from.margins
        note.newPageSize = from.newPageSize
        from.style.template?.let { key ->
            from.templates[key]?.let { note.templates = note.templates + (key to it) }
            from.templatePackages[key]?.let { note.templatePackages = note.templatePackages + (key to it) }
        }
        (if (text.isEmpty()) settings.newNoteFlow ?: factoryFlow else com.xnotes.core.text.FlowDefaults.of(from.flow)).applyTo(note.flow)
        for ((page, flow) in text) com.xnotes.core.text.FlowMerge.append(note.flow, flow, page)
        val pdf = cargoPdf(cargo, sourcePdf)
        if (cargo.pdfIndices.isNotEmpty() && pdf == null) return null
        note.pdfFile = pdf
        val pages = cargo.unpack(note, if (pdf != null) 0 else null, textMeasurer)
        if (cargo.cover) pages.firstOrNull()?.cover = true
        note.pages.addAll(pages)
        note.bookmarks.addAll(cargo.bookmarks.map { Bookmark(it.page, it.label) })
        val name = uniqueDocumentName(root, parentId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
        val uri = createNoteFile(root, parentId, name) { codec.write(note, it) } ?: return null
        return MadeFile(uri, name)
    }

    /**
     * Merge the notes at [uris], in that order, into a new note named [rawName] beside the first:
     * the first note as it is, then each other's pages in their own look, its typed text starting on
     * its own first page. The notes picked stay as they were. Runs behind the progress dialog, which
     * can cancel it; [onDone] gets the new note, or null.
     */
    fun mergeNotes(uris: List<String>, rawName: String, onDone: (MadeFile?) -> Unit) {
        val root = browseRoot ?: return onDone(null)
        val parentId = parentDocIdOf(uris.first()) ?: browseRootDocId(root)
        autosaveScope.launch {
            importCancelled.set(false)
            busyWith = R.string.merging_notes
            importing = true
            val made = try {
                withContext(Dispatchers.IO) {
                    writeMergedNote(root, parentId, rawName, uris)?.also { made ->
                        if (importCancelled.get()) {
                            runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, android.net.Uri.parse(made.uri)) }
                        }
                    }
                }
            } finally {
                importing = false
                busyWith = null
            }
            if (importCancelled.get()) return@launch onDone(null)
            if (made == null) message = appContext.getString(R.string.err_merge_notes)
            else viewStates.get(documentKey(uris.first()))?.let { v -> viewStates.put(documentKey(made.uri), v.zoom, v.scrollX, v.scrollY, v.overrides) }
            onDone(made)
        }
    }

    /** [writeMergedNote]'s work, reading each note afresh and dropping its temp files after. IO. */
    private fun writeMergedNote(root: String, parentId: String, rawName: String, uris: List<String>): MadeFile? {
        val docs = ArrayList<Document>()
        val temps = ArrayList<java.io.File>()
        try {
            for (u in uris) {
                if (importCancelled.get()) return null
                val doc = runCatching { readStoredNote(u) }.getOrNull() ?: return null
                docs += doc
                doc.pdfFile?.let { temps += it }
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
            if (importCancelled.get()) return null
            val name = uniqueDocumentName(root, parentId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
            val uri = createNoteFile(root, parentId, name) { codec.write(merged, it) } ?: return null
            return MadeFile(uri, name)
        } finally {
            for (file in temps) file.delete()
            for (doc in docs) deleteImageTemps(doc)
        }
    }

    /** Every page's size in points of the PDF at [file], or null when it does not read. IO. */
    private fun pdfSizesOf(file: java.io.File): FloatArray? {
        val read = com.xnotes.platform.PdfSource.open(file)
        return try { read.allPageSizePoints() } finally { read.close() }
    }

    /** The typed text laid out on the [picked] pages (sorted), one range per run of pages, with the page it starts on. */
    private fun flowRangesOn(picked: List<Int>): List<Pair<Int, FlowRange>> {
        republishFlowIfStale()
        val frame = publishedFlow?.frame ?: return emptyList()
        val runs = ArrayList<MutableList<Int>>()
        for (p in picked) if (runs.lastOrNull()?.last() == p - 1) runs.last().add(p) else runs.add(mutableListOf(p))
        return runs.mapNotNull { run ->
            val lines = run.flatMap { p -> frame.pages.getOrNull(p)?.lines.orEmpty().map { p to it } }
            val (page, first) = lines.minByOrNull { FlowPos(it.second.paraIndex, it.second.startChar) } ?: return@mapNotNull null
            // Text that overflows the last page belongs to it.
            val end = if (run.last() == state.document.pages.lastIndex) state.document.flow.endPos()
            else lines.maxOf { FlowPos(it.second.paraIndex, it.second.endChar) }
            page to wholeTables(state.document.flow, FlowRange(FlowPos(first.paraIndex, first.startChar), end))
        }
    }

    /** [range] widened so a table it ends in comes whole, as a table cut by rows loses them. */
    private fun wholeTables(flow: com.xnotes.core.text.TextFlow, range: FlowRange): FlowRange {
        val paras = flow.paragraphs
        var start = range.start
        paras[start.para].table?.let { t ->
            var s = start.para
            while (s > 0 && paras[s - 1].table === t) s--
            start = FlowPos(s, 0)
        }
        var end = range.end
        paras[end.para].table?.let { t ->
            var e = end.para
            while (e + 1 < paras.size && paras[e + 1].table === t) e++
            end = FlowPos(e, paras[e].length)
        }
        return FlowRange(start, end)
    }

    /** Whether [range] or a paragraph next to it is part of a table, which a text cut would mangle. */
    private fun touchesTable(flow: com.xnotes.core.text.TextFlow, range: FlowRange): Boolean {
        val from = (range.start.para - 1).coerceAtLeast(0)
        val to = (range.end.para + 1).coerceAtMost(flow.paragraphs.lastIndex)
        return (from..to).any { flow.paragraphs[it].table != null }
    }

    /** Delete [range] from [flow], taking whole paragraphs with it so no empty one is left behind. */
    private fun cutParagraphs(flow: com.xnotes.core.text.TextFlow, range: FlowRange): Command? {
        val r = range.normalized()
        val whole = r.start.offset == 0 && r.end.offset == flow.paragraphs[r.end.para].length
        val ed = FlowEditor(flow)
        return when {
            whole && r.end.para + 1 < flow.paragraphs.size -> ed.replaceRange(FlowRange(r.start, FlowPos(r.end.para + 1, 0)), "", adoptEndProps = true).first
            whole && r.start.para > 0 -> ed.deleteRange(FlowRange(FlowPos(r.start.para - 1, flow.paragraphs[r.start.para - 1].length), r.end)).first
            else -> ed.deleteRange(r).first
        }
    }

    /** The name Extract suggests for the pages at [indices]: the note's, then which pages or how many. */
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

    /**
     * Put copies of the pages at [indices] as one block, in order, right after the last of them,
     * as one undo step, and reveal the first copy. A copied cover becomes an ordinary page.
     */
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

    /** Turn the pages at [indices] [turns] quarter turns clockwise, content and all, as one undo step. */
    fun rotatePages(indices: List<Int>, turns: Int) {
        val pages = indices.distinct().sorted().mapNotNull { pageAt(it) }
        if (pages.isEmpty()) return
        pdfText.clear()
        val before = pages.map { PageShape.of(it) }
        for (page in pages) PageTurn.turn(page, state.document, turns)
        history.push(ReshapePages(pages, before, pages.map { PageShape.of(it) }))
        afterReshape(pages)
    }

    /** Where [page] stands in the note, or -1. */
    fun pageIndexOf(page: Page): Int = state.document.pages.indexOfFirst { it === page }

    /** The size the page at [index] is, as Page size… offers it. */
    fun pageSizeChoice(index: Int): PageSizeChoice? = pageAt(index)?.let { PageSizeChoice.of(it.width, it.height, state.document.dpi) }

    /**
     * Give the plain pages at [indices] the size [choice] makes, as one undo step. Nothing on them is
     * scaled or moved: what a smaller page leaves off stays there out of sight, and comes back if the
     * page grows again. The room inserted into them becomes plain page. PDF pages keep theirs.
     */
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

    /** The current page's size, as Page size... offers it. */
    val currentPageSizeChoice: PageSizeChoice? get() = pageSizeChoice(state.currentPageIndex())

    fun resizeCurrentPage(choice: PageSizeChoice) = resizePages(listOf(state.currentPageIndex()), choice)

    /** Styles "All Pages": every page takes [choice], and so do the pages added after. */
    fun setPageFormat(choice: PageSizeChoice) {
        setNewPageSize(choice)
        resizePages(state.document.pages.indices.toList(), choice)
    }

    /** Lay the note out again round [pages], whose shape changed, and repaint them whole. */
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

    /** Delete [indices] as one undoable edit with [along], edits already made, refusing to empty the note. */
    fun deletePages(indices: List<Int>, along: List<Command> = emptyList()) {
        val pages = state.document.pages
        val targets = indices.filter { it in pages.indices }.distinct().sortedDescending()
        if (targets.isEmpty()) return
        if (targets.size >= pages.size) {
            message = appContext.getString(R.string.err_keep_one_page)
            return
        }
        val cmds = ArrayList<Command>(along)
        for (i in targets) { // descending, so each removeAt index stays valid and DeletePage stores the original index
            val page = pages[i]
            cmds.add(DeletePage(state.document, page, i).also { it.redo() })
            state.invalidatePage(page)
        }
        history.push(CompositeCommand(cmds))
        clearPageSelection()
        afterPageEdit()
    }

    /**
     * Move [moving] together, in their order, to just before the page at [gap] (an index into the
     * pages as they stand), as one undoable step. The cover stays first. True when the order changed.
     */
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

    /** The page in view and where it lies, so a reorder can keep it there. */
    private fun viewedPage(): Pair<Page, Rect>? {
        val i = state.currentPageIndex()
        val page = state.document.pages.getOrNull(i) ?: return null
        return state.pageRects.getOrNull(i)?.let { page to it }
    }

    // --- side-panel page selection (multi-select) ---

    val canPastePages: Boolean get() = PageClipboard.clip != null
    val pageSelectionCount: Int get() = selectedPages.size
    val inPageSelectionMode: Boolean get() = selectedPages.isNotEmpty()
    val allPagesSelected: Boolean get() = selectedPages.size >= state.document.pages.size

    fun isPageSelected(index: Int): Boolean {
        val p = pageAt(index) ?: return false
        return isPageSelected(p)
    }

    fun isPageSelected(page: Page): Boolean = selectedPages.any { it === page }

    /** Selected page indices in document order. */
    fun selectedPageIndices(): List<Int> =
        state.document.pages.mapIndexedNotNull { i, p -> if (selectedPages.any { it === p }) i else null }

    /** The selected pages in document order. */
    fun selectedPagesInOrder(): List<Page> = state.document.pages.filter { p -> selectedPages.any { it === p } }

    /** Toggle a page's membership in the selection (entering selection mode on the first add). */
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

    // --- export a subset of pages (side-panel Share / Save as) ---

    /** Flatten the pages at [indices] (document order) into a PDF written to [out]. */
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
                expand = settings.prefs.pdfIncludeExpand,
            )
        } finally {
            src?.close()
        }
    }

    /** PNG bytes for page [index], rendered at full page resolution (paper + background + items), or null. */
    fun pageImagePng(index: Int): ByteArray? {
        val page = pageAt(index) ?: return null
        val bmp = renderThumbnail(page, state.outerW(page).toInt().coerceAtLeast(1), forExport = true) ?: return null
        return java.io.ByteArrayOutputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    // --- selection edits ---

    override fun deleteSelection() {
        if (hasSelection) showToast(appContext.getString(R.string.toast_deleted))
        controller.deleteSelection()
    }
    fun selectAll() = controller.selectAll()
    override fun arrange(how: com.xnotes.core.model.Arrange) = controller.arrange(how)
    override fun canGroupSelection(): Boolean = controller.canGroupSelection()
    override fun canUngroupSelection(): Boolean = controller.canUngroupSelection()
    override fun groupSelection() = controller.groupSelection()
    override fun ungroupSelection() = controller.ungroupSelection()
    override fun selectionStyles() = controller.selectionStyles()

    override fun selectionFills() = controller.selectionFills()

    override fun selectionTapePattern() = controller.selectionTapePattern()

    override fun selectionEffects() = controller.selectionEffects()

    override fun setSelectionEffects(dashed: Boolean?, neon: Boolean?, filled: Boolean?) = controller.setSelectionEffects(dashed, neon, filled)

    override fun selectionShapeLook() = controller.selectionShapeLook()
    override fun selectionPenLook() = controller.selectionPenLook()
    override fun selectionTableLook() = controller.selectionTableLook()
    override fun selectionOnlyTables() = controller.selectionOnlyTables()
    override fun restyleSelectionTables(preview: Boolean, change: (com.xnotes.core.model.TableLook) -> com.xnotes.core.model.TableLook) = controller.restyleSelectionTables(preview, change)
    override fun selectionTableCells() = controller.selectionTableCells()
    override fun restyleSelectionCells(preview: Boolean, change: (com.xnotes.core.model.CellStyle) -> com.xnotes.core.model.CellStyle) = controller.restyleSelectionCells(preview, change)
    override fun restyleSelectionShapes(preview: Boolean, change: (com.xnotes.core.history.ShapeLook) -> com.xnotes.core.history.ShapeLook) = controller.restyleSelectionShapes(preview, change)
    override fun restyleSelectionPens(preview: Boolean, change: (com.xnotes.core.history.PenLook) -> com.xnotes.core.history.PenLook) = controller.restyleSelectionPens(preview, change)

    override fun setSelectionTapePattern(pattern: com.xnotes.core.model.TapePattern) = controller.setSelectionTapePattern(pattern)

    override fun refillSelection(color: Rgba?, preview: Boolean) {
        controller.refillSelection(color, preview)
        if (!preview) color?.let { settings = settings.rememberColor(it) }
    }

    override fun selectionCount() = ShapeCount.of(controller.countedShape())

    override fun setSelectionCount(n: Int) = controller.setSelectionCount(n)

    override fun canLabelSelection() = controller.canLabelSelection()

    override fun selectionHasLabel() = controller.selectionHasLabel()

    override fun labelSelection() = controller.labelSelection()

    override fun canRerouteSelection() = controller.canRerouteSelection()

    override fun rerouteSelection() = controller.rerouteSelection()

    override fun canMirrorSelection() = controller.canMirrorSelection()

    override fun mirrorSelection(upsideDown: Boolean) = controller.mirrorSelection(upsideDown)

    override fun documentDpi(): Int = state.document.dpi

    override fun selectionSize() = controller.selectionSize()

    override fun resizeSelection(width: Double, height: Double) = controller.resizeSelection(width, height)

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

    fun toggleSidebar() {
        if (!sidebarVisible) sidePanelTab = SidePanelTab.PAGES
        sidebarVisible = !sidebarVisible
    }

    // --- keyboard shortcuts (spec 11 §2) ---

    /** File-ish actions that live in the Compose layer (SAF launchers, dialogs). */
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

    /** A text field in the side panel has the keyboard: typing and its editing keys are its own. */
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

    /**
     * The volume keys, when Preferences make them turn pages: up for the previous page, down for
     * the next, one page a press. They keep the volume while a recording plays or no note is up.
     */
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

    /** Keys while the flow caret is live: editing, navigation and formatting shortcuts. */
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
            ctrl && e.keyCode == android.view.KeyEvent.KEYCODE_V -> pasteAtCaret()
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

    // --- flow formatting (the bottom format bar + shortcuts) ---

    /**
     * The text box the format strip styles whole: one selected with the Text box tool while
     * nothing is being typed. Its every character is then what the strip reads and changes.
     */
    private fun styledBox(): TextItem? =
        if (flowText.active || tool != Tool.TEXT_BOX) null else controller.activeTextItem()

    /** True while the format strip is a text box's: one is being typed in, or selected with its tool. */
    val boxBar: Boolean get() = tool == Tool.TEXT_BOX && (boxTyping || (hasSelection && controller.activeTextItem() != null))

    /** The text the strip reads and styles, and how much of it. */
    private fun barFlow(): com.xnotes.core.text.TextFlow = styledBox()?.flow ?: liveFlow

    private fun barRange(): FlowRange =
        styledBox()?.let { FlowRange(FlowPos.START, it.flow.endPos()) } ?: flowText.selection.normalized()

    /**
     * Record [cmd], already applied to what the strip styles. In a session it is the session's
     * edit; on a selected box, which painted over [boxWas] before it, it is one step of the box's.
     */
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

    /**
     * Change the selected box's base colour, size or face, taking off every run the override of
     * its own that would hide the change. One undo step.
     */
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

    /** The style the bar reports: pending/typing style at a caret, the first char of a selection. */
    fun flowCaretStyle(): CharStyle {
        val sel = barRange()
        val editor = FlowEditor(barFlow())
        return if (sel.collapsed) {
            flowText.pendingStyle ?: editor.charStyleAt(sel.start)
        } else {
            editor.styleAtRangeStart(sel)
        }
    }

    /** The paragraph under the caret / selection start, for the bar's paragraph toggles. */
    fun flowCaretParagraph(): Paragraph? =
        barFlow().paragraphs.getOrNull(barRange().start.para)

    fun flowDefaultSizePt(): Double = barFlow().defaultSizePt
    /**
     * The flow's base text colour for the note's paper: the near-white default on
     * dark paper, a near-black on light paper (where near-white would vanish).
     */
    private fun defaultTextColor(doc: Document, pageIndex: Int = -1): Rgba {
        val paper = doc.pages.getOrNull(pageIndex)?.resolvedPageColor(doc, state.pageColorOverride)
            ?: doc.style.pageColor ?: state.pageColorOverride ?: palette.paper
        return if (paper.luminance() < 0.5) com.xnotes.core.text.TextFlow.DEFAULT_COLOR else Rgba(28, 28, 28, 255)
    }

    /** The effective base text colour: the flow's explicit default, else the theme auto colour. */
    fun flowDefaultColor(): Rgba = barFlow().defaultColor ?: defaultTextColor(state.document)
    fun flowDefaultFace(): FontFace = barFlow().defaultFace

    /** The base text colour the current page shows: its own, else the note's. */
    fun currentPageTextColor(): Rgba = currentPageStyle.textColor ?: state.document.flow.defaultColor
        ?: defaultTextColor(state.document, state.currentPageIndex())

    /** Rewrite character styles over the selection, or arm them for the next typed run. */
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

    /** Toggle a character style on the selection, or arm it for the next typed run. */
    private fun flowToggleStyle(prop: (CharStyle) -> Boolean, apply: (CharStyle, Boolean) -> CharStyle) {
        val target = !prop(flowCaretStyle())
        flowSetChar { apply(it, target) }
    }

    fun flowToggleBold() = flowToggleStyle({ it.bold }) { s, v -> s.copy(bold = v) }
    fun flowToggleItalic() = flowToggleStyle({ it.italic }) { s, v -> s.copy(italic = v) }
    fun flowToggleUnderline() = flowToggleStyle({ it.underline }) { s, v -> s.copy(underline = v) }
    fun flowToggleStrike() = flowToggleStyle({ it.strike }) { s, v -> s.copy(strike = v) }
    /** On a selected box these three change its base style, so headings and later typing follow. */
    fun flowSetCharColor(c: Rgba?) {
        styledBox()?.let { box -> return rebaseBox(box) { it.copy(color = c) } }
        flowSetChar { it.copy(color = c) }
    }

    fun flowSetCharHighlight(c: Rgba?) = flowSetChar { it.copy(highlight = c) }

    fun flowSetCharFace(f: FontFace?) {
        styledBox()?.let { box -> return if (f != null) rebaseBox(box) { it.copy(face = f) } else flowSetChar { it.copy(face = null) } }
        flowSetChar { it.copy(face = f) }
    }

    /** The size the bar shows: the caret style's own, else the one its paragraph sets text at. */
    fun flowShownSizePt(): Double =
        flowCaretStyle().sizePt ?: flowCaretParagraph()?.textSizePt(barFlow()) ?: flowDefaultSizePt()

    /** The hyperlink covering the caret / selection start, or null (drives the bar's link state). */
    fun flowCaretLink(): String? = flowCaretStyle().link

    /**
     * Set, edit or remove ([url] == null) the hyperlink on the flow text. With a selection it links
     * that span. From a bare caret it edits the whole link the caret sits on, or, with no link and a
     * given [url], inserts the url itself as new linked text.
     */
    fun flowSetCharLink(url: String?) {
        if (!flowText.active) return
        val link = url?.trim()?.ifEmpty { null }
        val sel = flowText.selection.normalized()
        if (!sel.collapsed) {
            flowSetChar { it.copy(link = link) }
            return
        }
        val existing = FlowEditor(state.document.flow).linkRangeAt(sel.start)
        if (existing != null) {
            flowText.flushBurst()
            flowText.commitEdit(FlowEditor(state.document.flow).setCharStyle(existing) { it.copy(link = link) }, null)
            flowSelTick++
        } else if (link != null) {
            flowText.replaceExternal(FlowRange.caret(sel.start), link, CharStyle(link = link))
            flowSelTick++
        }
    }

    /** Step the bar's shown size by [delta] and apply that one size across the selection. */
    fun flowAdjustSize(delta: Double) {
        styledBox()?.let { box ->
            val target = (box.pointSize + delta).coerceIn(6.0, 96.0)
            return rebaseBox(box) { it.copy(sizePt = target) }
        }
        val target = (flowShownSizePt() + delta).coerceIn(6.0, 96.0)
        flowSetChar { it.copy(sizePt = target) }
    }

    /** Apply a paragraph-property change over the selection as one undo step. */
    private fun flowParaOp(mutate: (Paragraph) -> Unit) {
        val box = styledBox()
        if (!flowText.active && box == null) return
        flowText.flushBurst()
        val was = box?.paintBounds()
        commitBarEdit(FlowEditor(barFlow()).setParaStyle(barRange(), mutate), was)
        flowSelTick++
    }

    /** Toggle the paragraph(s) into [kind], or back to plain text when already that kind. */
    fun flowToggleList(kind: ListKind) =
        flowSetList(if (flowCaretParagraph()?.list == kind) ListKind.NONE else kind)

    /** Put the paragraph(s) into [target] outright; the slash menu asks, it does not toggle. */
    fun flowSetList(target: ListKind) {
        flowParaOp {
            it.list = target
            if (target != ListKind.CHECK) it.checked = false
            if (target != ListKind.NONE) it.codeLang = null
        }
    }

    /**
     * Make the selected paragraph(s) heading [level], or body text at 0. The runs
     * turn bold alongside the paragraph flag and drop any size of their own, which
     * the level supplies; this is also the path that keeps headings reachable with
     * markdown shortcuts off.
     */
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

    // --- the emoji completion ---

    /** The shortcode whose completion the user dismissed, so it stays shut until they move off it. */
    internal var emojiDismissed: FlowPos? = null

    /** Row the arrow keys have picked, or -1 while the top one is implied. */
    var emojiSelected by mutableStateOf(-1)
        private set

    /** The shortcode being completed, or null; read straight off the flow, like [slashQuery]. */
    fun emojiQuery(): com.xnotes.core.text.EmojiShortcodes.Query? {
        if (!markdownInput || !flowText.active) return null
        val sel = flowText.selection
        if (!sel.collapsed || slashQuery() != null) return null
        val q = com.xnotes.core.text.EmojiShortcodes.queryAt(liveFlow, sel.start) ?: return null
        val d = emojiDismissed
        if (d != null && d.para == q.para && d.offset == q.colon) return null
        return q
    }

    /** Shut the completion for the shortcode it is on, leaving the typed text alone. */
    fun dismissEmojiMenu() {
        val q = emojiQuery() ?: return
        emojiDismissed = FlowPos(q.para, q.colon)
        emojiSelected = -1
        flowSelTick++
    }

    /** Arrow the completion's highlight by [delta], wrapping; false when none is open. */
    private fun moveEmojiSelection(delta: Int): Boolean {
        val q = emojiQuery() ?: return false
        val count = com.xnotes.core.text.EmojiShortcodes.complete(q.text).size
        if (count == 0) return false
        val from = if (emojiSelected in 0 until count) emojiSelected else if (delta > 0) -1 else 0
        emojiSelected = ((from + delta) % count + count) % count
        flowSelTick++
        return true
    }

    /** Enter while the completion is open puts in its highlighted emoji, the top one until arrowed. */
    private fun commitEmojiMenu(): Boolean {
        val q = emojiQuery() ?: return false
        val list = com.xnotes.core.text.EmojiShortcodes.complete(q.text)
        val pick = list.getOrNull(emojiSelected) ?: list.firstOrNull() ?: return false
        pickEmoji(q, pick.second)
        return true
    }

    /** Put [emoji] in place of the shortcode [q] is typing, as its own undo step. */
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

    // --- the slash command menu ---

    /** The slash whose menu the user dismissed, so it stays shut until they move off it. */
    internal var slashDismissed: FlowPos? = null

    /** Row the arrow keys have picked, or -1 while the highlight is still implicit. */
    var slashSelected by mutableStateOf(-1)
        private set

    /**
     * The open slash query, or null. Read straight off the flow during composition,
     * so the menu tracks the caret with no state to keep in step; [flowSelTick] and
     * [contentVersion] are what make the read happen again.
     */
    fun slashQuery(): SlashCommands.Query? {
        if (!slashCommands || !flowText.active) return null
        val sel = flowText.selection
        if (!sel.collapsed) return null
        val q = SlashCommands.queryAt(liveFlow, sel.start) ?: return null
        val d = slashDismissed
        if (d != null && d.para == q.para && d.offset == q.slash) return null
        return q
    }

    /** The caret's viewport rect, which the menu hangs under. */
    fun slashAnchor(): Rect? = flowText.caretViewportRect()

    /** The canvas viewport in px, so chrome anchored to a point can keep itself on screen. */
    fun viewportSize(): Pt = Pt(state.viewportW.toDouble(), state.viewportH.toDouble())

    /** The read-only state the last toolbar cover was reported in. */
    private var coverReadOnly = false

    /**
     * What a floating toolbar covers of this pane's pages, in px per edge. The fits, page jumps and
     * scroll range keep clear of it, and whatever sat at the clear area's corner stays there.
     */
    fun setToolbarCover(left: Double, top: Double, right: Double, bottom: Double) {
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

    /** Shut the menu for the slash it is on, leaving the typed text alone. */
    fun dismissSlashMenu() {
        val q = slashQuery() ?: return
        slashDismissed = FlowPos(q.para, q.slash)
        slashSelected = -1
        flowSelTick++
    }

    /**
     * The entry Enter would commit. Arrowing to a row arms it outright; until then
     * the top ready row is armed, but only once a keyword is under way, so a bare
     * "/" still breaks the line rather than running whatever happens to be first.
     */
    fun slashArmed(query: SlashCommands.Query, entries: List<SlashCommands.Entry>): SlashCommands.Entry? {
        entries.getOrNull(slashSelected)?.let { return it }
        if (query.text.isEmpty()) return null
        return entries.firstOrNull { SlashCommands.ready(query, it) }
    }

    /** Arrow the menu's highlight by [delta], wrapping; false when no menu is open. */
    private fun moveSlashSelection(delta: Int): Boolean {
        val query = slashQuery() ?: return false
        val count = SlashCommands.candidates(query).size
        if (count == 0) return false
        val from = if (slashSelected in 0 until count) slashSelected else if (delta > 0) -1 else 0
        slashSelected = ((from + delta) % count + count) % count
        flowSelTick++
        return true
    }

    /**
     * Enter while the menu is open commits its first ready entry; true when it did.
     * A bare "/" commits nothing, so ending a line on a slash still just breaks it.
     */
    private fun commitSlashMenu(): Boolean {
        val q = slashQuery() ?: return false
        val entry = slashArmed(q, SlashCommands.candidates(q)) ?: return false
        return runSlash(q, entry)
    }

    /**
     * Run [entry] against [q]: the query text is deleted first, as its own undo step,
     * then the command applies to the clean paragraph. Arguments are validated before
     * anything is deleted, so a bad one leaves the typed text where the user can fix it.
     */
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
            SlashCommands.Kind.RULE -> flowInsertRule()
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

    /** Run a slash entry from the toolbar's insert menu, where no query was typed. Only argless entries. */
    fun runInsertEntry(entry: SlashCommands.Entry) {
        if (!flowText.active) return
        when (entry.kind) {
            SlashCommands.Kind.QUOTE -> flowStartQuote(null)
            SlashCommands.Kind.CALLOUT -> flowStartQuote(com.xnotes.core.text.CalloutKind.entries[entry.level])
            SlashCommands.Kind.RULE -> flowInsertRule()
            SlashCommands.Kind.PAGE_BREAK -> flowInsertPageBreak()
            SlashCommands.Kind.DATE, SlashCommands.Kind.TIME -> {
                val stamp = if (entry.kind == SlashCommands.Kind.DATE) {
                    dateStamp(java.time.format.FormatStyle.MEDIUM, time = false)
                } else {
                    dateStamp(java.time.format.FormatStyle.SHORT, time = true)
                }
                flowText.flushBurst()
                flowText.mirrorStale = true
                val (cmd, caret) = FlowEditor(state.document.flow).replaceRange(flowText.selection.normalized(), stamp, null)
                flowText.commitEdit(cmd, caret)
            }
            else -> return
        }
        flowSelTick++
    }

    /** Today's date or the time, in the reader's locale. */
    private fun dateStamp(style: java.time.format.FormatStyle, time: Boolean): String {
        val fmt = if (time) {
            java.time.format.DateTimeFormatter.ofLocalizedTime(style)
        } else {
            java.time.format.DateTimeFormatter.ofLocalizedDate(style)
        }
        return java.time.LocalDateTime.now().format(fmt)
    }

    /** The language "/code xyz" means: a known token, else whatever the bar last used. */
    private fun slashCodeLanguage(arg: String): String =
        codeLanguageChoices().firstOrNull { it.equals(arg, ignoreCase = true) } ?: lastCodeLanguage()

    /**
     * Put the selected paragraph(s) in one new quote, or callout of [kind]. A paragraph already
     * in one is left as it is: a callout's kind is set when it is made and never changed.
     */
    fun flowStartQuote(kind: com.xnotes.core.text.CalloutKind?) {
        if (flowText.box != null) return // a text box holds none of these
        val flow = liveFlow
        val sel = flowText.selection.normalized()
        val paras = (sel.start.para..sel.end.para).mapNotNull { flow.paragraphs.getOrNull(it) }
        if (paras.any { it.quote != null }) return
        val quote = com.xnotes.core.text.FlowQuote(kind)
        flowParaOp { if (it.table == null && it.codeLang == null && !it.rule) it.quote = quote }
    }

    /** Break the page at the caret: what follows it starts the next page. Tables cannot hold one. */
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

    /** A horizontal rule on its own line at the caret, which then sits on the line after it. */
    fun flowInsertRule() {
        if (!flowText.active) return
        val flow = state.document.flow
        val sel = flowText.selection.normalized()
        if (flow.paragraphs.getOrNull(sel.start.para)?.table != null) return
        flowText.flushBurst()
        flowText.mirrorStale = true
        val ed = FlowEditor(flow)
        val (cut, at) = ed.replaceRange(sel, if (sel.start.offset == 0) "" else "\n")
        val (split, caret) = ed.insertText(at, "\n")
        val mark = ed.setParaStyle(FlowRange.caret(at)) {
            it.rule = true
            it.list = ListKind.NONE
            it.checked = false
            it.headingLevel = 0
            it.codeLang = null
        }
        flowText.commitEdit(ed.combined(listOfNotNull(cut, split, mark)), caret)
    }

    /** "/table 3x4" sizes the grid; anything unparsed falls back to the saved default. */
    private fun slashInsertTable(arg: String) {
        val m = Regex("^(\\d{1,2})\\s*[x×*]\\s*(\\d{1,2})$").find(arg.trim())
        val rows = m?.groupValues?.get(1)?.toIntOrNull() ?: newTableDefaults.rows
        val cols = m?.groupValues?.get(2)?.toIntOrNull() ?: newTableDefaults.cols
        flowInsertTable(rows, cols, newTableDefaults.style)
    }

    /** Toggle the paragraph(s) into code lines in the last-used language, or back to plain. */
    fun flowToggleCode() {
        if (flowText.box != null) return // a text box holds none of these
        if (flowCaretParagraph()?.codeLang != null) {
            flowParaOp { it.codeLang = null }
        } else {
            flowStartCode(lastCodeLanguage())
        }
    }

    /** Language token ("plain" or a tree-sitter id) the code toggle arms next. */
    fun lastCodeLanguage(): String =
        settings.prefs.lastCodeLanguage.ifEmpty { settings.prefs.defaultCodeLanguage }

    /** Tokens the language menu offers: plain plus every highlightable language. */
    fun codeLanguageChoices(): List<String> =
        listOf("plain") + (if (treeSitterAvailable) scmLanguages() else emptyList())

    /** Pick a code language: retarget the caret's whole code block, or start one. */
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

    /** Make the selected paragraph(s) code lines in [token]'s language. */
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

    /** Tab inside a list item nests it (Shift un-nests) rather than typing a tab. */
    private fun flowTabIndent(back: Boolean): Boolean {
        val para = flowCaretParagraph() ?: return false
        if (para.list == ListKind.NONE) return false
        if (back && para.indent == 0) return true
        flowIndent(if (back) -1 else 1)
        return true
    }

    // --- flow tables ---

    /** The size and look new tables start from (factory values = nothing saved). */
    var newTableDefaults by mutableStateOf(settings.newTable)
        private set

    /** Save (or, passing factory values, forget) what the insert dialog starts from. */
    fun saveNewTableDefaults(d: TableDefaults) {
        if (newTableDefaults == d) return
        newTableDefaults = d
        settings = settings.copy(newTable = d)
        settingsRepo.save(settings)
    }

    /** A table's Auto rule colour: a grey, lighter on dark paper and darker on light paper. */
    fun tableRuleColor(): Rgba = if (palette.isDark) Rgba(140, 140, 140) else Rgba(100, 100, 100)

    /** The table the caret or selection start sits in, or null. */
    fun flowCaretTable(): FlowTable? = flowCaretParagraph()?.table

    /** Insert an empty table at the caret (never inside another table) as one undo step. */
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

    /** The table whose style dialog is open (from its long-press menu), or null. */
    var tableStyling by mutableStateOf<FlowTable?>(null)
        private set

    fun openTableStyle(table: FlowTable) {
        dismissTableMenus()
        tableStyling = table
    }

    fun dismissTableMenu() {
        tableMenu = null
    }

    /** Both action bars go when a table action runs. */
    private fun dismissTableMenus() {
        flowContextMenu = null
        tableMenu = null
    }

    fun closeTableStyle() {
        tableStyling = null
        flowReshowIme()
    }

    /** A dialog took the keyboard from a live caret: give it back. */
    fun flowReshowIme() {
        if (flowText.active) flowText.requestIme()
    }

    /**
     * Enter structure-edit mode on [table]. The caret session ends (keyboard away,
     * cells not writable) but the flow stays lifted out of the page caches, so the
     * live previews of width and height drags repaint without re-baking a page.
     */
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
    }

    private fun setFlowLifted(lifted: Boolean) {
        if (state.flowLifted == lifted) return
        state.flowLifted = lifted
        publishedFlow?.frame?.pagesWithLines()?.forEach { i ->
            state.document.pages.getOrNull(i)?.let(state::invalidatePage)
        }
        onRender()
    }

    /** True while [editingTable] is still in the document (undo can take it away). */
    private fun tableEditLive(): Boolean {
        val t = editingTable ?: return false
        if (CellIndex(state.document.flow.paragraphs).blockOf(t) != null) return true
        endTableEdit()
        return false
    }

    /** [table]'s page slices in the published layout (page index attached). */
    fun tableFrags(table: FlowTable): List<Pair<Int, com.xnotes.core.text.TableFrag>> =
        publishedFlow?.frame?.fragsOf(table).orEmpty()

    /** A page-local rect on page [pageIndex] in viewport px, or null when that page is not laid out. */
    fun pageRectToViewport(pageIndex: Int, r: Rect): Rect? {
        if (state.pageRects.getOrNull(pageIndex) == null) return null
        val c = state.fromPageSpaceRect(pageIndex, r)
        val tl = state.contentToViewport(Pt(c.left, c.top))
        val br = state.contentToViewport(Pt(c.right, c.bottom))
        return Rect(tl.x, tl.y, br.x - tl.x, br.y - tl.y)
    }

    /** Viewport px per content px. */
    val viewZoom: Double get() = state.zoom

    /** Apply one table edit as its own undo step; edit mode ends if the table went away. */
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

    /** Show [snapshot] on [table] without an undo step (a drag or the style popup in progress). */
    fun tablePreview(table: FlowTable, snapshot: TableSnapshot) {
        if (table.snapshot() == snapshot) return
        snapshot.applyTo(table)
        state.document.flow.touch()
        state.document.dirty = true
        republishFlow(invalidate = !state.flowLifted)
        onRender()
    }

    /** Close a preview begun at [before]: the table's current state lands as one undo step. */
    fun tableCommitPreview(table: FlowTable, before: TableSnapshot) {
        val after = table.snapshot()
        if (after == before) return
        before.applyTo(table)
        tableEdit { ed -> ed.setSnapshot(table, after)?.let { it to null } }
    }

    /** The magic wand: column widths that even out the cell heights across each row. */
    fun tableAutoFit(table: FlowTable) {
        dismissTableMenus()
        val frag = tableFrags(table).firstOrNull()?.second ?: return
        val widths = flowLayout.fitColumns(state.document.flow, table, frag.right - frag.left)
        tableEdit { ed -> ed.setSnapshot(table, table.snapshot().copy(widths = widths))?.let { it to null } }
    }

    // --- flow document config (the text tool's popup: margins + defaults; not undoable) ---

    /** The document's flow defaults as one value, for the text tool's config popup. */
    fun flowConfigValue(): FlowDefaults = FlowDefaults.of(state.document.flow)

    /** Replace the document's flow defaults (clamped), relayout, and mark it dirty. */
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

    // --- user code themes (Helix .toml) ---

    val treeSitterAvailable: Boolean get() = highlighter != null

    fun scmLanguages(): List<String> = com.xnotes.platform.TreeSitterHighlighter.SUPPORTED.sorted()

    val hasCustomCodeTheme: Boolean get() = customCodeTheme != null

    /** Adopt a Helix theme file for code colours; reports via [message]. */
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

    // --- settings backup: how the app is set up, as one zip to carry to another device ---

    /** A settings backup as read, waiting for the go-ahead to replace the settings with it. */
    class SettingsBackup internal constructor(
        internal val settings: org.json.JSONObject,
        internal val fonts: List<Pair<String, ByteArray>>,
        internal val codeTheme: Pair<String?, ByteArray>?,
        internal val keepsBuiltInCodeTheme: Boolean,
        /** It also holds the notes folder's files, restored into a folder of their own. */
        val hasNotes: Boolean,
        /** The math models' training, merged into this device's on import. */
        internal val mathTraining: org.json.JSONObject? = null,
    )

    /**
     * Write how the app is set up to [out] as a zip: settings.json, without the notes folder, pins,
     * recents, per-folder views or this device's performance switches, then the imported fonts and
     * the code theme as files. IO.
     */
    fun exportSettings(out: OutputStream, withNotes: Boolean = false) {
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
            if (com.xnotes.platform.MathTraining.file(appContext).exists()) {
                zip.putNextEntry(java.util.zip.ZipEntry(MATH_TRAINING_ENTRY))
                zip.write(com.xnotes.platform.MathTraining.json(appContext).toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            val root = browseRoot
            if (withNotes && root != null) {
                for (file in com.xnotes.sync.LocalNoteStore.listTree(appContext, root).files) {
                    zip.putNextEntry(java.util.zip.ZipEntry(com.xnotes.settings.SettingsBackup.NOTES_DIR + file.relativePath))
                    appContext.contentResolver.openInputStream(android.net.Uri.parse(file.documentUri))?.use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Write the notes in the backup [input] into a new folder in the notes folder; its name, or null when nothing could be restored. IO. */
    fun restoreNotes(input: InputStream): String? {
        val root = browseRoot ?: return null
        val folder = appContext.getString(
            R.string.restored_folder,
            java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm")),
        )
        val temp = java.io.File.createTempFile("restore", null, appContext.cacheDir)
        var failed = false
        try {
            java.util.zip.ZipInputStream(input).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val path = com.xnotes.settings.SettingsBackup.restoredPath(entry.name, folder) ?: continue
                    temp.outputStream().use { zis.copyTo(it) }
                    runCatching { com.xnotes.sync.LocalNoteStore.writeNote(appContext, root, path, temp) }.onFailure { failed = true }
                }
            }
        } finally {
            temp.delete()
        }
        return folder.takeIf { !failed }
    }

    /** The settings backup in [input], or null when it is not one. IO. */
    fun readSettingsBackup(input: InputStream): SettingsBackup? = runCatching {
        var root: org.json.JSONObject? = null
        val fonts = ArrayList<Pair<String, ByteArray>>()
        var theme: ByteArray? = null
        var training: org.json.JSONObject? = null
        var hasNotes = false
        java.util.zip.ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (name.startsWith(com.xnotes.settings.SettingsBackup.NOTES_DIR)) { hasNotes = true; continue }
                val wanted = name == "settings.json" || name == "code-theme.toml" || name == MATH_TRAINING_ENTRY ||
                    (name.startsWith("fonts/") && name.count { it == '/' } == 1 && name.length > 6)
                if (!wanted || entry.isDirectory) continue
                val bytes = readAtMost(zis, SETTINGS_ENTRY_MAX) ?: return@runCatching null
                when {
                    name == "settings.json" -> root = org.json.JSONObject(bytes.toString(Charsets.UTF_8))
                    name == "code-theme.toml" -> theme = bytes
                    name == MATH_TRAINING_ENTRY -> training = runCatching { org.json.JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
                    else -> fonts += name.removePrefix("fonts/") to bytes
                }
            }
        }
        val r = root?.takeIf { it.optString("format") == com.xnotes.settings.SettingsBackup.FORMAT } ?: return@runCatching null
        val json = r.optJSONObject("settings") ?: return@runCatching null
        SettingsBackup(json, fonts, theme?.let { r.optString("code_theme_name").ifEmpty { null } to it }, !r.optBoolean("code_theme", true), hasNotes, training)
    }.getOrNull()

    /** Up to [max] bytes of the zip entry [zis] stands at, or null when it holds more. */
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

    /**
     * Take on [backup]: everything it carries replaces what is set here, and what it leaves out
     * stays. Its fonts join the font list, and its code theme replaces the one in use.
     */
    fun applySettingsBackup(backup: SettingsBackup) {
        val merged = com.xnotes.settings.SettingsBackup.merged(settings.toJson(), backup.settings)
        val next = runCatching { Settings.fromJson(merged) }.getOrNull() ?: run {
            message = appContext.getString(R.string.err_import_settings)
            return
        }
        backup.mathTraining?.let { runCatching { com.xnotes.platform.MathTraining.merge(appContext, it) } }
        settings = next
        settingsRepo.save(next)
        for (editor in listOfNotNull(this, sibling)) {
            editor.applySettings()
            editor.explorerView = next.explorerView
            editor.markdownInput = next.prefs.markdownInput
            editor.mathInput = next.prefs.mathInput
            editor.slashCommands = next.prefs.slashCommands
            editor.translateCallouts = next.prefs.translateCallouts
            editor.infiniteOrNull?.let { c ->
                c.toolbarLayout = next.canvasToolbarLayout
                c.toolbarColorCount = next.toolbarColorCount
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

    /** Back to the built-in dark/light code colours. */
    fun resetCodeTheme() {
        settings.prefs.codeThemePath?.let { runCatching { java.io.File(it).delete() } }
        customCodeTheme = null
        applyPreferences(settings.prefs.copy(codeThemePath = null, codeThemeName = null))
        retheme()
    }

    /** Colours changed, classification didn't: republish so frames rebuild with the new theme. */
    private fun retheme() {
        republishFlow(invalidate = true)
        onRender()
    }

    // --- user fonts (Preferences imports .ttf/.otf; notes reference them by name) ---

    val customFonts = mutableStateListOf<com.xnotes.platform.FontCatalog.Choice>().apply {
        addAll(com.xnotes.platform.FontCatalog.customFonts())
    }

    /** Adopt a font file for the pickers; reports via [message]. */
    fun importFont(bytes: ByteArray, sourceName: String?) {
        com.xnotes.platform.FontCatalog.importFont(appContext, bytes, sourceName)
            .onSuccess { message = appContext.getString(R.string.font_imported, it.id) }
            .onFailure { message = it.message ?: appContext.getString(R.string.err_import_font) }
        fontsChanged()
    }

    /** Adopt the template file at [uri], plain or packaged, reporting the outcome as a message. */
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

    /** Make a cover or page template from the picture at [uri] and add it to the library. */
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

    /** The key of the template last added to the library, so a picker that asked for it can select it. */
    var adoptedTemplate by mutableStateOf<String?>(null)
        private set

    /** Run [work] off the main thread, then report it and refresh the pickers. */
    private fun adoptTemplate(work: () -> TemplateLibrary.Entry) {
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

    /** Forget an imported template. Notes that use it keep drawing it from their own copy. */
    fun removeTemplate(key: String) {
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TemplateLibrary.remove(key) }
            TemplateLibraryUi.version++
        }
    }

    /** Add a template this note carries, but the library lacks, to the library. */
    fun keepNoteTemplate(key: String) {
        val pkg = state.document.templatePackages[key]
        val text = state.document.templates[key]
        when {
            pkg != null -> adoptTemplate { TemplateLibrary.import(pkg, null) }
            text != null -> adoptTemplate { TemplateLibrary.importText(text) }
        }
    }

    /** The templates of [kind] to offer: the library's, then any this note carries that the library lacks. */
    fun templateChoices(kind: com.xnotes.core.template.TemplateKind = com.xnotes.core.template.TemplateKind.PAGE): List<TemplateLibrary.Entry> {
        val lib = TemplateLibrary.all().filter { it.template.kind == kind }
        val known = TemplateLibrary.all().mapTo(HashSet()) { it.key }
        val doc = state.document
        val carried = (doc.templates.keys + doc.templatePackages.keys).mapNotNull { key ->
            if (key in known) return@mapNotNull null
            val t = TemplateLibrary.template(doc, key)?.takeIf { it.kind == kind } ?: return@mapNotNull null
            TemplateLibrary.Entry(key, t, doc.templates[key].orEmpty(), TemplateLibrary.Source.NOTE, doc.templatePackages[key])
        }
        return lib + carried.sortedBy { it.template.name.lowercase() }
    }

    /** Re-read the template library from the notes folder off the main thread, then refresh the pickers. */
    private fun reloadTemplateLibrary() {
        val root = browseRoot
        autosaveScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                TemplateLibrary.reload(root?.let { TemplateStore(it) })
            }
            TemplateLibraryUi.version++
        }
    }

    /** The notes folder's `.xnote/templates/`, through the same SAF calls as the other sidecar files. */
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

    /** The note's resolution: content px per inch, for turning template mm into the style's px. */
    val documentDpi: Int get() = state.document.dpi

    /** The current page's size in mm, for template previews. */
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

    /**
     * The bar's equation control: selected text becomes the formula it spells.
     * Plain maths ("lim x->0 sin(x)/x") is rewritten as LaTeX first; text that
     * already is LaTeX is kept. With nothing selected there is nothing to set,
     * so it says so rather than leaving a placeholder the caret has already
     * stepped out of.
     */
    fun flowToggleMath() {
        if (!flowText.active) return
        val sel = flowText.selection.normalized()
        // Open on a fresh selection, the button turns that into a formula rather than only closing the keyboard.
        if (mathKeyboardShown && sel.collapsed) {
            setMathKeyboard(false)
            return
        }
        // With nothing selected the button starts a formula at the caret, typed on the maths keyboard.
        if (sel.collapsed) {
            flowText.pendingStyle = flowCaretStyle().copy(math = true)
            setMathKeyboard(true)
            return
        }
        val flow = liveFlow
        val on = !allMath(flow, sel)
        flowText.flushBurst()
        if (on) {
            // Each paragraph's part becomes one formula; spaces around it stay outside, as plain text.
            val ed = FlowEditor(flow)
            val cmds = ArrayList<com.xnotes.core.history.Command>()
            var caret: FlowPos? = null
            for (p in sel.end.para downTo sel.start.para) {
                val text = flow.paragraphs[p].plainText()
                val start = if (p == sel.start.para) sel.start.offset else 0
                val end = if (p == sel.end.para) sel.end.offset else text.length
                val plain = text.substring(start, end)
                val from = start + (plain.length - plain.trimStart().length)
                val to = end - (plain.length - plain.trimEnd().length)
                if (to <= from) continue
                val range = FlowRange(FlowPos(p, from), FlowPos(p, to))
                val style = ed.styleAtRangeStart(range).copy(math = true)
                val (cmd, after) = ed.replaceRange(range, PlainMath.toLatex(plain.trim()), style)
                cmd?.let(cmds::add)
                if (caret == null) caret = after
            }
            if (cmds.isNotEmpty()) {
                flowText.mirrorStale = true
                flowText.commitEdit(ed.combined(cmds), caret)
                flowSelTick++
                if (sel.start.para == sel.end.para) setMathKeyboard(true)
                return
            }
        }
        // Off keeps the LaTeX source as plain text, which is the only way back that loses nothing.
        flowText.commitEdit(FlowEditor(flow).setCharStyle(sel) { it.copy(math = on, mathDisplay = on && it.mathDisplay) }, null)
        flowSelTick++
    }

    /** Switches the formula under the caret, or the selected ones, between inline and display (a line of its own). */
    fun flowToggleMathDisplay() {
        if (!flowText.active) return
        val flow = liveFlow
        val sel = flowText.selection.normalized().let { if (it.collapsed) mathRunAt(flow, it.start) ?: return else it }
        val display = !FlowEditor(flow).styleAtRangeStart(sel).mathDisplay
        flowText.flushBurst()
        flowText.commitEdit(FlowEditor(flow).setCharStyle(sel) { if (it.math) it.copy(mathDisplay = display) else it }, null)
        flowSelTick++
    }

    private fun allMath(flow: com.xnotes.core.text.TextFlow, sel: FlowRange): Boolean {
        for (p in sel.start.para..sel.end.para) {
            val para = flow.paragraphs.getOrNull(p) ?: continue
            val from = if (p == sel.start.para) sel.start.offset else 0
            val to = if (p == sel.end.para) sel.end.offset else para.length
            var at = 0
            for (run in para.runs) {
                val end = at + run.text.length
                if (end > from && at < to && !run.style.math) return false
                at = end
            }
        }
        return true
    }

    private fun mathRunAt(flow: com.xnotes.core.text.TextFlow, pos: FlowPos): FlowRange? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (run.style.math && pos.offset in at..end) return FlowRange(FlowPos(pos.para, at), FlowPos(pos.para, end))
            at = end
        }
        return null
    }

    /** The maths keyboard stands in for the soft keyboard while a formula is typed into the flow. */
    var mathKeyboardShown by mutableStateOf(false)
        private set

    fun setMathKeyboard(on: Boolean) {
        if (mathKeyboardShown == on) return
        mathKeyboardShown = on
        // Text typed after the formula is plain again.
        if (!on && flowText.active) flowText.pendingStyle = flowCaretStyle().copy(math = false, mathDisplay = false)
        flowInput.imeSuppressed = on
    }

    /** Type a maths key's [template] into the formula at the caret, the cursor landing at its `#`. */
    fun flowMathKey(template: String) {
        if (!flowText.active) return
        val sel = flowText.selection.normalized()
        val para = state.document.flow.paragraphs.getOrNull(sel.start.para) ?: return
        val plain = para.plainText()
        val selected = if (sel.start.para == sel.end.para) plain.substring(sel.start.offset, sel.end.offset) else ""
        val (text, cursor) = latexInsertion(plain.substring(0, sel.start.offset), selected, template)
        val style = flowCaretStyle().copy(math = true)
        flowText.mirrorStale = true
        flowText.applyReplace(sel, text, style)
        flowText.setSelection(FlowRange.caret(FlowPos(sel.start.para, sel.start.offset + cursor)))
        flowText.pendingStyle = style
        flowInput.reconcile()
        flowSelTick++
    }

    fun flowMathBackspace() {
        if (!flowText.active) return
        val sel = flowText.selection.normalized()
        val flow = state.document.flow
        val range = when {
            !sel.collapsed -> sel
            sel.start.offset > 0 -> FlowRange(FlowPos(sel.start.para, sel.start.offset - 1), sel.start)
            sel.start.para > 0 -> FlowRange(FlowPos(sel.start.para - 1, flow.paragraphs[sel.start.para - 1].length), sel.start)
            else -> return
        }
        flowText.mirrorStale = true
        flowText.applyReplace(range, "")
        flowInput.reconcile()
        flowSelTick++
    }

    fun flowMathEnter() {
        if (!flowText.active) return
        flowText.mirrorStale = true
        flowText.applyReplace(flowText.selection.normalized(), "\n")
        flowInput.reconcile()
        flowSelTick++
    }

    /** Step the caret [by] characters within its paragraph (or onto the neighbouring one). */
    fun flowMathMove(by: Int) {
        if (!flowText.active) return
        val flow = state.document.flow
        val at = flowText.selection.normalized().let { if (by < 0) it.start else it.end }
        val len = flow.paragraphs.getOrNull(at.para)?.length ?: return
        val next = when {
            at.offset + by in 0..len -> FlowPos(at.para, at.offset + by)
            by < 0 && at.para > 0 -> FlowPos(at.para - 1, flow.paragraphs[at.para - 1].length)
            by > 0 && at.para < flow.paragraphs.size - 1 -> FlowPos(at.para + 1, 0)
            else -> at
        }
        flowText.setSelection(FlowRange.caret(next))
        flowText.pendingStyle = flowCaretStyle().copy(math = true)
        flowSelTick++
    }

    /**
     * Put [latex] in at the caret as a formula, drawn as one straight away. The
     * caret lands against its closing edge, which is outside it, so the next key
     * types beside the equation rather than into its LaTeX. the caret
     * lands against its closing edge, which is where the source would otherwise
     * open, and the next key types beside it rather than into it.
     */
    fun flowInsertMath(latex: String) {
        if (!flowText.active) return
        val text = PlainMath.toLatex(latex)
        if (text.isEmpty() || '\n' in text) return
        flowText.flushBurst()
        flowText.mirrorStale = true
        val at = flowText.selection.normalized().start
        val (cmd, caret) = FlowEditor(liveFlow).insertText(at, text, CharStyle(math = true))
        flowText.commitEdit(cmd, caret)
        flowText.pendingStyle = CharStyle.DEFAULT
        flowSelTick++
    }

    /**
     * The formula open in the frame that is currently published, packed as
     * paragraph and offset, or -1. Set by [republishFlow] from the state it
     * actually laid out, so a caret move can tell whether what is on screen still
     * matches where the caret is.
     */
    private var revealedMath = -1L

    /** The same for the text box being typed in, which lays its own text out. */
    private var boxRevealedMath = -1L

    /**
     * The formula an arrow key stepped into at one of its edges, or -1. A formula's
     * edge offset is two places at once: beside the equation, and at the very end
     * (or start) of its LaTeX. Nothing in the position tells them apart, so which
     * one the caret is at is where it came from, and this is that memory.
     */
    private var mathHeld = -1L

    private fun packMath(para: Int, start: Int): Long = (para.toLong() shl 32) or start.toLong()

    /**
     * Which formula the caret is inside right now, as a single comparable value,
     * so a caret move can tell whether the paragraph needs shaping again. Inside
     * means strictly within it, or at an edge the caret was stepped onto.
     */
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

    /** The math run the caret is inside, as its char offset into [para], or -1. */
    private fun revealedMathIn(para: Paragraph): Int {
        val key = revealedMathKey()
        if (key < 0L) return -1
        if (liveFlow.paragraphs.getOrNull((key ushr 32).toInt()) !== para) return -1
        return (key and 0xFFFFFFFFL).toInt()
    }

    /** True while the caret still lies within the formula [mathHeld] names. */
    private fun heldMathHoldsCaret(): Boolean {
        if (mathHeld < 0L) return false
        val sel = flowText.selection
        if (!sel.collapsed || (mathHeld ushr 32).toInt() != sel.start.para) return false
        val para = liveFlow.paragraphs.getOrNull(sel.start.para) ?: return false
        return MathCaret.holds(para, sel.start.offset, (mathHeld and 0xFFFFFFFFL).toInt())
    }

    /**
     * Spend an arrow press stepping into the formula the caret is standing at the
     * edge of, instead of moving past it. Going left that edge is its end, going
     * right its start, so either way the press lands the caret at the near end of
     * the LaTeX with the source open. True when the press was spent doing it.
     */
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

    /**
     * Spend an arrow press stepping back out of the formula the caret is held in,
     * when the press would otherwise carry it past the far edge. The caret stays
     * where it is and the formula is drawn again, so leaving reads the same way
     * round as arriving did. True when the press was spent doing it.
     */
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

    /**
     * Take up [held] and lay the paragraph out for it. Crossing a formula's edge
     * changes what the caret means as surely as moving it does, so the armed
     * style goes the way [FlowTextController.placeCaret] sends it: a caret that
     * has just stepped into a formula must type into the formula, not carry in
     * the style that was waiting for it to type beside one.
     */
    private fun settleMathEdge(held: Long) {
        mathHeld = held
        flowText.pendingStyle = null
        republishFlow(invalidate = true)
        flowSelTick++
        onRender()
    }

    /**
     * The style typing at [pos] must take, or null to let the flow decide. Only
     * the held edge needs saying: everywhere else the run under the caret already
     * answers it, and this is the one place position alone cannot.
     */
    private fun mathStyleAt(pos: FlowPos): CharStyle? {
        if (mathHeld < 0L || (mathHeld ushr 32).toInt() != pos.para) return null
        val para = liveFlow.paragraphs.getOrNull(pos.para) ?: return null
        return MathCaret.heldStyle(para, pos.offset, (mathHeld and 0xFFFFFFFFL).toInt())
    }

    /**
     * The maths renderer arrived. Until it does every formula measures as its own
     * source, so anything already on screen has to re-shape now that it will set.
     */
    fun refreshFlowMath() {
        val flowMath = state.document.flow.paragraphs.any { p -> p.runs.any { it.style.math } }
        val boxMath = state.document.pages.any { page -> page.items.any { it is TextItem && it.math } }
        if (!flowMath && !boxMath) return
        state.document.flow.reshapeAll()
        republishFlow(invalidate = true)
        state.invalidateAllCaches()
        onRender()
    }

    /** Font resolution moved under open content: re-shape, re-bake, re-list. */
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

    /**
     * Backspace at the start of a paragraph strips one block property (an empty
     * code line, a list marker, a heading, then an indent) instead of deleting
     * anything: see [InputRules.forBackspace]. Also the only way out for an empty
     * code line at the very start of the document, where there is no preceding
     * character to merge into. At a table edge it never merges across: a cell's
     * first line stays put, and the line after a table steps into its last cell.
     * Returns true when it applied.
     */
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

    /**
     * Forward delete at the end of a line whose NEXT line is a block (list item,
     * checkbox, code): the line is prepended into the block, which keeps its
     * paragraph properties, instead of the block being flattened into a plain
     * line. Only fires when the current line is not itself a block, so merging
     * two list items keeps the current item's state. Returns true when it applied.
     */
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

    /**
     * A delete at the edge of paragraph [p] that would merge across a table boundary:
     * refused at a cell's own edge, turned into a step into the table from the body
     * line beside it. Returns true when the key is spent.
     */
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

    /**
     * Tab / Shift+Tab in a table: select the next / previous cell's text; Tab in the
     * last cell appends a row. False outside tables (the key types a tab).
     */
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
        val g = (flow.globalOffset(flowText.selection.end) + delta)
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

    /** Feeder C entry point: route stylus side-button key presses (Bluetooth/USI pens) to the
     *  controller's held latch, and the vendor double-tap/click keycodes to their gesture handlers;
     *  a held key that can also be clicked goes to both. Returns true when consumed, so the host
     *  swallows the key. */
    fun onStylusButtonKey(e: android.view.KeyEvent): Boolean {
        if (e.keyCode == penDoubleTapKeycode) return onPenDoubleTapKey(e)
        if (e.keyCode in penButtonTapKeycodes) return onPenButtonTapKey(e)
        val down = when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> true
            android.view.KeyEvent.ACTION_UP -> false
            else -> return false
        }
        // A canvas is on top: the same key stream drives its pen, so a Bluetooth or USI side
        // button behaves there exactly as it does on a note.
        val held = if (canvasOpen) infinite.onStylusButtonKey(e.keyCode, down) else controller.onStylusButtonKey(e.keyCode, down)
        if (held && e.keyCode in penButtonClickKeycodes) onPenButtonClick(e)
        return held
    }

    // Pens with no side button (e.g. Huawei M-Pencil) report a barrel double-tap as a vendor key
    // code with no standard mapping (718). One physical double-tap arrives as two quick presses, so
    // a pair within the window fires the mapped gesture once. Consumed only when the gesture is set.
    private val penDoubleTapKeycode = 718
    private val penDoubleTapMs = 600L
    private var lastPenTapMs = 0L
    private fun onPenDoubleTapKey(e: android.view.KeyEvent): Boolean {
        if (preferences.stylusDoubleTap == "none") return false
        if (e.action == android.view.KeyEvent.ACTION_DOWN) {
            val t = e.eventTime
            if (lastPenTapMs != 0L && t - lastPenTapMs <= penDoubleTapMs) {
                lastPenTapMs = 0L
                dispatchTapGesture(preferences.stylusDoubleTap)
            } else {
                lastPenTapMs = t
            }
        }
        return true
    }

    // Some pens report the side button as a momentary vendor key click, not a held state, so it can't
    // drive the hold latch; fire the mapped gesture once per click, on the down, or on the up when
    // no down came. HONOR Magic-Pencil 4s -> 333. Lenovo Tab Pen Plus has one button whose firmware
    // sends a Lenovo code per gesture (600-604), nearly always as a lone up.
    // Redmi Smart Pen sends its two buttons as the plain page keys, so 92/93 stay claimable by a
    // hardware keyboard: an unmapped button falls through and still pages the note.
    private val penButtonTapKeycodes = setOf(333, 600, 601, 602, 603, 604, 92, 93)
    private var penTapDownCode = 0
    private fun onPenButtonTapKey(e: android.view.KeyEvent): Boolean {
        val action = when (e.keyCode) {
            android.view.KeyEvent.KEYCODE_PAGE_UP -> preferences.stylusButton1Tap
            android.view.KeyEvent.KEYCODE_PAGE_DOWN -> preferences.stylusButton2Tap
            else -> preferences.stylusButtonTap
        }
        if (action == "none") return false
        when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> {
                penTapDownCode = e.keyCode
                dispatchTapGesture(action)
            }
            android.view.KeyEvent.ACTION_UP ->
                if (penTapDownCode == e.keyCode) penTapDownCode = 0 else dispatchTapGesture(action)
        }
        return true
    }

    // Held side buttons whose hardware also reports a quick click, so the user gets both (see
    // ButtonClick): a click runs the side button's tap action. OnePlus Pad Go 2 Stylo -> F21;
    // Xiaomi Focus Pen Pro, which has no button, sends its pinch -> BUTTON_7.
    private val penButtonClickKeycodes = setOf(
        android.view.KeyEvent.KEYCODE_F21,
        com.xnotes.canvas.InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE,
    )
    private fun onPenButtonClick(e: android.view.KeyEvent) {
        val clicks = StylusButtonLatch.clicks
        if (e.action == android.view.KeyEvent.ACTION_DOWN) {
            if (e.repeatCount == 0 && preferences.stylusButtonTap != "none") clicks.onPress(e.downTime)
        } else if (clicks.onRelease(e.eventTime) && !e.isCanceled) {
            dispatchTapGesture(preferences.stylusButtonTap)
        }
    }

    fun newNote() {
        AudioRecording.stopFor(this) // closing the note places its recording
        AudioPlayback.closeFor(this)
        endReadOnly()
        saveViewState()
        flushAutosave()
        autosaveUri = null
        state.document = blankDocument().also { stampNewNoteDefaults(it) }
        shownUri = null
        rebuildPdfSource() // close the outgoing note's PDF source (a blank note has none)
        adoptOpenPdf(state.document) // and reclaim its temp PDF file now it's released
        history.clear()
        controller.clearSelection()
        controller.resetGestureState() // drop the outgoing note's fling/elastic so it can't bleed in
        clearPageSelection()
        state.invalidateAllCaches()
        state.relayout()
        installInitialView(null) // a fresh in-memory note: fit width
        refreshContent()
        view.requestRender()
        noteOpen = true // push the editor on top of backstage
    }

    // --- split view ---
    //
    // A split is two editors side by side, one per open file, each with its own toolbar. The primary
    // editor owns the arrangement (the secondary is a plain second instance that knows nothing about
    // it) and also owns the app-level chrome, so the backstage underneath always talks to the
    // primary. Which panes are drawn follows straight from [noteOpen]: both open is a split, one open
    // is that pane full-screen, neither is the backstage. Closing a pane is just its own [goHome].

    /** The second pane's editor while a split is open, else null. Only ever set on the primary. */
    var secondary: Editor? by mutableStateOf(null)
        private set

    /** The other pane's editor, from either side, while a split is open. */
    var sibling: Editor? = null
        private set

    /** The divider position, as the left or top pane's share of the split axis. */
    var splitRatio by mutableStateOf(0.5f)

    /** True while the second pane stands on the left or top, the first beside it. */
    var splitSwapped by mutableStateOf(false)

    /** The pane that keyboard shortcuts and the file/export actions act on. */
    var focusedPane by mutableStateOf(Pane.PRIMARY)

    /** True while two panes are open together. */
    val inSplit: Boolean get() = secondary?.noteOpen == true && noteOpen

    /** The editor a note-scoped action should run against: the focused pane while both are open,
     *  otherwise whichever pane still has a note. */
    val active: Editor
        get() {
            val other = secondary ?: return this
            if (focusedPane == Pane.SECONDARY && other.noteOpen) return other
            if (!noteOpen && other.noteOpen) return other
            return this
        }

    /** Every pane with a note open, first pane first. Empty on the backstage. */
    val openPanes: List<Editor>
        get() = listOfNotNull(takeIf { it.noteOpen }, secondary?.takeIf { it.noteOpen })

    /** Build the second pane on first use. It shares the temp dirs and the live settings with this
     *  one, and keeps its own document, history, canvas and session slot. */
    fun secondaryPane(): Editor = secondary ?: Editor(viewContext, Pane.SECONDARY).also {
        it.keyActions = keyActions // the shortcuts already resolve their target pane themselves
        it.sibling = this
        sibling = it
        secondaryStarted = false
        secondary = it
    }

    /** Give up on a second pane whose file never opened, so a failed split leaves no stray editor. */
    fun abandonSecondary() {
        val other = secondary ?: return
        if (other.noteOpen) return
        secondaryStarted = true // it is not coming, so let the release go through
        releaseClosedSecondary()
    }

    /** Give [pane] the keyboard and the file actions. */
    fun focusPane(pane: Pane) {
        if (focusedPane != pane) focusedPane = pane
    }

    /** Set once the second pane has actually had a document pushed onto it, so it is not released in
     *  the moment between being built and its file finishing its off-thread read. */
    private var secondaryStarted = false

    /**
     * Drop the second pane once it has no note open, releasing its canvas and GL surfaces. Called by
     * the shell after a pane closes; a no-op while the split is live or still loading.
     */
    fun releaseClosedSecondary() {
        val other = secondary ?: return
        if (other.noteOpen) { secondaryStarted = true; return }
        if (!secondaryStarted) return
        secondaryStarted = false
        com.xnotes.platform.MathRendering.removeListener(other.mathLanded)
        other.sibling = null
        sibling = null
        secondary = null
        focusedPane = Pane.PRIMARY
    }

    /** Close every open pane, so the backstage is what's left. */
    fun goHomeAll() {
        secondary?.goHome()
        goHome()
    }

    /** Pop back to backstage: detach the current note (flush autosave, drop the binding) and clear
     *  [noteOpen] so the editor is removed from the stack. The document stays as an inert buffer. */
    fun goHome() {
        if (!noteOpen) return
        setAutoScroll(false)
        // Closing the note places a recording still going, before the note is saved.
        AudioRecording.stopFor(this)
        infiniteOrNull?.let { AudioRecording.stopFor(it) }
        AudioPlayback.closeFor(this)
        infiniteOrNull?.let { AudioPlayback.closeFor(it) }
        // A canvas has none of the paged note's text sessions, autosave binding or thumbnails yet,
        // so leaving one is just popping the layer.
        if (canvasOpen) {
            infinite.commitText() // an open label goes down with what was typed
            flushCanvasThen(showOverlay = true) {
                val closed = canvasAutosaveUri
                canvasAutosaveUri = null
                canvasOpen = false
                noteOpen = false
                SyncManager.syncOnNoteExit(appContext, closed)
            }
            return
        }
        commitText() // commit an open text box before leaving (also hides its keyboard)
        flowText.endSession() // end any live flow caret (flushes typing, hides the keyboard)
        saveViewState() // remember this folder note's view before leaving
        flushThen(showOverlay = true) {
            // Regenerate this folder note's grid tile now that editing is done (off-thread, low priority);
            // a non-folder note (no autosave binding) isn't in the explorer, so there's nothing to do.
            autosaveUri?.let { uri -> autosaveScope.launch { regenerateClosedNoteThumb(uri) } }
            val closed = autosaveUri
            autosaveUri = null
            noteOpen = false
            endReadOnly()
            // Off the screen, with its last save in the file: a PDF's pages are drawn again now.
            releaseOpenPdf()
            com.xnotes.platform.PdfExports.kick()
            SyncManager.syncOnNoteExit(appContext, closed)
        }
    }
}
