package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.settings.MaterialStyle
import com.xnotes.settings.Preferences
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

private data class ColourPreset(@param:StringRes val name: Int, val accent: Rgba, val surface: Rgba? = null)
private fun rgb(value: Int) = Rgba.fromArgb(value or (0xff shl 24))

// Row one wears the launcher icons' colours, Cobalt aside; then Base2Tone D3 accents and B3 surfaces (assets/licenses/base2tone.txt).
private val colourPresets = listOf(
    ColourPreset(R.string.material_bubblegum, Preferences.DEFAULT_MATERIAL_ACCENT, Preferences.DEFAULT_MATERIAL_SURFACE),
    ColourPreset(R.string.material_cobalt, rgb(0x2f6fe4), rgb(0x1b275f)),
    ColourPreset(R.string.material_lime, rgb(0xc8f55a), rgb(0x7a5cff)),
    ColourPreset(R.string.material_aqua, rgb(0x7df4ea), rgb(0x2fa6b3)),
    ColourPreset(R.string.material_morning, rgb(0x9a7c42), rgb(0x3d75e6)),
    ColourPreset(R.string.material_evening, rgb(0xffa142), rgb(0x9a86fd)),
    ColourPreset(R.string.material_sea, rgb(0x0db57d), rgb(0x57718e)),
    ColourPreset(R.string.material_forest, rgb(0xb1c44f), rgb(0x687d68)),
    ColourPreset(R.string.material_earth, rgb(0xcda956), rgb(0x88786d)),
    ColourPreset(R.string.material_lavender, rgb(0xca80ff), rgb(0xa286fd)),
    ColourPreset(R.string.material_lake, rgb(0xc4b031), rgb(0x499fbc)),
    ColourPreset(R.string.material_desert, rgb(0xe58748), rgb(0x957e50)),
)

@Composable
internal fun MaterialColourPicker(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    // The light theme takes the accent as picked, whatever the style, over surfaces that are always neutral.
    val light = prefs.uiAppearance == "light" || prefs.uiAppearance == "aurora_light"
    val coloured = light || prefs.materialStyle != MaterialStyle.MONOCHROME
    val tinted = coloured && prefs.materialStyle != MaterialStyle.RAINBOW
    val selected = colourPresets.firstOrNull { it.accent == prefs.materialAccent && it.surface == prefs.materialSurface }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.material_colour_presets), color = palette.text.toComposeColor(), fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(stringResource(selected?.name ?: R.string.material_custom), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when { maxWidth >= 480.dp -> 4; maxWidth >= 360.dp -> 3; else -> 2 }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                colourPresets.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { preset ->
                            PresetChoice(preset, preset == selected, coloured, showSurface = !light, Modifier.weight(1f)) {
                                update(prefs.copy(materialAccent = preset.accent, materialSurface = preset.surface))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        CustomColourField(stringResource(R.string.pref_accent_colour), prefs.materialAccent, coloured, Modifier.fillMaxWidth()) {
            update(prefs.copy(materialAccent = it))
        }
        if (!light) {
            // Auto takes the surfaces from the accent.
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.material_surface_colour), color = palette.text.toComposeColor(), fontSize = 13.sp, modifier = Modifier.weight(1f))
                ColorOrNone(stringResource(R.string.auto), prefs.materialSurface, Preferences.DEFAULT_MATERIAL_SURFACE, { update(prefs.copy(materialSurface = it)) }) { dismiss, pick ->
                    ColorPickerPopup(prefs.materialSurface ?: Preferences.DEFAULT_MATERIAL_SURFACE, emptyList(), dismiss, pick)
                }
            }
            if (!tinted && prefs.materialSurface != null) {
                Text(stringResource(R.string.material_untinted_surfaces), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PresetChoice(preset: ColourPreset, selected: Boolean, enabled: Boolean, showSurface: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    val foreground = if (selected) palette.selectionForeground else palette.text
    Column(
        modifier.alpha(if (enabled) 1f else 0.4f).clip(shape)
            .background((if (selected) palette.selectionBackground else palette.surface).toComposeColor())
            .border(1.dp, (if (selected) palette.accent else palette.border).toComposeColor(), shape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(16.dp).clip(MaterialTheme.shapes.extraSmall), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.weight(1f).height(16.dp).background(preset.accent.toComposeColor()))
            if (showSurface) preset.surface?.let { Box(Modifier.weight(1f).height(16.dp).background(it.toComposeColor())) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(preset.name), color = foreground.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (selected) Icon(XnotesIcons.check, null, tint = foreground.toComposeColor(), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun CustomColourField(
    label: String, colour: Rgba, enabled: Boolean, modifier: Modifier, compact: Boolean = false, onPick: (Rgba) -> Unit,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clip(shape)
                .background(palette.surface.toComposeColor()).border(1.dp, palette.border.toComposeColor(), shape)
                .clickable(enabled = enabled, role = Role.Button) { open = true }
                .heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(if (compact) 20.dp else 24.dp).clip(MaterialTheme.shapes.extraSmall).background(colour.toComposeColor()))
            if (compact) {
                Text(label, color = palette.text.toComposeColor(), fontSize = 12.sp, modifier = Modifier.weight(1f))
            } else {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, color = palette.text.toComposeColor(), fontSize = 12.sp)
                    Text(
                        Rgba.toHex(colour).uppercase(),
                        color = palette.textDim.toComposeColor(), fontSize = 12.sp,
                    )
                }
            }
            Icon(XnotesIcons.palette, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
        }
        if (open && enabled) ColorPickerPopup(colour, emptyList(), { open = false }, onPick)
    }
}
