package com.xnotes.storage

import android.system.StructStat
import android.system.StructTimespec
import com.xnotes.format.BundleIdentity
import com.xnotes.format.ZipTail
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class TabVersionTest {
    private val identity = BundleIdentity()

    private fun version(id: BundleIdentity = identity, inode: Long = 1, nanos: Long = 1, crc: Byte = 1, size: Long = 10): NotebookStorage.TabVersion {
        val time = StructTimespec(1, nanos)
        val stat = StructStat(1, inode, 0, 1, 0, 0, 0, 100, time, time, time, 1, 1)
        val entry = ZipTail.Entry("manifest.json", 8, 0, size, byteArrayOf(crc))
        return NotebookStorage.TabVersion(id, ZipTail.Directory(listOf(entry), 10), stat)
    }

    @Test fun manualBudgetCanExceedAutoButRespectsRemainingHeap() {
        val mb = 1L shl 20
        val heap = 512 * mb
        assertEquals(16 * mb, TabCacheBudget.limitBytes(0, heap, heap))
        assertEquals(32 * mb, TabCacheBudget.limitBytes(32, heap, heap))
        assertEquals(4 * mb, TabCacheBudget.limitBytes(4, heap, heap))
        assertEquals(2 * mb, TabCacheBudget.limitBytes(32, heap, 24 * mb))
        assertEquals(8, TabCacheBudget.automaticMb(192 * mb))
    }

    @Test fun sameLengthReplacementAndInPlaceEditsInvalidateTheTab() {
        val old = version()
        assertTrue(old.matches(version()))
        assertFalse(old.matches(version(id = BundleIdentity())))
        assertFalse(old.matches(version(inode = 2)))
        assertFalse(old.matches(version(nanos = 2)))
        assertFalse(old.matches(version(crc = 2)))
        assertTrue(old.fitsCache(0))
        assertFalse(version(size = 17L * 1024 * 1024).fitsCache(0))
    }
}
