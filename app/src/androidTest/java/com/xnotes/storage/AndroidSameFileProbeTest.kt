package com.xnotes.storage

import android.net.Uri
import androidx.core.content.FileProvider
import com.xnotes.pen.PenTestRunner
import com.xnotes.format.BundleIdentity
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class AndroidSameFileProbeTest {
    @Test fun tabVersionAcceptsAReopenedDescriptorAndRejectsAnIdenticalReplacement() {
        val context = PenTestRunner.instance.targetContext
        val dir = File(context.cacheDir, "share/tab-version-${UUID.randomUUID()}")
        check(dir.mkdirs())
        try {
            val source = File(dir, "note.xnote")
            ZipOutputStream(source.outputStream()).use { BundleIdentity().write(it) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", source).toString()
            val storage = NotebookStorage.get(context)
            fun version() = requireNotNull(storage.readTab(uri) { stamp, stream ->
                assertEquals('P'.code, stream.read())
                stamp
            })
            val original = version()
            assertTrue(original.matches(version()))
            val copy = source.copyTo(File(dir, "copy.xnote"))
            check(copy.renameTo(source))
            assertFalse(original.matches(version()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun differentContentUrisForOneInodeMatchButAByteIdenticalCopyDoesNot() {
        val context = PenTestRunner.instance.targetContext
        val dir = File(context.cacheDir, "share/same-file-${UUID.randomUUID()}")
        check(dir.mkdirs())
        try {
            val source = File(dir, "original.xcanvas").apply { writeText("same bytes") }
            val copy = source.copyTo(File(dir, "copy.xcanvas"))
            fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file).toString()
            val probe = AndroidSameFileProbe(context.contentResolver)
            val alias = Uri.fromFile(source).toString()
            assertNotEquals(uri(source), alias)
            assertEquals(true, probe.sameFile(uri(source), alias))
            assertArrayEquals(source.readBytes(), copy.readBytes())
            assertEquals(false, probe.sameFile(uri(source), uri(copy)))
            assertNull(probe.sameFile(uri(source), uri(File(dir, "missing.xcanvas"))))
        } finally {
            dir.deleteRecursively()
        }
    }
}
