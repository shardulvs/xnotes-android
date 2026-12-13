package com.xnotes.platform

import android.content.Context
import org.json.JSONObject
import java.io.File

class JsonStore(private val file: File) {

    fun writeChecked(obj: JSONObject): Boolean {
        val tmp = File(file.parentFile, "${file.name}.pending")
        return try {
            file.parentFile?.mkdirs()
            java.io.FileOutputStream(tmp).use { stream ->
                stream.write(obj.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (_: Exception) {
            false
        } finally {
            tmp.delete()
        }
    }

    fun read(): JSONObject = try {
        if (file.exists()) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
    } catch (_: Exception) {
        JSONObject()
    }

    fun write(obj: JSONObject) { writeChecked(obj) }

    companion object {
        fun settings(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "settings.json"))

        fun viewStates(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "view_states.json"))

        fun createdTimes(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "created_times.json"))

        fun audioPositions(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "audio_positions.json"))

        fun docMeta(context: Context): JsonStore =
            JsonStore(File(File(context.filesDir, "config"), "doc_meta.json"))
    }
}
