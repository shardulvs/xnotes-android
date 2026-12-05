package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** Whether the theme takes any colour from the accent: the light theme always does, Grayscale never. */
internal fun accentColours(prefs: Preferences): Boolean = prefs.uiAppearance == "light" || prefs.materialStyle != MaterialStyle.MONOCHROME

/** Whether the surfaces take a tint: not under Clean, which keeps them neutral. */
internal fun tintedSurfaces(prefs: Preferences): Boolean = accentColours(prefs) && prefs.materialStyle != MaterialStyle.RAINBOW

/**
 * The colour presets as swatches, each its accent over its surface, then one for a colour of your
 * own. The light theme takes only the accent, so its swatches show only that.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColourPresetsRow(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    val light = prefs.uiAppearance == "light"
    val enabled = accentColours(prefs)
    val selected = colourPresets.firstOrNull { it.accent == prefs.materialAccent && it.surface == prefs.materialSurface }
    var picking by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrefLabel(stringResource(R.string.pref_colour))
            Text(stringResource(selected?.name ?: R.string.material_custom), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp)
        }
        FlowRow(
            Modifier.selectableGroup().alpha(if (enabled) 1f else 0.4f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in colourPresets) {
                val name = stringResource(preset.name)
                Swatch(preset == selected, enabled, name, Modifier.drawBehind {
                    drawRect(preset.accent.toComposeColor())
                    val surface = preset.surface
                    if (!light && surface != null) {
                        drawPath(Path().apply { moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, surface.toComposeColor())
                    }
                }) { update(prefs.copy(materialAccent = preset.accent, materialSurface = preset.surface)) }
            }
            val custom = selected == null
            val accent = prefs.materialAccent.toComposeColor()
            val outline = palette.textDim.toComposeColor()
            Box {
                Swatch(custom, enabled, stringResource(R.string.material_custom_colour), Modifier.drawBehind {
                    if (custom) drawRect(accent)
                    else drawCircle(outline, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                }) { picking = true }
                if (!custom) {
                    Icon(XnotesIcons.plus, null, tint = outline, modifier = Modifier.align(Alignment.Center).size(16.dp))
                }
                if (picking) ColorPickerPopup(prefs.materialAccent, emptyList(), { picking = false }) { update(prefs.copy(materialAccent = it)) }
            }
        }
    }
}

/** One round swatch, [fill] drawn inside its circle, ringed in the accent while [selected]. */
@Composable
private fun Swatch(selected: Boolean, enabled: Boolean, label: String, fill: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .then(if (selected) Modifier.border(2.dp, palette.accent.toComposeColor(), CircleShape) else Modifier)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(5.dp)
            .clip(CircleShape)
            .then(fill),
    )
}

/** The surface colour: Auto takes the surfaces from the accent; a colour of your own tints them. */
@Composable
internal fun SurfaceColourField(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    val surface = prefs.materialSurface
    var picking by remember { mutableStateOf(false) }
    Box {
        PrefField(
            if (surface == null) stringResource(R.string.auto) else Rgba.toHex(surface).uppercase(),
            leading = surface?.let { c ->
                { Box(Modifier.size(16.dp).clip(CircleShape).background(c.toComposeColor()).border(1.dp, palette.border.toComposeColor(), CircleShape)) }
            },
        ) { close ->
            ChoiceMenuItem(surface == null, onClick = { close(); update(prefs.copy(materialSurface = null)) }) { fg -> Text(stringResource(R.string.auto), color = fg) }
            ChoiceMenuItem(surface != null, onClick = { close(); picking = true }) { fg -> Text(stringResource(R.string.pref_pick_colour), color = fg) }
        }
        if (picking) {
            ColorPickerPopup(surface ?: Preferences.DEFAULT_MATERIAL_SURFACE, emptyList(), { picking = false }) { update(prefs.copy(materialSurface = it)) }
        }
    }
}
