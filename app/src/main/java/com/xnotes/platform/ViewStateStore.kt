package com.xnotes.platform

import com.xnotes.canvas.ViewOverrides
import org.json.JSONObject

class ViewStateStore(private val store: JsonStore) {

    class View(val zoom: Double, val scrollX: Double, val scrollY: Double, val overrides: ViewOverrides, val fitWidth: Boolean = false)

    private val views: MutableMap<String, View> = load()

    private fun load(): MutableMap<String, View> {
        val out = HashMap<String, View>()
        val o = store.read()
        for (key in o.keys()) {
            val e = o.optJSONObject(key) ?: continue
            out[key] = View(
                e.optDouble("zoom", 0.0),
                e.optDouble("scrollX", 0.0),
                e.optDouble("scrollY", 0.0),
                ViewOverridesJson.read(e),
                e.optBoolean("fitWidth", false), // absent on every entry written before the flag existed
            )
        }
        return out
    }

    @Synchronized
    fun get(key: String): View? = views[key]

    @Synchronized
    fun put(key: String, zoom: Double, scrollX: Double, scrollY: Double, overrides: ViewOverrides, fitWidth: Boolean = false) {
        views[key] = View(zoom, scrollX, scrollY, overrides, fitWidth)
        store.write(toJson())
    }

    @Synchronized
    fun remove(key: String) {
        if (views.remove(key) != null) store.write(toJson())
    }

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean) {
        if (views.keys.removeAll(predicate)) store.write(toJson())
    }

    @Synchronized
    fun rekeyTree(from: String, to: String) {
        val moves = views.keys.mapNotNull { k -> com.xnotes.core.util.DocKeys.moved(k, from, to)?.let { k to it } }
        if (moves.isEmpty()) return
        val values = moves.map { (old, _) -> views.remove(old) }
        moves.forEachIndexed { i, (_, new) -> values[i]?.let { views[new] = it } }
        store.write(toJson())
    }

    @Synchronized
    fun clear() {
        views.clear()
        store.write(JSONObject())
    }

    private fun toJson(): JSONObject {
        val o = JSONObject()
        for ((k, v) in views) {
            val e = JSONObject().put("zoom", v.zoom).put("scrollX", v.scrollX).put("scrollY", v.scrollY)
            if (v.fitWidth) e.put("fitWidth", true) // written only when set, so older files read back unchanged
            o.put(k, ViewOverridesJson.write(e, v.overrides))
        }
        return o
    }
}
