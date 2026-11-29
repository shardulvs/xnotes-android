package com.xnotes.ui

import android.content.Context
import com.xnotes.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TabActions(
    private val editor: Editor,
    private val scope: CoroutineScope,
    private val context: Context,
    private val readerStack: MutableList<ReaderFile>,
    private val readerSplit: MutableList<ReaderFile>,
    private val guarded: (Editor, () -> Unit) -> Unit,
    private val guardedAll: (() -> Unit) -> Unit,
    private val openInto: suspend (Editor, String) -> Unit,
    private val openTreeFile: (String) -> Unit,
    private val showPair: (Triple<String, String, Float>, String, () -> Unit) -> Unit,
) {
    fun followWikiLink(target: String) {
        scope.launch {
            val root = editor.browseRoot
            val hit = root?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { editor.findLinkedFile(it, target) } }
            when {
                hit == null -> editor.say(context.getString(R.string.reader_link_missing, target))
                com.xnotes.core.util.ReaderKind.isReadable(hit.name) -> readerStack.add(com.xnotes.ui.ReaderFile(hit.documentUri, hit.name))
                else -> { readerStack.clear(); readerSplit.clear(); guarded(editor) { openTreeFile(hit.documentUri) } }
            }
        }
    }
    fun shownIn(uri: String) = editor.openPanes.firstOrNull { p -> p.shownUri?.let { p.isSameDocument(it, uri) } == true }
    // A split tab opens as a split; any other tab opens on its own, the split waiting under its tab.
    fun switchTab(uri: String, after: () -> Unit = {}) {
        editor.tabPair(uri)?.let { showPair(it, uri, after); return }
        shownIn(uri)?.let { editor.focusPane(it.pane); after(); return }
        editor.secondary?.takeIf { it.noteOpen }?.let { second ->
            guardedAll { second.goHome(); scope.launch { openInto(editor, uri); after() } }
            return
        }
        val pane = editor.active
        guarded(pane) { scope.launch { openInto(pane, uri); after() } }
    }
    fun closeTab(uri: String) {
        val pane = editor.active
        // In a split, closing a tab on screen closes its pane; the other pane stays.
        if (editor.openPanes.size > 1) shownIn(uri)?.let { p -> guarded(p) { editor.unpairTab(uri); p.goHome(); editor.closeTab(uri) }; return }
        if (pane.shownUri?.let { editor.isSameDocument(it, uri) } != true) { editor.unpairTab(uri); editor.closeTab(uri); return }
        val tabs = editor.openTabs
        val at = tabs.indexOfFirst { editor.isSameDocument(it.uri, uri) }
        val next = tabs.getOrNull(at + 1) ?: tabs.getOrNull(at - 1)
        if (next == null) guarded(pane) { editor.unpairTab(uri); pane.goHome(); editor.closeTab(uri) }
        else switchTab(next.uri) { editor.unpairTab(uri); editor.closeTab(uri) }
    }
    /** Open [uri] in the second pane beside the note, or in place of what the second pane shows. */
    fun splitTab(uri: String) {
        val second = editor.secondaryPane()
        readerSplit.clear()
        if (!second.noteOpen) { editor.splitRatio = 0.5f; editor.splitSwapped = false }
        guarded(second) {
            scope.launch {
                openInto(second, uri)
                if (second.noteOpen) {
                    editor.focusPane(com.xnotes.ui.Pane.SECONDARY)
                    editor.shownUri?.let { first -> second.shownUri?.let { editor.pairTabs(first, it, editor.splitRatio) } }
                } else { editor.abandonSecondary(); editor.message = context.getString(R.string.err_open_second) }
            }
        }
    }
    /** Trade the panes' places, and with them the halves of their split tab. */
    fun swapSides() {
        editor.splitSwapped = !editor.splitSwapped
        editor.shownUri?.let { if (editor.tabPair(it) != null) editor.swapTabPair(it) }
    }
}
