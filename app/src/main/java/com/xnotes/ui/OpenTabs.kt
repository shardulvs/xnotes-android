package com.xnotes.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.R
import com.xnotes.core.tabs.TabBudget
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
 * was unloaded. Home is the root: going there sets every tab aside, and only opening a file brings
 * the panes back.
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

        /** Whether a session on disk holds edits its file does not, from a pause: it wakes from that rather than its file. */
        internal var session = false

        /** Whether it has been on screen, so a read of it cancelled leaves it as a tab rather than taking it away. */
        internal var seen = false

        val title: String get() = DocumentKind.stripSuffix(name)
        val kind: DocumentKind get() = DocumentKind.ofName(name) ?: DocumentKind.NOTE
    }

    var strip by mutableStateOf(TabStrip())
        private set

    private val tabs = mutableStateMapOf<Long, Tab>()

    operator fun get(id: Long): Tab? = tabs[id]

    /** Home is up. */
    var home by mutableStateOf(true)
        private set

    /** The panes hold nothing: every tab is set aside under Home, until something asks for one on screen. */
    private var resting = true

    /** Bumped each time Home comes up, so the explorer lists its folder afresh. */
    var homeEpoch by mutableStateOf(0)
        private set

    /** The strip is hidden; the tabs stay open behind it. */
    var hidden by mutableStateOf(false)
        private set

    fun toggleHidden() {
        hidden = !hidden
    }

    /** The Open files in tabs preference. Off, opening a file closes the one before it. */
    var enabled by mutableStateOf(true)
        internal set

    /** Tabs turned on or off in Preferences; turned off, what is on screen stays and the rest close, any with unsaved edits staying until asked about. */
    internal fun turn(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) {
            closeHidden()
            settle()
        }
    }

    private var nextId = 1L

    /** The tab each pane shows now. */
    private val inPane = HashMap<Pane, Long>()

    /** The tab a pane was asked to show, until it shows it. */
    private val expecting = HashMap<Pane, Long>()

    /** Whether the app is on screen, where the user can be asked before an unsaved tab is unloaded. */
    var foreground = true
        set(value) {
            val was = field
            field = value
            if (value) {
                if (!was) backWithPdfs()
                fitBudget()
            } else if (was) {
                leftWithPdfs()
            }
        }

    /** A tab the memory budget would unload whose edits only a prompt can keep: Discard or Save, no Cancel. */
    var unloadAsk by mutableStateOf<Long?>(null)
        private set

    /** Tabs whose save for unloading failed, left parked until they are shown again rather than asked about over and over. */
    private val spared = HashSet<Long>()

    /** Files of the tabs closed lately, newest last, for reopening. */
    private val closed = ArrayDeque<Pair<String, String>>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val busy = Mutex()

    init {
        app.onSetAside = ::setAside
        app.onShowing = ::showing
    }

    val isEmpty: Boolean get() = strip.order.isEmpty()

    /** Home, with every tab set aside: their PDFs may export, and opening a file brings them back. */
    fun showHome() {
        if (home && resting) return
        rest()
        settle()
    }

    private fun rest() {
        if (home && resting) return
        resting = true
        home = true
        homeEpoch++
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
        return paneOf(id)?.needsSaving ?: tab.session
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

    /** The identities of the files open in tabs, for the explorer to mark them by. */
    fun openKeys(): Set<String> = strip.order.mapNotNullTo(HashSet()) { id -> tabs[id]?.uri?.let { com.xnotes.platform.PdfExports.keyOf(it) } }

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
        resting = false
        change(capped(strip.open(tab.id))) { leaveHomeFor(tab.id) }
    }

    /** Past [TabBudget.MAX_TABS] the least recently used tab closes, and says so; one with unsaved edits or recording is passed over. */
    private fun capped(s: TabStrip): TabStrip {
        var next = s
        while (next.order.size > TabBudget.MAX_TABS) {
            val gone = next.leastRecent().firstOrNull { !needsSaving(it) && !recording(it) } ?: break
            tabs[gone]?.let { t ->
                t.uri?.let { remember(it, t.name) }
                app.say(app.string(R.string.tab_cap_closed, t.title, TabBudget.MAX_TABS))
            }
            next = next.close(listOf(gone))
        }
        return next
    }

    /** Home stays up while a file opened from it is read, and gives way once it shows. */
    private fun leaveHomeFor(id: Long) {
        if (id in strip && paneOf(id) != null) home = false
    }

    /** Opens the file at [uri] in place of every tab, as with tabs off; the caller has asked about the ones on screen, and any other with unsaved edits stays. */
    fun openOnly(uri: String, name: String? = null) {
        val tab = tabFor(uri) ?: newTab(uri, name ?: app.displayNameOf(uri) ?: "Document")
        val others = strip.order.filter { it != tab.id && closesUnasked(it) }
        others.forEach { id -> tabs[id]?.uri?.let { remember(it, tabs[id]!!.name) } }
        resting = false
        change(strip.open(tab.id).close(others)) { leaveHomeFor(tab.id) }
    }

    /** Closes every tab, as Home does with tabs off; the caller has asked about the ones on screen, and any other with unsaved edits stays. */
    fun closeAll() = close(strip.order.filter(::closesUnasked))

    /** Whether tab [id] may close without asking: it is on screen, asked about already, or holds nothing unsaved. */
    private fun closesUnasked(id: Long): Boolean = paneOf(id) != null || !needsSaving(id)

    /** Opens [first] and [second] side by side, as a split pair; [only], with tabs off, closes every other tab. */
    fun openPair(first: String, second: String, only: Boolean = false, secondName: String? = null) {
        val a = tabFor(first) ?: newTab(first, app.displayNameOf(first) ?: "Document")
        val b = tabFor(second) ?: newTab(second, secondName ?: app.displayNameOf(second) ?: "Document")
        var s = strip
        if (a.id !in s) s = s.open(a.id)
        if (b.id !in s) s = s.copy(order = s.order + b.id)
        s.mateOf(a.id)?.let { s = s.separate(a.id) }
        s.mateOf(b.id)?.let { s = s.separate(b.id) }
        s = s.select(a.id).join(b.id, right = true)
        if (only) s = s.close(s.order.filter { it != a.id && it != b.id && closesUnasked(it) })
        resting = false
        change(capped(s)) { leaveHomeFor(a.id) }
    }

    /** Opens the file at [uri] beside the tab on screen. */
    fun openBeside(uri: String) {
        val tab = tabFor(uri) ?: newTab(uri, app.displayNameOf(uri) ?: "Document")
        val s = if (tab.id in strip) strip else strip.copy(order = strip.order + tab.id)
        resting = false
        change(capped(s.beside(tab.id))) { leaveHomeFor(tab.id) }
    }

    fun select(id: Long) {
        resting = false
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
        resting = false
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
        if (resting || first == null) {
            app.secondary?.let { parkIn(it); it.leavePane(); app.releaseSecondary() }
            parkIn(app)
            app.leavePane()
            letGo(heldPdfs.values.toList())
            heldPdfs.clear()
            releaseDocs(heldDocs.values.toList())
            heldDocs.clear()
            rest()
            fitBudget()
            return
        }
        // A tab crossing to the other pane is set aside before either takes theirs.
        app.secondary?.let { sec ->
            val inFirst = inPane[Pane.PRIMARY]
            val inSecond = inPane[Pane.SECONDARY]
            if (inFirst != null && inFirst != first && inFirst == second) parkIn(app)
            if (inSecond != null && inSecond != second && inSecond == first) parkIn(sec)
        }
        when (bring(app, first)) {
            false -> return realizeAgain()
            null -> return
            true -> Unit
        }
        if (second == null) {
            app.secondary?.let { sec ->
                parkIn(sec)
                sec.leavePane()
                app.releaseSecondary()
            }
            app.focusPane(Pane.PRIMARY)
        } else {
            when (bring(app.secondaryPane(), second)) {
                false -> return realizeAgain()
                null -> return
                true -> Unit
            }
            app.focusPane(if (s.focusB) Pane.SECONDARY else Pane.PRIMARY)
        }
        if (!enabled) closeHidden()
        strip.shown.forEach { spared.remove(it) }
        fitBudget()
    }

    // --- memory ---

    /** The tabs off screen over the budget are unloaded, least recently used first; one that would lose edits is asked about, while the app is on screen. */
    private fun fitBudget() {
        if (unloadAsk != null) return
        val lru = strip.leastRecent().filter { tabs[it]?.parked != null }
        val pick = TabBudget.unload(
            lru,
            bytes = { tabs[it]?.parked?.bytes ?: 0L },
            budget = app.tabBudget(),
            kept = { id -> val p = tabs[id]?.parked; p == null || p.recording || (p.dirty && !p.needsSaving) || id in spared },
            asks = { id -> tabs[id]?.parked?.needsSaving == true },
        )
        pick.unload.forEach(::unload)
        if (pick.ask != null && foreground) unloadAsk = pick.ask
    }

    /** Tab [id] lets go of its document; it opens again from its file. */
    private fun unload(id: Long) {
        val tab = tabs[id] ?: return
        val parked = tab.parked ?: return
        tab.parked = null
        app.dropParked(parked)
    }

    /** The user's answer about [unloadAsk]: Discard unloads it as it is; Save writes it first, [onSaveAs] taking one never saved. */
    fun answerUnload(save: Boolean, onSaveAs: (Long) -> Unit) {
        val id = unloadAsk ?: return
        unloadAsk = null
        val parked = tabs[id]?.parked
        when {
            parked == null -> fitBudget()
            !save -> { unload(id); fitBudget() }
            parked !is ParkedNote || parked.path == null -> onSaveAs(id)
            else -> app.saveParked(parked) { ok ->
                if (ok && tabs[id]?.parked === parked) unload(id) else spared += id
                fitBudget()
            }
        }
    }

    /** The budget changed in Preferences. */
    internal fun budgetChanged() = fitBudget()

    /** Memory runs low: every tab off screen that can go without asking is unloaded. */
    fun trim() {
        for (id in strip.leastRecent()) {
            val parked = tabs[id]?.parked ?: continue
            if (!parked.recording && !parked.dirty) unload(id)
        }
    }

    /** What the tabs off screen hold now, in bytes, for the debug HUD. */
    val parkedBytes: Long get() = tabs.values.sumOf { it.parked?.bytes ?: 0L }

    /** How many tabs are parked, and how many unloaded, for the debug HUD. */
    val parkedCount: Int get() = tabs.values.count { it.parked != null }
    val unloadedCount: Int get() = strip.order.count { tabs[it]?.parked == null && paneOf(it) == null }

    /** A tab that would not open has gone; the panes follow the strip again without it. */
    private suspend fun realizeAgain() {
        if (strip.order.isNotEmpty() || inPane.isNotEmpty()) realize()
    }

    /**
     * Brings tab [id] into [pane]: back from where it was set aside, or read from its file. True once
     * it shows; false when it would not open, the strip then changed for the panes to follow again;
     * null when its read was cancelled with nothing on screen to go back to, which leaves Home up.
     */
    private suspend fun bring(pane: Editor, id: Long): Boolean? {
        if (inPane[pane.pane] == id) return true
        val tab = tabs[id] ?: return false
        expecting[pane.pane] = id
        heldPdfs.remove(id) // on screen the pane holds its PDF
        val parked = tab.parked
        if (parked != null) {
            tab.parked = null
            pane.unpark(parked)
        } else {
            val uri = tab.uri
            if (tab.session && pane.openTabSession(id, fromLaunch = id == launchTab)) Unit
            else if (uri != null) {
                if (tab.kind == DocumentKind.CANVAS) pane.openCanvasAsync(uri, tab.name) else pane.openAsync(uri, tab.name)
            }
        }
        expecting.remove(pane.pane)
        if (inPane[pane.pane] == id) return true
        // It would not open: the pane keeps what it shows. A tab that failed goes; one whose read was
        // cancelled stays, unloaded, unless it was never on screen.
        val keep = inPane[pane.pane]
        val stays = tab.seen && pane.openWasCancelled
        strip = (if (stays) strip else strip.close(listOf(id))).let { s -> if (keep != null && keep in s) s.select(keep) else s }
        if (!stays) tabs.remove(id)
        if (stays && keep == null) {
            showHome()
            return null
        }
        return false
    }

    /** Sets aside what [pane] shows for its tab. */
    private fun parkIn(pane: Editor) {
        val id = inPane.remove(pane.pane)
        val parked = pane.park() ?: return
        val tab = id?.let { tabs[it] }
        if (tab != null && id in strip) keep(tab, parked) else drop(parked)
    }

    /** Closes what [pane] shows: a recording going on there is placed, and the document saved where it autosaves. */
    private fun closeIn(pane: Editor) {
        pane.stopRecording()
        inPane.remove(pane.pane)
        pane.park()?.let(::drop)
    }

    /** With tabs off, only the tabs on screen stay, and any holding unsaved edits. */
    private fun closeHidden() {
        val hidden = strip.order.filter { (resting || it !in strip.shown) && !needsSaving(it) }
        if (hidden.isEmpty()) return
        strip = strip.close(hidden)
        forgetClosed()
    }

    /** Tabs the strip no longer holds let go of what they kept. */
    private fun forgetClosed() {
        val pdfs = ArrayList<String>()
        for (id in tabs.keys.toList()) {
            if (id in strip || id in inPane.values) continue
            val tab = tabs.remove(id) ?: continue
            tab.parked?.let { app.dropParked(it) }
            heldPdfs.remove(id)?.let { pdfs += it }
            heldDocs.remove(id)?.let { releaseDocs(listOf(it)) }
            if (tab.session) app.dropTabSession(id)
        }
        letGo(pdfs)
    }

    private fun keep(tab: Tab, parked: Parked) {
        tab.parked = parked
        parked.path?.let { tab.uri = it }
        parked.name?.let { tab.name = it }
        pdfOf(parked)?.let { heldPdfs[tab.id] = it }
        parked.path?.let { holdDoc(tab.id, it) }
    }

    /** A document set aside for no tab: it goes, and its PDF may export. */
    private fun drop(parked: Parked) {
        app.dropParked(parked)
        pdfOf(parked)?.let { letGo(listOf(it)) }
        parked.path?.let { releaseDocs(listOf(it)) }
    }

    // --- PDF exports ---
    // A PDF tab set aside by a switch keeps its file held, so flipping between tabs never starts an
    // export. Home, closing the tab and leaving the app let it go.

    /** The files of PDF tabs set aside while the app is on screen, by tab. */
    private val heldPdfs = HashMap<Long, String>()

    private fun pdfOf(parked: Parked): String? =
        (parked as? ParkedNote)?.path?.takeIf { DocumentKind.ofName(parked.name.orEmpty()) == DocumentKind.PDF }

    /** The PDFs at [uris] are off the screen for good: their exports may start. */
    private fun letGo(uris: Collection<String>) {
        if (uris.isEmpty()) return
        uris.forEach { com.xnotes.platform.PdfExports.release(it) }
        com.xnotes.platform.PdfExports.kick()
    }

    /** The app left the screen: the PDF tabs set aside may export once a picker's moment has passed. */
    private fun leftWithPdfs() {
        for (uri in heldDocs.values) com.xnotes.platform.sync.SyncEngine.release(uri, com.xnotes.platform.PdfExports.LEAVE_HOLD_MS)
        val uris = heldPdfs.values
        if (uris.isEmpty()) return
        uris.forEach { com.xnotes.platform.PdfExports.release(it, com.xnotes.platform.PdfExports.LEAVE_HOLD_MS) }
        val waits = uris.any { com.xnotes.platform.PdfExports.isWaiting(it) }
        val writing = listOfNotNull(app, app.secondary).any { it.writingNote }
        if (waits || writing) com.xnotes.platform.PdfExports.kick(expecting = !waits)
    }

    /** Back on screen: a PDF tab whose export has not had the chance to start is held again; the rest stay let go. */
    private fun backWithPdfs() {
        heldPdfs.entries.removeAll { (_, uri) -> !com.xnotes.platform.PdfExports.holdAgain(uri) }
        // The same for sync, except that what is on screen is held again whatever the moment.
        heldDocs.entries.removeAll { (id, uri) ->
            if (paneOf(id) != null) {
                com.xnotes.platform.sync.SyncEngine.hold(uri)
                false
            } else {
                !com.xnotes.platform.sync.SyncEngine.holdAgain(uri)
            }
        }
    }

    // --- Google Drive sync ---
    // Every tab's document is held from sync as a PDF tab's is from its export: switching tabs keeps
    // it held, while Home, closing the tab and leaving the app let it go, for its edits to be sent.

    /** The files of the tabs held from sync, by tab. */
    private val heldDocs = HashMap<Long, String>()

    private fun holdDoc(id: Long, uri: String, opened: Boolean = false) {
        val was = heldDocs.put(id, uri)
        if (was != null && was != uri) com.xnotes.platform.sync.SyncEngine.release(was)
        com.xnotes.platform.sync.SyncEngine.hold(uri, opened)
    }

    private fun releaseDocs(uris: Collection<String>) {
        for (uri in uris) com.xnotes.platform.sync.SyncEngine.release(uri)
    }

    /**
     * Drive's newer copy replaced the file at [uri]: a tab set aside off screen with nothing unsaved
     * lets go of its old document, so it opens from the new file.
     */
    internal fun reload(uri: String) {
        for (tab in tabs.values) {
            val u = tab.uri ?: continue
            if (!app.isSameDocument(u, uri) || paneOf(tab.id) != null) continue
            val parked = tab.parked ?: continue
            if (parked.dirty || parked.recording) continue
            tab.parked = null
            app.dropParked(parked)
        }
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
        if (tab != null && id in strip) keep(tab, parked) else drop(parked)
    }

    private fun showing(pane: Editor) {
        val uri = pane.shownUri
        val name = pane.shownName ?: tabs[expecting[pane.pane] ?: -1]?.name ?: app.string(R.string.untitled)
        // Whatever a restart restores is checked against the tab it was meant for.
        val expected = expecting.remove(pane.pane)?.let { tabs[it] }
            ?.takeIf { t -> t.uri == null || uri == null || app.isSameDocument(t.uri!!, uri) }
        val tab = expected
            ?: uri?.let { u -> tabs.values.firstOrNull { t -> t.parked == null && t.id !in inPane.values && t.uri?.let { app.isSameDocument(it, u) } == true } }
            ?: newTab(uri, name)
        tab.uri = uri
        tab.name = name
        tab.seen = true
        inPane[pane.pane] = tab.id
        uri?.let { holdDoc(tab.id, it, opened = true) }
        if (expected != null) return
        // Opened from somewhere other than the strip, a new note say: the strip takes it where it landed, over Home.
        resting = false
        home = false
        strip = when {
            pane.pane == Pane.SECONDARY && strip.split && tab.id != strip.b ->
                (if (tab.id in strip) strip else strip.copy(order = strip.order + tab.id)).join(tab.id, right = true)
            pane.pane == Pane.PRIMARY && tab.id != strip.a ->
                if (tab.id in strip) strip.select(tab.id) else strip.open(tab.id)
            else -> strip
        }
        settle()
    }

    // --- files changing under the tabs ---

    /** Files [matches] picks were deleted: their tabs close, with nothing left to save. */
    internal fun deleted(matches: (String) -> Boolean) {
        val ids = strip.order.filter { id -> tabs[id]?.uri?.let(matches) == true }
        if (ids.isEmpty()) return
        for (id in ids) {
            val tab = tabs[id] ?: continue
            when (val p = tab.parked) {
                is ParkedNote -> { p.document.dirty = false; p.document.path = null }
                is ParkedCanvas -> { p.document.dirty = false; p.document.path = null }
                null -> Unit
            }
            tab.uri = null
            tab.session = false
            app.dropTabSession(id)
        }
        change(strip.close(ids))
    }

    /** A file moved from [old] to [new], renamed [name] when it was: its tab and its document follow it. */
    internal fun moved(old: String, new: String, name: String?) {
        for (tab in tabs.values) {
            val uri = tab.uri ?: continue
            if (uri != old && !app.isSameDocument(uri, old)) continue
            tab.uri = new
            name?.let { tab.name = it }
            if (tab.id in heldPdfs) heldPdfs[tab.id] = new
            if (tab.id in heldDocs) holdDoc(tab.id, new)
            when (val p = tab.parked) {
                is ParkedNote -> { p.document.path = new; name?.let { p.document.displayName = it } }
                is ParkedCanvas -> { p.document.path = new; name?.let { p.document.displayName = it } }
                null -> paneOf(tab.id)?.followMove(uri, new, name)
            }
        }
    }

    // --- across a restart ---

    private val store by lazy { com.xnotes.platform.JsonStore(java.io.File(app.filesDir, "tabs.json")) }

    /**
     * On pause: the tabs, their order and pairs and what is on screen, and a session for each tab
     * whose edits no autosave carries. The first pane's tab is left to that pane's own session.
     */
    fun persist() {
        val list = org.json.JSONArray()
        for (id in strip.order) {
            val tab = tabs[id] ?: continue
            val parked = tab.parked
            val pane = paneOf(id)
            val needs = when {
                parked != null -> parked.dirty && !parked.autosaved
                pane != null -> pane.pane == Pane.SECONDARY && pane.holdsUnsaved
                else -> tab.session
            }
            when {
                needs && parked != null -> if (!parked.inSession || !tab.session) { app.saveTabSession(id, parked); parked.inSession = true }
                needs && pane != null -> app.secondary?.saveTabSession(id, null)
                !needs && tab.session -> app.dropTabSession(id)
            }
            tab.session = needs
            list.put(
                org.json.JSONObject()
                    .put("id", id)
                    .put("uri", tab.uri ?: "")
                    .put("name", tab.name)
                    .put("session", needs),
            )
        }
        val pairs = org.json.JSONObject()
        strip.pairs.forEach { (l, r) -> pairs.put(l.toString(), r) }
        val used = org.json.JSONObject()
        strip.used.forEach { (k, v) -> used.put(k.toString(), v) }
        store.write(
            org.json.JSONObject()
                .put("next", nextId)
                .put("tabs", list)
                .put("pairs", pairs)
                .put("a", strip.a ?: -1L)
                .put("b", strip.b ?: -1L)
                .put("focusB", strip.focusB)
                .put("used", used)
                .put("tick", strip.tick)
                .put("hidden", hidden),
        )
    }

    /** At launch: every tab returns unloaded, under Home. */
    fun restore() {
        val o = runCatching { store.read() }.getOrNull() ?: return
        hidden = o.optBoolean("hidden", false)
        val list = o.optJSONArray("tabs") ?: return
        val order = ArrayList<Long>()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val id = t.optLong("id", -1L).takeIf { it > 0 } ?: continue
            val tab = Tab(id, t.optString("uri").ifEmpty { null }, t.optString("name").ifEmpty { "Document" })
            tab.session = t.optBoolean("session", false)
            if (tab.uri == null && !tab.session) continue
            tabs[id] = tab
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
        val usedJson = o.optJSONObject("used")
        val used = HashMap<Long, Long>()
        usedJson?.keys()?.forEach { k -> k.toLongOrNull()?.let { if (it in order) used[it] = usedJson.optLong(k) } }
        val a = o.optLong("a", -1L).takeIf { it in order }
        val b = o.optLong("b", -1L).takeIf { it in order && a != null && pairs[a] == it }
        strip = TabStrip(order, pairs, a ?: order.firstOrNull(), b, b != null && o.optBoolean("focusB"), used, o.optLong("tick", 0L))
        nextId = (order.maxOrNull() ?: 0L).coerceAtLeast(o.optLong("next", 1L) - 1) + 1
    }

    /**
     * The document the last run left in the first pane holds edits its file lacks: its tab wakes from
     * that session, a tab of its own made when it has none. Returns the tab.
     */
    internal fun adoptSession(uri: String?, name: String?): Long {
        val a = strip.a?.let { tabs[it] }
        val tab = a?.takeIf { t -> if (uri == null) t.uri == null else t.uri?.let { app.isSameDocument(it, uri) } == true }
            ?: uri?.let(::tabFor)
            ?: newTab(uri, name ?: app.string(R.string.untitled)).also { strip = strip.copy(order = strip.order + it.id) }
        tab.session = true
        launchTab = tab.id
        return tab.id
    }

    /** The tab woken from the last run's own session, which may hold a recording that run cut short. */
    private var launchTab: Long? = null

    /** The tabs are back, unloaded; with tabs off, only ones holding unsaved edits stay. */
    fun restored() {
        if (!enabled) closeHidden()
    }

    companion object {
        /** How many closed tabs Ctrl+Shift+T can bring back. */
        const val REOPENABLE = 10
    }
}
