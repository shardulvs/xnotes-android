package com.xnotes.pen

import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.system.StructTimespec
import java.io.FileDescriptor
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.storage.NotebookStorage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], shadows = [TabCacheHostTest.RegularFile::class])
class TabCacheHostTest {
    @Implements(Os::class)
    class RegularFile {
        companion object {
            @JvmStatic @Implementation fun fstat(fd: FileDescriptor): StructStat {
                val time = StructTimespec(1, 1)
                return StructStat(1, 1, OsConstants.S_IFREG, 1, 0, 0, 0, 100, time, time, time, 1, 1)
            }
        }
    }

    @Test fun switchingBackAdoptsThePreparedBodyUnlessTheFileChanged() = runParkingScenario { f ->
        val storage = NotebookStorage(f.context)
        NotebookStorage::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, storage)
        val note = Document(mutableListOf(Page(500.0, 500.0)))
        fun write() = f.source.outputStream().use { f.codec.write(note, it) }
        fun directories() = File(f.context.filesDir, "noteimg").listFiles().orEmpty().filter { it.name.startsWith("open-") }.toSet()
        write()
        f.seed(f.target)
        try {
            withContext(Dispatchers.Main) {
                val editor = f.editor
                val tabs = editor.tabs
                tabs.turn(true)
                editor.openAsync(f.sourceUri, "source.xnote")
                tabs.sync()
                assertEquals(note.identity, editor.state.document.identity)
                suspend fun leave() {
                    editor.openAsync(f.targetUri, "target.xnote")
                    val before = directories()
                    val scope = editor.javaClass.getDeclaredField("autosaveScope").apply { isAccessible = true }.get(editor) as kotlinx.coroutines.CoroutineScope
                    val jobs = scope.coroutineContext[Job]!!
                    val existing = jobs.children.toSet()
                    tabs.sync()
                    jobs.children.filterNot { it in existing }.toList().forEach { it.join() }
                    assertEquals(1, (directories() - before).size)
                }
                leave()
                val prepared = directories()
                editor.openAsync(f.sourceUri, "source.xnote")
                assertEquals(note.identity, editor.state.document.identity)
                assertEquals(prepared, directories())
                tabs.sync()
                leave()
                note.addPage(300.0, 300.0)
                withContext(Dispatchers.IO) { write() }
                editor.openAsync(f.sourceUri, "source.xnote")
                assertEquals(2, editor.state.document.pages.size)
                tabs.turn(false)
            }
        } finally { storage.registry.close() }
    }
}
