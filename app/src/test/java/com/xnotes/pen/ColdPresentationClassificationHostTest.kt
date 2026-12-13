package com.xnotes.pen

import com.xnotes.canvas.ViewOverrides
import com.xnotes.core.model.Document
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.model.NativeRestoreHint
import com.xnotes.platform.LegacySessionWrite
import com.xnotes.platform.SessionStore
import com.xnotes.ui.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest=Config.NONE,sdk=[35])
class ColdPresentationClassificationHostTest {
    private fun field(editor:Editor,name:String)=Editor::class.java.getDeclaredField(name).apply {isAccessible=true}.get(editor)
    private fun directory(editor:Editor)=field(editor,"sessionDir") as File
    private suspend fun seed(f:EditorPageCopyFixture):Document {
        val document=Document.blank().apply {dirty=false}
        withContext(Dispatchers.IO) {
            val store=SessionStore(directory(f.editor),f.codec,File(f.root,"pdf").apply {mkdirs()},File(f.root,"assets").apply {mkdirs()})
            assertEquals(LegacySessionWrite.SAVED,store.saveChecked(document,
                SessionStore.Metadata(null,null,false,1.0,0.0,0.0,false,ViewOverrides())))
        }
        return document
    }
    private suspend fun write(f:EditorPageCopyFixture,value:LastPresentation) {
        val store=LastPresentationStore(f.context.filesDir)
        assertTrue(store.write(value))
    }
    private suspend fun newEditor(f:EditorPageCopyFixture) {
        withContext(Dispatchers.Main) {
            val scope=field(f.editor,"autosaveScope") as CoroutineScope
            scope.cancel();scope.coroutineContext[Job]?.join()
        }
        withContext(Dispatchers.Main) {f.editor=Editor(f.context)}
    }

    @Test fun absentIsTheOnlyColdClassificationThatReadsTheLegacySession()=runParkingScenario {f->
        val document=seed(f)
        run {withContext(Dispatchers.Main) {
            val coordinator=ColdPresentationCoordinator(f.editor,ColdPresentationBootstrap())
            try {
                assertTrue(coordinator.bootstrap())
                assertTrue(f.editor.noteOpen);assertTrue(f.editor.requiresIndependentSave)
                assertEquals(document.identity.documentId,f.editor.visibleDocumentId)
            } finally {coordinator.close()}
        }}
    }

    @Test fun explicitHomeRemainsSafeAcrossAHostRebindEvenWithACompleteLegacyCache()=runParkingScenario {f->
        seed(f);write(f,LastPresentation.Home)
        val bootstrap=ColdPresentationBootstrap()
        run {
            withContext(Dispatchers.Main) {
                val first=ColdPresentationCoordinator(f.editor,bootstrap)
                try {assertTrue(first.bootstrap());assertFalse(f.editor.noteOpen)} finally {first.close()}
            }
            newEditor(f)
            withContext(Dispatchers.Main) {
                val rebound=ColdPresentationCoordinator(f.editor,bootstrap)
                try {assertTrue(rebound.bootstrap());assertFalse(f.editor.noteOpen)} finally {rebound.close()}
            }
        }
    }

    @Test fun retiredWorkspaceMarkersRestoreHomeAndNeverConsumeTheNativeCache() {
        for (state in listOf("map","mixed","network")) runParkingScenario {f->
            seed(f)
            val marker=File(f.context.filesDir,"last-presentation.json").apply {writeText(coldMarkerJson(state).toString())}
            val bytes=marker.readBytes();val cache=File(directory(f.editor),"document.xnote");val cached=cache.readBytes()
            val bootstrap=ColdPresentationBootstrap()
            repeat(2) {attempt->
                if(attempt>0) newEditor(f)
                withContext(Dispatchers.Main) {
                    val coordinator=ColdPresentationCoordinator(f.editor,bootstrap)
                    try {
                        assertTrue(coordinator.bootstrap());assertEquals(LastPresentation.Home,bootstrap.presentation)
                        assertFalse(f.editor.noteOpen);assertFalse(bootstrap.permitsLegacySession);assertNull(bootstrap.problem)
                    } finally {coordinator.close()}
                }
            }
            assertArrayEquals(bytes,marker.readBytes());assertArrayEquals(cached,cache.readBytes())
        }
    }

    @Test fun invalidAndFutureMarkersPreserveTheCacheWithoutLegacyFallbackOnHostRebind() {
        for(raw in listOf("damaged marker","{\"format\":\"xnotes-last-presentation\",\"version\":99,\"state\":\"home\"}"))
            runParkingScenario {f->
                seed(f)
                val marker=File(f.context.filesDir,"last-presentation.json").apply {writeText(raw)}
                val bytes=marker.readBytes();val cached=File(directory(f.editor),"document.xnote").readBytes()
                val bootstrap=ColdPresentationBootstrap()
                run {
                    withContext(Dispatchers.Main) {
                        val first=ColdPresentationCoordinator(f.editor,bootstrap)
                        try {
                            assertTrue(first.bootstrap());assertFalse(f.editor.noteOpen)
                            assertEquals(LastPresentation.Home,bootstrap.presentation)
                        } finally {first.close()}
                    }
                    newEditor(f)
                    withContext(Dispatchers.Main) {
                        val rebound=ColdPresentationCoordinator(f.editor,bootstrap)
                        try {
                            rebound.bootstrap();assertFalse(f.editor.noteOpen)
                            assertEquals(LastPresentation.Home,bootstrap.presentation)
                        } finally {rebound.close()}
                    }
                }
                assertArrayEquals(bytes,marker.readBytes())
                assertArrayEquals(cached,File(directory(f.editor),"document.xnote").readBytes())
            }
    }

    @Test fun failedTypedNativeStaysSafeOnRebindAndCanRetryTheSameEditorWithACorrectHint()=runParkingScenario {f->
        val document=seed(f)
        fun value(id:String)=LastPresentation.Native(listOf(ColdNativeSlot.Note(Pane.PRIMARY,
            NativeRestoreHint(id,null,DocumentKind.NOTE))),ColdNativeLayout(Pane.PRIMARY))
        write(f,value(UUID.randomUUID().toString()))
        val bootstrap=ColdPresentationBootstrap()
        run {
            withContext(Dispatchers.Main) {
                val first=ColdPresentationCoordinator(f.editor,bootstrap)
                try {
                    assertFalse(first.bootstrap());assertFalse(f.editor.noteOpen)
                    assertEquals(LastPresentation.Home,bootstrap.presentation)
                } finally {first.close()}
            }
            newEditor(f)
            withContext(Dispatchers.Main) {
                val rebound=ColdPresentationCoordinator(f.editor,bootstrap)
                try {
                    rebound.bootstrap();assertFalse(f.editor.noteOpen)
                    assertEquals(LastPresentation.Home,bootstrap.presentation)
                    write(f,value(document.identity.documentId))
                    assertTrue(rebound.bootstrap(retry=true))
                    assertTrue(f.editor.noteOpen);assertTrue(f.editor.requiresIndependentSave)
                    assertEquals(document.identity.documentId,f.editor.visibleDocumentId)
                    assertNull(bootstrap.problem)
                } finally {rebound.close()}
            }
        }
        assertEquals(0,f.writes.get())
    }
}
