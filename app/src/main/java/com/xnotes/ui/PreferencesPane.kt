package com.xnotes.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.Rgba
import com.xnotes.settings.ExplorerLayout
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.util.NameTemplate
import com.xnotes.core.tools.Tool
import com.xnotes.settings.Preferences
import com.xnotes.settings.MaterialStyle
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.ToolbarPosition
import com.xnotes.settings.ToolbarSize
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.sync.CloudServices
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.nested
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One-tap filename templates offered beside the free-text field. */
private val NAME_TEMPLATE_PRESETS = listOf(
    NameTemplate.DEFAULT,
    "note_YYYY-MM-DD",
    "note_YYYY-MM-DD_HH-mm",
)
internal val penButtonOptions = listOf("eraser" to R.string.tool_eraser, "pan" to R.string.tool_pan, "select" to R.string.tool_select, "none" to R.string.none)
internal val tapGestureOptions = listOf(
    "none" to R.string.none,
    "undo" to R.string.undo,
    "redo" to R.string.redo,
    "toggle_pan" to R.string.toggle_pan,
    "toggle_eraser" to R.string.toggle_eraser,
    "toggle_lasso" to R.string.toggle_lasso,
    "toggle_previous" to R.string.toggle_previous,
)

/** The Preferences pages, in the order the category list shows them. */
private enum class PrefCategory(val title: Int, val summary: Int, val icon: ImageVector) {
    GENERAL(R.string.pref_general, R.string.pref_general_summary, XnotesIcons.settings),
    APPEARANCE(R.string.pref_appearance, R.string.pref_appearance_summary, XnotesIcons.palette),
    INPUT(R.string.pref_input, R.string.pref_input_summary, XnotesIcons.edit),
    OCR(R.string.pref_ocr, R.string.pref_ocr_summary, XnotesIcons.scanText),
    NEW_NOTES(R.string.pref_new_notes, R.string.pref_new_notes_summary, XnotesIcons.addPage),
    HOME(R.string.pref_home_explorer, R.string.pref_home_summary, XnotesIcons.home),
    EXPORT_IMPORT(R.string.pref_export_import, R.string.pref_export_import_summary, XnotesIcons.share),
    PERFORMANCE(R.string.pref_performance, R.string.pref_performance_summary, XnotesIcons.gauge),
    TOOLBAR(R.string.pref_toolbar, R.string.pref_toolbar_summary, XnotesIcons.sliders),
    CLOUD_SYNC(R.string.pref_cloud_sync, R.string.pref_cloud_sync_summary, XnotesIcons.cloud),
}

/**
 * Preferences as a backstage pane (spec 10 §8). Edits apply live — each change is
 * pushed straight to the [Editor] (and persisted), so theme/page tweaks are seen
 * immediately, including in the surrounding backstage.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreferencesPane(
    editor: Editor,
    compact: Boolean,
    sidebarOpen: Boolean,
    onShowSidebar: () -> Unit,
    onBackToHome: () -> Unit,
    onImportCodeTheme: () -> Unit = {},
    onImportFont: () -> Unit = {},
    focusSync: Boolean = false,
    onSyncFocused: () -> Unit = {},
    onBackup: (export: Boolean, withNotes: Boolean) -> Unit = { _, _ -> },
    syncLogOpen: Boolean = false,
    onSyncLog: (Boolean) -> Unit = {},
    onOpenAbout: () -> Unit = {},
    /** Told whether the wide-screen settings sidebar is showing, so Home can fold its own away. */
    onOwnSidebar: (Boolean) -> Unit = {},
    /** Whether Home's sidebar can show the categories in place of its own items, instead of the pane drawing its own. */
    canHostNav: Boolean = false,
    /** Handed the categories while Home's sidebar shows them, null otherwise. */
    onSidebarNav: (State<PrefsNav>?) -> Unit = {},
) {
    val palette = LocalPalette.current
    val focusManager = LocalFocusManager.current
    var prefs by remember { mutableStateOf(editor.preferences) }
    fun update(p: Preferences) {
        prefs = p
        editor.applyPreferences(p)
    }
    // Home, explorer and export settings leave the open note alone, so they skip its canvas refresh.
    fun updateHome(p: Preferences) {
        prefs = p
        editor.applyHomePreferences(p)
    }
    // Follow out-of-pane preference changes too (the .scm import round-trips a picker).
    LaunchedEffect(editor.prefsVersion) { prefs = editor.preferences }

    val scrollState = rememberScrollState()
    val search = remember { PrefSearch() }
    val searchScope = androidx.compose.runtime.rememberCoroutineScope()
    fun showHit(i: Int) {
        val hits = search.hits()
        if (hits.isEmpty()) return
        search.current = ((i % hits.size) + hits.size) % hits.size
        val y = hits[search.current].second
        searchScope.launch { scrollState.animateScrollTo((y - 24f * search.density).roundToInt().coerceAtLeast(0)) }
    }
    // Null shows the list of categories; a search shows every category so its matches can be stepped through.
    // With categories off, every setting sits in one long list as before.
    val categorized = prefs.prefsCategories
    var category by rememberSaveable { mutableStateOf<PrefCategory?>(null) }
    val searching = search.query.isNotBlank()
    val all = searching || !categorized
    fun shown(c: PrefCategory) = all || category == c
    // Categorized, only phones fold the categories away; tablets always show them beside an open category.
    var sectionsOpen by rememberSaveable { mutableStateOf(!compact && !categorized) }
    var syncTop by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(focusSync, syncTop) {
        if (!focusSync) return@LaunchedEffect
        if (categorized) {
            category = PrefCategory.CLOUD_SYNC
            onSyncFocused()
        } else {
            val top = syncTop ?: return@LaunchedEffect
            scrollState.animateScrollTo(top)
            onSyncFocused()
        }
    }
    LaunchedEffect(category) { scrollState.scrollTo(0) }
    BackHandler(enabled = categorized && category != null) { category = null }
    // Wide screens open on the category list beside Home's sidebar; a picked category swaps in the settings sidebar.
    val ownSidebar = !compact && (!categorized || category != null)
    var mathPracticeOpen by remember { mutableStateOf(false) }
    // Full-pane pages draw no settings sidebar, so Home keeps its own while they are up.
    val showsOwnSidebar = ownSidebar && !syncLogOpen && !mathPracticeOpen
    val hosted = canHostNav && categorized
    val nav = rememberUpdatedState(
        PrefsNav(
            PrefCategory.entries.map { stringResource(it.title) }, PrefCategory.entries.map { it.icon }, category?.ordinal,
            onBack = { category = null }, onPick = { category = PrefCategory.entries[it] },
        ),
    )
    LaunchedEffect(showsOwnSidebar, hosted) {
        onOwnSidebar(showsOwnSidebar && !hosted)
        onSidebarNav(if (showsOwnSidebar && hosted) nav else null)
    }
    DisposableEffect(Unit) { onDispose { onSidebarNav(null) } }
    BackHandler(enabled = syncLogOpen) { onSyncLog(false) }
    if (syncLogOpen) {
        SyncLogPage(onBack = { onSyncLog(false) })
        return
    }
    var confirmOnboarding by remember { mutableStateOf(false) }
    if (mathPracticeOpen) {
        MathPractice(prefs.mathModel, onBack = { mathPracticeOpen = false })
        return
    }
    // Hoisted here so the toolbar drag ghost can be drawn at the pane root, above the scroll.
    val toolbarDrag = remember { ToolbarDrag(editor) }
    var paneTopLeft by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }

    // A tap on empty space dismisses the template field's focus; children consume their own taps.
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
            .onGloballyPositioned { paneTopLeft = it.boundsInRoot().topLeft },
    ) {
    val currentSection by remember {
        derivedStateOf {
            val line = sectionLine(scrollState.value, scrollState.maxValue, viewport.height, 24f * search.density)
            search.sections.entries.filter { it.value <= line }.maxByOrNull { it.value }?.key
        }
    }
    val sectionsPanel = @Composable { CompositionLocalProvider(LocalFloatingSidebar provides prefs.sidebarFloating) {
        if (categorized) {
            val titles = PrefCategory.entries.map { stringResource(it.title) }
            PrefSectionsPanel(titles, category?.let { titles[it.ordinal] }, PrefCategory.entries.map { it.icon }) { title ->
                category = PrefCategory.entries[titles.indexOf(title)]
                if (compact) sectionsOpen = false
            }
        } else {
            PrefSectionsPanel(search.sections.entries.sortedBy { it.value }.map { it.key }, currentSection) { title ->
                search.sections[title]?.let { y ->
                    val to = scrollForSection(y, scrollState.maxValue, viewport.height, 24f * search.density)
                    searchScope.launch { scrollState.animateScrollTo(to) }
                }
                if (compact) sectionsOpen = false
            }
        }
    } }
    val searchBar = @Composable { modifier: Modifier ->
        val hits = search.hits()
        FindBar(
            search.query,
            { search.query = it; search.current = 0; showHit(0) },
            if (search.query.isBlank()) "" else if (hits.isEmpty()) "0 / 0" else "${search.current + 1} / ${hits.size}",
            { showHit(search.current - 1) },
            { showHit(search.current + 1) },
            { search.open = false; search.query = "" },
            modifier,
            inset = true,
        )
    }
    Row(Modifier.fillMaxSize()) {
    if (ownSidebar && !hosted) {
        Column(Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().sidebarSheet(prefs.sidebarFloating)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { if (categorized) category = null else onBackToHome() }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(XnotesIcons.prev, stringResource(if (categorized) R.string.preferences else R.string.back_to_home), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
            }
            Box(Modifier.weight(1f)) { sectionsPanel() }
        }
    }
    Column(Modifier.weight(1f).fillMaxHeight().then(if (ownSidebar && !hosted) Modifier.padding(start = 16.dp, top = 4.dp, bottom = 12.dp) else Modifier)) {
        // Leading button inline with the title, at a constant row height so toggling the sidebar never
        // shifts the settings below: a back arrow to Home on compact, else a hamburger when hidden.
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val open = if (categorized) category else null
            if (open != null && compact) {
                IconButton(onClick = { category = null }) {
                    Icon(XnotesIcons.prev, stringResource(R.string.preferences), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                }
            } else if (compact) {
                Tooltip(stringResource(R.string.back_to_home)) {
                    IconButton(onClick = onBackToHome) {
                        Icon(XnotesIcons.prev, stringResource(R.string.back_to_home), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                    }
                }
            }
            if (!compact && !sidebarOpen) {
                Tooltip(stringResource(R.string.show_sidebar)) {
                    IconButton(onClick = onShowSidebar) {
                        Icon(XnotesIcons.menu, stringResource(R.string.show_sidebar), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                    }
                }
            }
            if (compact && (!categorized || open != null)) {
                IconButton(onClick = { sectionsOpen = !sectionsOpen }) {
                    Icon(XnotesIcons.sidebar, stringResource(R.string.side_panel), tint = (if (sectionsOpen) palette.accent else palette.text).toComposeColor(), modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.width(4.dp))
            Text(open?.let { stringResource(it.title) } ?: stringResource(R.string.preferences), color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 20.sp)
            // Wide screens fit the search in the title row, beside its icon; phones drop it below.
            if (search.open && !compact) {
                Spacer(Modifier.width(16.dp))
                searchBar(Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = { search.open = !search.open; if (!search.open) search.query = "" }) {
                Icon(XnotesIcons.search, stringResource(R.string.search_settings), tint = palette.text.toComposeColor(), modifier = Modifier.size(22.dp))
            }
        }
        if (search.open && compact) {
            Spacer(Modifier.height(4.dp))
            searchBar(Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
        search.toContentY = { rootY -> rootY - viewport.top + scrollState.value }
        search.density = androidx.compose.ui.platform.LocalDensity.current.density
        val panelOver = sectionsOpen && compact && (!categorized || category != null)
        Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
        CompositionLocalProvider(LocalPrefSearch provides search) {
        Column(
            // Ending at the keyboard's edge scrolls a focused field up out from under it.
            Modifier.fillMaxSize().imePadding().verticalScroll(scrollState)
                .onGloballyPositioned { viewport = it.boundsInRoot() },
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (categorized && category == null && !searching) {
                for (c in PrefCategory.entries) {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { category = c }.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(c.icon, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
                        Column {
                            Text(stringResource(c.title), color = palette.text.toComposeColor(), fontSize = 16.sp)
                            Text(stringResource(c.summary), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                        }
                    }
                }
            }
            if (shown(PrefCategory.GENERAL)) {
                SectionTitle(stringResource(R.string.pref_general))
                CheckRow(stringResource(R.string.pref_start_fullscreen), editor.fullscreen) { editor.setFullscreenPref(it) }
                CheckRow(stringResource(R.string.pref_keep_screen_on), prefs.keepScreenOn) { updateHome(prefs.copy(keepScreenOn = it)) }
                CheckRow(stringResource(R.string.pref_disable_back_button), prefs.disableBackButton) { updateHome(prefs.copy(disableBackButton = it)) }
                OutlinedSheetButton(stringResource(R.string.onboarding_restart)) { confirmOnboarding = true }
                OutlinedSheetButton(stringResource(R.string.about), onClick = onOpenAbout)
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                LanguageSection()
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                Box(Modifier.searchAnchor(stringResource(R.string.search_keywords_permissions))) { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { PermissionsSection(syncOn = CloudServices.byId(prefs.cloudService) != null) } }
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                Box(Modifier.searchAnchor(stringResource(R.string.search_keywords_port))) { PortSection(editor) }
                if (com.xnotes.BuildConfig.SELF_UPDATE) {
                    if (all) HorizontalDivider(color = palette.border.toComposeColor())
                    Box(Modifier.searchAnchor(stringResource(R.string.search_keywords_update)).sectionAnchor(stringResource(R.string.pref_updates))) {
                        UpdateSection(prefs.checkUpdatesOnStartup) { updateHome(prefs.copy(checkUpdatesOnStartup = it)) }
                    }
                }
                if (confirmOnboarding) {
                    SheetDialog(
                        title = stringResource(R.string.onboarding_restart),
                        onDismiss = { confirmOnboarding = false },
                        text = stringResource(R.string.onboarding_restart_message),
                        foot = {
                            ConfirmButtons(stringResource(R.string.onboarding_restart_confirm), { confirmOnboarding = false }) {
                                confirmOnboarding = false
                                editor.restartOnboarding()
                            }
                        },
                    )
                }
            }
            if (shown(PrefCategory.APPEARANCE)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                SectionTitle(stringResource(R.string.pref_appearance))
                ThemeControls(prefs, ::update, ::updateHome)
                FieldLabel(stringResource(R.string.pref_sidebar_style))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.toolbar_docked), !prefs.sidebarFloating) { updateHome(prefs.copy(sidebarFloating = false)) }
                    Chip(stringResource(R.string.toolbar_floating), prefs.sidebarFloating) { updateHome(prefs.copy(sidebarFloating = true)) }
                }
                CheckRow(stringResource(R.string.pref_split_categories), prefs.prefsCategories) { updateHome(prefs.copy(prefsCategories = it)) }
                TextButton(onClick = { update(Preferences()) }) { Text(stringResource(R.string.reset_to_defaults), fontSize = 13.sp) }
            }
            if (shown(PrefCategory.INPUT)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                if (all) SectionTitle(stringResource(R.string.pref_input))
                InputControls(prefs, ::update)
            }
            if (shown(PrefCategory.OCR)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                if (all) SectionTitle(stringResource(R.string.pref_ocr))
                if (com.xnotes.BuildConfig.OCR) {
                    FieldLabel(stringResource(R.string.pref_ocr_handwriting_language))
                    HandwritingLanguageControls(prefs.ocrLanguage) { update(prefs.copy(ocrLanguage = it)) }
                    FieldLabel(stringResource(R.string.pref_ocr_math))
                    MathAddonControls(prefs, ::update, onTrain = { mathPracticeOpen = true })
                } else {
                    OcrUnavailableNote()
                }
            }
            if (shown(PrefCategory.NEW_NOTES)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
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
                FieldLabel(stringResource(R.string.pref_new_note_tool))
                val toolOptions = listOf("" to stringResource(R.string.pref_new_note_tool_last)) +
                    listOf(Tool.PAN, Tool.PEN, Tool.HIGHLIGHTER, Tool.ERASER, Tool.LASSO, Tool.SELECT, Tool.SHAPE, Tool.TEXT)
                        .map { it.id to stringResource(it.labelRes) }
                OptionDropdown(toolOptions, prefs.newNoteTool) { update(prefs.copy(newNoteTool = it)) }
            }
            if (shown(PrefCategory.NEW_NOTES)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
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
                // One default for notes, read-only notes and PDFs, and files: ticked only while all three curl.
                CheckRow(stringResource(R.string.pref_page_curl), prefs.pageCurl && editor.viewDefaults.pageCurl && editor.readerSettings.view.pageCurl) {
                    update(prefs.copy(pageCurl = it))
                    editor.updateViewDefaults(editor.viewDefaults.copy(pageCurl = it))
                    editor.updateReaderSettings(editor.readerSettings.copy(view = editor.readerSettings.view.copy(pageCurl = it)))
                }
                CheckRow(stringResource(R.string.caption_free_movement), editor.viewDefaults.freeMovement) {
                    editor.updateViewDefaults(editor.viewDefaults.copy(freeMovement = it))
                }
                FieldLabel(stringResource(R.string.pref_page_colour))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwatchCircles(editor, SwatchRole.PAPER, prefs.pageColor) { update(prefs.copy(pageColor = it)) }
                }
                CheckRow(stringResource(R.string.pref_page_colour_follows_theme), prefs.pageColor == null) {
                    update(prefs.copy(pageColor = if (it) null else editor.swatches(SwatchRole.PAPER).first()))
                }
            }
            if (shown(PrefCategory.HOME)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                if (all) SectionTitle(stringResource(R.string.pref_home_explorer))
                HomeExplorerControls(editor, prefs, ::updateHome)
            }
            if (shown(PrefCategory.EXPORT_IMPORT)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                SectionTitle(stringResource(R.string.pref_pdf_export))
                CheckRow(stringResource(R.string.pref_pdf_heading_bookmarks), prefs.pdfHeadingBookmarks) {
                    updateHome(prefs.copy(pdfHeadingBookmarks = it))
                }
            }
            if (shown(PrefCategory.PERFORMANCE)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                if (all) SectionTitle(stringResource(R.string.pref_performance))
                // The first stop is Automatic; the rest run from the least a user may set to the most this device allows.
                val cacheMin = com.xnotes.canvas.CacheBudget.MIN_MB
                val cacheStep = com.xnotes.canvas.CacheBudget.STEP_MB
                val cacheStops = (editor.maxCacheMemoryMb() - cacheMin) / cacheStep + 1
                val cacheStop = if (prefs.cacheMemoryMb <= 0) 0 else ((prefs.cacheMemoryMb - cacheMin) / cacheStep + 1).coerceIn(1, cacheStops)
                FieldLabel(
                    if (cacheStop == 0) stringResource(R.string.pref_cache_memory_auto, (editor.automaticCacheBudget() shr 20).toInt())
                    else stringResource(R.string.pref_cache_memory_mb, cacheMin + (cacheStop - 1) * cacheStep),
                )
                StepSlider(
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
                CheckRow(stringResource(R.string.pref_disable_front_buffering), prefs.disableFrontBuffering) {
                    update(prefs.copy(disableFrontBuffering = it))
                }
                Text(
                    stringResource(R.string.pref_front_buffering_help),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                )
            }
            if (shown(PrefCategory.APPEARANCE)) {
                if (editor.treeSitterAvailable) {
                    if (all) HorizontalDivider(color = palette.border.toComposeColor())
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
            }
            if (shown(PrefCategory.APPEARANCE)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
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
            }
            if (shown(PrefCategory.TOOLBAR)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                if (all) SectionTitle(stringResource(R.string.pref_toolbar))
                ToolbarSettings(editor, prefs, ::updateHome, toolbarDrag)
                CheckRow(stringResource(R.string.pref_slider_buttons), prefs.sliderButtons) { updateHome(prefs.copy(sliderButtons = it)) }
            }
            if (shown(PrefCategory.EXPORT_IMPORT)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                SectionTitle(stringResource(R.string.pref_backup))
                Text(stringResource(R.string.pref_backup_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onBackup(true, false) }) { Text(stringResource(R.string.export_settings), fontSize = 13.sp) }
                    TextButton(onClick = { onBackup(true, true) }) { Text(stringResource(R.string.export_settings_with_notes), fontSize = 13.sp) }
                    TextButton(onClick = { onBackup(false, false) }) { Text(stringResource(R.string.import_settings), fontSize = 13.sp) }
                }
            }
            if (shown(PrefCategory.CLOUD_SYNC)) {
                if (all) HorizontalDivider(color = palette.border.toComposeColor())
                Box(Modifier.onPlaced { syncTop = it.positionInParent().y.roundToInt() }.searchAnchor(stringResource(R.string.search_keywords_sync)).sectionAnchor(stringResource(R.string.pref_cloud_sync))) { CloudSyncSection(editor, onOpenLog = { onSyncLog(true) }) }
            }
            Spacer(Modifier.size(8.dp))
        }
        }
        // Phones lay the panel over the settings, so opening it never squeezes the column.
        if (panelOver) {
            // Out over the pane's gutter, so the panel sits flush with the screen's edge.
            Box(
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    val g = PANE_GUTTER.roundToPx()
                    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + g, maxWidth = constraints.maxWidth + g))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-g, 0) }
                },
            ) {
                Box(Modifier.fillMaxSize().background(palette.materialColors.scrim.withAlpha(82).toComposeColor()).clickable { sectionsOpen = false })
                Box(Modifier.width(DRAWER_WIDTH).fillMaxHeight().drawerSheet(prefs.sidebarFloating)) { sectionsPanel() }
            }
        }
        }
        }
    }
    }
        // The dragged chip/section's floating copy: a pane-root sibling so the scroll never clips it.
        toolbarDrag.Ghost(paneTopLeft)
    }

    // While dragging near a vertical edge of the scroll viewport, ease the list along so items
    // off-screen can be reached without lifting the finger.
    LaunchedEffect(toolbarDrag.active) {
        while (toolbarDrag.active) {
            val delta = edgeScrollDelta(toolbarDrag.pointer.y, viewport)
            if (delta != 0f) {
                scrollState.scrollBy(delta)
                toolbarDrag.retarget()
            }
            delay(16L)
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, color = LocalPalette.current.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.searchAnchor(text).sectionAnchor(text))
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, color = LocalPalette.current.accent.toComposeColor(), fontSize = 13.sp, modifier = Modifier.searchAnchor(text))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomMaterialControls(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    val styles = listOf(
        MaterialStyle.TONAL_SPOT to R.string.material_style_soft,
        MaterialStyle.VIBRANT to R.string.material_style_vivid,
        MaterialStyle.FIDELITY to R.string.material_style_original,
        MaterialStyle.EXPRESSIVE to R.string.material_style_playful,
        MaterialStyle.FRUIT_SALAD to R.string.material_style_fresh,
        MaterialStyle.RAINBOW to R.string.material_style_clean,
        MaterialStyle.NEUTRAL to R.string.material_style_muted,
        MaterialStyle.MONOCHROME to R.string.material_style_grayscale,
    )
    FieldLabel(stringResource(R.string.material_style))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        styles.forEach { (style, label) ->
            Chip(stringResource(label), prefs.materialStyle == style) {
                update(prefs.copy(materialStyle = style))
            }
        }
    }
    val description = when (prefs.materialStyle) {
        MaterialStyle.TONAL_SPOT -> R.string.material_style_soft_description
        MaterialStyle.VIBRANT -> R.string.material_style_vivid_description
        MaterialStyle.FIDELITY -> R.string.material_style_original_description
        MaterialStyle.EXPRESSIVE -> R.string.material_style_playful_description
        MaterialStyle.FRUIT_SALAD -> R.string.material_style_fresh_description
        MaterialStyle.RAINBOW -> R.string.material_style_clean_description
        MaterialStyle.NEUTRAL -> R.string.material_style_muted_description
        MaterialStyle.MONOCHROME -> R.string.material_style_grayscale_description
    }
    Text(stringResource(description), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    val percent = Math.round(prefs.materialContrast * 100).toInt()
    FieldLabel(stringResource(R.string.material_contrast, if (percent > 0) "+$percent%" else "$percent%"))
    StepSlider(
        value = prefs.materialContrast.toFloat(),
        onValueChange = { update(prefs.copy(materialContrast = Math.round(it * 10) / 10.0)) },
        valueRange = -1f..1f,
        steps = 19,
        modifier = Modifier.width(280.dp),
    )
}

@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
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
internal fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(2.dp))
        Text(label, color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp, modifier = Modifier.searchAnchor(label))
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

/** The shared preferences dropdown: a bordered field showing the current choice and a down chevron. */
@Composable
internal fun OptionDropdown(options: List<Pair<String, String>>, selectedId: String, checked: Set<String> = emptySet(), dividerBefore: String? = null, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val palette = LocalPalette.current
    val label = options.firstOrNull { it.first == selectedId }?.second ?: options.first().second
    Box {
        Row(
            Modifier
                .clip(MaterialTheme.shapes.small)
                .border(1.dp, palette.border.toComposeColor(), MaterialTheme.shapes.small)
                .clickable { expanded = true }
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = palette.text.toComposeColor(), fontSize = 14.sp)
            Spacer(Modifier.width(6.dp))
            Icon(XnotesIcons.chevronDown, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, lbl) ->
                if (id == dividerBefore) HorizontalDivider(color = palette.border.toComposeColor())
                DropdownMenuItem(
                    text = { Text(lbl) },
                    trailingIcon = if (id in checked) {
                        { Icon(XnotesIcons.check, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(14.dp)) }
                    } else null,
                    onClick = { onSelect(id); expanded = false },
                )
            }
        }
    }
}
