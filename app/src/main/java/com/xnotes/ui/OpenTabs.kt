package com.xnotes.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.tabs.TabStrip
import com.xnotes.core.util.DocumentKind

@Stable
class OpenTabs internal constructor(private val app: Editor) {

    class Tab internal constructor(val id: Long, uri: String, name: String) {
        var uri by mutableStateOf(uri)
            internal set

        var name by mutableStateOf(name)
            internal set

        val title: String get() = DocumentKind.stripSuffix(name)
        val kind: DocumentKind get() = DocumentKind.ofName(name) ?: DocumentKind.NOTE
    }

    interface Host {
        fun openOnly(uri: String)

        fun openPair(first: String, second: String)

        fun closePane(pane: Editor)

        fun showHome()
    }

    var host: Host? = null

    var strip by mutableStateOf(TabStrip())
        private set

    private val tabs = mutableStateMapOf<Long, Tab>()

    operator fun get(id: Long): Tab? = tabs[id]

    val home: Boolean get() = app.openPanes.isEmpty()

    var hidden by mutableStateOf(false)
        private set

    fun toggleHidden() {
        hidden = !hidden
    }

    var enabled by mutableStateOf(false)
        internal set

    internal fun turn(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) {
            strip = strip.retain { it in strip.shown }
            forgetClosed()
        }
    }

    private var nextId = 1L

    private val closed = ArrayDeque<Pair<String, String>>()

    private fun shownPanes(): List<Pair<Editor, String>> {
        val first = app
        val second = app.secondary
        val ordered = if (app.inSplit && app.splitReversed && second != null) listOf(second, first) else listOfNotNull(first, second)
        return ordered.mapNotNull { pane -> pane.takeIf { it.noteOpen && it.missingDocument == null }?.visibleDocumentUri?.let { pane to it } }
    }

    private fun nameOf(pane: Editor): String =
        (if (pane.canvasOpen) pane.infinite.document.displayName else pane.state.document.displayName)
            ?: pane.visibleDocumentUri?.let(app::displayNameOf) ?: app.string(com.xnotes.R.string.untitled)

    private fun tabFor(uri: String): Tab? = tabs.values.firstOrNull { app.isSameDocument(it.uri, uri) }

    private fun tabOf(pane: Editor, uri: String): Tab =
        tabFor(uri)?.also { t -> t.uri = uri; t.name = nameOf(pane) } ?: Tab(nextId++, uri, nameOf(pane)).also { tabs[it.id] = it }

    fun sync() {
        val previous = strip.shown
        val shown = shownPanes().map { (pane, uri) -> pane to tabOf(pane, uri).id }
        var s = strip
        closing?.let { id ->
            if (shown.none { it.second == id }) {
                closing = null
                if (id in s) { remember(id); s = s.close(listOf(id)) }
            }
        }
        when (shown.size) {
            0 -> s = s.copy(a = null, b = null, focusB = false)
            1 -> {
                val id = shown[0].second
                if (id !in s) s = s.open(id)
                // A pair one pane of which closed comes apart: the tab taken out stays, just after the one left showing alone.
                s.mateOf(id)?.let { s = s.separate(it) }
                s = s.copy(a = id, b = null, focusB = false)
            }
            else -> {
                val (left, right) = shown[0].second to shown[1].second
                if (left !in s) s = s.open(left)
                if (right !in s) s = s.copy(order = s.order + right)
                if (s.pairs[left] != right) s = s.copy(a = left, b = null).join(right, right = true)
                s = s.copy(a = left, b = right, focusB = app.active === shown[1].first)
            }
        }
        if (!enabled) s = s.retain { it in s.shown }
        strip = s
        forgetClosed()
        if (enabled) for (id in previous.distinct()) {
            if (id !in s.shown) tabs[id]?.let { app.prepareTab(it.uri, it.name, it.kind) }
        }
        afterSync()
    }

    private fun forgetClosed() {
        tabs.keys.filter { it !in strip }.forEach { tabs.remove(it) }
        retainHidden()
    }

    private fun retainHidden() {
        val hidden = strip.order.filterNot { it in strip.shown }.mapNotNull { tabs[it]?.uri }
        app.retainCachedTabs(if (enabled) hidden.toSet() else emptySet())
    }

    fun paneOf(id: Long): Editor? {
        val uri = tabs[id]?.uri ?: return null
        return shownPanes().firstOrNull { app.isSameDocument(it.second, uri) }?.first
    }

    fun needsSaving(id: Long): Boolean = paneOf(id)?.holdsUnsavedEdits == true

    fun titleOf(id: Long): String = paneOf(id)?.let { if (it.canvasOpen) it.infinite.title else it.title } ?: tabs[id]?.title.orEmpty()

    fun recording(id: Long): Boolean {
        val owner = AudioRecording.session?.owner ?: return false
        val pane = paneOf(id) ?: return false
        return owner === pane || (pane.canvasOpen && owner === pane.infinite)
    }

    fun openKeys(): Set<String> = if (!enabled) emptySet() else strip.order.mapNotNullTo(HashSet()) { id -> tabs[id]?.uri?.let { com.xnotes.platform.PdfExports.keyOf(it) } }

    fun inFolder(id: Long): Boolean = tabs[id]?.uri?.let { app.folderUriOf(it) } != null

    var revealFolder by mutableStateOf<String?>(null)

    fun showInFolder(id: Long): Boolean {
        val folder = tabs[id]?.uri?.let { app.folderUriOf(it) } ?: return false
        revealFolder = folder
        host?.showHome()
        return true
    }

    fun renamed(pane: Editor) {
        val uri = pane.visibleDocumentUri ?: return
        tabFor(uri)?.let { it.uri = uri; it.name = nameOf(pane) }
    }

    private fun realize(next: TabStrip) {
        closing = null
        val want = next.shown.mapNotNull { tabs[it]?.uri }
        val have = shownPanes().map { it.second }
        // The order and pairs change now; what is on screen only once the panes show it, so a
        // cancelled open leaves the strip as the panes are.
        strip = next.copy(a = strip.a, b = strip.b, focusB = strip.focusB)
        val same = want.size == have.size && want.zip(have).all { (w, h) -> app.isSameDocument(w, h) }
        when {
            same -> {
                val focus = if (next.focusB) shownPanes().getOrNull(1)?.first else shownPanes().firstOrNull()?.first
                focus?.let { app.focusPane(it.pane) }
                strip = next
                afterSync()
            }
            want.size == 1 -> host?.openOnly(want[0])
            want.size == 2 -> host?.openPair(want[0], want[1])
        }
    }

    fun select(id: Long) = realize(strip.select(id))
    fun join(id: Long, right: Boolean) = realize(strip.join(id, right))
    fun separate(id: Long) = realize(strip.separate(id))
    fun moveUnit(id: Long, slot: Int) { strip = strip.moveUnit(id, slot) }
    fun detach(id: Long, slot: Int) = realize(strip.detach(id, slot))

    fun swapSides(id: Long) {
        if (strip.mateOf(id) == null) return
        strip = strip.swapSides(id)
        if (app.inSplit && app.openPanes.none { it.stylusInContact }) app.splitReversed = !app.splitReversed
    }

    fun close(ids: Collection<Long>) {
        val gone = ids.filter { it in strip }
        if (gone.isEmpty()) return
        val (shown, hidden) = gone.partition { paneOf(it) != null }
        hidden.forEach(::remember)
        strip = strip.close(hidden).copy(a = strip.a, b = strip.b, focusB = strip.focusB)
        forgetClosed()
        val id = shown.firstOrNull() ?: return
        if (closing == id) return
        val pane = paneOf(id) ?: return
        closing = id
        val nextUri = strip.close(listOf(id)).a?.let { tabs[it]?.uri }
        when {
            app.inSplit || nextUri == null -> host?.closePane(pane)
            else -> host?.openOnly(nextUri)
        }
    }

    fun closePane(pane: Editor) {
        val id = pane.visibleDocumentUri?.let { tabFor(it) }?.id?.takeIf { it in strip }
        if (id != null) close(listOf(id)) else host?.closePane(pane)
    }

    private var closing: Long? = null

    fun closeStopped() {
        closing = null
    }

    fun reveal(id: Long, then: (Editor) -> Unit) {
        paneOf(id)?.let { then(it); return }
        pendingReveal = id to then
        select(id)
    }

    private var pendingReveal: Pair<Long, (Editor) -> Unit>? = null

    private fun afterSync() {
        val (id, then) = pendingReveal ?: return
        val pane = paneOf(id) ?: return
        pendingReveal = null
        then(pane)
    }

    fun reopenClosed() {
        val (uri, _) = closed.removeLastOrNull() ?: return
        host?.openOnly(uri)
    }

    private fun remember(id: Long) {
        val tab = tabs[id] ?: return
        closed.removeAll { app.isSameDocument(it.first, tab.uri) }
        closed.addLast(tab.uri to tab.name)
        while (closed.size > REOPENABLE) closed.removeFirst()
    }

    internal fun deleted(matches: (String) -> Boolean) {
        val ids = strip.order.filter { id -> tabs[id]?.uri?.let(matches) == true }
        if (ids.isEmpty()) return
        strip = strip.close(ids)
        forgetClosed()
    }

    internal fun moved(old: String, new: String, name: String?) {
        for (tab in tabs.values) {
            if (tab.uri != old && !app.isSameDocument(tab.uri, old)) continue
            tab.uri = new
            name?.let { tab.name = it }
        }
        retainHidden()
    }

    private val store by lazy { com.xnotes.platform.JsonStore(java.io.File(app.filesDir, "tabs.json")) }

    fun persist() {
        val list = org.json.JSONArray()
        for (id in strip.order) {
            val tab = tabs[id] ?: continue
            list.put(org.json.JSONObject().put("id", id).put("uri", tab.uri).put("name", tab.name))
        }
        val pairs = org.json.JSONObject()
        strip.pairs.forEach { (l, r) -> pairs.put(l.toString(), r) }
        store.write(
            org.json.JSONObject()
                .put("next", nextId)
                .put("tabs", list)
                .put("pairs", pairs)
                .put("hidden", hidden),
        )
    }

    fun restore() {
        val o = runCatching { store.read() }.getOrNull() ?: return
        hidden = o.optBoolean("hidden", false)
        val list = o.optJSONArray("tabs") ?: return
        val order = ArrayList<Long>()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val id = t.optLong("id", -1L).takeIf { it > 0 } ?: continue
            val uri = t.optString("uri").ifEmpty { null } ?: continue
            tabs[id] = Tab(id, uri, t.optString("name").ifEmpty { app.displayNameOf(uri) ?: uri.substringAfterLast('/') })
            order += id
        }
        val pairsJson = o.optJSONObject("pairs")
        val pairs = HashMap<Long, Long>()
        pairsJson?.keys()?.forEach { k ->
            val l = k.toLongOrNull() ?: return@forEach
            val r = pairsJson.optLong(k, -1L)
            val i = order.indexOf(l)
            if (i >= 0 && order.getOrNull(i + 1) == r) pairs[l] = r
        }
        strip = TabStrip(order, pairs)
        nextId = (order.maxOrNull() ?: 0L).coerceAtLeast(o.optLong("next", 1L) - 1) + 1
    }

    companion object {
        const val REOPENABLE = 10
    }
}
