package com.xnotes.ui

import com.xnotes.R
import com.xnotes.canvas.inkSelection
import com.xnotes.canvas.mathInkSelection
import com.xnotes.canvas.replaceInkWithMath
import com.xnotes.canvas.replaceInkWithText
import com.xnotes.canvas.setSelectedMath
import com.xnotes.canvas.singleSelectedText
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recognize the selected handwriting off-thread, then swap it for a text box (undoable). */
fun Editor.recognizeInkAsText() {
    val sel = controller.inkSelection() ?: return
    val lang = settings.prefs.ocrLanguage
    android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_recognizing_handwriting), android.widget.Toast.LENGTH_SHORT).show()
    autosaveScope.launch {
        val text = try {
            withContext(Dispatchers.IO) { com.xnotes.platform.HandwritingOcr.recognize(sel.strokes, lang) }
        } catch (e: Exception) {
            android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_handwriting_failed, e.message), android.widget.Toast.LENGTH_LONG).show()
            return@launch
        }
        if (text.isBlank()) {
            android.widget.Toast.makeText(appContext, appContext.getString(R.string.ocr_no_text), android.widget.Toast.LENGTH_SHORT).show()
            return@launch
        }
        controller.replaceInkWithText(sel, text)
    }
}

/** The other readings of the formula Convert to math last made, shown under it while it stays selected. */
class MathChoices(val item: com.xnotes.core.model.TextItem, val variants: List<String>)

fun Editor.dismissMathError() {
    mathError = null
}

private fun Editor.showMathError(message: String) {
    mathError = message
    autosaveScope.launch {
        kotlinx.coroutines.delay(8_000)
        if (mathError == message) mathError = null
    }
}

/** Recognizes the selected ink and shapes in the background, then puts the best reading in its place, selected, with the others below. */
fun Editor.recognizeInkAsMath() {
    val sel = controller.mathInkSelection() ?: return
    val model = settings.prefs.let { p ->
        p.mathLlmOffline.takeIf {
            p.mathModel == com.xnotes.platform.MathOcr.CUSTOM_LLM && it.isNotEmpty() &&
                com.xnotes.platform.MathLlm.offline(appContext) && com.xnotes.platform.MathOcr.isInstalled(appContext, it)
        } ?: p.mathModel
    }
    mathConverting++
    autosaveScope.launch {
        try {
            val suggestion = try {
                withContext(Dispatchers.Default) {
                    val readings = com.xnotes.platform.MathOcr.recognize(appContext, model, sel.strokes, sel.bounds)
                    com.xnotes.platform.MathTraining.corrections(appContext, model)
                        .suggest(readings, renders = { com.xnotes.platform.MathRendering.measure(it, 12.0, display = true) != null })
                }
            } catch (e: Throwable) {
                // The runtime's own message runs to paragraphs; its first line says enough.
                val reason = (e.message ?: e.javaClass.simpleName).lineSequence().first().take(160)
                val name = com.xnotes.platform.MathOcr.catalog.value.firstOrNull { it.id == model }?.name
                    ?: if (model == com.xnotes.platform.MathOcr.CUSTOM_LLM) appContext.getString(R.string.math_llm_option) else model
                showMathError(appContext.getString(R.string.math_convert_failed, name, reason))
                return@launch
            }
            if (suggestion == null) {
                showMathError(appContext.getString(R.string.ocr_no_math))
                return@launch
            }
            val box = controller.replaceInkWithMath(sel, suggestion.best, com.xnotes.core.model.MathOrigin(model, suggestion.raw)) ?: return@launch
            mathChoices = MathChoices(box, suggestion.variants).takeIf { suggestion.variants.isNotEmpty() }
        } finally {
            mathConverting--
        }
    }
}

/** Swap the offered formula for [latex]: an ordinary formula edit, so it undoes and teaches like one. */
fun Editor.chooseMath(latex: String) {
    val c = mathChoices ?: return
    if (controller.singleSelectedText() === c.item) controller.setSelectedMath(latex)
    mathChoices = null
}

fun Editor.dismissMathChoices() {
    mathChoices = null
}

/** [mathChoices] while its formula is still the lone selection, else null. */
val Editor.shownMathChoices: MathChoices? get() = mathChoices?.takeIf { selectionMenu != null && controller.singleSelectedText() === it.item }

/** Switches the formula under the caret, or the selected ones, between inline and display (a line of its own). */
fun Editor.flowToggleMathDisplay() {
    if (!flowText.active) return
    val flow = liveFlow
    val sel = flowText.selection.normalized().let { if (it.collapsed) mathRunAt(flow, it.start) ?: return else it }
    val display = !FlowEditor(flow).styleAtRangeStart(sel).mathDisplay
    flowText.flushBurst()
    flowText.commitEdit(FlowEditor(flow).setCharStyle(sel) { if (it.math) it.copy(mathDisplay = display) else it }, null)
    flowSelTick++
}

internal fun Editor.allMath(flow: com.xnotes.core.text.TextFlow, sel: FlowRange): Boolean {
    for (p in sel.start.para..sel.end.para) {
        val para = flow.paragraphs.getOrNull(p) ?: continue
        val from = if (p == sel.start.para) sel.start.offset else 0
        val to = if (p == sel.end.para) sel.end.offset else para.length
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (end > from && at < to && !run.style.math) return false
            at = end
        }
    }
    return true
}

private fun Editor.mathRunAt(flow: com.xnotes.core.text.TextFlow, pos: FlowPos): FlowRange? {
    val para = flow.paragraphs.getOrNull(pos.para) ?: return null
    var at = 0
    for (run in para.runs) {
        val end = at + run.text.length
        if (run.style.math && pos.offset in at..end) return FlowRange(FlowPos(pos.para, at), FlowPos(pos.para, end))
        at = end
    }
    return null
}

fun Editor.setMathKeyboard(on: Boolean) {
    if (mathKeyboardShown == on) return
    mathKeyboardShown = on
    // Text typed after the formula is plain again.
    if (!on && flowText.active) flowText.pendingStyle = flowCaretStyle().copy(math = false, mathDisplay = false)
    flowInput.imeSuppressed = on
}

/** Type a maths key's [template] into the formula at the caret, the cursor landing at its `#`. */
fun Editor.flowMathKey(template: String) {
    if (!flowText.active) return
    val sel = flowText.selection.normalized()
    val para = state.document.flow.paragraphs.getOrNull(sel.start.para) ?: return
    val plain = para.plainText()
    val selected = if (sel.start.para == sel.end.para) plain.substring(sel.start.offset, sel.end.offset) else ""
    val (text, cursor) = latexInsertion(plain.substring(0, sel.start.offset), selected, template)
    val style = flowCaretStyle().copy(math = true)
    flowText.mirrorStale = true
    flowText.applyReplace(sel, text, style)
    flowText.setSelection(FlowRange.caret(FlowPos(sel.start.para, sel.start.offset + cursor)))
    flowText.pendingStyle = style
    flowInput.reconcile()
    flowSelTick++
}

fun Editor.flowMathBackspace() {
    if (!flowText.active) return
    val sel = flowText.selection.normalized()
    val flow = state.document.flow
    val range = when {
        !sel.collapsed -> sel
        sel.start.offset > 0 -> FlowRange(FlowPos(sel.start.para, sel.start.offset - 1), sel.start)
        sel.start.para > 0 -> FlowRange(FlowPos(sel.start.para - 1, flow.paragraphs[sel.start.para - 1].length), sel.start)
        else -> return
    }
    flowText.mirrorStale = true
    flowText.applyReplace(range, "")
    flowInput.reconcile()
    flowSelTick++
}

fun Editor.flowMathEnter() {
    if (!flowText.active) return
    flowText.mirrorStale = true
    flowText.applyReplace(flowText.selection.normalized(), "\n")
    flowInput.reconcile()
    flowSelTick++
}

/** Step the caret [by] characters within its paragraph (or onto the neighbouring one). */
fun Editor.flowMathMove(by: Int) {
    if (!flowText.active) return
    val flow = state.document.flow
    val at = flowText.selection.normalized().let { if (by < 0) it.start else it.end }
    val len = flow.paragraphs.getOrNull(at.para)?.length ?: return
    val next = when {
        at.offset + by in 0..len -> FlowPos(at.para, at.offset + by)
        by < 0 && at.para > 0 -> FlowPos(at.para - 1, flow.paragraphs[at.para - 1].length)
        by > 0 && at.para < flow.paragraphs.size - 1 -> FlowPos(at.para + 1, 0)
        else -> at
    }
    flowText.setSelection(FlowRange.caret(next))
    flowText.pendingStyle = flowCaretStyle().copy(math = true)
    flowSelTick++
}
