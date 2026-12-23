package com.xnotes.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.xnotes.ui.icons.XnotesIcons
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import com.xnotes.platform.sync.SyncEngine
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.util.NameTemplate
import com.xnotes.settings.SwatchRole
import com.xnotes.core.model.Rgba
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.ExplorerLayout
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.MaterialStyle
import com.xnotes.core.tools.InkPalette
import com.xnotes.settings.Preferences
import com.xnotes.settings.Settings
import com.xnotes.settings.ToolbarPosition
import com.xnotes.settings.ToolbarSize

/*
 * What each Preferences page holds. A page is a list of groups, each a card of rows, so the pane
 * can draw it whole or pull single rows out for search.
 */

/** [c]'s cards. */
@Composable
internal fun prefGroups(s: PrefsState, c: PrefCategory): List<PrefGroup> = when (c) {
    PrefCategory.APPEARANCE -> appearanceGroups(s)
    PrefCategory.TOOLBAR -> toolbarGroups(s)
    PrefCategory.PEN -> penGroups(s)
    PrefCategory.TOUCH -> touchGroups(s)
    PrefCategory.NOTES -> notesGroups(s)
    PrefCategory.NEW_NOTES -> newNotesGroups(s)
    PrefCategory.TEXT -> textGroups(s)
    PrefCategory.HOME -> homeGroups(s)
    PrefCategory.SYNC -> syncGroups(s)
    PrefCategory.DEVICE -> deviceGroups(s)
}

/** What closes a page: "Reset this page", putting back the defaults of what it holds. */
@Composable
internal fun PageEnd(s: PrefsState, c: PrefCategory) {
    // Device ends on a card holding this reset and the one for everything.
    if (c != PrefCategory.DEVICE) PrefResetPage { resetPage(s, c) }
}

/** A page a row opens. */
@Composable
internal fun SubPage(s: PrefsState, sub: PrefSub, onBack: () -> Unit) {
    when (sub) {
        PrefSub.NOTE_TOOLBAR -> ToolbarArrangePage(s.editor, canvas = false, onBack)
        PrefSub.CANVAS_TOOLBAR -> ToolbarArrangePage(s.editor, canvas = true, onBack)
        PrefSub.COLOUR_NAMES -> ColourNamesPage(s.editor, onBack)
    }
}

/** [c]'s settings back to their defaults; the rest stay as they are. */
private fun resetPage(s: PrefsState, c: PrefCategory) {
    val p = s.prefs
    val d = Preferences()
    when (c) {
        PrefCategory.APPEARANCE -> s.updateAll(
            p.copy(
                uiAppearance = d.uiAppearance,
                materialMode = d.materialMode,
                materialAccent = d.materialAccent,
                materialStyle = d.materialStyle,
                materialContrast = d.materialContrast,
                materialSurface = d.materialSurface,
                cornerStyle = d.cornerStyle,
                liquidGlass = d.liquidGlass,
                glassIntensity = d.glassIntensity,
            ),
        )
        PrefCategory.TOOLBAR -> {
            s.updateHome(p.copy(toolbarLook = d.toolbarLook))
            s.editor.applyToolbarColorCount(Settings().toolbarColorCount)
        }
        PrefCategory.PEN -> s.update(
            p.copy(
                penButtonTool = d.penButtonTool,
                penButton2Tool = d.penButton2Tool,
                stylusButtonTap = d.stylusButtonTap,
                stylusButton2Tap = d.stylusButton2Tap,
                penButtonHover = d.penButtonHover,
                stylusDoubleTap = d.stylusDoubleTap,
                detectShapes = d.detectShapes,
            ),
        )
        PrefCategory.TOUCH -> s.update(
            p.copy(
                fingerDraws = d.fingerDraws,
                scrollMomentum = d.scrollMomentum,
                zoomLockPan = d.zoomLockPan,
                twoFingerTap = d.twoFingerTap,
                threeFingerTap = d.threeFingerTap,
                fourFingerTap = d.fourFingerTap,
                volumeKeysTurnPages = d.volumeKeysTurnPages,
            ),
        )
        PrefCategory.NOTES -> s.update(
            p.copy(
                startFullscreen = d.startFullscreen,
                openInTabs = d.openInTabs,
                keepScreenOn = d.keepScreenOn,
                sideMargin = d.sideMargin,
                hidePageBorders = d.hidePageBorders,
                minZoomEnabled = d.minZoomEnabled,
                minZoomPercent = d.minZoomPercent,
                maxZoomEnabled = d.maxZoomEnabled,
                maxZoomPercent = d.maxZoomPercent,
                canvasMinZoomPercent = d.canvasMinZoomPercent,
                canvasMaxZoomPercent = d.canvasMaxZoomPercent,
            ),
        )
        PrefCategory.NEW_NOTES -> s.update(
            p.copy(
                newNoteNameTemplate = d.newNoteNameTemplate,
                defaultPageSize = d.defaultPageSize,
                defaultPageOrientation = d.defaultPageOrientation,
                customPageWidthMm = d.customPageWidthMm,
                customPageHeightMm = d.customPageHeightMm,
                pageColor = d.pageColor,
            ),
        )
        PrefCategory.TEXT -> {
            // These two keep their own state for the text tool's menu, so they go through their setters.
            s.editor.setMarkdownInputPref(d.markdownInput)
            s.editor.setSlashCommandsPref(d.slashCommands)
            s.update(s.editor.preferences.copy(defaultCodeLanguage = d.defaultCodeLanguage))
        }
        PrefCategory.HOME -> s.updateHome(
            p.copy(
                homeOpensTo = d.homeOpensTo,
                sidebarRecent = d.sidebarRecent,
                sidebarPinned = d.sidebarPinned,
                sidebarColours = d.sidebarColours,
                sidebarTrash = d.sidebarTrash,
                sidebarSync = d.sidebarSync,
                switcherLayouts = d.switcherLayouts,
                tapPreviews = d.tapPreviews,
                dateStyle = d.dateStyle,
                showFolderCounts = d.showFolderCounts,
                showExtensions = d.showExtensions,
                trashDays = d.trashDays,
                importPdfAs = d.importPdfAs,
                pdfHeadingBookmarks = d.pdfHeadingBookmarks,
            ),
        )
        PrefCategory.SYNC -> s.updateHome(
            p.copy(syncDownloads = d.syncDownloads, syncInterval = d.syncInterval, syncWifiOnly = d.syncWifiOnly),
        )
        PrefCategory.DEVICE -> s.update(
            p.copy(
                cacheMemoryMb = d.cacheMemoryMb,
                tabMemoryMb = d.tabMemoryMb,
                disableFrontBuffering = d.disableFrontBuffering,
            ),
        )
    }
}

/** Every preference back to its default; an imported code theme stays, since its file does. */
private fun resetEverything(s: PrefsState) {
    val e = s.editor
    val d = Preferences()
    e.setMarkdownInputPref(d.markdownInput)
    e.setSlashCommandsPref(d.slashCommands)
    s.updateAll(d.copy(codeThemePath = e.preferences.codeThemePath, codeThemeName = e.preferences.codeThemeName))
}

// Appearance

/** How near the middle the glass slider holds at Default. */
private const val GLASS_DETENT = 3

@Composable
private fun appearanceGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val system = p.materialMode == MaterialColourMode.SYSTEM
    val light = p.uiAppearance == "light"
    val themes = listOf(
        "system" to stringResource(R.string.theme_system),
        "dark" to stringResource(R.string.theme_dark),
        "light" to stringResource(R.string.theme_light),
        "oled" to stringResource(R.string.theme_oled),
    )
    val styles = listOf(
        MaterialStyle.TONAL_SPOT to stringResource(R.string.material_style_soft),
        MaterialStyle.VIBRANT to stringResource(R.string.material_style_vivid),
        MaterialStyle.FIDELITY to stringResource(R.string.material_style_original),
        MaterialStyle.EXPRESSIVE to stringResource(R.string.material_style_playful),
        MaterialStyle.FRUIT_SALAD to stringResource(R.string.material_style_fresh),
        MaterialStyle.RAINBOW to stringResource(R.string.material_style_clean),
        MaterialStyle.NEUTRAL to stringResource(R.string.material_style_muted),
        MaterialStyle.MONOCHROME to stringResource(R.string.material_style_grayscale),
    )
    val styleLine = stringResource(
        when (p.materialStyle) {
            MaterialStyle.TONAL_SPOT -> R.string.material_style_soft_description
            MaterialStyle.VIBRANT -> R.string.material_style_vivid_description
            MaterialStyle.FIDELITY -> R.string.material_style_original_description
            MaterialStyle.EXPRESSIVE -> R.string.material_style_playful_description
            MaterialStyle.FRUIT_SALAD -> R.string.material_style_fresh_description
            MaterialStyle.RAINBOW -> R.string.material_style_clean_description
            MaterialStyle.NEUTRAL -> R.string.material_style_muted_description
            MaterialStyle.MONOCHROME -> R.string.material_style_grayscale_description
        },
    )
    val corners = listOf(
        CornerStyle.SHARP to stringResource(R.string.corners_sharp),
        CornerStyle.ROUNDED to stringResource(R.string.corners_rounded),
        CornerStyle.SOFT to stringResource(R.string.corners_soft),
    )
    val colour = stringResource(R.string.pref_colour)
    val contrast = Math.round(p.materialContrast * 100).toInt()
    val glassName = when {
        p.glassIntensity == Preferences.GLASS_DEFAULT -> stringResource(R.string.glass_default)
        p.glassIntensity < Preferences.GLASS_DEFAULT -> stringResource(R.string.glass_more_clear)
        else -> stringResource(R.string.glass_more_tinted)
    }
    return listOf(
        PrefGroup(listOf(choiceItem(stringResource(R.string.pref_theme), themes, p.uiAppearance) { s.update(p.copy(uiAppearance = it)) })),
        PrefGroup(
            buildList {
                // Below Android 12 there are no wallpaper colours, and the default accent stands in.
                val systemLine = stringResource(if (system && Build.VERSION.SDK_INT < 31) R.string.material_system_fallback else R.string.pref_system_colours_desc)
                add(switchItem(stringResource(R.string.material_system_colours), system, systemLine) {
                    s.update(p.copy(materialMode = if (it) MaterialColourMode.SYSTEM else MaterialColourMode.CUSTOM))
                })
                if (!system) {
                    add(PrefItem(colour) { ColourPresetsRow(p, s::update) })
                    // The light theme's surfaces are always neutral, and it takes the accent as picked whatever the style.
                    if (!light) {
                        val surfaceLine = stringResource(if (!tintedSurfaces(p) && p.materialSurface != null) R.string.material_untinted_surfaces else R.string.pref_surface_desc)
                        add(controlItem(stringResource(R.string.material_surface_colour), surfaceLine) { SurfaceColourField(p, s::update) })
                        add(choiceItem(stringResource(R.string.material_style), styles, p.materialStyle, styleLine) { s.update(p.copy(materialStyle = it)) })
                    }
                    add(
                        sliderItem(
                            stringResource(R.string.pref_contrast),
                            if (contrast > 0) "+$contrast%" else "$contrast%",
                            p.materialContrast.toFloat(),
                            -1f..1f,
                            steps = 19,
                        ) { s.update(p.copy(materialContrast = Math.round(it * 10) / 10.0)) },
                    )
                }
            },
            caption = colour,
        ),
        PrefGroup(
            buildList {
                add(choiceItem(stringResource(R.string.pref_corners), corners, p.cornerStyle) { s.updateHome(p.copy(cornerStyle = it)) })
                // Below Android 12 nothing can blur behind the chrome, so glass is not offered there.
                if (Build.VERSION.SDK_INT >= 31) {
                    add(switchItem(stringResource(R.string.pref_glass), p.liquidGlass, stringResource(R.string.pref_experimental), stringResource(R.string.pref_glass_info)) {
                        s.updateHome(p.copy(liquidGlass = it))
                    })
                    if (p.liquidGlass) {
                        add(
                            sliderItem(
                                stringResource(R.string.pref_intensity),
                                glassName,
                                p.glassIntensity.toFloat(),
                                0f..100f,
                                desc = if (Build.VERSION.SDK_INT < 33) stringResource(R.string.glass_blur_only) else null,
                            ) { v ->
                                // One sweep from more clear to more tinted, as iOS has it, held at Default near the middle.
                                val at = Math.round(v)
                                s.updateHome(p.copy(glassIntensity = if (kotlin.math.abs(at - Preferences.GLASS_DEFAULT) <= GLASS_DETENT) Preferences.GLASS_DEFAULT else at))
                            },
                        )
                    }
                }
            },
            caption = stringResource(R.string.pref_shape),
        ),
    )
}

// Toolbar

@Composable
private fun toolbarGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    // The look, like the colour count, is one setting for both bars.
    val look = p.toolbarLook
    val styles = listOf(false to stringResource(R.string.toolbar_docked), true to stringResource(R.string.toolbar_floating))
    val positions = listOf(
        ToolbarPosition.TOP to stringResource(R.string.edge_top),
        ToolbarPosition.BOTTOM to stringResource(R.string.edge_bottom),
        ToolbarPosition.LEFT to stringResource(R.string.edge_left),
        ToolbarPosition.RIGHT to stringResource(R.string.edge_right),
    )
    val sizes = listOf(
        ToolbarSize.COMPACT to stringResource(R.string.toolbar_size_compact),
        ToolbarSize.REGULAR to stringResource(R.string.toolbar_size_regular),
        ToolbarSize.COMFORTABLE to stringResource(R.string.toolbar_size_comfortable),
    )
    return listOf(
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.pref_toolbar_style), styles, look.floating, stringResource(R.string.pref_toolbar_style_desc)) {
                    s.updateHome(p.copy(toolbarLook = look.copy(floating = it)))
                },
                choiceItem(stringResource(R.string.pref_toolbar_position), positions, look.position, info = stringResource(R.string.pref_toolbar_position_info)) {
                    s.updateHome(p.copy(toolbarLook = look.copy(position = it)))
                },
                choiceItem(stringResource(R.string.pref_toolbar_size), sizes, look.size) { s.updateHome(p.copy(toolbarLook = look.copy(size = it))) },
                sliderItem(
                    stringResource(R.string.pref_toolbar_colours),
                    "${e.toolbarColorCount}",
                    e.toolbarColorCount.toFloat(),
                    1f..InkPalette.MAX_SWATCHES.toFloat(),
                    steps = InkPalette.MAX_SWATCHES - 2,
                ) { e.applyToolbarColorCount(Math.round(it)) },
            ),
        ),
        PrefGroup(
            listOf(
                navItem(stringResource(R.string.pref_note_toolbar), toolbarSummary(e.toolbarLayout)) { s.open(PrefCategory.TOOLBAR, PrefSub.NOTE_TOOLBAR) },
                navItem(stringResource(R.string.pref_canvas_toolbar), toolbarSummary(e.canvasToolbarLayout)) { s.open(PrefCategory.TOOLBAR, PrefSub.CANVAS_TOOLBAR) },
            ),
            caption = stringResource(R.string.pref_tools),
        ),
    )
}

// Pen and stylus

/** What a side button can arm while held. */
private val penButtonOptions = listOf("eraser" to R.string.tool_eraser, "pan" to R.string.tool_pan, "select" to R.string.tool_select, "none" to R.string.none)
/** What a click, a tap of fingers or a double-tap can run. */
private val tapGestureOptions = listOf(
    "none" to R.string.none,
    "undo" to R.string.undo,
    "redo" to R.string.redo,
    "toggle_pan" to R.string.toggle_pan,
    "toggle_eraser" to R.string.toggle_eraser,
    "toggle_lasso" to R.string.toggle_lasso,
    "toggle_screenshot" to R.string.toggle_screenshot,
    "toggle_previous" to R.string.toggle_previous,
    "hide_tabs" to R.string.hide_tabs,
    "debug" to R.string.show_debug_menu,
)

@Composable
private fun penGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val holds = penButtonOptions.map { (id, res) -> id to stringResource(res) }
    val clicks = tapGestureOptions.map { (id, res) -> id to stringResource(res) }
    return listOf(
        PrefGroup(
            buildList {
                // Each side button arms a tool while held, and runs an action on a click of it.
                add(
                    pairItem(
                        stringResource(R.string.pref_side_button_1),
                        first = { ChoiceField(holds, p.penButtonTool) { s.update(p.copy(penButtonTool = it)) } },
                        second = { ChoiceField(clicks, p.stylusButtonTap) { s.update(p.copy(stylusButtonTap = it)) } },
                    ),
                )
                add(
                    pairItem(
                        stringResource(R.string.pref_side_button_2),
                        first = { ChoiceField(holds, p.penButton2Tool) { s.update(p.copy(penButton2Tool = it)) } },
                        second = { ChoiceField(clicks, p.stylusButton2Tap) { s.update(p.copy(stylusButton2Tap = it)) } },
                    ),
                )
                // Only the eraser and pan work from a hover, so the switch shows once a button holds one.
                if (listOf(p.penButtonTool, p.penButton2Tool).any { it == "eraser" || it == "pan" }) {
                    add(switchItem(stringResource(R.string.pref_hover), p.penButtonHover, stringResource(R.string.pref_hover_desc), stringResource(R.string.pref_hover_info)) {
                        s.update(p.copy(penButtonHover = it))
                    })
                }
            },
            head = { TableHead(stringResource(R.string.pref_while_held), stringResource(R.string.pref_on_a_click)) },
        ),
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.pref_stylus_double_tap), clicks, p.stylusDoubleTap, stringResource(R.string.pref_double_tap_desc)) {
                    s.update(p.copy(stylusDoubleTap = it))
                },
                switchItem(stringResource(R.string.pref_snap_shapes), p.detectShapes, stringResource(R.string.pref_snap_shapes_desc)) { s.update(p.copy(detectShapes = it)) },
            ),
            caption = stringResource(R.string.pref_pen),
        ),
    )
}

// Touch and keys

@Composable
private fun touchGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val taps = tapGestureOptions.map { (id, res) -> id to stringResource(res) }
    val pans = listOf(
        "single" to stringResource(R.string.pref_pan_one),
        "double" to stringResource(R.string.pref_pan_two),
        "none" to stringResource(R.string.off),
    )
    return listOf(
        PrefGroup(
            listOf(
                switchItem(stringResource(R.string.pref_draw_finger), p.fingerDraws, stringResource(R.string.pref_draw_finger_desc)) { s.update(p.copy(fingerDraws = it)) },
                switchItem(stringResource(R.string.pref_scroll_momentum), p.scrollMomentum) { s.update(p.copy(scrollMomentum = it)) },
                choiceItem(stringResource(R.string.pref_zoom_lock_pan), pans, p.zoomLockPan) { s.update(p.copy(zoomLockPan = it)) },
            ),
        ),
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.pref_two_finger_tap), taps, p.twoFingerTap) { s.update(p.copy(twoFingerTap = it)) },
                choiceItem(stringResource(R.string.pref_three_finger_tap), taps, p.threeFingerTap) { s.update(p.copy(threeFingerTap = it)) },
                choiceItem(stringResource(R.string.pref_four_finger_tap), taps, p.fourFingerTap) { s.update(p.copy(fourFingerTap = it)) },
            ),
            caption = stringResource(R.string.pref_taps),
        ),
        PrefGroup(
            listOf(switchItem(stringResource(R.string.pref_volume_keys_turn_pages), p.volumeKeysTurnPages) { s.update(p.copy(volumeKeysTurnPages = it)) }),
            caption = stringResource(R.string.pref_keys),
        ),
    )
}

// Notes

/** A zoom limit's choices: [none] first when the limit can be off, then [stops] in [range], with [current] kept among them. */
@Composable
private fun zoomStops(none: Boolean, stops: List<Int>, range: IntRange, current: Int): List<Pair<Int, String>> {
    val off = if (none) listOf(0 to stringResource(R.string.pref_no_limit)) else emptyList()
    val shown = (stops.filter { it in range } + current.takeIf { it in range }).filterNotNull().distinct().sorted()
    return off + shown.map { it to stringResource(R.string.pref_percent, it) }
}

@Composable
private fun notesGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    val low = Preferences.ZOOM_LIMIT_MIN_PCT
    val high = Preferences.ZOOM_LIMIT_MAX_PCT
    // A limit that is off reads 0 here; each end offers only what keeps it on its side of the other.
    val noteMax = if (p.maxZoomEnabled) p.maxZoomPercent else high
    val noteMin = if (p.minZoomEnabled) p.minZoomPercent else low
    val noteSmallest = zoomStops(true, listOf(25, 50, 75, 100), low..noteMax, if (p.minZoomEnabled) p.minZoomPercent else -1)
    val noteLargest = zoomStops(true, listOf(200, 400, 800, 1600), noteMin..high, if (p.maxZoomEnabled) p.maxZoomPercent else -1)
    val canvasSmallest = zoomStops(false, listOf(1, 2, 5, 10, 25, 50, 100), 1..100, p.canvasMinZoomPercent)
    val canvasLargest = zoomStops(false, listOf(400, 800, 1600, 3200, 6400, 12800, 25600), 200..100000, p.canvasMaxZoomPercent)
    return listOf(
        PrefGroup(
            listOf(
                switchItem(stringResource(R.string.pref_start_fullscreen), e.fullscreen) { e.setFullscreenPref(it) },
                switchItem(stringResource(R.string.pref_open_in_tabs), p.openInTabs) { s.update(p.copy(openInTabs = it)) },
                switchItem(stringResource(R.string.pref_keep_screen_on_title), p.keepScreenOn, stringResource(R.string.pref_keep_screen_on_desc)) {
                    s.update(p.copy(keepScreenOn = it))
                },
            ),
        ),
        PrefGroup(
            listOf(
                sliderItem(
                    stringResource(R.string.pref_page_margin),
                    stringResource(R.string.pref_px, p.sideMargin.toInt()),
                    p.sideMargin.toFloat(),
                    0f..64f,
                    info = stringResource(R.string.pref_page_margin_info),
                ) { s.update(p.copy(sideMargin = Math.round(it).toDouble())) },
                switchItem(stringResource(R.string.pref_hide_page_borders), p.hidePageBorders) { s.update(p.copy(hidePageBorders = it)) },
            ),
            caption = stringResource(R.string.pref_pages),
        ),
        PrefGroup(
            listOf(
                pairItem(
                    stringResource(R.string.pref_zoom_notes),
                    first = {
                        ChoiceField(noteSmallest, if (p.minZoomEnabled) p.minZoomPercent else 0) {
                            s.update(if (it == 0) p.copy(minZoomEnabled = false) else p.copy(minZoomEnabled = true, minZoomPercent = it))
                        }
                    },
                    second = {
                        ChoiceField(noteLargest, if (p.maxZoomEnabled) p.maxZoomPercent else 0) {
                            s.update(if (it == 0) p.copy(maxZoomEnabled = false) else p.copy(maxZoomEnabled = true, maxZoomPercent = it))
                        }
                    },
                ),
                pairItem(
                    stringResource(R.string.pref_zoom_canvases),
                    first = { ChoiceField(canvasSmallest, p.canvasMinZoomPercent) { s.update(p.copy(canvasMinZoomPercent = it)) } },
                    second = { ChoiceField(canvasLargest, p.canvasMaxZoomPercent) { s.update(p.copy(canvasMaxZoomPercent = it)) } },
                ),
            ),
            caption = stringResource(R.string.title_zoom_limits),
            info = stringResource(R.string.pref_zoom_limits_info),
            head = { TableHead(stringResource(R.string.pref_smallest), stringResource(R.string.pref_largest)) },
        ),
    )
}

// New notes

/** One-tap filename templates offered beside the typed one. */
private val NAME_PRESETS = listOf(NameTemplate.DEFAULT, "note_YYYY-MM-DD", "note_YYYY-MM-DD_HH-mm")

@Composable
private fun newNotesGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    val filename = stringResource(R.string.pref_filename)
    val sizes = PageSize.entries.map { it to pageSizeLabel(it) }
    val orientations = listOf(
        Orientation.PORTRAIT to stringResource(R.string.orientation_portrait),
        Orientation.LANDSCAPE to stringResource(R.string.orientation_landscape),
    )
    return listOf(
        PrefGroup(
            listOf(
                PrefItem(filename) {
                    val palette = LocalPalette.current
                    Column(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrefLabel(filename, info = stringResource(R.string.pref_filename_template_help))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PrefTextInput(p.newNoteNameTemplate, { s.update(p.copy(newNoteNameTemplate = it)) }, Modifier.weight(1f), placeholder = NameTemplate.DEFAULT)
                            Spacer(Modifier.width(8.dp))
                            PrefField(stringResource(R.string.pref_presets)) { close ->
                                NAME_PRESETS.forEach { t ->
                                    ChoiceMenuItem(t == p.newNoteNameTemplate, onClick = { close(); s.update(p.copy(newNoteNameTemplate = t)) }) { fg -> Text(t, color = fg) }
                                }
                            }
                        }
                        Text(
                            stringResource(R.string.pref_next_note_named, "${e.newNoteStem(emptySet())}.xnote"),
                            color = palette.textDim.toComposeColor(),
                            fontSize = 12.5.sp,
                        )
                    }
                },
            ),
        ),
        PrefGroup(
            buildList {
                add(choiceItem(stringResource(R.string.pref_page_size), sizes, p.defaultPageSize) { s.update(p.copy(defaultPageSize = it)) })
                // A custom page is taken as typed, so its sides stand in for the orientation.
                if (p.defaultPageSize == PageSize.CUSTOM) {
                    add(
                        pairItem(
                            stringResource(R.string.pref_custom_size),
                            first = { MmField(p.customPageWidthMm, stringResource(R.string.width_mm)) { s.update(p.copy(customPageWidthMm = it)) } },
                            second = { MmField(p.customPageHeightMm, stringResource(R.string.height_mm)) { s.update(p.copy(customPageHeightMm = it)) } },
                        ),
                    )
                } else {
                    add(choiceItem(stringResource(R.string.pref_orientation), orientations, p.defaultPageOrientation) { s.update(p.copy(defaultPageOrientation = it)) })
                }
                add(
                    controlItem(stringResource(R.string.pref_page_colour), stringResource(R.string.pref_page_colour_desc)) {
                        ColorOrNone(stringResource(R.string.pref_theme), p.pageColor, e.swatches(SwatchRole.PAPER).first(), { s.update(p.copy(pageColor = it)) }) { dismiss, pick ->
                            PageColorGridPopup(p.pageColor, dismiss, pick)
                        }
                    },
                )
            },
            caption = stringResource(R.string.pref_page),
        ),
    )
}

/**
 * One side of a custom page, in millimetres. The field keeps whatever is typed so a number can be
 * cleared and retyped; only a value that parses inside the settable range reaches the preference.
 */
@Composable
private fun MmField(value: Double, label: String, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(formatMm(value)) }
    // Adopt an outside change, such as a reset, without ever rewriting what is being typed.
    LaunchedEffect(value) { if (text.trim().toDoubleOrNull() != value) text = formatMm(value) }
    PrefTextInput(
        text,
        { raw ->
            text = raw
            parseMm(raw)?.let(onChange)
        },
        Modifier.width(prefFieldWidth()).semanticsLabel(label),
        suffix = stringResource(R.string.pref_mm),
        keyboardType = KeyboardType.Decimal,
    )
}

private fun Modifier.semanticsLabel(label: String): Modifier =
    this.then(Modifier.semantics { contentDescription = label })

// Text and code

@Composable
private fun textGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    return buildList {
        add(
            PrefGroup(
                listOf(
                    switchItem(stringResource(R.string.markdown_shortcuts), e.markdownInput, stringResource(R.string.pref_markdown_desc)) {
                        e.setMarkdownInputPref(it)
                        s.prefs = e.preferences
                    },
                    switchItem(stringResource(R.string.slash_commands), e.slashCommands, stringResource(R.string.pref_slash_desc)) {
                        e.setSlashCommandsPref(it)
                        s.prefs = e.preferences
                    },
                ),
            ),
        )
        if (e.treeSitterAvailable) {
            val languages = listOf("plain" to stringResource(R.string.pref_code_plain)) + e.scmLanguages().map { it to it }
            val themeName = if (e.hasCustomCodeTheme) p.codeThemeName ?: stringResource(R.string.custom_theme) else stringResource(R.string.pref_code_theme_default)
            add(
                PrefGroup(
                    listOf(
                        choiceItem(stringResource(R.string.pref_default_code_language), languages, p.defaultCodeLanguage, info = stringResource(R.string.pref_code_language_help)) {
                            s.update(p.copy(defaultCodeLanguage = it))
                        },
                        controlItem(stringResource(R.string.pref_code_theme), info = stringResource(R.string.pref_code_theme_help)) {
                            PrefField(themeName) { close ->
                                ChoiceMenuItem(!e.hasCustomCodeTheme, onClick = { close(); if (e.hasCustomCodeTheme) e.resetCodeTheme() }) { fg ->
                                    Text(stringResource(R.string.pref_code_theme_default), color = fg)
                                }
                                if (e.hasCustomCodeTheme) ChoiceMenuItem(true, onClick = close) { fg -> Text(themeName, color = fg) }
                                MenuDivider()
                                DropdownMenuItem(text = { Text(stringResource(R.string.pref_import_theme)) }, onClick = { close(); s.onImportCodeTheme() })
                            }
                        },
                    ),
                    caption = stringResource(R.string.pref_code),
                ),
            )
        }
        add(
            PrefGroup(
                e.customFonts.map { font ->
                    PrefItem(font.label, searchable = false) { FontRow(font) { e.removeCustomFont(font.face) } }
                } + PrefItem(stringResource(R.string.pref_import_font)) { AddRow(stringResource(R.string.pref_import_font), s.onImportFont) },
                caption = stringResource(R.string.pref_fonts),
                info = stringResource(R.string.pref_fonts_help),
            ),
        )
    }
}

/** An imported font: its name set in itself, a Mono tag on a monospaced one, and a way to remove it. */
@Composable
private fun FontRow(font: com.xnotes.platform.FontCatalog.Choice, onRemove: () -> Unit) {
    val palette = LocalPalette.current
    PrefRow {
        Text(
            font.label,
            color = palette.text.toComposeColor(),
            fontSize = 16.sp,
            style = TextStyle(fontFamily = font.face.toComposeFamily()),
            maxLines = 1,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (font.mono) {
            Box(
                Modifier.padding(start = 10.dp).clip(MaterialTheme.shapes.extraSmall).background(panelColors().raised).padding(horizontal = 6.dp, vertical = 2.dp),
            ) { Text(stringResource(R.string.pref_mono), color = palette.textDim.toComposeColor(), fontSize = 11.sp, fontWeight = FontWeight.Medium) }
        }
        Spacer(Modifier.weight(1f))
        val remove = stringResource(R.string.pref_remove_font, font.label)
        Tooltip(remove) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Icon(XnotesIcons.trash, remove, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp)) }
        }
    }
}

/** A card's last row that adds one more of what the card lists. */
@Composable
internal fun AddRow(label: String, onClick: () -> Unit) {
    val accent = LocalPalette.current.accent.toComposeColor()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(XnotesIcons.plus, null, tint = accent, modifier = Modifier.size(20.dp))
        Text(label, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

// Home and files

@Composable
private fun homeGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    val words = rememberExplorerWords()
    val opens = listOf(
        "top" to stringResource(R.string.top_folder),
        "last" to stringResource(R.string.last_folder),
        "shelves" to stringResource(R.string.recent_and_pinned),
    )
    // The sidebar's sections; Trash is one only while deleting keeps things there.
    val sections = buildList {
        add(Triple(stringResource(R.string.recent), p.sidebarRecent) { q: Preferences -> q.copy(sidebarRecent = !q.sidebarRecent) })
        add(Triple(stringResource(R.string.pinned), p.sidebarPinned) { q: Preferences -> q.copy(sidebarPinned = !q.sidebarPinned) })
        add(Triple(stringResource(R.string.toolbar_colours), p.sidebarColours) { q: Preferences -> q.copy(sidebarColours = !q.sidebarColours) })
        add(Triple(stringResource(R.string.sync), p.sidebarSync) { q: Preferences -> q.copy(sidebarSync = !q.sidebarSync) })
        if (p.trashDays != 0) add(Triple(stringResource(R.string.trash), p.sidebarTrash) { q: Preferences -> q.copy(sidebarTrash = !q.sidebarTrash) })
    }
    val layouts = ExplorerLayout.entries.map { it to stringResource(it.labelRes) }
    val dates = listOf(
        "relative" to words.daysAgo(2),
        "day" to "${words.shortWeekday(java.time.DayOfWeek.WEDNESDAY)} ${clockText(words, java.time.LocalTime.of(17, 30), true)}",
        "date" to words.dayMonthYear(16, java.time.Month.SEPTEMBER, 2026),
    )
    val trash = listOf(
        0 to stringResource(R.string.off),
        7 to pluralStringResource(R.plurals.days_count, 7, 7),
        30 to pluralStringResource(R.plurals.days_count, 30, 30),
        Preferences.TRASH_FOREVER to stringResource(R.string.until_emptied),
    ).let { known -> if (known.any { it.first == p.trashDays }) known else known + (p.trashDays to pluralStringResource(R.plurals.days_count, p.trashDays, p.trashDays)) }
    val pdfs = listOf(
        "ask" to stringResource(R.string.import_as_ask),
        "pdf" to stringResource(R.string.import_as_pdf),
        "note" to stringResource(R.string.import_as_note),
    )
    return listOf(
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.pref_home_opens_to), opens, p.homeOpensTo) { s.updateHome(p.copy(homeOpensTo = it)) },
                checksItem(
                    stringResource(R.string.pref_sidebar_sections),
                    sections.map { (label, on, _) -> label to on },
                    sections.filter { it.second }.joinToString(", ") { it.first }.ifEmpty { null },
                ) { i -> s.updateHome(sections[i].third(s.prefs)) },
                checksItem(
                    stringResource(R.string.pref_switcher_layouts),
                    layouts.map { (l, label) -> label to (l in p.switcherLayouts) },
                    layouts.filter { it.first in p.switcherLayouts }.joinToString(", ") { it.second },
                ) { i ->
                    // The switcher keeps at least one layout.
                    val l = layouts[i].first
                    val now = s.prefs.switcherLayouts
                    val next = if (l in now) now - l else now + l
                    if (next.isNotEmpty()) s.updateHome(s.prefs.copy(switcherLayouts = ExplorerLayout.entries.filter { it in next }))
                },
            ),
        ),
        PrefGroup(
            buildList {
                add(choiceItem(stringResource(R.string.pref_tapping_file), listOf(false to stringResource(R.string.tap_opens), true to stringResource(R.string.tap_previews)), p.tapPreviews) {
                    s.updateHome(p.copy(tapPreviews = it))
                })
                add(choiceItem(stringResource(R.string.pref_dates), dates, p.dateStyle) { s.updateHome(p.copy(dateStyle = it)) })
                add(switchItem(stringResource(R.string.pref_show_folder_counts), p.showFolderCounts) { s.updateHome(p.copy(showFolderCounts = it)) })
                add(switchItem(stringResource(R.string.pref_show_extensions_title), p.showExtensions, stringResource(R.string.pref_show_extensions_desc)) {
                    s.updateHome(p.copy(showExtensions = it))
                })
                // Colour names live in the notes folder, so there are none to edit without one.
                if (e.browseRoot != null) {
                    val named = e.colorNames.keys.take(6)
                    add(
                        navItem(
                            stringResource(R.string.pref_colour_names),
                            stringResource(R.string.pref_colour_names_desc),
                            trailing = if (named.isEmpty()) null else ({ ColourDots(named) }),
                        ) { s.open(PrefCategory.HOME, PrefSub.COLOUR_NAMES) },
                    )
                }
            },
            caption = stringResource(R.string.pref_files),
        ),
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.pref_keep_deleted), trash, p.trashDays) { s.updateHome(p.copy(trashDays = it)) },
                choiceItem(stringResource(R.string.pref_import_pdfs), pdfs, p.importPdfAs) { s.updateHome(p.copy(importPdfAs = it)) },
                switchItem(stringResource(R.string.pref_pdf_heading_bookmarks), p.pdfHeadingBookmarks, stringResource(R.string.pref_bookmarks_desc)) {
                    s.updateHome(p.copy(pdfHeadingBookmarks = it))
                },
            ),
            caption = stringResource(R.string.pref_trash_pdfs),
        ),
    )
}

/** A few named colours in a row, as the Colour names row's preview. */
@Composable
private fun ColourDots(colours: List<Rgba>) {
    val palette = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        colours.forEach { c -> Box(Modifier.size(12.dp).clip(CircleShape).background(codeTint(c, palette))) }
    }
}

/** The colours files are marked with, each with its name; a tap renames or forgets one. */
@Composable
private fun ColourNamesPage(e: Editor, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var naming by remember { mutableStateOf<Rgba?>(null) }
    naming?.let { c -> ColorNameDialog(e, c) { naming = null } }
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(bottom = 48.dp)) {
            PrefPageTitle(stringResource(R.string.pref_colour_names), onBack)
            val rows = e.colorNames.entries.sortedBy { it.value.lowercase() }.map { (c, name) ->
                PrefItem(name) {
                    PrefRow(onClick = { naming = c }, role = Role.Button) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(codeTint(c, palette)))
                        Spacer(Modifier.width(14.dp))
                        PrefLabel(name, modifier = Modifier.weight(1f))
                        Icon(XnotesIcons.edit, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
                    }
                }
            } + PrefItem(stringResource(R.string.name_a_colour)) {
                Box {
                    AddRow(stringResource(R.string.name_a_colour)) { picking = true }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        ColorCodeMenuContent { c -> picking = false; if (c != null) naming = c }
                    }
                }
            }
            PrefCard(rows)
            Text(
                stringResource(R.string.pref_colour_names_hint),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
        }
    }
}

// Device

/**
 * A memory slider: Automatic first, then from [min] by [step] to [max] MB. [mb] is the setting, 0
 * for Automatic, and [auto] what Automatic comes to on this device.
 */
@Composable
private fun memoryItem(title: String, info: String, mb: Int, min: Int, step: Int, max: Int, auto: Long, onSet: (Int) -> Unit): PrefItem {
    val stops = (max - min) / step + 1
    val stop = if (mb <= 0) 0 else ((mb - min) / step + 1).coerceIn(1, stops)
    return sliderItem(
        title,
        if (stop == 0) stringResource(R.string.pref_automatic) else stringResource(R.string.pref_mb, min + (stop - 1) * step),
        stop.toFloat(),
        0f..stops.toFloat(),
        steps = (stops - 1).coerceAtLeast(0),
        desc = stringResource(R.string.pref_automatic_is, (auto shr 20).toInt()),
        info = info,
    ) {
        val at = Math.round(it)
        onSet(if (at == 0) 0 else min + (at - 1) * step)
    }
}

@Composable
private fun deviceGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val e = s.editor
    val danger = LocalPalette.current.danger.toComposeColor()
    return listOf(
        PrefGroup(
            listOf(
                memoryItem(
                    stringResource(R.string.pref_cache_memory),
                    stringResource(R.string.pref_cache_help),
                    p.cacheMemoryMb,
                    com.xnotes.canvas.CacheBudget.MIN_MB,
                    com.xnotes.canvas.CacheBudget.STEP_MB,
                    e.maxCacheMemoryMb(),
                    e.automaticCacheBudget(),
                ) { s.update(p.copy(cacheMemoryMb = it)) },
                memoryItem(
                    stringResource(R.string.pref_tab_memory),
                    stringResource(R.string.pref_tab_memory_help),
                    p.tabMemoryMb,
                    com.xnotes.core.tabs.TabBudget.MIN_MB,
                    com.xnotes.core.tabs.TabBudget.STEP_MB,
                    e.maxTabMemoryMb(),
                    e.automaticTabBudget(),
                ) { s.update(p.copy(tabMemoryMb = it)) },
            ),
        ),
        PrefGroup(
            listOf(
                switchItem(
                    stringResource(R.string.pref_front_buffering),
                    !p.disableFrontBuffering,
                    stringResource(R.string.pref_front_buffering_desc),
                    stringResource(R.string.pref_front_buffering_help),
                ) { s.update(p.copy(disableFrontBuffering = !it)) },
            ),
            caption = stringResource(R.string.pref_drawing),
        ),
        PrefGroup(
            listOf(
                navItem(stringResource(R.string.pref_export_settings), stringResource(R.string.pref_export_settings_desc), XnotesIcons.exportDoc) { s.onBackup(true) },
                navItem(stringResource(R.string.pref_import_settings), stringResource(R.string.pref_import_settings_desc), XnotesIcons.importDoc) { s.onBackup(false) },
            ),
            caption = stringResource(R.string.pref_backup),
            info = stringResource(R.string.pref_backup_help),
        ),
        PrefGroup(
            listOf(
                controlItem(stringResource(R.string.pref_reset_this_page), stringResource(R.string.pref_reset_this_page_desc)) {
                    PrefTextButton(stringResource(R.string.reset)) { resetPage(s, PrefCategory.DEVICE) }
                },
                controlItem(stringResource(R.string.pref_reset_everything_row), stringResource(R.string.pref_reset_everything_desc)) {
                    PrefTextButton(stringResource(R.string.pref_reset_everything), color = danger) { resetEverything(s) }
                },
            ),
            caption = stringResource(R.string.reset),
        ),
    )
}

// Sync

@Composable
private fun syncGroups(s: PrefsState): List<PrefGroup> {
    val p = s.prefs
    val sync by SyncEngine.state.collectAsState()
    val dim = LocalPalette.current.textDim.toComposeColor()
    val downloads = listOf(
        "open" to stringResource(R.string.sync_download_open),
        "auto" to stringResource(R.string.sync_download_auto),
    )
    val intervals = Preferences.SYNC_INTERVALS.map { it to intervalLabel(it) }
    val state = stateView(sync)
    return listOf(
        PrefGroup(
            buildList {
                add(PrefItem(stringResource(R.string.sync_account), stringResource(R.string.sync_drive)) { AccountRow(sync) })
                if (sync.connected) {
                    add(
                        controlItem(stringResource(R.string.pref_drive_folder), stringResource(R.string.pref_drive_folder_desc)) {
                            Text(stringResource(R.string.pref_drive_folder_value), color = dim, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
                        },
                    )
                }
            },
        ),
        PrefGroup(
            listOf(
                choiceItem(stringResource(R.string.sync_download_label), downloads, p.syncDownloads, info = stringResource(R.string.pref_sync_download_info)) {
                    s.updateHome(p.copy(syncDownloads = it))
                    if (it == "auto") SyncEngine.check()
                },
                choiceItem(stringResource(R.string.sync_interval), intervals, p.syncInterval) { s.updateHome(p.copy(syncInterval = it)) },
                switchItem(stringResource(R.string.sync_wifi_only), p.syncWifiOnly, stringResource(R.string.pref_wifi_only_desc)) {
                    s.updateHome(p.copy(syncWifiOnly = it))
                },
            ),
            caption = stringResource(R.string.pref_on_this_device),
            info = stringResource(R.string.pref_on_this_device_info),
        ),
        PrefGroup(
            listOf(
                navItem(
                    stringResource(R.string.pref_sync_page),
                    // Signed out, the Sync page's state would read Up to date over nothing.
                    if (sync.connected) state.text else stringResource(R.string.sync_lead),
                    icon = (if (sync.connected) state.icon else null) ?: XnotesIcons.sync,
                ) { s.onOpenSync() },
            ),
            caption = stringResource(R.string.pref_status),
        ),
    )
}

/** The Google account sync uses, with a way out; signed out, a way in, as the Sync page offers. */
@Composable
private fun AccountRow(sync: SyncEngine.State) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val accent = palette.accent.toComposeColor()
    var confirm by remember { mutableStateOf(false) }
    PrefRow {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            val letter = sync.email.firstOrNull()?.uppercaseChar()
            if (sync.connected && letter != null) Text(letter.toString(), color = accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            else Icon(XnotesIcons.sync, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        if (sync.connected) {
            val email = sync.email.ifEmpty { null }
            PrefLabel(email ?: stringResource(R.string.sync_drive), if (email != null) stringResource(R.string.sync_drive) else null, modifier = Modifier.weight(1f))
            PrefTextButton(stringResource(R.string.sync_disconnect)) { confirm = true }
        } else {
            val trouble = sync.trouble?.takeIf { it == SyncEngine.Trouble.NOT_GRANTED || it == SyncEngine.Trouble.FAILED }
            val desc = when {
                !SyncEngine.configured -> stringResource(R.string.sync_no_client)
                sync.status == SyncEngine.Status.SIGNING_IN -> stringResource(R.string.sync_signing_in)
                trouble != null -> troubleText(trouble)
                else -> stringResource(R.string.sync_connect_hint)
            }
            PrefLabel(stringResource(R.string.sync_drive), desc, modifier = Modifier.weight(1f))
            when {
                sync.status == SyncEngine.Status.SIGNING_IN -> PrefTextButton(stringResource(R.string.cancel)) { SyncEngine.cancelSignIn() }
                SyncEngine.configured -> PrefTextButton(stringResource(R.string.pref_connect)) {
                    SyncEngine.connect { url -> if (!openSignIn(context, url)) SyncEngine.cancelSignIn() }
                }
            }
        }
    }
    if (confirm) {
        SheetDialog(
            title = stringResource(R.string.sync_disconnect_title),
            onDismiss = { confirm = false },
            text = stringResource(R.string.sync_disconnect_body),
            foot = {
                ConfirmButtons(stringResource(R.string.sync_disconnect), { confirm = false }, ButtonKind.DESTROY) {
                    confirm = false
                    SyncEngine.disconnect()
                }
            },
        )
    }
}
