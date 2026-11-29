package com.xnotes.ui

import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddPage
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.model.Bookmark
import com.xnotes.core.model.Document
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.deepCopy
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageStyle
import com.xnotes.core.text.FlowPos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How a picked file is imported: as a PDF, image or extracted text note, or opened as-is when it is already a note. */
enum class ImportKind {
    PDF, IMAGE, TEXT, OPEN,

    /** An e-book, copied in as it is and read in the reader. */
    BOOK;

    companion object {
        /** The document extensions the "Import file" action understands (for the picker + UI hint). */
        val IMPORT_EXTENSIONS = listOf("pdf", "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg",
            "tex", "txt", "md", "markdown", "csv", "rtf", "html", "htm", "xml", "epub", "fb2", "mobi", "azw", "azw3", "prc", "docx", "xlsx", "pptx", "ppt", "odt")

        private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "heif")
        private val TEXT_EXT = setOf("tex", "txt", "md", "markdown", "csv", "rtf", "html", "htm", "xml", "docx", "xlsx", "pptx", "ppt", "odt")

        /** Classify a picked file by extension (then mime) into the importer that should handle it. */
        fun classify(name: String, mime: String?): ImportKind {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext == "xnote" || ext == "xcanvas" -> OPEN
                ext == "pdf" || mime == "application/pdf" -> PDF
                com.xnotes.core.util.ReaderKind.isBook(name) -> BOOK
                ext in IMAGE_EXT || mime?.startsWith("image/") == true -> IMAGE
                ext in TEXT_EXT || mime?.startsWith("text/") == true -> TEXT
                else -> TEXT // best effort for unknown types
            }
        }
    }
}

/** A page [pageW] wide as tall as the image at [imgFile] needs (within 1:4 either way), the image
 *  filling it edge to edge; null when the file is not an image. IO. */
private fun Editor.imagePage(imgFile: java.io.File, pageW: Double): Page? {
    val size = imageCodec.probeFile(imgFile.path) ?: return null
    if (size.width <= 0 || size.height <= 0) return null
    val pageH = (pageW * size.height.toDouble() / size.width).coerceIn(pageW * 0.25, pageW * 4.0)
    val page = Page(pageW, pageH)
    page.items.add(ImageItem(ImageData(imgFile, size.width, size.height), Rect(0.0, 0.0, pageW, pageH)).also { it.paper = true })
    return page
}

/** A new single-page note holding the image at [imgFile] edge to edge. IO. */
internal fun Editor.imageDocument(imgFile: java.io.File): Document? {
    val page = imagePage(imgFile, settings.prefs.newPagePixels().first) ?: return null
    val doc = Document(dpi = state.document.dpi)
    doc.pages.add(page)
    stampNewNoteDefaults(doc)
    return doc
}

/** Imports [file] as a new .xnote whose flow text holds its content. Markdown keeps its formatting, other formats become plain paragraphs. Returns its URI. IO. */
fun Editor.createTextNoteFile(treeUri: String, parentDocId: String, rawName: String, file: java.io.File, sourceName: String, mime: String): String? {
    val doc = textDocument(file, sourceName.ifEmpty { rawName }, mime) ?: return null
    val docName = uniqueDocumentName(treeUri, parentDocId, rawName, com.xnotes.core.util.DocumentKind.NOTE)
    return createNoteFile(treeUri, parentDocId, docName) { codec.write(doc, it) { importCancelled.get() } }
}

/** A new note whose flow text holds [file]'s content (named [name] for its type), paginated; null when it will not read. IO. */
private fun Editor.textDocument(file: java.io.File, name: String, mime: String): Document? {
    val ext = name.substringAfterLast('.', "").lowercase()
    val isMarkdown = ext == "md" || ext == "markdown" || mime == "text/markdown" || mime == "text/x-markdown"
    val doc = blankDocument()
    stampNewNoteDefaults(doc)
    val paragraphs: List<com.xnotes.core.text.Paragraph> = if (isMarkdown) {
        val text = runCatching { file.readText() }.getOrDefault("")
        com.xnotes.core.text.MarkdownParser.parse(text, newTableDefaults.style)
    } else {
        (com.xnotes.platform.DocImport.extract(file, name, mime) ?: return null)
            .map { com.xnotes.core.text.Paragraph().apply { runs.add(com.xnotes.core.text.Run(it)) } }
    }
    if (paragraphs.isNotEmpty()) {
        doc.flow.paragraphs.clear()
        doc.flow.paragraphs.addAll(paragraphs)
        paginateFlow(doc)
    }
    return doc
}

/** Append pages (sized like the last) until [doc]'s flow text stops overflowing past the real pages. */
private fun Editor.paginateFlow(doc: Document) {
    if (doc.flow.isEmpty) return
    var guard = 0
    while (guard++ < 4000) {
        val frame = flowLayout.layout(doc.flow, doc.pages.map { com.xnotes.core.text.PageBox(it.width, it.height, it.textMargins) }, doc.dpi)
        val need = frame.extraPagesNeeded
        if (need <= 0) break
        val last = doc.pages.last()
        repeat(need) { doc.pages.add(Page(last.width, last.height)) }
    }
}

// --- putting one note or file into another ---

/** Builds the picked [staged] file into a note whose files live in this editor's dirs, so they outlive the staged copy. Null if unreadable. IO. */
private fun Editor.buildImportedDocument(kind: ImportKind, staged: java.io.File, sourceName: String, mime: String): Document? {
    fun keep(dir: java.io.File, suffix: String) =
        java.io.File.createTempFile("imp", suffix, dir).also { staged.copyTo(it, overwrite = true) }
    return when (kind) {
        ImportKind.PDF -> {
            val file = keep(pdfDir, ".pdf")
            val source = com.xnotes.platform.PdfSource.open(file)
            lastImportError = source.openError
            if (source.pageCount == 0) {
                source.close()
                file.delete()
                return null
            }
            try { com.xnotes.platform.PdfImporter.import(source, state.document.dpi) } finally { source.close() }
        }
        ImportKind.IMAGE -> imageDocument(keep(imageDir, "." + sourceName.substringAfterLast('.', "img")))
        ImportKind.TEXT, ImportKind.BOOK -> textDocument(staged, sourceName, mime)
        ImportKind.OPEN -> runCatching { java.io.FileInputStream(staged).use { codec.read(it, pdfDir, imageDir) } }.getOrNull()
    }
}

/** Where [appendDocument] finds the source's PDF pages: [file] becomes the note's PDF (the source's,
 *  or both merged, the source's pages [offset] on). */
private class PdfPlan(val file: java.io.File?, val offset: Int)

/** Join [src]'s PDF onto [target]'s when both have one; when that fails, bake [src]'s PDF pages into images. IO. */
private fun Editor.planPdf(target: java.io.File?, src: Document): PdfPlan {
    val srcPdf = src.pdfFile
    if (srcPdf == null || src.pages.none { it.pdfPage != null }) return PdfPlan(null, 0)
    if (target == null) return PdfPlan(srcPdf, 0)
    val baseSizes = pdfPageSizes(target)
    val extraSizes = pdfPageSizes(srcPdf)
    val out = java.io.File.createTempFile("merged", ".pdf", pdfDir)
    if (baseSizes == null || extraSizes == null ||
        !com.xnotes.platform.PdfJoin.append(appContext, target, srcPdf, out, baseSizes, extraSizes) { false }
    ) {
        out.delete()
        flattenForeignPdfPages(src.pages, srcPdf)
        return PdfPlan(null, 0)
    }
    return PdfPlan(out, baseSizes.size / 2)
}

/** Every page's size in points (width, height pairs) of the PDF at [file]; null when it will not open. IO. */
private fun Editor.pdfPageSizes(file: java.io.File): FloatArray? {
    val source = com.xnotes.platform.PdfSource.open(file)
    return try { source.allPageSizePoints() } finally { source.close() }
}

/** Add the image read from [uri] (named [name]) as a page of its own before page [at], undoably. */
suspend fun Editor.insertImagePage(uri: android.net.Uri, name: String, at: Int): Boolean {
    val doc = state.document
    val width = doc.pages.getOrNull((at - 1).coerceAtLeast(0))?.width ?: settings.prefs.newPagePixels().first
    val page = withContext(Dispatchers.IO) {
        runCatching {
            val file = java.io.File.createTempFile("page", "." + name.substringAfterLast('.', "img"), imageDir)
            appContext.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: return@runCatching null
            imagePage(file, width)
        }.getOrNull()
    } ?: return false
    if (state.document !== doc) return false
    val i = at.coerceIn(0, doc.pages.size)
    history.push(AddPage(doc, page, i).also { it.redo() })
    afterPageEdit()
    goToPage(i)
    return true
}

/** Copy the picked file at [uri] in and build it as a note; null when it will not read. IO. */
private fun Editor.readImport(uri: String, name: String, mime: String): Document? {
    lastImportError = null
    val staged = runCatching {
        appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.let { stageImport(it) }
    }.getOrNull() ?: return null
    return try {
        buildImportedDocument(ImportKind.classify(name, mime), staged, name, mime)
    } finally {
        staged.delete()
    }
}

/** Put the file at [uri] into the open note before page [at], as one undoable step. */
suspend fun Editor.importIntoOpenNote(uri: String, name: String, mime: String, at: Int): Boolean {
    // A PDF joins the note's own source PDF, which reports its own errors.
    if (ImportKind.classify(name, mime) == ImportKind.PDF) {
        insertPdfAfter(at - 1, uri)
        return true
    }
    importCancelled.set(false)
    importing = true
    val doc = state.document
    val prepared = try {
        withContext(Dispatchers.IO) { readImport(uri, name, mime)?.let { it to planPdf(doc.pdfFile, it) } }
    } finally {
        importing = false
    }
    val (src, plan) = prepared ?: return false
    if (state.document !== doc) return false
    val pdfBefore = doc.pdfFile
    history.push(appendDocument(doc, src, at, plan) { rebuildPdfSource() })
    if (doc.pdfFile != pdfBefore) rebuildPdfSource()
    afterPageEdit()
    goToPage(at.coerceIn(0, doc.pages.lastIndex))
    return true
}

/** Append the file at [uri] to the end of the note at [noteUri], open or not. */
suspend fun Editor.importIntoNoteFile(noteUri: String, uri: String, name: String, mime: String): Boolean {
    val open = state.document.path
    if (open != null && isSameDocument(open, noteUri)) return importIntoOpenNote(uri, name, mime, state.document.pages.size)
    importCancelled.set(false)
    importing = true
    return try {
        withContext(Dispatchers.IO) {
            val target = readNote(noteUri) ?: return@withContext false
            val src = readImport(uri, name, mime) ?: return@withContext false
            appendDocument(target, src, target.pages.size, planPdf(target.pdfFile, src)) {}
            writeDocument(noteUri, target)
        }
    } finally {
        importing = false
    }
}

/** The notes under the browse root that still hold shapes from earlier n-notes versions; null without a root. */
suspend fun Editor.scanForkShapes(): List<com.xnotes.platform.NotePorter.Found>? {
    val root = browseRoot ?: return null
    return withContext(Dispatchers.IO) { porter.scan(root) }
}

/** Rewrite [found] in today's shape kinds, leaving alone what [isOpen] says is open somewhere. */
suspend fun Editor.portForkShapes(
    found: List<com.xnotes.platform.NotePorter.Found>,
    isOpen: (String) -> Boolean,
    onProgress: (Int, Int) -> Unit,
): com.xnotes.platform.NotePorter.Result = withContext(Dispatchers.IO) { porter.port(found, isOpen, onProgress) }

/** True when this editor shows the note or canvas at [uri]. */
fun Editor.hasOpen(uri: String): Boolean {
    val shown = if (canvasOpen) infiniteOrNull?.document?.path else state.document.path.takeIf { noteOpen }
    return shown != null && isSameDocument(shown, uri)
}

private fun Editor.readNote(uri: String): Document? = runCatching {
    appContext.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { codec.read(it, pdfDir, imageDir) }
}.getOrNull()

/** Encode [doc] in full first, then replace the file at [uri], so a failed encode never truncates it. IO. */
private fun Editor.writeDocument(uri: String, doc: Document): Boolean = runCatching {
    val tmp = java.io.File.createTempFile("merge", ".xnote", saveTmpDir)
    try {
        java.io.FileOutputStream(tmp).use { codec.write(doc, it) }
        appContext.contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")?.use { out ->
            java.io.FileInputStream(tmp).use { it.copyTo(out) }
        } ?: return@runCatching false
        true
    } finally {
        tmp.delete()
    }
}.getOrDefault(false)

/** Puts [src]'s pages into [target] before page [at], as one undo step. A source PDF merges in so pages stay vector; flow text starts on the first page put in. */
private fun Editor.appendDocument(target: Document, src: Document, at: Int, plan: PdfPlan, onPdfSwap: () -> Unit): Command {
    val cmds = ArrayList<Command>()
    val insertAt = at.coerceIn(0, target.pages.size)
    if (plan.file != null && plan.file != target.pdfFile) {
        cmds.add(com.xnotes.core.history.SetPdfFile(target, target.pdfFile, plan.file, onPdfSwap))
        target.pdfFile = plan.file
    }
    src.pages.forEachIndexed { k, p ->
        val page = p.deepCopy(textMeasurer)
        page.style = page.style.over(src.style)
        page.pdfPage = page.pdfPage?.let { it + plan.offset }
        cmds.add(AddPage(target, page, insertAt + k).also { it.redo() })
    }
    src.bookmarks.forEach { target.bookmarks.add(Bookmark(it.page + insertAt, it.label)) }
    target.templates = src.templates + target.templates
    if (!src.flow.isEmpty) cmds.addAll(appendFlow(target, src, insertAt))
    return CompositeCommand(cmds)
}

/** Follow [target]'s flowing text with [src]'s, padded with blank lines so it starts on page
 *  [firstPage], then add pages for whatever overflows. Returns the applied commands. */
private fun Editor.appendFlow(target: Document, src: Document, firstPage: Int): List<Command> {
    val flow = target.flow
    val paras = flow.paragraphs
    val removed = if (flow.isEmpty) paras.toList() else emptyList()
    val index = paras.size - removed.size
    val incoming = src.flow.paragraphs.map { it.deepCopy() }
    // Try the text in place and add blank lines ahead of it until its first line reaches its page:
    // most of a page at a time while it is pages short, then a line at a time.
    repeat(removed.size) { paras.removeAt(index) }
    paras.addAll(index, incoming)
    flow.touch()
    val pad = ArrayList<com.xnotes.core.text.Paragraph>()
    var guard = 0
    while (guard++ < 400) {
        val frame = flowLayout.layout(flow, target.pages.map { com.xnotes.core.text.PageBox(it.width, it.height, it.textMargins) }, target.dpi)
        val (page, caret) = frame.caretRect(FlowPos(index + pad.size, 0)) ?: break
        if (page >= firstPage) break
        val pageH = target.pages.getOrNull(page)?.height ?: break
        val lines = if (page < firstPage - 1) ((pageH / caret.h.coerceAtLeast(1.0)) * 0.9).toInt().coerceAtLeast(1) else 1
        val blanks = List(lines) { com.xnotes.core.text.Paragraph() }
        paras.addAll(index, blanks)
        pad.addAll(blanks)
        flow.touch()
    }
    // Put the flow back and apply it all as one splice, so one undo takes the padding with the text.
    repeat(pad.size + incoming.size) { paras.removeAt(index) }
    paras.addAll(index, removed)
    val splice = com.xnotes.core.history.FlowSplice(flow, index, removed, pad + incoming).also { it.redo() }
    val cmds = arrayListOf<Command>(splice)
    val before = target.pages.size
    paginateFlow(target)
    for (i in before until target.pages.size) cmds.add(AddPage(target, target.pages[i], i))
    return cmds
}

private fun PageStyle.over(base: PageStyle) = PageStyle(
    pageColor = pageColor ?: base.pageColor,
    template = template ?: base.template,
    patternColor = patternColor ?: base.patternColor,
    spacing = spacing ?: base.spacing,
    accentColor = accentColor ?: base.accentColor,
    params = params ?: base.params,
    colors = colors ?: base.colors,
    textColor = textColor,
)
