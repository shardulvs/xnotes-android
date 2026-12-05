package com.xnotes.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.core.tools.Tool
import com.xnotes.settings.ToolbarPosition
import kotlin.math.cos
import kotlin.math.sin

private val pens = Tool.entries.filter { it.isStroke }

/** A shortcut to the existing pens and their normal settings, not a new drawing tool. */
@Composable
internal fun PenGroup(
    host: ToolPopupHost,
    armed: Tool,
    icons: Map<Tool, ImageVector>,
    onChoose: (Tool) -> Unit,
) {
    var lastId by rememberSaveable { mutableStateOf(Tool.PEN.id) }
    val pen = armed.takeIf { it.isStroke } ?: Tool.fromId(lastId) ?: Tool.PEN
    LaunchedEffect(armed) {
        if (armed.isStroke) lastId = armed.id
    }
    var settingsTool by remember { mutableStateOf<Tool?>(null) }
    var open by remember { mutableStateOf(false) }
    var accessible by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf<Int?>(null) }
    val centers = remember { arrayOfNulls<Offset>(pens.size) }
    var anchor by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val move = LocalToolbarMove.current
    val position = LocalToolbarLook.current.position
    val bar = LocalBar.current
    val haptics = LocalHapticFeedback.current
    val choose by rememberUpdatedState<(Tool) -> Unit> {
        lastId = it.id
        if (armed != it) onChoose(it)
        open = false
    }
    val tap by rememberUpdatedState {
        if (armed == pen) settingsTool = pen else choose(pen)
    }
    Box(Modifier.onGloballyPositioned { anchor = it }) {
        ToolbarIcon(
            icons.getValue(pen), stringResource(R.string.toolbar_unified_pen),
            active = armed.isStroke,
            hint = stringResource(R.string.tip_hold_for_pens),
            gesture = Modifier.semantics {
                role = Role.Button
                onClick { tap(); true }
                onLongClick {
                    accessible = true
                    open = true
                    true
                }
            }.pointerInput(position, move) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    move?.toolGesture = true
                    try {
                        val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || change.isConsumed || event.changes.size > 1) {
                                    return@withTimeoutOrNull false
                                }
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    return@withTimeoutOrNull false
                                }
                                if (!change.pressed) {
                                    change.consume()
                                    return@withTimeoutOrNull true
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        }
                        if (tapped == true) tap()
                        if (tapped != null) return@awaitEachGesture
                        centers.fill(null)
                        accessible = false
                        open = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val neutralRadius = (bar.button / 2 + 8.dp).toPx()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.size > 1 || change.isConsumed) break
                            val coordinates = anchor?.takeIf { it.isAttached } ?: break
                            val point = coordinates.localToScreen(change.position)
                            val origin = coordinates.localToScreen(
                                Offset(coordinates.size.width / 2f, coordinates.size.height / 2f),
                            )
                            hovered = penFanHit(point, centers, origin, neutralRadius)
                            change.consume()
                            if (!change.pressed) {
                                hovered?.let { choose(pens[it]) }
                                break
                            }
                        }
                    } finally {
                        open = false
                        hovered = null
                        move?.toolGesture = false
                    }
                }
            },
            onClick = { tap() },
        )
        if (open) {
            Popup(
                popupPositionProvider = remember(position) { PenFanPlacement(position) },
                onDismissRequest = { open = false; hovered = null },
                properties = PopupProperties(focusable = accessible),
            ) {
                val radius = 100.dp
                val width = if (position.vertical) radius + bar.button else radius * 2 + bar.button
                val height = if (position.vertical) radius * 2 + bar.button else radius + bar.button
                val shift = when (position) {
                    ToolbarPosition.TOP -> Offset(0f, -radius.value / 2)
                    ToolbarPosition.BOTTOM -> Offset(0f, radius.value / 2)
                    ToolbarPosition.LEFT -> Offset(-radius.value / 2, 0f)
                    ToolbarPosition.RIGHT -> Offset(radius.value / 2, 0f)
                }
                Box(Modifier.size(width, height)) {
                    pens.forEachIndexed { index, tool ->
                        val at = penFanOffset(index, pens.size, position, radius.value) + shift
                        Box(
                            Modifier.align(Alignment.Center)
                                .absoluteOffset(x = at.x.dp, y = at.y.dp)
                                .size(bar.button)
                                .onGloballyPositioned {
                                    centers[index] = it.localToScreen(Offset(it.size.width / 2f, it.size.height / 2f))
                                }
                                .floatingBar(CircleShape),
                        ) {
                            ToolbarIcon(icons.getValue(tool), stringResource(tool.labelRes),
                                active = hovered == index || (hovered == null && pen == tool),
                            ) { choose(tool) }
                        }
                    }
                }
            }
        }
        settingsTool?.let { tool ->
            ToolConfigPopup(host, tool, penPicker = {
                IconSegmented(
                    icons = pens.map { icons.getValue(it) },
                    labels = pens.map { stringResource(it.labelRes) },
                    selected = pens.indexOf(tool),
                ) { index ->
                    val next = pens[index]
                    choose(next)
                    settingsTool = next
                }
            }) { settingsTool = null }
        }
    }
}

internal fun penFanOffset(index: Int, count: Int, position: ToolbarPosition, radius: Float): Offset {
    val angle = Math.toRadians(-75.0 + 150.0 * index / (count - 1).coerceAtLeast(1))
    val side = (sin(angle) * radius).toFloat()
    val inward = (cos(angle) * radius).toFloat()
    return when (position) {
        ToolbarPosition.TOP -> Offset(side, inward)
        ToolbarPosition.BOTTOM -> Offset(side, -inward)
        ToolbarPosition.LEFT -> Offset(inward, side)
        ToolbarPosition.RIGHT -> Offset(-inward, side)
    }
}

/** Outside the launcher's neutral zone, choose the nearest laid-out pen. */
internal fun penFanHit(
    point: Offset,
    centers: Array<Offset?>,
    origin: Offset,
    neutralRadius: Float,
): Int? {
    if ((point - origin).getDistanceSquared() <= neutralRadius * neutralRadius) return null
    var best: Int? = null
    var distance = Float.POSITIVE_INFINITY
    centers.forEachIndexed { index, center ->
        if (center != null) {
            val squared = (point - center).getDistanceSquared()
            if (squared < distance) {
                distance = squared
                best = index
            }
        }
    }
    return best
}

internal class PenFanPlacement(private val position: ToolbarPosition) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val w = popupContentSize.width
        val h = popupContentSize.height
        val x = when (position) {
            ToolbarPosition.LEFT -> anchorBounds.right
            ToolbarPosition.RIGHT -> anchorBounds.left - w
            else -> anchorBounds.center.x - w / 2
        }
        val y = when (position) {
            ToolbarPosition.TOP -> anchorBounds.bottom
            ToolbarPosition.BOTTOM -> anchorBounds.top - h
            else -> anchorBounds.center.y - h / 2
        }
        return IntOffset(
            x.coerceIn(0, (windowSize.width - w).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - h).coerceAtLeast(0)),
        )
    }
}
