package com.xnotes.core.model

import com.xnotes.core.util.identityMap
import com.xnotes.core.pal.TextMeasurer

fun CanvasItem.deepCopy(measurer: TextMeasurer): CanvasItem = when (this) {
    is Stroke -> Stroke(this)
    is ImageItem -> ImageItem(image, rect, orientation, angle, flip, part)
    is AudioItem -> AudioItem(audio, rect, name, rid, measurer)
    // The shape is immutable, so the copy can share it; a copy starts covered.
    is TapeItem -> TapeItem(shape, rgba, pattern)
    is TextItem -> copy()
    is ShapeItem ->
        ShapeItem(
            shape, start, end, strokeRgba, strokeWidth, fillRgba, neon, neonStrength, path,
            dashed, dashLength, dashGap, rotation, adj.copyOf(), n, headStart, headEnd,
        ).also {
            it.flip = flip
            it.label = label
            it.labelAt = labelAt
        }
    is ConnectorItem ->
        ConnectorItem(routing, start, end, strokeRgba, strokeWidth, headStart, headEnd, dashed, dashLength, dashGap, neon, neonStrength).also {
            it.waypoints = waypoints
            it.elbow = elbow
            it.label = label
            it.labelAt = labelAt
        }
    else -> throw IllegalArgumentException("Unsupported independent object copy")
    // Carried, not reset: autosave snapshots the document through this, so dropping the lock here
    // would quietly unlock everything on the next save.
}.also {
    it.layerId = layerId
    it.locked = locked
    it.sync = sync
    it.group = group
}

fun List<CanvasItem>.deepCopyAll(measurer: TextMeasurer): List<CanvasItem> {
    val copies = identityMap<CanvasItem, CanvasItem>(size * 2)
    val out = map { item -> item.deepCopy(measurer).also { copies[item] = it } }
    fun regluedTo(e: ConnectorEnd): ConnectorEnd = e.target?.let { t -> copies[t]?.let { ConnectorEnd(e.at, it, e.point) } } ?: e.loose()
    for (c in out) {
        if (c !is ConnectorItem) continue
        c.start = regluedTo(c.start)
        c.end = regluedTo(c.end)
    }
    return out
}

fun Page.deepCopy(measurer: TextMeasurer): Page =
    Page(width, height, items.deepCopyAll(measurer).toMutableList(), pdfPage, style, margins, markups, pdfTurn, rooms).also { it.layers.restore(layers.entries, layers.activeId) }

fun Document.deepCopy(measurer: TextMeasurer): Document = Document(
    pages = pages.mapTo(mutableListOf()) { p -> p.deepCopy(measurer).also { it.cover = p.cover } },
    dpi = dpi,
    path = path,
    displayName = displayName,
    dirty = dirty,
    pdfFile = pdfFile,
    bookmarks = bookmarks.mapTo(mutableListOf()) { Bookmark(it.page, it.label) },
    style = style,
    margins = margins,
    // The flow must be cloned too or the autosave snapshot would race live edits.
    flow = flow.deepCopy(),
    created = created,
    templates = templates,
    templatePackages = templatePackages,
    newPageSize = newPageSize,
).also { it.bodyStartPage = bodyStartPage; it.identity = identity; if(hasReferenceAnchors) it.enableReferenceAnchors() }

fun Document.snapshot(): Document {
    prepareReferenceAnchors()
    return copyWriteSnapshot()
}

fun Document.fixedWriteSnapshot():Document {
    prepareReferenceAnchors()
    return copyWriteSnapshot(fixedItems=true)
}

fun Document.copyWriteSnapshot(fixedItems:Boolean=false):Document = Document(
    pages = pages.mapTo(mutableListOf()) { p ->
        val members=if(fixedItems) p.items.fixedWriteCopies(allowText=true) else ArrayList(p.items)
        Page(p.width, p.height, members, p.pdfPage, if(fixedItems) p.style.fixedWriteCopy() else p.style,
            p.margins, if(fixedItems) p.markups.map {it.fixedWriteCopy()} else p.markups,
            p.pdfTurn, if(fixedItems) p.rooms.toList() else p.rooms).also {
            it.cover = p.cover
            p.referenceIdentity.id?.let {id->it.referenceIdentity.restore(id)}
            it.referenceBinding=PageReferenceBinding(it.referenceIdentity,p.referenceBinding.scope)
            it.layers.restore(p.layers.entries, p.layers.activeId)
            it.savedLayerIds = members.indices.associateBy({index->members[index]},{index->p.layerIdForWrite(p.items[index])})
        }
    },
    dpi = dpi,
    path = path,
    displayName = displayName,
    dirty = dirty,
    pdfFile = pdfFile,
    bookmarks = bookmarks.mapTo(mutableListOf()) { Bookmark(it.page, it.label) },
    style = if(fixedItems) style.fixedWriteCopy() else style,
    margins = margins,
    flow = if(fixedItems) flow.fixedWriteCopy() else flow.deepCopy(),
    created = created,
    templates = if(fixedItems) templates.toMap() else templates,
    templatePackages = if(fixedItems) templatePackages.toMap() else templatePackages,
    newPageSize = newPageSize,
).also {
    it.bodyStartPage=bodyStartPage;it.identity=identity;it.hasReferenceAnchors=hasReferenceAnchors
    it.pageReferenceScope=pageReferenceScope;it.snapshotOwnerToken=snapshotOwnerToken;it.isWriteSnapshot=true
    // Copy last: construction/identity/marker setters must not advance the captured revision.
    it.bodyRevision=bodyRevision
}
