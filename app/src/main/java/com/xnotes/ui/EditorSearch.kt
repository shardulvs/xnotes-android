package com.xnotes.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.canvas.SearchTints
import com.xnotes.core.model.Page
import com.xnotes.core.model.TextItem
import com.xnotes.core.search.SearchCorpus
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchResults
import com.xnotes.core.search.SearchSession
import com.xnotes.core.search.SearchText
import com.xnotes.core.search.TypedText
import com.xnotes.core.search.UiThread
import com.xnotes.platform.PdfSource
import java.util.concurrent.Executor

/** Side-panel search session coordinator for [Editor], holding Compose-observable query and hit state. */
internal class EditorSearch(
    private val worker: Executor,
    private val tints: SearchTints,
    private val currentPageIndex: () -> Int,
    private val flowStamp: () -> Long,
    private val pages: () -> List<Page>,
    private val pdfSource: () -> PdfSource?,
    private val typedTexts: () -> List<TypedText>,
) {
    var query by mutableStateOf("")
        private set
    var matchCase by mutableStateOf(false)
        private set
    var wholeWords by mutableStateOf(false)
        private set
    var results by mutableStateOf<SearchResults?>(null)
        private set
    var current by mutableStateOf<SearchHit?>(null)
        private set

    private var session: SearchSession? = null
    private var scanFrom = 0
    private var keepHit: SearchHit? = null
    private var stampSeen = 0L
    private var revealNext = false

    private val uiThread = object : UiThread {
        private val handler = Handler(Looper.getMainLooper())
        override fun post(r: Runnable) { handler.post(r) }
        override fun postDelayed(r: Runnable, delayMs: Long) { handler.postDelayed(r, delayMs) }
        override fun cancel(r: Runnable) { handler.removeCallbacks(r) }
    }

    private fun corpus(src: PdfSource?) = object : SearchCorpus {
        override fun pdfPages(): IntArray = pages().let { ps -> IntArray(ps.size) { ps[it].pdfKey ?: -1 } }
        override fun typedTexts(): List<TypedText> = typedTexts()
        override fun pdfText(index: Int): SearchText? = src?.searchText(index)
    }

    fun openSession() {
        if (session != null) return
        session = SearchSession(corpus(pdfSource()), uiThread, worker).also { it.onResults = ::onResults }
        stampSeen = computeStamp()
        runSearch(now = true)
    }

    fun closeSession() {
        session?.close()
        session = null
        results = null
        current = null
        keepHit = null
        tints.show(null, null)
    }

    fun reopenIfActive() {
        if (session == null) return
        closeSession()
        openSession()
    }

    fun searchFor(text: String) {
        if (text == query) return
        query = text
        runSearch(now = false)
    }

    fun toggleMatchCase() {
        matchCase = !matchCase
        runSearch(now = true)
    }

    fun toggleWholeWords() {
        wholeWords = !wholeWords
        runSearch(now = true)
    }

    fun step(forward: Boolean) {
        val r = results ?: return
        if (r.count == 0) return
        val i = current?.let(r::indexOf)?.takeIf { it >= 0 }
        val next = when {
            i == null -> r.firstFrom(currentPageIndex())?.takeIf { it >= 0 } ?: 0
            forward -> (i + 1) % r.count
            else -> (i - 1 + r.count) % r.count
        }
        showHit(r.hit(next))
    }

    fun showHit(hit: SearchHit) {
        current = hit
        revealNext = false
        tints.show(results, hit)
        tints.reveal(hit)
    }

    fun refreshIfDirty() {
        if (session == null) return
        val stamp = computeStamp()
        if (stamp == stampSeen) return
        stampSeen = stamp
        runSearch(now = false, keep = current)
    }

    private fun runSearch(now: Boolean, keep: SearchHit? = null) {
        val s = session ?: return
        keepHit = keep
        revealNext = keep == null
        scanFrom = keep?.page ?: currentPageIndex()
        s.search(SearchQuery(query, matchCase, wholeWords), scanFrom, now)
    }

    private fun onResults(r: SearchResults?) {
        results = r
        val was = current
        if (r == null) {
            current = null
        } else if (was == null || r.indexOf(was) < 0) {
            val keep = keepHit
            val kept = keep?.let { k -> r.hitsOn(k.page).firstOrNull { it.target == k.target && it.sourceStart == k.sourceStart } }
            val i = if (kept != null) r.indexOf(kept) else r.firstFrom(scanFrom)
            current = if (i != null && i >= 0) r.hit(i) else null
            if (current != null) keepHit = null
        }
        val hit = current
        tints.show(r, hit)
        if (revealNext && hit != null) {
            revealNext = false
            tints.reveal(hit)
        }
    }

    private fun computeStamp(): Long {
        var stamp = flowStamp()
        for (p in pages()) {
            stamp = stamp * 31 + System.identityHashCode(p) + (p.pdfKey ?: -1)
            for (item in p.items) {
                if (item is TextItem) stamp = stamp * 31 + System.identityHashCode(item) + item.text.hashCode()
            }
        }
        return stamp
    }
}
