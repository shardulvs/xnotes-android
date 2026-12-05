package com.xnotes.platform.sync

import com.xnotes.core.sync.HelperMerge
import org.json.JSONArray
import org.json.JSONObject

/**
 * The helper files' own formats, as the explorer writes them, read for an entry merge and written
 * back the same way: colour codes and colour names as maps, pins as a list.
 */
internal object HelperFiles {

    /** [mine] and [theirs], versions of the helper file [name], merged over [base]; null when one does not read. */
    fun merge(name: String, base: String?, mine: String, theirs: String, mineNewer: Boolean): String? = runCatching {
        when (name) {
            "pins.json" -> {
                val merged = HelperMerge.lists(base?.let(::pins), pins(mine), pins(theirs))
                JSONObject().put("version", 1).put("pins", JSONArray(merged)).toString()
            }
            "colors.json", "color-names.json" -> {
                val field = if (name == "colors.json") "colors" else "names"
                val merged = HelperMerge.maps(base?.let { map(it, field) }, map(mine, field), map(theirs, field), mineNewer)
                JSONObject().put("version", 1).put(field, JSONObject().apply { for ((k, v) in merged) put(k, v) }).toString()
            }
            else -> null
        }
    }.getOrNull()

    private fun pins(text: String): List<String> {
        val a = JSONObject(text).optJSONArray("pins") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    private fun map(text: String, field: String): Map<String, String> {
        val o = JSONObject(text).optJSONObject(field) ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optString(it) }
    }
}
