package com.xnotes.core.model

import com.xnotes.core.audio.RecordingIds
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.pal.TextMeasurer

class PageCargo private constructor(
    private val pages: List<Page>,
    private val looks: List<Pair<PageStyle, PageMargins>>,
    val dpi: Int,
    val pdfIndices: List<Int>,
    private val templates: Map<String, String>,
    private val templatePackages: Map<String, com.xnotes.core.pal.AssetFile>,
    val bookmarks: List<Bookmark>,
    val cover: Boolean,
) {
    var pdf: com.xnotes.core.pal.AssetFile? = null

    val size: Int get() = pages.size

    fun unpack(target: Document, pdfBase: Int?, measurer: TextMeasurer): List<Page> {
        val k = target.dpi.toDouble() / dpi
        val at = pdfIndices.withIndex().associate { it.value to it.index }
        val copies = pages.mapIndexed { i, src ->
            src.deepCopy(measurer).also { page ->
                page.style = looks[i].first
                page.margins = looks[i].second
                page.pdfPage = src.pdfPage?.let { at[it] }?.let { n -> pdfBase?.let { it + n } }
                if (page.pdfPage == null) page.pdfTurn = 0
                if (k != 1.0) rescale(page, k)
            }
        }
        val items = copies.flatMap { it.items }
        val rids = items.filterIsInstance<AudioItem>().mapTo(HashSet()) { it.rid }
        for (item in items) if (item.sync?.rid?.let { it !in rids } == true) item.sync = null
        RecordingIds.adopt(items, target.pages.flatMap { it.items }, moves = true)
        target.templates = templates.filterKeys { it !in target.templates } + target.templates
        target.templatePackages = templatePackages.filterKeys { it !in target.templatePackages } + target.templatePackages
        return copies
    }

    fun unpackHome(home: Document, measurer: TextMeasurer): List<Page> {
        val copies = pages.map { it.deepCopy(measurer) }
        RecordingIds.adopt(copies.flatMap { it.items }, home.pages.flatMap { it.items }, moves = true)
        return copies
    }

    companion object {

        fun pack(doc: Document, indices: List<Int>, measurer: TextMeasurer): PageCargo {
            val picked = indices.filter { it in doc.pages.indices }.distinct().sorted()
            val pages = picked.map { doc.pages[it].deepCopy(measurer) }
            val looks = picked.map { doc.pages[it].bakedStyle(doc) to doc.pages[it].resolvedMargins(doc) }
            val keys = looks.mapNotNullTo(HashSet()) { it.first.template }
            val bookmarks = doc.bookmarks.mapNotNull { b -> picked.indexOf(b.page).takeIf { it >= 0 }?.let { Bookmark(it, b.label) } }
            val cover = picked.firstOrNull() == 0 && doc.pages.firstOrNull()?.cover == true
            return PageCargo(
                pages, looks, doc.dpi, pages.mapNotNull { it.pdfPage }.distinct(),
                doc.templates.filterKeys { it in keys }, doc.templatePackages.filterKeys { it in keys },
                bookmarks, cover,
            )
        }

        private fun rescale(page: Page, k: Double) {
            page.width *= k
            page.height *= k
            page.rooms = Rooms.scaled(page.rooms, k)
            val t = Affine.scaleAbout(Pt.ZERO, k, k)
            for (item in page.items) item.applyTransform(t)
            page.style.spacing?.let { page.style = page.style.copy(spacing = it * k) }
        }
    }
}

fun Page.bakedStyle(doc: Document): PageStyle {
    val template = resolvedTemplate(doc)
    return PageStyle(
        pageColor = style.pageColor ?: doc.style.pageColor,
        template = template,
        patternColor = style.patternColor ?: doc.style.patternColor?.takeIf { sharesNoteTemplate(doc, template) },
        spacing = style.spacing ?: doc.style.spacing?.takeIf { sharesNoteTemplate(doc, template) },
        accentColor = style.accentColor ?: doc.style.accentColor?.takeIf { sharesNoteTemplate(doc, template) },
        params = resolvedParams(doc).ifEmpty { null },
        colors = resolvedColors(doc).ifEmpty { null },
    )
}

private fun sharesNoteTemplate(doc: Document, template: String): Boolean =
    (doc.style.template ?: PageTemplates.NONE) == template
