package com.xnotes.platform

import com.xnotes.core.pdf.PageText
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PageTextCache(private val read: (Int) -> PageText?) {
    private val pages = LinkedHashMap<Int, PageText>(CAPACITY + 1, 0.75f, true)

    private val wanted = AtomicInteger(-1)

    private val prefetching = AtomicBoolean(false)

    private val workerLock = Any()
    private var worker: ExecutorService? = null

    @Volatile private var closed = false

    fun peek(index: Int): PageText? = synchronized(pages) { pages[index] }

    fun prefetch(index: Int) {
        if (closed || index < 0 || peek(index) != null) return
        wanted.set(index)
        if (prefetching.compareAndSet(false, true) && !submit(::prefetchPass)) prefetching.set(false)
    }

    fun request(index: Int, onReady: (PageText?) -> Unit) {
        peek(index)?.let { return onReady(it) }
        submit { if (!closed) load(index).let { if (!closed) onReady(it) } }
    }

    fun get(index: Int): PageText? = if (closed) null else load(index)

    fun close() {
        closed = true
        synchronized(workerLock) { runCatching { worker?.shutdownNow() } }
        synchronized(pages) { pages.clear() }
    }

    fun closeAndAwait() {
        close()
        awaitClosedExecutor(synchronized(workerLock) {worker})
        synchronized(pages) {pages.clear()}
    }

    private fun prefetchPass() {
        try {
            while (!closed) {
                val index = wanted.get()
                if (index < 0) break
                load(index)
                wanted.compareAndSet(index, -1)
            }
        } finally {
            prefetching.set(false)
            // A prefetch that came as the pass was ending gets a pass of its own.
            wanted.get().let { if (!closed && it >= 0) prefetch(it) }
        }
    }

    private fun load(index: Int): PageText? {
        peek(index)?.let { return it }
        val text = read(index) ?: return null
        synchronized(pages) {
            pages[index] = text
            if (pages.size > CAPACITY) pages.remove(pages.keys.first())
        }
        return text
    }

    private fun submit(task: () -> Unit): Boolean = synchronized(workerLock) {
        if (closed) return false
        val w = worker ?: Executors.newSingleThreadExecutor { r ->
            Thread(r, "xnotes-pdf-text").apply { isDaemon = true }
        }.also { worker = it }
        runCatching { w.execute(task) }.isSuccess
    }

    companion object {
        const val CAPACITY = 4
    }
}
