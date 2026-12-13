package com.xnotes.ui

import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.Space
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.roundToInt

internal val TOOL_MENU_WIDTH = 300.dp

private val ROW_START = 14.dp
private val ROW_END = 10.dp

internal typealias MenuGroup = @Composable ColumnScope.() -> Unit

@Composable
internal fun ToolMenu(
    title: String,
    onDismiss: () -> Unit,
    width: Dp = TOOL_MENU_WIDTH,
    focusable: Boolean = true,
    action: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = focusable),
        shape = MaterialTheme.shapes.large,
        containerColor = panelColors().sheet,
    ) {
        // Sized text keeps material's 24sp line otherwise, which the fixed rows clip.
        ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 1.3.em)) {
            Column(Modifier.width(width).padding(horizontal = Space.s12, vertical = Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                // Held in from the sheet's round corners, which a title or chip at the cards' edge would crowd.
                Row(Modifier.fillMaxWidth().padding(start = Space.s16, top = Space.s4, end = Space.s4).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        color = LocalPalette.current.text.toComposeColor(),
                        fontSize = TextSize.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    action?.invoke(this)
                }
                content()
            }
        }
    }
}

@Composable
internal fun MenuCard(groups: List<MenuGroup>) {
    if (groups.isEmpty()) return
    PanelCard(padding = PaddingValues(0.dp)) {
        groups.forEachIndexed { i, group ->
            if (i > 0) CardDivider(ROW_START)
            group()
        }
    }
}

@Composable
internal fun MenuSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(start = ROW_START, end = ROW_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = (if (enabled) palette.text else palette.disabled).toComposeColor(),
            fontSize = TextSize.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
internal fun MenuRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(start = ROW_START, end = ROW_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = LocalPalette.current.text.toComposeColor(),
            fontSize = TextSize.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = Space.s8),
        )
        content()
    }
}

@Composable
internal fun MenuSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float = 1f,
    child: Boolean = false,
    onChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    val shown = if (step > 0f) snapTo(value, range, step) else value.coerceIn(range.start, range.endInclusive)
    val number = if (step % 1f != 0f) "%.1f".format(shown).trimEnd('0').trimEnd('.', ',') else "%.0f".format(shown)
    Column(Modifier.padding(start = Space.s12, end = Space.s12, top = if (child) 0.dp else Space.s12, bottom = Space.s8)) {
        PanelCaption(label) { CaptionValue(number) }
        Slider(
            value = shown,
            onValueChange = { onChange(if (step > 0f) snapTo(it, range, step) else it) },
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            steps = if (step > 0f) (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0) else 0,
            // Stops this fine would draw as a speckled track; the value already names each one.
            colors = if (step > 0f) NoTicks else SliderDefaults.colors(),
            modifier = Modifier.fillMaxWidth().height(32.dp),
        )
    }
}

@Composable
internal fun ParamSlider(
    label: String,
    shown: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    own: Boolean,
    steps: Int = 0,
    child: Boolean = false,
    onReset: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.padding(start = Space.s12, end = Space.s12, top = if (child) 0.dp else Space.s8, bottom = Space.s8)) {
        Row(
            Modifier.fillMaxWidth().height(28.dp).padding(start = Space.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s6),
        ) {
            Text(
                label,
                color = palette.textDim.toComposeColor(),
                fontSize = TextSize.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(shown, color = (if (own) palette.accent else palette.textDim).toComposeColor(), fontSize = TextSize.body, fontWeight = FontWeight.Medium, maxLines = 1)
            if (own && onReset != null) {
                val tip = stringResource(R.string.use_default)
                Tooltip(tip) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onReset),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(22.dp).background(panelColors().raised, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(XnotesIcons.restore, tip, tint = palette.text.toComposeColor(), modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = if (steps > 0) NoTicks else SliderDefaults.colors(),
            modifier = Modifier.fillMaxWidth().height(32.dp),
        )
    }
}

@Composable
internal fun ColourRow(label: String, value: Rgba?, suggested: Rgba, store: SwatchStore, role: SwatchRole, onChange: (Rgba?) -> Unit) {
    MenuRow(label) {
        ColorOrNone(stringResource(R.string.default_choice), value, suggested, onChange) { onDismiss, onPick ->
            var last by remember { mutableStateOf<Rgba?>(null) }
            ColorPickerPopup(
                initial = value ?: suggested,
                recents = store.swatches(role),
                onDismiss = {
                    last?.let { picked ->
                        val next = (listOf(picked) + store.swatches(role).filter { it != picked }).take(store.swatches(role).size)
                        next.forEachIndexed { i, c -> if (store.swatches(role).getOrNull(i) != c) store.setSwatch(role, i, c) }
                    }
                    onDismiss()
                },
                onPick = { last = it.copy(a = 255); onPick(it) },
            )
        }
    }
}

@Composable
internal fun MenuSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Box(Modifier.padding(start = Space.s12, top = Space.s12, end = Space.s12)) { PanelSegmented(options, selected, onSelect) }
}

@Composable
internal fun IconSegmented(icons: List<ImageVector>, labels: List<String>, selected: Int, height: Dp = 36.dp, onSelect: (Int) -> Unit) {
    val palette = LocalPalette.current
    PanelSegmented(icons.size, selected, onSelect, height) { i, on ->
        Tooltip(labels[i], Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icons[i], labels[i],
                    tint = (if (on) palette.selectionForeground else palette.textDim).toComposeColor(),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun MenuStepper(
    value: String,
    less: String,
    more: String,
    modifier: Modifier = Modifier,
    canLess: Boolean = true,
    canMore: Boolean = true,
    onLess: () -> Unit,
    onMore: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    Row(
        modifier
            .height(36.dp)
            .clip(shape)
            .background(panelColors().well)
            .border(1.dp, palette.border.toComposeColor(), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperEnd(XnotesIcons.minus, less, canLess, onLess)
        Text(
            value,
            color = palette.text.toComposeColor(),
            fontSize = TextSize.bodyLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        StepperEnd(XnotesIcons.plus, more, canMore, onMore)
    }
}

@Composable
private fun StepperEnd(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Tooltip(label) {
        Box(
            Modifier.width(36.dp).fillMaxHeight().clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = (if (enabled) palette.textDim else palette.disabled).toComposeColor(), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun MenuTile(icon: ImageVector, label: String, selected: Boolean, size: Dp, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Tooltip(label) {
        Box(
            Modifier
                .size(size)
                .clip(MaterialTheme.shapes.small)
                .background(if (selected) palette.selectionBackground.toComposeColor() else Color.Transparent)
                .clickable(role = Role.RadioButton, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = (if (selected) palette.selectionForeground else palette.textDim).toComposeColor(),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
internal fun MenuAction(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        modifier
            .height(44.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(panelColors().card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s8, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
        Text(label, color = palette.text.toComposeColor(), fontSize = TextSize.body, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
