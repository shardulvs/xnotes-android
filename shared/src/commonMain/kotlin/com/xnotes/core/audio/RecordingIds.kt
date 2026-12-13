package com.xnotes.core.audio

import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.SyncMark

object RecordingIds {

    fun next(items: Iterable<CanvasItem>): Int = (items.maxOfOrNull { idOf(it) } ?: 0) + 1

    private fun idOf(item: CanvasItem): Int = maxOf((item as? AudioItem)?.rid ?: 0, item.sync?.rid ?: 0)

    fun adopt(items: List<CanvasItem>, existing: Iterable<CanvasItem>, moves: Boolean) {
        // A copied pill must not take over ink already tied to its number; a moved one comes back to its own.
        val taken = HashSet<Int>()
        for (item in existing) {
            if (item is AudioItem) taken.add(item.rid)
            if (!moves) item.sync?.let { taken.add(it.rid) }
        }
        var fresh = maxOf(taken.maxOrNull() ?: 0, items.maxOfOrNull { (it as? AudioItem)?.rid ?: 0 } ?: 0) + 1
        val remap = HashMap<Int, Int>()
        for (item in items) {
            if (item !is AudioItem) continue
            if (item.rid in taken) {
                remap[item.rid] = fresh
                item.rid = fresh++
            }
            taken.add(item.rid)
        }
        for (item in items) {
            val mark = item.sync ?: continue
            item.sync = if (moves) remap[mark.rid]?.let { SyncMark(it, mark.ms) } ?: mark else null
        }
    }
}
