package com.xnotes.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.Rgba
import com.xnotes.settings.ExplorerLayout
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.ToolbarItem
import com.xnotes.core.tools.ToolbarLayout
import com.xnotes.core.util.NameTemplate
import com.xnotes.settings.Preferences
import com.xnotes.settings.MaterialStyle
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.ToolbarPosition
import com.xnotes.settings.ToolbarSize
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.nested
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/** One-tap filename templates offered beside the free-text field. */
private val NAME_TEMPLATE_PRESETS = listOf(
    NameTemplate.DEFAULT,
    "note_YYYY-MM-DD",
    "note_YYYY-MM-DD_HH-mm",
)
private val penButtonOptions = listOf("eraser" to R.string.tool_eraser, "pan" to R.string.tool_pan, "select" to R.string.tool_select, "none" to R.string.none)
private val tapGestureOptions = listOf(
    "none" to R.string.none,
    "undo" to R.string.undo,
    "redo" to R.string.redo,
    "toggle_pan" to R.string.toggle_pan,
    "toggle_eraser" to R.string.toggle_eraser,
    "toggle_lasso" to R.string.toggle_lasso,
    "toggle_previous" to R.string.toggle_previous,
    "hide_tabs" to R.string.hide_tabs,
    "debug" to R.string.show_debug_menu,
)

/** The categories down the Preferences list, in its order. */
internal enum class PrefCategory(@StringRes val title: Int, @StringRes val subtitle: Int) {
    APPEARANCE(R.string.prefcat_appearance, R.string.prefcat_appearance_sub),
    TOOLBAR(R.string.prefcat_toolbar, R.string.prefcat_toolbar_sub),
    PEN(R.string.prefcat_pen, R.string.prefcat_pen_sub),
    TOUCH(R.string.prefcat_touch, R.string.prefcat_touch_sub),
    NOTES(R.string.prefcat_notes, R.string.prefcat_notes_sub),
    NEW_NOTES(R.string.prefcat_new_notes, R.string.prefcat_new_notes_sub),
    TEXT(R.string.prefcat_text, R.string.prefcat_text_sub),
    HOME(R.string.prefcat_home, R.string.prefcat_home_sub),
    DEVICE(R.string.prefcat_device, R.string.prefcat_device_sub),
}

internal val PrefCategory.icon: ImageVector
    get() = when (this) {
        PrefCategory.APPEARANCE -> XnotesIcons.theme
        PrefCategory.TOOLBAR -> XnotesIcons.toolbarPrefs
        PrefCategory.PEN -> XnotesIcons.stylus
        PrefCategory.TOUCH -> XnotesIcons.touch
        PrefCategory.NOTES -> XnotesIcons.bookOpen
        PrefCategory.NEW_NOTES -> XnotesIcons.filePlus
        PrefCategory.TEXT -> XnotesIcons.textCode
        PrefCategory.HOME -> XnotesIcons.folder
        PrefCategory.DEVICE -> XnotesIcons.tablet
    }

/** A page a category's row opens, one level under the category's own. */
internal enum class PrefSub { NOTE_TOOLBAR, CANVAS_TOOLBAR, COLOUR_NAMES }

/** The preferences being edited, and how a page reaches the editor and the rest of the pane. */
@Stable
internal class PrefsState(
    val editor: Editor,
    val onImportCodeTheme: () -> Unit,
    val onImportFont: () -> Unit,
    val onBackup: (export: Boolean) -> Unit,
    val open: (PrefCategory, PrefSub?) -> Unit,
) {
    var prefs by mutableStateOf(editor.preferences)

    /** Apply [p] live, the open note refreshed with it. */
    fun update(p: Preferences) {
        prefs = p
        editor.applyPreferences(p)
    }

    /** Apply [p] where only the chrome and Home read it, leaving the open note alone. */
    fun updateHome(p: Preferences) {
        prefs = p
        editor.applyHomePreferences(p)
    }

    /** Apply [p] both ways, for a reset that spans the two. */
    fun updateAll(p: Preferences) {
        update(p)
        editor.applyHomePreferences(p)
    }
}

/** Two panes side by side from this width; below it the list and a page take turns. */
private val TWO_PANES = 720.dp

/** How wide a page's cards grow, so a row never stretches across a wide screen. */
private val PAGE_MAX = 680.dp

/**
 * Preferences: the categories, with search over them, beside the chosen category's page. Narrow
 * (the tray's sheet, a phone) shows the list first, and a category's page slides in over it.
 * Edits apply live, each pushed straight to the [Editor] and saved.
 */
@Composable
fun PreferencesPane(
    editor: Editor,
    compact: Boolean,
    sidebarOpen: Boolean,
    onShowSidebar: () -> Unit,
    onBackToHome: () -> Unit,
    onImportCodeTheme: () -> Unit = {},
    onImportFont: () -> Unit = {},
    onBackup: (export: Boolean) -> Unit = {},
    onClose: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    var category by rememberSaveable { mutableStateOf<PrefCategory?>(null) }
    var sub by rememberSaveable { mutableStateOf<PrefSub?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val s = remember(editor) {
        PrefsState(editor, onImportCodeTheme, onImportFont, onBackup) { c, p ->
            category = c
            sub = p
            query = ""
            focusManager.clearFocus()
        }
    }
    // Follow changes made outside the pane too, such as the code theme a picker brings back.
    LaunchedEffect(editor.prefsVersion) { s.prefs = editor.preferences }

    // The leading button of the list's title: close the sheet, back to Home, or bring the sidebar back.
    val leading: (@Composable () -> Unit)? = when {
        onClose != null -> { { LeadingButton(XnotesIcons.close, stringResource(R.string.tray_close_preferences), onClose) } }
        compact -> { { LeadingButton(XnotesIcons.prev, stringResource(R.string.back_to_home), onBackToHome) } }
        !sidebarOpen -> { { LeadingButton(XnotesIcons.menu, stringResource(R.string.show_sidebar), onShowSidebar) } }
        else -> null
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } },
    ) {
        val wide = maxWidth >= TWO_PANES
        BackHandler(enabled = query.isNotEmpty()) { query = "" }
        BackHandler(enabled = query.isEmpty() && (sub != null || (!wide && category != null))) {
            if (sub != null) sub = null else category = null
        }
        if (wide) {
            val shown = category ?: PrefCategory.APPEARANCE
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(312.dp).fillMaxHeight()) {
                    ListTitle(leading)
                    SearchField(query) { query = it }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PrefCategory.entries.forEach { c ->
                            CategoryRow(c, selected = query.isEmpty() && c == shown, chevron = false) { s.open(c, null) }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                Spacer(Modifier.width(32.dp))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (query.isNotBlank()) {
                        PrefScroll("search") { SearchResults(s, query.trim()) }
                    } else {
                        PageContent(s, shown, sub, onBack = { sub = null }.takeIf { sub != null })
                    }
                }
            }
        } else {
            // Each screen keeps the page it shows while it slides away, so the list never flashes into a leaving page.
            val screen = if (query.isNotBlank() || category == null) null to null else category to sub
            fun depth(at: Pair<PrefCategory?, PrefSub?>) = when { at.first == null -> 0; at.second == null -> 1; else -> 2 }
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val dir = if (depth(targetState) >= depth(initialState)) 1 else -1
                    (slideInHorizontally(tween(220)) { w -> dir * w / 6 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(220)) { w -> -dir * w / 6 } + fadeOut(tween(110)))
                },
                label = "prefsPage",
            ) { (c, p) ->
                if (c == null) {
                    Column(Modifier.fillMaxSize()) {
                        ListTitle(leading)
                        SearchField(query) { query = it }
                        if (query.isNotBlank()) {
                            PrefScroll("search") { SearchResults(s, query.trim()) }
                        } else {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                PrefCategory.entries.forEach { cat -> CategoryRow(cat, selected = false, chevron = true) { s.open(cat, null) } }
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                } else {
                    PageContent(s, c, p, onBack = { if (sub != null) sub = null else category = null })
                }
            }
        }
    }
}

/** The list's title row, at a constant height so the leading button coming and going never shifts it. */
@Composable
private fun ListTitle(leading: (@Composable () -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(76.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(4.dp))
        }
        Text(stringResource(R.string.preferences), color = LocalPalette.current.text.toComposeColor(), fontSize = 24.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LeadingButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Tooltip(label) {
        IconButton(onClick = onClick, modifier = Modifier.offset(x = (-6).dp)) {
            Icon(icon, label, tint = LocalPalette.current.text.toComposeColor(), modifier = Modifier.size(24.dp))
        }
    }
}

/** Search over every setting; ringed in the accent while it holds a search. */
@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    Row(
        Modifier
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(panelColors().card)
            .border(1.5.dp, if (query.isNotEmpty()) palette.accent.toComposeColor() else Color.Transparent, shape)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(XnotesIcons.search, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(stringResource(R.string.pref_search), color = palette.textDim.toComposeColor(), fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.text.toComposeColor(), fontSize = 15.sp),
                cursorBrush = SolidColor(palette.accent.toComposeColor()),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            val clear = stringResource(R.string.pref_clear_search)
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(40.dp)) {
                Icon(XnotesIcons.close, clear, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
            }
        } else {
            Spacer(Modifier.width(10.dp))
        }
    }
}

/** A category in the list: its icon, name and what it holds; a chevron when it opens over the list. */
@Composable
private fun CategoryRow(c: PrefCategory, selected: Boolean, chevron: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (chevron) 60.dp else 58.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) panelColors().raised else Color.Transparent)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(start = 14.dp, end = if (chevron) 18.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(c.icon, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(c.title), color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(stringResource(c.subtitle), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Icon(XnotesIcons.next, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
    }
}

/** A page's scrolling column, its cards held to [PAGE_MAX]; [id] gives each page its own scroll. */
@Composable
private fun PrefScroll(id: Any, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 520.dp
        val scroll = key(id) { rememberScrollState() }
        CompositionLocalProvider(LocalPrefNarrow provides narrow) {
            Column(
                // Ending at the keyboard's edge scrolls a focused field up out from under it.
                Modifier.fillMaxSize().imePadding().verticalScroll(scroll),
            ) {
                Column(Modifier.widthIn(max = PAGE_MAX).fillMaxWidth().padding(bottom = 48.dp), content = content)
            }
        }
    }
}

/** The page of [c], or of the [sub] page its row opened. */
@Composable
private fun PageContent(s: PrefsState, c: PrefCategory, sub: PrefSub?, onBack: (() -> Unit)?) {
    if (sub != null) {
        SubPage(s, sub, onBack ?: {})
        return
    }
    val groups = prefGroups(s, c)
    if (groups == null) {
        Column(Modifier.fillMaxSize()) {
            PrefPageTitle(stringResource(c.title), onBack)
            Box(Modifier.weight(1f)) { LegacyPreferences(s) }
        }
        return
    }
    PrefScroll(c) {
        PrefPageTitle(stringResource(c.title), onBack, pageInfo(c))
        PrefGroups(groups)
        PageEnd(s, c)
    }
}

/** Every setting whose name or line matches [query], under the category it lives in. */
@Composable
private fun SearchResults(s: PrefsState, query: String) {
    val palette = LocalPalette.current
    val hits = PrefCategory.entries.mapNotNull { c ->
        val groups = prefGroups(s, c)?.mapNotNull { g ->
            val items = g.items.filter { it.matches(query) }
            if (items.isEmpty()) null else PrefGroup(items, head = g.head)
        }
        if (groups.isNullOrEmpty()) null else c to groups
    }
    val count = hits.sumOf { (_, groups) -> groups.sumOf { it.items.size } }
    PrefPageTitle(if (count == 0) stringResource(R.string.pref_no_matches) else pluralStringResource(R.plurals.pref_matches, count, count))
    CompositionLocalProvider(LocalPrefQuery provides query) {
        for ((c, groups) in hits) {
            PrefCaption(stringResource(c.title), onClick = { s.open(c, null) })
            groups.forEachIndexed { i, g ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                PrefCard(g.items, g.head)
            }
        }
    }
    if (count > 0) {
        Text(
            stringResource(R.string.pref_search_hint),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.5.sp,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp),
        )
    }
}

/** The settings not yet moved onto a category's page, as the one long column they used to be. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LegacyPreferences(s: PrefsState) {
    val editor = s.editor
    val palette = LocalPalette.current
    val focusManager = LocalFocusManager.current
    val prefs = s.prefs
    fun update(p: Preferences) = s.update(p)
    fun updateHome(p: Preferences) = s.updateHome(p)
    val onImportCodeTheme = s.onImportCodeTheme
    val onImportFont = s.onImportFont
    val onBackup = s.onBackup
    var namingColor by remember { mutableStateOf<Rgba?>(null) }
    namingColor?.let { c -> ColorNameDialog(editor, c) { namingColor = null } }


    val scrollState = rememberScrollState()
    // Which bar the toolbar section is arranging. The two are separate layouts, so the drag state
    // below always belongs to whichever is on screen.
    var canvasTab by remember { mutableStateOf(false) }
    val layout = if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout
    // Toolbar drag state, hoisted here so the floating "ghost" chip can be drawn at the pane
    // root (above and outside the scroll, so it is never clipped). Bounds are plain maps read
    // only at drag time; observable state is just the dragged item, finger, and drop slot.
    var dragItem by remember { mutableStateOf<ToolbarItem?>(null) }
    var dragFinger by remember { mutableStateOf(Offset.Zero) }
    var dragGrab by remember { mutableStateOf(Offset.Zero) }
    var dropTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val chipBounds = remember { mutableMapOf<ToolbarItem, Rect>() }
    val sectionBounds = remember { mutableMapOf<Int, Rect>() }
    val sectionGrabBounds = remember { mutableMapOf<Int, Rect>() }
    // Section-drag state (the whole card, by its grip handle); shares the finger/grab with the
    // chip drag since only one gesture runs at a time. The drop slot is an insertion index.
    var dragSection by remember { mutableStateOf<Int?>(null) }
    var sectionDropTarget by remember { mutableStateOf<Int?>(null) }
    var paneTopLeft by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    fun editedLayout(): ToolbarLayout = if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout
    fun applyEdited(next: ToolbarLayout) {
        if (canvasTab) editor.applyCanvasToolbarLayout(next) else editor.applyToolbarLayout(next)
    }
    fun retarget() {
        dropTarget = toolbarDropTarget(editedLayout(), dragFinger, chipBounds, sectionBounds)
    }
    fun retargetSection() {
        sectionDropTarget = toolbarSectionDropTarget(editedLayout(), dragFinger, sectionBounds)
    }
    fun showTab(canvas: Boolean) {
        if (canvasTab == canvas) return
        canvasTab = canvas
        // The bounds maps are keyed by item and the two bars share most items, so stale entries
        // from the other tab would aim a drop at a chip that is no longer there.
        chipBounds.clear()
        sectionBounds.clear()
        sectionGrabBounds.clear()
        dragItem = null
        dragSection = null
        dropTarget = null
        sectionDropTarget = null
    }

    // A tap on empty space dismisses the template field's focus; children consume their own taps.
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
            .onGloballyPositioned { paneTopLeft = it.boundsInRoot().topLeft },
    ) {
    Column(Modifier.fillMaxSize()) {
        Column(
            // Ending at the keyboard's edge scrolls a focused field up out from under it.
            Modifier.fillMaxSize().imePadding().verticalScroll(scrollState)
                .onGloballyPositioned { viewport = it.boundsInRoot() },
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionTitle(stringResource(R.string.pref_general))
            CheckRow(stringResource(R.string.pref_start_fullscreen), editor.fullscreen) { editor.setFullscreenPref(it) }
            CheckRow(stringResource(R.string.pref_open_in_tabs), prefs.openInTabs) { update(prefs.copy(openInTabs = it)) }
            CheckRow(stringResource(R.string.pref_keep_screen_on), prefs.keepScreenOn) { update(prefs.copy(keepScreenOn = it)) }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_input))
            CheckRow(stringResource(R.string.pref_finger_draws), prefs.fingerDraws) { update(prefs.copy(fingerDraws = it)) }
            CheckRow(stringResource(R.string.pref_scroll_momentum), prefs.scrollMomentum) { update(prefs.copy(scrollMomentum = it)) }
            FieldLabel(stringResource(R.string.pref_zoom_lock_pan))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(stringResource(R.string.pan_single), prefs.zoomLockPan == "single") { update(prefs.copy(zoomLockPan = "single")) }
                Chip(stringResource(R.string.pan_two), prefs.zoomLockPan == "double") { update(prefs.copy(zoomLockPan = "double")) }
                Chip(stringResource(R.string.pan_none), prefs.zoomLockPan == "none") { update(prefs.copy(zoomLockPan = "none")) }
            }
            CheckRow(stringResource(R.string.pref_detect_shapes), prefs.detectShapes) { update(prefs.copy(detectShapes = it)) }
            val tapOptions = tapGestureOptions.map { (id, res) -> id to stringResource(res) }
            PenButtonRows(
                stringResource(R.string.pref_pen_button_1),
                prefs.penButtonTool, { update(prefs.copy(penButtonTool = it)) },
                tapOptions, prefs.stylusButtonTap, { update(prefs.copy(stylusButtonTap = it)) },
            )
            PenButtonRows(
                stringResource(R.string.pref_pen_button_2),
                prefs.penButton2Tool, { update(prefs.copy(penButton2Tool = it)) },
                tapOptions, prefs.stylusButton2Tap, { update(prefs.copy(stylusButton2Tap = it)) },
            )
            if (listOf(prefs.penButtonTool, prefs.penButton2Tool).any { it == "eraser" || it == "pan" }) {
                CheckRow(stringResource(R.string.pref_pen_button_hover), prefs.penButtonHover) {
                    update(prefs.copy(penButtonHover = it))
                }
            }
            FieldLabel(stringResource(R.string.pref_stylus_double_tap))
            OptionDropdown(tapOptions, prefs.stylusDoubleTap) { update(prefs.copy(stylusDoubleTap = it)) }
            FieldLabel(stringResource(R.string.pref_two_finger_tap))
            OptionDropdown(tapOptions, prefs.twoFingerTap) { update(prefs.copy(twoFingerTap = it)) }
            FieldLabel(stringResource(R.string.pref_three_finger_tap))
            OptionDropdown(tapOptions, prefs.threeFingerTap) { update(prefs.copy(threeFingerTap = it)) }
            FieldLabel(stringResource(R.string.pref_four_finger_tap))
            OptionDropdown(tapOptions, prefs.fourFingerTap) { update(prefs.copy(fourFingerTap = it)) }
            CheckRow(stringResource(R.string.pref_volume_keys_turn_pages), prefs.volumeKeysTurnPages) { update(prefs.copy(volumeKeysTurnPages = it)) }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_new_notes))
            FieldLabel(stringResource(R.string.pref_filename_template))
            Text(
                stringResource(R.string.pref_filename_template_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            OutlinedTextField(
                value = prefs.newNoteNameTemplate,
                onValueChange = { update(prefs.copy(newNoteNameTemplate = it)) },
                singleLine = true,
                placeholder = { Text(NameTemplate.DEFAULT) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.width(280.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NAME_TEMPLATE_PRESETS.forEach { t ->
                    Chip(t, prefs.newNoteNameTemplate == t) { update(prefs.copy(newNoteNameTemplate = t)) }
                }
            }
            Text(
                stringResource(R.string.pref_next_note_named, "${editor.newNoteStem(emptySet())}.xnote"),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_page))
            FieldLabel(stringResource(R.string.pref_default_page_size))
            SizeDropdown(prefs.defaultPageSize) { it?.let { size -> update(prefs.copy(defaultPageSize = size)) } }
            if (prefs.defaultPageSize == PageSize.CUSTOM) {
                // A custom page is taken as typed, so the orientation chips have nothing to say
                // about it and are left out rather than shown doing nothing.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MillimetreField(stringResource(R.string.width_mm), prefs.customPageWidthMm) {
                        update(prefs.copy(customPageWidthMm = it))
                    }
                    MillimetreField(stringResource(R.string.height_mm), prefs.customPageHeightMm) {
                        update(prefs.copy(customPageHeightMm = it))
                    }
                }
            } else {
                FieldLabel(stringResource(R.string.pref_orientation))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.orientation_portrait), prefs.defaultPageOrientation == Orientation.PORTRAIT) {
                        update(prefs.copy(defaultPageOrientation = Orientation.PORTRAIT))
                    }
                    Chip(stringResource(R.string.orientation_landscape), prefs.defaultPageOrientation == Orientation.LANDSCAPE) {
                        update(prefs.copy(defaultPageOrientation = Orientation.LANDSCAPE))
                    }
                }
            }
            CheckRow(stringResource(R.string.pref_hide_page_borders), prefs.hidePageBorders) {
                update(prefs.copy(hidePageBorders = it))
            }
            FieldLabel(stringResource(R.string.pref_side_margin_px, prefs.sideMargin.toInt()))
            Slider(
                value = prefs.sideMargin.toFloat(),
                onValueChange = { update(prefs.copy(sideMargin = it.toDouble())) },
                valueRange = 0f..64f,
                modifier = Modifier.width(280.dp),
            )
            FieldLabel(stringResource(R.string.pref_page_colour))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SwatchCircles(editor, SwatchRole.PAPER, prefs.pageColor) { update(prefs.copy(pageColor = it)) }
            }
            CheckRow(stringResource(R.string.pref_page_colour_follows_theme), prefs.pageColor == null) {
                update(prefs.copy(pageColor = if (it) null else editor.swatches(SwatchRole.PAPER).first()))
            }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_home_explorer))
            Text(
                stringResource(R.string.pref_home_explorer_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            FieldLabel(stringResource(R.string.pref_default_layout))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExplorerLayout.entries.forEach { l -> Chip(stringResource(l.labelRes), editor.explorerView.layout == l) { editor.setDefaultLayout(l) } }
            }
            FieldLabel(stringResource(R.string.pref_switcher_layouts))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExplorerLayout.entries.forEach { l ->
                    val on = l in prefs.switcherLayouts
                    ExplorerChip(stringResource(l.labelRes), on, icon = if (on) XnotesIcons.check else XnotesIcons.plus) {
                        val next = if (on) prefs.switcherLayouts - l else prefs.switcherLayouts + l
                        if (next.isNotEmpty()) updateHome(prefs.copy(switcherLayouts = ExplorerLayout.entries.filter { it in next }))
                    }
                }
            }
            FieldLabel(stringResource(R.string.pref_sidebar_sections))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun section(label: String, on: Boolean, flip: () -> Preferences) =
                    ExplorerChip(label, on, icon = if (on) XnotesIcons.check else XnotesIcons.plus) { updateHome(flip()) }
                section(stringResource(R.string.recent), prefs.sidebarRecent) { prefs.copy(sidebarRecent = !prefs.sidebarRecent) }
                section(stringResource(R.string.pinned), prefs.sidebarPinned) { prefs.copy(sidebarPinned = !prefs.sidebarPinned) }
                section(stringResource(R.string.toolbar_colours), prefs.sidebarColours) { prefs.copy(sidebarColours = !prefs.sidebarColours) }
                section(stringResource(R.string.sync), prefs.sidebarSync) { prefs.copy(sidebarSync = !prefs.sidebarSync) }
                if (prefs.trashDays != 0) section(stringResource(R.string.trash), prefs.sidebarTrash) { prefs.copy(sidebarTrash = !prefs.sidebarTrash) }
            }
            FieldLabel(stringResource(R.string.pref_home_opens_to))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.top_folder), prefs.homeOpensTo == "top") { updateHome(prefs.copy(homeOpensTo = "top")) }
                Chip(stringResource(R.string.last_folder), prefs.homeOpensTo == "last") { updateHome(prefs.copy(homeOpensTo = "last")) }
                Chip(stringResource(R.string.recent_and_pinned), prefs.homeOpensTo == "shelves") { updateHome(prefs.copy(homeOpensTo = "shelves")) }
            }
            val words = rememberExplorerWords()
            FieldLabel(stringResource(R.string.pref_dates))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(words.daysAgo(2), prefs.dateStyle == "relative") { updateHome(prefs.copy(dateStyle = "relative")) }
                Chip("${words.shortWeekday(java.time.DayOfWeek.WEDNESDAY)} ${clockText(words, java.time.LocalTime.of(17, 30), true)}", prefs.dateStyle == "day") { updateHome(prefs.copy(dateStyle = "day")) }
                Chip(words.dayMonthYear(16, java.time.Month.SEPTEMBER, 2026), prefs.dateStyle == "date") { updateHome(prefs.copy(dateStyle = "date")) }
            }
            FieldLabel(stringResource(R.string.pref_tapping_file))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.tap_opens), !prefs.tapPreviews) { updateHome(prefs.copy(tapPreviews = false)) }
                Chip(stringResource(R.string.tap_previews), prefs.tapPreviews) { updateHome(prefs.copy(tapPreviews = true)) }
            }
            FieldLabel(stringResource(R.string.pref_import_pdfs))
            OptionDropdown(
                listOf(
                    "ask" to stringResource(R.string.import_as_ask),
                    "pdf" to stringResource(R.string.import_as_pdf),
                    "note" to stringResource(R.string.import_as_note),
                ),
                prefs.importPdfAs,
            ) { updateHome(prefs.copy(importPdfAs = it)) }
            FieldLabel(stringResource(R.string.pref_keep_deleted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.off), prefs.trashDays == 0) { updateHome(prefs.copy(trashDays = 0)) }
                Chip(pluralStringResource(R.plurals.days_count, 7, 7), prefs.trashDays == 7) { updateHome(prefs.copy(trashDays = 7)) }
                Chip(pluralStringResource(R.plurals.days_count, 30, 30), prefs.trashDays == 30) { updateHome(prefs.copy(trashDays = 30)) }
                Chip(stringResource(R.string.until_emptied), prefs.trashDays == Preferences.TRASH_FOREVER) { updateHome(prefs.copy(trashDays = Preferences.TRASH_FOREVER)) }
            }
            if (editor.browseRoot != null) {
                FieldLabel(stringResource(R.string.pref_colour_names))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    editor.colorNames.entries.sortedBy { it.value.lowercase() }.forEach { (c, name) ->
                        Row(
                            Modifier.clip(MaterialTheme.shapes.small).background(palette.surface.toComposeColor())
                                .border(1.dp, palette.border.toComposeColor(), MaterialTheme.shapes.small)
                                .clickable { namingColor = c }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(codeTint(c, palette)))
                            Text(name, color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1)
                        }
                    }
                    var picking by remember { mutableStateOf(false) }
                    Box {
                        ExplorerChip(stringResource(R.string.name_a_colour), false, icon = XnotesIcons.plus) { picking = true }
                        DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                            ColorCodeMenuContent { c -> picking = false; if (c != null) namingColor = c }
                        }
                    }
                }
            }
            CheckRow(stringResource(R.string.pref_per_folder_views), prefs.perFolderViews) { updateHome(prefs.copy(perFolderViews = it)) }
            CheckRow(stringResource(R.string.pref_show_folder_counts), prefs.showFolderCounts) { updateHome(prefs.copy(showFolderCounts = it)) }
            CheckRow(stringResource(R.string.pref_show_extensions), prefs.showExtensions) { updateHome(prefs.copy(showExtensions = it)) }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_pdf_export))
            CheckRow(stringResource(R.string.pref_pdf_heading_bookmarks), prefs.pdfHeadingBookmarks) {
                updateHome(prefs.copy(pdfHeadingBookmarks = it))
            }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_performance))
            // The first stop is Automatic; the rest run from the least a user may set to the most this device allows.
            val cacheMin = com.xnotes.canvas.CacheBudget.MIN_MB
            val cacheStep = com.xnotes.canvas.CacheBudget.STEP_MB
            val cacheStops = (editor.maxCacheMemoryMb() - cacheMin) / cacheStep + 1
            val cacheStop = if (prefs.cacheMemoryMb <= 0) 0 else ((prefs.cacheMemoryMb - cacheMin) / cacheStep + 1).coerceIn(1, cacheStops)
            FieldLabel(
                if (cacheStop == 0) stringResource(R.string.pref_cache_memory_auto, (editor.automaticCacheBudget() shr 20).toInt())
                else stringResource(R.string.pref_cache_memory_mb, cacheMin + (cacheStop - 1) * cacheStep),
            )
            Slider(
                value = cacheStop.toFloat(),
                onValueChange = {
                    val stop = Math.round(it)
                    update(prefs.copy(cacheMemoryMb = if (stop == 0) 0 else cacheMin + (stop - 1) * cacheStep))
                },
                valueRange = 0f..cacheStops.toFloat(),
                steps = (cacheStops - 1).coerceAtLeast(0),
                colors = NoTicks,
                modifier = Modifier.width(280.dp),
            )
            Text(
                stringResource(R.string.pref_cache_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            // Tab memory, the same way: Automatic first, then from the least a user may set to half the heap.
            val tabMin = com.xnotes.core.tabs.TabBudget.MIN_MB
            val tabStep = com.xnotes.core.tabs.TabBudget.STEP_MB
            val tabStops = (editor.maxTabMemoryMb() - tabMin) / tabStep + 1
            val tabStop = if (prefs.tabMemoryMb <= 0) 0 else ((prefs.tabMemoryMb - tabMin) / tabStep + 1).coerceIn(1, tabStops)
            FieldLabel(
                if (tabStop == 0) stringResource(R.string.pref_tab_memory_auto, (editor.automaticTabBudget() shr 20).toInt())
                else stringResource(R.string.pref_tab_memory_mb, tabMin + (tabStop - 1) * tabStep),
            )
            Slider(
                value = tabStop.toFloat(),
                onValueChange = {
                    val stop = Math.round(it)
                    update(prefs.copy(tabMemoryMb = if (stop == 0) 0 else tabMin + (stop - 1) * tabStep))
                },
                valueRange = 0f..tabStops.toFloat(),
                steps = (tabStops - 1).coerceAtLeast(0),
                colors = NoTicks,
                modifier = Modifier.width(280.dp),
            )
            Text(
                stringResource(R.string.pref_tab_memory_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            CheckRow(stringResource(R.string.pref_disable_front_buffering), prefs.disableFrontBuffering) {
                update(prefs.copy(disableFrontBuffering = it))
            }
            Text(
                stringResource(R.string.pref_front_buffering_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )

            if (editor.treeSitterAvailable) {
                HorizontalDivider(color = palette.border.toComposeColor())
                SectionTitle(stringResource(R.string.pref_code_highlighting))

                val langOptions = editor.scmLanguages().map { it to it }
                FieldLabel(stringResource(R.string.pref_default_code_language))
                Text(
                    stringResource(R.string.pref_code_language_help),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                )
                OptionDropdown(listOf("plain" to stringResource(R.string.code_plain)) + langOptions, prefs.defaultCodeLanguage) {
                    update(prefs.copy(defaultCodeLanguage = it))
                }

                FieldLabel(stringResource(R.string.pref_code_theme))
                Text(
                    stringResource(R.string.pref_code_theme_help),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                )
                if (editor.hasCustomCodeTheme) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            prefs.codeThemeName ?: stringResource(R.string.custom_theme),
                            color = palette.text.toComposeColor(),
                            fontSize = 13.sp,
                        )
                        TextButton(onClick = { editor.resetCodeTheme() }) { Text(stringResource(R.string.reset), fontSize = 13.sp) }
                    }
                }
                TextButton(onClick = { onImportCodeTheme() }) { Text(stringResource(R.string.import_theme), fontSize = 13.sp) }
            }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_fonts))
            Text(
                stringResource(R.string.pref_fonts_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            TextButton(onClick = { onImportFont() }) { Text(stringResource(R.string.import_font), fontSize = 13.sp) }
            for (font in editor.customFonts) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        font.label,
                        color = palette.text.toComposeColor(),
                        fontSize = 13.sp,
                        style = TextStyle(fontFamily = font.face.toComposeFamily()),
                    )
                    if (font.mono) {
                        Text(stringResource(R.string.mono_suffix), color = palette.accent.toComposeColor(), fontSize = 11.sp)
                    }
                    TextButton(onClick = { editor.removeCustomFont(font.face) }) { Text(stringResource(R.string.remove), fontSize = 12.sp) }
                }
            }

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_toolbar))
            // The look, like the swatch count below, is one setting for both bars.
            val look = prefs.toolbarLook
            FieldLabel(stringResource(R.string.pref_toolbar_style))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.toolbar_docked), !look.floating) { updateHome(prefs.copy(toolbarLook = look.copy(floating = false))) }
                Chip(stringResource(R.string.toolbar_floating), look.floating) { updateHome(prefs.copy(toolbarLook = look.copy(floating = true))) }
            }
            FieldLabel(stringResource(R.string.pref_toolbar_position))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((position, label) in listOf(
                    ToolbarPosition.TOP to R.string.edge_top,
                    ToolbarPosition.BOTTOM to R.string.edge_bottom,
                    ToolbarPosition.LEFT to R.string.edge_left,
                    ToolbarPosition.RIGHT to R.string.edge_right,
                )) {
                    Chip(stringResource(label), look.position == position) { updateHome(prefs.copy(toolbarLook = look.copy(position = position))) }
                }
            }
            FieldLabel(stringResource(R.string.pref_toolbar_size))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((size, label) in listOf(
                    ToolbarSize.COMPACT to R.string.toolbar_size_compact,
                    ToolbarSize.REGULAR to R.string.toolbar_size_regular,
                    ToolbarSize.COMFORTABLE to R.string.toolbar_size_comfortable,
                )) {
                    Chip(stringResource(label), look.size == size) { updateHome(prefs.copy(toolbarLook = look.copy(size = size))) }
                }
            }
            FieldLabel(stringResource(R.string.pref_toolbar_colours_n, editor.toolbarColorCount))
            Slider(
                value = editor.toolbarColorCount.toFloat(),
                onValueChange = { editor.applyToolbarColorCount(Math.round(it)) },
                valueRange = 1f..InkPalette.MAX_SWATCHES.toFloat(),
                steps = InkPalette.MAX_SWATCHES - 2,
                modifier = Modifier.width(280.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Chip("xnote", selected = !canvasTab) { showTab(false) }
                Chip("xcanvas", selected = canvasTab) { showTab(true) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        applyEdited(if (canvasTab) ToolbarLayout.CANVAS_DEFAULT else ToolbarLayout.DEFAULT)
                    },
                ) { Text(stringResource(R.string.reset), fontSize = 13.sp) }
            }
            Text(
                stringResource(R.string.pref_toolbar_help),
                color = palette.textDim.toComposeColor(),
                fontSize = 12.sp,
            )
            ToolbarCustomizerBody(
                layout = layout,
                dragItem = dragItem,
                dropTarget = dropTarget,
                dragSection = dragSection,
                sectionDropTarget = sectionDropTarget,
                chipBounds = chipBounds,
                sectionBounds = sectionBounds,
                sectionGrabBounds = sectionGrabBounds,
                onToggle = { s, i -> applyEdited(editedLayout().toggleVisible(s, i)) },
                onDelete = { s -> applyEdited(editedLayout().removeSection(s)) },
                onAdd = { applyEdited(editedLayout().addSection()) },
                onDragStart = { item, local ->
                    dragItem = item
                    dragGrab = local
                    dragFinger = (chipBounds[item]?.topLeft ?: Offset.Zero) + local
                    retarget()
                },
                onDrag = { delta -> dragFinger += delta; retarget() },
                onDrop = {
                    val target = dropTarget
                    val moving = dragItem
                    if (target != null && moving != null) {
                        val cur = editedLayout()
                        val fSec = cur.sections.indexOfFirst { s -> s.entries.any { it.item == moving } }
                        val fIdx = if (fSec >= 0) cur.sections[fSec].entries.indexOfFirst { it.item == moving } else -1
                        if (fSec >= 0 && fIdx >= 0) {
                            applyEdited(cur.moveItem(fSec, fIdx, target.first, target.second))
                        }
                    }
                    dragItem = null
                    dropTarget = null
                },
                onCancel = {
                    dragItem = null
                    dropTarget = null
                },
                onSectionDragStart = { sec, local ->
                    dragSection = sec
                    val grab = sectionGrabBounds[sec]?.topLeft ?: sectionBounds[sec]?.topLeft ?: Offset.Zero
                    val card = sectionBounds[sec]?.topLeft ?: Offset.Zero
                    dragFinger = grab + local
                    dragGrab = dragFinger - card
                    retargetSection()
                },
                onSectionDrag = { delta -> dragFinger += delta; retargetSection() },
                onSectionDrop = {
                    val from = dragSection
                    val insertAt = sectionDropTarget
                    if (from != null && insertAt != null) {
                        val cur = editedLayout()
                        val to = (if (insertAt > from) insertAt - 1 else insertAt).coerceIn(0, cur.sections.lastIndex)
                        if (to != from) applyEdited(cur.moveSection(from, to))
                    }
                    dragSection = null
                    sectionDropTarget = null
                },
                onSectionCancel = {
                    dragSection = null
                    sectionDropTarget = null
                },
            )

            HorizontalDivider(color = palette.border.toComposeColor())
            SectionTitle(stringResource(R.string.pref_backup))
            Text(stringResource(R.string.pref_backup_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onBackup(true) }) { Text(stringResource(R.string.export_settings), fontSize = 13.sp) }
                TextButton(onClick = { onBackup(false) }) { Text(stringResource(R.string.import_settings), fontSize = 13.sp) }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
        // The dragged chip/section's floating copy: a pane-root sibling so the scroll never clips it.
        val gx = (dragFinger.x - dragGrab.x - paneTopLeft.x).toInt()
        val gy = (dragFinger.y - dragGrab.y - paneTopLeft.y).toInt()
        val ghostChip = dragItem
        val ghostSecIdx = dragSection
        if (ghostChip != null) {
            Box(Modifier.offset { IntOffset(gx, gy) }) { ToolbarDragGhost(ghostChip) }
        } else if (ghostSecIdx != null) {
            val sectionG = (if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout)
                .sections.getOrNull(ghostSecIdx)
            val widthG = sectionBounds[ghostSecIdx]?.width
            if (sectionG != null && widthG != null) {
                Box(Modifier.offset { IntOffset(gx, gy) }) { SectionCardGhost(sectionG, widthG) }
            }
        }
    }

    // While dragging near a vertical edge of the scroll viewport, ease the list along so items
    // off-screen can be reached without lifting the finger.
    LaunchedEffect(dragItem != null || dragSection != null) {
        while (dragItem != null || dragSection != null) {
            val band = 90f
            val y = dragFinger.y
            val delta = when {
                y < viewport.top + band -> -((viewport.top + band - y) / band) * 14f
                y > viewport.bottom - band -> ((y - (viewport.bottom - band)) / band) * 14f
                else -> 0f
            }
            if (delta != 0f) {
                scrollState.scrollBy(delta)
                if (dragItem != null) retarget() else retargetSection()
            }
            delay(16L)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LocalPalette.current.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 15.sp)
}

/** One stylus side button: the tool it arms while held, and the action a click of it runs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PenButtonRows(
    title: String,
    hold: String,
    onHold: (String) -> Unit,
    tapOptions: List<Pair<String, String>>,
    tap: String,
    onTap: (String) -> Unit,
) {
    val dim = LocalPalette.current.textDim.toComposeColor()
    FieldLabel(title)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pen_button_hold), color = dim, fontSize = 12.sp, modifier = Modifier.widthIn(min = 44.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                penButtonOptions.forEach { (id, label) -> Chip(stringResource(label), hold == id) { onHold(id) } }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pen_button_tap), color = dim, fontSize = 12.sp, modifier = Modifier.widthIn(min = 44.dp))
            OptionDropdown(tapOptions, tap, onTap)
        }
    }
}


@Composable
private fun FieldLabel(text: String) {
    Text(text, color = LocalPalette.current.accent.toComposeColor(), fontSize = 13.sp)
}


@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.selectionBackground.toComposeColor() else palette.surface.toComposeColor())
            .border(1.dp, if (selected) palette.accent.toComposeColor() else palette.border.toComposeColor(), MaterialTheme.shapes.small)
            .semantics { this.selected = selected }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor(),
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun ColorDot(color: Color, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val label = Rgba.toHex(Rgba.fromArgb(color.toArgb()))
    Box(
        Modifier
            .size(30.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .then(if (selected) Modifier.border(2.dp, palette.accent.toComposeColor(), CircleShape) else Modifier)
            .padding(4.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, palette.border.toComposeColor(), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    )
}

/** A spectrum wheel signals that this dot opens the full picker. */
private val spectrumBrush = Brush.sweepGradient(
    listOf(
        Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
        Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
    ),
)

/**
 * A spectrum dot that opens [grid], a popup of colour swatches — shared by the accent and
 * page-colour rows. Until a colour outside the row's presets is chosen the dot shows the
 * spectrum wheel; once one is, it fills with that colour and reads as selected.
 */
@Composable
internal fun ColorPickerDot(
    current: Rgba?,
    custom: Boolean,
    onPick: (Rgba) -> Unit,
    dismissOnPick: Boolean = true,
    enabled: Boolean = true,
    grid: @Composable (onDismiss: () -> Unit, onPick: (Rgba) -> Unit) -> Unit,
) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.material_custom_colour)
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(30.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .semantics { contentDescription = label }
                .then(if (custom) Modifier.border(2.dp, palette.accent.toComposeColor(), CircleShape) else Modifier)
                .padding(4.dp)
                .clip(CircleShape)
                .then(if (custom && current != null) Modifier.background(current.toComposeColor()) else Modifier.background(spectrumBrush))
                .border(1.dp, palette.border.toComposeColor(), CircleShape)
                .clickable(enabled = enabled) { open = true },
        )
        // A live picker (e.g. the page/ink popup) edits across several taps, so it stays open until a
        // tap outside; a one-shot grid (the accent swatches) closes the moment a colour is chosen.
        if (open) grid({ open = false }, { onPick(it); if (dismissOnPick) open = false })
    }
}

/**
 * "None, or a colour" as one control: [noneLabel] (Off, Default, Auto) beside the colour, each a
 * tap away. A tap on the colour while it is chosen opens [picker]. While none is chosen the colour
 * side shows the one last used here, else [suggested], and a tap brings that back.
 */
@Composable
internal fun ColorOrNone(
    noneLabel: String,
    value: Rgba?,
    suggested: Rgba,
    onChange: (Rgba?) -> Unit,
    picker: @Composable (onDismiss: () -> Unit, onPick: (Rgba) -> Unit) -> Unit,
) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.material_custom_colour)
    var kept by remember { mutableStateOf<Rgba?>(null) }
    var open by remember { mutableStateOf(false) }
    val on = value != null
    val shown = value ?: kept ?: suggested
    val outer = MaterialTheme.shapes.small
    val inner = outer.nested(3.dp, LocalDensity.current)
    val chosen = palette.selectionBackground.toComposeColor()
    val onChosen = palette.selectionForeground.toComposeColor()
    Row(
        Modifier
            .height(36.dp)
            .clip(outer)
            .background(palette.bg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), outer)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .clip(inner)
                .background(if (on) Color.Transparent else chosen)
                .semantics { selected = !on }
                .clickable(role = Role.RadioButton) {
                    kept = value ?: kept
                    onChange(null)
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                noneLabel,
                color = if (on) palette.textDim.toComposeColor() else onChosen,
                fontSize = 13.sp,
                fontWeight = if (on) FontWeight.Normal else FontWeight.Medium,
                maxLines = 1,
            )
        }
        Box {
            Row(
                Modifier
                    .width(52.dp)
                    .fillMaxHeight()
                    .clip(inner)
                    .background(if (on) chosen else Color.Transparent)
                    .semantics {
                        selected = on
                        contentDescription = label
                    }
                    .clickable(role = Role.RadioButton) { if (on) open = true else onChange(shown) },
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(shown.toComposeColor()).border(1.dp, palette.border.toComposeColor(), CircleShape))
                if (on) Icon(XnotesIcons.chevronDown, null, tint = onChosen, modifier = Modifier.size(12.dp))
            }
            // The picker edits live across several taps, so it stays until a tap outside.
            if (open) picker({ open = false }, { onChange(it) })
        }
    }
}

/** Where each [SwatchRole]'s circles are kept: the settings file, shared by every row of that role. */
interface SwatchStore {
    fun swatches(role: SwatchRole): List<Rgba>
    fun setSwatch(role: SwatchRole, index: Int, color: Rgba)
}

/**
 * A role's five colour circles. A tap applies one; a tap on the one already [selected] opens the
 * picker and recolours that circle, as the toolbar's pen swatches do. Emits the circles straight
 * into the caller's row, so a Default chip can sit before them.
 */
@Composable
internal fun SwatchCircles(store: SwatchStore, role: SwatchRole, selected: Rgba?, onPick: (Rgba) -> Unit) {
    var swatches by remember(role) { mutableStateOf(store.swatches(role)) }
    var editing by remember { mutableStateOf<Int?>(null) }
    swatches.forEachIndexed { i, c ->
        Box {
            ColorDot(c.toComposeColor(), selected == c) { if (selected == c) editing = i else onPick(c) }
            if (editing == i) PageColorGridPopup(c, onDismiss = { editing = null }) { picked ->
                swatches = swatches.toMutableList().also { it[i] = picked }
                store.setSwatch(role, i, picked)
                onPick(picked)
            }
        }
    }
}

/** One tappable colour cell in a picker grid. */
/**
 * The colour-code picker shown inside a note/folder's overflow menu: a None row to clear the colour,
 * then the picker's full matrix (pale tints through near-black plus the greyscale row). [onPick] is
 * called with null for None. Rendered directly inside the menu's own dropdown column, under a row
 * leading back to the menu's own rows when it has them ([onBack]).
 */
@Composable
internal fun ColorCodeMenuContent(onBack: (() -> Unit)? = null, onPick: (Rgba?) -> Unit) {
    val palette = LocalPalette.current
    if (onBack != null) MenuBack(stringResource(R.string.colour_code), onBack)
    DropdownMenuItem(
        text = { Text(stringResource(R.string.none)) },
        onClick = { onPick(null) },
        leadingIcon = { Box(Modifier.size(18.dp).border(1.5.dp, palette.textDim.toComposeColor(), CircleShape)) },
    )
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) { FullSwatchGrid { onPick(it) } }
}

/**
 * Page/pattern colour picker: the shared [ColorPickerPopup] (Swatches + Spectrum tabs, full
 * 13×13 range from pale tint to near-black plus a greyscale row, and HEX/RGB fields), so paper-like
 * and muted page backgrounds are reachable, not just the saturated ones. It keeps no recents list.
 */
@Composable
internal fun PageColorGridPopup(initial: Rgba?, onDismiss: () -> Unit, onPick: (Rgba) -> Unit) {
    ColorPickerPopup(initial = initial, recents = emptyList(), onDismiss = onDismiss, onPick = onPick)
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(2.dp))
        Text(label, color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp)
    }
}

/**
 * One side of a custom page, in millimetres. The field keeps whatever is typed so a number can be
 * cleared and retyped; only a value that parses inside the settable range reaches the preference.
 */
@Composable
private fun MillimetreField(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(formatMm(value)) }
    // Adopt an outside change (Reset to defaults) without ever rewriting what is being typed.
    LaunchedEffect(value) { if (text.trim().toDoubleOrNull() != value) text = formatMm(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            parseMm(raw)?.let(onChange)
        },
        singleLine = true,
        label = { Text(label, fontSize = 12.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        modifier = Modifier.width(136.dp),
    )
}

@Composable
private fun OptionDropdown(options: List<Pair<String, String>>, selectedId: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val palette = LocalPalette.current
    val label = options.firstOrNull { it.first == selectedId }?.second ?: options.first().second
    Box {
        Box(
            Modifier
                .clip(MaterialTheme.shapes.small)
                .border(1.dp, palette.border.toComposeColor(), MaterialTheme.shapes.small)
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(label, color = palette.text.toComposeColor(), fontSize = 14.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, lbl) ->
                ChoiceMenuItem(id == selectedId, onClick = { onSelect(id); expanded = false }) { fg -> Text(lbl, color = fg) }
            }
        }
    }
}