package com.xnotes.canvas

import com.xnotes.core.FakeSurfaceFactory
import com.xnotes.core.model.Document
import com.xnotes.ui.theme.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialViewTest {

    private fun state(pages: Int): CanvasState =
        CanvasState(Document.blank(pages), FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 1000
            viewportH = 1400
            relayout()
        }

    @Test fun restoreReappliesViewEvenWhenZoomLocked() {
        val st = state(pages = 3)
        st.zoomLocked = true
        st.pendingInitialView = InitialView.Restore(zoom = 2.5, scrollX = 0.0, scrollY = 4000.0)
        st.establishInitialView()
        assertEquals(2.5, st.zoom, 1e-9)
        assertEquals(4000.0.coerceIn(0.0, st.maxScrollY()), st.scrollY, 1e-6)
        assertTrue(st.didInitialFit)
    }

    @Test fun openingAnotherDocumentDoesNotInheritTheView() {
        val st = state(pages = 5)
        st.pendingInitialView = InitialView.Restore(zoom = 4.0, scrollX = 0.0, scrollY = 9000.0)
        st.establishInitialView()

        st.document = Document.blank(2)
        st.relayout()
        st.pendingInitialView = InitialView.FitWidth
        st.didInitialFit = false
        st.establishInitialView()

        val fitWidth = (st.viewportW / st.contentW).coerceIn(CanvasState.MIN_ZOOM, CanvasState.MAX_ZOOM)
        assertEquals(fitWidth, st.zoom, 1e-9)
        assertNotEquals(4.0, st.zoom, 1e-6)
    }

    @Test fun setViewIgnoresZoomLock() {
        val st = state(pages = 1)
        st.zoomLocked = true
        st.setView(1.7, 0.0, 50.0)
        assertEquals(1.7, st.zoom, 1e-9)
    }

    @Test fun fitWidthRestoreRefitsANarrowerViewportAndKeepsTheContentPosition() {
        val wide = state(pages = 3)
        wide.pendingInitialView = InitialView.FitWidth
        wide.establishInitialView()
        val wideZoom = wide.zoom
        wide.scrollY = 1200.0
        assertTrue(wide.fitWidthActive)

        val narrow = state(pages = 3).apply { viewportW = 500; relayout() }
        narrow.pendingInitialView = InitialView.Restore(wideZoom, wide.scrollX, wide.scrollY, fitWidth = true)
        narrow.establishInitialView()

        val narrowFit = (narrow.viewportW / narrow.contentW).coerceIn(CanvasState.MIN_ZOOM, CanvasState.MAX_ZOOM)
        assertEquals(narrowFit, narrow.zoom, 1e-9)
        assertTrue(narrow.fitWidthActive)
        assertEquals(narrow.minScrollX(), narrow.scrollX, 1e-9)
        assertEquals((1200.0 * narrowFit / wideZoom).coerceIn(0.0, narrow.maxScrollY()), narrow.scrollY, 1e-6)
        assertTrue(narrow.didInitialFit)
    }

    @Test fun plainRestoreStillReappliesTheRememberedZoomInAnotherWidth() {
        val narrow = state(pages = 3).apply { viewportW = 500; relayout() }
        narrow.pendingInitialView = InitialView.Restore(zoom = 2.5, scrollX = 0.0, scrollY = 100.0)
        narrow.establishInitialView()
        assertEquals(2.5, narrow.zoom, 1e-9)
    }
}
