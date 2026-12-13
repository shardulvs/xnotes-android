package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.core.model.Page
import com.xnotes.map.SourceRef
import com.xnotes.map.source.AndroidSourceCatalogs
import com.xnotes.map.source.PageIdEnableResult
import com.xnotes.map.source.PageLink
import com.xnotes.map.source.PageLinkOffer
import com.xnotes.map.source.SourceLinks
import com.xnotes.map.source.SourceResolver
import com.xnotes.map.source.SourceStatus
import com.xnotes.platform.SystemClipboard
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.MinTouchTarget
import com.xnotes.ui.theme.Space
import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
internal fun MapSourcesPanel(editor: InfiniteEditor, node: IntRect, bar: IntRect, onDismiss: () -> Unit) {
    val gap = with(LocalDensity.current) { Space.s12.roundToPx() }
    // Placed beside the node, never over it or its action bar, so what the sources belong to stays in sight.
    // The anchor is a zero-size box at the canvas origin, the space [node] and [bar] are measured in.
    val place = remember(node, bar, gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val origin = IntOffset(anchorBounds.left, anchorBounds.top)
                val at = sourcesPanelPlacement(
                    node.translate(origin), bar.translate(origin), popupContentSize, windowSize, gap,
                )
                return at
            }
        }
    }
    Box(Modifier.size(Dp.Hairline)) {
        Popup(popupPositionProvider = place, onDismissRequest = onDismiss, properties = PopupProperties(focusable = false)) {
            MapSourcesBody(editor, onDismiss)
        }
    }
}

internal fun sourcesPanelPlacement(node: IntRect, bar: IntRect, panel: IntSize, window: IntSize, gap: Int): IntOffset {
    val both = IntRect(
        minOf(node.left, bar.left), minOf(node.top, bar.top), maxOf(node.right, bar.right), maxOf(node.bottom, bar.bottom),
    )
    fun clampY(y: Int) = y.coerceIn(0, maxOf(0, window.height - panel.height))
    fun clampX(x: Int) = x.coerceIn(0, maxOf(0, window.width - panel.width))
    fun fits(o: IntOffset): Boolean {
        val r = IntRect(o.x, o.y, o.x + panel.width, o.y + panel.height)
        return r.left >= 0 && r.top >= 0 && r.right <= window.width && r.bottom <= window.height &&
            !r.overlaps(node) && !r.overlaps(bar)
    }
    val candidates = listOf(
        IntOffset(node.right + gap, clampY(node.top)),
        IntOffset(node.left - gap - panel.width, clampY(node.top)),
        IntOffset(clampX(node.left), both.bottom + gap),
        IntOffset(clampX(node.left), both.top - gap - panel.height),
    )
    return candidates.firstOrNull(::fits) ?: IntOffset(clampX(node.right + gap), clampY(node.top))
}

@Composable
private fun MapSourcesBody(editor: InfiniteEditor, onDismiss: () -> Unit) {
    val map = editor.map
    editor.mapVersion
    val node = map.selected ?: return onDismiss()
    val palette = LocalPalette.current
    val context = LocalContext.current
    val sources = map.selectedSources
    val resolver = remember { SourceResolver(AndroidSourceCatalogs(context)) }
    var statuses by remember { mutableStateOf<Map<String, SourceStatus>>(emptyMap()) }
    LaunchedEffect(sources) {
        statuses = runCatching { withContext(Dispatchers.IO) { resolver.resolveAll(sources) } }.getOrDefault(emptyMap())
    }
    Box(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .background(palette.menuBg.toComposeColor())
            .border(Dp.Hairline, palette.border.toComposeColor(), MaterialTheme.shapes.medium),
    ) {
        Column(Modifier.width(SOURCES_WIDTH).padding(horizontal = Space.s16, vertical = Space.s8)) {
            PopupTitle(stringResource(R.string.map2_sources))
            if (sources.isEmpty()) {
                Text(stringResource(R.string.map2_no_sources), color = palette.textDim.toComposeColor(), fontSize = TextSize.caption)
            }
            for (ref in sources) {
                val status = statuses[ref.id]
                Row(
                    Modifier.heightIn(min = MinTouchTarget).clickable(enabled = status is SourceStatus.Ready) {
                        onDismiss()
                        editor.onFollowMapSource?.invoke(node, ref)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (ref.kind == com.xnotes.map.SourceKind.CANVAS) XnotesIcons.mindMap else XnotesIcons.link, null,
                        tint = palette.textDim.toComposeColor(), modifier = Modifier.size(Space.s16),
                    )
                    Column(Modifier.weight(1f).padding(horizontal = Space.s8)) {
                        Text(sourceTitle(ref, status), fontSize = TextSize.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        sourceProblem(status)?.let {
                            Text(stringResource(it), color = palette.textDim.toComposeColor(), fontSize = TextSize.caption)
                        }
                    }
                    IconButton(onClick = { map.removeSource(ref.id) }) {
                        Icon(XnotesIcons.trash, stringResource(R.string.map2_remove_source), modifier = Modifier.size(Space.s20))
                    }
                }
            }
            HorizontalDivider(color = palette.border.toComposeColor())
            TextButton(onClick = {
                val ref = SystemClipboard.text(context)?.let { PageLink.parse(it) { UUID.randomUUID().toString() } }
                when {
                    ref == null -> editor.mapMessage(context.getString(R.string.map2_no_link))
                    map.addSources(listOf(ref)) -> editor.mapMessage(context.getString(R.string.map2_link_added))
                    else -> editor.mapMessage(context.getString(R.string.map2_link_already))
                }
            }, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.map2_paste_link), fontSize = TextSize.body)
            }
        }
    }
}

@Composable
private fun sourceTitle(ref: SourceRef, status: SourceStatus?): String = when (status) {
    is SourceStatus.Ready -> status.pageNumber?.let { stringResource(R.string.map2_source_page, status.name, it) } ?: status.name
    is SourceStatus.PageDeleted -> status.name
    else -> ref.label.ifBlank { "?" }
}

internal fun sourceProblem(status: SourceStatus?): Int? = when (status) {
    null -> R.string.map2_source_checking
    is SourceStatus.Ready -> null
    is SourceStatus.PageDeleted -> R.string.map2_source_deleted
    SourceStatus.Missing -> R.string.map2_source_missing
    SourceStatus.Unavailable -> R.string.map2_source_unavailable
    SourceStatus.WrongKind -> R.string.map2_source_wrong_kind
}

@Composable
internal fun CopyPageLinkFlow(editor: Editor, index: Int, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }

    val offeredDocument = remember(editor, index) { editor.state.document }
    val offeredPage = remember(offeredDocument, index) { offeredDocument.pages.getOrNull(index) }
    val offeredIdentity = remember(offeredDocument, index) { offeredDocument.identity }
    val offeredPath = remember(offeredDocument, index) { offeredDocument.path }
    fun page(): Page? = editor.state.document.pages.getOrNull(index)
    fun offer(): PageLinkOffer? = page()?.let { SourceLinks.forPage(editor.state.document, it) { UUID.randomUUID().toString() } }
    fun say(id: Int) { editor.message = context.getString(id) }
    fun settle(o: PageLinkOffer?): Boolean {
        when (o) {
            is PageLinkOffer.Ready -> say(
                if (SystemClipboard.putText(context, o.ref.label, PageLink.encode(o.ref))) R.string.map2_link_copied else R.string.map2_open_failed,
            )
            PageLinkOffer.NeedsPageIds -> return false
            PageLinkOffer.Unsaved -> say(R.string.map2_link_unsaved)
            PageLinkOffer.PageNotSaved -> say(R.string.map2_link_page_not_saved)
            PageLinkOffer.NotInDocument, null -> say(R.string.map2_link_not_in_doc)
        }
        return true
    }

    LaunchedEffect(Unit) { if (settle(offer())) onDone() else asking = true }

    if (asking) {
        AlertDialog(
            onDismissRequest = { if (!working) { asking = false; onDone() } },
            title = { Text(stringResource(R.string.map2_enable_ids_title)) },
            text = { Text(stringResource(R.string.map2_enable_ids_body), fontSize = TextSize.body) },
            confirmButton = {
                TextButton(enabled = !working, onClick = {
                    working = true
                    scope.launch {
                        val result = try {
                            if (editor.state.document === offeredDocument && offeredDocument.identity == offeredIdentity &&
                                offeredDocument.path == offeredPath && page() === offeredPage)
                                editor.enablePageIds() else PageIdEnableResult.CHANGED
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { PageIdEnableResult.FAILED }
                        working = false
                        asking = false
                        when (result) {
                            PageIdEnableResult.ENABLED -> settle(offer())
                            PageIdEnableResult.CHANGED -> say(R.string.map2_enable_changed)
                            PageIdEnableResult.FAILED -> say(R.string.map2_enable_failed)
                            PageIdEnableResult.RETAINED -> say(R.string.map2_enable_retained)
                        }
                        onDone()
                    }
                }) { Text(stringResource(R.string.map2_enable)) }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { asking = false; onDone() }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private val SOURCES_WIDTH = Space.s48 * 7
