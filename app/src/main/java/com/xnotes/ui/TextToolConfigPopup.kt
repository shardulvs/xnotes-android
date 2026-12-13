package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.pal.FontFace
import com.xnotes.core.text.FlowDefaults
import com.xnotes.core.text.FlowMargins
import com.xnotes.platform.FontCatalog
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.roundToInt
import com.xnotes.ui.theme.Space
import com.xnotes.ui.theme.TextSize

@Composable
internal fun TextToolConfigPopup(editor: Editor, onDismiss: () -> Unit) {
    var config by remember { mutableStateOf(editor.flowConfigValue()) }
    // The new-note row shows once the config differs from the saved default and stays for the session.
    var showNewNoteRow by remember { mutableStateOf(editor.flowConfigValue() != editor.newNoteFlow) }

    fun apply(next: FlowDefaults) {
        config = next
        editor.setFlowConfig(next)
        if (next != editor.newNoteFlow) showNewNoteRow = true
    }

    ToolMenu(
        stringResource(R.string.tool_text), onDismiss,
        action = { PanelChip(stringResource(R.string.reset)) { apply(editor.factoryFlow) } },
    ) {
        MenuCard(buildList<MenuGroup> {
            add { MenuRow(stringResource(R.string.font)) { FaceDropdown(config.face) { apply(config.copy(face = it)) } } }
            add { MenuRow(stringResource(R.string.mono_font)) { FaceDropdown(config.monoFace, monoOnly = true) { apply(config.copy(monoFace = it)) } } }
            add {
                MenuRow(stringResource(R.string.size_pt)) {
                    SpinField(config.sizePt, min = 6.0, max = 96.0, Modifier.width(116.dp)) { apply(config.copy(sizePt = it)) }
                }
            }
            add {
                MenuRow(stringResource(R.string.colour)) {
                    ColorOrNone(stringResource(R.string.auto), config.color, editor.flowDefaultColor(), onChange = { apply(config.copy(color = it)) }) { d, p ->
                        ColorPickerPopup(config.color ?: editor.flowDefaultColor(), editor.recentColors, d, p)
                    }
                }
            }
        })
        PanelCard(padding = PaddingValues(start = Space.s12, top = Space.s12, end = Space.s12, bottom = Space.s16)) {
            PanelCaption(stringResource(R.string.margins_mm))
            val m = config.margins
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
                MarginField(stringResource(R.string.edge_left), m.leftMm, Modifier.weight(1f)) { apply(config.copy(margins = m.copy(leftMm = it))) }
                MarginField(stringResource(R.string.edge_right), m.rightMm, Modifier.weight(1f)) { apply(config.copy(margins = m.copy(rightMm = it))) }
            }
            Spacer(Modifier.height(Space.s12))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
                MarginField(stringResource(R.string.edge_top), m.topMm, Modifier.weight(1f)) { apply(config.copy(margins = m.copy(topMm = it))) }
                MarginField(stringResource(R.string.edge_bottom), m.bottomMm, Modifier.weight(1f)) { apply(config.copy(margins = m.copy(bottomMm = it))) }
            }
        }
        if (showNewNoteRow && config != editor.factoryFlow) {
            MenuCard(buildList<MenuGroup> {
                add {
                    MenuSwitch(
                        stringResource(R.string.default_for_new_notes),
                        checked = editor.newNoteFlow != editor.factoryFlow && config == editor.newNoteFlow,
                    ) { on -> editor.saveNewNoteFlow(if (on) config else editor.factoryFlow) }
                }
            })
        }
        // App preferences, not document defaults: Reset and the new-note switch skip them.
        MenuCard(buildList<MenuGroup> {
            add { MenuSwitch(stringResource(R.string.markdown_shortcuts), editor.markdownInput) { editor.setMarkdownInputPref(it) } }
            add { MenuSwitch(stringResource(R.string.slash_commands), editor.slashCommands) { editor.setSlashCommandsPref(it) } }
        })
    }
}

@Composable
internal fun FaceDropdown(current: FontFace, monoOnly: Boolean = false, onPick: (FontFace) -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .width(150.dp)
                .height(36.dp)
                .clip(shape)
                .background(palette.bg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), shape)
                .clickable(role = Role.DropdownList) { open = true }
                .padding(start = Space.s12, end = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                fontLabel(current),
                color = palette.text.toComposeColor(),
                style = TextStyle(fontFamily = current.toComposeFamily(), fontSize = TextSize.body),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(XnotesIcons.chevronDown, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            FontMenuItems(current = current, monoOnly = monoOnly) {
                if (it != null) onPick(it)
                open = false
            }
        }
    }
}

@Composable
private fun MarginField(label: String, mm: Double, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    Column(modifier) {
        Text(
            label,
            color = LocalPalette.current.textDim.toComposeColor().copy(alpha = 0.8f),
            fontSize = TextSize.label,
            maxLines = 1,
            modifier = Modifier.padding(start = Space.s4, bottom = Space.s4),
        )
        SpinField(mm, FlowMargins.MIN_MM, FlowMargins.MAX_MM, Modifier.fillMaxWidth(), onChange)
    }
}

@Composable
internal fun SpinField(value: Double, min: Double, max: Double, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    MenuStepper(
        value.roundToInt().toString(), stringResource(R.string.decrease), stringResource(R.string.increase), modifier,
        canLess = value > min, canMore = value < max,
        onLess = { onChange((value - 1.0).coerceIn(min, max)) }, onMore = { onChange((value + 1.0).coerceIn(min, max)) },
    )
}
