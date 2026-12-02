package com.xnotes.ui

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.xnotes.core.geometry.Pt
import com.xnotes.platform.ExternalDrop
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Compose negotiates external drags on behalf of the embedded native canvas. */
fun Modifier.externalDropTarget(receiver: ExternalDrop.Receiver): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val accent = LocalPalette.current.accent.toComposeColor()
    var marker by remember(receiver) { mutableStateOf<Offset?>(null) }
    val target = remember(receiver) {
        object : DragAndDropTarget {
            private fun position(event: DragAndDropEvent): Pt {
                val native = event.toAndroidDragEvent()
                return Pt((native.x - origin.x).toDouble(), (native.y - origin.y).toDouble())
            }

            override fun onMoved(event: DragAndDropEvent) {
                val at = position(event)
                marker = if (receiver.canDrop(at)) Offset(at.x.toFloat(), at.y.toFloat()) else null
            }
            override fun onEntered(event: DragAndDropEvent) = onMoved(event)
            override fun onExited(event: DragAndDropEvent) { marker = null }
            override fun onEnded(event: DragAndDropEvent) { marker = null }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                marker = null
                return receiver.drop(event.toAndroidDragEvent(), position(event))
            }
        }
    }
    onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithContent {
            drawContent()
            marker?.let { at ->
                clipRect {
                    val radius = 12.dp.toPx()
                    val arm = 5.dp.toPx()
                    val stroke = 1.5.dp.toPx()
                    drawCircle(accent.copy(alpha = 0.12f), radius, at)
                    drawCircle(accent, radius, at, style = Stroke(stroke))
                    drawLine(accent, at - Offset(arm, 0f), at + Offset(arm, 0f), stroke)
                    drawLine(accent, at - Offset(0f, arm), at + Offset(0f, arm), stroke)
                }
            }
        }
        .dragAndDropTarget(
            shouldStartDragAndDrop = { receiver.accepts(it.toAndroidDragEvent().clipDescription) },
            target = target,
        )
}
