package com.xnotes.platform

import android.util.Log
import android.util.LruCache
import com.xnotes.core.vector.VectorScene
import com.xnotes.format.SvgReader
import java.io.File

object VectorScenes {

    private val cache = LruCache<String, VectorScene>(4)
    private val reported = HashSet<String>()
    private val glyphs = AndroidGlyphOutliner()

    @Synchronized
    fun sceneFor(file: File): VectorScene? {
        val path = file.path
        cache.get(path)?.let { return it }
        if (!ImageDecoder.isVector(path)) return null
        val length = runCatching { file.length() }.getOrDefault(0L)
        if (length > MAX_BYTES) {
            Log.w(TAG, "svg not meshed, $length bytes is past the $MAX_BYTES parse ceiling: $path")
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val scene = SvgReader.parse(bytes, glyphs)
        cache.put(path, scene)
        report(path, scene)
        return scene
    }

    private fun report(path: String, scene: VectorScene) {
        if (!reported.add(path)) return
        if (scene.skipped.isNotEmpty()) {
            Log.w(TAG, "svg drawn without ${scene.skipped.joinToString(", ")}: $path")
        }
        if (scene.isEmpty) Log.w(TAG, "svg has nothing this pipeline can draw: $path")
    }

    private const val MAX_BYTES = 12L shl 20

    private const val TAG = "VectorScenes"
}
