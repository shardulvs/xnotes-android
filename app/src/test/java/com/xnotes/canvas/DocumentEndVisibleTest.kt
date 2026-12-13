package com.xnotes.canvas

import com.xnotes.core.FakeSurfaceFactory
import com.xnotes.core.model.Document
import com.xnotes.ui.theme.Palette
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEndVisibleTest {

    private fun opened(pages: Int): CanvasState =
        CanvasState(Document.blank(pages), FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 1000
            viewportH = 1400
            relayout()
            establishInitialView()
        }

    @Test fun endHiddenAtTopOfLongDocument() {
        val st = opened(20)
        assertFalse(st.isDocumentEndVisible())
    }

    @Test fun endVisibleWhenScrolledToBottom() {
        val st = opened(20)
        st.scrollY = st.maxScrollY()
        assertTrue(st.isDocumentEndVisible())
    }

    @Test fun endVisibleForShortDocumentThatFits() {
        val st = opened(1)
        assertTrue(st.isDocumentEndVisible())
    }
}
