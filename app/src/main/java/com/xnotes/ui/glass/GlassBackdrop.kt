package com.xnotes.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import android.view.View

/**
 * What glass in a pane sees through: the page view, recorded once into [layer] as it draws. The
 * layer holds the view's own display list, so a stroke or a scroll reaches every glass surface
 * without the chrome recomposing.
 */
@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer, internal val window: View) {
    internal var coords: LayoutCoordinates? = null

    /** Bumped whenever the backdrop moves in the window, so glass reading it redraws aligned. */
    internal var moved by mutableIntStateOf(0)
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    val window = LocalView.current
    return remember(layer, window) { GlassBackdrop(layer, window) }
}

/** The pane's backdrop, or null where glass has nothing to show through and stays tinted only. */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/** The backdrop glass here may show: none inside a popup, which is a window of its own. */
@Composable
internal fun reachableBackdrop(): GlassBackdrop? = LocalGlassBackdrop.current?.takeIf { it.window === LocalView.current }

/** Whether chrome here is glass: glass is on and the page passes under it. Over nothing it stays solid. */
@Composable
internal fun glassHere(): Boolean = LocalGlassLook.current.shown && reachableBackdrop() != null

/** Records what this draws as [backdrop], and draws it as before. */
fun Modifier.glassSource(backdrop: GlassBackdrop): Modifier = this
    .onGloballyPositioned {
        backdrop.coords = it
        backdrop.moved++
    }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }
