package com.xnotes.core.pdf

import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.TableBlock
import com.xnotes.core.text.TextFlow

class StructNode(val type: String) {
    val kids = mutableListOf<StructNode>()

    var alt: String? = null

    var numbering: String? = null

    var scope: String? = null

    var keep = false

    fun add(type: String): StructNode = StructNode(type).also { kids += it }

    fun prune(shows: (StructNode) -> Boolean): Boolean {
        var any = shows(this)
        val it = kids.iterator()
        while (it.hasNext()) {
            val kid = it.next()
            if (kid.prune(shows)) any = true else if (!kid.keep) it.remove()
        }
        return any
    }
}

object FlowStructure {

    class Tree(
        val blocks: List<StructNode>,
        private val text: Array<StructNode?>,
        private val label: Array<StructNode?>,
        private val title: Map<Int, StructNode> = emptyMap(),
    ) {
        fun textOf(para: Int): StructNode? = text.getOrNull(para)

        fun labelOf(para: Int): StructNode? = label.getOrNull(para) ?: textOf(para)

        fun titleOf(para: Int): StructNode? = title[para] ?: textOf(para)
    }

    fun build(flow: TextFlow): Tree {
        val paras = flow.paragraphs
        val cells = CellIndex(paras)
        val text = arrayOfNulls<StructNode>(paras.size)
        val label = arrayOfNulls<StructNode>(paras.size)
        val top = mutableListOf<StructNode>()
        val title = HashMap<Int, StructNode>()
        // A quote's paragraphs go inside its BlockQuote; everything else straight in at the top.
        var blocks = top
        var quote: com.xnotes.core.text.FlowQuote? = null
        val lists = ArrayList<OpenList>()
        var code: StructNode? = null
        var i = 0
        while (i < paras.size) {
            val block = cells.blockAt(i)
            if (block != null) {
                lists.clear()
                code = null
                blocks = top
                quote = null
                blocks += table(block, text)
                i = block.last + 1
                continue
            }
            val p = paras[i]
            if (p.quote !== quote) {
                quote = p.quote
                lists.clear()
                code = null
                blocks = top
                if (quote != null) {
                    val node = StructNode("BlockQuote").also { top += it }
                    blocks = node.kids
                    if (quote.kind != null) title[i] = StructNode("P").also { blocks += it }
                }
            }
            if (p.codeLang != null) {
                lists.clear()
                text[i] = code ?: StructNode("Code").also {
                    code = it
                    blocks += StructNode("P").apply { kids += it }
                }
                i++
                continue
            }
            code = null
            when {
                // A rule is drawn, not read.
                p.rule -> lists.clear()
                p.headingLevel > 0 -> {
                    lists.clear()
                    blocks += StructNode("H${p.headingLevel.coerceIn(1, Paragraph.MAX_HEADING)}").also { text[i] = it }
                }
                p.list != ListKind.NONE -> item(p, i, lists, blocks, text, label)
                else -> {
                    lists.clear()
                    blocks += StructNode("P").also { text[i] = it }
                }
            }
            i++
        }
        return Tree(top, text, label, title)
    }

    private class OpenList(val indent: Int, val kind: ListKind, val node: StructNode) {
        var body: StructNode? = null
    }

    private fun item(
        p: Paragraph,
        i: Int,
        lists: ArrayList<OpenList>,
        blocks: MutableList<StructNode>,
        text: Array<StructNode?>,
        label: Array<StructNode?>,
    ) {
        while (lists.isNotEmpty() && lists.last().indent > p.indent) lists.removeAt(lists.size - 1)
        var list = lists.lastOrNull()?.takeIf { it.indent == p.indent && it.kind == p.list }
        if (list == null) {
            if (lists.lastOrNull()?.indent == p.indent) lists.removeAt(lists.size - 1)
            val node = StructNode("L").apply { numbering = numberingOf(p.list) }
            val parent = lists.lastOrNull()?.body
            if (parent != null) parent.kids += node else blocks += node
            list = OpenList(p.indent, p.list, node).also { lists += it }
        }
        val li = list.node.add("LI")
        label[i] = li.add("Lbl")
        list.body = li.add("LBody").also { text[i] = it }
    }

    private fun numberingOf(kind: ListKind): String = when (kind) {
        ListKind.BULLET -> "Disc"
        ListKind.ORDERED -> "Decimal"
        else -> "None"
    }

    private fun table(block: TableBlock, text: Array<StructNode?>): StructNode {
        val table = StructNode("Table")
        val header = block.table.style.headerRow
        for (r in 0 until block.rows) {
            val tr = table.add("TR").apply { keep = true }
            for (c in 0 until block.cols) {
                val head = header && r == 0
                val cell = tr.add(if (head) "TH" else "TD").apply {
                    keep = true
                    if (head) scope = "Column"
                }
                if (!block.hasCell(r, c)) continue
                for (k in block.cellFirstPara(r, c)..block.cellLastPara(r, c)) text[k] = cell.add("P")
            }
        }
        return table
    }
}
