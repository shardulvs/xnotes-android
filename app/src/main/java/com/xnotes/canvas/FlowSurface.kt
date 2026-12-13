package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.BoxEdit
import com.xnotes.core.history.Command
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.TextFlow

interface FlowSurface {
    val flow: TextFlow
    val frame: FlowFrame?

    fun localAt(content: Pt): Pair<Int, Pt>?

    fun toContent(page: Int, rect: Rect): Rect?

    fun lift(on: Boolean) {}

    fun changed(live: Boolean)

    fun grow(): List<Command> = emptyList()

    fun record(cmd: Command): Command = cmd

    fun fillHeight(): Double = 0.0
}

class BoxSurface(
    private val state: CanvasState,
    val item: TextItem,
    val pageIndex: Int,
    private val onChanged: () -> Unit,
) : FlowSurface {
    val recorded: MutableSet<Command> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    override val flow: TextFlow get() = item.flow
    override val frame: FlowFrame get() = item.content.frame

    override fun localAt(content: Pt): Pair<Int, Pt>? {
        if (state.pageRects.getOrNull(pageIndex) == null) return null
        val local = state.toPageSpace(pageIndex, content)
        return 0 to Pt(local.x - item.pos.x, local.y - item.pos.y)
    }

    override fun toContent(page: Int, rect: Rect): Rect? {
        if (state.pageRects.getOrNull(pageIndex) == null) return null
        return state.fromPageSpaceRect(pageIndex, Rect(rect.left + item.pos.x, rect.top + item.pos.y, rect.w, rect.h))
    }

    override fun changed(live: Boolean) {
        item.retype()
        onChanged()
    }

    override fun record(cmd: Command): Command = BoxEdit(item, cmd).also { recorded += it }
}
