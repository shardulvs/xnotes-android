package com.xnotes.ui

import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.Space
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

interface ZoomPillHost {
    val zoomPillShown: Int

    val zoomPercent: Int

    val zoomFit: Int?

    val zoomLocked: Boolean

    fun toggleZoomLock()
}

private const val LINGER_MS = 1500L

@Composable
fun BoxScope.ZoomPill(host: ZoomPillHost) {
    val palette = LocalPalette.current
    var visible by remember { mutableStateOf(false) }
    var armed by remember { mutableIntStateOf(0) }
    LaunchedEffect(host.zoomPillShown) {
        if (host.zoomPillShown > 0) {
            visible = true
            armed++
        }
    }
    LaunchedEffect(host.zoomPercent) { if (visible) armed++ }
    LaunchedEffect(armed) {
        if (armed > 0) {
            delay(LINGER_MS)
            visible = false
        }
    }
    val locked = host.zoomLocked
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter).padding(LocalToolbarCover.current).padding(top = Space.s8),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Row(
            modifier = Modifier
                .barPill()
                .clickable { host.toggleZoomLock(); armed++ }
                .padding(start = Space.s12, end = Space.s12, top = Space.s8, bottom = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                host.zoomFit?.let { stringResource(it) } ?: "${host.zoomPercent}%",
                color = palette.text.toComposeColor(),
                fontSize = TextSize.body,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 44.dp),
            )
            Spacer(Modifier.width(Space.s8))
            Icon(
                if (locked) XnotesIcons.lock else XnotesIcons.unlock,
                contentDescription = stringResource(if (locked) R.string.unlock_zoom else R.string.lock_zoom),
                tint = (if (locked) palette.accent else palette.textDim).toComposeColor(),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
