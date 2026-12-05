package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/*
 * The rows Preferences pages are built from: a label on the left, and the setting's one control in
 * a column down the right edge. A page is a list of [PrefGroup]s so search can show any single row.
 */

/** What the search field holds, so a row can light the words that matched. */
internal val LocalPrefQuery = compositionLocalOf { "" }

/** Whether the page is too narrow for a label beside a slider or two fields. */
internal val LocalPrefNarrow = compositionLocalOf { false }

/** A value field's width; every field on a page shares it so their edges line up. */
@Composable
internal fun prefFieldWidth(): Dp = if (LocalPrefNarrow.current) 140.dp else 172.dp

/** One setting: what search matches it by, and the [row] that sets it. */
internal class PrefItem(
    val title: String,
    val desc: String? = null,
    val searchable: Boolean = true,
    val row: @Composable () -> Unit,
) {
    fun matches(query: String): Boolean =
        searchable && (title.contains(query, ignoreCase = true) || desc?.contains(query, ignoreCase = true) == true)
}

/** A card of [items] under an optional [caption]; [head] is a table's column headings. */
internal class PrefGroup(
    val items: List<PrefItem>,
    val caption: String? = null,
    val info: String? = null,
    val head: (@Composable () -> Unit)? = null,
)

/** [groups] down a page: a caption over each card that has one. */
@Composable
internal fun PrefGroups(groups: List<PrefGroup>) {
    var first = true
    for (g in groups) {
        if (g.items.isEmpty()) continue
        if (g.caption != null) PrefCaption(g.caption, g.info)
        else if (!first) Spacer(Modifier.height(16.dp))
        PrefCard(g.items, g.head)
        first = false
    }
}

/** A card of rows, a hairline between each. */
@Composable
internal fun PrefCard(items: List<PrefItem>, head: (@Composable () -> Unit)? = null) {
    if (items.isEmpty()) return
    PanelCard(padding = PaddingValues(0.dp)) {
        head?.invoke()
        items.forEachIndexed { i, item ->
            if (i > 0 || head != null) CardDivider()
            item.row()
        }
    }
}

/** The accent heading over a card; a link when [onClick] is given. */
@Composable
internal fun PrefCaption(text: String, info: String? = null, onClick: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    Row(
        Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = palette.accent.toComposeColor(),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = if (onClick == null) Modifier else Modifier
                .clip(MaterialTheme.shapes.extraSmall)
                .clickable(role = Role.Button, onClick = onClick),
        )
        if (info != null) InfoButton(text, info)
    }
}

/** A page's title, with Back before it when the page was opened from another. */
@Composable
internal fun PrefPageTitle(title: String, onBack: (() -> Unit)? = null, info: String? = null) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(76.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            val back = stringResource(R.string.back)
            Tooltip(back) {
                Box(
                    Modifier.padding(end = 4.dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(XnotesIcons.prev, back, tint = palette.text.toComposeColor(), modifier = Modifier.size(22.dp)) }
            }
        }
        Text(title, color = palette.text.toComposeColor(), fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (info != null) InfoButton(title, info)
    }
}

/** [text] with every match of the search lit in the accent. */
@Composable
private fun lit(text: String): AnnotatedString {
    val query = LocalPrefQuery.current.trim()
    if (query.isEmpty()) return AnnotatedString(text)
    val accent = LocalPalette.current.accent.toComposeColor()
    return buildAnnotatedString {
        append(text)
        var from = 0
        while (true) {
            val at = text.indexOf(query, from, ignoreCase = true)
            if (at < 0) break
            addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium), at, at + query.length)
            from = at + query.length
        }
    }
}

/** A row's title, the (i) after it, and the line under it that says what it does. */
@Composable
internal fun PrefLabel(title: String, desc: String? = null, info: String? = null, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                lit(title),
                color = (if (enabled) palette.text else palette.disabled).toComposeColor(),
                fontSize = 15.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (info != null) InfoButton(title, info)
        }
        if (desc != null) Text(lit(desc), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

/** The frame of a row: its label at the start and its control at the end. */
@Composable
internal fun PrefRow(
    onClick: (() -> Unit)? = null,
    role: Role? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * The (i) after a label: a tap opens [text], the longer story of [about]. It lays out a line tall
 * and draws its round target over the row's padding, so it never makes a row taller.
 */
@Composable
internal fun InfoButton(about: String, text: String) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.pref_about, about)
    Box(
        Modifier.layout { measurable, constraints ->
            val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val h = 20.dp.roundToPx()
            layout(p.width, h) { p.place(0, (h - p.height) / 2) }
        },
    ) {
        Box(
            Modifier
                .padding(start = 2.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(if (open) panelColors().raised else Color.Transparent)
                .clickable(role = Role.Button) { open = true }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(XnotesIcons.info, null, tint = (if (open) palette.accent else palette.textDim).toComposeColor(), modifier = Modifier.size(17.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(340.dp)) {
            Text(
                text,
                color = palette.text.toComposeColor(),
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    }
}

/** A field showing [value] that opens [items] under it, its end in line with the field's. */
@Composable
internal fun PrefField(
    value: String,
    modifier: Modifier = Modifier.width(prefFieldWidth()),
    enabled: Boolean = true,
    listWidth: Dp = 220.dp,
    leading: (@Composable () -> Unit)? = null,
    items: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val list = maxOf(listWidth, width)
    Box(modifier.onSizeChanged { width = with(density) { it.width.toDp() } }) {
        PickerField(value, null, open, Modifier.fillMaxWidth(), enabled = enabled, leading = leading) { open = !open }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.width(list),
            offset = DpOffset(width - list, 4.dp),
        ) { items { open = false } }
    }
}

/** Typed text on a raised field like the value fields, ringed in the accent while it has the keyboard; [suffix] trails the text. */
@Composable
internal fun PrefTextInput(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    suffix: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .height(40.dp)
            .clip(shape)
            .background(panelColors().raised)
            .border(1.dp, if (focused) palette.accent.toComposeColor() else Color.Transparent, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty() && placeholder != null) Text(placeholder, color = palette.textDim.toComposeColor(), fontSize = 14.sp, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.text.toComposeColor(), fontSize = 14.sp),
                cursorBrush = SolidColor(palette.accent.toComposeColor()),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
        }
        if (suffix != null) Text(suffix, color = palette.textDim.toComposeColor(), fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

/** A field for one of [options]. */
@Composable
internal fun <T> ChoiceField(
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier.width(prefFieldWidth()),
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val value = options.firstOrNull { it.first == selected }?.second ?: ""
    PrefField(value, modifier, enabled) { close ->
        options.forEach { (option, label) ->
            ChoiceMenuItem(option == selected, onClick = { close(); if (option != selected) onSelect(option) }) { fg -> Text(label, color = fg) }
        }
    }
}

/** A field for several of [options], each a label and whether it is on; the list stays open while they are ticked. */
@Composable
internal fun ChecksField(options: List<Pair<String, Boolean>>, onToggle: (Int) -> Unit) {
    val on = options.count { it.second }
    val value = if (on == options.size) stringResource(R.string.pref_all_n, on) else stringResource(R.string.shown_of, on, options.size)
    PrefField(value) {
        options.forEachIndexed { i, (label, checked) ->
            DropdownMenuItem(text = { Text(label) }, onClick = { onToggle(i) }, leadingIcon = { RowCheck(checked) })
        }
    }
}

/** A switch row. */
internal fun switchItem(
    title: String,
    checked: Boolean,
    desc: String? = null,
    info: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) = PrefItem(title, desc) {
    PrefRow(onClick = { onChange(!checked) }, role = Role.Switch, enabled = enabled) {
        PrefLabel(title, desc, info, enabled, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** A row choosing one of [options] on a value field. */
internal fun <T> choiceItem(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    desc: String? = null,
    info: String? = null,
    onSelect: (T) -> Unit,
) = PrefItem(title, desc) {
    PrefRow {
        PrefLabel(title, desc, info, modifier = Modifier.weight(1f))
        ChoiceField(options, selected, onSelect = onSelect)
    }
}

/** A row choosing several of [options] on a value field. */
internal fun checksItem(
    title: String,
    options: List<Pair<String, Boolean>>,
    desc: String? = null,
    info: String? = null,
    onToggle: (Int) -> Unit,
) = PrefItem(title, desc) {
    PrefRow {
        PrefLabel(title, desc, info, modifier = Modifier.weight(1f))
        ChecksField(options, onToggle)
    }
}

/** A row with any [control] at its end. */
internal fun controlItem(
    title: String,
    desc: String? = null,
    info: String? = null,
    control: @Composable RowScope.() -> Unit,
) = PrefItem(title, desc) {
    PrefRow {
        PrefLabel(title, desc, info, modifier = Modifier.weight(1f))
        control()
    }
}

/** The column headings over a card of [pairItem] rows, each over its field. */
@Composable
internal fun TableHead(first: String, second: String) {
    val palette = LocalPalette.current
    val width = prefFieldWidth()
    @Composable
    fun heading(text: String) = Text(
        text,
        color = palette.textDim.toComposeColor(),
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).padding(start = 12.dp),
    )
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 16.dp, end = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Spacer(Modifier.weight(1f))
        heading(first)
        Spacer(Modifier.width(8.dp))
        heading(second)
    }
}

/** A row of a two-column card: its label, then [first] and [second] under the [TableHead]'s columns. A narrow page puts the fields under the label. */
internal fun pairItem(
    title: String,
    desc: String? = null,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) = PrefItem(title, desc) {
    @Composable
    fun fields() = Row(verticalAlignment = Alignment.CenterVertically) {
        first()
        Spacer(Modifier.width(8.dp))
        second()
    }
    if (LocalPrefNarrow.current) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrefLabel(title, desc)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { fields() }
        }
    } else {
        PrefRow {
            PrefLabel(title, desc, modifier = Modifier.weight(1f))
            fields()
        }
    }
}

/**
 * A slider row: the label, the track, and [value] in words at its end. A narrow page puts the
 * track under the label. It lands on whole steps when given [steps].
 */
internal fun sliderItem(
    title: String,
    value: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    desc: String? = null,
    info: String? = null,
    onChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) = PrefItem(title, desc) {
    val palette = LocalPalette.current
    @Composable
    fun track(modifier: Modifier) = Slider(
        value = position.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        onValueChangeFinished = onChangeFinished,
        valueRange = range,
        steps = steps,
        colors = if (steps > 0) NoTicks else SliderDefaults.colors(),
        modifier = modifier.height(36.dp),
    )
    @Composable
    fun shown() = Text(value, color = palette.textDim.toComposeColor(), fontSize = 14.sp, maxLines = 1, textAlign = TextAlign.End)
    if (LocalPrefNarrow.current) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrefLabel(title, desc, info, modifier = Modifier.weight(1f))
                shown()
            }
            track(Modifier.fillMaxWidth())
        }
    } else {
        PrefRow {
            PrefLabel(title, desc, info, modifier = Modifier.width(180.dp))
            track(Modifier.weight(1f))
            Box(Modifier.width(88.dp), contentAlignment = Alignment.CenterEnd) { shown() }
        }
    }
}

/** A row that opens a page or runs an action, with a chevron at its end. */
internal fun navItem(
    title: String,
    desc: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) = PrefItem(title, desc) { PrefNavRow(title, desc, icon, trailing, onClick) }

@Composable
internal fun PrefNavRow(title: String, desc: String?, icon: ImageVector?, trailing: (@Composable () -> Unit)?, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
        PrefLabel(title, desc, modifier = Modifier.weight(1f))
        trailing?.invoke()
        Icon(XnotesIcons.next, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
    }
}

/** A quiet text button at a page's end, or on a row; [color] marks one that cannot be undone. */
@Composable
internal fun PrefTextButton(label: String, modifier: Modifier = Modifier, color: Color? = null, onClick: () -> Unit) {
    Box(
        modifier
            .height(40.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = color ?: LocalPalette.current.accent.toComposeColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** "Reset this page", under a page's last card. */
@Composable
internal fun PrefResetPage(label: String = stringResource(R.string.pref_reset_page), onClick: () -> Unit) {
    PrefTextButton(label, Modifier.padding(start = 4.dp, top = 20.dp), onClick = onClick)
}
