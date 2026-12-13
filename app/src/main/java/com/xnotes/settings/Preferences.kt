package com.xnotes.settings

import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageSizeChoice
import com.xnotes.core.model.Rgba
import com.xnotes.core.util.NameTemplate
import org.json.JSONObject

/**
 * Global, document-independent preferences (spec 09 §4). Forgiving load: every
 * field falls back to its default if missing or malformed.
 */
data class Preferences(
    val uiAppearance: String = "dark", // "system" (follows OS dark/light) | "dark" | "light" | "oled"
    val materialMode: MaterialColourMode = MaterialColourMode.CUSTOM,
    val materialAccent: Rgba = DEFAULT_MATERIAL_ACCENT,
    val materialStyle: MaterialStyle = MaterialStyle.TONAL_SPOT,
    /** Material contrast level, -1 (reduced) .. 0 (standard) .. 1 (high). */
    val materialContrast: Double = 0.0,
    /** The surface seed; null takes the surfaces from the accent. */
    val materialSurface: Rgba? = DEFAULT_MATERIAL_SURFACE,
    val cornerStyle: CornerStyle = CornerStyle.SOFT,
    val toolbarLook: ToolbarLook = ToolbarLook(
        position = ToolbarPosition.BOTTOM,
        size = ToolbarSize.COMPACT,
        floating = true,
    ),
    /** Whether the chrome is drawn as liquid glass; off unless turned on. */
    val liquidGlass: Boolean = true,
    /** How tinted the glass is, from 0 (more clear) through [GLASS_DEFAULT] to 100 (more tinted). */
    val glassIntensity: Int = GLASS_DEFAULT,
    val hideWindowDecoration: Boolean = false,
    val pageColor: Rgba? = null, // null ⇒ follow theme paper
    val pageTemplatePdf: String? = null,
    val defaultTemplate: String = "color", // "color" | "pdf"
    val defaultPageSize: PageSize = PageSize.A4,
    /** Filename template for new notes; see [com.xnotes.core.util.NameTemplate]. */
    val newNoteNameTemplate: String = NameTemplate.DEFAULT,
    val defaultPageOrientation: Orientation = Orientation.PORTRAIT,
    /** Width of a [PageSize.CUSTOM] page, in millimetres. Ignored by every named size. */
    val customPageWidthMm: Double = 210.0,
    /** Height of a [PageSize.CUSTOM] page, in millimetres. Ignored by every named size. */
    val customPageHeightMm: Double = 297.0,
    /** Whether a finger draws (true) or pans (false, default). The stylus always draws. */
    val fingerDraws: Boolean = false,
    /** Panning allowed while zoom is locked: "single" (default) | "double" | "none". */
    val zoomLockPan: String = "single",
    /** Whether holding a freehand ink stroke still snaps it to a recognized shape. */
    val detectShapes: Boolean = true,
    /** Tool the stylus side button activates while held; "none" disables it. */
    val penButtonTool: String = "eraser",
    /** Tool a two-button pen's second side button activates while held; "none" disables it. */
    val penButton2Tool: String = "pan",
    /** Whether the side-button tool also activates during hover (no contact needed); eraser/pan only. */
    val penButtonHover: Boolean = false,
    /** Action mapped to a clean two-finger tap; "none" (default) disables it. */
    val twoFingerTap: String = "none",
    /** Action mapped to a clean three-finger tap; "none" (default) disables it. */
    val threeFingerTap: String = "none",
    /** Action mapped to a clean four-finger tap; the debug menu unless changed. */
    val fourFingerTap: String = "debug",
    /** Action mapped to a stylus barrel double-tap (pens with no side button, e.g. Huawei M-Pencil
     *  whose double-tap arrives as keycode 718); "none" (default) disables it. */
    val stylusDoubleTap: String = "none",
    /** Action mapped to a click of the first side button, for pens that report one as a key
     *  (HONOR's 333, Lenovo's 600-604, OnePlus, Xiaomi, Redmi's page up); "none" (default) disables it. */
    val stylusButtonTap: String = "none",
    /** Action mapped to a click of the second side button (Redmi's page down); "none" disables it. */
    val stylusButton2Tap: String = "none",
    /** Whether the volume keys turn pages in a note (up for the previous page, down for the next). */
    val volumeKeysTurnPages: Boolean = false,
    /** Horizontal margin (px) on each side of the page column; 0 ⇒ fit-width fills the screen. */
    val sideMargin: Double = 16.0,
    /** Whether the hairline outline around every page is left undrawn. */
    val hidePageBorders: Boolean = false,
    /** User zoom floor: when enabled, no zoom path goes below [minZoomPercent]%. */
    val minZoomEnabled: Boolean = false,
    val minZoomPercent: Int = 50,
    /** User zoom ceiling: when enabled, no zoom path goes above [maxZoomPercent]%. */
    val maxZoomEnabled: Boolean = false,
    val maxZoomPercent: Int = 400,
    /** Infinite canvas zoom range, as percentages. Far wider than a page's, since a canvas is
     *  read at both a wall's scale and a hair's. */
    val canvasMinZoomPercent: Int = 2,
    val canvasMaxZoomPercent: Int = 6400,
    /** Memory (MB) the page caches may hold, or 0 to size it to the device ([com.xnotes.canvas.CacheBudget]). */
    val cacheMemoryMb: Int = 0,
    /** Memory (MB) the tabs off screen may hold, or 0 to size it to the heap ([com.xnotes.core.tabs.TabBudget]). */
    val tabMemoryMb: Int = 0,
    /** Whether wet ink keeps off the front buffer, so every stroke takes the ordinary canvas path. */
    val disableFrontBuffering: Boolean = false,
    /** Open in fullscreen; null ⇒ auto (on unless the display has a camera cutout). */
    val startFullscreen: Boolean? = null,
    /** Open every file in a tab of its own; off unless turned on. */
    val openInTabs: Boolean = false,
    /** Hold the screen awake while a note or canvas is open. */
    val keepScreenOn: Boolean = false,
    /** A flick keeps the page gliding after the finger lifts. */
    val scrollMomentum: Boolean = true,
    /** An imported Helix code theme's file path, or null for the built-in colours. */
    val codeThemePath: String? = null,
    /** The imported code theme's original file name, shown in preferences. */
    val codeThemeName: String? = null,
    /** Language "Paste as Code" assigns to pasted blocks; "plain" pastes unhighlighted. */
    val defaultCodeLanguage: String = "cpp",
    /** Language the format bar's code toggle last applied; "" until a language is picked. */
    val lastCodeLanguage: String = "",
    /** Whether typed markdown markers (# - ** `) convert the text as you write. */
    val markdownInput: Boolean = true,
    /** Whether typing "/" at a word start opens the command menu. */
    val slashCommands: Boolean = true,
    /** Layouts the explorer header's switcher offers, in switcher order. */
    val switcherLayouts: List<ExplorerLayout> = ExplorerLayout.entries,
    val sidebarRecent: Boolean = true,
    val sidebarPinned: Boolean = true,
    val sidebarColours: Boolean = true,
    val sidebarTrash: Boolean = true,
    /** Where Home opens: "top" (the notes folder), "last" (the folder last shown) or "shelves" (the notes folder under Recent and Pinned). */
    val homeOpensTo: String = "top",
    /** How the explorer writes dates: "relative" (2 days ago), "day" (Wed 17:30) or "date" (16 Sep 2026). */
    val dateStyle: String = "day",
    /** Tapping a file previews it instead of opening it. */
    val tapPreviews: Boolean = false,
    /** What an imported PDF becomes: "ask" each time, "pdf" (kept as the PDF) or "note". */
    val importPdfAs: String = "ask",
    /** Days a deleted item waits in Trash: 0 deletes at once, [TRASH_FOREVER] keeps it until Trash is emptied. */
    val trashDays: Int = 30,
    /** Each folder keeps its own view instead of every folder sharing one. */
    val perFolderViews: Boolean = false,
    val showFolderCounts: Boolean = true,
    val showExtensions: Boolean = false,
    /** Whether an exported PDF gets a bookmark for each heading of the note's text. */
    val pdfHeadingBookmarks: Boolean = true,
    /** The View menu's autoscroll speed in tenths of a paper millimetre per second; autoscroll itself always starts off. */
    val autoScrollSpeed: Int = AUTOSCROLL_DEFAULT,
) {
    /**
     * A new note's page size in document pixels. A named size is laid out under
     * [defaultPageOrientation]; a custom one is taken as typed, since the two fields already say
     * which way round the page goes.
     */
    fun newPagePixels(dpi: Int = PageSize.DEFAULT_DPI): Pair<Double, Double> = defaultPageChoice.pixels(dpi)

    /** The default page size, orientation and custom sides as one choice. */
    val defaultPageChoice: PageSizeChoice
        get() = PageSizeChoice(defaultPageSize, defaultPageOrientation, customPageWidthMm, customPageHeightMm)

    fun toJson(): JSONObject = JSONObject()
        .put("ui_appearance", uiAppearance)
        .put("hide
