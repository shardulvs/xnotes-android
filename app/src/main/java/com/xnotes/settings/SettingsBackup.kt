package com.xnotes.settings

import org.json.JSONObject

object SettingsBackup {

    const val FORMAT = "xnotes-settings"
    const val VERSION = 1

    private val DEVICE_SETTINGS = setOf(
        "browse_root", "sidebar_visible", "backstage_rail", "pinned_folders", "folder_views", "recent_docs",
        "last_folder", "render_scale", "finger_draw_auto_checked",
    )

    private val DEVICE_PREFS = setOf(
        "cache_memory_mb", "tab_cache_mb", "disable_front_buffering", "start_fullscreen", "code_theme_path", "code_theme_name", "page_template_pdf",
    )

    fun portable(settings: JSONObject): JSONObject {
        val out = JSONObject(settings.toString())
        for (k in DEVICE_SETTINGS) out.remove(k)
        out.optJSONObject("prefs")?.let { p -> for (k in DEVICE_PREFS) p.remove(k) }
        return out
    }

    fun merged(current: JSONObject, incoming: JSONObject): JSONObject {
        val out = JSONObject(current.toString())
        for (k in incoming.keys()) {
            if (k in DEVICE_SETTINGS) continue
            if (k == "prefs") {
                val mine = out.optJSONObject("prefs") ?: JSONObject()
                val theirs = incoming.optJSONObject("prefs") ?: continue
                for (pk in theirs.keys()) if (pk !in DEVICE_PREFS) mine.put(pk, theirs.get(pk))
                out.put("prefs", mine)
            } else {
                out.put(k, incoming.get(k))
            }
        }
        return out
    }
}
