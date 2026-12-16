package com.xnotes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Preferences over the note, from the tray: the same pane as on Home, so the note stays as it was. */
@Composable
internal fun PreferencesSheet(
    editor: Editor,
    top: Dp,
    onImportCodeTheme: () -> Unit,
    onImportFont: () -> Unit,
    onBackup: (export: Boolean) -> Unit,
    onOpenSync: () -> Unit,
) {
    val tray = editor.tray
    val close = { tray.preferencesOpen = false }
    BackHandler(onBack = close)
    // Leaving for Home takes the sheet with it rather than leaving it to come back on its own.
    DisposableEffect(Unit) { onDispose { tray.preferencesOpen = false } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = close),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = top + 8.dp, end = 8.dp, bottom = 8.dp)
                .width(minOf(maxWidth - 16.dp, 640.dp))
                .fillMaxHeight()
                .floatingBar()
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, top = 8.dp, end = 16.dp),
        ) {
            PreferencesPane(
                editor,
                compact = true,
                sidebarOpen = true,
                onShowSidebar = {},
                onBackToHome = close,
                onImportCodeTheme = onImportCodeTheme,
                onImportFont = onImportFont,
                onBackup = onBackup,
                onOpenSync = { close(); onOpenSync() },
                onClose = close,
            )
        }
    }
}
