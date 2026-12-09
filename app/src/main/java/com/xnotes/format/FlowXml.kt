package com.xnotes.format

import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontFace
import com.xnotes.core.text.CalloutKind
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowMargins
import com.xnotes.core.text.FlowQuote
import com.xnotes.core.text.FlowTable
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TableBlock
import com.xnotes.core.text.TableBorders
import com.xnotes.core.text.TableStyle
import com.xnotes.core.text.TextFlow
import com.xnotes.core.text.normalizeTables
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.roundToInt
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * Reads/writes the flow as `flow.xml` inside the `.xnote` bundle, speaking the
 * ODF text vocabulary (text:p / text:span / text:list, fo:* style properties in
 * automatic styles) so the dialect is interchange-friendly; xnotes-specific
 * facts an ODF reader has no slot for (list kind, checkbox state, code language,
 * indent level, flow margins/defaults) ride `xnotes:*` foreign attributes, which
 * conformant readers ignore. Writing is a hand-rolled deterministic serializer;
 * reading is DOM-based and forgiving (unknown elements/attributes are skipped,
 * malformed XML loads as an empty flow). Colours serialize as #rrggbb (the flow
 * only holds opaque colours). Spaces and tabs are ODF-encoded (text:s /
 * text:tab) so code indentation survives whitespace-collapsing readers.
 * Tables are ODF tables (table:table-column widths as rel-column-width
 * styles, a table:table-header-rows row when the header is on, text:p cells);
 * their look rides xnotes:* attributes on table:table.
 */
object FlowXml {
    const val ENTRY_NAME = "flow.xml"

    // --- write ---

    fun write(flow: TextFlow): ByteArray =
        StringBuilder().also { writeTo(flow, it) }.toString().toByteArray(Charsets.UTF_8)

    /** Stream [flow] as ODF `flow.xml` directly into [out] without materializing a whole-document buffer. */
    fun writeTo(flow: TextFlow, out: Appendable) {
        val charStyles = LinkedHashMap<CharStyle, String>()
        val paraStyles = LinkedHashMap<ParaProps, String>()
        for (para in flow.paragraphs) {
            val props = ParaProps.of(para)
            if (props != ParaProps.PLAIN) paraStyles.getOrPut(props) { "P${paraStyles.size + 1}" }
            for (run in para.runs) {
                val style = writtenStyle(flow, para, run.style)
                if (style != CharStyle.DEFAULT) {
                    charStyles.getOrPut(style) { "T${charStyles.size + 1}" }
                }
            }
        }

        val tables = CellIndex(flow.paragraphs).tables
        val quotes = quoteIds(flow.paragraphs)

        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<office:document-content")
        out.append(" xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\"")
        out.append(" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\"")
        if (tables.isNotEmpty()) out.append(" xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\"")
        if (flow.paragraphs.any { p -> p.runs.any { it.style.link != null } }) out.append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
        out.append(" xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\"")
        out.append(" xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\"")
        out.append(" xmlns:xnotes=\"urn:xnotes:flow:1.0\"")
        out.append(" office:version=\"1.2\"")
        out.append(" xnotes:margin-left-mm=\"${flow.margins.leftMm}\"")
        out.append(" xnotes:margin-top-mm=\"${flow.margins.topMm}\"")
        out.append(" xnotes:margin-right-mm=\"${flow.margins.rightMm}\"")
        out.append(" xnotes:margin-bottom-mm=\"${flow.margins.bottomMm}\"")
        out.append(" xnotes:default-face=\"${escapeAttr(flow.defaultFace.id)}\"")
        out.append(" xnotes:default-size-pt=\"${flow.defaultSizePt}\"")
        flow.defaultColor?.let { out.append(" xnotes:default-color=\"${hex(it)}\"") }
        if (flow.monoFace != FontFace.MONO) out.append(" xnotes:mono-face=\"${escapeAttr(flow.monoFace.id)}\"")
        out.append(">\n")

        out.append(" <office:automatic-styles>\n")
        for ((style, name) in charStyles) out.appendTextStyle(name, style)
        for ((props, name) in paraStyles) out.appendParaStyle(name, props)
        for (b in tables) out.appendTableStyles(b)
        out.append(" </office:automatic-styles>\n")

        out.append(" <office:body>\n  <office:text>\n")
        var i = 0
        val paras = flow.paragraphs
        var nextTable = 0
        while (i < paras.size) {
            val block = tables.getOrNull(nextTable)?.takeIf { it.first == i }
            if (block != null) {
                out.appendTable(flow, block, paras, paraStyles, charStyles, quotes)
                nextTable++
                i = block.last + 1
                continue
            }
            val kind = paras[i].list
            if (kind == ListKind.NONE) {
                out.appendParagraph(flow, paras[i], paraStyles, charStyles, "   ", quotes)
                i++
            } else {
                out.append("   <text:list xnotes:list=\"${kind.id}\">\n")
                while (i < paras.size && paras[i].list == kind) {
                    val start = paras[i].listStart
                    out.append(if (start == null) "    <text:list-item>\n" else "    <text:list-item text:start-value=\"$start\">\n")
                    out.appendParagraph(flow, paras[i], paraStyles, charStyles, "     ", quotes)
                    out.append("    </text:list-item>\n")
                    i++
                }
                out.append("   </text:list>\n")
            }
        }
        out.append("  </office:text>\n </office:body>\n</office:document-content>\n")
    }

    private fun Appendable.appendTextStyle(name: String, s: CharStyle) {
        append("  <style:style style:name=\"$name\" style:family=\"text\">\n   <style:text-properties")
        if (s.bold) append(" fo:font-weight=\"bold\"")
        if (s.italic) append(" fo:font-style=\"italic\"")
        if (s.underline) append(" style:text-underline-style=\"solid\"")
        if (s.strike) append(" style:text-line-through-style=\"solid\"")
        if (s.code) append(" xnotes:code=\"true\"")
        // The run's text is the LaTeX itself, so a reader that ignores this still
        // shows the source rather than losing the equation.
        if (s.math) append(" xnotes:math=\"true\"")
        if (s.mathDisplay) append(" xnotes:math-display=\"true\"")
        s.face?.let { append(" style:font-name=\"${escapeAttr(it.id)}\"") }
        s.color?.let { append(" fo:color=\"${hex(it)}\"") }
        s.highlight?.let { append(" fo:background-color=\"${hex(it)}\"") }
        s.sizePt?.let { append(" fo:font-size=\"${it}pt\"") }
        append("/>\n  </style:style>\n")
    }

    private fun Appendable.appendParaStyle(name: String, p: ParaProps) {
        append("  <style:style style:name=\"$name\" style:family=\"paragraph\">\n   <style:paragraph-properties")
        if (p.align != ParaAlign.LEFT) append(" fo:text-align=\"${p.align.id}\"")
        if (p.indent != 0) append(" fo:margin-left=\"${p.indent * INDENT_MM_PER_LEVEL}mm\" xnotes:indent=\"${p.indent}\"")
        if (p.breakBefore) append(" fo:break-before=\"page\"")
        append("/>\n  </style:style>\n")
    }

    /** Each quoted paragraph's container, numbered from 1 in order, a container being a run sharing one. */
    private fun quoteIds(paras: List<Paragraph>): Map<Paragraph, Int> {
        val ids = java.util.IdentityHashMap<Paragraph, Int>()
        var n = 0
        for ((i, p) in paras.withIndex()) {
            val q = p.quote ?: continue
            if (paras.getOrNull(i - 1)?.quote !== q) n++
            ids[p] = n
        }
        return ids
    }

    /** What a paragraph's automatic style holds. */
    private data class ParaProps(val align: ParaAlign, val indent: Int, val breakBefore: Boolean) {
        companion object {
            val PLAIN = ParaProps(ParaAlign.LEFT, 0, false)

            fun of(p: Paragraph) = ParaProps(p.align, p.indent, p.breakBefore)
        }
    }

    private fun tableName(b: TableBlock) = "Table${b.ordinal + 1}"

    private fun Appendable.appendTableStyles(b: TableBlock) {
        val name = tableName(b)
        if (b.table.width < FlowTable.FULL_WIDTH) {
            append("  <style:style style:name=\"$name\" style:family=\"table\">\n")
            append("   <style:table-properties style:rel-width=\"${relWidth(b.table.width)}%\" table:align=\"left\"/>\n")
            append("  </style:style>\n")
        }
        for ((c, w) in b.table.widths.withIndex()) {
            append("  <style:style style:name=\"$name.C${c + 1}\" style:family=\"table-column\">\n")
            append("   <style:table-column-properties style:rel-column-width=\"${(w * REL_WIDTH_SCALE).roundToInt()}*\"/>\n")
            append("  </style:style>\n")
        }
        for (r in 0 until b.rows) {
            val h = b.table.minHeightPt(r)
            if (h <= 0.0) continue
            append("  <style:style style:name=\"$name.R${r + 1}\" style:family=\"table-row\">\n")
            append("   <style:table-row-properties style:min-row-height=\"${h}pt\"/>\n")
            append("  </style:style>\n")
        }
    }

    private fun Appendable.appendTable(
        flow: TextFlow,
        b: TableBlock,
        paras: List<Paragraph>,
        paraStyles: Map<ParaProps, String>,
        charStyles: Map<CharStyle, String>,
        quotes: Map<Paragraph, Int>,
    ) {
        val name = tableName(b)
        val st = b.table.style
        append("   <table:table table:name=\"$name\"")
        if (b.table.width < FlowTable.FULL_WIDTH) append(" table:style-name=\"$name\"")
        append(" xnotes:padding-pt=\"${st.paddingPt}\"")
        append(" xnotes:line-width-pt=\"${st.lineWidthPt}\"")
        append(" xnotes:borders=\"${st.borders.id}\"")
        st.lineColor?.let { append(" xnotes:line-color=\"${hex(it)}\"") }
        if (st.headerRow) append(" xnotes:header=\"true\"")
        if (st.banded) append(" xnotes:banded=\"true\"")
        st.tint?.let { append(" xnotes:tint=\"${hex(it)}\"") }
        append(">\n")
        for (c in 0 until b.cols) append("    <table:table-column table:style-name=\"$name.C${c + 1}\"/>\n")
        for (r in 0 until b.rows) {
            val header = st.headerRow && r == 0
            if (header) append("    <table:table-header-rows>\n")
            append("    <table:table-row")
            if (b.table.minHeightPt(r) > 0.0) append(" table:style-name=\"$name.R${r + 1}\"")
            append(">\n")
            for (c in 0 until b.cols) {
                append("     <table:table-cell office:value-type=\"string\">\n")
                if (b.hasCell(r, c)) {
                    for (p in b.cellFirstPara(r, c)..b.cellLastPara(r, c)) {
                        appendParagraph(flow, paras[p], paraStyles, charStyles, "      ", quotes)
                    }
                } else {
                    append("      <text:p></text:p>\n")
                }
                append("     </table:table-cell>\n")
            }
            append("    </table:table-row>\n")
            if (header) append("    </table:table-header-rows>\n")
        }
        append("   </table:table>\n")
    }

    private fun Appendable.appendParagraph(
        flow: TextFlow,
        para: Paragraph,
        paraStyles: Map<ParaProps, String>,
        charStyles: Map<CharStyle, String>,
        pad: String,
        quotes: Map<Paragraph, Int>,
    ) {
        append(pad).append("<text:p")
        paraStyles[ParaProps.of(para)]?.let { append(" text:style-name=\"$it\"") }
        if (para.list != ListKind.NONE) append(" xnotes:list=\"${para.list.id}\"")
        if (para.checked) append(" xnotes:checked=\"true\"")
        if (para.headingLevel > 0) append(" xnotes:heading=\"${para.headingLevel}\"")
        para.codeLang?.let { append(" xnotes:code-lang=\"${escapeAttr(it)}\"") }
        if (para.rule) append(" xnotes:rule=\"true\"")
        if (para.breakBefore) para.breakToPage?.let { append(" xnotes:break-page=\"$it\"") }
        // A quote's paragraphs share its number; a callout's say its kind as well.
        quotes[para]?.let { append(" xnotes:quote=\"$it\"") }
        para.quote?.kind?.let { append(" xnotes:callout=\"${it.id}\"") }
        append(">")
        // A link is ODF's own text:a around the spans it covers, however they are styled.
        var link: String? = null
        for (run in para.runs) {
            if (run.style.link != link) {
                if (link != null) append("</text:a>")
                link = run.style.link
                link?.let { append("<text:a xlink:type=\"simple\" xlink:href=\"${escapeAttr(it)}\">") }
            }
            val styleName = charStyles[writtenStyle(flow, para, run.style)]
            if (styleName == null) {
                appendEncodedText(run.text)
            } else {
                append("<text:span text:style-name=\"$styleName\">")
                appendEncodedText(run.text)
                append("</text:span>")
            }
        }
        if (link != null) append("</text:a>")
        append("</text:p>\n")
    }

    /**
     * The text style written for [style]: a heading's text sizes from its level, spelled out so
     * older readers still size it, and a link is no style at all but the text:a around it.
     */
    private fun writtenStyle(flow: TextFlow, para: Paragraph, style: CharStyle): CharStyle {
        val s = if (style.link != null) style.copy(link = null) else style
        return if (para.headingLevel > 0 && s.sizePt == null) s.copy(sizePt = para.textSizePt(flow)) else s
    }

    /** Escape markup and ODF-encode whitespace (lone interior spaces stay literal). */
    private fun Appendable.appendEncodedText(text: String) {
        var i = 0
        while (i < text.length) {
            when (val c = text[i]) {
                '\t' -> { append("<text:tab/>"); i++ }
                ' ' -> {
                    var j = i
                    while (j < text.length && text[j] == ' ') j++
                    val n = j - i
                    when {
                        i == 0 || j == text.length -> append("<text:s text:c=\"$n\"/>")
                        n == 1 -> append(' ')
                        else -> append(' ').append("<text:s text:c=\"${n - 1}\"/>")
                    }
                    i = j
                }
                '&' -> { append("&amp;"); i++ }
                '<' -> { append("&lt;"); i++ }
                '>' -> { append("&gt;"); i++ }
                else -> { append(c); i++ }
            }
        }
    }

    private fun escapeAttr(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")

    private fun hex(c: Rgba): String = "#%02x%02x%02x".format(c.r, c.g, c.b)

    // --- read ---

    /** Populate [flow] from [bytes]; malformed XML leaves it untouched (loads empty). */
    fun readInto(flow: TextFlow, bytes: ByteArray) {
        readFrom(flow) { ByteArrayInputStream(bytes) }
    }

    /** Populate [flow] by streaming [file]; malformed XML leaves it untouched. */
    fun readInto(flow: TextFlow, file: File) {
        readFrom(flow) { FileInputStream(file) }
    }

    private fun readFrom(flow: TextFlow, open: () -> InputStream) {
        val styles = Styles()
        val first = parseStream(open, styles) ?: return
        val result = if (first.stylesAfterBody) {
            styles.quotes.clear()
            parseStream(open, styles) ?: return
        } else {
            first
        }

        flow.paragraphs.clear()
        flow.margins = result.margins
        flow.defaultFace = result.defaultFace
        flow.defaultSizePt = result.defaultSizePt
        flow.defaultColor = result.defaultColor
        flow.monoFace = result.monoFace
        flow.paragraphs.addAll(result.paragraphs)
        joinQuotes(flow.paragraphs, styles.quotes)
        normalizeTables(flow)
        flow.touch()
    }

    private class ParsedFlow(
        var margins: FlowMargins = FlowMargins(),
        var defaultFace: FontFace = FontFace.SANS,
        var defaultSizePt: Double = TextFlow.DEFAULT_SIZE_PT,
        var defaultColor: Rgba? = null,
        var monoFace: FontFace = FontFace.MONO,
        val paragraphs: MutableList<Paragraph> = mutableListOf(),
        var stylesAfterBody: Boolean = false,
    )

    private fun parseStream(open: () -> InputStream, styles: Styles): ParsedFlow? {
        val out = ParsedFlow()
        val handler = SaxFlowHandler(styles, out)
        return try {
            open().use { input ->
                saxParser().parse(InputSource(input), handler)
            }
            out
        } catch (_: Exception) {
            null
        }
    }

    private fun saxParser() = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        for ((feature, value) in XML_FEATURES) {
            runCatching { setFeature(feature, value) }
        }
    }.newSAXParser()

    /** Neighbouring paragraphs with one quote number share one container, of the kind the first names. */
    private fun joinQuotes(paras: List<Paragraph>, refs: Map<Paragraph, Pair<String, CalloutKind?>>) {
        var id: String? = null
        var quote: FlowQuote? = null
        for (p in paras) {
            val ref = refs[p]
            if (ref == null || p.codeLang != null || p.rule || p.table != null) {
                id = null
                quote = null
                continue
            }
            if (ref.first != id) {
                id = ref.first
                quote = FlowQuote(ref.second)
            }
            p.quote = quote
        }
    }

    private class Styles {
        val quotes = java.util.IdentityHashMap<Paragraph, Pair<String, CalloutKind?>>()
        val chars = HashMap<String, CharStyle>()
        val paras = HashMap<String, ParaProps>()
        val tableWidths = HashMap<String, Double>()
        val colWidths = HashMap<String, Double>()
        val rowHeights = HashMap<String, Double>()
    }

    private class ElemCtx(val local: String, val startValue: Int? = null)

    private class ParaCtx(val para: Paragraph) {
        val styleStack = ArrayDeque<CharStyle>().apply { addLast(CharStyle.DEFAULT) }
        val tagStack = ArrayDeque<String>()
        private val runBuf = StringBuilder()
        private var runStyle: CharStyle? = null

        fun append(ch: CharArray, start: Int, length: Int, style: CharStyle) {
            if (length <= 0) return
            if (runStyle != style) {
                flush()
                runStyle = style
            }
            runBuf.append(ch, start, length)
        }

        fun append(text: String, style: CharStyle) {
            if (text.isEmpty()) return
            if (runStyle != style) {
                flush()
                runStyle = style
            }
            runBuf.append(text)
        }

        fun flush() {
            val s = runStyle ?: return
            if (runBuf.isNotEmpty()) {
                val str = runBuf.toString()
                val last = para.runs.lastOrNull()
                if (last != null && last.style == s) last.text += str else para.runs.add(Run(str, s))
                runBuf.setLength(0)
            }
            runStyle = null
        }
    }

    private class TableCtx(
        val styleName: String?,
        val paddingPt: Double,
        val lineColor: Rgba?,
        val lineWidthPt: Double,
        val borders: TableBorders,
        val headerAttr: Boolean?,
        val banded: Boolean,
        val tint: Rgba?,
    ) {
        var depth = 1
        var sawHeaderRows = false
        val widths = mutableListOf<Double>()
        val rows = mutableListOf<List<List<Paragraph>>>()
        val heights = mutableListOf<Double>()
        var inRow = false
        var rowHeight = 0.0
        var rowRepeat = 1
        var rowCells = mutableListOf<List<Paragraph>>()
        var inCell = false
        var cellRepeat = 1
        var cellParas = mutableListOf<Paragraph>()
    }

    /** Streaming ODF reader matching the forgiving DOM semantics with O(1) tree overhead. */
    private class SaxFlowHandler(
        private val styles: Styles,
        private val out: ParsedFlow,
    ) : DefaultHandler() {
        private val elems = ArrayDeque<ElemCtx>()
        private val paraStack = ArrayDeque<ParaCtx>()
        private var currentStyleName: String? = null
        private var currentStyleFamily: String? = null
        private var sawBody = false
        private var table: TableCtx? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            val tag = localOf(localName, qName)
            if (elems.isEmpty()) {
                readRootProps(attributes)
            }
            val parent = elems.lastOrNull()
            val startVal = if (tag == "list-item") attr(attributes, "start-value")?.toIntOrNull() else null
            elems.addLast(ElemCtx(tag, startVal))

            if (tag == "body") {
                sawBody = true
                return
            }
            if (tag == "style") {
                if (sawBody) out.stylesAfterBody = true
                currentStyleName = attr(attributes, "name")
                currentStyleFamily = attr(attributes, "family")
                return
            }
            val styleName = currentStyleName
            if (styleName != null) {
                when {
                    currentStyleFamily == "text" && tag == "text-properties" ->
                        styles.chars[styleName] = parseCharStyle(attributes)
                    currentStyleFamily == "paragraph" && tag == "paragraph-properties" ->
                        styles.paras[styleName] = parseParaProps(attributes)
                    currentStyleFamily == "table" && tag == "table-properties" ->
                        parsePercent(attr(attributes, "rel-width"))?.let { styles.tableWidths[styleName] = it }
                    currentStyleFamily == "table-column" && tag == "table-column-properties" ->
                        attr(attributes, "rel-column-width")?.removeSuffix("*")?.toDoubleOrNull()
                            ?.let { styles.colWidths[styleName] = it }
                    currentStyleFamily == "table-row" && tag == "table-row-properties" ->
                        parseLengthPt(attr(attributes, "min-row-height"))?.let { styles.rowHeights[styleName] = it }
                }
                return
            }

            if (tag == "table") {
                val cur = table
                if (cur == null) {
                    val d = TableStyle()
                    table = TableCtx(
                        styleName = attr(attributes, "style-name"),
                        paddingPt = attr(attributes, "padding-pt")?.toDoubleOrNull() ?: d.paddingPt,
                        lineColor = parseHex(attr(attributes, "line-color")),
                        lineWidthPt = attr(attributes, "line-width-pt")?.toDoubleOrNull() ?: d.lineWidthPt,
                        borders = TableBorders.fromId(attr(attributes, "borders")),
                        headerAttr = attr(attributes, "header")?.let { it == "true" },
                        banded = attr(attributes, "banded") == "true",
                        tint = parseHex(attr(attributes, "tint")),
                    )
                } else {
                    cur.depth++
                }
                return
            }

            val tbl = table
            if (tbl != null && tbl.depth == 1 && !tbl.inCell) {
                when (tag) {
                    "table-column" -> {
                        val w = styles.colWidths[attr(attributes, "style-name")] ?: 0.0
                        repeat(repeats(attributes, "number-columns-repeated", MAX_REPEAT)) { tbl.widths.add(w) }
                        return
                    }
                    "table-header-rows" -> {
                        tbl.sawHeaderRows = true
                        return
                    }
                    "table-row" -> {
                        tbl.inRow = true
                        tbl.rowHeight = styles.rowHeights[attr(attributes, "style-name")] ?: 0.0
                        tbl.rowRepeat = repeats(attributes, "number-rows-repeated", MAX_REPEAT)
                        tbl.rowCells = mutableListOf()
                        return
                    }
                    "table-cell", "covered-table-cell" -> if (tbl.inRow) {
                        tbl.inCell = true
                        tbl.cellRepeat = repeats(attributes, "number-columns-repeated", MAX_REPEAT)
                        tbl.cellParas = mutableListOf()
                        return
                    }
                }
            }

            if (tag == "p") {
                val listStart = parent?.takeIf { it.local == "list-item" }?.startValue
                val para = buildParagraph(attributes, listStart)
                attr(attributes, "quote")?.let { styles.quotes[para] = it to CalloutKind.fromId(attr(attributes, "callout")) }
                if (tbl != null && tbl.inCell) {
                    tbl.cellParas.add(para)
                } else if (tbl == null) {
                    out.paragraphs.add(para)
                }
                paraStack.addLast(ParaCtx(para))
                return
            }

            val activePara = paraStack.lastOrNull() ?: return
            val curStyle = activePara.styleStack.last()
            when (tag) {
                "span" -> {
                    activePara.tagStack.addLast("span")
                    activePara.styleStack.addLast(
                        styles.chars[attr(attributes, "style-name")]?.copy(link = curStyle.link) ?: curStyle,
                    )
                }
                "a" -> {
                    activePara.tagStack.addLast("a")
                    activePara.styleStack.addLast(
                        curStyle.copy(link = attr(attributes, "href")?.trim()?.takeIf { it.isNotEmpty() }),
                    )
                }
                "s" -> {
                    activePara.tagStack.addLast("s")
                    val count = (attr(attributes, "c")?.toIntOrNull() ?: 1).coerceIn(0, MAX_SPACE_REPEAT)
                    if (count > 0) activePara.append(" ".repeat(count), curStyle)
                }
                "tab" -> {
                    activePara.tagStack.addLast("tab")
                    activePara.append("\t", curStyle)
                }
                else -> activePara.tagStack.addLast(tag)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (length <= 0) return
            val activePara = paraStack.lastOrNull() ?: return
            // Match DOM behavior: only text directly under <p> or its inline wrappers belongs to this paragraph.
            val topElem = elems.lastOrNull()?.local ?: return
            if (topElem != "p" && activePara.tagStack.isEmpty()) return
            activePara.append(ch, start, length, activePara.styleStack.last())
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = localOf(localName, qName)
            elems.removeLastOrNull()

            if (tag == "style") {
                currentStyleName = null
                currentStyleFamily = null
                return
            }

            if (tag == "p") {
                val frame = paraStack.removeLastOrNull() ?: return
                frame.flush()
                if (frame.para.headingLevel > 0) {
                    for (run in frame.para.runs) run.style = run.style.copy(sizePt = null)
                }
                mergeAdjacent(frame.para.runs)
                return
            }

            val activePara = paraStack.lastOrNull()
            if (activePara != null && activePara.tagStack.isNotEmpty()) {
                val popped = activePara.tagStack.removeLast()
                if (popped == "span" || popped == "a") {
                    if (activePara.styleStack.size > 1) activePara.styleStack.removeLast()
                }
                return
            }

            val tbl = table ?: return
            when {
                tag == "table-cell" || tag == "covered-table-cell" -> if (tbl.depth == 1 && tbl.inCell) {
                    val cell = tbl.cellParas.ifEmpty { listOf(Paragraph()) }
                    repeat(tbl.cellRepeat) { tbl.rowCells.add(cell.map { it.deepCopy() }) }
                    tbl.inCell = false
                }
                tag == "table-row" -> if (tbl.depth == 1 && tbl.inRow) {
                    repeat(tbl.rowRepeat) {
                        tbl.rows.add(tbl.rowCells.map { c -> c.map { it.deepCopy() } })
                        tbl.heights.add(tbl.rowHeight)
                    }
                    tbl.inRow = false
                }
                tag == "table" -> {
                    if (tbl.depth > 1) {
                        tbl.depth--
                    } else {
                        emitTable(tbl)
                        table = null
                    }
                }
            }
        }

        private fun readRootProps(attrs: Attributes) {
            out.margins = FlowMargins(
                leftMm = attrDouble(attrs, "margin-left-mm", FlowMargins.DEFAULT_MM),
                topMm = attrDouble(attrs, "margin-top-mm", FlowMargins.DEFAULT_MM),
                rightMm = attrDouble(attrs, "margin-right-mm", FlowMargins.DEFAULT_MM),
                bottomMm = attrDouble(attrs, "margin-bottom-mm", FlowMargins.DEFAULT_MM),
            )
            attr(attrs, "default-face")?.let { out.defaultFace = FontFace.fromId(it) }
            out.defaultSizePt = attrDouble(attrs, "default-size-pt", TextFlow.DEFAULT_SIZE_PT)
            // Legacy files always wrote the (then ignored) built-in near-white; read it back as auto.
            out.defaultColor = parseHex(attr(attrs, "default-color"))?.takeUnless { it == TextFlow.DEFAULT_COLOR }
            attr(attrs, "mono-face")?.let { out.monoFace = FontFace.fromId(it) }
        }

        private fun buildParagraph(attrs: Attributes, listStart: Int?): Paragraph {
            val props = styles.paras[attr(attrs, "style-name")] ?: ParaProps.PLAIN
            val para = Paragraph(
                align = props.align,
                indent = props.indent,
                list = ListKind.fromId(attr(attrs, "list")),
                checked = attr(attrs, "checked") == "true",
                codeLang = attr(attrs, "code-lang"),
                headingLevel = attr(attrs, "heading")?.toIntOrNull()?.coerceIn(0, Paragraph.MAX_HEADING) ?: 0,
                rule = attr(attrs, "rule") == "true",
                breakBefore = props.breakBefore,
                breakToPage = if (props.breakBefore) attr(attrs, "break-page")?.toIntOrNull()?.takeIf { it >= 0 } else null,
                listStart = listStart,
            )
            if (para.list != ListKind.ORDERED) para.listStart = null
            return para
        }

        private fun emitTable(tbl: TableCtx) {
            if (tbl.rows.isEmpty()) return
            val cols = maxOf(tbl.widths.size, tbl.rows.maxOf { it.size }, 1)
            val flowTable = FlowTable(
                widths = if (tbl.widths.size == cols && tbl.widths.all { it > 0.0 }) FlowTable.normalized(tbl.widths) else FlowTable.even(cols),
                minHeights = tbl.heights,
                style = TableStyle(
                    paddingPt = tbl.paddingPt,
                    lineColor = tbl.lineColor,
                    lineWidthPt = tbl.lineWidthPt,
                    borders = tbl.borders,
                    headerRow = tbl.headerAttr ?: tbl.sawHeaderRows,
                    banded = tbl.banded,
                    tint = tbl.tint,
                ).clamped(),
                width = FlowTable.clampWidth(styles.tableWidths[tbl.styleName] ?: FlowTable.FULL_WIDTH),
            )
            for (row in tbl.rows) {
                for (c in 0 until cols) {
                    val paras = row.getOrNull(c) ?: listOf(Paragraph())
                    paras.forEachIndexed { i, p ->
                        p.table = flowTable
                        p.cellStart = i == 0
                        out.paragraphs.add(p)
                    }
                }
            }
        }
    }

    /** An ODF length ("12pt", "4.2mm", "0.5in", "1cm") in points, or null. */
    private fun parseLengthPt(s: String?): Double? {
        if (s == null) return null
        val unit = s.takeLastWhile { it.isLetter() }
        val v = s.dropLast(unit.length).toDoubleOrNull() ?: return null
        return when (unit) {
            "pt", "" -> v
            "mm" -> v * 72.0 / 25.4
            "cm" -> v * 72.0 / 2.54
            "in" -> v * 72.0
            "px" -> v * 0.75
            else -> null
        }
    }

    private fun parseCharStyle(props: Attributes): CharStyle = CharStyle(
        bold = attr(props, "font-weight") == "bold",
        italic = attr(props, "font-style") == "italic",
        underline = attr(props, "text-underline-style").let { it != null && it != "none" },
        strike = attr(props, "text-line-through-style").let { it != null && it != "none" },
        code = attr(props, "code") == "true",
        math = attr(props, "math") == "true",
        mathDisplay = attr(props, "math-display") == "true",
        color = parseHex(attr(props, "color")),
        highlight = parseHex(attr(props, "background-color")),
        sizePt = attr(props, "font-size")?.removeSuffix("pt")?.toDoubleOrNull(),
        face = attr(props, "font-name")?.takeIf { it.isNotEmpty() }?.let { FontFace(it) },
    )

    private fun parseParaProps(props: Attributes): ParaProps {
        val align = when (attr(props, "text-align")) {
            "center" -> ParaAlign.CENTER
            "right", "end" -> ParaAlign.RIGHT
            "justify" -> ParaAlign.JUSTIFY
            else -> ParaAlign.LEFT
        }
        val indent = attr(props, "indent")?.toIntOrNull()
            ?: attr(props, "margin-left")?.removeSuffix("mm")?.toDoubleOrNull()
                ?.let { (it / INDENT_MM_PER_LEVEL).toInt() }
            ?: 0
        return ParaProps(align, indent.coerceIn(0, Paragraph.MAX_INDENT), attr(props, "break-before") == "page")
    }

    private fun mergeAdjacent(runs: MutableList<Run>) {
        runs.removeAll { it.text.isEmpty() }
        if (runs.size <= 1) return
        val merged = ArrayList<Run>(runs.size)
        val sb = StringBuilder()
        var currentStyle: CharStyle? = null
        for (run in runs) {
            if (currentStyle == null) {
                currentStyle = run.style
                sb.append(run.text)
            } else if (currentStyle == run.style) {
                sb.append(run.text)
            } else {
                merged.add(Run(sb.toString(), currentStyle))
                sb.setLength(0)
                currentStyle = run.style
                sb.append(run.text)
            }
        }
        currentStyle?.let { merged.add(Run(sb.toString(), it)) }
        runs.clear()
        runs.addAll(merged)
    }

    private fun localOf(localName: String?, qName: String?): String {
        if (!localName.isNullOrEmpty()) return localName
        val q = qName.orEmpty()
        val idx = q.indexOf(':')
        return if (idx >= 0) q.substring(idx + 1) else q
    }

    private fun attr(attrs: Attributes, local: String): String? {
        for (i in 0 until attrs.length) {
            if (localOf(attrs.getLocalName(i), attrs.getQName(i)) == local) return attrs.getValue(i)
        }
        return null
    }

    private fun attrDouble(attrs: Attributes, local: String, fallback: Double): Double =
        attr(attrs, local)?.toDoubleOrNull() ?: fallback

    private fun repeats(attrs: Attributes, name: String, cap: Int): Int =
        (attr(attrs, name)?.toIntOrNull() ?: 1).coerceIn(1, cap)

    private fun parseHex(s: String?): Rgba? {
        if (s == null || !s.startsWith("#") || s.length != 7) return null
        val v = s.substring(1).toIntOrNull(16) ?: return null
        return Rgba((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF, 255)
    }

    /** Indent level to fo:margin-left millimetres, for ODF readers only. */
    private const val INDENT_MM_PER_LEVEL = 10.0

    /** A table's own width as an ODF percentage of the text column, to two decimals. */
    private fun relWidth(width: Double): Double = (width * 100.0 * 100.0).roundToInt() / 100.0

    /** An ODF percentage ("80%") as a fraction, or null. */
    private fun parsePercent(s: String?): Double? =
        s?.trim()?.removeSuffix("%")?.toDoubleOrNull()?.let { it / 100.0 }

    /** Relative column widths are written as integer shares of this. */
    private const val REL_WIDTH_SCALE = 10000.0

    /** Repeated rows/columns in a foreign file are expanded at most this many times. */
    private const val MAX_REPEAT = 64

    /** Repeated `<text:s>` spaces in a foreign file are capped so malformed counts cannot OOM. */
    private const val MAX_SPACE_REPEAT = 4096

    private val XML_FEATURES = listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
    )
}
