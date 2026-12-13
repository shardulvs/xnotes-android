package com.xnotes.platform

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlin.math.roundToInt

internal class PdfExportContext(val doc: PDDocument) {

    val text by lazy { PdfText(doc) }

    var tags: PdfTags? = null

    private val states = HashMap<Pair<Int, BlendMode?>, PDExtendedGraphicsState>()

    fun finish() {
        text.finish()
        tags?.finish()
    }

    fun graphicsState(alpha: Double, blend: BlendMode? = null): PDExtendedGraphicsState {
        val a = (alpha.coerceIn(0.0, 1.0) * 1000).roundToInt()
        return states.getOrPut(a to blend) {
            PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant = a / 1000f
                strokingAlphaConstant = a / 1000f
                if (blend != null) blendMode = blend
            }
        }
    }
}
