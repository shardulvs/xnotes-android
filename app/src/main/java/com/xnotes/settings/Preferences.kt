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
    val uiAppearance: String = "system", // "system" (follows OS dark/light) | "dark" | "light" | "oled" | "aurora" | "aurora_light"
    /** Whether Aurora's gradient drifts. On unless turned off; a live stroke and battery
     *  saver still it either way. */
    val auroraAnimation: Boolean = true,
    val materialMode: MaterialColourMode = MaterialColourMode.CUSTOM,
    val materialAccent: Rgba = DEFAULT_MATERIAL_ACCENT,
    val materialStyle: MaterialStyle = MaterialStyle.TONAL_SPOT,
    /** Material contrast level, -1 (reduced) .. 0 (standard) .. 1 (high). */
    val materialContrast: Double = 0.0,
    /** The surface seed; null takes the surfaces from the accent. */
    val materialSurface: Rgba? = DEFAULT_MATERIAL_SURFACE,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val toolbarLook: ToolbarLook = ToolbarLook(),
    /** Whether the chrome is drawn as liquid glass; off unless turned on. */
    val liquidGlass: Boolean = false,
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
    /** Action mapped to a Xiaomi Focus Pen Pro barrel double-press (195, delivered only while a
     *  Pencil Engine session is held); pen/eraser unless changed, "none" disables it. */
    val focusPenDoublePress: String = "pen_eraser",
    /** Action mapped to a Focus Pen Pro slide up the barrel (196); the next ink colour unless changed. */
    val focusPenSlideUp: String = "color_next",
    /** Action mapped to a Focus Pen Pro slide down the barrel (197); the previous ink colour unless changed. */
    val focusPenSlideDown: String = "color_previous",
    /** Whether the slides' move from width steps to ink colours has been offered to saved settings
     *  once; after that a width mapping is the user's own choice and stays. */
    val focusPenSlideColourDefaultSeen: Boolean = true,
    /** Whether the double-press's move from the previous-tool eraser toggle to pen/eraser
     *  alone has been offered to saved settings once; after that a toggle mapping is the
     *  user's own choice and stays. */
    val focusPenDoublePressDefaultSeen: Boolean = true,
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
        .put("aurora_animation", auroraAnimation)
        .put("hide_window_decoration", hideWindowDecoration)
        .put("page_color", pageColor?.let { Rgba.toHex(it) } ?: JSONObject.NULL)
        .put("page_template_pdf", pageTemplatePdf ?: JSONObject.NULL)
        .put("default_template", defaultTemplate)
        .put("default_page_size", defaultPageSize.displayName)
        .put("new_note_name_template", newNoteNameTemplate)
        .put("default_page_orientation", defaultPageOrientation.toName())
        .put("custom_page_width_mm", customPageWidthMm)
        .put("custom_page_height_mm", customPageHeightMm)
        .put("finger_draws", fingerDraws)
        .put("zoom_lock_pan", zoomLockPan)
        .put("detect_shapes", detectShapes)
        .put("pen_button_tool", penButtonTool)
        .put("pen_button_2_tool", penButton2Tool)
        .put("pen_button_hover", penButtonHover)
        .put("two_finger_tap", twoFingerTap)
        .put("three_finger_tap", threeFingerTap)
        .put("four_finger_tap", fourFingerTap)
        .put("stylus_double_tap", stylusDoubleTap)
        .put("stylus_button_tap", stylusButtonTap)
        .put("stylus_button_2_tap", stylusButton2Tap)
        .put("focus_pen_double_press", focusPenDoublePress)
        .put("focus_pen_slide_up", focusPenSlideUp)
        .put("focus_pen_slide_down", focusPenSlideDown)
        .put("focus_pen_slide_colour_default", focusPenSlideColourDefaultSeen)
        .put("focus_pen_double_press_default", focusPenDoublePressDefaultSeen)
        .put("volume_keys_turn_pages", volumeKeysTurnPages)
        .put("side_margin", sideMargin)
        .put("hide_page_borders", hidePageBorders)
        .put("min_zoom_enabled", minZoomEnabled)
        .put("min_zoom_percent", minZoomPercent)
        .put("max_zoom_enabled", maxZoomEnabled)
        .put("max_zoom_percent", maxZoomPercent)
        .put("canvas_min_zoom_percent", canvasMinZoomPercent)
        .put("canvas_max_zoom_percent", canvasMaxZoomPercent)
        .put("cache_memory_mb", cacheMemoryMb)
        .put("tab_memory_mb", tabMemoryMb)
        .put("disable_front_buffering", disableFrontBuffering)
        .apply {
            // Saved in the single and dual tone shape older versions read: no surface is single tone.
            val custom = materialMode == MaterialColourMode.CUSTOM
            if (custom) put("material_mode", if (materialSurface == null) "single" else "dual")
            if (custom || materialAccent != DEFAULT_MATERIAL_ACCENT) {
                put("material_single_seed", Rgba.toHex(materialAccent)).put("material_dual_seed", Rgba.toHex(materialAccent))
            }
            if (custom) put("material_seed", Rgba.toHex(materialAccent))
            if (custom && materialSurface != null) put("material_dual_tone", true)
            if (materialStyle != MaterialStyle.TONAL_SPOT) put("material_style", materialStyle.id)
            if (materialContrast != 0.0) put("material_contrast", materialContrast)
            if (materialSurface == null) put("material_surface_auto", true)
            else if (custom || materialSurface != DEFAULT_MATERIAL_SURFACE) put("material_surface_seed", Rgba.toHex(materialSurface))
            if (cornerStyle != CornerStyle.ROUNDED) put("corner_style", cornerStyle.id)
            if (toolbarLook.position != ToolbarPosition.TOP) put("toolbar_position", toolbarLook.position.id)
            if (toolbarLook.size != ToolbarSize.REGULAR) put("toolbar_size", toolbarLook.size.id)
            if (toolbarLook.floating) put("toolbar_floating", true)
            if (liquidGlass) put("liquid_glass", true)
            if (glassIntensity != GLASS_DEFAULT) put("glass_intensity", glassIntensity)
            startFullscreen?.let { put("start_fullscreen", it) }
            if (openInTabs) put("open_in_tabs", true)
            if (keepScreenOn) put("keep_screen_on", true)
            if (!scrollMomentum) put("scroll_momentum", false)
            codeThemePath?.let { put("code_theme_path", it) }
            codeThemeName?.let { put("code_theme_name", it) }
            put("default_code_language", defaultCodeLanguage)
            lastCodeLanguage.takeIf { it.isNotEmpty() }?.let { put("last_code_language", it) }
            put("markdown_input", markdownInput)
            put("slash_commands", slashCommands)
        }
        .put("switcher_layouts", org.json.JSONArray().apply { switcherLayouts.forEach { put(it.id) } })
        .put("sidebar_recent", sidebarRecent)
        .put("sidebar_pinned", sidebarPinned)
        .put("sidebar_colours", sidebarColours)
        .put("sidebar_trash", sidebarTrash)
        .put("home_opens_to", homeOpensTo)
        .put("date_style", dateStyle)
        .put("tap_previews", tapPreviews)
        .put("import_pdf_as", importPdfAs)
        .put("trash_days", trashDays)
        .put("per_folder_views", perFolderViews)
        .put("show_folder_counts", showFolderCounts)
        .put("show_extensions", showExtensions)
        .put("pdf_heading_bookmarks", pdfHeadingBookmarks)
        .put("autoscroll_speed", autoScrollSpeed)

    companion object {
        /** The accent a two-tone setting saved without a seed of its own has always loaded as. */
        val LEGACY_ACCENT = Rgba(0, 230, 118, 255)
        /** Bubblegum, the default theme: the launcher icon's pink over its violet. */
        val DEFAULT_MATERIAL_ACCENT = Rgba(255, 107, 154, 255)
        val DEFAULT_MATERIAL_SURFACE = Rgba(122, 92, 255, 255)

        /** The accent a single-tone setting saved without a seed of its own loads as. */
        private val SINGLE_TONE_ACCENT = Rgba(244, 67, 54, 255)

        /** Morning, the default two-tone theme before Bubblegum. */
        private val MORNING_ACCENT = Rgba(154, 124, 66, 255)
        private val MORNING_SURFACE = Rgba(61, 117, 230, 255)

        /** [glassIntensity] at the middle of its slider, where it starts. */
        const val GLASS_DEFAULT = 50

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
                .let { if (it in setOf("dark", "light", "oled", "aurora", "aurora_light")) it else "system" }
            val template = o.optString("default_template", "color").let { if (it == "pdf") "pdf" else "color" }
            val zoomLockPan = o.optString("zoom_lock_pan", "single").let { if (it == "double" || it == "none") it else "single" }
            val tapActions = setOf("none", "undo", "redo", "toggle_pan", "toggle_eraser", "toggle_lasso", "toggle_previous", "hide_tabs", "debug", "width_up", "width_down", "color_next", "color_previous", "pen_eraser")
            fun tapAction(key: String, default: String = "none") = o.optString(key, default).let { if (it in tapActions) it else default }
            // The slides stepped the width when they first shipped and cycle the ink now. Settings
            // saved with that untouched pair move over once; any other mapping, and a width pair
            // chosen again afterwards (the marker is written either way), is kept as it stands.
            val savedSlideUp = tapAction("focus_pen_slide_up", "color_next")
            val savedSlideDown = tapAction("focus_pen_slide_down", "color_previous")
            val slidesRecolour = !o.has("focus_pen_slide_colour_default") &&
                savedSlideUp == "width_up" && savedSlideDown == "width_down"
            // Likewise the double-press: it first shipped on the ordinary eraser toggle, which
            // returns to the previous tool, and goes between the pen and the eraser alone now.
            val savedDoublePress = tapAction("focus_pen_double_press", "pen_eraser")
            val doublePressNarrows = !o.has("focus_pen_double_press_default") && savedDoublePress == "toggle_eraser"
            val legacySeed = Rgba.fromHex(o.optString("material_seed"))
            val legacyDual = o.optBoolean("material_dual_tone", false)
            val savedMode = o.optString("material_mode").takeIf { it == "system" || it == "single" || it == "dual" }
            // Single and dual tone are one custom mode now: single tone is the one without a surface colour.
            val singleTone = savedMode == "single" || (savedMode == null && !legacyDual && legacySeed != null)
            val materialMode = when {
                savedMode != null -> if (savedMode == "system") MaterialColourMode.SYSTEM else MaterialColourMode.CUSTOM
                legacyDual || legacySeed != null -> MaterialColourMode.CUSTOM
                else -> MaterialColourMode.SYSTEM
            }
            val legacyDualAccent = legacySeed ?: Rgba.fromHex(o.optString("accent_color")) ?: LEGACY_ACCENT
            var dualSeed = Rgba.fromHex(o.optString("material_dual_seed"))
                ?: if (legacyDual) legacyDualAccent else DEFAULT_MATERIAL_ACCENT
            var surfaceSeed = Rgba.fromHex(o.optString("material_surface_seed"))
                ?: if (legacyDual && !o.has("material_mode")) Rgba(33, 150, 243, 255) else DEFAULT_MATERIAL_SURFACE
            // Settings that kept Morning while it was the default never wrote its accent; they move to Bubblegum.
            if (!o.has("material_dual_seed") && dualSeed == MORNING_ACCENT && surfaceSeed == MORNING_SURFACE) {
                dualSeed = DEFAULT_MATERIAL_ACCENT
                surfaceSeed = DEFAULT_MATERIAL_SURFACE
            }
            return Preferences(
                uiAppearance = appearance,
                auroraAnimation = o.optBoolean("aurora_animation", true),
                materialMode = materialMode,
                materialAccent = if (!singleTone) dualSeed
                else Rgba.fromHex(o.optString("material_single_seed")) ?: legacySeed ?: SINGLE_TONE_ACCENT,
                materialStyle = MaterialStyle.fromId(o.optString("material_style")),
                materialContrast = o.optDouble("material_contrast", 0.0).takeIf { it in -1.0..1.0 } ?: 0.0,
                materialSurface = surfaceSeed.takeUnless { singleTone || o.optBoolean("material_surface_auto", false) },
                cornerStyle = CornerStyle.fromId(o.optString("corner_style")),
                toolbarLook = ToolbarLook(
                    position = ToolbarPosition.fromId(o.optString("toolbar_position")),
                    size = ToolbarSize.fromId(o.optString("toolbar_size")),
                    floating = o.optBoolean("toolbar_floating", false),
                ),
                liquidGlass = o.optBoolean("liquid_glass", false),
                glassIntensity = o.optInt("glass_intensity", GLASS_DEFAULT).coerceIn(0, 100),
                hideWindowDecoration = o.optBoolean("hide_window_decoration", false),
                pageColor = if (o.isNull("page_color")) null else Rgba.fromHex(o.optString("page_color")),
                pageTemplatePdf = if (o.isNull("page_template_pdf")) null else o.optString("page_template_pdf").ifEmpty { null },
                defaultTemplate = template,
                defaultPageSize = PageSize.fromName(o.optString("default_page_size", "A4")),
                newNoteNameTemplate = o.optString("new_note_name_template", NameTemplate.DEFAULT)
                    .ifBlank { NameTemplate.DEFAULT },
                defaultPageOrientation = Orientation.fromName(o.optString("default_page_orientation", "portrait")),
                customPageWidthMm = o.optDouble("custom_page_width_mm", 210.0)
                    .coerceIn(PageSize.CUSTOM_MIN_MM, PageSize.CUSTOM_MAX_MM),
                customPageHeightMm = o.optDouble("custom_page_height_mm", 297.0)
                    .coerceIn(PageSize.CUSTOM_MIN_MM, PageSize.CUSTOM_MAX_MM),
                fingerDraws = o.optBoolean("finger_draws", false),
                zoomLockPan = zoomLockPan,
                detectShapes = o.optBoolean("detect_shapes", true),
                penButtonTool = o.optString("pen_button_tool", "eraser").ifEmpty { "eraser" },
                penButton2Tool = o.optString("pen_button_2_tool", "pan").ifEmpty { "pan" },
                penButtonHover = o.optBoolean("pen_button_hover", false),
                twoFingerTap = tapAction("two_finger_tap"),
                threeFingerTap = tapAction("three_finger_tap"),
                fourFingerTap = tapAction("four_finger_tap", "debug"),
                stylusDoubleTap = tapAction("stylus_double_tap"),
                // Redmi's first button had its own setting before it became the first button's tap.
                stylusButtonTap = tapAction("stylus_button_tap").takeIf { it != "none" } ?: tapAction("stylus_button_1_tap"),
                stylusButton2Tap = tapAction("stylus_button_2_tap"),
                focusPenDoublePress = if (doublePressNarrows) "pen_eraser" else savedDoublePress,
                focusPenSlideUp = if (slidesRecolour) "color_next" else savedSlideUp,
                focusPenSlideDown = if (slidesRecolour) "color_previous" else savedSlideDown,
                focusPenSlideColourDefaultSeen = true,
                focusPenDoublePressDefaultSeen = true,
                volumeKeysTurnPages = o.optBoolean("volume_keys_turn_pages", false),
                sideMargin = o.optDouble("side_margin", 16.0).coerceIn(0.0, 80.0),
                hidePageBorders = o.optBoolean("hide_page_borders", false),
                minZoomEnabled = o.optBoolean("min_zoom_enabled", false),
                minZoomPercent = o.optInt("min_zoom_percent", 50).coerceIn(ZOOM_LIMIT_MIN_PCT, ZOOM_LIMIT_MAX_PCT),
                maxZoomEnabled = o.optBoolean("max_zoom_enabled", false),
                maxZoomPercent = o.optInt("max_zoom_percent", 400).coerceIn(ZOOM_LIMIT_MIN_PCT, ZOOM_LIMIT_MAX_PCT),
                canvasMinZoomPercent = o.optInt("canvas_min_zoom_percent", 2).coerceIn(1, 100),
                canvasMaxZoomPercent = o.optInt("canvas_max_zoom_percent", 6400).coerceIn(200, 100000),
                cacheMemoryMb = o.optInt("cache_memory_mb", 0).let {
                    if (it <= 0) 0 else it.coerceIn(com.xnotes.canvas.CacheBudget.MIN_MB, com.xnotes.canvas.CacheBudget.MAX_MB)
                },
                tabMemoryMb = o.optInt("tab_memory_mb", 0).let { if (it <= 0) 0 else it.coerceAtLeast(com.xnotes.core.tabs.TabBudget.MIN_MB) },
                disableFrontBuffering = o.optBoolean("disable_front_buffering", false),
                startFullscreen = if (o.has("start_fullscreen")) o.getBoolean("start_fullscreen") else null,
                openInTabs = o.optBoolean("open_in_tabs", false),
                keepScreenOn = o.optBoolean("keep_screen_on", false),
                scrollMomentum = o.optBoolean("scroll_momentum", true),
                codeThemePath = o.optString("code_theme_path").ifEmpty { null },
                codeThemeName = o.optString("code_theme_name").ifEmpty { null },
                defaultCodeLanguage = o.optString("default_code_language", "cpp")
                    .lowercase().trim().ifEmpty { "cpp" },
                lastCodeLanguage = o.optString("last_code_language").lowercase().trim(),
                markdownInput = o.optBoolean("markdown_input", true),
                slashCommands = o.optBoolean("slash_commands", true),
                switcherLayouts = o.optJSONArray("switcher_layouts")?.let { a ->
                    (0 until a.length()).mapNotNull { ExplorerLayout.fromId(a.optString(it)) }.distinct()
                } ?: ExplorerLayout.entries,
                sidebarRecent = o.optBoolean("sidebar_recent", true),
                sidebarPinned = o.optBoolean("sidebar_pinned", true),
                sidebarColours = o.optBoolean("sidebar_colours", true),
                sidebarTrash = o.optBoolean("sidebar_trash", true),
                homeOpensTo = o.optString("home_opens_to", "top").let { if (it == "last" || it == "shelves") it else "top" },
                dateStyle = o.optString("date_style", "day").let { if (it == "relative" || it == "date") it else "day" },
                tapPreviews = o.optBoolean("tap_previews", false),
                importPdfAs = o.optString("import_pdf_as", "ask").let { if (it == "pdf" || it == "note") it else "ask" },
                trashDays = o.optInt("trash_days", 30).let { if (it == TRASH_FOREVER || it in 0..365) it else 30 },
                perFolderViews = o.optBoolean("per_folder_views", false),
                showFolderCounts = o.optBoolean("show_folder_counts", true),
                showExtensions = o.optBoolean("show_extensions", false),
                pdfHeadingBookmarks = o.optBoolean("pdf_heading_bookmarks", true),
                autoScrollSpeed = o.optInt("autoscroll_speed", AUTOSCROLL_DEFAULT).coerceIn(AUTOSCROLL_MIN, AUTOSCROLL_MAX),
            )
        }
    }
}
