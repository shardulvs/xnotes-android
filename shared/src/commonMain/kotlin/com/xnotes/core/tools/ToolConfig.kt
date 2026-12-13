package com.xnotes.core.tools

import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapeMode
import com.xnotes.core.model.TapePattern
import com.xnotes.core.stroke.Stabilizer
import com.xnotes.core.stroke.StrokeEngine
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

enum class EraseMode(val id: String) {
    STROKE("stroke"),
    AREA("area");

    companion object {
        fun fromId(id: String?): EraseMode = entries.firstOrNull { it.id == id } ?: STROKE
    }
}

enum class MarkupMode(val id: String, val type: com.xnotes.core.model.MarkupType?) {
    SELECT("select", null),
    HIGHLIGHT("highlight", com.xnotes.core.model.MarkupType.HIGHLIGHT),
    UNDERLINE("underline", com.xnotes.core.model.MarkupType.UNDERLINE),
    STRIKEOUT("strikeout", com.xnotes.core.model.MarkupType.STRIKEOUT),
    SQUIGGLY("squiggly", com.xnotes.core.model.MarkupType.SQUIGGLY);

    companion object {
        fun fromId(id: String?): MarkupMode = entries.firstOrNull { it.id == id } ?: HIGHLIGHT
    }
}

data class ToolConfig(
    val baseWidth: Double = 3.0,
    val pressureEnabled: Boolean = true,
    val pressureMinFactor: Double = 0.35,
    val directionStrength: Double = 0.0,
    val rgba: Rgba = InkPalette.DEFAULT,
    // New fields go *after* `rgba` so the positional constructor stays stable.
    val speedStrength: Double = 0.0,
    val taperEnabled: Boolean = false,
    val neon: Boolean = false,
    val neonStrength: Double = 0.6,
    val dashLength: Double = 10.0,
    val dashGap: Double = 8.0,
    val eraseMode: EraseMode = EraseMode.STROKE,
    val switchBackAfterErase: Boolean = false,
    val switchBackAfterSelect: Boolean = false,
    val straightLine: Boolean = false,
    val scale: Boolean = true,
    val highlighterAlpha: Double = 0.35,
    val colorOverride: Rgba? = null,
    val taperMinFactor: Double = 0.0,
    val highlighterInverse: Boolean = false,
    val markupMode: MarkupMode = MarkupMode.HIGHLIGHT,
    val markupIntensity: Double = DEFAULT_MARKUP_INTENSITY,
    val eraseMarkups: Boolean = true,
    val scribbleErase: Boolean = false,
    val tapeMode: TapeMode = TapeMode.STRAIGHT,
    val tapePattern: TapePattern = TapePattern.SOLID,
    val speedSmoothing: Double = StrokeEngine.DEFAULT_SPEED_SMOOTHING,
    val speedTop: Double = StrokeEngine.SPEED_HI,
    val stabilize: Boolean = false,
    val stabilizeTrail: Double = Stabilizer.DEFAULT_TRAIL,
    val stabilizeCrossover: Double = Stabilizer.DEFAULT_CROSSOVER,
    val opacityEnabled: Boolean = false,
    val opacity: Double = 0.5,
) {
    companion object {
        const val DEFAULT_MARKUP_INTENSITY = 0.9
        const val MARKUP_INTENSITY_MIN = 0.1
        const val OPACITY_MIN = 0.1
    }
}

object ToolDefaults {
    const val DEFAULT_TAPER_TIP = 0.50

    const val LEGACY_TAPER_TIP = 0.30

    fun configFor(tool: Tool): ToolConfig = when (tool) {
        Tool.PEN -> ToolConfig(baseWidth = 3.0, pressureEnabled = true, pressureMinFactor = 0.35, directionStrength = 0.0)
        // Dashed pen: uniform-width (pressure off), so its dashes stay even; dash/gap set the rhythm.
        Tool.DASHED -> ToolConfig(baseWidth = 3.0, pressureEnabled = false, pressureMinFactor = 1.0, directionStrength = 0.0, dashLength = 10.0, dashGap = 8.0)
        Tool.CALLIGRAPHY -> ToolConfig(baseWidth = 6.0, pressureEnabled = true, pressureMinFactor = 0.40, directionStrength = 0.60)
        Tool.SPEED -> ToolConfig(baseWidth = 4.0, pressureEnabled = true, pressureMinFactor = 0.35, directionStrength = 0.0, speedStrength = 0.8)
        Tool.TAPER -> ToolConfig(baseWidth = 4.0, pressureEnabled = true, pressureMinFactor = 0.45, directionStrength = 0.0, taperEnabled = true, taperMinFactor = DEFAULT_TAPER_TIP)
        Tool.HIGHLIGHTER -> ToolConfig(baseWidth = 16.0, pressureEnabled = false, pressureMinFactor = 1.0, directionStrength = 0.0, highlighterAlpha = 0.90)
        Tool.ERASER -> ToolConfig(baseWidth = 24.0, pressureEnabled = false, pressureMinFactor = 1.0, directionStrength = 0.0)
        Tool.LASSO -> ToolConfig(baseWidth = 2.0, pressureEnabled = false, pressureMinFactor = 1.0, directionStrength = 0.0)
        Tool.TAPE -> ToolConfig(
            baseWidth = TapeItem.DEFAULT_WIDTH, pressureEnabled = false, pressureMinFactor = 1.0, directionStrength = 0.0,
            tapePattern = TapePattern.STRIPES,
        )
        else -> ToolConfig()
    }

    val persistedTools = listOf(Tool.PEN, Tool.DASHED, Tool.CALLIGRAPHY, Tool.SPEED, Tool.TAPER, Tool.HIGHLIGHTER, Tool.ERASER, Tool.SELECT, Tool.LASSO, Tool.MARKUP, Tool.TAPE, Tool.INSERT_SPACE)
}

object ToolConversions {
    fun sensitivityToMinFactor(sensitivity: Double): Double =
        1.0 - (sensitivity.coerceIn(0.0, 100.0) / 100.0) * 0.9

    fun minFactorToSensitivity(m: Double): Double = (1.0 - m) / 0.9 * 100.0

    fun multiplierToDirectionStrength(multiplier: Double): Double =
        ((multiplier - 1.0) / (multiplier + 1.0)).coerceIn(0.0, 0.95)

    fun directionStrengthToMultiplier(ds: Double): Double = (1.0 + ds) / (1.0 - ds)

    fun speedToStrength(speed: Double): Double = speed.coerceIn(0.0, 100.0) / 100.0 * 0.92

    fun strengthToSpeed(s: Double): Double = (s / 0.92) * 100.0

    fun smoothingToBlur(smoothing: Double): Double = smoothing.coerceIn(0.0, 100.0) / 100.0

    fun blurToSmoothing(b: Double): Double = (b * 100.0).coerceIn(0.0, 100.0)

    fun topSpeedToDpPerMs(top: Double): Double = StrokeEngine.SPEED_HI * 3.0.pow((top.coerceIn(0.0, 100.0) - 50.0) / 50.0)

    fun dpPerMsToTopSpeed(v: Double): Double =
        if (v > 0.0) (50.0 + 50.0 * ln(v / StrokeEngine.SPEED_HI) / ln(3.0)).coerceIn(0.0, 100.0) else 0.0

    fun strengthToTrail(strength: Double): Double = strength.coerceIn(0.0, 100.0) * TRAIL_PER_STRENGTH

    fun trailToStrength(trail: Double): Double = (trail / TRAIL_PER_STRENGTH).coerceIn(0.0, 100.0)

    fun crossoverToDpPerS(crossover: Double): Double =
        Stabilizer.DEFAULT_CROSSOVER * 3.0.pow((crossover.coerceIn(0.0, 100.0) - 50.0) / 50.0)

    fun dpPerSToCrossover(v: Double): Double =
        if (v > 0.0) (50.0 + 50.0 * ln(v / Stabilizer.DEFAULT_CROSSOVER) / ln(3.0)).coerceIn(0.0, 100.0) else 0.0

    private const val TRAIL_PER_STRENGTH = 0.24

    fun intensityToNeonStrength(intensity: Double): Double = intensity.coerceIn(0.0, 100.0) / 100.0

    fun neonStrengthToIntensity(s: Double): Double = s * 100.0

    fun intensityToHighlighterAlpha(intensity: Double): Double = intensity.coerceIn(10.0, 100.0) / 100.0

    fun highlighterAlphaToIntensity(a: Double): Double = a * 100.0

    fun percentToOpacity(percent: Double): Double = percent.roundToInt().coerceIn(10, 100) / 100.0

    fun opacityToPercent(o: Double): Double = o * 100.0

    fun widthRange(tool: Tool): ClosedFloatingPointRange<Double> = when (tool) {
        Tool.HIGHLIGHTER -> 4.0..120.0
        Tool.ERASER -> 1.0..80.0
        Tool.TAPE -> TapeItem.MIN_WIDTH..TapeItem.MAX_WIDTH
        else -> 1.0..20.0
    }

    const val WIDTH_STEP = 1.0

    fun snapWidth(tool: Tool, value: Double): Double {
        val range = widthRange(tool)
        return ((value / WIDTH_STEP).roundToInt() * WIDTH_STEP).coerceIn(range.start, range.endInclusive)
    }
}
