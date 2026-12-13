package com.xnotes.core.text

import com.xnotes.core.util.identityMap
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontFace
import kotlin.math.roundToInt

enum class ParaAlign(val id: String) {
    LEFT("left"),
    CENTER("center"),
    RIGHT("right"),
    JUSTIFY("justify");

    companion object {
        fun fromId(id: String?): ParaAlign = entries.firstOrNull { it.id == id } ?: LEFT
    }
}

enum class ListKind(val id: String) {
    NONE("none"),
    BULLET("bullet"),
    ORDERED("ordered"),
    CHECK("check");

    companion object {
        fun fromId(id: String?): ListKind = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class CalloutKind(val id: String, val title: String) {
    NOTE("note", "Note"),
    TIP("tip", "Tip"),
    IMPORTANT("important", "Important"),
    WARNING("warning", "Warning"),
    CAUTION("caution", "Caution");

    companion object {
        fun fromId(id: String?): CalloutKind? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

class FlowQuote(val kind: CalloutKind? = null)

data class CharStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false,
    val color: Rgba? = null,
    val highlight: Rgba? = null,
    val sizePt: Double? = null,
    val face: FontFace? = null,
    val math: Boolean = false,
    val mathDisplay: Boolean = false,
    val link: String? = null,
) {
    companion object {
        val DEFAULT = CharStyle()

        val DEFAULT_HIGHLIGHT = Rgba(255, 235, 59, 255)
    }
}

class Run(var text: String, var style: CharStyle = CharStyle.DEFAULT) {
    fun deepCopy(): Run = Run(text, style)
}

class Paragraph(
    val runs: MutableList<Run> = mutableListOf(),
    var align: ParaAlign = ParaAlign.LEFT,
    var indent: Int = 0,
    var list: ListKind = ListKind.NONE,
    var checked: Boolean = false,
    var codeLang: String? = null,
    var table: FlowTable? = null,
    var cellStart: Boolean = false,
    var headingLevel: Int = 0,
    var rule: Boolean = false,
    var breakBefore: Boolean = false,
    var breakToPage: Int? = null,
    var listStart: Int? = null,
    var quote: FlowQuote? = null,
) {
    var rev: Int = 0
        internal set

    internal fun touch() {
        rev++
    }

    val length: Int get() = runs.sumOf { it.text.length }

    fun plainText(): String = runs.joinToString("") { it.text }

    fun textSizePt(flow: TextFlow): Double =
        if (headingLevel > 0) headingSizePt(headingLevel, flow.defaultSizePt) else flow.defaultSizePt

    fun isDefaultStyle(): Boolean =
        align == ParaAlign.LEFT && indent == 0 && list == ListKind.NONE && !checked && codeLang == null &&
            table == null && headingLevel == 0 && !rule && !breakBefore && listStart == null && quote == null

    fun deepCopy(): Paragraph =
        Paragraph(
            runs.mapTo(mutableListOf()) { it.deepCopy() }, align, indent, list, checked, codeLang, table, cellStart, headingLevel,
            rule = rule, breakBefore = breakBefore, breakToPage = breakToPage, listStart = listStart, quote = quote,
        ).also { it.rev = rev }

    companion object {
        const val MAX_INDENT = 6
        const val MAX_HEADING = 6

        // A geometric run at about 1.125 a step, so every level is visibly its own and
        // h1 lands on twice the body size. The tail has to stay above 1.0: a heading
        // that measures the same as body text is only bold, which is not a level.
        private val HEADING_SCALE = doubleArrayOf(2.0, 1.75, 1.55, 1.4, 1.25, 1.1)

        val HEADING_STYLE = CharStyle(bold = true)

        fun headingSizePt(level: Int, baseSizePt: Double): Double =
            baseSizePt * HEADING_SCALE[(level - 1).coerceIn(HEADING_SCALE.indices)]
    }
}

data class FlowMargins(
    val leftMm: Double = DEFAULT_MM,
    val topMm: Double = DEFAULT_MM,
    val rightMm: Double = DEFAULT_MM,
    val bottomMm: Double = DEFAULT_MM,
) {
    companion object {
        const val DEFAULT_MM = 20.0
        const val MIN_MM = 0.0
        const val MAX_MM = 80.0
    }
}

data class FlowPos(val para: Int, val offset: Int) : Comparable<FlowPos> {
    override fun compareTo(other: FlowPos): Int =
        if (para != other.para) para.compareTo(other.para) else offset.compareTo(other.offset)

    companion object {
        val START = FlowPos(0, 0)
    }
}

data class FlowRange(val start: FlowPos, val end: FlowPos) {
    val collapsed: Boolean get() = start == end

    fun normalized(): FlowRange = if (start <= end) this else FlowRange(end, start)

    companion object {
        fun caret(pos: FlowPos): FlowRange = FlowRange(pos, pos)
    }
}

class TextFlow {
    val paragraphs: MutableList<Paragraph> = mutableListOf()
    var margins: FlowMargins = FlowMargins()
    var defaultFace: FontFace = FontFace.SANS
    var defaultSizePt: Double = DEFAULT_SIZE_PT

    var defaultColor: Rgba? = null

    var monoFace: FontFace = FontFace.MONO

    var rev: Int = 0
        internal set

    fun touch() {
        rev++
    }

    val isEmpty: Boolean
        get() = paragraphs.isEmpty() ||
            (paragraphs.size == 1 && paragraphs[0].length == 0 && paragraphs[0].isDefaultStyle())

    fun plainText(): String = paragraphs.joinToString("\n") { it.plainText() }

    fun globalOffset(pos: FlowPos): Int {
        var total = 0
        for (i in 0 until pos.para) total += paragraphs[i].length + 1
        return total + pos.offset
    }

    fun posAtGlobal(offset: Int): FlowPos {
        if (paragraphs.isEmpty()) return FlowPos.START
        var remaining = offset.coerceAtLeast(0)
        for (i in paragraphs.indices) {
            val len = paragraphs[i].length
            if (remaining <= len) return FlowPos(i, remaining)
            remaining -= len + 1
        }
        return FlowPos(paragraphs.size - 1, paragraphs.last().length)
    }

    fun reshapeAll() {
        paragraphs.forEach { it.touch() }
        touch()
    }

    fun endPos(): FlowPos =
        if (paragraphs.isEmpty()) FlowPos.START else FlowPos(paragraphs.size - 1, paragraphs.last().length)

    fun deepCopy(): TextFlow {
        val copy = TextFlow()
        val tables = identityMap<FlowTable, FlowTable>()
        paragraphs.mapTo(copy.paragraphs) { p ->
            p.deepCopy().also { c -> c.table = p.table?.let { t -> tables.getOrPut(t) { t.copy() } } }
        }
        copy.margins = margins
        copy.defaultFace = defaultFace
        copy.defaultSizePt = defaultSizePt
        copy.defaultColor = defaultColor
        copy.monoFace = monoFace
        copy.rev = rev
        return copy
    }

    companion object {
        const val DEFAULT_SIZE_PT = 12.0

        val DEFAULT_COLOR = Rgba(236, 236, 236, 255)
    }
}

data class FlowDefaults(
    val face: FontFace = FontFace.SANS,
    val monoFace: FontFace = FontFace.MONO,
    val sizePt: Double = TextFlow.DEFAULT_SIZE_PT,
    val color: Rgba? = null,
    val margins: FlowMargins = FlowMargins(),
) {
    val isEmpty: Boolean get() = this == FlowDefaults()

    fun applyTo(flow: TextFlow) {
        flow.defaultFace = face
        flow.monoFace = monoFace
        flow.defaultSizePt = sizePt
        flow.defaultColor = color
        flow.margins = margins
    }

    companion object {
        fun of(flow: TextFlow): FlowDefaults =
            FlowDefaults(flow.defaultFace, flow.monoFace, flow.defaultSizePt, flow.defaultColor, flow.margins)

        fun sizeForScreen(shortSideDp: Double): Double {
            if (!(shortSideDp > 0.0)) return TextFlow.DEFAULT_SIZE_PT
            val pt = TABLET_PT * TABLET_DP / shortSideDp
            return pt.roundToInt().toDouble().coerceIn(MIN_SCREEN_PT, MAX_SCREEN_PT)
        }

        // Chosen by eye on a Galaxy Tab S9 FE.
        private const val TABLET_DP = 823.0
        private const val TABLET_PT = 12.0
        private const val MIN_SCREEN_PT = 6.0
        private const val MAX_SCREEN_PT = 36.0
    }
}
