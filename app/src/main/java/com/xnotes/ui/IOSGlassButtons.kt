package com.xnotes.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.RowScope
import com.xnotes.ui.glass.glass
import com.xnotes.ui.glass.glassHere
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

@Composable
internal fun Modifier.iosGlassButton(
    shape: Shape = CircleShape,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
): Modifier {
    val palette = LocalPalette.current
    val dark = palette.isDark
    val fill = tint ?: (if (selected) palette.selectionBackground else palette.surface).toComposeColor()
    if (glassHere()) {
        val surface = Modifier.glass(shape).clip(shape)
        return if (selected || tint != null) {
            surface.background(fill.copy(alpha = 0.22f), shape)
        } else {
            surface
        }
    }

    val top = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.88f)
    val middle = fill.copy(alpha = if (selected) 0.82f else if (dark) 0.44f else 0.62f)
    val bottom = if (dark) Color.Black.copy(alpha = 0.12f) else fill.copy(alpha = 0.38f)
    val rim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.42f else 0.96f),
            Color.White.copy(alpha = if (dark) 0.10f else 0.52f),
        ),
    )
    return this
        .shadow(if (enabled) 3.dp else 0.dp, shape)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(top, middle, bottom)), shape)
        .border(1.dp, rim, shape)
}

@Composable
internal fun IOSGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "glassIconPress",
    )
    MaterialIconButton(
        onClick = onClick,
        modifier = modifier.iosGlassButton(enabled = enabled),
        enabled = enabled,
        interactionSource = interaction,
    ) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) { content() }
    }
}

@Composable
internal fun IOSGlassTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(percent = 50)
    MaterialTextButton(
        onClick = onClick,
        modifier = modifier.iosGlassButton(shape = shape, enabled = enabled),
        enabled = enabled,
        shape = shape,
        content = content,
    )
}
