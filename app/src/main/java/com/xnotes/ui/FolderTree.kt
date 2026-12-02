package com.xnotes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.settings.ExplorerSortKey
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A folder's breadcrumb path, or a file together with the path of its parent folder. */
internal data class TreeRow(val path: List<Pair<String, String>>, val entry: BrowseEntry? = null)

/** Preorder of expanded branches; files are leaves and never queried for children. */
internal fun visibleTreeRows(
    root: Pair<String, String>,
    expanded: Set<String>,
    showFiles: Boolean,
    idOf: (BrowseEntry) -> String,
    children: (String) -> List<BrowseEntry>,
): List<TreeRow> = buildList {
    fun visit(path: List<Pair<String, String>>, entry: BrowseEntry?) {
        add(TreeRow(path, entry))
        val id = path.last().first
        if (id in expanded) {
            for (child in children(id)) {
                if (child.isDir) {
                    val childId = idOf(child)
                    if (path.none { it.first == childId }) visit(path + (childId to child.name), child)
                } else if (showFiles) {
                    add(TreeRow(path, child))
                }
            }
        }
    }
    visit(listOf(root), null)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderTree(
    b: ExplorerBody,
    root: String,
    levels: List<Pair<String, String>>,
    refreshKey: Triple<Int, Int, Int>,
    onNavigate: (List<Pair<String, String>>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val top = levels.first()
    var expanded by remember(root) { mutableStateOf(levels.map { it.first }.toSet()) }
    LaunchedEffect(levels) {
        expanded = expanded + levels.dropLast(1).map { it.first }
    }
    val rows by produceState(listOf(TreeRow(listOf(top))), root, top, expanded, refreshKey, b.view.treeShowFiles) {
        value = withContext(Dispatchers.IO) {
            visibleTreeRows(top, expanded, b.view.treeShowFiles, { b.editor.browseDocId(it.documentUri) }) { id ->
                ensureActive()
                b.editor.browseChildren(root, id)
                    .sortedWith(explorerComparator(ExplorerSortKey.NAME, false) { it.created })
            }
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(XnotesIcons.folderTree, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.layout_tree), color = palette.text.toComposeColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        Hairline(Modifier.padding(horizontal = 6.dp))
        LazyColumn(
            Modifier.fillMaxSize().padding(top = 4.dp),
            contentPadding = PaddingValues(bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(rows, key = { it.entry?.documentUri ?: top.first }) { row ->
                val path = row.path
                val entry = row.entry
                val folder = entry?.isDir != false
                val id = path.last().first
                val open = id in expanded
                val onPath = folder && id == levels.last().first
                val selected = entry != null && b.host.isSelected(entry)
                val fg = (if (selected) palette.selectionForeground else palette.text).toComposeColor()
                val code = entry?.let { b.colorOf(it) }?.let { codeTint(it, palette) }
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clip(MaterialTheme.shapes.medium)
                        .background(when {
                            selected -> palette.selectionBackground.toComposeColor()
                            onPath -> (if (palette.isDark) palette.surfaceHi else palette.surface).toComposeColor()
                            else -> Color.Transparent
                        })
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (entry == null || (entry.isDir && !b.host.selecting())) onNavigate(path.drop(1))
                                else b.host.onClick(entry)
                            },
                            onLongClick = entry?.let { { b.host.onLongClick(it) } },
                        )
                        .padding(start = ((path.size - if (folder) 1 else 0).coerceAtMost(5) * 18).dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (folder) {
                        IconButton(onClick = { expanded = if (open) expanded - id else expanded + id }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                if (open) XnotesIcons.chevronDown else XnotesIcons.chevronRight,
                                stringResource(if (open) R.string.collapse_entry else R.string.expand_entry),
                                tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp),
                            )
                        }
                    } else Spacer(Modifier.size(32.dp))
                    Icon(
                        if (entry == null) XnotesIcons.folder else kindIcon(b.kind(entry)), null,
                        tint = if (selected) fg else (code ?: palette.textDim.toComposeColor()),
                        modifier = Modifier.size(18.dp),
                    )
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (entry != null) OpenMark(b, entry)
                        Text(entry?.let(b::label) ?: top.second, color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
