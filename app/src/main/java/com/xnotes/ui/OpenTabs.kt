package com.xnotes.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.tabs.TabStrip
import com.xnotes.core.util.DocumentKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The open files as tabs. The strip ([TabStrip]) says what the two panes should show; this brings
 * each pane's document in, setting aside the tab that leaves it ([Parked]) or reading a tab that
 * was unloaded. Home shows over the tabs without closing them.
 *
 * Every document a pane starts showing comes through [showing], and every one it lets go through
 * [setAside], whoever opened it, so the tabs and the panes cannot drift apart.
 */
@Stable
class OpenTabs internal constructor(private val app: Editor) {

    class Tab internal constructor(val id: Long, uri: String?, name: String) {
        /** The file, or null for a note never saved. */
        var uri by mutableStateOf(uri)
            internal set

        /** The file name, with its extension. */
        var name by mutableStateOf(name)
            internal set

        /** The document while it waits off screen; null while it is on screen or unloaded. */
        var parked by mutableStateOf<Parked?>(null)
            internal set

        val title: String get() = DocumentKind.stripSuffix(name)
        val kind: DocumentKind get() = DocumentKind.ofName(name) ?: DocumentKind.NOTE
    }

    var strip by mutableStateOf(TabStrip())
        private set

    private val tabs = mutableStateMapOf<Long, Tab>()

    operator fun get(id: Long): Tab? = tabs[id]

    /** Home is up, over whatever tabs are open. */
    var home by mutableStateOf(true)
        private set

    /** Bumped each time Home comes up, so the explorer lists its folder afresh. */
    var homeEpoch by mutableStateOf(0)
        private set

    /** The Open files in tabs preference. Off, opening a file closes the one before it. */
    var enabled by mutableStateOf(true)

    private var nextId = 1L

    /** The tab each pane shows now. */
    private val inPane = HashMap<Pane, Long>()

    /** The tab a pane was asked to show, until it shows it. */
    private val expecting = HashMap<Pane, Long>()

    /** Files of the tabs closed lately, newest last, for reopening. */
    private val closed = ArrayDeque<Pair<String, String>>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val busy = Mutex()

    init {
        app.onSetAside = ::setAside
        app.onShowing = ::showing
    }

    val isEmpty: Boolean get() = strip.order.isEmpty()

    fun showHome() {
        if (home) return
        home = true
        homeEpoch++
    }

    /** Back from Home to the tabs, when there are any. */
    fun leaveHome(): Boolean {
        if (isEmpty) return false
        home = false
        return true
    }

    /** The pane showing tab [id], if one does. */
    fun paneOf(id: Long): Editor? = when (id) {
        inPane[Pane.PRIMARY] -> app
        inPane[Pane.SECONDARY] -> app.secondary
        else -> null
    }

    /** The tab [pane] shows. */
    fun tabIn(pane: Editor): Tab? = inPane[pane.pane]?.let { tabs[it] }

    fun tabFor(uri: String): Tab? = tabs.values.firstOrNull { t -> t.uri?.let { app.isSameDocument(it, uri) } == true }

    /** Whether closing tab [id] would lose edits, so the user is asked first. */
    fun needsSaving(id: Long): Boolean {
        val tab = tabs[id] ?: return false
        tab.parked?.let { return it.needsSaving }
        return paneOf(id)?.needsSaving == true
    }

    /** What tab [id] is called now, following a rename made while it is on screen. */
    fun titleOf(id: Long): String = paneOf(id)?.shownTitle ?: tabs[id]?.title.orEmpty()

    /** Whether a recording goes on in tab [id]. */
    fun recording(id: Long): Boolean {
        val owner = AudioRecording.session?.owner ?: return false
        tabs[id]?.parked?.let { return owner === it.recorder }
        val pane = paneOf(id) ?: return false
        return owner === pane || owner === pane.infiniteOrNullForTabs
    }

    /** Whether tab [id]'s file lies in the explorer's folder, so Show in folder can find it. */
    fun inFolder(id: Long): Boolean = tabs[id]?.uri?.let { app.autosaves(it) } == true

    /** A folder the explorer is to open, for Show in folder; taken once it is. */
    var revealFolder by mutableStateOf<String?>(null)

    /** Show in folder: Home, on the folder holding tab [id]'s file. False when it is not in the explorer's folder. */
    fun showInFolder(id: Long): Boolean {
        val folder = tabs[id]?.uri?.let { app.folderUriOf(it) } ?: return false
        revealFolder = folder
        showHome()
        return true
    }

    /** The tab [pane] shows was renamed there: the tab takes the new name. */
    fun renamed(pane: Editor) {
        val tab = tabIn(pane) ?: return
        pane.shownUri?.let { tab.uri = it }
        pane.shownName?.let { tab.name = it }
    }

    private fun newTab(uri: String?, name: String): Tab = Tab(nextId++, uri, name).also { tabs[it.id] = it }

    // --- what the strip asks for ---

    /** Opens the file at [uri] in a tab of its own, or goes to its tab when it has one. */
    fun open(uri: String, name: String? = null) {
        val tab = tabFor(uri) ?: newTab(uri, name ?: app.displayNameOf(uri) ?: "Document")
        change(strip.open(tab.id)) { leaveHomeFor(tab.id) }
    }

    /** Home stays up while a file opened from it is read, and gives way once it shows. */
    private fun leaveHomeFor(id: Long) {
        if (id in strip && paneOf(id) != null) home = false
    }

    /** Opens the file at [uri] in place of every tab, as with tabs off; the caller has asked about unsaved ones. */
    fun openOnly(uri: String, name: String? = null) {
        val tab = tabFor(uri) ?: newTab(uri, name ?: app.displayNameOf(uri) ?: "Document")
        val others = strip.order.filter { it != tab.id }
        others.forEach { id -> tabs[id]?.uri?.let { remember(it, tabs[id]!!.name) } }
        change(strip.open(tab.id).close(others)) { leaveHomeFor(tab.id) }
    }

    /** Closes every tab, as Home does with tabs off; the caller has asked about unsaved ones. */
    fun closeAll() = close(strip.order)

    /** Opens [first] and [second] side by side, as a split pair; [only], with tabs off, closes every other tab. */
    fun openPair(first: String, second: String, only: Boolean = false) {
        val a = tabFor(first) ?: newTab(first, app.displayNameOf(first) ?: "Document")
        val b = tabFor(second) ?: newTab(second, app.displayNameOf(second) ?: "Document")
        var s = strip
        if (a.id !in s) s = s.open(a.id)
        if (b.id !in s) s = s.copy(order = s.order + b.id)
        s.mateOf(a.id)?.let { s = s.separate(a.id) }
        s.mateOf(b.id)?.let { s = s.separate(b.id) }
        s = s.select(a.id).join(b.id, right = true)
        if (only) s = s.close(s.order.filter { it != a.id && it != b.id })
        change(s) { leaveHomeFor(a.id) }
    }

    /** Opens the file at [uri] beside the tab on screen. */
    fun openBeside(uri: String) {
        val tab = tabFor(uri) ?: newTab(uri, app.displayNameOf(uri) ?: "Document")
        val s = if (tab.id in strip) strip else strip.copy(order = strip.order + tab.id)
        change(s.beside(tab.id)) { leaveHomeFor(tab.id) }
    }

    fun select(id: Long) {
        home = false
        change(strip.select(id))
    }

    fun beside(id: Long) = change(strip.beside(id))
    fun join(id: Long, right: Boolean) = change(strip.join(id, right))
    fun separate(id: Long) = change(strip.separate(id))
    fun swapSides(id: Long) = change(strip.swapSides(id))
    fun moveUnit(id: Long, slot: Int) = change(strip.moveUnit(id, slot))
    fun detach(id: Long, slot: Int) = change(strip.detach(id, slot))

    /** Takes the tab [pane] shows out of its split, leaving the other on screen alone. */
    fun separatePane(pane: Editor) {
        inPane[pane.pane]?.let { separate(it) }
    }

    /** Closes [ids] without asking; the caller has asked about any that [needsSaving]. */
    fun close(ids: Collection<Long>) {
        val gone = ids.filter { it in strip }
        if (gone.isEmpty()) return
        for (id in gone) {
            val tab = tabs[id] ?: continue
            tab.uri?.let { remember(it, tab.name) }
        }
        change(strip.close(gone))
    }

    /** Shows tab [id], then hands [then] the pane it is in, as closing it does to ask first. */
    fun reveal(id: Long, then: (Editor) -> Unit) {
        home = false
        change(strip.select(id)) { paneOf(id)?.let(then) }
    }

    /** Opens the tab closed last again, if its file is still there to open. */
    fun reopenClosed() {
        val (uri, name) = closed.removeLastOrNull() ?: return
        open(uri, name)
    }

    private fun remember(uri: String, name: String) {
        closed.removeAll { app.isSameDocument(it.first, uri) }
        closed.addLast(uri to name)
        while (closed.size > REOPENABLE) closed.removeFirst()
    }

    private fun change(next: TabStrip, after: (() -> Unit)? = null) {
        strip = next
        settle(after)
    }

    private fun settle(after: (() -> Unit)? = null) {
        scope.launch {
            busy.withLock { realize() }
            after?.invoke()
        }
    }

    // --- bringing the panes in line ---

    private suspend fun realize() {
        // A tab closed while on screen goes first, so the pane can take the next.
        for (pane in listOfNotNull(app, app.secondary)) {
            val id = inPane[pane.pane] ?: continue
            if (id !in strip) closeIn(pane)
        }
        forgetClosed()
        val s = strip
        val first = s.a
        val second = s.b
        // A tab crossing to the other pane is set aside before either takes theirs.
        app.secondary?.let { sec ->
            val inFirst = inPane[Pane.PRIMARY]
            val inSecond = inPane[Pane.SECONDARY]
            if (inFirst != null && inFirst != first && inFirst == second) parkIn(app)
            if (inSecond != null && inSecond != second && inSecond == first) parkIn(sec)
        }
        if (first == null) {
            app.secondary?.let { parkIn(it); it.leavePane(); app.releaseSecondary() }
            parkIn(app)
            app.leavePane()
            showHome()
            return
        }
        if (!bring(app, first)) return realizeAgain()
        if (second == null) {
            app.secondary?.let { sec ->
                parkIn(sec)
                sec.leavePane()
                app.releaseSecondary()
            }
            app.focusPane(Pane.PRIMARY)
        } else {
            if (!bring(app.secondaryPane(), second)) return realizeAgain()
            app.focusPane(if (s.focusB) Pane.SECONDARY else Pane.PRIMARY)
        }
        if (!enabled) closeHidden()
    }

    /** A tab that would not open has gone; the panes follow the strip again without it. */
    private suspend fun realizeAgain() {
        if (strip.order.isNotEmpty() || inPane.isNotEmpty()) realize()
    }

    /** Brings tab [id] into [pane]: back from where it was set aside, or read from its file. */
    private suspend fun bring(pane: Editor, id: Long): Boolean {
        if (inPane[pane.pane] == id) return true
        val tab = tabs[id] ?: return false
        expecting[pane.pane] = id
        val parked = tab.parked
        if (parked != null) {
            tab.parked = null
            pane.unpark(parked)
        } else {
            val uri = tab.uri
            if (uri != null) {
                if (tab.kind == DocumentKind.CANVAS) pane.openCanvasAsync(uri, tab.name) else pane.openAsync(uri, tab.name)
            }
        }
        expecting.remove(pane.pane)
        if (inPane[pane.pane] == id) return true
        // It would not open: the tab goes, and the pane keeps what it shows.
        val keep = inPane[pane.pane]
        strip = strip.close(listOf(id)).let { s -> if (keep != null && keep in s) s.select(keep) else s }
        tabs.remove(id)
        return false
    }

    /** Sets aside what [pane] shows for its tab. */
    private fun parkIn(pane: Editor) {
        val id = inPane.remove(pane.pane)
        val parked = pane.park() ?: return
        val tab = id?.let { tabs[it] }
        if (tab != null && id in strip) keep(tab, parked) else app.dropParked(parked)
    }

    /** Closes what [pane] shows: a recording going on there is placed, and the document saved where it autosaves. */
    private fun closeIn(pane: Editor) {
        pane.stopRecording()
        inPane.remove(pane.pane)
        pane.park()?.let { app.dropParked(it) }
    }

    /** With tabs off, only the tabs on screen stay. */
    private fun closeHidden() {
        val hidden = strip.order.filter { it !in strip.shown && !needsSaving(it) }
        if (hidden.isEmpty()) return
        strip = strip.close(hidden)
        forgetClosed()
    }

    /** Tabs the strip no longer holds let go of what they kept. */
    private fun forgetClosed() {
        for (id in tabs.keys.toList()) {
            if (id in strip || id in inPane.values) continue
            tabs.remove(id)?.parked?.let { app.dropParked(it) }
        }
    }

    private fun keep(tab: Tab, parked: Parked) {
        tab.parked = parked
        parked.path?.let { tab.uri = it }
        parked.name?.let { tab.name = it }
    }

    // --- what the panes report ---

    /** A touch gave [pane] the focus: the strip's focused half follows. */
    internal fun focused(pane: Pane) {
        val s = strip
        val b = s.b ?: return
        val a = s.a ?: return
        if (s.focusB != (pane == Pane.SECONDARY)) strip = s.select(if (pane == Pane.SECONDARY) b else a)
    }

    private fun setAside(pane: Editor, parked: Parked) {
        val id = inPane.remove(pane.pane)
        val tab = id?.let { tabs[it] }
        if (tab != null && id in strip) keep(tab, parked) else app.dropParked(parked)
    }

    private fun showing(pane: Editor) {
        val uri = pane.shownUri
        val name = pane.shownName ?: tabs[expecting[pane.pane] ?: -1]?.name ?: "Untitled"
        val expected = expecting.remove(pane.pane)?.let { tabs[it] }
        val tab = expected
            ?: uri?.let { u -> tabs.values.firstOrNull { t -> t.parked == null && t.id !in inPane.values && t.uri?.let { app.isSameDocument(it, u) } == true } }
            ?: newTab(uri, name)
        tab.uri = uri
        tab.name = name
        inPane[pane.pane] = tab.id
        if (expected != null) return
        // Opened from somewhere other than the strip: the strip takes it where it landed.
        strip = when {
            pane.pane == Pane.SECONDARY && strip.split && tab.id != strip.b ->
                (if (tab.id in strip) strip else strip.copy(order = strip.order + tab.id)).join(tab.id, right = true)
            pane.pane == Pane.PRIMARY && tab.id != strip.a ->
                if (tab.id in strip) strip.select(tab.id) else strip.open(tab.id)
            else -> strip
        }
        settle()
    }

    companion object {
        /** How many closed tabs Ctrl+Shift+T can bring back. */
        const val REOPENABLE = 10
    }
}
