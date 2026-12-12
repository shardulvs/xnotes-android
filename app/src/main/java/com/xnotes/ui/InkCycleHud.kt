package com.xnotes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.FocusPenPro
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/** How long the pill stays after the last slide, so a run of slides reads as one choice. */
private const val LINGER_MS = 1000L

/** The cycle's colours by name, in [FocusPenPro.INK_CYCLE] order. */
private val INK_NAMES = listOf(R.string.hue_black, R.string.hue_red, R.string.hue_blue, R.string.hue_green)

/**
 * The ink a pen barrel slide just landed on: the whole black-red-blue-green cycle in a pill,
 * the armed colour grown, ringed and named, the rest small beside it so the next slide's
 * landing is already in view.
 *
 * It sits where the zoom pill sits — top centre, clear of the toolbar wherever that is docked —
 * because a slide happens with the pen in the air over the page, and the top of the page is the
 * one place neither the hand nor the nib is covering. It is the editor's, not a surface's, so a
 * note and a canvas show the same pill.
 *
 * The pen's own buzz is HyperOS's and the app has no verified way to shape it, so the feel is
 * here instead: the pill pops a little on every slide and the highlight springs between
 * colours, which is what makes a slide register as a step taken rather than a colour that
 * quietly differs. Slides in a run keep it up; it fades a second after the last.
 */
@Composable
fun BoxScope.InkCycleHud(editor: Editor) {
    val palette = LocalPalette.current
    var visible by remember { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    // The count this HUD was composed with: a fresh HUD (a surface switch, a return from the
    // backstage) starts life having already "seen" every past slide, so only a slide that
    // lands while it is on screen raises the pill — not the memory of one from before.
    val composedWith = remember { editor.inkCycleShown }
    LaunchedEffect(editor.inkCycleShown) {
        if (editor.inkCycleShown == 0 || editor.inkCycleShown == composedWith) return@LaunchedEffect
        visible = true
        pop.snapTo(1.14f)
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
    LaunchedEffect(editor.inkCycleShown, visible) {
        if (!visible) return@LaunchedEffect
        delay(LINGER_MS)
        visible = false
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter).padding(LocalToolbarCover.current).padding(top = 8.dp),
        enter = fadeIn() + scaleIn(initialScale = 0.85f),
        exit = fadeOut(),
    ) {
        val at = editor.inkCycleIndex.coerceIn(0, FocusPenPro.INK_CYCLE.lastIndex)
        val name = stringResource(INK_NAMES[at])
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                .barPill()
                .semantics { contentDescription = name }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FocusPenPro.INK_CYCLE.forEachIndexed { i, ink ->
                if (i > 0) Spacer(Modifier.width(12.dp))
                val armed = i == at
                val size by animateDpAsState(
                    if (armed) 34.dp else 20.dp,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                    label = "inkCycleSwatch",
                )
                // A fixed cell, so the growing colour does not shove its neighbours along the pill.
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(size)
                            .then(if (armed) Modifier.border(2.5.dp, (if (palette.aurora) com.xnotes.ui.theme.Aurora.ring else palette.text).toComposeColor(), CircleShape).padding(3.dp) else Modifier)
                            .clip(CircleShape)
                            .background(ink.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), CircleShape),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(name, color = palette.text.toComposeColor(), fontSize = 15.sp)
        }
    }
}
