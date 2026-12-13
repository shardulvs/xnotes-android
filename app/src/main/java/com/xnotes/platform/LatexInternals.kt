// The LaTeX library keeps its layout and drawing Kotlin-internal; this file alone reaches past that.
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.xnotes.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import com.hrm.latex.parser.IncrementalLatexParser
import com.hrm.latex.parser.model.LatexNode
import com.hrm.latex.renderer.font.MathFontProvider
import com.hrm.latex.renderer.font.MathFontProviderFactory
import com.hrm.latex.renderer.layout.LatexRenderResult
import com.hrm.latex.renderer.layout.LatexRenderer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexFontFamilies
import com.hrm.latex.renderer.model.defaultLatexFontFamilies
import com.hrm.latex.renderer.model.toContext

object LatexInternals {

    @Composable
    fun defaultFonts(): LatexFontFamilies = defaultLatexFontFamilies()

    fun parse(latex: String): List<LatexNode> =
        IncrementalLatexParser().apply { append(latex) }.getCurrentDocument().children

    internal fun metrics(fonts: LatexFontFamilies): Any = MathFontProviderFactory.create(fonts)

    internal fun layout(
        nodes: List<LatexNode>,
        config: LatexConfig,
        fonts: LatexFontFamilies,
        metrics: Any?,
        text: TextMeasurer,
        density: Density,
    ): Any? {
        if (nodes.isEmpty()) return null
        val r = LatexRenderer.measure(nodes, config.toContext(false, fonts, metrics as MathFontProvider?), text, density)
        return r.takeIf { it.layout.width > 0f && it.layout.height > 0f }
    }

    internal fun width(layout: Any): Float = (layout as LatexRenderResult).canvasWidth

    internal fun height(layout: Any): Float = (layout as LatexRenderResult).canvasHeight

    internal fun baseline(layout: Any): Float = (layout as LatexRenderResult).let { it.layout.baseline + it.verticalPadding }

    internal fun draw(scope: DrawScope, layout: Any) {
        val r = layout as LatexRenderResult
        r.layout.draw(scope, r.horizontalPadding, r.verticalPadding)
    }

    fun ownColors(nodes: List<LatexNode>): Boolean =
        nodes.any { root -> root.fold(false) { found, n -> found || n.ownsColor() } }

    private fun LatexNode.ownsColor(): Boolean = when (this) {
        is LatexNode.Color, is LatexNode.ColorBox, is LatexNode.Hyperlink, is LatexNode.Command -> true
        is LatexNode.Enclose -> "mathcolor" in attributes || "mathbackground" in attributes
        else -> false
    }
}
