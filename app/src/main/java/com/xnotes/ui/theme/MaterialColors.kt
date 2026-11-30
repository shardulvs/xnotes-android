package com.xnotes.ui.theme

import com.xnotes.core.model.Rgba
import com.xnotes.settings.MaterialStyle
import com.xnotes.vendor.materialcolor.dynamiccolor.ColorSpec.SpecVersion
import com.xnotes.vendor.materialcolor.dynamiccolor.DynamicScheme
import com.xnotes.vendor.materialcolor.dynamiccolor.DynamicScheme.Platform
import com.xnotes.vendor.materialcolor.hct.Hct
import com.xnotes.vendor.materialcolor.palettes.TonalPalette
import com.xnotes.vendor.materialcolor.scheme.SchemeTonalSpot
import com.xnotes.vendor.materialcolor.scheme.SchemeVibrant
import com.xnotes.vendor.materialcolor.scheme.SchemeExpressive
import com.xnotes.vendor.materialcolor.scheme.SchemeFruitSalad
import com.xnotes.vendor.materialcolor.scheme.SchemeRainbow
import com.xnotes.vendor.materialcolor.scheme.SchemeFidelity
import com.xnotes.vendor.materialcolor.scheme.SchemeNeutral
import com.xnotes.vendor.materialcolor.scheme.SchemeMonochrome
import com.xnotes.vendor.materialcolor.utils.ColorUtils
import java.util.Optional
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// Plain colour values keep generation and palette mapping JVM-testable.
data class MaterialColors(
    val primary: Rgba,
    val onPrimary: Rgba,
    val primaryContainer: Rgba,
    val onPrimaryContainer: Rgba,
    val inversePrimary: Rgba,
    val secondary: Rgba,
    val onSecondary: Rgba,
    val secondaryContainer: Rgba,
    val onSecondaryContainer: Rgba,
    val tertiary: Rgba,
    val onTertiary: Rgba,
    val tertiaryContainer: Rgba,
    val onTertiaryContainer: Rgba,
    val background: Rgba,
    val onBackground: Rgba,
    val surface: Rgba,
    val onSurface: Rgba,
    val surfaceVariant: Rgba,
    val onSurfaceVariant: Rgba,
    val surfaceTint: Rgba,
    val inverseSurface: Rgba,
    val inverseOnSurface: Rgba,
    val error: Rgba,
    val onError: Rgba,
    val errorContainer: Rgba,
    val onErrorContainer: Rgba,
    val outline: Rgba,
    val outlineVariant: Rgba,
    val scrim: Rgba,
    val surfaceBright: Rgba,
    val surfaceDim: Rgba,
    val surfaceContainerLowest: Rgba,
    val surfaceContainerLow: Rgba,
    val surfaceContainer: Rgba,
    val surfaceContainerHigh: Rgba,
    val surfaceContainerHighest: Rgba,
    val primaryFixed: Rgba,
    val primaryFixedDim: Rgba,
    val onPrimaryFixed: Rgba,
    val onPrimaryFixedVariant: Rgba,
    val secondaryFixed: Rgba,
    val secondaryFixedDim: Rgba,
    val onSecondaryFixed: Rgba,
    val onSecondaryFixedVariant: Rgba,
    val tertiaryFixed: Rgba,
    val tertiaryFixedDim: Rgba,
    val onTertiaryFixed: Rgba,
    val onTertiaryFixedVariant: Rgba,
) {
    /** Light surfaces carry no colour: every surface, outline and on-surface role turns grey at its own tone (system schemes). */
    fun withNeutralSurfaces(): MaterialColors {
        fun grey(c: Rgba) = Rgba.fromArgb(ColorUtils.argbFromLstar(ColorUtils.lstarFromArgb(c.copy(a = 255).toArgb())))
        return copy(
            background = grey(background),
            onBackground = grey(onBackground),
            surface = grey(surface),
            onSurface = grey(onSurface),
            surfaceVariant = grey(surfaceVariant),
            onSurfaceVariant = grey(onSurfaceVariant),
            inverseSurface = grey(inverseSurface),
            inverseOnSurface = grey(inverseOnSurface),
            outline = grey(outline),
            outlineVariant = grey(outlineVariant),
            surfaceBright = grey(surfaceBright),
            surfaceDim = grey(surfaceDim),
            surfaceContainerLowest = grey(surfaceContainerLowest),
            surfaceContainerLow = grey(surfaceContainerLow),
            surfaceContainer = grey(surfaceContainer),
            surfaceContainerHigh = grey(surfaceContainerHigh),
            surfaceContainerHighest = grey(surfaceContainerHighest),
        )
    }

    companion object {
        fun seeded(
            seed: Rgba,
            dark: Boolean,
            style: MaterialStyle = MaterialStyle.TONAL_SPOT,
            surfaceSeed: Rgba? = null,
            contrast: Double = 0.0,
        ): MaterialColors {
            val spec = SpecVersion.SPEC_2021
            val platform = Platform.PHONE
            fun generate(colour: Rgba): DynamicScheme {
                val hct = Hct.fromInt(colour.copy(a = 255).toArgb())
                return when (style) {
                    MaterialStyle.TONAL_SPOT -> SchemeTonalSpot(hct, dark, contrast, spec, platform)
                    MaterialStyle.VIBRANT -> SchemeVibrant(hct, dark, contrast, spec, platform)
                    MaterialStyle.FIDELITY -> SchemeFidelity(hct, dark, contrast, spec, platform)
                    MaterialStyle.EXPRESSIVE -> SchemeExpressive(hct, dark, contrast, spec, platform)
                    MaterialStyle.FRUIT_SALAD -> SchemeFruitSalad(hct, dark, contrast, spec, platform)
                    MaterialStyle.RAINBOW -> SchemeRainbow(hct, dark, contrast, spec, platform)
                    MaterialStyle.NEUTRAL -> SchemeNeutral(hct, dark, contrast, spec, platform)
                    MaterialStyle.MONOCHROME -> SchemeMonochrome(hct, dark, contrast, spec, platform)
                }
            }
            val accent = generate(seed)
            val surfaces = if (surfaceSeed == null) accent else generate(surfaceSeed)
            // Styles tint surfaces at a fixed chroma; never beyond the seed's own, so a grey stays grey, and light never.
            val lab = ColorUtils.labFromArgb((surfaceSeed ?: seed).copy(a = 255).toArgb())
            val maxChroma = if (dark) hypot(lab[1], lab[2]) else 0.0
            fun tamed(p: TonalPalette) = if (p.chroma <= maxChroma) p else TonalPalette.fromHueAndChroma(p.hue, maxChroma)
            // Accents likewise never outshine their seed, so a grey accent stays grey.
            val accentChroma = seedChroma(seed)
            fun calmed(p: TonalPalette) = if (p.chroma <= accentChroma) p else TonalPalette.fromHueAndChroma(p.hue, accentChroma)
            // Combine tonal palettes before Material resolves roles and foreground contrast.
            val scheme = DynamicScheme(
                accent.sourceColorHct, accent.variant, dark, contrast, platform, spec,
                calmed(accent.primaryPalette), calmed(accent.secondaryPalette), calmed(accent.tertiaryPalette),
                tamed(surfaces.neutralPalette), tamed(surfaces.neutralVariantPalette), Optional.of(accent.errorPalette),
            )
            val m = MaterialColors(
                primary = Rgba.fromArgb(scheme.primary),
                onPrimary = Rgba.fromArgb(scheme.onPrimary),
                primaryContainer = Rgba.fromArgb(scheme.primaryContainer),
                onPrimaryContainer = Rgba.fromArgb(scheme.onPrimaryContainer),
                inversePrimary = Rgba.fromArgb(scheme.inversePrimary),
                secondary = Rgba.fromArgb(scheme.secondary),
                onSecondary = Rgba.fromArgb(scheme.onSecondary),
                secondaryContainer = Rgba.fromArgb(scheme.secondaryContainer),
                onSecondaryContainer = Rgba.fromArgb(scheme.onSecondaryContainer),
                tertiary = Rgba.fromArgb(scheme.tertiary),
                onTertiary = Rgba.fromArgb(scheme.onTertiary),
                tertiaryContainer = Rgba.fromArgb(scheme.tertiaryContainer),
                onTertiaryContainer = Rgba.fromArgb(scheme.onTertiaryContainer),
                background = Rgba.fromArgb(scheme.background),
                onBackground = Rgba.fromArgb(scheme.onBackground),
                surface = Rgba.fromArgb(scheme.surface),
                onSurface = Rgba.fromArgb(scheme.onSurface),
                surfaceVariant = Rgba.fromArgb(scheme.surfaceVariant),
                onSurfaceVariant = Rgba.fromArgb(scheme.onSurfaceVariant),
                surfaceTint = Rgba.fromArgb(scheme.surfaceTint),
                inverseSurface = Rgba.fromArgb(scheme.inverseSurface),
                inverseOnSurface = Rgba.fromArgb(scheme.inverseOnSurface),
                error = Rgba.fromArgb(scheme.error),
                onError = Rgba.fromArgb(scheme.onError),
                errorContainer = Rgba.fromArgb(scheme.errorContainer),
                onErrorContainer = Rgba.fromArgb(scheme.onErrorContainer),
                outline = Rgba.fromArgb(scheme.outline),
                outlineVariant = Rgba.fromArgb(scheme.outlineVariant),
                scrim = Rgba.fromArgb(scheme.scrim),
                surfaceBright = Rgba.fromArgb(scheme.surfaceBright),
                surfaceDim = Rgba.fromArgb(scheme.surfaceDim),
                surfaceContainerLowest = Rgba.fromArgb(scheme.surfaceContainerLowest),
                surfaceContainerLow = Rgba.fromArgb(scheme.surfaceContainerLow),
                surfaceContainer = Rgba.fromArgb(scheme.surfaceContainer),
                surfaceContainerHigh = Rgba.fromArgb(scheme.surfaceContainerHigh),
                surfaceContainerHighest = Rgba.fromArgb(scheme.surfaceContainerHighest),
                primaryFixed = Rgba.fromArgb(scheme.primaryFixed),
                primaryFixedDim = Rgba.fromArgb(scheme.primaryFixedDim),
                onPrimaryFixed = Rgba.fromArgb(scheme.onPrimaryFixed),
                onPrimaryFixedVariant = Rgba.fromArgb(scheme.onPrimaryFixedVariant),
                secondaryFixed = Rgba.fromArgb(scheme.secondaryFixed),
                secondaryFixedDim = Rgba.fromArgb(scheme.secondaryFixedDim),
                onSecondaryFixed = Rgba.fromArgb(scheme.onSecondaryFixed),
                onSecondaryFixedVariant = Rgba.fromArgb(scheme.onSecondaryFixedVariant),
                tertiaryFixed = Rgba.fromArgb(scheme.tertiaryFixed),
                tertiaryFixedDim = Rgba.fromArgb(scheme.tertiaryFixedDim),
                onTertiaryFixed = Rgba.fromArgb(scheme.onTertiaryFixed),
                onTertiaryFixedVariant = Rgba.fromArgb(scheme.onTertiaryFixedVariant),
            )
            if (dark) return m
            // Light keeps the pick's own strength at a tone white text reads on; Grayscale and Muted stay restrained.
            if (style == MaterialStyle.MONOCHROME) return m
            val p = calmed(accent.primaryPalette)
            val chroma = if (style == MaterialStyle.NEUTRAL) p.chroma else max(p.chroma, accentChroma)
            val tone = min(Hct.fromInt(seed.copy(a = 255).toArgb()).tone, LIGHT_ACCENT_TONE - 18 * max(contrast, 0.0))
            val primary = Rgba.fromArgb(Hct.from(p.hue, chroma, tone).toInt())
            return m.copy(primary = primary, onPrimary = Rgba(255, 255, 255, 255), surfaceTint = primary)
        }

        /** The lightest tone a light accent may take: white on it still reads at 4.5:1. */
        private const val LIGHT_ACCENT_TONE = 48.0

        /** How colourful [c] is in HCT; a grey's HCT hue is rounding noise, so it counts as none. */
        private fun seedChroma(c: Rgba): Double {
            val argb = c.copy(a = 255).toArgb()
            val lab = ColorUtils.labFromArgb(argb)
            return if (hypot(lab[1], lab[2]) < 1.0) 0.0 else Hct.fromInt(argb).chroma
        }
    }
}
