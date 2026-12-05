package com.xnotes.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.MaterialStyle
import com.xnotes.settings.Preferences

/*
 * What each Preferences page holds. A page is a list of groups, each a card of rows, so the pane
 * can draw it whole or pull single rows out for search.
 */

/** [c]'s cards, or null for a category whose settings still sit in the old column. */
@Composable
internal fun prefGroups(s: PrefsState, c: PrefCategory): List<PrefGroup>? = when (c) {
    PrefCategory.APPEARANCE -> appearanceGroups(s)
    else -> null
}

/** What the (i) beside a page's title says, for a page that has one. */
@Composable
internal fun pageInfo(c: PrefCategory): String? = null

/** What closes a page: "Reset this page", putting back the defaults of what it holds. */
@Composable
internal fun PageEnd(s: PrefsState, c: PrefCategory) {
    PrefResetPage { resetPage(s, c) }
}

/** A page a row opens. */
@Composable
internal fun SubPage(s: PrefsState, sub: PrefSub, onBack: () -> Unit) {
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
        else -> {}
    }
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
