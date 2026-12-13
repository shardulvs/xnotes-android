package com.xnotes.platform

import com.xnotes.core.util.DocKeys
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DocMetaStore(private val store: JsonStore) {

    class Meta(val pages: Int, val pdf: Boolean, val modified: Long)

    private val metas: HashMap<String, Meta> = load()
    private val writer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "doc-meta").apply { isDaemon = true } }
    private var scheduled = false

    private fun load(): HashMap<String, Meta> {
        val out = HashMap<String, Meta>()
        val o = store.read()
        for (key in o.keys()) {
            val m = o.optJSONObject(key) ?: continue
            out[key] = Meta(m.optInt("pages", 0), m.optBoolean("pdf", false), m.optLong("modified", 0L))
        }
        return out
    }

    @Synchronized
    fun get(key: String, modified: Long): Meta? = metas[key]?.takeIf { it.modified == modified }

    @Synchronized
    fun latest(key: String): Meta? = metas[key]

    @Synchronized
    fun put(key: String, meta: Meta) {
        val old = metas[key]
        if (old != null && old.pages == meta.pages && old.pdf == meta.pdf && old.modified == meta.modified) return
        metas[key] = meta
        writeSoon()
    }

    @Synchronized
    fun rekeyTree(from: String, to: String) {
        val moves = metas.keys.mapNotNull { k -> DocKeys.moved(k, from, to)?.let { k to it } }
        if (moves.isEmpty()) return
        val values = moves.map { (old, _) -> metas.remove(old) }
        moves.forEachIndexed { i, (_, new) -> values[i]?.let { metas[new] = it } }
        writeSoon()
    }

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean) {
        if (metas.keys.removeAll(predicate)) writeSoon()
    }

    @Synchronized
    fun clear() {
        metas.clear()
        writeSoon()
    }

    // Called with the lock held. A change after a write took its snapshot schedules the next write.
    private fun writeSoon() {
        if (scheduled) return
        scheduled = true
        writer.schedule({ store.write(takeSnapshot()) }, WRITE_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    @Synchronized
    private fun takeSnapshot(): JSONObject {
        scheduled = false
        val o = JSONObject()
        for ((k, m) in metas) o.put(k, JSONObject().put("pages", m.pages).put("pdf", m.pdf).put("modified", m.modified))
        return o
    }

    private companion object {
        const val WRITE_DELAY_MS = 1500L
    }
}
