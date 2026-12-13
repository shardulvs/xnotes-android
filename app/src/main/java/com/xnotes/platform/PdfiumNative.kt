package com.xnotes.platform

import android.graphics.Bitmap

object PdfiumNative {
    val loaded: Boolean = runCatching { System.loadLibrary("xnotespdf") }.isSuccess

    val revision: String by lazy { if (loaded) nativeRevision() else "not loaded" }

    @JvmStatic external fun nativeRevision(): String

    @JvmStatic external fun nativeInit()

    @JvmStatic external fun nativeOpen(path: String, out: IntArray): Long

    @JvmStatic external fun nativeClose(doc: Long)

    @JvmStatic external fun nativeTrim(doc: Long)

    @JvmStatic external fun nativeLoadedPages(): Int

    @JvmStatic external fun nativePageSizes(doc: Long, from: Int, count: Int): FloatArray?

    @JvmStatic external fun nativeImageRects(doc: Long, index: Int, turn: Int): FloatArray?

    @JvmStatic external fun nativeLinks(doc: Long, index: Int, turn: Int): Array<Any>?

    @JvmStatic external fun nativeOutline(doc: Long, max: Int, budgetMs: Int, restart: Boolean): Array<Any>?

    @JvmStatic external fun nativePageText(doc: Long, index: Int, turn: Int): Array<Any?>?

    @JvmStatic external fun nativePageGeometry(doc: Long, index: Int, turn: Int): DoubleArray?

    @JvmStatic external fun nativePageChars(doc: Long, index: Int): Array<Any>?

    @JvmStatic external fun nativeAttachmentNames(doc: Long): Array<String>?

    @JvmStatic external fun nativeRender(
        doc: Long, index: Int, turn: Int, bitmap: Bitmap, fullW: Int, fullH: Int, left: Int, top: Int,
        lifetime: CancelToken, token: CancelToken?,
    ): Boolean
}
