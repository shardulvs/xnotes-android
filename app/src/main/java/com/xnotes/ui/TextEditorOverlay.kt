package com.xnotes.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.xnotes.canvas.EditingField
import com.xnotes.core.pal.FontFace
import com.xnotes.platform.FontCatalog
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.abs
import kotlin.math.roundToInt

private val composeFamilies = java.util.concurrent.ConcurrentHashMap<String, FontFamily>()

internal fun invalidateComposeFamilies() = composeFamilies.clear()

internal fun FontFace.toComposeFamily(): FontFamily = when (this) {
    FontFace.SANS -> FontFamily.SansSerif
    FontFace.SERIF -> FontFamily.Serif
    FontFace.MONO -> FontFamily.Monospace
    FontFace.HAND -> FontFamily.Cursive
    else -> composeFamilies.getOrPut(id) {
        FontFamily(FontCatalog.resolve(this, bold = false, italic = false).typeface)
    }
}

private object NoBringIntoViewElement : ModifierNodeElement<NoBringIntoViewNode>() {
    override fun create() = NoBringIntoViewNode()
    override fun update(node: NoBringIntoViewNode) {}
    override fun hashCode(): Int = 0
    override fun equals(other: Any?): Boolean = other === this
}

private class NoBringIntoViewNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {}
}

interface TextEditHost {
    val overlayPalette: com.xnotes.ui.theme.Palette? get() = null
    val editingBackground: androidx.compose.ui.graphics.Color? get() = null

    val textBar: com.xnotes.canvas.TextBar?

    val editingValue:TextFieldValue? get()=null
    fun acceptsEditingText(text:String):Boolean=true
    fun updateEditingValue(value:TextFieldValue) {updateEditingText(value.text)}
    fun editingCaretChanged(bounds:com.xnotes.core.geometry.Rect) {}

    fun updateEditingText(text: String)

    fun panWhileEditing(dxFinger: Float, dyFinger: Float)

    fun setTextFace(face: FontFace)

    fun setTextPointSize(size: Double)

    fun commitText(text: String? = null)
}

@Composable
fun TextEditorOverlay(editor: TextEditHost, field: EditingField, caretGeometryRevision:Int=0) {
    val density = LocalDensity.current
    // The box border and caret sit on the page, so they take the page-aware overlay colours.
    val palette = editor.overlayPalette ?: LocalPalette.current
    var localValue by remember { mutableStateOf(TextFieldValue(field.text, TextRange(field.text.length))) }
    val value=editor.editingValue ?: localValue
    var textLayout by remember {mutableStateOf<TextLayoutResult?>(null)}
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    LaunchedEffect(value.selection,textLayout,field.x,field.y,field.zoom,field.rotation,caretGeometryRevision) {
        textLayout?.takeIf {it.layoutInput.text.text==value.text}?.let { layout ->
            val r=layout.getCursorRect(value.selection.end.coerceIn(0,layout.layoutInput.text.length))
            editor.editingCaretChanged(field.screenBounds(com.xnotes.core.geometry.Rect(r.left.toDouble(),r.top.toDouble(),r.width.toDouble(),r.height.toDouble())))
        }
    }

    // Content-space geometry: the field lays its text out on the box's own pixel grid (the
    // baked painter wraps a StaticLayout at floor(width) px with a content-size font, then
    // draws through a zoom-scaled canvas). Re-wrapping at screen scale instead would break
    // lines at slightly different words, since advances and line rounding aren't linear in
    // font size. The graphicsLayer below applies the zoom at draw time, just like the canvas.
    val z = field.zoom.toFloat()
    val widthDp = with(density) { field.width.toInt().toDp() }
    val heightDp = with(density) { field.height.toFloat().toDp() }
    val fontSp = with(density) { field.fontPx.toFloat().toSp() }

    Layout(content = {
        BasicTextField(
            value = value,
            onValueChange = {
                if(editor.acceptsEditingText(it.text)) {
                    localValue=it
                    editor.updateEditingValue(it)
                }
            },
            modifier = Modifier
                .then(NoBringIntoViewElement)
                // Zoom (and the view's page rotation) applied at draw time about the box's
                // page-space top-left, exactly like the canvas paints the baked text.
                .graphicsLayer(
                    scaleX = z,
                    scaleY = z,
                    rotationZ = field.rotation.toFloat(),
                    transformOrigin = TransformOrigin(0f, 0f),
                )
                .widthIn(min = widthDp, max = widthDp)
                .heightIn(min = heightDp)
                .then(editor.editingBackground?.let { Modifier.background(it) } ?: Modifier)
                // No fill: the edited box is lifted out of the ink cache, so a transparent field lets the
                // page/PDF underneath show through while typing (true WYSIWYG). The border marks the
                // bounds; its width is pre-divided so it stays 1dp after the layer scale.
                .border(Dp(1f / z), palette.accent.toComposeColor())
                .focusRequester(focusRequester)
                .onGloballyPositioned { coords = it }
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    val longPress = viewConfiguration.longPressTimeoutMillis
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (down.type != PointerType.Touch) return@awaitEachGesture
                        val lc = coords ?: return@awaitEachGesture
                        var lastRoot = lc.localToRoot(down.position)
                        var dragging = false
                        var yielded = false
                        var totalX = 0f
                        var totalY = 0f
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) { if (dragging) change.consume(); break }
                            if (yielded) continue
                            // Resolve to root coordinates each event so the field's own movement (it follows
                            // the page as we scroll) does not cancel out the finger delta.
                            val cur = (coords ?: lc).localToRoot(change.position)
                            val dx = cur.x - lastRoot.x
                            val dy = cur.y - lastRoot.y
                            lastRoot = cur
                            totalX += dx
                            totalY += dy
                            if (!dragging) {
                                if (abs(totalX) <= slop && abs(totalY) <= slop) continue
                                // A drag that only starts after a long hold is a text selection, not a
                                // scroll: yield so the field's own selection handling runs.
                                if (change.uptimeMillis - down.uptimeMillis >= longPress) { yielded = true; continue }
                                dragging = true
                            }
                            editor.panWhileEditing(dx, dy)
                            change.consume()
                        }
                    }
                },
            textStyle = TextStyle(
                color = field.rgba.toComposeColor(),
                fontFamily = field.face.toComposeFamily(),
                fontSize = fontSp,
                textAlign = if (field.centred) TextAlign.Center else TextAlign.Start,
            ),
            onTextLayout={textLayout=it},
            cursorBrush = SolidColor(palette.accent.toComposeColor()),
        )
    }) { measurables, constraints ->
        val placeable = measurables[0].measure(Constraints())
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(field.x.roundToInt(), field.y.roundToInt())
        }
    }
}
