package com.xnotes.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class TabCache<T : Any>(private val scope: CoroutineScope, private val dispose: (T) -> Unit) {
    private class Slot<T>(var value: T? = null, var job: Job? = null)
    private val slots = linkedMapOf<String, Slot<T>>()
    private val worker = Dispatchers.IO.limitedParallelism(1)

    @Synchronized fun contains(uri: String) = uri in slots

    @Synchronized fun retain(uris: Set<String>) {
        slots.keys.filterNot(uris::contains).forEach(::drop)
    }

    @Synchronized fun prepare(uri: String, read: (() -> Unit) -> T?): Job {
        drop(uri)
        if (slots.size >= 2) drop(slots.keys.first())
        val slot = Slot<T>()
        slots[uri] = slot
        slot.job = scope.launch(worker) {
            val result = try { read { ensureActive() } } catch (_: Exception) { null }
            val accepted = synchronized(this@TabCache) {
                if (slots[uri] === slot) {
                    if (result == null) slots.remove(uri) else slot.value = result
                }
                slots[uri] === slot
            }
            if (!accepted && result != null) dispose(result)
        }
        return requireNotNull(slot.job)
    }

    // Only one open can own the mutable model and its extracted files.
    @Synchronized fun take(uri: String): T? {
        val slot = slots.remove(uri) ?: return null
        slot.job?.cancel()
        return slot.value
    }

    private fun drop(uri: String) {
        take(uri)?.let { value -> scope.launch(Dispatchers.IO) { dispose(value) } }
    }
}
