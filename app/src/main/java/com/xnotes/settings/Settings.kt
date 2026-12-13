package com.xnotes.settings

import com.xnotes.core.model.BoxDefaults
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.infinite.CanvasBackground
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TapeMode
import com.xnotes.core.model.TapePattern
import com.xnotes.core.pal.FontFace
import com.xnotes.core.text.FlowDefaults
import com.xnotes.core.text.FlowMargins
import com.xnotes.core.text.TableBorders
import com.xnotes.core.text.TableDefaults
import com.xnotes.core.text.TableStyle
import com.xnotes.core.tools.EraseMode
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.MarkupMode
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.core.tools.ToolbarLayout
import org.json.JSONArray
import org.json.JSONObject

/**
 * How the in-app explorer orders entries. The chosen key sorts within each group (folders first,
 * then files); [ExplorerView.descending] flips the direction.
 */
enum class ExplorerSortKey(val id: String) {
    NAME("name"),
    MODIFIED("modified"),
    CREATED("created"),
    SIZE("size");

    companion object {
        fun fromId(id: String): ExplorerSortKey = entries.firstOrNull { it.id == id } ?: MODIFIED
    }
}

/** A folder pinned to the home sidebar: its tree document uri and the name to show. */
data class PinnedFolder(val uri: String, val name: String)

/** All persistent non-document state (spec 09 §2). */
data class Settings(
    /** View-menu defaults while the app is light, and while it is dark or OLED; only their PDF filters differ. */
    val viewDefaultsLight: com.xnotes.canvas.ViewSettings = com.xnotes.canvas.ViewSettings.factory(dark = false),
    val viewDefaultsDark: com.xnotes.canvas.ViewSettings = com.xnotes.canvas.ViewSettings.factory(dark = true),
    val tools: Map<Tool, ToolConfig> = emptyMap(),
    val shapeConfig: ShapeConfig = ShapeConfig(),
    /** The toolbar swatches while the app is dark, and while it is light; slot for slot partners. */
    val toolbarColorsDark: List<Rgba> = InkPalette.dark,
    val toolbarColorsLight: List<Rgba> = InkPalette.light,
    val toolbarColorCount: Int = 5,
    val toolbarLayout: ToolbarLayout = ToolbarLayout.DEFAULT,
    /** The infinite canvas's own bar. A separate layout because the two hold different items. */
    val canvasToolbarLayout: ToolbarLayout = ToolbarLayout.CANVAS_DEFAULT,
    /** Whether canvases show the minimap; one switch for every canvas. */
    val canvasMinimap: Boolean = true,
    val activeColor: Int = 0,
    /** The tool armed when the app was last paused, re-armed on the next launch. */
    val lastTool: Tool = Tool.DEFAULT,
    val recentColors: List<Rgba> = emptyList(),
    /** The colour circles of each [SwatchRole] the user recoloured; the rest keep their defaults. */
    val swatches: Map<SwatchRole, List<Rgba>> = emptyMap(),
    /** Persisted SAF tree URI for the in-app file explorer's root folder, or null. */
    val browseRoot: String? = null,
    /** Whether the next launch opens the home screen (true) or the last-open note (false). */
    val startOnHome: Boolean = true,
    val sidebarVisible: Boolean = false,
    /** On wide screens, whether the home sidebar is collapsed to its icon rail. */
    val backstageRail: Boolean = false,
    /** Folders pinned to the home sidebar on this device, in pin order. */
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    /** How the explorer shows a folder, for every folder or for those without a view of their own. */
    val explorerView: ExplorerView = ExplorerView(),
    /** Views set in one folder only, keyed by the folder's document key; used when views are per folder. */
    val folderViews: Map<String, ExplorerView> = emptyMap(),
    /** Notes and canvases opened on this device, newest first. */
    val recentDocs: List<RecentDoc> = emptyList(),
    /** The explorer folder last shown, so Home can open there again. */
    val lastFolder: String? = null,
    val renderScale: Double = 1.0,
    /** All Pages style stamped onto every newly created note; empty ⇒ none saved. */
    val newNoteStyle: PageStyle = PageStyle(),
    /** Flow (text tool) defaults stamped onto every newly created note; null ⇒ none saved (the device's factory). */
    val newNoteFlow: FlowDefaults? = null,
    /** What a new text box starts as; null is the factory's. */
    val textBox: BoxDefaults? = null,
    /** Background stamped onto every newly created canvas; null ⇒ none saved. */
    val newCanvasBackground: CanvasBackground? = null,
    /** Size and look the insert-table dialog starts from ("Default for new tables"). */
    val newTable: TableDefaults = TableDefaults(),
    val prefs: Preferences = Preferences(),
    /** One-shot flag: the first-run stylus check (which may auto-enable finger-draw) has run. */
    val fingerDrawAutoChecked: Boolean = false,
    /** One-shot flag: the first edit of a PDF has asked whether its saving may show a notification. */
    val pdfNotificationsAsked: Boolean = false,
) {
    fun configFor(tool: Tool): ToolConfig = tools[tool] ?: ToolDefaults.configFor(tool)

    fun toolbarColors(dark: Boolean): List<Rgba> = if (dark) toolbarColorsDark else toolbarColorsLight

    fun viewDefaults(dark: Boolean): com.xnotes.canvas.ViewSettings = if (dark) viewDefaultsDark else viewDefaultsLight

    /** Save [vs] as the [dark] theme's View defaults; the other theme takes its layout too. */
    fun withViewDefaults(dark: Boolean, vs: com.xnotes.canvas.ViewSettings): Settings =
        if (dark) copy(viewDefaultsDark = vs, viewDefaultsLight = viewDefaultsLight.withLayoutOf(vs))
        else copy(viewDefaultsLight = vs, viewDefaultsDark = viewDefaultsDark.withLayoutOf(vs))

    /** Push a colour to the front of recent colours, de-duped, capped at 24. */
    fun rememberColor(c: Rgba): Settings =
        copy(recentColors = (listOf(c) + recentColors.filter { it != c }).take(24))

    fun swatchesFor(role: SwatchRole): List<Rgba> = swatches[role] ?: role.defaults

    fun withSwatch(role: SwatchRole, index: Int, color: Rgba): Settings {
        val current = swatchesFor(role)
        if (index !in current.indices) return this
        return copy(swatches = swatches + (role to current.toMutableList().also { it[index] = color }))
    }

    fun toJson(): JSONObject {
        val toolsObj = JSONObject()
        for (tool in ToolDefaults.persistedTools) {
            toolsObj.put(tool.id, toolConfigJson(configFor(tool)))
        }
        toolsObj.put("shape", shapeConfigJson(shapeConfig))
        return JSONObject()
            .put("tools", toolsObj)
            .put("stabilization_defaults_version", STABILIZATION_DEFAULTS_VERSION)
            .put("toolbar_colors", JSONArray().apply { toolbarColorsDark.forEach { put(rgbaArr(it)) } })
            .put("toolbar_colors_light", JSONArray().apply { toolbarColorsLight.forEach { put(rgbaArr(it)) } })
            .put("toolbar_color_count", toolbarColorCount)
            .put("toolbar_layout", toolbarLayoutJson(toolbarLayout))
            .put("canvas_toolbar_layout", toolbarLayoutJson(canvasToolbarLayout))
            .put("canvas_minimap", canvasMinimap)
            .put("active_color", activeColor)
            .put("last_tool", lastTool.id)
            .put("recent_colors", JSONArray().apply { recentColors.forEach { put(rgbaArr(it)) } })
            .apply {
                if (swatches.isNotEmpty()) put("swatches", JSONObject().apply {
                    swatches.forEach { (role, colors) -> put(role.id, JSONArray().apply { colors.forEach { put(rgbaArr(it)) } }) }
                })
            }
            .apply { browseRoot?.let { put("browse_root", it) } }
            .put("start_on_home", startOnHome)
            .put("sidebar_visible", sidebarVisible)
            .put("backstage_rail", backstageRail)
            .put("pinned_folders", JSONArray().apply { pinnedFolders.forEach { put(JSONObject().put("uri", it.uri).put("name", it.name)) } })
            .put("explorer_view", explorerView.toJson())
            .put("folder_views", JSONObject().apply { folderViews.forEach { (k, v) -> put(k, v.toJson()) } })
            .put("recent_docs", JSONArray().apply { recentDocs.forEach { put(JSONObject().put("uri", it.uri).put("name", it.name).put("opened", it.opened)) } })
            .apply { lastFolder?.let { put("last_folder", it) } }
            .put("render_scale", renderScale)
            .apply { if (!newNoteStyle.isEmpty) put("new_note_style", pageStyleJson(newNoteStyle)) }
            .apply { newNoteFlow?.let { put("new_note_flow", flowDefaultsJson(it)) } }
            .apply { textBox?.let { put("text_box", boxDefaultsJson(it)) } }
            .apply { newCanvasBackground?.let { put("new_canvas_background", canvasBackgroundJson(it)) } }
            .apply { if (!newTable.isFactory) put("new_table", tableDefaultsJson(newTable)) }
            .put("prefs", prefs.toJson())
            .put("view_defaults_light", com.xnotes.platform.ViewSettingsJson.write(JSONObject(), viewDefaultsLight, com.xnotes.canvas.ViewSettings.factory(dark = false)))
            .put("view_defaults_dark", com.xnotes.platform.ViewSettingsJson.write(JSONObject(), viewDefaultsDark, com.xnotes.canvas.ViewSettings.factory(dark = true)))
            .put("finger_draw_auto_checked", fingerDrawAutoChecked)
            .put("pdf_notifications_asked", pdfNotificationsAsked)
    }

    companion object {
        private const val STABILIZATION_DEFAULTS_VERSION = 1

        fun fromJson(o: JSONObject): Settings {
            val toolsObj = o.optJSONObject("tools")
            val tools = HashMap<Tool, ToolConfig>()
            if (toolsObj != null) {
                for (tool in ToolDefaults.persistedTools) {
                    toolsObj.optJSONObject(tool.id)?.let { tools[tool] = toolConfig(it, tool) }
                }
            }
            if (o.optInt("stabilization_defaults_version", 0) < STABILIZATION_DEFAULTS_VERSION) {
                for (tool in ToolDefaults.stabilizationDefaultTools) {
                    tools[tool]?.let { tools[tool] = it.copy(stabilize = true) }
                }
            }
            val shape = toolsObj?.optJSONObject("shape")?.let { shapeConfig(it) } ?: ShapeConfig()

            val (darkColors, lightColors) = toolbarColors(o)
            val (viewLight, viewDark) = viewDefaults(o)

            return Settings(
                viewDefaultsLight = viewLight,
                viewDefaultsDark = viewDark,
                tools = tools,
                shapeConfig = shape,
                toolbarColorsDark = darkColors,
                toolbarColorsLight = lightColors,
                toolbarColorCount = o.optInt("toolbar_color_count", 5).coerceIn(1, InkPalette.MAX_SWATCHES),
                toolbarLayout = toolbarLayout(o.optJSONObject("toolbar_layout")),
                canvasToolbarLayout = toolbarLayout(
                    o.optJSONObject("canvas_toolbar_layout"),
                    ToolbarLayout.CANVAS_ITEMS,
                    ToolbarLayout.CANVAS_DEFAULT,
                ),
                canvasMinimap = o.optBoolean("canvas_minimap", true),
                activeColor = o.optInt("active_color", 0).coerceIn(0, InkPalette.MAX_SWATCHES - 1),
                // Only tools the toolbar can arm come back; a transient one (e.g. TEXT_BOX) would
                // leave the bar showing a tool the user never picked.
                lastTool = Tool.fromId(o.optString("last_tool", ""))
                    ?.takeIf { it in Tool.wheelOrder } ?: Tool.DEFAULT,
                recentColors = rgbaList(o.optJSONArray("recent_colors")).take(24),
                swatches = swatches(o.optJSONObject("swatches")),
                browseRoot = o.optString("browse_root", "").ifEmpty { null },
                startOnHome = o.optBoolean("start_on_home", true),
                sidebarVisible = o.optBoolean("sidebar_visible", false),
                backstageRail = o.optBoolean("backstage_rail", false),
                pinnedFolders = pinnedFolders(o.optJSONArray("pinned_folders")),
                explorerView = o.optJSONObject("explorer_view")?.let { ExplorerView.fromJson(it) } ?: ExplorerView(
                    sortKey = ExplorerSortKey.fromId(o.optString("explorer_sort_key", "modified")),
                    descending = o.optBoolean("explorer_sort_descending", true),
                ),
                folderViews = o.optJSONObject("folder_views")?.let { v -> v.keys().asSequence().associateWith { ExplorerView.fromJson(v.optJSONObject(it)) } }.orEmpty(),
                recentDocs = recentDocs(o.optJSONArray("recent_docs")),
                lastFolder = o.optString("last_folder", "").ifEmpty { null },
                renderScale = o.optDouble("render_scale", 1.0),
                newNoteStyle = pageStyle(o.optJSONObject("new_note_style")),
                newNoteFlow = o.optJSONObject("new_note_flow")?.let { flowDefaults(it) },
                textBox = o.optJSONObject("text_box")?.let { boxDefaults(it) },
                newCanvasBackground = canvasBackground(o.optJSONObject("new_canvas_background")),
                newTable = tableDefaults(o.optJSONObject("new_table")),
                prefs = Preferences.fromJson(o.optJSONObject("prefs")),
                fingerDrawAutoChecked = o.optBoolean("finger_draw_auto_checked", false),
                pdfNotificationsAsked = o.optBoolean("pdf_notifications_asked", false),
            )
        }

        /** Each saved role padded or cut to [SwatchRole.COUNT], filling gaps from its defaults. */
        private fun swatches(o: JSONObject?): Map<SwatchRole, List<Rgba>> {
            if (o == null) return emptyMap()
            return SwatchRole.entries.mapNotNull { role ->
                val saved = rgbaList(o.optJSONArray(role.id))
                if (saved.isEmpty()) null else role to List(SwatchRole.COUNT) { saved.getOrNull(it) ?: role.defaults[it] }
            }.toMap()
        }

        private fun recentDocs(a: JSONArray?): List<RecentDoc> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val uri = o.optString("uri", "").ifEmpty { return@mapNotNull null }
                RecentDoc(uri, o.optString("name", ""), o.optLong("opened", 0L))
            }
        }

        private fun pinnedFolders(a: JSONArray?): List<PinnedFolder> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val uri = o.optString("uri", "").ifEmpty { return@mapNotNull null }
                PinnedFolder(uri, o.optString("name", ""))
            }
        }

        /** The light and the dark View defaults. Settings from before the split kept one set for
         *  every theme: unless it held a colour filter, both themes take their factory filters. */
        private fun viewDefaults(o: JSONObject): Pair<com.xnotes.canvas.ViewSettings, com.xnotes.canvas.ViewSettings> {
            val light = com.xnotes.canvas.ViewSettings.factory(dark = false)
            val dark = com.xnotes.canvas.ViewSettings.factory(dark = true)
            if (o.has("view_defaults_light") || o.has("view_defaults_dark")) return Pair(
                o.optJSONObject("view_defaults_light")?.let { com.xnotes.platform.ViewSettingsJson.read(it, light) } ?: light,
                o.optJSONObject("view_defaults_dark")?.let { com.xnotes.platform.ViewSettingsJson.read(it, dark) } ?: dark,
            )
            val old = o.optJSONObject("view_defaults")?.let { com.xnotes.platform.ViewSettingsJson.read(it) }
                ?: legacyViewDefaults(o.optJSONObject("prefs"))
            return if (old.filtersOn) old to old else light.withLayoutOf(old) to dark.withLayoutOf(old)
        }

        /** Settings written before the View menu's Global tab: the old PDF dark-mode
         *  checkboxes seed the global invert / keep-images defaults. */
        private fun legacyViewDefaults(prefs: JSONObject?): com.xnotes.canvas.ViewSettings {
            if (prefs == null) return com.xnotes.canvas.ViewSettings()
            return com.xnotes.canvas.ViewSettings(
                invert = if (prefs.optBoolean("pdf_dark_mode", false)) 100 else 0,
                keepImages = prefs.optBoolean("pdf_keep_image_colors", false),
            )
        }

        private fun rgbaArr(c: Rgba) = JSONArray().put(c.r).put(c.g).put(c.b).put(c.a)

        private fun rgba(a: JSONArray?): Rgba? =
            a?.let { Rgba.fromList((0 until it.length()).map { i -> it.optInt(i, 0) }) }

        private fun pageStyleJson(s: PageStyle) = JSONObject()
            .apply { s.pageColor?.let { put("page_color", rgbaArr(it)) } }
            .apply { s.template?.let { put(if (it == PageTemplates.NONE || PageTemplates.isBuiltIn(it)) "pattern" else "template", it) } }
            .apply { s.patternColor?.let { put("pattern_color", rgbaArr(it)) } }
            .apply { s.spacing?.let { put("spacing", it) } }
            .apply { s.accentColor?.let { put("accent_color", rgbaArr(it)) } }
            .apply { s.params?.takeIf { it.isNotEmpty() }?.let { m -> put("params", JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }) } }
            .apply { s.colors?.takeIf { it.isNotEmpty() }?.let { m -> put("colors", JSONObject().apply { m.forEach { (k, v) -> put(k, rgbaArr(v)) } }) } }

        private fun pageStyle(o: JSONObject?): PageStyle {
            if (o == null) return PageStyle()
            val params = o.optJSONObject("params")?.let { j ->
                j.keys().asSequence().mapNotNull { k -> j.optDouble(k).takeIf { !it.isNaN() }?.let { k to it } }.toMap()
            }
            val colors = o.optJSONObject("colors")?.let { j ->
                j.keys().asSequence().mapNotNull { k -> rgba(j.optJSONArray(k))?.let { k to it } }.toMap()
            }
            return PageStyle(
                pageColor = rgba(o.optJSONArray("page_color")),
                template = o.optString("template", "").takeIf { it.isNotEmpty() }
                    ?: PagePattern.fromId(o.optString("pattern", ""))?.id,
                patternColor = rgba(o.optJSONArray("pattern_color")),
                spacing = if (o.has("spacing")) o.optDouble("spacing") else null,
                accentColor = rgba(o.optJSONArray("accent_color")),
                params = params?.takeIf { it.isNotEmpty() },
                colors = colors?.takeIf { it.isNotEmpty() },
            )
        }

        /** Written in full, like the canvas file's own copy: a canvas has no level to inherit
         *  from, so every field carries a real value. */
        private fun canvasBackgroundJson(b: CanvasBackground) = JSONObject()
            .put("pattern", b.pattern.id)
            .put("pattern_color", rgbaArr(b.patternColor))
            .put("spacing", b.spacing)
            .apply { b.paperColor?.let { put("paper_color", rgbaArr(it)) } }

        private fun canvasBackground(o: JSONObject?): CanvasBackground? {
            if (o == null) return null
            val d = CanvasBackground()
            return CanvasBackground(
                pattern = PagePattern.fromId(o.optString("pattern", "")) ?: d.pattern,
                patternColor = rgba(o.optJSONArray("pattern_color")) ?: d.patternColor,
                spacing = o.optDouble("spacing", d.spacing),
                paperColor = rgba(o.optJSONArray("paper_color")),
            )
        }

        private fun boxDefaultsJson(d: BoxDefaults) = JSONObject()
            .put("face", d.face.id)
            .put("size_pt", d.sizePt)
            .apply { d.color?.let { put("color", rgbaArr(it)) } }
            .apply { d.box.fill?.let { put("fill", rgbaArr(it)) } }
            .apply { d.box.border?.let { put("border", rgbaArr(it)) } }
            .put("border_width", d.box.borderWidth)
            .put("corner", d.box.corner)

        private fun boxDefaults(o: JSONObject): BoxDefaults {
            val d = BoxDefaults()
            return BoxDefaults(
                face = FontFace(o.optString("face", d.face.id)),
                sizePt = o.optDouble("size_pt", d.sizePt),
                color = rgba(o.optJSONArray("color")),
                box = BoxStyle(
                    fill = rgba(o.optJSONArray("fill")),
                    border = rgba(o.optJSONArray("border")),
                    borderWidth = o.optDouble("border_width", 0.0).coerceIn(0.0, BoxStyle.MAX_BORDER),
                    corner = o.optDouble("corner", 0.0).coerceIn(0.0, BoxStyle.MAX_CORNER),
                ),
            )
        }

        private fun flowDefaultsJson(d: FlowDefaults) = JSONObject()
            .put("face", d.face.id)
            .put("mono_face", d.monoFace.id)
            .put("size_pt", d.sizePt)
            .apply { d.color?.let { put("color", rgbaArr(it)) } }
            .put("margin_left_mm", d.margins.leftMm)
            .put("margin_top_mm", d.margins.topMm)
            .put("margin_right_mm", d.margins.rightMm)
            .put("margin_bottom_mm", d.margins.bottomMm)

        private fun flowDefaults(o: JSONObject): FlowDefaults {
            val d = FlowDefaults()
            return FlowDefaults(
                face = FontFace(o.optString("face", d.face.id)),
                monoFace = FontFace(o.optString("mono_face", d.monoFace.id)),
                sizePt = o.optDouble("size_pt", d.sizePt),
                color = rgba(o.optJSONArray("color")),
                margins = FlowMargins(
                    leftMm = o.optDouble("margin_left_mm", FlowMargins.DEFAULT_MM),
                    topMm = o.optDouble("margin_top_mm", FlowMargins.DEFAULT_MM),
                    rightMm = o.optDouble("margin_right_mm", FlowMargins.DEFAULT_MM),
                    bottomMm = o.optDouble("margin_bottom_mm", FlowMargins.DEFAULT_MM),
                ),
            )
        }

        private fun tableDefaultsJson(d: TableDefaults) = JSONObject()
            .put("rows", d.rows)
            .put("cols", d.cols)
            .put("padding_pt", d.style.paddingPt)
            .put("line_width_pt", d.style.lineWidthPt)
            .put("borders", d.style.borders.id)
            .put("header_row", d.style.headerRow)
            .put("banded", d.style.banded)
            .apply { d.style.lineColor?.let { put("line_color", rgbaArr(it)) } }
            .apply { d.style.tint?.let { put("tint", rgbaArr(it)) } }

        private fun tableDefaults(o: JSONObject?): TableDefaults {
            if (o == null) return TableDefaults()
            val d = TableDefaults()
            return TableDefaults(
                rows = o.optInt("rows", d.rows).coerceIn(1, TableDefaults.MAX_ROWS),
                cols = o.optInt("cols", d.cols).coerceIn(1, TableDefaults.MAX_COLS),
                style = TableStyle(
                    paddingPt = o.optDouble("padding_pt", d.style.paddingPt),
                    lineColor = rgba(o.optJSONArray("line_color")),
                    lineWidthPt = o.optDouble("line_width_pt", d.style.lineWidthPt),
                    borders = TableBorders.fromId(o.optString("borders", "")),
                    headerRow = o.optBoolean("header_row", false),
                    banded = o.optBoolean("banded", false),
                    tint = rgba(o.optJSONArray("tint")),
                ).clamped(),
            )
        }

        /** The dark and light swatches, each filled out to a full set from its presets. */
        private fun toolbarColors(o: JSONObject): Pair<List<Rgba>, List<Rgba>> {
            fun filled(colors: List<Rgba>, presets: List<Rgba>) = (colors + presets.drop(colors.size)).take(InkPalette.MAX_SWATCHES)
            val saved = rgbaList(o.optJSONArray("toolbar_colors"))
            o.optJSONArray("toolbar_colors_light")?.let { return filled(saved, InkPalette.dark) to filled(rgbaList(it), InkPalette.light) }
            // One set from before the split: never touched, it gives way to both new sets; edited, it serves both.
            val legacy = filled(saved, InkPalette.legacyPresets)
            return if (legacy == InkPalette.legacyPresets) InkPalette.dark to InkPalette.light else legacy to legacy
        }

        private fun rgbaList(arr: JSONArray?): List<Rgba> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val a = arr.optJSONArray(i) ?: return@mapNotNull null
                Rgba.fromList((0 until a.length()).map { a.optInt(it, 0) })
            }
        }

        private fun toolConfigJson(c: ToolConfig) = JSONObject()
            .put("base_width", c.baseWidth)
            .put("pressure_enabled", c.pressureEnabled)
            .put("pressure_min_factor", c.pressureMinFactor)
            .put("direction_strength", c.directionStrength)
            .put("speed_strength", c.speedStrength)
            .put("speed_smoothing", c.speedSmoothing)
            .put("speed_top", c.speedTop)
            .put("stabilize", c.stabilize)
            .put("stabilize_trail", c.stabilizeTrail)
            .put("stabilize_crossover", c.stabilizeCrossover)
            .put("taper_enabled", c.taperEnabled)
            .put("taper_min_factor", c.taperMinFactor)
            .put("neon", c.neon)
            .put("neon_strength", c.neonStrength)
            .put("dash_length", c.dashLength)
            .put("dash_gap", c.dashGap)
            .put("erase_mode", c.eraseMode.id)
            .put("switch_back_after_erase", c.switchBackAfterErase)
            .put("erase_markups", c.eraseMarkups)
            .put("scribble_erase", c.scribbleErase)
            .put("switch_back_after_select", c.switchBackAfterSelect)
            .put("straight_line", c.straightLine)
            .put("scale", c.scale)
            .put("highlighter_alpha", c.highlighterAlpha)
            .put("highlighter_inverse", c.highlighterInverse)
            .put("opacity_enabled", c.opacityEnabled)
            .put("opacity", c.opacity)
            .put("markup_mode", c.markupMode.id)
            .put("markup_intensity", c.markupIntensity)
            .put("tape_mode", c.tapeMode.id)
            .put("tape_pattern", c.tapePattern.id)
            .put("rgba", rgbaArr(c.rgba))
            .apply { c.colorOverride?.let { put("color_override", rgbaArr(it)) } }

        private fun toolConfig(o: JSONObject, tool: Tool): ToolConfig {
            val d = ToolDefaults.configFor(tool)
            return ToolConfig(
                baseWidth = o.optDouble("base_width", d.baseWidth),
                pressureEnabled = o.optBoolean("pressure_enabled", d.pressureEnabled),
                pressureMinFactor = o.optDouble("pressure_min_factor", d.pressureMinFactor),
                directionStrength = o.optDouble("direction_strength", d.directionStrength),
                rgba = Rgba.fromList(o.optJSONArray("rgba")?.let { a -> (0 until a.length()).map { a.optInt(it, 0) } }) ?: d.rgba,
                speedStrength = o.optDouble("speed_strength", d.speedStrength),
                speedSmoothing = o.optDouble("speed_smoothing", d.speedSmoothing),
                speedTop = o.optDouble("speed_top", d.speedTop),
                stabilize = o.optBoolean("stabilize", d.stabilize),
                stabilizeTrail = o.optDouble("stabilize_trail", d.stabilizeTrail),
                stabilizeCrossover = o.optDouble("stabilize_crossover", d.stabilizeCrossover),
                taperEnabled = o.optBoolean("taper_enabled", d.taperEnabled),
                taperMinFactor = o.optDouble("taper_min_factor", d.taperMinFactor),
                neon = o.optBoolean("neon", d.neon),
                neonStrength = o.optDouble("neon_strength", d.neonStrength),
                dashLength = o.optDouble("dash_length", d.dashLength),
                dashGap = o.optDouble("dash_gap", d.dashGap),
                eraseMode = EraseMode.fromId(o.optString("erase_mode", d.eraseMode.id)),
                switchBackAfterErase = o.optBoolean("switch_back_after_erase", d.switchBackAfterErase),
                eraseMarkups = o.optBoolean("erase_markups", d.eraseMarkups),
                scribbleErase = o.optBoolean("scribble_erase", d.scribbleErase),
                switchBackAfterSelect = o.optBoolean("switch_back_after_select", d.switchBackAfterSelect),
                straightLine = o.optBoolean("straight_line", d.straightLine),
                scale = o.optBoolean("scale", d.scale),
                highlighterAlpha = o.optDouble("highlighter_alpha", d.highlighterAlpha),
                highlighterInverse = o.optBoolean("highlighter_inverse", d.highlighterInverse),
                opacityEnabled = o.optBoolean("opacity_enabled", d.opacityEnabled),
                opacity = o.optDouble("opacity", d.opacity).coerceIn(ToolConfig.OPACITY_MIN, 1.0),
                markupMode = if (o.has("markup_mode")) MarkupMode.fromId(o.optString("markup_mode")) else d.markupMode,
                markupIntensity = o.optDouble("markup_intensity", d.markupIntensity)
                    .coerceIn(ToolConfig.MARKUP_INTENSITY_MIN, 1.0),
                tapeMode = if (o.has("tape_mode")) TapeMode.fromId(o.optString("tape_mode")) else d.tapeMode,
                tapePattern = if (o.has("tape_pattern")) TapePattern.fromId(o.optString("tape_pattern")) else d.tapePattern,
                colorOverride = o.optJSONArray("color_override")
                    ?.let { a -> Rgba.fromList((0 until a.length()).map { i -> a.optInt(i, 0) }) }
                    ?: d.colorOverride,
            )
        }

        private fun shapeConfigJson(c: ShapeConfig) = JSONObject()
            .put("preset", c.preset)
            .put("shape", c.shape.id).put("stroke_width", c.strokeWidth).put("fill", c.fill)
            .put("fill_alpha", c.fillAlpha)
            .apply { c.fillColor?.let { put("fill_color", rgbaArr(it)) } }
            .put("neon", c.neon).put("neon_strength", c.neonStrength)
            .put("dashed", c.dashed).put("dash_length", c.dashLength).put("dash_gap", c.dashGap)
            .put("n", c.n).put("head_start", c.headStart.id).put("head_end", c.headEnd.id)
            .put("perfect", c.perfect)
            .apply { if (c.fromCentre) put("from_centre", true) }
            .put("shape_page", c.shapePage)
            .put("connector_page", c.connectorPage)

        private fun shapeConfig(o: JSONObject): ShapeConfig {
            // Settings from before chips name only a kind; its chip and that chip's heads stand in.
            val chip = com.xnotes.core.shapes.ShapePresets.byKey(o.optString("preset", ""))
                ?: com.xnotes.core.shapes.ShapePresets.forKind(ShapeKind.fromId(o.optString("shape", "rectangle")))
            val connector = com.xnotes.core.shapes.ConnectorPresets.byKey(o.optString("preset", ""))
            return ShapeConfig(
                preset = connector?.key ?: chip.key,
                strokeWidth = o.optDouble("stroke_width", 3.0),
                fill = o.optBoolean("fill", false),
                fillAlpha = o.optDouble("fill_alpha", ShapeConfig.FILL_ALPHA)
                    .coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX),
                fillColor = rgba(o.optJSONArray("fill_color")),
                neon = o.optBoolean("neon", false),
                neonStrength = o.optDouble("neon_strength", 0.6),
                dashed = o.optBoolean("dashed", false),
                dashLength = o.optDouble("dash_length", 10.0),
                dashGap = o.optDouble("dash_gap", 8.0),
                n = o.optInt("n", 0),
                perfect = o.optBoolean("perfect", false),
                fromCentre = o.optBoolean("from_centre", false),
                headStart = com.xnotes.core.shapes.Head.fromId(o.optString("head_start", chip.headStart.id)),
                headEnd = com.xnotes.core.shapes.Head.fromId(o.optString("head_end", chip.headEnd.id)),
                shapePage = o.optInt("shape_page", com.xnotes.core.shapes.ShapePresets.pageOf(chip)),
                connectorPage = o.optInt("connector_page", connector?.let { com.xnotes.core.shapes.ConnectorPresets.pageOf(it) } ?: 0),
            )
        }

        private fun toolbarLayoutJson(layout: ToolbarLayout): JSONObject {
            val secArr = JSONArray()
            for (sec in layout.sections) {
                val entryArr = JSONArray()
                for (e in sec.entries) {
                    entryArr.put(JSONObject().put("id", e.item.id).put("visible", e.visible))
                }
                secArr.put(entryArr)
            }
            return JSONObject().put("sections", secArr)
        }

        private fun toolbarLayout(
            o: JSONObject?,
            among: Set<com.xnotes.core.tools.ToolbarItem> = ToolbarLayout.NOTE_ITEMS,
            fallback: ToolbarLayout = ToolbarLayout.DEFAULT,
        ): ToolbarLayout {
            if (o == null) return fallback
            val secArr = o.optJSONArray("sections") ?: return fallback
            val raw = ArrayList<List<Pair<String, Boolean>>>()
            for (i in 0 until secArr.length()) {
                val entryArr = secArr.optJSONArray(i) ?: continue
                val entries = ArrayList<Pair<String, Boolean>>()
                for (j in 0 until entryArr.length()) {
                    val e = entryArr.optJSONObject(j) ?: continue
                    entries.add(e.optString("id") to e.optBoolean("visible", true))
                }
                raw.add(entries)
            }
            return ToolbarLayout.fromRaw(raw, among, fallback)
        }
    }
}
