package com.xnotes.platform

import com.xnotes.core.util.DocKeys
import org.json.JSONObject

class CreationTimeStore(private val store: JsonStore) {

    private val times: MutableMap<String, Long> = load()

    private fun load(): MutableMap<String, Long> {
        val out = HashMap<String, Long>()
        val o = store.read()
        for (key in o.keys()) out[key] = o.optLong(key, 0L)
        return out
    }

    @Synchronized
    fun get(key: String): Long? = times[key]

    @Synchronized
    fun stampMissing(stamps: Map<String, Long>) {
        var changed = false
        for ((k, t) in stamps) if (k !in times) { times[k] = t; changed = true }
        if (changed) store.write(toJson())
    }

    @Synchronized
    fun put(key: String, time: Long) {
        if (times[key] == time) return
        times[key] = time
        store.write(toJson())
    }

    @Synchronized
    fun rekeyTree(from: String, to: String) {
        val moves = times.keys.mapNotNull { k -> DocKeys.moved(k, from, to)?.let { k to it } }
        if (moves.isEmpty()) return
        val values = moves.map { (old, _) -> times.remove(old) }
        moves.forEachIndexed { i, (_, new) -> values[i]?.let { times[new] = it } }
        store.write(toJson())
    }

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean) {
        if (times.keys.removeAll(predicate)) store.write(toJson())
    }

    @Synchronized
    fun clear() {
        times.clear()
        store.write(JSONObject())
    }

    private fun toJson(): JSONObject {
        val o = JSONObject()
        for ((k, v) in times) o.put(k, v)
        return o
    }
}
