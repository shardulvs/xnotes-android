package com.xnotes.ui

import com.xnotes.core.model.Rgba

/** The notes and canvases kept as tabs, in strip order; both panes share them. */
val Editor.openTabs: List<com.xnotes.settings.OpenTab>
    get() { sharedTabs.value; return settings.openTabs }

internal fun Editor.setTabs(tabs: List<com.xnotes.settings.OpenTab>) {
    // A split tab whose second half closed or moved away is a tab on its own again.
    val list = tabs.mapIndexed { i, t ->
        if (t.pair != null && tabs.getOrNull(i + 1)?.let { documentKey(it.uri) == documentKey(t.pair) } != true) t.copy(pair = null) else t
    }
    if (list == openTabs) return
    sharedTabs.value = list
    settings = settings.copy(openTabs = list)
    saveSettingsSoon()
}

internal fun Editor.tabIndex(uri: String): Int {
    val key = documentKey(uri)
    return openTabs.indexOfFirst { documentKey(it.uri) == key }
}

fun Editor.closeTab(uri: String) {
    val key = documentKey(uri)
    setTabs(openTabs.filterNot { documentKey(it.uri) == key })
}

fun Editor.moveTabFirst(uri: String) = moveTab(uri, 0)

/** Move the tab of [uri], with the other half of its split tab, to [to] in the list without them. */
fun Editor.moveTab(uri: String, to: Int) {
    val tabs = openTabs.toMutableList()
    var at = tabIndex(uri)
    if (at < 0) return
    if (at > 0 && tabs[at - 1].pair != null) at--
    val moved = List(if (tabs[at].pair != null) 2 else 1) { tabs.removeAt(at) }
    var dest = to.coerceIn(0, tabs.size)
    if (dest > 0 && tabs[dest - 1].pair != null) dest-- // never between a split tab's halves
    tabs.addAll(dest, moved)
    setTabs(tabs)
}

/** The split tab [uri] is half of, as its first and second pane's uris and its divider; null for a tab on its own. */
fun Editor.tabPair(uri: String): Triple<String, String, Float>? {
    val tabs = openTabs
    val at = tabIndex(uri)
    val lead = tabs.getOrNull(at)?.takeIf { it.pair != null } ?: tabs.getOrNull(at - 1)?.takeIf { at > 0 && it.pair != null } ?: return null
    return Triple(lead.uri, tabs[tabs.indexOf(lead) + 1].uri, lead.ratio)
}

/** Keep [first] and [second] as one split tab, [second] moved right after [first]. */
fun Editor.pairTabs(first: String, second: String, ratio: Float) {
    if (documentKey(first) == documentKey(second)) return
    val tabs = unpaired(unpaired(openTabs, first), second).toMutableList()
    val b = tabs.indexOfFirst { documentKey(it.uri) == documentKey(second) }
    if (b < 0) return
    val partner = tabs.removeAt(b)
    val a = tabs.indexOfFirst { documentKey(it.uri) == documentKey(first) }
    if (a < 0) return
    tabs[a] = tabs[a].copy(pair = partner.uri, ratio = ratio, swapped = false)
    tabs.add(a + 1, partner)
    setTabs(tabs)
}

/** Split the split tab [uri] is half of back into two tabs. */
fun Editor.unpairTab(uri: String) = setTabs(unpaired(openTabs, uri))

/** Whether the split tab [uri] is half of shows its second pane first. */
fun Editor.tabPairSwapped(uri: String): Boolean = tabPair(uri)?.let { openTabs.getOrNull(tabIndex(it.first))?.swapped } == true

/** Trade the sides of the split tab [uri] is half of. */
fun Editor.swapTabPair(uri: String) {
    val at = tabPair(uri)?.let { tabIndex(it.first) } ?: return
    setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(swapped = !it[at].swapped) })
}

/** Remember [ratio] as the divider of the split tab [uri] leads. */
fun Editor.setPairRatio(uri: String, ratio: Float) {
    val at = tabIndex(uri)
    if (openTabs.getOrNull(at)?.pair != null) setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(ratio = ratio) })
}

private fun Editor.unpaired(tabs: List<com.xnotes.settings.OpenTab>, uri: String): List<com.xnotes.settings.OpenTab> {
    val key = documentKey(uri)
    return tabs.map { t -> if (t.pair != null && (documentKey(t.uri) == key || documentKey(t.pair) == key)) t.copy(pair = null) else t }
}

fun Editor.colorTab(uri: String, color: Rgba?) {
    val at = tabIndex(uri)
    if (at >= 0) setTabs(openTabs.toMutableList().also { it[at] = it[at].copy(color = color) })
}

/** Close every tab but those of [uris], the documents on screen. */
fun Editor.keepOnlyTabs(uris: List<String>) {
    val keys = uris.map(::documentKey).toSet()
    setTabs(openTabs.filter { documentKey(it.uri) in keys })
}
