package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.core.shapes.ConnectorPage
import com.xnotes.core.shapes.ConnectorPreset
import com.xnotes.core.shapes.ConnectorPresets
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.ShapePage
import com.xnotes.core.shapes.ShapePreset
import com.xnotes.core.shapes.ShapePresets
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.ToolConversions
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import com.xnotes.ui.theme.Space
import com.xnotes.ui.theme.TextSize

/**
 * The shape tool's popup: its chips page by page, swiped sideways, the connectors below them the
 * same way, then the settings the chosen chip takes. A closed chip offers a fill with its own
 * colour, an open one or a connector a head at either end, and a star or polygon a minus/plus for
 * its count.
 */
@Composable
fun ShapeConfigPopup(editor: ToolPopupHost, onDismiss: () -> Unit) {
    var config by remember { mutableStateOf(editor.hostShapeConfig) }
    fun emit(next: ShapeConfig) {
        config = next
        editor.updateShapeConfig(next)
    }
    val chip = config.chip
    val connecting = config.connector != null
    val ink = editor.hostToolbarColors.getOrNull(editor.hostActiveColorIndex) ?: Rgba(0, 0, 0)

    ToolMenu(stringResource(R.string.title_shape), onDismiss, width = MENU_WIDTH.dp) {
        PanelCard(padding = PaddingValues(INSET.dp)) {
            ShapePager(config, onPage = { emit(config.copy(shapePage = it)) }, onPick = { emit(config.choose(it)) })
        }
        PanelCard(padding = PaddingValues(INSET.dp)) {
            ConnectorPager(config, onPage = { emit(config.copy(connectorPage = it)) }, onPick = { emit(config.choose(it)) })
        }
        MenuCard(buildList<MenuGroup> {
            if (!connecting && chip.counted) add { CountRow(config) { emit(config.copy(n = it)) } }
            if (!connecting && !config.placesCorners) {
                add {
                    MenuSwitch(stringResource(R.string.caption_perfect), config.perfect) { emit(config.copy(perfect = it)) }
                    if (!chip.kind.isEndpointShape) {
                        MenuSwitch(stringResource(R.string.caption_from_centre), config.fromCentre) { emit(config.copy(fromCentre = it)) }
                    }
                }
            }
            add {
                MenuSlider(stringResource(R.string.caption_width), config.strokeWidth.toFloat(), 1f..20f, step = ToolConversions.WIDTH_STEP.toFloat()) {
                    emit(config.copy(strokeWidth = it.toDouble()))
                }
            }
            if (!connecting && chip.kind.isClosed) {
                add {
                    MenuSwitch(stringResource(R.string.caption_fill), config.fill) { emit(config.copy(fill = it)) }
                    if (config.fill) {
                        FillColourRow(config.fillColor, ink, editor) { emit(config.copy(fillColor = it)) }
                        val minPct = (ShapeConfig.FILL_ALPHA_MIN * 100).toFloat()
                        MenuSlider(stringResource(R.string.caption_opacity), (config.fillAlpha * 100).toFloat(), minPct..100f, child = true) {
                            emit(config.copy(fillAlpha = (it / 100.0).coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX)))
                        }
                    }
                }
            } else {
                add { HeadRow(stringResource(R.string.caption_head_start), config.headStart, atStart = true) { emit(config.copy(headStart = it)) } }
                add { HeadRow(stringResource(R.string.caption_head_end), config.headEnd, atStart = false) { emit(config.copy(headEnd = it)) } }
            }
            add {
                MenuSwitch(stringResource(R.string.caption_dashed), config.dashed) { emit(config.copy(dashed = it)) }
                if (config.dashed) {
                    MenuSlider(stringResource(R.string.caption_dash), config.dashLength.toFloat(), 2f..40f, child = true) { emit(config.copy(dashLength = it.toDouble())) }
                    MenuSlider(stringResource(R.string.caption_gap), config.dashGap.toFloat(), 2f..40f, child = true) { emit(config.copy(dashGap = it.toDouble())) }
                }
            }
            add {
                MenuSwitch(stringResource(R.string.caption_neon), config.neon) { emit(config.copy(neon = it)) }
                if (config.neon) {
                    val intensity = ToolConversions.neonStrengthToIntensity(config.neonStrength).toFloat()
                    MenuSlider(stringResource(R.string.caption_glow_intensity), intensity, 0f..100f, child = true) {
                        emit(config.copy(neonStrength = ToolConversions.intensityToNeonStrength(it.toDouble())))
                    }
                }
            }
        })
    }
}

/** The shape chips, [ShapePresets.COLUMNS] to a row, one family to a page. */
@Composable
private fun ShapePager(config: ShapeConfig, onPage: (Int) -> Unit, onPick: (ShapePreset) -> Unit) {
    val pages = ShapePresets.pages
    ChipPager(pages.size, config.shapePage, { pageLabel(pages[it]) }, ShapePresets.ROWS, onPage) { page ->
        for (row in pages[page].presets.chunked(ShapePresets.COLUMNS)) {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                for (p in row) MenuTile(ShapeIcons.of(p), stringResource(presetLabel(p.key)), selected = p.key == config.preset, size = CHIP.dp) { onPick(p) }
            }
        }
    }
}

/** The connector chips, [ConnectorPresets.COLUMNS] to a row, two rows to a page. */
@Composable
private fun ConnectorPager(config: ShapeConfig, onPage: (Int) -> Unit, onPick: (ConnectorPreset) -> Unit) {
    val pages = ConnectorPresets.pages
    ChipPager(pages.size, config.connectorPage, { connectorPageLabel(pages[it]) }, ConnectorPresets.ROWS, onPage) { page ->
        for (row in pages[page].presets.chunked(ConnectorPresets.COLUMNS)) {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                for (p in row) MenuTile(ShapeIcons.connector(p), stringResource(connectorLabel(p.key)), selected = p.key == config.preset, size = CHIP.dp) { onPick(p) }
            }
        }
    }
}

/**
 * Chips swiped sideways a page at a time: the page's caption above with its dots, and every page
 * [rows] chips tall so a swipe never makes the popup jump. Remembers its page through [onPage].
 */
@Composable
private fun ChipPager(
    pageCount: Int,
    initialPage: Int,
    caption: (Int) -> Int,
    rows: Int,
    onPage: (Int) -> Unit,
    content: @Composable (Int) -> Unit,
) {
    val state = rememberPagerState(initialPage = initialPage.coerceIn(0, pageCount - 1)) { pageCount }
    LaunchedEffect(state.settledPage) { if (state.settledPage != initialPage) onPage(state.settledPage) }
    val palette = LocalPalette.current
    PanelCaption(stringResource(caption(state.currentPage))) {
        if (pageCount > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s6)) {
                for (i in 0 until pageCount) {
                    val on = i == state.currentPage
                    Box(Modifier.size(6.dp).clip(CircleShape).background((if (on) palette.accent else palette.border).toComposeColor()))
                }
            }
        }
    }
    HorizontalPager(state = state, modifier = Modifier.fillMaxWidth().height((rows * CHIP + (rows - 1) * GAP).dp)) { page ->
        Column(verticalArrangement = Arrangement.spacedBy(GAP.dp)) { content(page) }
    }
}

/**
 * The fill's colour: the outline's own, or one of the toolbar's swatches, the same ones in the same
 * order. Tapping the chosen swatch again opens the picker on it, as the toolbar does, and the swatch
 * takes the new colour everywhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FillColourRow(chosen: Rgba?, ink: Rgba, host: SwatchHost, onPick: (Rgba?) -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.padding(start = Space.s12, end = Space.s12, bottom = Space.s12)) {
        PanelCaption(stringResource(R.string.caption_fill_colour))
        FlowRow(
            Modifier.padding(horizontal = Space.s4),
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
            verticalArrangement = Arrangement.spacedBy(Space.s6),
        ) {
            Swatch(ink, selected = chosen == null, label = stringResource(R.string.fill_match_outline), mark = true) { onPick(null) }
            host.shownSwatches.forEachIndexed { i, c ->
                val colour = c.withAlpha(255)
                val on = chosen == colour
                Box {
                    Swatch(colour, selected = on, label = null) { if (on) editing = i else onPick(colour) }
                    if (editing == i) {
                        ColorPickerPopup(
                            initial = colour,
                            recents = host.hostRecentColors,
                            onDismiss = {
                                host.rememberSwatchColor(i)
                                editing = null
                            },
                            onPick = { picked ->
                                host.recolorSwatch(i, picked)
                                onPick(picked.withAlpha(255))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Rgba, selected: Boolean, label: String?, mark: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val body = @Composable {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(color.toComposeColor())
                .border(if (selected) 2.dp else 1.dp, (if (selected) palette.accent else palette.border).toComposeColor(), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (mark) {
                Icon(
                    XnotesIcons.link,
                    contentDescription = label,
                    tint = (if (color.luminance() > 0.55) Rgba(0, 0, 0) else Rgba(255, 255, 255)).toComposeColor(),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
    if (label != null) Tooltip(label) { body() } else body()
}

/** One end's head: a segment for each, drawn on a short line. */
@Composable
private fun HeadRow(caption: String, chosen: Head, atStart: Boolean, onPick: (Head) -> Unit) {
    val heads = Head.entries
    Column(Modifier.padding(Space.s12)) {
        PanelCaption(caption)
        IconSegmented(heads.map { ShapeIcons.head(it, atStart) }, heads.map { stringResource(headLabel(it)) }, heads.indexOf(chosen)) { onPick(heads[it]) }
    }
}

/** A star's points or a polygon's sides, a step at a time within what the kind can draw. */
@Composable
private fun CountRow(config: ShapeConfig, onChange: (Int) -> Unit) {
    val range = config.chip.kind.nRange ?: return
    val count = config.count.coerceIn(range.first, range.last)
    MenuRow(stringResource(countLabel(config.chip.kind.countKind))) {
        MenuStepper(
            "$count", stringResource(R.string.count_fewer), stringResource(R.string.count_more), Modifier.width(116.dp),
            canLess = count > range.first, canMore = count < range.last,
            onLess = { onChange(count - 1) }, onMore = { onChange(count + 1) },
        )
    }
}

@StringRes
private fun connectorPageLabel(page: ConnectorPage): Int =
    if (page.key == "uml") R.string.conn_page_uml else R.string.conn_page_connectors

@StringRes
internal fun connectorLabel(key: String): Int = when (key) {
    "conn_straight" -> R.string.conn_straight
    "conn_straight_arrow" -> R.string.conn_straight_arrow
    "conn_straight_both" -> R.string.conn_straight_both
    "conn_elbow" -> R.string.conn_elbow
    "conn_elbow_arrow" -> R.string.conn_elbow_arrow
    "conn_elbow_both" -> R.string.conn_elbow_both
    "conn_curved" -> R.string.conn_curved
    "conn_curved_arrow" -> R.string.conn_curved_arrow
    "conn_curved_both" -> R.string.conn_curved_both
    "conn_rounded" -> R.string.conn_rounded
    "conn_rounded_arrow" -> R.string.conn_rounded_arrow
    "conn_rounded_both" -> R.string.conn_rounded_both
    "uml_association" -> R.string.uml_association
    "uml_inheritance" -> R.string.uml_inheritance
    "uml_realization" -> R.string.uml_realization
    "uml_dependency" -> R.string.uml_dependency
    "uml_aggregation" -> R.string.uml_aggregation
    "uml_composition" -> R.string.uml_composition
    "uml_association_elbow" -> R.string.uml_association_elbow
    "uml_inheritance_elbow" -> R.string.uml_inheritance_elbow
    "uml_realization_elbow" -> R.string.uml_realization_elbow
    "uml_dependency_elbow" -> R.string.uml_dependency_elbow
    "uml_aggregation_elbow" -> R.string.uml_aggregation_elbow
    else -> R.string.uml_composition_elbow
}

@StringRes
private fun pageLabel(page: ShapePage): Int = when (page.key) {
    "flowchart" -> R.string.shape_page_flowchart
    "arrows" -> R.string.shape_page_arrows
    "solids_math" -> R.string.shape_page_solids_math
    else -> R.string.shape_page_basic
}

@StringRes
internal fun presetLabel(key: String): Int = when (key) {
    "line" -> R.string.shape_line
    "arrow" -> R.string.shape_arrow
    "rectangle" -> R.string.shape_rectangle
    "rounded_rect" -> R.string.shape_rounded_rect
    "square" -> R.string.shape_square
    "capsule" -> R.string.shape_capsule
    "ellipse" -> R.string.shape_ellipse
    "circle" -> R.string.shape_circle
    "triangle" -> R.string.shape_triangle
    "right_triangle" -> R.string.shape_right_triangle
    "diamond" -> R.string.shape_diamond
    "parallelogram" -> R.string.shape_parallelogram
    "trapezoid" -> R.string.shape_trapezoid
    "pentagon" -> R.string.shape_pentagon
    "hexagon" -> R.string.shape_hexagon
    "octagon" -> R.string.shape_octagon
    "star" -> R.string.shape_star
    "cross" -> R.string.shape_cross
    "heart" -> R.string.shape_heart
    "cloud" -> R.string.shape_cloud
    "ring" -> R.string.shape_ring
    "pie" -> R.string.shape_pie
    "arc" -> R.string.shape_arc
    ShapePresets.FREE_POLYGON -> R.string.shape_free_polygon
    "flow_process" -> R.string.shape_flow_process
    "flow_alt_process" -> R.string.shape_flow_alt_process
    "flow_decision" -> R.string.shape_flow_decision
    "flow_data" -> R.string.shape_flow_data
    "flow_terminator" -> R.string.shape_flow_terminator
    "flow_preparation" -> R.string.shape_flow_preparation
    "flow_predefined" -> R.string.shape_flow_predefined
    "flow_internal_storage" -> R.string.shape_flow_internal_storage
    "flow_document" -> R.string.shape_flow_document
    "flow_multidocument" -> R.string.shape_flow_multidocument
    "flow_manual_input" -> R.string.shape_flow_manual_input
    "flow_manual_operation" -> R.string.shape_flow_manual_operation
    "flow_connector" -> R.string.shape_flow_connector
    "flow_off_page" -> R.string.shape_flow_off_page
    "flow_database" -> R.string.shape_flow_database
    "flow_direct_access" -> R.string.shape_flow_direct_access
    "flow_display" -> R.string.shape_flow_display
    "flow_delay" -> R.string.shape_flow_delay
    "flow_stored_data" -> R.string.shape_flow_stored_data
    "flow_sort" -> R.string.shape_flow_sort
    "flow_merge" -> R.string.shape_flow_merge
    "flow_extract" -> R.string.shape_flow_extract
    "flow_summing" -> R.string.shape_flow_summing
    "flow_or" -> R.string.shape_flow_or
    "arrow_right" -> R.string.shape_arrow_right
    "arrow_left" -> R.string.shape_arrow_left
    "arrow_up" -> R.string.shape_arrow_up
    "arrow_down" -> R.string.shape_arrow_down
    "arrow_left_right" -> R.string.shape_arrow_left_right
    "arrow_up_down" -> R.string.shape_arrow_up_down
    "arrow_quad" -> R.string.shape_arrow_quad
    "arrow_bent" -> R.string.shape_arrow_bent
    "arrow_u_turn" -> R.string.shape_arrow_u_turn
    "arrow_chevron" -> R.string.shape_arrow_chevron
    "arrow_pentagon" -> R.string.shape_arrow_pentagon
    "arrow_notched" -> R.string.shape_arrow_notched
    "arrow_curved_right" -> R.string.shape_arrow_curved_right
    "arrow_curved_left" -> R.string.shape_arrow_curved_left
    "arrow_circular" -> R.string.shape_arrow_circular
    "arrow_striped" -> R.string.shape_arrow_striped
    "arrow_bent_up" -> R.string.shape_arrow_bent_up
    "arrow_left_up" -> R.string.shape_arrow_left_up
    "callout_rect" -> R.string.shape_callout_rect
    "callout_round" -> R.string.shape_callout_round
    "callout_oval" -> R.string.shape_callout_oval
    "callout_thought" -> R.string.shape_callout_thought
    "callout_line" -> R.string.shape_callout_line
    "burst" -> R.string.shape_burst
    "solid_cube" -> R.string.shape_solid_cube
    "solid_cylinder" -> R.string.shape_solid_cylinder
    "solid_cone" -> R.string.shape_solid_cone
    "solid_sphere" -> R.string.shape_solid_sphere
    "solid_pyramid" -> R.string.shape_solid_pyramid
    "solid_tetrahedron" -> R.string.shape_solid_tetrahedron
    "solid_tri_prism" -> R.string.shape_solid_tri_prism
    "solid_hex_prism" -> R.string.shape_solid_hex_prism
    "solid_frustum" -> R.string.shape_solid_frustum
    "solid_hemisphere" -> R.string.shape_solid_hemisphere
    "math_axes_2d" -> R.string.shape_math_axes_2d
    "math_axes_3d" -> R.string.shape_math_axes_3d
    "math_number_line" -> R.string.shape_math_number_line
    "math_grid" -> R.string.shape_math_grid
    "math_angle" -> R.string.shape_math_angle
    "math_right_angle" -> R.string.shape_math_right_angle
    "math_curly_brace" -> R.string.shape_math_curly_brace
    "math_square_bracket" -> R.string.shape_math_square_bracket
    "math_round_bracket" -> R.string.shape_math_round_bracket
    else -> R.string.shape_polygon
}

@StringRes
internal fun countLabel(kind: com.xnotes.core.shapes.CountKind): Int = when (kind) {
    com.xnotes.core.shapes.CountKind.SIDES -> R.string.caption_sides
    com.xnotes.core.shapes.CountKind.POINTS -> R.string.caption_points
    com.xnotes.core.shapes.CountKind.TICKS -> R.string.caption_ticks
    com.xnotes.core.shapes.CountKind.CELLS -> R.string.caption_cells
}

@StringRes
private fun headLabel(head: Head): Int = when (head) {
    Head.NONE -> R.string.head_none
    Head.OPEN -> R.string.head_open
    Head.FILLED -> R.string.head_filled
    Head.HOLLOW_TRIANGLE -> R.string.head_hollow_triangle
    Head.FILLED_DIAMOND -> R.string.head_filled_diamond
    Head.HOLLOW_DIAMOND -> R.string.head_hollow_diamond
}

/** The menu, and how far its chip cards sit their chips in from its edge. */
private const val MENU_WIDTH = 300
private const val INSET = 10

/** A chip is 38 dp across; six of them and their gaps fill a chip card's 260 dp, to within 2. */
private const val CHIP = 38
private const val GAP = 6
