package com.xnotes.format

import com.xnotes.core.FakeImageCodec
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.model.CellStyle
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.TableItem
import com.xnotes.core.model.TableLines
import com.xnotes.core.shapes.ShapeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class TableBoxCodecTest {

    private val notes = DocumentCodec(FakeImageCodec(), FakeTextMeasurer())

    private fun bytesOf(doc: Document) = ByteArrayOutputStream().also { notes.write(doc, it) }.toByteArray()

    private fun manifestOf(bundle: ByteArray): String = ZipInputStream(ByteArrayInputStream(bundle)).use { zis ->
        generateSequence { zis.nextEntry }.first { it.name == "manifest.json" }
        zis.readBytes().decodeToString()
    }

    private fun read(manifest: String): Document {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("manifest.json"))
            it.write(manifest.toByteArray())
            it.closeEntry()
        }
        return notes.read(ByteArrayInputStream(out.toByteArray()), imageDir = Files.createTempDirectory("table-img").toFile())
    }

    private fun grid() = TableItem(Rect(10.0, 20.0, 200.0, 100.0), listOf(0.25, 0.75), listOf(0.5, 0.3, 0.2), Rgba(1, 2, 3))

    @Test fun aTableSavesAsAShapeAndComesBackAsATable() {
        val doc = Document().also { it.pages += Page(400.0, 400.0).also { p -> p.items += grid() } }
        val bytes = bytesOf(doc)
        assertTrue(manifestOf(bytes).contains("\"kind\":\"shape\""))
        val t = notes.read(ByteArrayInputStream(bytes), imageDir = Files.createTempDirectory("table-img").toFile()).pages.single().items.single() as TableItem
        assertEquals(Rect(10.0, 20.0, 200.0, 100.0), t.rect)
        assertEquals(listOf(0.25, 0.75), t.colFractions)
        assertEquals(listOf(0.5, 0.3, 0.2), t.rowFractions)
    }

    @Test fun aTableWhoseTableKeyIsDroppedReadsAsItsGrid() {
        val doc = Document().also { it.pages += Page(400.0, 400.0).also { p -> p.items += grid() } }
        val manifest = manifestOf(bytesOf(doc))
        val stripped = manifest.replace(Regex(",\"table\":\\{[^{}]*\\}"), "")
        assertFalse(stripped == manifest)
        val s = read(stripped).pages.single().items.single() as ShapeItem
        assertEquals(ShapeKind.POLYLINE, s.shape)
        assertEquals("border, one column line and two row lines", 4, s.path!!.size)
        assertEquals(Rect(10.0, 20.0, 200.0, 100.0), s.box)
    }

    @Test fun anOldTableKindStillReadsAndBadSizesAreDropped() {
        val t = read(
            """{"format":"xnote","pages":[{"width":400,"height":400,"items":[
              {"kind":"table","rect":[0,0,100,50],"cols":[1,-1,3,0],"rows":[2],"stroke_rgba":[0,0,0,255],"stroke_width":2}
            ]}]}""",
        ).pages.single().items.single() as TableItem
        assertEquals(listOf(0.25, 0.75), t.colFractions)
        assertEquals(listOf(1.0), t.rowFractions)
    }

    @Test fun aConnectorWithANullPointStillSaves() {
        val doc = read(
            """{"format":"xnote","pages":[{"width":400,"height":400,"items":[
              {"kind":"shape","shape":"polyline","start":[0,0],"end":[20,20],"stroke_rgba":[0,0,0,255],"stroke_width":2,
               "points":[[0,0],[10,0],[],[20,20]],"connector":{"routing":"future"}}
            ]}]}""",
        )
        val c = doc.pages.single().items.single() as ConnectorItem
        assertTrue(c.waypoints.none { it.x.isNaN() })
        bytesOf(doc)
    }

    @Test fun aPolygonWithANullPointKeepsItsFill() {
        val s = read(
            """{"format":"xnote","pages":[{"width":400,"height":400,"items":[
              {"kind":"shape","shape":"polygon","start":[0,0],"end":[20,20],"stroke_rgba":[0,0,0,255],"stroke_width":2,
               "fill_rgba":[9,9,9,255],"points":[[0,0],[20,0],[],[20,20]]}
            ]}]}""",
        ).pages.single().items.single() as ShapeItem
        assertEquals(ShapeKind.POLYGON, s.shape)
        assertEquals(Rgba(9, 9, 9, 255), s.fillRgba)
    }

    @Test fun onlyAPageSizedImageIsTakenForPaper() {
        fun image(w: Double) = ImageItem(ImageData(File.createTempFile("img", null).apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }, 10, 10), Rect(0.0, 0.0, w, 400.0))
        val doc = Document().also {
            it.pages += Page(400.0, 400.0).also { p -> p.items += image(400.0) }
            it.pages += Page(400.0, 400.0).also { p -> p.items += image(300.0) }
        }
        val back = notes.read(ByteArrayInputStream(bytesOf(doc)), imageDir = Files.createTempDirectory("table-img").toFile())
        assertTrue((back.pages[0].items.single() as ImageItem).paper)
        assertFalse((back.pages[1].items.single() as ImageItem).paper)
    }

    @Test fun aTablesFrameComesBack() {
        val style = BoxStyle(Rgba(10, 20, 30, 80), Rgba(200, 0, 0), 3.0, 16.0)
        val table = TableItem(Rect(0.0, 0.0, 200.0, 100.0), listOf(0.5, 0.5), listOf(0.5, 0.5), Rgba(0, 0, 0)).also { it.box = style; it.lines = TableLines(dashed = true, dashGap = 5.0, neon = true, neonStrength = 0.9) }
        val doc = Document().also { it.pages += Page(400.0, 400.0).also { p -> p.items += table } }
        val bytes = ByteArrayOutputStream().also { notes.write(doc, it) }.toByteArray()
        val back = notes.read(ByteArrayInputStream(bytes), imageDir = Files.createTempDirectory("table-img").toFile())
        val t = back.pages.single().items.single() as TableItem
        assertEquals(style, t.box)
        assertEquals(TableLines(dashed = true, dashGap = 5.0, neon = true, neonStrength = 0.9), t.lines)
    }

    @Test fun styledCellsComeBackAndFollowInsertedAndRemovedLines() {
        val table = TableItem.create(Rect(0.0, 0.0, 300.0, 300.0), 3, 3, Rgba(0, 0, 0))
        val red = CellStyle(fill = Rgba(255, 0, 0))
        val ringed = CellStyle(border = Rgba(0, 0, 255), borderWidth = 2.5)
        table.setCell(0, 0, red)
        table.setCell(2, 1, ringed)
        val doc = Document().also { it.pages += Page(400.0, 400.0).also { p -> p.items += table } }
        val bytes = ByteArrayOutputStream().also { notes.write(doc, it) }.toByteArray()
        val t = notes.read(ByteArrayInputStream(bytes), imageDir = Files.createTempDirectory("table-img").toFile()).pages.single().items.single() as TableItem
        assertEquals(mapOf((0 to 0) to red, (2 to 1) to ringed), t.cells)
        t.insertColumn(0)
        t.removeRows(1..1)
        assertEquals(mapOf((0 to 1) to red, (1 to 2) to ringed), t.cells)
        t.removeColumns(1..1)
        assertEquals(mapOf((1 to 1) to ringed), t.cells)
    }
}
