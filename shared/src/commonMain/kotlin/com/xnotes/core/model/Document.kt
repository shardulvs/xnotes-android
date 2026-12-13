package com.xnotes.core.model

import com.xnotes.core.util.nextRevision
import kotlin.concurrent.Volatile
import com.xnotes.core.text.TextFlow
import com.xnotes.core.util.Paths

data class Bookmark(var page: Int, var label: String)

class PageMarks(val bookmarks: List<Pair<Int, Bookmark>>, val breaks: List<com.xnotes.core.text.Paragraph>) {
    companion object {
        val NONE = PageMarks(emptyList(), emptyList())
    }
}

class Document(
    val pages: MutableList<Page> = mutableListOf(),
    var dpi: Int = PageSize.DEFAULT_DPI,
    var path: String? = null,
    var displayName: String? = null,
    dirty: Boolean = false,
    var pdfFile: com.xnotes.core.pal.AssetFile? = null,
    val bookmarks: MutableList<Bookmark> = mutableListOf(),
    var style: PageStyle = PageStyle(),
    var margins: PageMargins = PageMargins(),
    val flow: TextFlow = TextFlow(),
    var created: Long? = null,
    var templates: Map<String, String> = emptyMap(),
    var templatePackages: Map<String, com.xnotes.core.pal.AssetFile> = emptyMap(),
    var newPageSize: PageSizeChoice? = null,
) {
    @Volatile var bodyRevision:Long=0L
        internal set
    var dirty:Boolean=dirty
        set(value) {
            if(value) bodyRevision=nextRevision(bodyRevision)
            field=value
        }
    var hasReferenceAnchors:Boolean=false
        set(value) {
            if(field!=value) bodyRevision=nextRevision(bodyRevision)
            field=value
        }
    var pageReferenceScope:PageReferenceScope?=null
        internal set
    var snapshotOwnerToken:Any=Any()
        internal set
    var isWriteSnapshot:Boolean=false
        internal set
    var identity: com.xnotes.format.BundleIdentity = com.xnotes.format.BundleIdentity()
        set(value) {
            if(field!=value) bodyRevision=nextRevision(bodyRevision)
            field=value
        }

    var bodyStartPage: Int? = null

    var compactedOnLoad = false

    var omittedOnCopy = 0

    val title: String
        get() = displayName?.let { Paths.stem(it) }
            ?: path?.let { Paths.stem(it) }
            ?: "Untitled"

    val hasPdf: Boolean get() = pdfFile != null

    fun addPage(width: Double, height: Double, pdfPage: Int? = null): Page {
        val page = Page(width, height, pdfPage = pdfPage)
        pages.add(page)
        dirty = true
        return page
    }

    fun insertPage(page: Page, index: Int, marks: PageMarks = PageMarks.NONE): Int {
        val at = index.coerceIn(0, pages.size)
        pages.add(at, page)
        for (mark in bookmarks) if (mark.page >= at) mark.page++
        for ((slot, mark) in marks.bookmarks) bookmarks.add(slot.coerceIn(0, bookmarks.size), mark.also { it.page = at })
        for (para in flow.paragraphs) para.breakToPage?.let { if (it >= at) para.breakToPage = it + 1 }
        for (para in marks.breaks) para.breakToPage = at
        return at
    }

    fun removePage(page: Page): PageMarks {
        val at = pages.indexOfFirst { it === page }
        if (at < 0) return PageMarks.NONE
        pages.removeAt(at)
        val taken = bookmarks.withIndex().filter { it.value.page == at }.map { it.index to it.value }
        for ((slot, _) in taken.asReversed()) bookmarks.removeAt(slot)
        for (mark in bookmarks) if (mark.page > at) mark.page--
        val breaks = flow.paragraphs.filter { it.breakToPage == at }
        for (para in flow.paragraphs) para.breakToPage?.let { if (it > at) para.breakToPage = it - 1 }
        return PageMarks(taken, breaks)
    }

    fun blankPageSize(previous: Page?): Pair<Double, Double> =
        newPageSize?.pixels(dpi)
            ?: previous?.let { it.width to it.height }
            ?: PageSize.A4.pixels(Orientation.PORTRAIT, dpi)

    companion object {
        const val DEFAULT_NEW_PAGES = 1

        fun blank(
            count: Int = DEFAULT_NEW_PAGES,
            size: PageSize = PageSize.A4,
            orientation: Orientation = Orientation.PORTRAIT,
            dpi: Int = PageSize.DEFAULT_DPI,
        ): Document {
            val doc = Document(dpi = dpi)
            repeat(count) { doc.pages.add(Page.blank(size, orientation, dpi)) }
            return doc
        }

        fun blankPixels(
            count: Int = DEFAULT_NEW_PAGES,
            width: Double,
            height: Double,
            dpi: Int = PageSize.DEFAULT_DPI,
        ): Document {
            val doc = Document(dpi = dpi)
            repeat(count) { doc.pages.add(Page(width, height)) }
            return doc
        }
    }
}
