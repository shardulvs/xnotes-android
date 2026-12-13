package com.xnotes.format

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Glue
import com.xnotes.core.util.identitySetOf
import com.xnotes.core.util.identityMap

object GlueIds {

    fun of(items: List<CanvasItem>): Map<CanvasItem, Int> {
        if (items.none { it is ConnectorItem }) return emptyMap()
        val present = identitySetOf(items)
        val ids = identityMap<CanvasItem, Int>()
        for (item in items) {
            if (item !is ConnectorItem) continue
            for (end in listOf(item.start, item.end)) {
                val t = end.target ?: continue
                // A target that has left the list (deleted, erased) is not written: the end goes loose.
                if (t in present && t !in ids) ids[t] = ids.size + 1
            }
        }
        return ids
    }
}

class EndRead(val at: Pt?, val id: Int?, val point: Int)

class GlueRead {
    private val byId = HashMap<Int, CanvasItem>()
    private val pending = ArrayList<Triple<ConnectorItem, EndRead?, EndRead?>>()

    fun named(item: CanvasItem, id: Int?) {
        if (id != null) byId[id] = item
    }

    fun waiting(c: ConnectorItem, from: EndRead?, to: EndRead?) {
        pending += Triple(c, from, to)
    }

    fun resolve(members:Collection<CanvasItem>?=null) {
        val present = members?.let { identitySetOf(it) }
        if(present!=null) byId.entries.removeAll {it.value !in present}
        for ((c, from, to) in pending) {
            if(present!=null && c !in present) continue
            c.start = glued(c, c.start, from)
            c.end = glued(c, c.end, to)
        }
        pending.clear()
    }

    private fun glued(c: ConnectorItem, end: ConnectorEnd, read: EndRead?): ConnectorEnd {
        val target = read?.id?.let { byId[it] } ?: return end
        if (target === c || !Glue.accepts(target)) return end
        return ConnectorEnd(end.at, target, read.point)
    }
}
