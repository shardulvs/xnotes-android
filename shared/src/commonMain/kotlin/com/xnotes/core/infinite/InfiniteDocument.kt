package com.xnotes.core.infinite

import com.xnotes.core.util.nextRevision
import com.xnotes.core.util.identityMap
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.fixedWriteCopies
import com.xnotes.core.util.Paths

data class CanvasBackground(
    val pattern: PagePattern = PagePattern.GRID,
    val patternColor: Rgba = DEFAULT_PATTERN_COLOR,
    val spacing: Double = PageStyle.DEFAULT_SPACING,
    val paperColor: Rgba? = null,
) {
    val clampedSpacing: Double
        get() = spacing.coerceIn(PageStyle.MIN_SPACING, PageStyle.MAX_SPACING)

    companion object {
        val DEFAULT_PATTERN_COLOR = Rgba(150, 150, 150, 64)
    }
}

class InfiniteDocument(
    var dpi: Int = PageSize.DEFAULT_DPI,
    var path: String? = null,
    var displayName: String? = null,
    dirty: Boolean = false,
    var background: CanvasBackground = CanvasBackground(),
    val waypoints: MutableList<Waypoint> = mutableListOf(),
    var lastView: Waypoint? = null,
    var created: Long? = null,
) {
    var bodyRevision:Long=0L
        internal set
    var dirty:Boolean=dirty
        set(value) {
            if(value) bodyRevision=nextRevision(bodyRevision)
            field=value
        }
    private val mapDirty = com.xnotes.map.MapModel.Listener { this.dirty = true }

    var map: com.xnotes.map.MapModel = com.xnotes.map.MapModel().also { it.addListener(mapDirty) }
        set(value) {
            field.removeListener(mapDirty)
            field = value
            value.addListener(mapDirty)
        }

    var snapshotOwnerToken:Any=Any()
        internal set
    var identity: com.xnotes.format.BundleIdentity = com.xnotes.format.BundleIdentity()
        set(value) {
            if(field!=value) bodyRevision=nextRevision(bodyRevision)
            field=value
        }

    interface Listener {
        fun onItemAdded(item: CanvasItem) {}
        fun onItemRemoved(item: CanvasItem) {}

        fun onItemChanged(item: CanvasItem) {}

        fun onSyncChanged(items: List<CanvasItem>) {}

        fun onOrderChanged() {}

        fun onReset() {}
    }

    var savedLayerIds: Map<CanvasItem, String?>? = null
        internal set
    fun layerIdForWrite(item: CanvasItem): String? = savedLayerIds?.get(item) ?: item.layerId
    val layers = com.xnotes.core.model.DrawingLayers()
    val editableItems: List<CanvasItem> get() = items.filter(layers::editable)

    var listener: Listener? = null

    private val backing = ArrayList<CanvasItem>()

    val items: List<CanvasItem> get() = backing

    val index = SpatialIndex()

    private var order: MutableMap<CanvasItem, Int>? = null

    private var cachedContentBounds: Rect? = null
    private var contentBoundsValid = false

    val isEmpty: Boolean get() = backing.isEmpty()

    val itemCount: Int get() = backing.size

    val title: String
        get() = displayName?.let { Paths.stem(it) }
            ?: path?.let { Paths.stem(it) }
            ?: "Untitled"

    fun snapshotForWrite(fixedItems:Boolean=false): InfiniteDocument {
        val copy = InfiniteDocument(dpi, path, displayName, dirty, background, waypoints.toMutableList(), lastView, created)
        copy.identity = identity
        copy.layers.restore(layers.entries, layers.activeId)
        val members=if(fixedItems) backing.fixedWriteCopies(allowText=false) else backing
        copy.savedLayerIds = members.indices.associateBy({index->members[index]},{index->layerIdForWrite(backing[index])})
        copy.backing.addAll(members)
        // The map state is immutable, so the snapshot shares it; later edits swap the live model's state, never this one.
        copy.map = com.xnotes.map.MapModel(map.state, map.prunedCollapsed())
        // Copy last: construction/identity setters are not edits of this frozen body.
        copy.bodyRevision=bodyRevision
        copy.snapshotOwnerToken=snapshotOwnerToken
        return copy
    }

    fun add(item: CanvasItem) {
        layers.adopt(item)
        backing.add(item)
        index.insert(item)
        appendedDerived(item)
        listener?.onItemAdded(item)
        listener?.onOrderChanged()
    }

    fun add(at: Int, item: CanvasItem) {
        layers.adopt(item)
        backing.add(at.coerceIn(0, backing.size), item)
        index.insert(item)
        invalidateDerived()
        listener?.onItemAdded(item)
        listener?.onOrderChanged()
    }

    fun addAll(newItems: List<CanvasItem>) {
        if (newItems.isEmpty()) return
        for (item in newItems) {
            layers.adopt(item)
            backing.add(item)
            index.insert(item)
            appendedDerived(item)
            listener?.onItemAdded(item)
        }
        listener?.onOrderChanged()
    }

    fun remove(item: CanvasItem): Boolean {
        if (!backing.removeRef(item)) return false
        index.remove(item)
        invalidateDerived()
        listener?.onItemRemoved(item)
        listener?.onOrderChanged()
        return true
    }

    fun removeAll(gone: List<CanvasItem>) {
        var any = false
        for (item in gone) {
            if (!backing.removeRef(item)) continue
            index.remove(item)
            listener?.onItemRemoved(item)
            any = true
        }
        if (any) {
            invalidateDerived()
            listener?.onOrderChanged()
        }
    }

    fun replaceAll(newItems: List<CanvasItem>) {
        backing.clear()
        newItems.forEach(layers::adopt)
        backing.addAll(newItems)
        index.clear()
        for (item in backing) index.insert(item)
        invalidateDerived()
        listener?.onReset()
    }

    fun clear() = replaceAll(emptyList())

    fun replaceItem(item: CanvasItem, replacements: List<CanvasItem>): Int {
        val at = indexOfRef(item)
        if (at < 0) return -1
        backing.removeAt(at)
        index.remove(item)
        listener?.onItemRemoved(item)
        for (i in replacements.indices) {
            val fragment = replacements[i]
            backing.add(at + i, fragment)
            index.insert(fragment)
            listener?.onItemAdded(fragment)
        }
        invalidateDerived()
        listener?.onOrderChanged()
        return at
    }

    fun restoreItem(item: CanvasItem, replacements: List<CanvasItem>, at: Int) {
        for (fragment in replacements) {
            if (!backing.removeRef(fragment)) continue
            index.remove(fragment)
            listener?.onItemRemoved(fragment)
        }
        if (!containsRef(item)) {
            val slot = at.coerceIn(0, backing.size)
            backing.add(slot, item)
            index.insert(item)
            listener?.onItemAdded(item)
        }
        invalidateDerived()
        listener?.onOrderChanged()
    }

    fun containsRef(item: CanvasItem): Boolean = backing.any { it === item }

    fun holds(item: CanvasItem): Boolean = orderMap().containsKey(item)

    fun indexOfRef(item: CanvasItem): Int = backing.indexOfFirst { it === item }

    fun itemChanged(item: CanvasItem) {
        index.update(item)
        contentBoundsValid = false
        listener?.onItemChanged(item)
    }

    fun itemsChanged(changed: List<CanvasItem>) {
        for (item in changed) {
            index.update(item)
            listener?.onItemChanged(item)
        }
        if (changed.isNotEmpty()) contentBoundsValid = false
    }

    fun syncChanged(changed: List<CanvasItem>) {
        if (changed.isEmpty()) return
        val members = orderMap()
        val seen = identityMap<CanvasItem, Boolean>()
        val owned = ArrayList<CanvasItem>()
        for (item in changed) {
            if (members.containsKey(item) && seen.put(item, true) == null) owned.add(item)
        }
        if (owned.isNotEmpty()) listener?.onSyncChanged(owned)
    }

    fun visibleItems(rect: Rect): List<CanvasItem> = layers.ordered(itemsIn(rect))

    fun itemsIn(rect: Rect): List<CanvasItem> {
        val raw = ArrayList<CanvasItem>()
        index.queryRaw(rect, raw)
        if (raw.isEmpty()) return raw
        val pos = orderMap()
        raw.sortBy { pos[it] ?: 0 }
        val out = ArrayList<CanvasItem>(raw.size)
        var last: CanvasItem? = null
        for (item in raw) {
            if (item !== last) out.add(item)
            last = item
        }
        return out
    }

    fun contentBounds(): Rect? {
        if (contentBoundsValid) return cachedContentBounds
        var acc: Rect? = null
        for (item in backing) {
            val b = item.paintBounds()
            if (!b.isFinite()) continue
            acc = acc?.union(b) ?: b
        }
        cachedContentBounds = acc
        contentBoundsValid = true
        return acc
    }

    private fun orderMap(): MutableMap<CanvasItem, Int> {
        order?.let { return it }
        val map = identityMap<CanvasItem, Int>(backing.size * 2 + 1)
        for (i in backing.indices) map[backing[i]] = i
        order = map
        return map
    }

    private fun appendedDerived(item: CanvasItem) {
        order?.put(item, backing.size - 1)
        contentBoundsValid = false
    }

    private fun invalidateDerived() {
        order = null
        contentBoundsValid = false
    }

    companion object {
        const val EXTENSION = "xcanvas"
    }
}
