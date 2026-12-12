package com.xnotes.pen

import com.xnotes.platform.PdfSource
import com.xnotes.platform.renderDocx
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DocxImportTest {
    @Test fun isolatedConversionPreservesPagesAndOriginalAfterFailure() {
        val runner = PenTestRunner.instance
        val context = runner.targetContext
        val source = File.createTempFile("word", ".docx", context.cacheDir)
        val pdf = File.createTempFile("word", ".pdf", context.cacheDir)
        try {
            source.writeText("bad zip")
            assertFalse(renderDocx(context, source, pdf) { false })
            assertEquals(0L, pdf.length())
            val bytes = runner.context.assets.open("mixed.docx").use { it.readBytes() }
            source.writeBytes(bytes)
            assertFalse(renderDocx(context, source, pdf) { true })
            assertTrue(renderDocx(context, source, pdf) { false })
            assertArrayEquals(bytes, source.readBytes())
            val pages = PdfSource.open(pdf)
            try {
                assertEquals(2, pages.pageCount)
                val first = pages.searchText(0)!!.text
                assertTrue(first.contains("中文排版测试"))
                assertTrue(first.contains("Missing serif ABC"))
                assertTrue(first.contains("表格"))
                assertTrue(pages.searchText(1)!!.text.contains("第二页"))
            } finally {
                pages.closeAndAwait()
            }
        } finally {
            source.delete()
            pdf.delete()
        }
    }
}
