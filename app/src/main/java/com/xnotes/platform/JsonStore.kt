package com.xnotes.platform

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Reads and atomically writes a single UTF-8 JSON file (PAL §11). Failure
 * tolerant: a missing/corrupt file yields an empty object on [read], while [readResult]
 * and [writeChecked] let security stores distinguish corruption or failed writes.
 */
class JsonStore(private val file: File) {

    sealed interface ReadResult {
        data object Missing : ReadResult
        data class Ok(val json: JSONObject) : ReadResult
        data object Corrupt : ReadResult
    }

    fun read(): JSONObject = when (val res = readResult()) {
        is ReadResult.Ok -> res.json
        else -> JSONObject()
    }

    fun readResult(): ReadResult = try {
        if (!file.exists()) ReadResult.Missing
        else ReadResult.Ok(JSONObject(file.readText(Charsets.UTF_8)))
    } catch (_: Exception) {
        ReadResult.Corrupt
    }

    fun write(obj: JSONObject) {
        writeChecked(obj)
    }

    fun writeChecked(obj: JSONObject): Boolean {
        return try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (tmp.renameTo(file)) {
                true
            } else {
                val backup = if (file.exists()) File(file.parentFile, "${file.name}.bak") else null
                if (backup != null) {
                    backup.delete()
                    if (!file.renameTo(backup)) return false
                }
                if (tmp.renameTo(file)) {
                    backup?.delete()
                    true
                } else {
                    backup?.renameTo(file)
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        /** The app's per-user settings file under the private config directory. */
        fun settings(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "settings.json"))

        /** Per-note view state (zoom/scroll) for folder notes, under the private config directory. */
        fun viewStates(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "view_states.json"))

        /** App-tracked creation times for explorer items, under the private config directory. */
        fun createdTimes(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "created_times.json"))

        /** Where playback stood in each recording, under the private config directory. */
        fun audioPositions(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "audio_positions.json"))

        /** Page counts and PDF flags the explorer read from notes, under the private config directory. */
        fun docMeta(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "doc_meta.json"))

        /** Lock digests and protected keys; kept in noBackupFilesDir so backups never carry secrets. */
        fun locks(context: Context): JsonStore =
            JsonStore(File(File(context.noBackupFilesDir, "config"), "locks.json"))
    }
}
