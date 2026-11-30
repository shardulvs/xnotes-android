package com.xnotes.settings

import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageSizeChoice
import com.xnotes.core.model.Rgba
import com.xnotes.core.util.NameTemplate
import com.xnotes.sync.CloudService
import com.xnotes.sync.CloudServices
import org.json.JSONObject

/** What a swipe on Home can do: show or hide the sidebar, step up a folder, or back into the one just left. */
val HOME_SWIPES = listOf("sidebar_open", "sidebar_close", "folder_up", "folder_deeper", "none")

/**
 * Global, document-independent preferences (spec 09 §4). Forgiving load: every
 * field falls back to its default if missing or malformed.
 */
data class Preferences(
    val uiAppearance: String = "system", // "system" (follows OS dark/light) | "dark" | "light" | "oled"
    val materialMode: MaterialColourMode = MaterialColourMode.DUAL,
    val materialSingleSeed: Rgba = DEFAULT_MATERIAL_SINGLE,
    val materialDualSeed: Rgba = DEFAULT_MATERIAL_DUAL,
    val materialStyle: MaterialStyle = MaterialStyle.TONAL_SPOT,
    /** Material contrast level, -1 (reduced) .. 0 (standard) .. 1 (high). */
    val materialContrast: Double = 0.0,
    /** Shift of the chrome surfaces behind the pages, -1 (darker) .. 0 (theme) .. 1 (brighter). */
    val backgroundBrightness: Double = 0.0,
    val materialSurfaceSeed: Rgba = DEFAULT_MATERIAL_SURFACE,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val toolbarLook: ToolbarLook = ToolbarLook(),
    val hideWindowDecoration: Boolean = false,
    val pageColor: Rgba? = null, // null ⇒ follow theme paper
    val pageTemplatePdf: String? = null,
    val defaultTemplate: String = "color", // "color" | "pdf"
    val defaultPageSize: PageSize = PageSize.A4,
    /** Filename template for new notes; see [com.xnotes.core.util.NameTemplate]. */
    val newNoteNameTemplate: String = NameTemplate.DEFAULT,
    /** Tool id armed in a new note; empty keeps the tool in use. */
    val newNoteTool: String = "",
    val defaultPageOrientation: Orientation = Orientation.PORTRAIT,
    /** Width of a [PageSize.CUSTOM] page, in millimetres. Ignored by every named size. */
    val customPageWidthMm: Double = 210.0,
    /** Height of a [PageSize.CUSTOM] page, in millimetres. Ignored by every named size. */
    val customPageHeightMm: Double = 297.0,
    /** Whether a finger draws (true) or pans (false, default). The stylus always draws. */
    val fingerDraws: Boolean = false,
    /** What a finger drag does while [fingerDraws] is off: "pan" (default) | "select" | "lasso" | "eraser". */
    val oneFingerDrag: String = "pan",
    /** What a two-finger drag does: "zoom" (default, pan and pinch zoom) | "select" | "lasso" | "eraser". */
    val twoFingerDrag: String = "zoom",
    /** Whether typing "$...$", "$$...$$", "\(...\)" or "\[...\]" turns it into an equation. */
    val mathInput: Boolean = true,
    /** Panning allowed while zoom is locked: "single" (default) | "double" | "none". */
    val zoomLockPan: String = "single",
    /** Whether holding a freehand ink stroke still snaps it to a recognized shape. */
    val detectShapes: Boolean = true,
    /** Whether rotating a selection snaps to the nearest 90 degrees. */
    val snapRotation90: Boolean = false,
    /** Language for handwriting-to-text (Convert to text): BCP-47 tag, "cs" (Czech) | "en" (English). */
    val ocrLanguage: String = "cs",
    /** Which handwritten-maths model converts ink to LaTeX (an id from the Sponka-Math-Models releases). */
    val mathModel: String = "pix2text-mfr",
    /** The custom LLM math option: an OpenAI-compatible base URL, model and prompt ("" = built-in). The key stays on the device. */
    val mathLlmUrl: String = "",
    val mathLlmModel: String = "",
    val mathLlmPrompt: String = "",
    /** On-device math model used instead of the custom LLM when there is no network; "" = none. */
    val mathLlmOffline: String = "",
    /** Tool the stylus side button activates while held; "none" disables it. */
    val penButtonTool: String = "eraser",
    /** Whether the side-button tool also activates during hover (no contact needed); eraser/pan only. */
    val penButtonHover: Boolean = false,
    /** Action mapped to a clean two-finger tap; "none" (default) disables it. */
    val twoFingerTap: String = "none",
    /** Action mapped to a clean three-finger tap; "none" (default) disables it. */
    val threeFingerTap: String = "none",
    /** Action mapped to a stylus barrel double-tap (pens with no side button, e.g. Huawei M-Pencil
     *  whose double-tap arrives as keycode 718); "none" (default) disables it. */
    val stylusDoubleTap: String = "none",
    /** Action mapped to a momentary stylus side-button click (pens that report the button as a vendor
     *  key press rather than a held state, e.g. HONOR Magic-Pencil whose click arrives as keycode
     *  333); "none" (default) disables it. */
    val stylusButtonTap: String = "none",
    /** Action mapped to the first page-key side button (keycode 92); "none" disables it. */
    val stylusButton1Tap: String = "none",
    /** Action mapped to the second page-key side button (keycode 93); "none" disables it. */
    val stylusButton2Tap: String = "none",
    /** Whether the volume keys turn pages in a note (up for the previous page, down for the next). */
    val volumeKeysTurnPages: Boolean = false,
    /** Keep the screen from sleeping while the app is open. */
    val keepScreenOn: Boolean = false,
    /** Sliders get - and + buttons that move them one step. */
    val sliderButtons: Boolean = true,
    /** While a note or canvas is open, the Back button does nothing, so a stray press can't leave it. */
    val disableBackButton: Boolean = false,
    /** Look for a newer release on GitHub each time the app starts. */
    val checkUpdatesOnStartup: Boolean = true,
    /** Preferences open on a list of categories; off shows every setting in one long list. */
    val prefsCategories: Boolean = true,
    /** Whether the hairline outline around every page is left undrawn. */
    val hidePageBorders: Boolean = false,
    /** Whole pages of read-only files roll over like paper; notes keep theirs in their View settings. */
    val pageCurl: Boolean = false,
    /** Whether the floating zoom bar is drawn over the page or canvas. */
    val showZoomBar: Boolean = false,
    /** Whether the floating pencilcase bar of saved tools is drawn over the page or canvas. */
    val showPencilcase: Boolean = false,
    /** How a saved pen's thickness is marked on its pencilcase button: "none", "dot" or "number". */
    val pencilcaseWidthMark: String = "number",
    /** Whether the text margins are drawn on every page as dashed lines. */
    val showMargins: Boolean = false,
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
    /** Whether wet ink keeps off the front buffer, so every stroke takes the ordinary canvas path. */
    val disableFrontBuffering: Boolean = false,
    /** Open in fullscreen; null ⇒ auto (on unless the display has a camera cutout). */
    val startFullscreen: Boolean? = null,
    /** An imported Helix code theme's file path, or null for the built-in colours. */
    val codeThemePath: String? = null,
    /** The imported code theme's original file name, shown in preferences. */
    val codeThemeName: String? = null,
    /** Language "Paste as Code" assigns to pasted blocks; "plain" pastes unhighlighted. */
    val defaultCodeLanguage: String = "cpp",
    /** Language the format bar's code toggle last applied; "" until a language is picked. */
    val lastCodeLanguage: String = "",
    // Cloud sync (opt-in). Credentials live in each service's own encrypted store, not here.
    /** Id of the one [CloudService] that syncs, or [CloudServices.NONE]. */
    val cloudService: String = "none",
    /** The chosen sync folder per service id, so switching services keeps each one's folder. */
    val cloudFolders: Map<String, CloudFolder> = emptyMap(),
    val syncWifiOnly: Boolean = false,
    /** Minutes between background syncs; 0 means never. */
    val syncIntervalMinutes: Int = 1440,
    val syncOnNoteExit: Boolean = false,
    val syncOnAppOpen: Boolean = false,
    val syncOnAppClose: Boolean = false,
    /** Which way notes flow: "both", "up" (local to cloud), "down" (cloud to local), "off". */
    val syncDirection: String = "both",
    /** Keep the screen from sleeping while a sync runs with the app open. */
    val syncKeepScreenOn: Boolean = false,
    /** Whether typed markdown markers (# - ** `) convert the text as you write. */
    val markdownInput: Boolean = true,
    /** Whether typing "/" at a word start opens the command menu. */
    val slashCommands: Boolean = true,
    /** Whether callout titles follow the app language; off keeps them in English. */
    val translateCallouts: Boolean = true,
    /** Layouts the explorer header's switcher offers, in switcher order. */
    val switcherLayouts: List<ExplorerLayout> = ExplorerLayout.entries,
    val sidebarRecent: Boolean = true,
    val sidebarHidden: Boolean = true,
    val sidebarTemplates: Boolean = true,
    val sidebarPinned: Boolean = true,
    val sidebarColours: Boolean = true,
    val sidebarTrash: Boolean = true,
    val sidebarFiles: Boolean = true,
    val sidebarSync: Boolean = true,
    /** Whether the home sidebar floats on a rounded sheet off the screen's edges instead of sitting flush. */
    val sidebarFloating: Boolean = false,
    /** Where Home opens: "top" (the notes folder), "last" (the folder last shown) or "shelves" (the notes folder under Recent and Pinned). */
    val homeOpensTo: String = "top",
    /** What a swipe right / left on Home does: one of [HOME_SWIPES]. */
    val homeSwipeRight: String = "sidebar_open",
    val homeSwipeLeft: String = "sidebar_close",
    /** How the explorer writes dates: "relative" (2 days ago), "day" (Wed 17:30) or "date" (16 Sep 2026). */
    val dateStyle: String = "day",
    /** Clock style for times in the explorer: "system", "24" or "12". */
    val clock: String = "system",
    /** Tapping a file previews it instead of opening it. */
    val tapPreviews: Boolean = false,
    /** Days a deleted item waits in Trash: 0 deletes at once, [TRASH_FOREVER] keeps it until Trash is emptied. */
    val trashDays: Int = 30,
    /** Each folder keeps its own view instead of every folder sharing one. */
    val perFolderViews: Boolean = false,
    val showFolderCounts: Boolean = true,
    val showExtensions: Boolean = false,
    /** Hides files and folders whose name starts with a dot (.obsidian, .git) from the explorer. */
    val hideDotItems: Boolean = true,
    /** List files the app cannot open too; tapping one only says so. */
    val showUnsupported: Boolean = false,
    /** Document keys of files and folders hidden on this device; kept out of settings sync. */
    val hiddenItems: Set<String> = emptySet(),
    /** Lists the [hiddenItems] anyway, dimmed, so they can be unhidden. */
    val showHidden: Boolean = false,
    /** The button left of the reading islands' gear: "auto" (a bookmark when pages turn one at a time, else search), "bookmark", "search" or "none". */
    val readingQuickTool: String = "auto",
    /** The colours read-only files are shown in: one of [READER_THEMES]; "auto" follows the app theme. Never written to the file. */
    val readerTheme: String = "auto",
    /** The "custom" theme's page and text colours, as ARGB. */
    val readerCustomPaper: Int = 0xFFF5F0E6.toInt(),
    val readerCustomText: Int = 0xFF2B2B2B.toInt(),
    /** The paper look behind a book's text: one of [READER_PAPERS]. */
    val readerPaperLook: String = "plain",
    /** Whether a page turned one or two at a time slides across, and whether a tap near an edge turns it. */
    val readerTurnAnimation: Boolean = true,
    val readerTapToTurn: Boolean = true,
    /** How far through each read-only file the reader got, 0 to 1, by file name so it follows the file to other devices. */
    val readerPositions: Map<String, Float> = emptyMap(),
    /** Each read-only file's bookmarks, by file name. */
    val readerMarks: Map<String, List<ReaderMark>> = emptyMap(),
    /** The page a book is laid out on to be read: "screen" (this device's screen), "a6", "a5", "a4" or "letter". */
    val readerPageFormat: String = "screen",
    /** How read-only files are shown by default: one of [READER_VIEWS]. */
    val readerView: String = "scroll",
    /** The view a read-only file was given instead of [readerView], by file name. */
    val readerFileViews: Map<String, String> = emptyMap(),
    /** Whether a book's pages are turned sideways. */
    val readerLandscape: Boolean = false,
    /** A book's text size, in percent. */
    val readerTextZoom: Int = 100,
    /** Whether an exported PDF gets a bookmark for each heading of the note's text. */
    val pdfHeadingBookmarks: Boolean = true,
    /** Whether a PDF export keeps the room pages are expanded by; off, every page exports at its paper size. */
    val pdfIncludeExpand: Boolean = true,
    /** Shape chips and picker pages, by key, left out of the shape popup. */
    val hiddenShapes: Set<String> = emptySet(),
    /** Shape and connector pages and chips, by key, in the order the shape popup shows them; empty keeps the built-in order. */
    val shapeOrder: List<String> = emptyList(),
    /** The View menu's autoscroll speed in tenths of a paper millimetre per second; autoscroll itself always starts off. */
    val autoScrollSpeed: Int = AUTOSCROLL_DEFAULT,
) {
    /**
     * A new note's page size in document pixels. A named size is laid out under
     * [orientation]; a custom one is taken as typed, since the two fields already say
     * which way round the page goes.
     */
    fun newPagePixels(dpi: Int = PageSize.DEFAULT_DPI): Pair<Double, Double> = defaultPageChoice.pixels(dpi)

    /** The default page size, orientation and custom sides as one choice. */
    val defaultPageChoice: PageSizeChoice
        get() = PageSizeChoice(defaultPageSize, defaultPageOrientation, customPageWidthMm, customPageHeightMm)

    fun toJson(): JSONObject = JSONObject()
        .put("ui_appearance", uiAppearance)
        .put("hide_window_decoration", hideWindowDecoration)
        .put("page_color", pageColor?.let { Rgba.toHex(it) } ?: JSONObject.NULL)
        .put("page_template_pdf", pageTemplatePdf ?: JSONObject.NULL)
        .put("default_template", defaultTemplate)
        .put("default_page_size", defaultPageSize.displayName)
        .put("new_note_name_template", newNoteNameTemplate)
        .put("new_note_tool", newNoteTool)
        .put("default_page_orientation", defaultPageOrientation.toName())
        .put("custom_page_width_mm", customPageWidthMm)
        .put("custom_page_height_mm", customPageHeightMm)
        .put("finger_draws", fingerDraws)
        .put("one_finger_drag", oneFingerDrag)
        .put("two_finger_drag", twoFingerDrag)
        .put("math_input", mathInput)
        .put("zoom_lock_pan", zoomLockPan)
        .put("detect_shapes", detectShapes)
        .put("snap_rotation_90", snapRotation90)
        .put("ocr_language", ocrLanguage)
        .put("math_model", mathModel)
        .put("math_llm_url", mathLlmUrl)
        .put("math_llm_model", mathLlmModel)
        .put("math_llm_prompt", mathLlmPrompt)
        .put("math_llm_offline", mathLlmOffline)
        .put("pen_button_tool", penButtonTool)
        .put("pen_button_hover", penButtonHover)
        .put("two_finger_tap", twoFingerTap)
        .put("three_finger_tap", threeFingerTap)
        .put("stylus_double_tap", stylusDoubleTap)
        .put("stylus_button_tap", stylusButtonTap)
        .put("stylus_button_1_tap", stylusButton1Tap)
        .put("stylus_button_2_tap", stylusButton2Tap)
        .put("volume_keys_turn_pages", volumeKeysTurnPages)
        .put("keep_screen_on", keepScreenOn)
        .put("slider_buttons", sliderButtons)
        .put("disable_back_button", disableBackButton)
        .put("check_updates_on_startup", checkUpdatesOnStartup)
        .put("prefs_categories", prefsCategories)
        .put("hide_page_borders", hidePageBorders)
        .put("page_curl", pageCurl)
        .put("show_zoom_bar", showZoomBar)
        .put("show_pencilcase", showPencilcase)
        .put("pencilcase_width_mark", pencilcaseWidthMark)
        .put("show_margins", showMargins)
        .put("min_zoom_enabled", minZoomEnabled)
        .put("min_zoom_percent", minZoomPercent)
        .put("max_zoom_enabled", maxZoomEnabled)
        .put("max_zoom_percent", maxZoomPercent)
        .put("canvas_min_zoom_percent", canvasMinZoomPercent)
        .put("canvas_max_zoom_percent", canvasMaxZoomPercent)
        .put("cache_memory_mb", cacheMemoryMb)
        .put("disable_front_buffering", disableFrontBuffering)
        .apply {
            if (materialMode != MaterialColourMode.SYSTEM) put("material_mode", materialMode.id)
            if (materialSingleSeed != DEFAULT_MATERIAL_SINGLE) put("material_single_seed", Rgba.toHex(materialSingleSeed))
            if (materialDualSeed != DEFAULT_MATERIAL_DUAL) put("material_dual_seed", Rgba.toHex(materialDualSeed))
            // Keep the active colours readable by versions with a shared accent seed.
            when (materialMode) {
                MaterialColourMode.SYSTEM -> Unit
                MaterialColourMode.SINGLE -> put("material_seed", Rgba.toHex(materialSingleSeed))
                MaterialColourMode.DUAL -> put("material_seed", Rgba.toHex(materialDualSeed)).put("material_dual_tone", true)
            }
            if (materialStyle != MaterialStyle.TONAL_SPOT) put("material_style", materialStyle.id)
            if (materialContrast != 0.0) put("material_contrast", materialContrast)
            if (backgroundBrightness != 0.0) put("background_brightness", backgroundBrightness)
            if (materialMode == MaterialColourMode.DUAL || materialSurfaceSeed != DEFAULT_MATERIAL_SURFACE) {
                put("material_surface_seed", Rgba.toHex(materialSurfaceSeed))
            }
            if (cornerStyle != CornerStyle.ROUNDED) put("corner_style", cornerStyle.id)
            if (toolbarLook.position != ToolbarPosition.TOP) put("toolbar_position", toolbarLook.position.id)
            if (toolbarLook.size != ToolbarSize.REGULAR) put("toolbar_size", toolbarLook.size.id)
            if (toolbarLook.floating) put("toolbar_floating", true)
            startFullscreen?.let { put("start_fullscreen", it) }
            codeThemePath?.let { put("code_theme_path", it) }
            codeThemeName?.let { put("code_theme_name", it) }
            put("default_code_language", defaultCodeLanguage)
            lastCodeLanguage.takeIf { it.isNotEmpty() }?.let { put("last_code_language", it) }
            put("cloud_service", cloudService)
            put("cloud_folders", JSONObject().apply {
                cloudFolders.forEach { (service, f) -> put(service, JSONObject().put("id", f.id).put("name", f.name)) }
            })
            put("sync_wifi_only", syncWifiOnly)
            put("sync_interval_minutes", syncIntervalMinutes)
            // Older versions read "Never" (0) as 15 minutes; their off switch keeps them off.
            put("sync_auto", syncIntervalMinutes != 0)
            put("sync_on_note_exit", syncOnNoteExit)
            put("sync_on_app_open", syncOnAppOpen)
            put("sync_on_app_close", syncOnAppClose)
            put("sync_direction", syncDirection)
            put("sync_keep_screen_on", syncKeepScreenOn)
            put("markdown_input", markdownInput)
            put("slash_commands", slashCommands)
            put("translate_callouts", translateCallouts)
        }
        .put("switcher_layouts", org.json.JSONArray().apply { switcherLayouts.forEach { put(it.id) } })
        .put("sidebar_recent", sidebarRecent)
        .put("sidebar_hidden", sidebarHidden)
        .put("sidebar_templates", sidebarTemplates)
        .put("sidebar_pinned", sidebarPinned)
        .put("sidebar_colours", sidebarColours)
        .put("sidebar_trash", sidebarTrash)
        .put("sidebar_floating", sidebarFloating)
        .put("sidebar_files", sidebarFiles)
        .put("sidebar_sync", sidebarSync)
        .put("home_opens_to", homeOpensTo)
        .put("home_swipe_right", homeSwipeRight)
        .put("home_swipe_left", homeSwipeLeft)
        .put("date_style", dateStyle)
        .put("clock", clock)
        .put("tap_previews", tapPreviews)
        .put("trash_days", trashDays)
        .put("per_folder_views", perFolderViews)
        .put("show_folder_counts", showFolderCounts)
        .put("show_extensions", showExtensions)
        .put("hide_dot_items", hideDotItems)
        .put("show_unsupported", showUnsupported)
        .put("hidden_items", org.json.JSONArray(hiddenItems.sorted()))
        .put("show_hidden", showHidden)
        .put("reading_quick_tool", readingQuickTool)
        .put("reader_theme", readerTheme)
        .put("reader_custom_paper", readerCustomPaper)
        .put("reader_custom_text", readerCustomText)
        .put("reader_paper_look", readerPaperLook)
        .put("reader_turn_animation", readerTurnAnimation)
        .put("reader_tap_to_turn", readerTapToTurn)
        .put("reader_positions", JSONObject(readerPositions.mapValues { it.value.toDouble() }))
        .put("reader_marks", JSONObject().apply {
            readerMarks.forEach { (file, marks) -> put(file, org.json.JSONArray(marks.map { JSONObject().put("at", it.at.toDouble()).put("label", it.label) })) }
        })
        .put("reader_page_format", readerPageFormat)
        .put("reader_view", readerView)
        .put("reader_file_views", JSONObject(readerFileViews))
        .put("reader_landscape", readerLandscape)
        .put("reader_text_zoom", readerTextZoom)
        .put("pdf_heading_bookmarks", pdfHeadingBookmarks)
        .put("pdf_include_expand", pdfIncludeExpand)
        .apply { if (hiddenShapes.isNotEmpty()) put("hidden_shapes", org.json.JSONArray(hiddenShapes.sorted())) }
        .apply { if (shapeOrder.isNotEmpty()) put("shape_order", org.json.JSONArray(shapeOrder)) }
        .put("autoscroll_speed", autoScrollSpeed)

    companion object {
        /** The page formats a book can be laid out on, in the order they are offered. */
        val READER_PAGE_FORMATS = listOf("screen", "a6", "a5", "a4", "letter")

        /** One long scroll, pages down or across, one page at a time, two side by side, or the first alone then pairs. */
        val READER_VIEWS = listOf("scroll", "vertical", "horizontal", "single", "double", "cover")

        val READER_THEMES = listOf("auto", "light", "sepia", "gray", "dark", "black", "custom")

        val READER_PAPERS = listOf("plain", "grain", "old")

        /** The accent a two-tone setting saved without a seed of its own has always loaded as. */
        val LEGACY_ACCENT = Rgba(0, 230, 118, 255)
        val DEFAULT_MATERIAL_SINGLE = Rgba(244, 67, 54, 255)
        /** Bubblegum, the default two-tone theme: the launcher icon's pink over its violet. */
        val DEFAULT_MATERIAL_DUAL = Rgba(255, 107, 154, 255)
        val DEFAULT_MATERIAL_SURFACE = Rgba(122, 92, 255, 255)

        /** Morning, the default two-tone theme before Bubblegum. */
        private val MORNING_ACCENT = Rgba(154, 124, 66, 255)
        private val MORNING_SURFACE = Rgba(61, 117, 230, 255)

        /** [trashDays] for keeping deleted items until Trash is emptied by hand. */
        const val TRASH_FOREVER = -1

        /** [autoScrollSpeed] bounds and default, in tenths of a mm per second. */
        const val AUTOSCROLL_MIN = 1
        const val AUTOSCROLL_MAX = 100
        const val AUTOSCROLL_DEFAULT = 20

        /** Settable range of the min/max zoom limits, in percent (within the hard zoom bounds). */
        const val ZOOM_LIMIT_MIN_PCT = 20
        const val ZOOM_LIMIT_MAX_PCT = 1600

        fun fromJson(o: JSONObject?): Preferences {
            if (o == null) return Preferences()
            val appearance = o.optString("ui_appearance", "system")
                .let { if (it == "dark" || it == "light" || it == "oled") it else "system" }
            val template = o.optString("default_template", "color").let { if (it == "pdf") "pdf" else "color" }
            val zoomLockPan = o.optString("zoom_lock_pan", "single").let { if (it == "double" || it == "none") it else "single" }
            val tapActions = setOf("none", "undo", "redo", "toggle_pan", "toggle_eraser", "toggle_lasso", "toggle_previous")
            val fingerTools = setOf("select", "lasso", "eraser")
            fun tapAction(key: String) = o.optString(key, "none").let { if (it in tapActions) it else "none" }
            val legacySeed = Rgba.fromHex(o.optString("material_seed"))
            val legacyDual = o.optBoolean("material_dual_tone", false)
            val materialMode = MaterialColourMode.fromId(o.optString("material_mode")) ?: when {
                legacyDual -> MaterialColourMode.DUAL
                legacySeed != null -> MaterialColourMode.SINGLE
                else -> MaterialColourMode.SYSTEM
            }
            val legacyDualAccent = legacySeed ?: Rgba.fromHex(o.optString("accent_color")) ?: LEGACY_ACCENT
            var dualSeed = Rgba.fromHex(o.optString("material_dual_seed"))
                ?: if (legacyDual) legacyDualAccent else DEFAULT_MATERIAL_DUAL
            var surfaceSeed = Rgba.fromHex(o.optString("material_surface_seed"))
                ?: if (legacyDual && !o.has("material_mode")) Rgba(33, 150, 243, 255) else DEFAULT_MATERIAL_SURFACE
            // Settings that kept Morning while it was the default never wrote its accent; they move to Bubblegum.
            if (!o.has("material_dual_seed") && dualSeed == MORNING_ACCENT && surfaceSeed == MORNING_SURFACE) {
                dualSeed = DEFAULT_MATERIAL_DUAL
                surfaceSeed = DEFAULT_MATERIAL_SURFACE
            }
            return Preferences(
                uiAppearance = appearance,
                materialMode = materialMode,
                materialSingleSeed = Rgba.fromHex(o.optString("material_single_seed"))
                    ?: legacySeed?.takeIf { !legacyDual } ?: DEFAULT_MATERIAL_SINGLE,
                materialDualSeed = dualSeed,
                materialStyle = MaterialStyle.fromId(o.optString("material_style")),
                materialContrast = o.optDouble("material_contrast", 0.0).takeIf { it in -1.0..1.0 } ?: 0.0,
                backgroundBrightness = o.optDouble("background_brightness", 0.0).takeIf { it in -1.0..1.0 } ?: 0.0,
                materialSurfaceSeed = surfaceSeed,
                cornerStyle = CornerStyle.fromId(o.optString("corner_style")),
                toolbarLook = ToolbarLook(
                    position = ToolbarPosition.fromId(o.optString("toolbar_position")),
                    size = ToolbarSize.fromId(o.optString("toolbar_size")),
                    floating = o.optBoolean("toolbar_floating", false),
                ),
                hideWindowDecoration = o.optBoolean("hide_window_decoration", false),
                pageColor = if (o.isNull("page_color")) null else Rgba.fromHex(o.optString("page_color")),
                pageTemplatePdf = if (o.isNull("page_template_pdf")) null else o.optString("page_template_pdf").ifEmpty { null },
                defaultTemplate = template,
                defaultPageSize = PageSize.fromName(o.optString("default_page_size", "A4")),
                newNoteNameTemplate = o.optString("new_note_name_template", NameTemplate.DEFAULT)
                    .ifBlank { NameTemplate.DEFAULT },
                newNoteTool = o.optString("new_note_tool", ""),
                defaultPageOrientation = Orientation.fromName(o.optString("default_page_orientation", "portrait")),
                customPageWidthMm = o.optDouble("custom_page_width_mm", 210.0)
                    .coerceIn(PageSize.CUSTOM_MIN_MM, PageSize.CUSTOM_MAX_MM),
                customPageHeightMm = o.optDouble("custom_page_height_mm", 297.0)
                    .coerceIn(PageSize.CUSTOM_MIN_MM, PageSize.CUSTOM_MAX_MM),
                fingerDraws = o.optBoolean("finger_draws", false),
                oneFingerDrag = o.optString("one_finger_drag", "pan").let { if (it in fingerTools) it else "pan" },
                twoFingerDrag = o.optString("two_finger_drag", "zoom").let { if (it in fingerTools) it else "zoom" },
                mathInput = o.optBoolean("math_input", true),
                zoomLockPan = zoomLockPan,
                detectShapes = o.optBoolean("detect_shapes", true),
                snapRotation90 = o.optBoolean("snap_rotation_90", false),
                ocrLanguage = o.optString("ocr_language", "cs").ifEmpty { "cs" },
                mathModel = o.optString("math_model", "pix2text-mfr").ifEmpty { "pix2text-mfr" },
                mathLlmUrl = o.optString("math_llm_url", ""),
                mathLlmModel = o.optString("math_llm_model", ""),
                mathLlmPrompt = o.optString("math_llm_prompt", ""),
                mathLlmOffline = o.optString("math_llm_offline", ""),
                penButtonTool = o.optString("pen_button_tool", "eraser").ifEmpty { "eraser" },
                penButtonHover = o.optBoolean("pen_button_hover", false),
                twoFingerTap = tapAction("two_finger_tap"),
                threeFingerTap = tapAction("three_finger_tap"),
                stylusDoubleTap = tapAction("stylus_double_tap"),
                stylusButtonTap = tapAction("stylus_button_tap"),
                stylusButton1Tap = tapAction("stylus_button_1_tap"),
                stylusButton2Tap = tapAction("stylus_button_2_tap"),
                volumeKeysTurnPages = o.optBoolean("volume_keys_turn_pages", false),
                keepScreenOn = o.optBoolean("keep_screen_on", false),
                sliderButtons = o.optBoolean("slider_buttons", true),
                disableBackButton = o.optBoolean("disable_back_button", false),
                checkUpdatesOnStartup = o.optBoolean("check_updates_on_startup", true),
                prefsCategories = o.optBoolean("prefs_categories", true),
                hidePageBorders = o.optBoolean("hide_page_borders", false),
                pageCurl = o.optBoolean("page_curl", false),
                showZoomBar = o.optBoolean("show_zoom_bar", false),
                showPencilcase = o.optBoolean("show_pencilcase", false),
                pencilcaseWidthMark = o.optString("pencilcase_width_mark", "number").let { if (it == "none" || it == "dot") it else "number" },
                showMargins = o.optBoolean("show_margins", false),
                minZoomEnabled = o.optBoolean("min_zoom_enabled", false),
                minZoomPercent = o.optInt("min_zoom_percent", 50).coerceIn(ZOOM_LIMIT_MIN_PCT, ZOOM_LIMIT_MAX_PCT),
                maxZoomEnabled = o.optBoolean("max_zoom_enabled", false),
                maxZoomPercent = o.optInt("max_zoom_percent", 400).coerceIn(ZOOM_LIMIT_MIN_PCT, ZOOM_LIMIT_MAX_PCT),
                canvasMinZoomPercent = o.optInt("canvas_min_zoom_percent", 2).coerceIn(1, 100),
                canvasMaxZoomPercent = o.optInt("canvas_max_zoom_percent", 6400).coerceIn(200, 100000),
                cacheMemoryMb = o.optInt("cache_memory_mb", 0).let {
                    if (it <= 0) 0 else it.coerceIn(com.xnotes.canvas.CacheBudget.MIN_MB, com.xnotes.canvas.CacheBudget.MAX_MB)
                },
                disableFrontBuffering = o.optBoolean("disable_front_buffering", false),
                startFullscreen = if (o.has("start_fullscreen")) o.getBoolean("start_fullscreen") else null,
                codeThemePath = o.optString("code_theme_path").ifEmpty { null },
                codeThemeName = o.optString("code_theme_name").ifEmpty { null },
                defaultCodeLanguage = o.optString("default_code_language", "cpp")
                    .lowercase().trim().ifEmpty { "cpp" },
                lastCodeLanguage = o.optString("last_code_language").lowercase().trim(),
                // The filen_* fallbacks read settings saved before sync supported more than one service.
                cloudService = o.optString("cloud_service", if (o.optBoolean("filen_sync_enabled", false)) "filen" else "none"),
                cloudFolders = o.optJSONObject("cloud_folders")?.let { f ->
                    f.keys().asSequence().mapNotNull { k -> f.optJSONObject(k)?.let { k to CloudFolder(it.optString("id"), it.optString("name")) } }.toMap()
                } ?: o.optString("filen_folder_uuid").takeIf { it.isNotEmpty() }
                    ?.let { mapOf("filen" to CloudFolder(it, o.optString("filen_folder_name"))) }.orEmpty(),
                syncWifiOnly = o.optBoolean("sync_wifi_only", o.optBoolean("filen_wifi_only", false)),
                // The old "Automatically" switch turned off is now the "Never" interval.
                syncIntervalMinutes = if (!o.optBoolean("sync_auto", o.optBoolean("filen_auto_sync", true))) 0
                    else o.optInt("sync_interval_minutes", o.optInt("filen_sync_interval_minutes", 1440)).let { if (it == 0) 0 else it.coerceIn(15, 1440) },
                syncOnNoteExit = o.optBoolean("sync_on_note_exit", o.optBoolean("filen_sync_on_note_exit", false)),
                syncOnAppOpen = o.optBoolean("sync_on_app_open", o.optBoolean("filen_sync_on_app_open", false)),
                syncOnAppClose = o.optBoolean("sync_on_app_close", false),
                syncDirection = o.optString("sync_direction", o.optString("filen_sync_direction", "both"))
                    .let { if (it == "up" || it == "down" || it == "off") it else "both" },
                syncKeepScreenOn = o.optBoolean("sync_keep_screen_on", false),
                markdownInput = o.optBoolean("markdown_input", true),
                slashCommands = o.optBoolean("slash_commands", true),
                translateCallouts = o.optBoolean("translate_callouts", true),
                switcherLayouts = o.optJSONArray("switcher_layouts")?.let { a ->
                    (0 until a.length()).mapNotNull { ExplorerLayout.fromId(a.optString(it)) }.distinct()
                } ?: ExplorerLayout.entries,
                sidebarRecent = o.optBoolean("sidebar_recent", true),
                sidebarHidden = o.optBoolean("sidebar_hidden", true),
                sidebarTemplates = o.optBoolean("sidebar_templates", true),
                sidebarPinned = o.optBoolean("sidebar_pinned", true),
                sidebarColours = o.optBoolean("sidebar_colours", true),
                sidebarTrash = o.optBoolean("sidebar_trash", true),
                sidebarFloating = o.optBoolean("sidebar_floating", false),
                sidebarFiles = o.optBoolean("sidebar_files", true),
                sidebarSync = o.optBoolean("sidebar_sync", true),
                homeOpensTo = o.optString("home_opens_to", "top").let { if (it == "last" || it == "shelves") it else "top" },
                homeSwipeRight = o.optString("home_swipe_right", "sidebar_open").takeIf { it in HOME_SWIPES } ?: "sidebar_open",
                homeSwipeLeft = o.optString("home_swipe_left", "sidebar_close").takeIf { it in HOME_SWIPES } ?: "sidebar_close",
                dateStyle = o.optString("date_style", "day").let { if (it == "relative" || it == "date") it else "day" },
                clock = o.optString("clock", "system").let { if (it == "24" || it == "12") it else "system" },
                tapPreviews = o.optBoolean("tap_previews", false),
                trashDays = o.optInt("trash_days", 30).let { if (it == TRASH_FOREVER || it in 0..365) it else 30 },
                perFolderViews = o.optBoolean("per_folder_views", false),
                showFolderCounts = o.optBoolean("show_folder_counts", true),
                showExtensions = o.optBoolean("show_extensions", false),
                hideDotItems = o.optBoolean("hide_dot_items", true),
                showUnsupported = o.optBoolean("show_unsupported", false),
                hiddenItems = o.optJSONArray("hidden_items")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifEmpty { null } }.toSet() }.orEmpty(),
                showHidden = o.optBoolean("show_hidden", false),
                readingQuickTool = o.optString("reading_quick_tool", "auto").let { if (it in listOf("bookmark", "search", "none")) it else "auto" },
                // The old light/dark switch becomes the theme it picked.
                readerTheme = o.optString("reader_theme", if (!o.has("reader_dark")) "auto" else if (o.optBoolean("reader_dark")) "dark" else "light")
                    .let { if (it in READER_THEMES) it else "auto" },
                readerCustomPaper = o.optInt("reader_custom_paper", 0xFFF5F0E6.toInt()),
                readerCustomText = o.optInt("reader_custom_text", 0xFF2B2B2B.toInt()),
                readerPaperLook = o.optString("reader_paper_look", "plain").let { if (it in READER_PAPERS) it else "plain" },
                readerTurnAnimation = o.optBoolean("reader_turn_animation", true),
                readerTapToTurn = o.optBoolean("reader_tap_to_turn", true),
                readerPositions = o.optJSONObject("reader_positions")?.let { f ->
                    f.keys().asSequence().associateWith { f.optDouble(it, 0.0).toFloat().coerceIn(0f, 1f) }
                }.orEmpty(),
                readerMarks = o.optJSONObject("reader_marks")?.let { f ->
                    f.keys().asSequence().associateWith { k ->
                        val a = f.optJSONArray(k) ?: org.json.JSONArray()
                        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { ReaderMark(it.optDouble("at", 0.0).toFloat().coerceIn(0f, 1f), it.optString("label")) } }
                    }
                }.orEmpty(),
                readerPageFormat = o.optString("reader_page_format", "screen").let { if (it in READER_PAGE_FORMATS) it else "screen" },
                readerView = o.optString("reader_view", "scroll").let { if (it in READER_VIEWS) it else "scroll" },
                readerFileViews = o.optJSONObject("reader_file_views")?.let { f ->
                    f.keys().asSequence().mapNotNull { k -> f.optString(k).takeIf { it in READER_VIEWS }?.let { k to it } }.toMap()
                }.orEmpty(),
                readerLandscape = o.optBoolean("reader_landscape", false),
                readerTextZoom = o.optInt("reader_text_zoom", 100).coerceIn(25, 300),
                pdfHeadingBookmarks = o.optBoolean("pdf_heading_bookmarks", true),
                pdfIncludeExpand = o.optBoolean("pdf_include_expand", true),
                hiddenShapes = o.optJSONArray("hidden_shapes")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifEmpty { null } }.toSet() }.orEmpty(),
                shapeOrder = o.optJSONArray("shape_order")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifEmpty { null } } }.orEmpty(),
                autoScrollSpeed = o.optInt("autoscroll_speed", AUTOSCROLL_DEFAULT).coerceIn(AUTOSCROLL_MIN, AUTOSCROLL_MAX),
            )
        }
    }
}

/** A cloud folder picked for sync: the service's folder id and the path shown in preferences. */
data class CloudFolder(val id: String, val name: String)

/** A place marked in a read-only file: how far through it, 0 to 1, and its name. */
data class ReaderMark(val at: Float, val label: String)
