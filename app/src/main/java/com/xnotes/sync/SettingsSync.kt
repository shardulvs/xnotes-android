package com.xnotes.sync

import android.content.Context
import com.xnotes.platform.JsonStore
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Syncs config/settings.json via a hidden .xnote-config folder. Each key takes the side changed since the last sync; device-local keys never travel. */
object SettingsSync {
    const val REMOTE_DIR = ".xnote-config"
    const val REMOTE_FILE = "settings.json"
    private const val STATE_PATH = "$REMOTE_DIR/$REMOTE_FILE"

    /** Top-level settings keys that stay device-local (never pulled from the cloud). */
    private val LOCAL_TOP_KEYS = listOf("browse_root", "open_tabs")

    /** Preference keys that stay device-local: the cloud sync config itself and what this device hides. */
    private val LOCAL_PREF_KEYS = listOf(
        "cloud_service", "cloud_folders", "hidden_items", "show_hidden",
        "sync_auto", "sync_wifi_only", "sync_interval_minutes", "sync_on_app_open", "sync_on_app_close",
    )

    private const val RECENT_DOCS = "recent_docs"
    private const val RECENT_PATHS = "recent_paths"
    /** As many as the explorer's Recent keeps. */
    private const val RECENT_MAX = 40

    /** Reconciles the settings blob. [localUris] maps note paths to document uris so recents can travel. Returns true if local settings were replaced. */
    fun sync(context: Context, storage: CloudStorage, rootId: String, state: SyncState, localUris: Map<String, String>): Boolean {
        val store = JsonStore.settings(context)
        val localPaths = localUris.entries.associate { (path, uri) -> docId(uri) to path }
        fun portableOf(full: JSONObject) = portableOf(full, localPaths)
        val localFile = File(File(context.filesDir, "config"), "settings.json")
        val localMod = if (localFile.exists()) localFile.lastModified() else 0L
        val baseFile = File(File(context.filesDir, "config"), "settings_sync_base.json")

        val configFolder = storage.list(rootId).folders.firstOrNull { it.name == REMOTE_DIR }
        val remote = configFolder?.let { f ->
            storage.list(f.id).files.firstOrNull { it.name == REMOTE_FILE }
        }
        val st = state.get(STATE_PATH)

        if (remote == null) {
            if (localMod == 0L) return false // nothing local to publish yet
            val folderUuid = configFolder?.id ?: storage.ensureFolderPath(rootId, listOf(REMOTE_DIR))
            val portable = portableOf(store.read())
            val bytes = portable.toString().toByteArray()
            val sent = storage.upload(folderUuid, REMOTE_FILE, bytes, localMod)
            state.put(STATE_PATH, SyncState.Entry(sent.id, sent.lastModified, localMod, bytes.size.toLong()))
            baseFile.writeText(withoutRecents(portable).toString())
            return false
        }

        val localChanged = st == null || localMod != st.localModified
        val remoteChanged = st == null || remote.lastModified != st.remoteLastModified
        if (!localChanged && !remoteChanged) return false
        val base = runCatching { JSONObject(baseFile.readText()) }.getOrNull()
        val incoming = if (remoteChanged) JSONObject(String(storage.download(remote))) else null
        // The live settings, not the file, read right before they are replaced: a change the editor made since must not be lost.
        val local = LiveSettings.get(com.xnotes.settings.SettingsRepository(context)).toJson()
        val localPortable = withoutRecents(portableOf(local))
        val merged = if (incoming == null) localPortable else mergeSettings(base, localPortable, withoutRecents(incoming))

        var replaced = false
        if (incoming != null) {
            val full = merge(local, merged)
            full.put(RECENT_DOCS, mergedRecents(localUris, local.optJSONArray(RECENT_DOCS), incoming.optJSONArray(RECENT_PATHS)))
            LiveSettings.set(Settings.fromJson(full))
            store.write(full)
            replaced = true
        }
        val newMod = if (localFile.exists()) localFile.lastModified() else localMod
        if (incoming == null || !sameJson(merged, withoutRecents(incoming))) {
            val out = portableOf(store.read()).toString().toByteArray()
            val sent = storage.upload(configFolder!!.id, REMOTE_FILE, out, newMod)
            runCatching { storage.trashFile(remote.id) }
            state.put(STATE_PATH, SyncState.Entry(sent.id, sent.lastModified, newMod, out.size.toLong()))
        } else {
            state.put(STATE_PATH, SyncState.Entry(remote.id, remote.lastModified, newMod, remote.size))
        }
        baseFile.writeText(merged.toString())
        return replaced
    }

    /** Per key, also inside "prefs": local when it changed since [base], else cloud. No base (new device) means cloud wins. */
    internal fun mergeSettings(base: JSONObject?, local: JSONObject, remote: JSONObject): JSONObject {
        fun pick(b: JSONObject?, l: JSONObject, r: JSONObject, key: String): Any? {
            val lv = l.opt(key)
            val changedHere = b != null && !sameValue(lv, b.opt(key))
            return if (changedHere || !r.has(key)) lv else r.opt(key)
        }
        val out = JSONObject()
        for (key in (local.keys().asSequence() + remote.keys().asSequence()).toSet()) {
            val l = local.optJSONObject(key)
            val r = remote.optJSONObject(key)
            val v = if (key == "prefs" && l != null && r != null) {
                val b = base?.optJSONObject(key)
                JSONObject().also { p -> for (k in (l.keys().asSequence() + r.keys().asSequence()).toSet()) pick(b, l, r, k)?.let { p.put(k, it) } }
            } else pick(base, local, remote, key)
            v?.let { out.put(key, it) }
        }
        return out
    }

    private fun withoutRecents(o: JSONObject) = JSONObject(o.toString()).apply { remove(RECENT_PATHS) }

    private fun sameJson(a: JSONObject, b: JSONObject) = canonical(a) == canonical(b)

    private fun sameValue(a: Any?, b: Any?) = canonical(a) == canonical(b)

    private fun canonical(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { "\"$it\":${canonical(v.opt(it))}" }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.opt(it)) }
        is String -> JSONObject.quote(v)
        is Number -> v.toDouble().toString()
        else -> v.toString()
    }

    /** The settings JSON with device-local fields stripped and recents as paths under the notes folder, for upload. */
    private fun portableOf(full: JSONObject, localPaths: Map<String, String>): JSONObject {
        val out = JSONObject(full.toString())
        for (k in LOCAL_TOP_KEYS) out.remove(k)
        out.optJSONObject("prefs")?.let { p -> for (k in LOCAL_PREF_KEYS) p.remove(k) }
        val paths = JSONArray()
        out.optJSONArray(RECENT_DOCS)?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                val path = localPaths[docId(r.optString("uri"))] ?: continue
                paths.put(JSONObject().put("path", path).put("name", r.optString("name")).put("opened", r.optLong("opened")))
            }
        }
        out.remove(RECENT_DOCS)
        out.put(RECENT_PATHS, paths)
        return out
    }

    /** This device's recents with the other device's (paths found here), newest open of each document first. */
    private fun mergedRecents(localUris: Map<String, String>, local: JSONArray?, incoming: JSONArray?): JSONArray {
        val byDoc = LinkedHashMap<String, JSONObject>()
        fun add(r: JSONObject) {
            val key = docId(r.optString("uri"))
            val had = byDoc[key]
            if (had == null || r.optLong("opened") > had.optLong("opened")) byDoc[key] = r
        }
        local?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(::add) }
        incoming?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                val uri = localUris[r.optString("path")] ?: continue
                add(JSONObject().put("uri", uri).put("name", r.optString("name")).put("opened", r.optLong("opened")))
            }
        }
        return JSONArray(byDoc.values.sortedByDescending { it.optLong("opened") }.take(RECENT_MAX))
    }

    private fun docId(uri: String): String =
        runCatching { android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(uri)) }.getOrDefault(uri)

    /** The incoming cloud settings, with this device's local-only fields kept as-is. */
    private fun merge(local: JSONObject, incoming: JSONObject): JSONObject {
        val out = JSONObject(incoming.toString())
        out.remove(RECENT_PATHS)
        for (k in LOCAL_TOP_KEYS) {
            if (local.has(k)) out.put(k, local.get(k)) else out.remove(k)
        }
        val localPrefs = local.optJSONObject("prefs")
        if (localPrefs != null) {
            val outPrefs = out.optJSONObject("prefs") ?: JSONObject().also { out.put("prefs", it) }
            for (k in LOCAL_PREF_KEYS) if (localPrefs.has(k)) outPrefs.put(k, localPrefs.get(k))
        }
        return out
    }
}
