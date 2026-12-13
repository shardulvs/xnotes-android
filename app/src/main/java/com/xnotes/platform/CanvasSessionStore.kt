package com.xnotes.platform

import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.format.CanvasCodec
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

class CanvasSessionStore(private val dir: File, private val codec: CanvasCodec, private val imageDir: File) {

    init { LegacySessionBodyCandidates.cleanup(dir) }
    private val docFile = File(dir, "canvas.xcanvas")
    private val meta = JsonStore(File(dir, "canvas-session.json"))

    data class Metadata(val path:String?,val displayName:String?,val dirty:Boolean)

    fun exists(): Boolean = docFile.exists()

    fun save(document: InfiniteDocument, writeDocument: Boolean) {
        saveChecked(if(writeDocument || !docFile.exists()) document else null,
            Metadata(document.path,document.displayName,document.dirty))
    }

    fun saveChecked(document: InfiniteDocument?, metadata: Metadata): LegacySessionWrite = try {
        LegacySessionBodyCandidates.cleanup(dir)
        if (document != null) writeSessionBody(docFile) { codec.write(document, it) }
        if (!docFile.isFile) LegacySessionWrite.NEEDS_BODY else {
            val json = JSONObject().put("dirty", metadata.dirty)
            metadata.path?.let { json.put("path", it) }
            metadata.displayName?.let { json.put("display_name", it) }
            if (meta.writeChecked(json)) LegacySessionWrite.SAVED else LegacySessionWrite.FAILED
        }
    } catch (_: Exception) { LegacySessionWrite.FAILED }

    fun deleteBody() { java.nio.file.Files.deleteIfExists(docFile.toPath()) }

    fun load(): InfiniteDocument? = runCatching {
        if (!docFile.exists()) return null
        val document = FileInputStream(docFile).use { codec.read(it, imageDir) }
        val json = meta.read()
        document.path = json.optString("path", "").ifEmpty { null }
        document.displayName = json.optString("display_name", "").ifEmpty { null }
        document.dirty = json.optBoolean("dirty", false)
        document
    }.getOrNull()

    fun clear() {
        clearChecked()
    }

    fun clearChecked(): Boolean = runCatching { deleteBody(); java.nio.file.Files.deleteIfExists(File(dir, "canvas-session.json").toPath()); true }.getOrDefault(false)
}
