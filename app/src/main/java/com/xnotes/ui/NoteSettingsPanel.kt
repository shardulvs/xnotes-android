package com.xnotes.ui

import com.xnotes.core.template.TemplateCatalog
import com.xnotes.ui.theme.MinTouchTarget
import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.PdfColorFilter
import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.canvas.ViewingMode
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageEdge
import com.xnotes.core.model.PageMargins
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageSizeChoice
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TemplateMemory
import com.xnotes.core.model.TemplateSettings
import com.xnotes.core.template.Template
import com.xnotes.settings.Preferences
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The note bar's gear and the panel it opens. The front page holds the page, the zoom and the
 * toggles reached for while writing; its rows open Styles, Margins and View, which keep every
 * control their popups had.
 */

private enum class NotePage(val depth: Int) { HOME(0), JUMP(1), STYLES(1), MARGINS(1), VIEW(1), LIMITS(1), CUSTOMIZE(2), FILTERS(2) }

/** The gear and its panel; [onOpenChange] hears it open and shut, as the reading islands must to stay up meanwhile. */
@Composable
internal fun NoteSettingsButton(
    editor: Editor,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onImportTemplate: () -> Unit,
    onOpenChange: (Boolean) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    // Margins stay open while the pages are turned, so several can be set in one go.
    var pinned by remember { mutableStateOf(false) }
    fun show(v: Boolean) {
        open = v
        if (!v) pinned = false
    }
    PrewarmTemplateThumbs(editor, open)
    DisposableEffect(open) {
        onOpenChange(open)
        onDispose { if (open) onOpenChange(false) }
    }
    SettingsButton(open, ::show, pinned) {
        NotePanel(editor, fullscreen, onToggleFullscreen, onImportTemplate, onPage = { pinned = it == NotePage.MARGINS }) { show(false) }
    }
}

@Composable
private fun NotePanel(
    editor: Editor,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onImportTemplate: () -> Unit,
    onPage: (NotePage) -> Unit,
    close: () -> Unit,
) {
    var page by remember { mutableStateOf(NotePage.HOME) }
    LaunchedEffect(page) { onPage(page) }
    // Each trip in from the front page reads the page as it is now, since the panel can turn pages.
    var visit by remember { mutableIntStateOf(0) }
    val styles = remember(visit) { StylesState(editor) }
    val margins = remember(visit) { MarginsState(editor) }
    val view = remember(visit, editor.viewDefaultsDark) { ViewState(editor) }
    fun go(to: NotePage) {
        if (page == NotePage.HOME) visit++
        page = to
    }
    PanelPages(page, { it.depth }) { p ->
        when (p) {
            NotePage.HOME -> HomePage(editor, fullscreen, onToggleFullscreen, ::go, close)
            NotePage.JUMP -> PageJumpPage(editor, onBack = { page = NotePage.HOME }, onJumped = close)
            NotePage.STYLES -> StylesPage(editor, styles, onImportTemplate, onBack = { page = NotePage.HOME }, onCustomize = { page = NotePage.CUSTOMIZE })
            NotePage.CUSTOMIZE -> CustomizePage(editor, styles) { page = NotePage.STYLES }
            NotePage.MARGINS -> MarginsPage(editor, margins) { page = NotePage.HOME }
            NotePage.VIEW -> ViewPage(editor, view, onBack = { page = NotePage.HOME }, onFilters = { page = NotePage.FILTERS })
            NotePage.FILTERS -> FiltersPage(editor, view) { page = NotePage.VIEW }
            NotePage.LIMITS -> LimitsPage(editor) { page = NotePage.HOME }
        }
    }
}

// Front page

@Composable
private fun ColumnScope.HomePage(editor: Editor, fullscreen: Boolean, onToggleFullscreen: () -> Unit, go: (NotePage) -> Unit, close: () -> Unit) {
    val vs = editor.viewSettings
    PageCard(editor) { go(NotePage.JUMP) }
    PanelGap()
    PanelCard {
        val prefs = editor.preferences
        PanelCaption(stringResource(R.string.title_zoom)) {
            LimitsLink(prefs.minZoomEnabled || prefs.maxZoomEnabled) { go(NotePage.LIMITS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            ZoomStepper(editor.zoomPercent, enabled = !editor.zoomLocked, onOut = editor::zoomOut, onIn = editor::zoomIn, modifier = Modifier.weight(1f))
            ZoomLockButton(editor.zoomLocked) { editor.toggleZoomLock() }
        }
        Spacer(Modifier.height(Space.s8))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            FitTile(stringResource(R.string.fit_page_short), XnotesIcons.fitPage, Modifier.weight(1f)) { editor.fitPage() }
            FitTile(stringResource(R.string.fit_width_short), XnotesIcons.fitWidth, Modifier.weight(1f), shortcut = Keys.FIT_ALL) { editor.fitWidth() }
            FitTile(stringResource(R.string.fit_height_short), XnotesIcons.fitHeight, Modifier.weight(1f)) { editor.fitHeight() }
        }
    }
    PanelGap()
    // Four tiles share the row with Hide tabs, so they take compact insides to keep their names whole.
    val tabs = editor.tabs
    val four = tabTileShown(tabs)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        QuickTile(XnotesIcons.fullscreen, stringResource(R.string.toolbar_fullscreen), fullscreenState(fullscreen), fullscreen, Modifier.weight(1f), compact = four) { onToggleFullscreen() }
        if (four) HideTabsTile(tabs, Modifier.weight(1f), compact = true)
        // Turning it either way shuts the panel, so the page is in view as the bar or the islands come.
        val reading = editor.readOnly
        QuickTile(
            XnotesIcons.bookOpen,
            stringResource(R.string.read_only),
            stringResource(if (reading) R.string.on else R.string.off),
            reading,
            Modifier.weight(1f),
            enabled = reading || editor.canReadOnly,
            compact = four,
        ) {
            close()
            editor.toggleReadOnly()
        }
        val speed = stringResource(R.string.speed_mm_s, tenths(editor.autoScrollSpeed))
        QuickTile(
            XnotesIcons.autoscroll,
            stringResource(R.string.caption_autoscroll),
            if (editor.autoScrollOn) speed else stringResource(R.string.off),
            editor.autoScrollOn,
            Modifier.weight(1f),
            enabled = vs.verticalScroll,
            compact = four,
        ) { editor.setAutoScroll(!editor.autoScrollOn) }
    }
    PanelGap()
    PanelCard(padding = PaddingValues(0.dp)) {
        // Styles and Margins change the pages, which a read-only note leaves as they are.
        if (!editor.readOnly) {
            NavRow(stringResource(R.string.title_styles), stylesSubtitle(editor), onClick = { go(NotePage.STYLES) }) { StylesPreview(editor) }
            CardDivider(60.dp)
            NavRow(stringResource(R.string.title_margins), marginsSubtitle(editor), onClick = { go(NotePage.MARGINS) }) { MarginsPreview(editor) }
            CardDivider(60.dp)
        }
        NavRow(stringResource(R.string.title_view), viewSubtitle(editor), onClick = { go(NotePage.VIEW) }) { ViewPreview(vs.mode) }
    }
}

/** What the Full screen tile says under its name: its key where there is a keyboard, else whether it is on. */
@Composable
internal fun fullscreenState(on: Boolean): String =
    if (keyboardAttached()) Keys.FULLSCREEN else stringResource(if (on) R.string.on else R.string.off)

/** "Limits off ›" at the zoom caption's end. */
@Composable
internal fun LimitsLink(on: Boolean, onClick: () -> Unit) {
    val accent = LocalPalette.current.accent.toComposeColor()
    Row(
        Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button, onClick = onClick).padding(start = Space.s8, end = Space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(if (on) R.string.limits_on else R.string.limits_off), color = accent, fontSize = TextSize.label, fontWeight = FontWeight.Medium)
        Icon(XnotesIcons.next, null, tint = accent, modifier = Modifier.size(14.dp))
    }
}

/**
 * Prev and next round a "3 of 12" over where the page sits in the note. Tapping the count slides
 * into [PageJumpPage], which jumps by page number and configures body numbering.
 */
@Composable
private fun PageCard(editor: Editor, onJump: () -> Unit) {
    val palette = LocalPalette.current
    val numbering = editor.pageNumbering
    val absNum = editor.pageIndex + 1
    val hasOffset = numbering.hasBodyOffset
    val showBody = editor.showBodyPageNumbers && hasOffset
    val primaryLabel = if (editor.pageCount > 0) numbering.displayLabel(editor.pageIndex, showBody) else "$absNum"
    val totalLabel = if (editor.pageCount > 0) numbering.displayTotal(editor.pageIndex, showBody) else "${editor.pageCount}"
    PanelCard {
        val keys = keyboardAttached()
        PanelCaption(stringResource(R.string.caption_page)) {
            if (hasOffset && editor.pageCount > 0) {
                CaptionValue(
                    if (showBody) stringResource(R.string.number_abs_badge, absNum, editor.pageCount)
                    else stringResource(R.string.number_body_badge, numbering.label(editor.pageIndex)),
                )
            } else if (keys) {
                CaptionHint("${Keys.PREV_PAGE} · ${Keys.NEXT_PAGE}")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            RoundButton(XnotesIcons.prev, stringResource(R.string.previous_page), enabled = editor.pageIndex > 0) { editor.prevPage() }
            val shape = MaterialTheme.shapes.small
            Row(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(shape)
                    .background(palette.bg.toComposeColor())
                    .border(1.dp, palette.border.toComposeColor(), shape)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.title_go_to_page), onClick = onJump),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(primaryLabel, color = palette.text.toComposeColor(), fontSize = TextSize.headline, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(Space.s8))
                Text(stringResource(R.string.page_of_label, totalLabel), color = palette.textDim.toComposeColor(), fontSize = TextSize.bodyLarge)
            }
            RoundButton(XnotesIcons.next, stringResource(R.string.next_page), enabled = editor.pageIndex < editor.pageCount - 1) { editor.nextPage() }
        }
        Spacer(Modifier.height(Space.s12))
        PagePosition(editor.pageIndex, editor.pageCount)
    }
}

/**
 * Go to page + body numbering sub-page inside the settings panel.
 *
 * Keeps jumping primary (with live destination mapping when body numbering differs from absolute)
 * and puts display preference and body-start numbering into its own clean card below.
 */
@Composable
private fun PageJumpPage(editor: Editor, onBack: () -> Unit, onJumped: () -> Unit) {
    val palette = LocalPalette.current
    val numbering = editor.pageNumbering
    val pageCount = editor.pageCount
    val hasOffset = numbering.hasBodyOffset
    val showBodyPref = editor.showBodyPageNumbers
    var byBody by remember { mutableStateOf(hasOffset && showBodyPref) }
    var jumpText by remember { mutableStateOf("") }
    var jumpSync by remember { mutableIntStateOf(0) }
    var startText by remember { mutableStateOf("${numbering.start + 1}") }
    var startSync by remember { mutableIntStateOf(0) }
    var startInvalid by remember { mutableStateOf(false) }

    LaunchedEffect(hasOffset, showBodyPref) {
        if (!hasOffset) {
            if (byBody) {
                byBody = false
                jumpText = ""
                jumpSync++
            }
        } else if (jumpText.isBlank()) {
            byBody = showBodyPref
        }
    }
    LaunchedEffect(numbering.start) {
        val synced = "${numbering.start + 1}"
        if (startText != synced) startText = synced
    }

    val activeByBody = hasOffset && byBody
    val trimmed = jumpText.trim()
    val resolvedIndex = if (trimmed.isEmpty()) null else if (activeByBody) numbering.resolve(trimmed) else numbering.resolveAbsolute(trimmed)
    val jumpInvalid = trimmed.isNotEmpty() && resolvedIndex == null
    val rangeLabel = numbering.validRangeLabel(activeByBody)

    fun commitJump() {
        val target = resolvedIndex ?: return
        editor.goToPage(target)
        onJumped()
    }

    fun applyStart(index: Int?) {
        if (index != null && index !in 0 until pageCount) return
        editor.setBodyStartPage(index)
        startText = "${editor.pageNumbering.start + 1}"
        startInvalid = false
        startSync++
    }

    PanelHeader(stringResource(R.string.title_go_to_page), onBack)

    PanelCard {
        val modes = com.xnotes.core.model.PageNumberMode.entries
        if (hasOffset) {
            PanelSegmented(
                modes.map { stringResource(if (it == com.xnotes.core.model.PageNumberMode.ABSOLUTE) R.string.number_absolute else R.string.number_body) },
                selected = modes.indexOf(if (activeByBody) com.xnotes.core.model.PageNumberMode.BODY else com.xnotes.core.model.PageNumberMode.ABSOLUTE),
                onSelect = { idx ->
                    val nextBody = modes[idx] == com.xnotes.core.model.PageNumberMode.BODY
                    if (nextBody != byBody) {
                        byBody = nextBody
                        jumpText = ""
                        jumpSync++
                    }
                },
            )
            Spacer(Modifier.height(Space.s12))
        }

        PanelCaption(stringResource(R.string.number_jump_target)) {
            when {
                jumpInvalid -> CaptionValue(stringResource(R.string.number_range_hint, rangeLabel))
                resolvedIndex != null && hasOffset -> CaptionValue(
                    if (activeByBody) stringResource(R.string.number_preview_absolute, resolvedIndex + 1)
                    else stringResource(R.string.number_preview_body, numbering.label(resolvedIndex)),
                )
                else -> CaptionHint(rangeLabel)
            }
        }

        val shape = MaterialTheme.shapes.small
        val goEnabled = resolvedIndex != null
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            Box(
                Modifier
                    .weight(1f)
                    .height(MinTouchTarget)
                    .clip(shape)
                    .background(palette.bg.toComposeColor())
                    .border(1.dp, (if (jumpInvalid) palette.accent else palette.border).toComposeColor(), shape)
                    .padding(horizontal = Space.s12),
                contentAlignment = Alignment.CenterStart,
            ) {
                key(jumpSync) {
                    NativeField(
                        value = jumpText,
                        onText = { jumpText = it },
                        modifier = Modifier.fillMaxWidth(),
                        numeric = !activeByBody,
                        maxLen = 16,
                        textSp = 15f,
                        placeholder = stringResource(
                            if (activeByBody && numbering.start > 0) R.string.number_input_placeholder_roman
                            else R.string.number_input_placeholder,
                        ),
                        onDone = ::commitJump,
                    )
                }
            }
            Box(
                Modifier
                    .height(MinTouchTarget)
                    .widthIn(min = 76.dp)
                    .clip(shape)
                    .background(if (goEnabled) palette.selectionBackground.toComposeColor() else panelColors().raised)
                    .clickable(enabled = goEnabled, role = Role.Button, onClick = ::commitJump)
                    .padding(horizontal = Space.s16),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.go),
                    color = (if (goEnabled) palette.selectionForeground else palette.disabled).toComposeColor(),
                    fontSize = TextSize.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }

    if ((!editor.readOnly || hasOffset) && pageCount > 0) {
        val isManual = editor.state.document.bodyStartPage != null
        Spacer(Modifier.height(Space.s16))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.number_body_section),
                color = palette.textDim.toComposeColor(),
                fontSize = TextSize.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (!editor.readOnly) {
                if (isManual) {
                    PanelChip(stringResource(R.string.number_auto)) { applyStart(null) }
                } else {
                    CaptionHint(stringResource(R.string.number_mode_auto))
                }
            }
        }
        Spacer(Modifier.height(Space.s6))

        val startOneBased = numbering.start + 1
        val canDec = startOneBased > 1
        val canInc = startOneBased < pageCount
        val stepperShape = MaterialTheme.shapes.small
        val currentIsBodyFirst = numbering.isBodyFirst(editor.pageIndex)

        PanelCard(padding = PaddingValues(vertical = Space.s2)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(start = Space.s16, end = Space.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.number_display_mode),
                    color = palette.text.toComposeColor(),
                    fontSize = TextSize.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(156.dp)) {
                    val modes = com.xnotes.core.model.PageNumberMode.entries
                    PanelSegmented(
                        modes.map { stringResource(if (it == com.xnotes.core.model.PageNumberMode.ABSOLUTE) R.string.number_short_absolute else R.string.number_short_body) },
                        selected = modes.indexOf(if (showBodyPref) com.xnotes.core.model.PageNumberMode.BODY else com.xnotes.core.model.PageNumberMode.ABSOLUTE),
                        onSelect = { idx -> editor.setShowBodyPageNumbers(modes[idx] == com.xnotes.core.model.PageNumberMode.BODY) },
                        height = 32.dp,
                    )
                }
            }
            if (!editor.readOnly) {
                CardDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(start = Space.s16, end = Space.s12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.number_start),
                        color = palette.text.toComposeColor(),
                        fontSize = TextSize.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        Modifier
                            .height(44.dp)
                            .clip(stepperShape)
                            .background(palette.bg.toComposeColor())
                            .border(1.dp, (if (startInvalid) palette.accent else palette.border).toComposeColor(), stepperShape),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(44.dp)
                                .fillMaxHeight()
                                .clickable(enabled = canDec, role = Role.Button) { applyStart(numbering.start - 1) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                XnotesIcons.minus,
                                null,
                                tint = (if (canDec) palette.text else palette.disabled).toComposeColor(),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Box(Modifier.width(1.dp).height(24.dp).background(palette.border.toComposeColor()))
                        Box(Modifier.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            key(startSync) {
                                NativeField(
                                    value = startText,
                                    onText = { raw ->
                                        startText = raw
                                        val cleaned = raw.trim()
                                        if (cleaned.isEmpty()) {
                                            startInvalid = false
                                        } else {
                                            val parsed = cleaned.toIntOrNull()
                                            if (parsed != null && parsed in 1..pageCount) {
                                                startInvalid = false
                                                if (parsed - 1 != numbering.start || !numbering.isBodyFirst(parsed - 1)) {
                                                    editor.setBodyStartPage(parsed - 1)
                                                }
                                            } else {
                                                startInvalid = true
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    numeric = true,
                                    maxLen = 6,
                                    centered = true,
                                    textSp = 14f,
                                    onBlur = {
                                        startText = "${editor.pageNumbering.start + 1}"
                                        startInvalid = false
                                    },
                                )
                            }
                        }
                        Box(Modifier.width(1.dp).height(24.dp).background(palette.border.toComposeColor()))
                        Box(
                            Modifier
                                .width(44.dp)
                                .fillMaxHeight()
                                .clickable(enabled = canInc, role = Role.Button) { applyStart(numbering.start + 1) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                XnotesIcons.plus,
                                null,
                                tint = (if (canInc) palette.text else palette.disabled).toComposeColor(),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                CardDivider()
                Box(Modifier.fillMaxWidth().padding(horizontal = Space.s12, vertical = Space.s12)) {
                    if (currentIsBodyFirst) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(MinTouchTarget)
                                .clip(stepperShape)
                                .background(palette.bg.toComposeColor())
                                .border(1.dp, palette.border.toComposeColor(), stepperShape)
                                .padding(horizontal = Space.s12),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(XnotesIcons.check, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Space.s6))
                            Text(
                                stringResource(R.string.number_current_is_start),
                                color = palette.textDim.toComposeColor(),
                                fontSize = TextSize.body,
                                maxLines = 1,
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(MinTouchTarget)
                                .clip(stepperShape)
                                .background(panelColors().raised)
                                .border(1.dp, palette.border.toComposeColor(), stepperShape)
                                .clickable(role = Role.Button) { applyStart(editor.pageIndex) }
                                .padding(horizontal = Space.s12),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(R.string.number_use_current_page, editor.pageIndex + 1),
                                color = palette.text.toComposeColor(),
                                fontSize = TextSize.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.s12))
        val footerText = if (startInvalid) {
            stringResource(R.string.number_start_invalid, pageCount)
        } else {
            bodyNumberingSummary(numbering, pageCount)
        }
        Text(
            footerText,
            color = (if (startInvalid) palette.text else palette.textDim).toComposeColor(),
            fontSize = TextSize.label,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = Space.s4),
        )
    }
}

@Composable
private fun bodyNumberingSummary(numbering: com.xnotes.core.model.PageNumbering, pageCount: Int): String {
    val start = numbering.start
    val body = numbering.bodyRange().orEmpty()
    val front = numbering.frontRange().orEmpty()
    return when {
        start == 0 && !numbering.hasBodyOffset -> stringResource(R.string.number_hint_default)
        start == 0 -> stringResource(R.string.number_hint_pdf_labels, body)
        start == 1 && pageCount == 2 -> stringResource(R.string.number_hint_front_one_body_one, body)
        start == 1 -> stringResource(R.string.number_hint_front_one_body_many, pageCount, body)
        start == pageCount - 1 -> stringResource(R.string.number_hint_front_many_body_one, start, front, pageCount, body)
        else -> stringResource(R.string.number_hint_front_many_body_many, start, front, start + 1, pageCount, body)
    }
}

private const val MAX_TICKS = 30

/** Where the page sits in the note: a tick a page, or one track once ticks would crowd. */
@Composable
private fun PagePosition(index: Int, count: Int) {
    val palette = LocalPalette.current
    val on = palette.accent.toComposeColor()
    val past = on.copy(alpha = 0.4f)
    val rest = palette.border.toComposeColor()
    Canvas(Modifier.fillMaxWidth().padding(horizontal = Space.s4).height(4.dp)) {
        val h = size.height
        val r = CornerRadius(h / 2)
        if (count <= 0) return@Canvas
        if (count <= MAX_TICKS) {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (count - 1)) / count
            for (i in 0 until count) {
                drawRoundRect(if (i == index) on else if (i < index) past else rest, Offset(i * (w + gap), 0f), Size(w, h), r)
            }
        } else {
            val mark = max(8.dp.toPx(), size.width / count)
            val x = (size.width - mark) * index / (count - 1)
            drawRoundRect(rest, size = size, cornerRadius = r)
            drawRoundRect(past, size = Size(x + mark, h), cornerRadius = r)
            drawRoundRect(on, Offset(x, 0f), Size(mark, h), r)
        }
    }
}

/** Tenths as the autoscroll slider shows them: "1.2", "5". */
private fun tenths(v: Int): String = if (v % 10 == 0) "${v / 10}" else "%.1f".format(v / 10f)

// What the front page's rows say and show

/** How the current page draws its template: the Styles popup's current-page reading of it. */
private class PageLook(val key: String, val template: Template?, val drawing: TemplateDrawing)

@Composable
private fun currentPageLook(editor: Editor): PageLook {
    val doc = editor.documentStyle
    val page = editor.currentPageStyle
    val key = page.template ?: doc.template ?: PageTemplates.NONE
    val t = if (key == PageTemplates.NONE) null else editor.templateFor(key)
    val lower = doc.takeIf { (it.template ?: PageTemplates.NONE) == key }
    val look = TemplateLook.of(page, lower, LocalPalette.current.paper, below = doc)
    val drawing = if (t != null) TemplateDrawing.of(t, page.settings, lower?.settings, look.paper, editor.documentDpi)
    else TemplateDrawing(look, com.xnotes.core.template.TemplateValues(emptyMap(), emptyMap()))
    return PageLook(key, t, drawing)
}

@Composable
private fun StylesPreview(editor: Editor) {
    val look = currentPageLook(editor)
    val t = look.template
    if (t != null) {
        val d = look.drawing
        TemplatePreview(t, look.key, editor.currentPageMm, d.look.ink, d.look.accent, d.look.paper, d.values, 30.dp)
    } else {
        val (w, h) = editor.currentPageMm
        Box(
            Modifier
                .size(30.dp, 30.dp * (h / w).coerceIn(0.5, 1.4).toFloat())
                .clip(RoundedCornerShape(3.dp))
                .background(look.drawing.look.paper.toComposeColor())
                .border(1.dp, previewEdge(), RoundedCornerShape(3.dp)),
        )
    }
}

/** The outline of a front-page preview, strong enough to hold a page the colour of the card. */
@Composable
private fun previewEdge(): Color = LocalPalette.current.textDim.toComposeColor().copy(alpha = 0.4f)

@Composable
private fun stylesSubtitle(editor: Editor): String {
    val name = currentPageLook(editor).template?.name ?: stringResource(R.string.no_template)
    val size = editor.newPageSize?.let { stringResource(R.string.new_pages_size, pageSizeLabel(it.size)) }
    return listOfNotNull(name, size).joinToString(" · ")
}

/** The current page's margins as fractions: its own edges over the note's. */
private fun effectiveMargins(editor: Editor): FloatArray {
    val doc = editor.documentMargins
    val page = editor.currentPageMargins
    return floatArrayOf(
        (page.left ?: doc.left ?: 0.0).toFloat(),
        (page.top ?: doc.top ?: 0.0).toFloat(),
        (page.right ?: doc.right ?: 0.0).toFloat(),
        (page.bottom ?: doc.bottom ?: 0.0).toFloat(),
    )
}

private val EDGE_ORDER = listOf(PageEdge.LEFT, PageEdge.TOP, PageEdge.RIGHT, PageEdge.BOTTOM)

private fun FloatArray.of(e: PageEdge): Float = this[EDGE_ORDER.indexOf(e)]

@Composable
private fun marginsSubtitle(editor: Editor): String {
    val f = effectiveMargins(editor)
    val set = PageEdge.entries.filter { f.of(it) > 0f }
    if (set.isEmpty()) return stringResource(R.string.none)
    return set.map { stringResource(R.string.margin_edge_value, stringResource(it.labelRes), (f.of(it) * 100).roundToInt()) }.joinToString(" · ")
}

@Composable
private fun MarginsPreview(editor: Editor) {
    val palette = LocalPalette.current
    val look = currentPageLook(editor)
    val paper = look.drawing.look.paper.toComposeColor()
    val color = (editor.currentPageMargins.color ?: editor.documentMargins.color)?.toComposeColor() ?: paper
    val (w, h) = editor.currentPageMm
    val f = effectiveMargins(editor)
    val ink = MarginInk(paper, color, previewEdge(), palette.textDim.toComposeColor().copy(alpha = 0.25f), palette.accent.toComposeColor())
    Canvas(Modifier.size(32.dp, 42.dp)) { marginPage(Rect(Offset.Zero, size), (h / w).toFloat(), f, ink, null, 1.dp.toPx(), rules = 6) }
}

@Composable
private fun viewSubtitle(editor: Editor): String {
    val vs = editor.viewSettings
    val parts = mutableListOf(stringResource(modeLabel(vs.mode)))
    if (vs.verticalScroll) parts += stringResource(R.string.vertical_scrolling_lower)
    if (vs.rotation != 0) parts += stringResource(R.string.rotated_degrees, vs.rotation)
    if (vs.filtersOn) parts += stringResource(R.string.filters_on)
    return parts.joinToString(" · ")
}

private fun modeLabel(m: ViewingMode) = when (m) {
    ViewingMode.SINGLE -> R.string.view_single
    ViewingMode.DOUBLE -> R.string.view_double
    ViewingMode.COVER -> R.string.view_cover
}

@Composable
private fun ViewPreview(mode: ViewingMode) {
    val palette = LocalPalette.current
    // Drawn pages, not the note's paper, which can be the well's own colour.
    val paper = palette.textDim.toComposeColor().copy(alpha = 0.6f)
    val well = palette.bg.toComposeColor()
    val edge = previewEdge()
    Canvas(Modifier.size(32.dp, 42.dp)) {
        val r = CornerRadius(3.dp.toPx())
        drawRoundRect(well, cornerRadius = r)
        drawRoundRect(edge, cornerRadius = r, style = Stroke(1.dp.toPx()))
        val u = size.width / 32f
        val pr = CornerRadius(1.5f * u)
        when (mode) {
            ViewingMode.SINGLE -> {
                drawRoundRect(paper, Offset(8 * u, 4 * u), Size(16 * u, 15 * u), pr)
                drawRoundRect(paper, Offset(8 * u, 22 * u), Size(16 * u, 20 * u), pr)
            }
            ViewingMode.DOUBLE -> {
                drawRoundRect(paper, Offset(3.5f * u, 12 * u), Size(12 * u, 18 * u), pr)
                drawRoundRect(paper, Offset(16.5f * u, 12 * u), Size(12 * u, 18 * u), pr)
            }
            ViewingMode.COVER -> drawRoundRect(paper, Offset(16.5f * u, 12 * u), Size(12 * u, 18 * u), pr)
        }
    }
}

// Styles

/** The Styles page's working copy, kept above the pages so Customize shares it. */
private class StylesState(editor: Editor) {
    var tab by mutableIntStateOf(0) // 0 = All Pages, 1 = Current Page
    var docStyle by mutableStateOf(editor.documentStyle)
    var pageStyle by mutableStateOf(editor.currentPageStyle)
    // "Default for new notes" shows once All Pages differs from the saved default and stays for the visit.
    var showNewNoteRow by mutableStateOf(editor.documentStyle != editor.newNoteStyle)
    val memory = TemplateMemory()
    val style: PageStyle get() = if (tab == 0) docStyle else pageStyle

    // Both levels are read back: a template picked for All Pages also changes the pages following it.
    fun synced(editor: Editor) {
        docStyle = editor.documentStyle
        pageStyle = editor.currentPageStyle
        if (docStyle != editor.newNoteStyle) showNewNoteRow = true
    }

    fun apply(editor: Editor, next: PageStyle) {
        if (tab == 0) editor.setDocumentStyle(next) else editor.setCurrentPageStyle(next)
        synced(editor)
    }

    fun pick(editor: Editor, key: String?) {
        if (tab == 0) editor.setDocumentTemplate(key ?: PageTemplates.NONE, memory) else editor.setCurrentPageTemplate(key, memory)
        synced(editor)
    }
}

/** What the level on show draws: its template, the level below whose settings show through, its colours. */
private class StylesView(val shownKey: String, val shown: Template?, val lower: PageStyle?, val look: TemplateLook)

private fun StylesState.view(editor: Editor, defaultPaper: Rgba): StylesView {
    // With no template of its own, the page tab shows the document's.
    val inherited = if (tab == 0) PageTemplates.NONE else docStyle.template ?: PageTemplates.NONE
    val shownKey = style.template ?: inherited
    val shown = if (shownKey == PageTemplates.NONE) null else editor.templateFor(shownKey)
    val lower = docStyle.takeIf { tab == 1 && (it.template ?: PageTemplates.NONE) == shownKey }
    return StylesView(shownKey, shown, lower, TemplateLook.of(style, lower, defaultPaper, below = if (tab == 1) docStyle else null))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StylesPage(editor: Editor, s: StylesState, onImportTemplate: () -> Unit, onBack: () -> Unit, onCustomize: () -> Unit) {
    val palette = LocalPalette.current
    val style = s.style
    val v = s.view(editor, palette.paper)
    fun drawing(e: TemplateCatalog.Entry): TemplateDrawing {
        val kept = if (s.tab == 0) s.memory.recall(null, e.key) else editor.currentPage?.let { s.memory.recall(it, e.key) }
        return TemplateDrawing.inStrip(e, style, v.shownKey, kept, s.docStyle.takeIf { s.tab == 1 }, v.look.paper, editor.documentDpi)
    }

    PanelHeader(stringResource(R.string.title_styles), onBack, onReset = if (s.tab == 0) ({ editor.resetDocumentStyle(s.memory); s.synced(editor) }) else null)
    PanelSegmented(listOf(stringResource(R.string.all_pages), stringResource(R.string.current_page)), s.tab, { s.tab = it })

    Spacer(Modifier.height(Space.s12))
    MenuCard(listOf {
        ColourRow(stringResource(R.string.caption_page_colour), style.pageColor, v.look.paper, editor, SwatchRole.PAPER) { s.apply(editor, style.copy(pageColor = it)) }
    })

    Spacer(Modifier.height(Space.s16))
    PanelCaption(stringResource(R.string.caption_template))
    val libraryVersion = TemplateLibraryUi.version
    // On the cover, its own tab lists cover designs instead of page templates.
    val coverPage = s.tab == 1 && editor.currentPageIsCover
    val choices = remember(libraryVersion, s.tab, coverPage) {
        editor.templateChoices(if (coverPage) com.xnotes.core.template.TemplateKind.COVER else com.xnotes.core.template.TemplateKind.PAGE)
    }
    TemplateGrid(
        entries = choices,
        selected = style.template,
        withDefault = s.tab == 1,
        inheritedKey = s.docStyle.template ?: PageTemplates.NONE,
        paper = v.look.paper,
        pageMm = editor.currentPageMm,
        drawing = ::drawing,
        onSelect = { s.pick(editor, it) },
        onImport = onImportTemplate,
        onRemove = { editor.removeTemplate(it) },
        onKeep = { editor.keepNoteTemplate(it) },
    )
    val shown = v.shown
    if (shown != null) {
        Spacer(Modifier.height(Space.s12))
        Row(Modifier.fillMaxWidth().padding(start = Space.s4), verticalAlignment = Alignment.CenterVertically) {
            Text(
                shown.name,
                color = palette.text.toComposeColor(),
                fontSize = TextSize.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = Space.s8),
            )
            PanelChip(stringResource(R.string.customize), icon = XnotesIcons.sliders, onClick = onCustomize)
        }
    }
    if (s.tab == 0 && s.showNewNoteRow && !s.docStyle.isEmpty) {
        Spacer(Modifier.height(Space.s4))
        PanelCheck(stringResource(R.string.default_for_new_notes), !editor.newNoteStyle.isEmpty && s.docStyle == editor.newNoteStyle) { on ->
            editor.saveNewNoteStyle(if (on) s.docStyle else PageStyle())
        }
    }

    Box(Modifier.padding(vertical = Space.s16).fillMaxWidth().height(1.dp).background(palette.border.toComposeColor()))
    NewPageSize(editor)
}

/** The size of pages added to the note: the page before's, a named size turned either way, or Custom's sides. */
@Composable
private fun NewPageSize(editor: Editor) {
    var choice by remember { mutableStateOf(editor.newPageSize) }
    fun apply(next: PageSizeChoice?) {
        choice = next
        editor.setNewPageSize(next)
    }
    PanelCaption(stringResource(R.string.caption_new_page_size))
    val c = choice
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        // A first pick starts from the Preferences size, so Custom opens on the sides typed there.
        SizeField(c?.size, stringResource(R.string.same_as_previous), Modifier.weight(1f)) { size ->
            apply(size?.let { (choice ?: editor.preferences.defaultPageChoice).copy(size = it) })
        }
        if (c != null && c.size != PageSize.CUSTOM) {
            Box(Modifier.width(104.dp)) {
                PanelSegmented(2, if (c.orientation == Orientation.PORTRAIT) 0 else 1, { i ->
                    apply(c.copy(orientation = if (i == 0) Orientation.PORTRAIT else Orientation.LANDSCAPE))
                }, height = 32.dp) { i, on ->
                    val tint = LocalPalette.current.let { (if (on) it.selectionForeground else it.textDim).toComposeColor() }
                    Box(Modifier.size(if (i == 0) 11.dp else 15.dp, if (i == 0) 15.dp else 11.dp).border(1.6.dp, tint, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
    if (c != null && c.size == PageSize.CUSTOM) {
        Spacer(Modifier.height(Space.s12))
        // The fields keep the callback they were built with, so it reads the choice as it is now.
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            SideField(stringResource(R.string.width_mm), c.customWidthMm, Modifier.weight(1f)) { mm -> choice?.let { apply(it.copy(customWidthMm = mm)) } }
            SideField(stringResource(R.string.height_mm), c.customHeightMm, Modifier.weight(1f)) { mm -> choice?.let { apply(it.copy(customHeightMm = mm)) } }
        }
    }
}

/** The page size menu dressed as a panel field; [unset] picks null. */
@Composable
private fun SizeField(size: PageSize?, unset: String, modifier: Modifier, onSelect: (PageSize?) -> Unit) {
    val palette = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.small
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(shape)
                .background(palette.bg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), shape)
                .clickable(role = Role.DropdownList) { expanded = true }
                .padding(start = Space.s16, end = Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(size?.let { pageSizeLabel(it) } ?: unset, color = palette.text.toComposeColor(), fontSize = TextSize.bodyLarge, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(XnotesIcons.chevronDown, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ChoiceMenuItem(size == null, onClick = { onSelect(null); expanded = false }) { fg -> Text(unset, color = fg) }
            PageSize.entries.forEach { s ->
                ChoiceMenuItem(s == size, onClick = { onSelect(s); expanded = false }) { fg -> Text(pageSizeLabel(s), color = fg) }
            }
        }
    }
}

/** The Styles page's second page: the shown template's colours and every parameter it declares. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomizePage(editor: Editor, s: StylesState, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val v = s.view(editor, palette.paper)
    val t = v.shown
    if (t == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val style = s.style
    val look = v.look
    val dpi = editor.documentDpi
    fun apply(next: PageStyle) = s.apply(editor, next)

    PanelHeader(t.name, onBack, onReset = { apply(style.withSettings(TemplateSettings())) })
    Text(
        listOfNotNull(stringResource(if (s.tab == 0) R.string.all_pages else R.string.current_page), t.description).joinToString(" · "),
        color = palette.textDim.toComposeColor(),
        fontSize = TextSize.label,
        modifier = Modifier.padding(horizontal = Space.s4),
    )
    Spacer(Modifier.height(Space.s12))
    Column(verticalArrangement = Arrangement.spacedBy(Space.s8)) {
        TemplateCards(t, style, v.lower, look, dpi, editor, withPaper = false, withInk = true, apply = ::apply)
    }
}

// Margins

private class MarginsState(editor: Editor) {
    var tab by mutableIntStateOf(0) // 0 = All Pages, 1 = Current Page
    var edge by mutableStateOf(PageEdge.LEFT)
    var docMargins by mutableStateOf(editor.documentMargins)
    var pageMargins by mutableStateOf(editor.currentPageMargins)
    val margins: PageMargins get() = if (tab == 0) docMargins else pageMargins

    fun apply(editor: Editor, next: PageMargins) {
        if (tab == 0) {
            docMargins = next
            editor.setDocumentMargins(next)
        } else {
            pageMargins = next
            editor.setCurrentPageMargins(next)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarginsPage(editor: Editor, s: MarginsState, onBack: () -> Unit) {
    val palette = LocalPalette.current
    // The panel stays open while the pages turn, so Current page follows the page in view.
    LaunchedEffect(editor.pageIndex) { s.pageMargins = editor.currentPageMargins }
    val margins = s.margins
    // An unset edge inherits: the current page falls back to the document, the document to none.
    val below = if (s.tab == 1) s.docMargins else null
    fun fraction(e: PageEdge) = (margins.edge(e) ?: below?.edge(e) ?: 0.0).toFloat()
    val own = margins.edge(s.edge)
    val percent = (fraction(s.edge) * 100f).coerceIn(0f, 100f)

    PanelHeader(stringResource(R.string.title_margins), onBack, onReset = { s.apply(editor, PageMargins()) })
    PanelSegmented(listOf(stringResource(R.string.all_pages), stringResource(R.string.current_page)), s.tab, { s.tab = it })

    Spacer(Modifier.height(Space.s16))
    PanelCaption(stringResource(R.string.caption_edge)) { CaptionHint(stringResource(R.string.tap_an_edge)) }
    val paper = currentPageLook(editor).drawing.look.paper.toComposeColor()
    val color = (margins.color ?: below?.color)?.toComposeColor() ?: paper
    val (w, h) = editor.currentPageMm
    EdgePicker(
        aspect = (h / w).toFloat(),
        fractions = FloatArray(4) { fraction(EDGE_ORDER[it]) },
        selected = s.edge,
        ink = MarginInk(paper, color, palette.border.toComposeColor(), palette.textDim.toComposeColor().copy(alpha = 0.25f), palette.accent.toComposeColor()),
        label = { e -> stringResource(R.string.margin_edge_value, stringResource(e.labelRes), (fraction(e) * 100).roundToInt()) },
        onPick = { s.edge = it },
    )

    Spacer(Modifier.height(Space.s16))
    PanelCaption(stringResource(s.edge.labelRes)) {
        CaptionValue("${percent.roundToInt()}%" + if (own == null) stringResource(R.string.default_suffix) else "")
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
        PanelChip(stringResource(R.string.default_choice), own == null) { s.apply(editor, margins.withEdge(s.edge, null)) }
        androidx.compose.material3.Slider(
            value = percent,
            onValueChange = { s.apply(editor, margins.withEdge(s.edge, it.toDouble() / 100.0)) },
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(Space.s12))
    PanelCaption(stringResource(R.string.caption_colour))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s8), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
        PanelChip(stringResource(R.string.default_choice), margins.color == null) { s.apply(editor, margins.copy(color = null)) }
        SwatchCircles(editor, SwatchRole.PAPER, margins.color) { s.apply(editor, margins.copy(color = it)) }
    }
}

private class MarginInk(val paper: Color, val margin: Color, val edge: Color, val rule: Color, val accent: Color)

/**
 * A page of [aspect] (height over width) with its margins as fractions (left, top, right, bottom)
 * laid outside it, fitted into [area] and centred; the [selected] edge is tinted and outlined.
 */
private fun DrawScope.marginPage(area: Rect, aspect: Float, f: FloatArray, ink: MarginInk, selected: PageEdge?, hairline: Float, rules: Int = 16) {
    val (l, t, r, b) = listOf(f[0], f[1], f[2], f[3])
    val unitsW = 1f + l + r
    val unitsH = aspect * (1f + t + b)
    val s = min(area.width / unitsW, area.height / unitsH)
    val ext = Rect(Offset(area.center.x - unitsW * s / 2, area.center.y - unitsH * s / 2), Size(unitsW * s, unitsH * s))
    val page = Rect(ext.left + l * s, ext.top + t * aspect * s, ext.right - r * s, ext.bottom - b * aspect * s)
    drawRect(ink.margin, ext.topLeft, ext.size)
    drawRect(ink.paper, page.topLeft, page.size)
    val step = max(page.height / rules, 3 * hairline)
    var y = page.top + step
    while (y < page.bottom - step / 2) {
        drawLine(ink.rule, Offset(page.left + step / 2, y), Offset(page.right - step / 2, y), hairline)
        y += step
    }
    if (l + t + r + b > 0f) {
        drawRect(ink.accent.copy(alpha = 0.6f), page.topLeft, page.size, style = Stroke(hairline, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * hairline, 3 * hairline))))
    }
    drawRect(ink.edge, ext.topLeft, ext.size, style = Stroke(hairline))
    if (selected == null) return
    val band = when (selected) {
        PageEdge.LEFT -> Rect(ext.left, ext.top, page.left, ext.bottom)
        PageEdge.RIGHT -> Rect(page.right, ext.top, ext.right, ext.bottom)
        PageEdge.TOP -> Rect(ext.left, ext.top, ext.right, page.top)
        PageEdge.BOTTOM -> Rect(ext.left, page.bottom, ext.right, ext.bottom)
    }
    if (band.width < 2 * hairline || band.height < 2 * hairline) {
        // Nothing on that edge yet: mark the edge itself.
        val (a, z) = when (selected) {
            PageEdge.LEFT -> Offset(page.left, ext.top) to Offset(page.left, ext.bottom)
            PageEdge.RIGHT -> Offset(page.right, ext.top) to Offset(page.right, ext.bottom)
            PageEdge.TOP -> Offset(ext.left, page.top) to Offset(ext.right, page.top)
            PageEdge.BOTTOM -> Offset(ext.left, page.bottom) to Offset(ext.right, page.bottom)
        }
        drawLine(ink.accent, a, z, 2.5f * hairline)
    } else {
        drawRect(ink.accent.copy(alpha = 0.3f), band.topLeft, band.size)
        drawRect(ink.accent, band.topLeft, band.size, style = Stroke(2 * hairline))
    }
}

/** The page drawn with its margins; tapping near an edge, or its label, picks that edge. */
@Composable
private fun EdgePicker(aspect: Float, fractions: FloatArray, selected: PageEdge, ink: MarginInk, label: @Composable (PageEdge) -> String, onPick: (PageEdge) -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    Box(
        Modifier
            .fillMaxWidth()
            .height(206.dp)
            .clip(shape)
            .background(palette.bg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), shape),
    ) {
        Canvas(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        val dx = (p.x - size.width / 2f) / (size.width / 2f)
                        val dy = (p.y - size.height / 2f) / (size.height / 2f)
                        onPick(
                            if (abs(dx) > abs(dy)) (if (dx < 0) PageEdge.LEFT else PageEdge.RIGHT)
                            else (if (dy < 0) PageEdge.TOP else PageEdge.BOTTOM),
                        )
                    }
                },
        ) {
            val area = Rect(84.dp.toPx(), 30.dp.toPx(), size.width - 84.dp.toPx(), size.height - 30.dp.toPx())
            marginPage(area, aspect, fractions, ink, selected, 1.dp.toPx())
        }
        EdgeLabel(label(PageEdge.TOP), selected == PageEdge.TOP, Modifier.align(Alignment.TopCenter).padding(top = Space.s4)) { onPick(PageEdge.TOP) }
        EdgeLabel(label(PageEdge.BOTTOM), selected == PageEdge.BOTTOM, Modifier.align(Alignment.BottomCenter).padding(bottom = Space.s4)) { onPick(PageEdge.BOTTOM) }
        EdgeLabel(label(PageEdge.LEFT), selected == PageEdge.LEFT, Modifier.align(Alignment.CenterStart).padding(start = Space.s8)) { onPick(PageEdge.LEFT) }
        EdgeLabel(label(PageEdge.RIGHT), selected == PageEdge.RIGHT, Modifier.align(Alignment.CenterEnd).padding(end = Space.s8)) { onPick(PageEdge.RIGHT) }
    }
}

@Composable
private fun EdgeLabel(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        modifier
            .height(24.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.selectionBackground.toComposeColor() else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s8),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = (if (selected) palette.selectionForeground else palette.textDim).toComposeColor(),
            fontSize = TextSize.label,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

// View

private class ViewState(editor: Editor) {
    // Same visit-sticky rule as the Styles page's "Default for new notes" row.
    var showDefaultRow by mutableStateOf(editor.viewSettings != editor.viewDefaults)
    // Unchecking "Default for all notes" goes back to the defaults this visit opened with.
    val openedDefaults: ViewSettings = editor.viewDefaults

    fun apply(editor: Editor, new: ViewOverrides) {
        editor.updateViewOverrides(new)
        if (editor.viewSettings != editor.viewDefaults) showDefaultRow = true
    }
}

@Composable
private fun ViewPage(editor: Editor, s: ViewState, onBack: () -> Unit, onFilters: () -> Unit) {
    val palette = LocalPalette.current
    val vs = editor.viewSettings
    fun set(f: (ViewOverrides) -> ViewOverrides) = s.apply(editor, f(editor.viewOverrides))

    PanelHeader(stringResource(R.string.title_view), onBack, onReset = { s.apply(editor, ViewOverrides()) })
    PanelCaption(stringResource(R.string.caption_viewing_mode))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        for (m in ViewingMode.entries) {
            ModeCard(m, stringResource(modeLabel(m)), vs.mode == m, Modifier.weight(1f)) { set { it.copy(mode = m) } }
        }
    }
    Spacer(Modifier.height(Space.s16))
    PanelCard(padding = PaddingValues(vertical = Space.s2)) {
        PanelSwitch(stringResource(R.string.caption_vertical_scrolling), vs.verticalScroll) { on -> set { it.copy(verticalScroll = on) } }
        CardDivider()
        PanelSwitch(stringResource(R.string.caption_free_movement), vs.freeMovement) { on -> set { it.copy(freeMovement = on) } }
        CardDivider()
        PanelSwitch(stringResource(R.string.caption_scrollbar), vs.scrollbar) { on -> set { it.copy(scrollbar = on) } }
        CardDivider()
        // Autoscroll lives outside the View settings, so it never stirs the "Default for all notes" row.
        PanelSwitch(stringResource(R.string.caption_autoscroll), editor.autoScrollOn, enabled = vs.verticalScroll) { editor.setAutoScroll(it) }
        if (editor.autoScrollOn) {
            Column(Modifier.padding(start = Space.s12, end = Space.s12, bottom = Space.s8)) {
                val speed = editor.autoScrollSpeed
                PanelSlider(
                    stringResource(R.string.caption_autoscroll_speed),
                    stringResource(R.string.speed_mm_s, tenths(speed)),
                    speed.toFloat(),
                    Preferences.AUTOSCROLL_MIN.toFloat()..Preferences.AUTOSCROLL_MAX.toFloat(),
                ) { editor.pickAutoScrollSpeed(it.roundToInt()) }
            }
        }
    }
    Spacer(Modifier.height(Space.s16))
    PanelCaption(stringResource(R.string.rotate))
    PanelSegmented(ViewSettings.ROTATIONS.map { "$it°" }, ViewSettings.ROTATIONS.indexOf(vs.rotation).coerceAtLeast(0), { i ->
        set { it.copy(rotation = ViewSettings.ROTATIONS[i]) }
    })
    Spacer(Modifier.height(Space.s16))
    PanelCard(padding = PaddingValues(0.dp)) {
        NavRow(stringResource(R.string.caption_pdf_filters), filtersSummary(vs), onClick = onFilters) {
            Icon(XnotesIcons.contrast, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
        }
    }
    if (s.showDefaultRow && editor.viewOverrides != ViewOverrides()) {
        Spacer(Modifier.height(Space.s6))
        PanelCheck(stringResource(R.string.default_for_all_notes), vs == editor.viewDefaults) { on ->
            editor.updateViewDefaults(if (on) vs else s.openedDefaults.takeIf { it != vs } ?: editor.factoryViewDefaults)
        }
    }
}

@Composable
private fun filtersSummary(vs: ViewSettings): String {
    val parts = buildList {
        if (vs.contrast != 100) add(stringResource(R.string.filter_contrast) + " ${vs.contrast}%")
        if (vs.invert != 0) add(stringResource(R.string.filter_invert) + " ${vs.invert}%")
        if (vs.brightness != 100) add(stringResource(R.string.filter_brightness) + " ${vs.brightness}%")
        if (vs.sepia != 0) add(stringResource(R.string.filter_sepia) + " ${vs.sepia}%")
        if (vs.multiply != PdfColorFilter.MULTIPLY_OFF) add(stringResource(R.string.filter_multiply))
        if (vs.screen != PdfColorFilter.SCREEN_OFF) add(stringResource(R.string.filter_screen))
    }
    return if (parts.isEmpty()) stringResource(R.string.off) else parts.joinToString(" · ")
}

/** A viewing mode drawn as its pages, filled while chosen. */
@Composable
private fun ModeCard(mode: ViewingMode, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val fill = if (selected) palette.selectionForeground.toComposeColor() else panelColors().raised
    val line = (if (selected) palette.selectionForeground else palette.textDim).toComposeColor()
    Column(
        modifier
            .height(92.dp)
            .clip(shape)
            .background(if (selected) palette.selectionBackground.toComposeColor() else panelColors().card)
            .border(1.5.dp, if (selected) palette.accent.toComposeColor() else Color.Transparent, shape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(56.dp, 36.dp)) {
            val u = size.width / 56f
            val r = CornerRadius(2 * u)
            fun page(x: Float, filled: Boolean) {
                if (filled) drawRoundRect(fill, Offset(x * u, 2 * u), Size(18 * u, 32 * u), r)
                drawRoundRect(
                    line,
                    Offset(x * u, 2 * u),
                    Size(18 * u, 32 * u),
                    r,
                    style = Stroke(1.4f * u, pathEffect = if (filled) null else PathEffect.dashPathEffect(floatArrayOf(2.5f * u, 2.5f * u))),
                )
            }
            when (mode) {
                ViewingMode.SINGLE -> page(19f, true)
                ViewingMode.DOUBLE -> { page(9f, true); page(29f, true) }
                ViewingMode.COVER -> { page(9f, false); page(29f, true) }
            }
        }
        Spacer(Modifier.height(Space.s8))
        Text(
            label,
            color = (if (selected) palette.selectionForeground else palette.text).toComposeColor(),
            fontSize = TextSize.body,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
private fun FiltersPage(editor: Editor, s: ViewState, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val vs = editor.viewSettings
    fun set(f: (ViewOverrides) -> ViewOverrides) = s.apply(editor, f(editor.viewOverrides))

    PanelHeader(stringResource(R.string.caption_pdf_filters), onBack)
    // The gap between sliders is twice the one under a label, so each reads with its own.
    PanelCard(padding = PaddingValues(start = Space.s12, top = Space.s16, end = Space.s12, bottom = Space.s12)) {
        HeldSlider(stringResource(R.string.filter_contrast), vs.contrast, 200) { v -> set { it.copy(contrast = v) } }
        Spacer(Modifier.height(Space.s16))
        HeldSlider(stringResource(R.string.filter_invert), vs.invert, 100) { v -> set { it.copy(invert = v) } }
        Spacer(Modifier.height(Space.s16))
        HeldSlider(stringResource(R.string.filter_brightness), vs.brightness, 200) { v -> set { it.copy(brightness = v) } }
        Spacer(Modifier.height(Space.s16))
        HeldSlider(stringResource(R.string.filter_sepia), vs.sepia, 200) { v -> set { it.copy(sepia = v) } }
    }
    Spacer(Modifier.height(Space.s12))
    PanelCard(padding = PaddingValues(vertical = Space.s2)) {
        BlendRow(stringResource(R.string.filter_multiply), vs.multiply, PdfColorFilter.MULTIPLY_OFF, MULTIPLY_START) { c -> set { it.copy(multiply = c) } }
        CardDivider()
        BlendRow(stringResource(R.string.filter_screen), vs.screen, PdfColorFilter.SCREEN_OFF, SCREEN_START) { c -> set { it.copy(screen = c) } }
        CardDivider()
        PanelSwitch(stringResource(R.string.caption_keep_images), vs.keepImages) { on -> set { it.copy(keepImages = on) } }
    }
    Spacer(Modifier.height(Space.s12))
    Text(stringResource(R.string.filters_hint), color = palette.textDim.toComposeColor(), fontSize = TextSize.label, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = Space.s4))
}

/** A filter's percentage slider. It applies on release, since every change re-renders the PDF. */
@Composable
private fun HeldSlider(label: String, value: Int, max: Int, onSet: (Int) -> Unit) {
    var held by remember { mutableStateOf<Int?>(null) }
    val shown = held ?: value
    PanelSlider(label, "$shown%", shown.toFloat(), 0f..max.toFloat(), onChangeFinished = { held?.let(onSet); held = null }) { held = it.roundToInt() }
}

/** What a blend's colour side offers before one is picked: warm paper to multiply, deep blue to screen. */
private val MULTIPLY_START = Rgba(0xF4, 0xE8, 0xCC, 255)
private val SCREEN_START = Rgba(0x1B, 0x2A, 0x41, 255)

/**
 * A blend filter's row. Off writes the blend's identity colour (white for multiply, black for
 * screen), so "no filter" needs no flag of its own.
 */
@Composable
private fun BlendRow(label: String, value: Rgba, off: Rgba, suggested: Rgba, onChange: (Rgba) -> Unit) {
    val palette = LocalPalette.current
    val on = value != off
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = Space.s16, end = Space.s12), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = palette.text.toComposeColor(), fontSize = TextSize.bodyLarge, modifier = Modifier.weight(1f))
        val own = value.takeIf { on }
        ColorOrNone(stringResource(R.string.off), own, suggested, onChange = { onChange(it ?: off) }) { d, p -> PageColorGridPopup(own ?: suggested, d, p) }
    }
}

// Zoom limits

/** Optional min and max zoom. While a limit is on, every zoom path (pinch, buttons, keys, fit) clamps to it. */
@Composable
private fun LimitsPage(editor: Editor, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val base = remember { editor.preferences }
    var minOn by remember { mutableStateOf(base.minZoomEnabled) }
    var minPct by remember { mutableStateOf(base.minZoomPercent) }
    var maxOn by remember { mutableStateOf(base.maxZoomEnabled) }
    var maxPct by remember { mutableStateOf(base.maxZoomPercent) }
    fun emit() = editor.applyPreferences(
        editor.preferences.copy(minZoomEnabled = minOn, minZoomPercent = minPct, maxZoomEnabled = maxOn, maxZoomPercent = maxPct),
    )

    PanelHeader(stringResource(R.string.title_zoom_limits), onBack)
    PanelCard(padding = PaddingValues(vertical = Space.s2)) {
        LimitRow(stringResource(R.string.caption_min_zoom), minOn, minPct, onToggle = {
            minOn = it
            if (minOn && maxOn && minPct > maxPct) minPct = maxPct
            emit()
        }) {
            minPct = it.coerceIn(Preferences.ZOOM_LIMIT_MIN_PCT, Preferences.ZOOM_LIMIT_MAX_PCT)
                .coerceAtMost(if (maxOn) maxPct else Preferences.ZOOM_LIMIT_MAX_PCT)
            emit()
        }
        CardDivider()
        LimitRow(stringResource(R.string.caption_max_zoom), maxOn, maxPct, onToggle = {
            maxOn = it
            if (maxOn && minOn && maxPct < minPct) maxPct = minPct
            emit()
        }) {
            maxPct = it.coerceIn(Preferences.ZOOM_LIMIT_MIN_PCT, Preferences.ZOOM_LIMIT_MAX_PCT)
                .coerceAtLeast(if (minOn) minPct else Preferences.ZOOM_LIMIT_MIN_PCT)
            emit()
        }
    }
    Spacer(Modifier.height(Space.s12))
    Text(stringResource(R.string.zoom_limits_hint), color = palette.textDim.toComposeColor(), fontSize = TextSize.label, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = Space.s4))
}

/** One limit: its name, a stepper by tens (greyed while off) and its switch. */
@Composable
private fun LimitRow(label: String, enabled: Boolean, value: Int, onToggle: (Boolean) -> Unit, onValue: (Int) -> Unit) {
    val palette = LocalPalette.current
    val color = (if (enabled) palette.text else palette.textDim).toComposeColor()
    val tint = (if (enabled) palette.text else palette.disabled).toComposeColor()
    val shape = MaterialTheme.shapes.small
    Row(Modifier.fillMaxWidth().height(60.dp).padding(start = Space.s16, end = Space.s12), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = color, fontSize = TextSize.bodyLarge, modifier = Modifier.weight(1f))
        Row(
            Modifier.height(36.dp).clip(shape).background(palette.bg.toComposeColor()).border(1.dp, palette.border.toComposeColor(), shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(36.dp).fillMaxHeight().clickable(enabled = enabled, role = Role.Button) { onValue(value - 10) }, contentAlignment = Alignment.Center) {
                Icon(XnotesIcons.minus, null, tint = tint, modifier = Modifier.size(16.dp))
            }
            Text("$value%", color = color, fontSize = TextSize.bodyLarge, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(60.dp))
            Box(Modifier.width(36.dp).fillMaxHeight().clickable(enabled = enabled, role = Role.Button) { onValue(value + 10) }, contentAlignment = Alignment.Center) {
                Icon(XnotesIcons.plus, null, tint = tint, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.width(Space.s12))
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}
