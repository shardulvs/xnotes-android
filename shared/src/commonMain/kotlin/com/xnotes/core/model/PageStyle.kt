package com.xnotes.core.model

enum class PagePattern(val id: String) {
    NONE("none"),
    LINES("lines"),
    DOTS("dots"),
    GRID("grid");

    companion object {
        fun fromId(id: String?): PagePattern? = entries.firstOrNull { it.id == id }
    }
}

object PageTemplates {
    const val NONE = "none"
    val BUILT_IN = setOf(PagePattern.LINES.id, PagePattern.DOTS.id, PagePattern.GRID.id)

    fun isBuiltIn(key: String?) = key != null && key in BUILT_IN
}

data class TemplateSettings(
    val patternColor: Rgba? = null,
    val spacing: Double? = null,
    val accentColor: Rgba? = null,
    val params: Map<String, Double>? = null,
    val colors: Map<String, Rgba>? = null,
) {
    val isEmpty: Boolean
        get() = patternColor == null && spacing == null && accentColor == null && params.isNullOrEmpty() && colors.isNullOrEmpty()
}

data class PageStyle(
    val pageColor: Rgba? = null,
    val template: String? = null,
    val patternColor: Rgba? = null,
    val spacing: Double? = null,
    val accentColor: Rgba? = null,
    val params: Map<String, Double>? = null,
    val colors: Map<String, Rgba>? = null,
) {
    val settings: TemplateSettings
        get() = TemplateSettings(patternColor, spacing, accentColor, params, colors)

    fun withSettings(s: TemplateSettings) =
        copy(patternColor = s.patternColor, spacing = s.spacing, accentColor = s.accentColor, params = s.params, colors = s.colors)

    fun withTemplate(key: String?, inherited: String): PageStyle =
        if ((template ?: inherited) == (key ?: inherited)) copy(template = key) else copy(template = key).withSettings(TemplateSettings())

    val isEmpty: Boolean
        get() = pageColor == null && template == null && patternColor == null && spacing == null &&
            accentColor == null && params.isNullOrEmpty() && colors.isNullOrEmpty()

    companion object {
        const val DEFAULT_SPACING = 64.0 // content px (~10.8 mm at 150 dpi)
        const val MIN_SPACING = 16.0
        const val MAX_SPACING = 200.0
        val DEFAULT_PATTERN_COLOR = Rgba(150, 150, 150, 128) // grey at 50% opacity by default
        val DEFAULT_ACCENT_COLOR = Rgba(214, 72, 72, 150)

        const val LINE_THICKNESS = 1.5
        const val DOT_RADIUS = 2.0
    }
}

// Shared by the live canvas ([CanvasState]) and PDF export so both honour the same hierarchy, and so
// each resolves against the document actually being drawn/exported (not necessarily the open one).

fun Page.resolvedPageColor(doc: Document, global: Rgba?): Rgba? =
    style.pageColor ?: doc.style.pageColor ?: global

fun Page.resolvedTemplate(doc: Document): String =
    style.template ?: doc.style.template ?: PageTemplates.NONE

private fun Page.settingLevels(doc: Document): List<PageStyle> =
    if ((doc.style.template ?: PageTemplates.NONE) == resolvedTemplate(doc)) listOf(style, doc.style) else listOf(style)

fun Page.resolvedPatternColor(doc: Document): Rgba =
    settingLevels(doc).firstNotNullOfOrNull { it.patternColor } ?: PageStyle.DEFAULT_PATTERN_COLOR

fun Page.resolvedAccentColor(doc: Document): Rgba =
    settingLevels(doc).firstNotNullOfOrNull { it.accentColor } ?: PageStyle.DEFAULT_ACCENT_COLOR

fun Page.resolvedSpacing(doc: Document): Double? = settingLevels(doc).firstNotNullOfOrNull { it.spacing }

fun Page.resolvedParams(doc: Document): Map<String, Double> {
    val out = HashMap<String, Double>()
    for (s in settingLevels(doc).asReversed()) s.params?.let { out.putAll(it) }
    return out
}

fun Page.resolvedColors(doc: Document): Map<String, Rgba> {
    val out = HashMap<String, Rgba>()
    for (s in settingLevels(doc).asReversed()) s.colors?.let { out.putAll(it) }
    return out
}

fun Document.keepBorrowedTemplateSettings() {
    val noteKey = style.template ?: PageTemplates.NONE
    for (page in pages) {
        val key = page.style.template ?: continue
        if (key == PageTemplates.NONE || key == noteKey) continue
        var s = page.style
        if (s.patternColor == null) s = s.copy(patternColor = style.patternColor)
        if (s.accentColor == null) s = s.copy(accentColor = style.accentColor)
        if (style.template == null || (PageTemplates.isBuiltIn(key) && PageTemplates.isBuiltIn(noteKey))) {
            if (s.spacing == null) s = s.copy(spacing = style.spacing)
            style.params?.let { s = s.copy(params = it + (s.params ?: emptyMap())) }
            style.colors?.let { s = s.copy(colors = it + (s.colors ?: emptyMap())) }
        }
        page.style = s
    }
}
