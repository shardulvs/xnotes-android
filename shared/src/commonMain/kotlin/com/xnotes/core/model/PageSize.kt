package com.xnotes.core.model

enum class Orientation {
    PORTRAIT,
    LANDSCAPE;

    fun toName(): String = if (this == LANDSCAPE) "landscape" else "portrait"

    companion object {
        fun fromName(name: String?): Orientation =
            if (name?.equals("landscape", ignoreCase = true) == true) LANDSCAPE else PORTRAIT
    }
}

enum class PageSize(val displayName: String, val shortMm: Double, val longMm: Double) {
    CUSTOM("Custom", 210.0, 297.0),
    A4("A4", 210.0, 297.0),
    A5("A5", 148.0, 210.0),
    LETTER("Letter", 215.9, 279.4),
    LEGAL("Legal", 215.9, 355.6),
    SLIDE_16_9("Slide 16:9", 190.5, 338.7),
    SLIDE_4_3("Slide 4:3", 190.5, 254.0);

    fun pixels(orientation: Orientation, dpi: Int): Pair<Double, Double> {
        val shortPx = mmToPx(shortMm, dpi)
        val longPx = mmToPx(longMm, dpi)
        return if (orientation == Orientation.PORTRAIT) shortPx to longPx else longPx to shortPx
    }

    companion object {
        const val DEFAULT_DPI = 150

        const val CUSTOM_MIN_MM = 10.0
        const val CUSTOM_MAX_MM = 2000.0

        fun mmToPx(mm: Double, dpi: Int): Double = mm / 25.4 * dpi
        fun pxToMm(px: Double, dpi: Int): Double = px / dpi * 25.4

        fun fromName(name: String?): PageSize =
            entries.firstOrNull {
                it.displayName.equals(name, ignoreCase = true) || it.name.equals(name, ignoreCase = true)
            } ?: A4
    }
}

data class PageSizeChoice(
    val size: PageSize,
    val orientation: Orientation = Orientation.PORTRAIT,
    val customWidthMm: Double = PageSize.A4.shortMm,
    val customHeightMm: Double = PageSize.A4.longMm,
) {
    fun pixels(dpi: Int): Pair<Double, Double> =
        if (size == PageSize.CUSTOM) {
            PageSize.mmToPx(customWidthMm, dpi) to PageSize.mmToPx(customHeightMm, dpi)
        } else {
            size.pixels(orientation, dpi)
        }

    companion object {
        private const val MATCH_MM = 0.5

        fun of(w: Double, h: Double, dpi: Int): PageSizeChoice {
            val wMm = PageSize.pxToMm(w, dpi)
            val hMm = PageSize.pxToMm(h, dpi)
            val orientation = if (wMm > hMm) Orientation.LANDSCAPE else Orientation.PORTRAIT
            val short = minOf(wMm, hMm)
            val long = maxOf(wMm, hMm)
            val named = PageSize.entries.firstOrNull {
                it != PageSize.CUSTOM && kotlin.math.abs(it.shortMm - short) <= MATCH_MM && kotlin.math.abs(it.longMm - long) <= MATCH_MM
            }
            return named?.let { PageSizeChoice(it, orientation) } ?: PageSizeChoice(PageSize.CUSTOM, orientation, wMm, hMm)
        }
    }
}
