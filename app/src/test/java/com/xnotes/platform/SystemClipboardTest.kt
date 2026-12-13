package com.xnotes.platform

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class SystemClipboardTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val clipboard get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    @Test fun aClipDeclaringAnImageHoldsOne() {
        clipboard.setPrimaryClip(ClipData(ClipDescription("shot", arrayOf("image/png")),
            ClipData.Item(Uri.parse("content://test/shot.png"))))
        assertTrue(SystemClipboard.hasImage(context))
        clipboard.setPrimaryClip(ClipData(ClipDescription("link", arrayOf(ClipDescription.MIMETYPE_TEXT_URILIST)),
            ClipData.Item(Uri.parse("content://test/unknown"))))
        assertFalse(SystemClipboard.hasImage(context))
    }

    @Test fun textIsNotCountedEvenWhenItIsSvgSource() {
        clipboard.setPrimaryClip(ClipData.newPlainText("note", "hello"))
        assertFalse(SystemClipboard.hasImage(context))
        clipboard.setPrimaryClip(ClipData.newPlainText("svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>"))
        assertFalse(SystemClipboard.hasImage(context))
    }

    @Test fun anEmptyClipboardHoldsNothing() {
        clipboard.clearPrimaryClip()
        assertFalse(SystemClipboard.hasImage(context))
    }
}
