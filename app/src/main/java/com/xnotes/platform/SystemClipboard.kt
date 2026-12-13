package com.xnotes.platform

import android.content.ClipboardManager
import android.content.Context

object SystemClipboard {

    private fun manager(context: Context) = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    fun hasImage(context: Context): Boolean = manager(context)?.primaryClipDescription?.hasMimeType("image/*") == true

    fun hasText(context: Context): Boolean = manager(context)?.primaryClipDescription?.hasMimeType("text/*") == true

    private fun svgBytes(clip: android.content.ClipData): ByteArray? {
        val text = clip.getItemAt(0).text?.toString() ?: return null
        val t = text.trimStart('﻿').trimStart()
        val looksSvg = t.startsWith("<svg") || ((t.startsWith("<?xml") || t.startsWith("<!")) && t.contains("<svg"))
        return if (looksSvg) text.toByteArray() else null
    }

    fun putImage(context: Context, bmp: android.graphics.Bitmap, label: String): Boolean = runCatching {
        val dir = java.io.File(context.cacheDir, "clipboard").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = java.io.File(dir, "capture.png")
        java.io.FileOutputStream(file).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newUri(context.contentResolver, label, uri))
        true
    }.getOrDefault(false)

    fun putText(context: Context, label: String, text: String): Boolean = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        true
    }.getOrDefault(false)

    fun text(context: Context): String? = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    fun imageBytes(context: Context): ByteArray? {
        val clip = manager(context)?.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val uri = clip.getItemAt(0).uri?.takeIf { clip.description.hasMimeType("image/*") }
        if (uri != null) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                .getOrNull()
                ?.let { return it }
        }
        return svgBytes(clip)
    }
}
