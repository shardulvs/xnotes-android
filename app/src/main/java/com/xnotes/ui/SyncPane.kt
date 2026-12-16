package com.xnotes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.sync.Answer
import com.xnotes.core.sync.Direction
import com.xnotes.core.sync.LogBlock
import com.xnotes.core.sync.LogEntry
import com.xnotes.core.sync.LogKind
import com.xnotes.core.sync.Mark
import com.xnotes.core.sync.Queued
import com.xnotes.core.sync.Question
import com.xnotes.core.sync.SyncIgnore
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.sync.SyncRecord
import com.xnotes.core.sync.WaitReason
import com.xnotes.core.sync.Waiting
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.sync.SyncEngine
import com.xnotes.settings.Preferences
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow

/** Opens Google's sign-in page in a Custom Tab where the browser offers one, else in the browser itself. */
internal fun openSignIn(context: Context, url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        // The Custom Tabs protocol is these extras; no library is needed to ask for one.
        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        .putExtra("android.support.customtabs.extra.SHARE_STATE", 2)
    return runCatching { context.startActivity(intent) }.isSuccess
}

/** A path's last part without its document extension, as the explorer names notes. */
private fun shownName(path: String): String = DocumentKind.stripSuffix(SyncPaths.name(path))

/** The folder holding [path], or the top folder's name for one there. */
@Composable
private fun shownFolder(path: String): String =
    SyncPaths.parent(path).ifEmpty { stringResource(R.string.sync_folder_top) }

/** Which notes a list on the Sync page holds. */
private enum class SyncList { SYNCED, DRIVE_ONLY, IGNORED }

/** What the page beside the rail shows. */
private enum class SyncView(val list: SyncList? = null) {
    CHANGES, NEEDS_YOU, SYNCED(SyncList.SYNCED), DRIVE_ONLY(SyncList.DRIVE_ONLY), IGNORED(SyncList.IGNORED), RECENT, SETTINGS,
}

/** The width from which the rail and its page sit side by side, and the rail's share of it. */
private val TWO_PANES = 720.dp
private val RAIL_WIDTH = 296.dp

/** The page width from which rows lay out as a table with columns. */
private val TABLE_WIDTH = 520.dp

/** How many lines a block of Recent shows before Show more. */
private const val BLOCK_ROWS = 8

/**
 * The Sync page. Before connecting: the button that starts it. After: a rail with the state, the
 * lists and the settings, and beside it the one picked; on a narrow screen the rail, then the pick.
 * While a note covers it ([live] false) it holds still, so nothing under the note recomposes or animates.
 */
@Composable
internal fun SyncPane(editor: Editor, sidebarOpen: Boolean, onShowSidebar: () -> Unit, live: Boolean = true) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val s by remember(live) { if (live) SyncEngine.state else emptyFlow<SyncEngine.State>() }.collectAsState(SyncEngine.state.value)
    val prefs = remember(editor.prefsVersion) { editor.preferences }
    // Null shows the rail alone on a narrow screen, and Changes beside it on a wide one.
    var view by remember { mutableStateOf<SyncView?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var confirmIgnoreAll by remember { mutableStateOf(false) }
    val ignoreAll = { on: Boolean ->
        SyncEngine.ignore("", folder = true, on = on) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
    }
    var deleting by remember { mutableStateOf<String?>(null) }
    val connect = {
        SyncEngine.connect { url -> if (!openSignIn(context, url)) SyncEngine.cancelSignIn() }
    }
    LaunchedEffect(s.connected) { if (!s.connected) view = null }
    LaunchedEffect(s.questions.isEmpty()) { if (s.questions.isEmpty() && view == SyncView.NEEDS_YOU) view = SyncView.CHANGES }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!sidebarOpen) {
                Tooltip(stringResource(R.string.show_sidebar)) {
                    IconButton(onClick = onShowSidebar) {
                        Icon(XnotesIcons.menu, stringResource(R.string.show_sidebar), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                    }
                }
            }
            Text(stringResource(R.string.sync), color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1)
            AboutSync()
            Spacer(Modifier.weight(1f))
            if (s.connected) {
                FilledButton(XnotesIcons.sync, stringResource(R.string.sync), enabled = !busy(s)) { SyncEngine.run(Direction.SYNC) }
                SyncOverflow(s.allIgnored, onIgnoreAll = { if (s.allIgnored) ignoreAll(false) else confirmIgnoreAll = true }, onDisconnect = { confirmDisconnect = true })
            }
        }
        if (!s.connected) {
            NotConnected(s, connect, Modifier.weight(1f).fillMaxWidth())
        } else {
            // Worked out again when a list changes, not on every step of a transfer.
            val rows = remember(s.queue, s.waiting, s.behind, s.transfers.keys) { queueRows(s) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                val wide = maxWidth >= TWO_PANES
                val shown = view ?: if (wide) SyncView.CHANGES else null
                val open = { v: SyncView -> view = v }
                val page = @Composable { v: SyncView, onBack: (() -> Unit)?, modifier: Modifier ->
                    SyncPage(editor, s, prefs, rows, v, onBack, open, { deleting = it }, connect, modifier)
                }
                when {
                    wide -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Rail(s, prefs, rows, shown, live, Modifier.width(RAIL_WIDTH).fillMaxHeight(), open)
                        page(shown ?: SyncView.CHANGES, null, Modifier.weight(1f).fillMaxHeight())
                    }
                    shown == null -> Rail(s, prefs, rows, null, live, Modifier.fillMaxSize(), open)
                    else -> {
                        BackHandler { view = null }
                        page(shown, { view = null }, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    if (confirmDisconnect) {
        SheetDialog(
            title = stringResource(R.string.sync_disconnect_title),
            onDismiss = { confirmDisconnect = false },
            text = stringResource(R.string.sync_disconnect_body),
            foot = {
                ConfirmButtons(stringResource(R.string.sync_disconnect), { confirmDisconnect = false }, ButtonKind.DESTROY) {
                    confirmDisconnect = false
                    SyncEngine.disconnect()
                }
            },
        )
    }
    if (confirmIgnoreAll) {
        SheetDialog(
            title = stringResource(R.string.sync_dont_sync_all_title),
            onDismiss = { confirmIgnoreAll = false },
            text = stringResource(R.string.sync_dont_sync_all_body),
            foot = {
                ConfirmButtons(stringResource(R.string.sync_dont_sync), { confirmIgnoreAll = false }, ButtonKind.DESTROY) {
                    confirmIgnoreAll = false
                    ignoreAll(true)
                }
            },
        )
    }
    deleting?.let { DeleteFromDriveDialog(editor, it) { deleting = null } }
}

/** The (i) beside the title: what sync does, for whoever wants to read it. */
@Composable
private fun AboutSync() {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Tooltip(stringResource(R.string.sync_about)) {
            IconButton(onClick = { open = true }) {
                Icon(XnotesIcons.info, stringResource(R.string.sync_about), tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(380.dp)) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.sync_intro), color = palette.text.toComposeColor(), fontSize = 14.sp, lineHeight = 20.sp)
                for (point in listOf(R.string.sync_point_upload, R.string.sync_point_cloud, R.string.sync_point_conflict, R.string.sync_point_scope, R.string.sync_connect_hint)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(XnotesIcons.dot, null, tint = palette.accent.toComposeColor(), modifier = Modifier.padding(top = 3.dp).size(14.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(point), color = palette.textDim.toComposeColor(), fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

/** The header's ⋮: a look at Drive, reading all of it again, the whole folder's Don't sync, and disconnecting. */
@Composable
private fun SyncOverflow(allIgnored: Boolean, onIgnoreAll: () -> Unit, onDisconnect: () -> Unit) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Tooltip(stringResource(R.string.more)) {
            IconButton(onClick = { open = true }) {
                Icon(XnotesIcons.more, stringResource(R.string.more), tint = palette.text.toComposeColor(), modifier = Modifier.size(20.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(stringResource(R.string.sync_fetch), XnotesIcons.fetch, onClick = { open = false; SyncEngine.run(Direction.FETCH) })
            MenuItem(stringResource(R.string.sync_read_all), XnotesIcons.cloud, onClick = { open = false; SyncEngine.check(full = true) })
            MenuDivider()
            if (allIgnored) MenuItem(stringResource(R.string.sync_sync_all), XnotesIcons.sync, onClick = { open = false; onIgnoreAll() })
            else MenuItem(stringResource(R.string.sync_dont_sync_all), XnotesIcons.thisDevice, danger = true, onClick = { open = false; onIgnoreAll() })
            MenuItem(stringResource(R.string.sync_disconnect), XnotesIcons.close, danger = true, onClick = { open = false; onDisconnect() })
        }
    }
}

/** Before sync is connected: the circular arrows, one line, and the button. */
@Composable
private fun NotConnected(s: SyncEngine.State, onConnect: () -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).padding(24.dp).padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(XnotesIcons.sync, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(40.dp))
            Text(stringResource(R.string.sync_lead), color = palette.text.toComposeColor(), fontSize = 17.sp, textAlign = TextAlign.Center)
            if (s.status == SyncEngine.Status.SIGNING_IN) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent.toComposeColor())
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sync_signing_in), color = palette.text.toComposeColor(), fontSize = 14.sp)
                    Spacer(Modifier.width(4.dp))
                    TextAction(stringResource(R.string.cancel)) { SyncEngine.cancelSignIn() }
                }
            } else {
                FilledButton(XnotesIcons.sync, stringResource(R.string.sync_connect_drive), enabled = SyncEngine.configured, onClick = onConnect)
            }
            if (!SyncEngine.configured) {
                Text(stringResource(R.string.sync_no_client), color = palette.textDim.toComposeColor(), fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            s.trouble?.takeIf { it == SyncEngine.Trouble.NOT_GRANTED || it == SyncEngine.Trouble.FAILED }?.let {
                Text(troubleText(it), color = palette.danger.toComposeColor(), fontSize = 13.5.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

// --- the rail ---

private fun busy(s: SyncEngine.State): Boolean = s.status == SyncEngine.Status.CHECKING || s.status == SyncEngine.Status.SIGNING_IN

/** How many notes Changes lists, each once. */
private fun QueueRows.count(s: SyncEngine.State): Int = s.transfers.size + pushNext.size + pushWaits.size + pullNext.size + pullWaits.size

/** The left of the page: the state, a row for each thing the page shows, and Drive's space at its foot. */
@Composable
private fun Rail(s: SyncEngine.State, prefs: Preferences, rows: QueueRows, shown: SyncView?, live: Boolean, modifier: Modifier, onOpen: (SyncView) -> Unit) {
    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.medium).background(panelColors().card)) {
        // At least the rail's height, so the space sits at its foot until the rows need to scroll.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusBlock(s, prefs, live)
            RailRow(XnotesIcons.sync, stringResource(R.string.sync_changes), shown == SyncView.CHANGES, rows.count(s)) { onOpen(SyncView.CHANGES) }
            if (s.questions.isNotEmpty()) {
                val asked = s.questions.distinctBy { SyncPaths.key(it.path) }.size
                RailRow(XnotesIcons.conflict, stringResource(R.string.sync_state_needs_you), shown == SyncView.NEEDS_YOU, asked, alert = true) { onOpen(SyncView.NEEDS_YOU) }
            }
            RailDivider()
            RailRow(XnotesIcons.synced, stringResource(R.string.sync_count_synced), shown == SyncView.SYNCED, s.synced.size) { onOpen(SyncView.SYNCED) }
            RailRow(XnotesIcons.cloud, stringResource(R.string.sync_count_drive), shown == SyncView.DRIVE_ONLY, s.driveOnly.size) { onOpen(SyncView.DRIVE_ONLY) }
            RailRow(XnotesIcons.thisDevice, stringResource(R.string.sync_count_ignored), shown == SyncView.IGNORED, s.ignored.size) { onOpen(SyncView.IGNORED) }
            RailDivider()
            RailRow(XnotesIcons.history, stringResource(R.string.sync_recent), shown == SyncView.RECENT) { onOpen(SyncView.RECENT) }
            RailRow(XnotesIcons.tune, stringResource(R.string.sync_settings), shown == SyncView.SETTINGS) { onOpen(SyncView.SETTINGS) }
            Spacer(Modifier.weight(1f))
            SpaceBlock(s)
        }
    }
}

/** A row of the rail, filled and edged in the accent while its page shows; a red badge when it needs the user. */
@Composable
private fun RailRow(icon: ImageVector, label: String, selected: Boolean, count: Int? = null, alert: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    val fg = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor()
    val danger = palette.danger.toComposeColor()
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(shape)
            .then(if (selected) Modifier.background(palette.selectionBackground.toComposeColor()).border(1.dp, palette.accent.toComposeColor(), shape) else Modifier)
            .selectable(selected, role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (alert) danger else palette.accent.toComposeColor(), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null && alert) {
            Box(Modifier.height(22.dp).widthIn(min = 22.dp).clip(CircleShape).background(danger).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                Text("$count", color = palette.materialColors.onError.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        } else if (count != null) {
            Text("$count", color = if (selected) fg else palette.textDim.toComposeColor(), fontSize = 13.sp)
        }
    }
}

@Composable
private fun RailDivider() {
    Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(LocalPalette.current.border.toComposeColor()))
}

/** The state in a few words, its mark (none while a pass runs, for the spinner) and whether it is trouble. */
private class StateView(val icon: ImageVector?, val tint: Color, val text: String, val danger: Boolean = false)

@Composable
private fun stateView(s: SyncEngine.State): StateView {
    val palette = LocalPalette.current
    val danger = palette.danger.toComposeColor()
    val dim = palette.textDim.toComposeColor()
    val accent = palette.accent.toComposeColor()
    // What the next pass moves: a paused note waits on the user, not on sync.
    val send = s.waiting.size
    val fetch = s.behind.size
    return when {
        s.status == SyncEngine.Status.SIGNING_IN -> StateView(null, accent, stringResource(R.string.sync_state_signing_in))
        s.status == SyncEngine.Status.CHECKING && s.queueTotal > 0 ->
            StateView(null, accent, stringResource(R.string.sync_state_moving, (s.queueTotal - s.queue.size + 1).coerceIn(1, s.queueTotal), s.queueTotal))
        s.status == SyncEngine.Status.CHECKING -> StateView(null, accent, stringResource(R.string.sync_state_checking))
        s.trouble != null -> StateView(XnotesIcons.alert, danger, stringResource(R.string.sync_state_stopped), danger = true)
        s.questions.isNotEmpty() -> StateView(XnotesIcons.conflict, danger, stringResource(R.string.sync_state_needs_you), danger = true)
        s.status == SyncEngine.Status.NO_WIFI -> StateView(XnotesIcons.wifi, dim, stringResource(R.string.sync_state_no_wifi))
        s.status == SyncEngine.Status.OFFLINE -> StateView(XnotesIcons.wifi, dim, stringResource(R.string.sync_state_offline))
        fetch == 0 && send > 0 -> StateView(XnotesIcons.push, accent, pluralStringResource(R.plurals.sync_state_to_send, send, send))
        send == 0 && fetch > 0 -> StateView(XnotesIcons.pull, accent, pluralStringResource(R.plurals.sync_state_to_fetch, fetch, fetch))
        send > 0 -> StateView(
            XnotesIcons.sync, accent,
            stringResource(R.string.sync_state_send_fetch, pluralStringResource(R.plurals.sync_state_to_send, send, send), pluralStringResource(R.plurals.sync_state_to_fetch, fetch, fetch)),
        )
        else -> StateView(XnotesIcons.synced, accent, stringResource(R.string.sync_state_up_to_date))
    }
}

/** The rail's head: the state on its tile, when sync last ran and runs next, and what is left to upload. */
@Composable
private fun StatusBlock(s: SyncEngine.State, prefs: Preferences, live: Boolean) {
    val palette = LocalPalette.current
    val state = stateView(s)
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(panelColors().raised), contentAlignment = Alignment.Center) {
                // Under a note the spinner would keep asking for frames nobody sees.
                if (state.icon != null) Icon(state.icon, null, tint = state.tint, modifier = Modifier.size(26.dp))
                else if (live) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = state.tint)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    state.text, color = if (state.danger) state.tint else palette.text.toComposeColor(),
                    fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(whenText(s, prefs, live), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (s.upLeft > 0L) UploadLeft(s)
    }
}

/** When sync last ran, and when it runs next, counting down each second; or that it waits for Sync. */
@Composable
private fun whenText(s: SyncEngine.State, prefs: Preferences, live: Boolean): String {
    val context = LocalContext.current
    val at = s.lastPass?.at ?: s.lastChecked
    val last = if (at > 0L) stringResource(R.string.sync_last_sync, clockOf(context, at)) else stringResource(R.string.sync_last_never)
    val next = when {
        prefs.syncInterval <= 0 -> stringResource(R.string.sync_checks_manual)
        s.status == SyncEngine.Status.CHECKING || s.nextCheck <= 0L -> null
        else -> {
            val now = if (live) rememberNow(1_000L) else System.currentTimeMillis()
            val left = ((s.nextCheck - now + 999L) / 1000L).coerceAtLeast(0L)
            stringResource(R.string.sync_next_in, "%d:%02d".format(left / 60, left % 60))
        }
    }
    return if (next == null) last else "$last · $next"
}

/** How much is left to upload, and one bar for all of it: what moves now, what this pass sends next and what waits. */
@Composable
private fun UploadLeft(s: SyncEngine.State) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val done = s.upDone
    val fraction = (done.toFloat() / (done + s.upLeft)).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sync_up_left), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(Formatter.formatShortFileSize(context, s.upLeft) + " · ${(fraction * 100).toInt()}%", color = palette.text.toComposeColor(), fontSize = 12.5.sp, maxLines = 1)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(CircleShape),
            color = palette.accent.toComposeColor(),
            trackColor = palette.border.toComposeColor(),
        )
    }
}

/** Drive's space at the foot of the rail: what the notes take, and how much of its limit the account uses. */
@Composable
private fun SpaceBlock(s: SyncEngine.State) {
    if (s.driveUsed < 0L && s.notesSize < 0L) return
    val palette = LocalPalette.current
    val context = LocalContext.current
    val colors = panelColors()
    Column(
        Modifier.padding(4.dp).fillMaxWidth().clip(MaterialTheme.shapes.small).background(colors.raised).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(XnotesIcons.space, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                if (s.notesSize >= 0L) stringResource(R.string.sync_space_notes, Formatter.formatShortFileSize(context, s.notesSize)) else stringResource(R.string.sync_space),
                color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 1,
            )
        }
        if (s.driveUsed >= 0L) {
            if (s.driveLimit > 0L) {
                LinearProgressIndicator(
                    progress = { (s.driveUsed.toFloat() / s.driveLimit).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = palette.accent.toComposeColor(),
                    trackColor = colors.card,
                )
            }
            val used = Formatter.formatShortFileSize(context, s.driveUsed)
            Text(
                if (s.driveLimit > 0L) stringResource(R.string.sync_space_account_of, used, Formatter.formatShortFileSize(context, s.driveLimit))
                else stringResource(R.string.sync_space_account, used),
                color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1,
            )
        }
    }
}

/** The wall clock, moving on every [everyMs] on the dot. */
@Composable
private fun rememberNow(everyMs: Long): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(everyMs - System.currentTimeMillis() % everyMs)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** A time of day for today, a date before. */
private fun clockOf(context: Context, at: Long): String =
    DateUtils.formatDateTime(
        context, at,
        if (DateUtils.isToday(at)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
    )

@Composable
private fun intervalLabel(minutes: Int): String =
    if (minutes <= 0) stringResource(R.string.sync_interval_manual) else pluralStringResource(R.plurals.sync_interval_minutes, minutes, minutes)

/** A figure: its name dim at the start, its value at the end. */
@Composable
private fun Figure(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(label, color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 12.dp))
        value()
    }
}

/** A one-of-many setting: its value on a raised field that opens its choices. */
@Composable
private fun Picker(label: String, value: String, items: @Composable (close: () -> Unit) -> Unit) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 2, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Box {
            PickerField(value, null, open, Modifier.width(150.dp)) { open = !open }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(190.dp), offset = DpOffset((-40).dp, 4.dp)) {
                items { open = false }
            }
        }
    }
}

/** A setting that is on or off, the whole row its target. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Switch) { onChange(!checked) }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// --- the lists ---

/** Below what moves now, each way: what this pass moves next, then what waits and why; each note once. */
private class QueueRows(val pushNext: List<Queued>, val pushWaits: List<Waiting>, val pullNext: List<Queued>, val pullWaits: List<Waiting>)

private fun queueRows(s: SyncEngine.State): QueueRows {
    val seen = HashSet(s.transfers.keys)
    val next = s.queue.filter { seen.add(SyncPaths.key(it.path)) }
    val pushWaits = s.waiting.filter { seen.add(SyncPaths.key(it.path)) }
    val pullWaits = s.behind.filter { seen.add(SyncPaths.key(it.path)) }
    return QueueRows(next.filter { it.up }, pushWaits, next.filter { !it.up }, pullWaits)
}

/** The notes a count lists, each once. */
private fun listedPaths(s: SyncEngine.State, listing: SyncList): List<String> = when (listing) {
    SyncList.SYNCED -> s.synced
    SyncList.DRIVE_ONLY -> s.driveOnly
    SyncList.IGNORED -> s.ignored
}.distinctBy { SyncPaths.key(it) }

// --- the pages beside the rail ---

/** The card beside the rail showing [view]; [onBack], on a narrow screen, goes back to the rail. */
@Composable
private fun SyncPage(
    editor: Editor,
    s: SyncEngine.State,
    prefs: Preferences,
    rows: QueueRows,
    view: SyncView,
    onBack: (() -> Unit)?,
    onOpen: (SyncView) -> Unit,
    onDelete: (String) -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.medium).background(panelColors().card)) {
        val table = maxWidth >= TABLE_WIDTH
        Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
            val list = view.list
            when {
                view == SyncView.CHANGES -> ChangesPage(s, prefs, rows, table, onBack, onOpen, onConnect)
                view == SyncView.NEEDS_YOU -> {
                    PageHead(stringResource(R.string.sync_state_needs_you), stringResource(R.string.sync_needs_you_sub), table, onBack)
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(s.questions.distinctBy { SyncPaths.key(it.path) }, key = { "q:${SyncPaths.key(it.path)}" }) { r -> QuestionRow(editor, r, table) }
                    }
                }
                list != null -> {
                    val paths = remember(list, s.synced, s.driveOnly, s.ignored) { listedPaths(s, list) }
                    PageHead(listTitle(list), listSub(list), table, onBack)
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        if (paths.isEmpty()) item(key = "empty") { EmptyRow(stringResource(R.string.sync_list_empty)) }
                        items(paths, key = { "l:${SyncPaths.key(it)}" }) { path ->
                            ListRow(editor, list, path, SyncIgnore.lineFor(path, false) in s.ignoreLines, table, onDelete)
                        }
                    }
                }
                view == SyncView.RECENT -> RecentPage(s, table, onBack)
                else -> SettingsPage(editor, s, prefs, table, onBack)
            }
        }
    }
}

/** A page's title, a line on what it shows, and its actions: at its end on a wide page, under it on a narrow one. */
@Composable
private fun PageHead(title: String, sub: String, wide: Boolean, onBack: (() -> Unit)?, actions: (@Composable RowScope.() -> Unit)? = null) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                Tooltip(stringResource(R.string.back)) {
                    IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) {
                        Icon(XnotesIcons.prev, stringResource(R.string.back), tint = palette.text.toComposeColor(), modifier = Modifier.size(20.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, color = palette.text.toComposeColor(), fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = palette.textDim.toComposeColor(), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
            }
            if (wide && actions != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        if (!wide && actions != null) {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/** Changes: what the next Sync moves each way, the one-way passes, and a word when checks are manual. */
@Composable
private fun ColumnScope.ChangesPage(
    s: SyncEngine.State,
    prefs: Preferences,
    rows: QueueRows,
    table: Boolean,
    onBack: (() -> Unit)?,
    onOpen: (SyncView) -> Unit,
    onConnect: () -> Unit,
) {
    PageHead(stringResource(R.string.sync_changes), stringResource(R.string.sync_changes_sub), table, onBack) {
        OutlineButton(XnotesIcons.push, stringResource(R.string.sync_push_only), enabled = !busy(s)) { SyncEngine.run(Direction.PUSH) }
        OutlineButton(XnotesIcons.pull, stringResource(R.string.sync_pull_only), enabled = !busy(s)) { SyncEngine.run(Direction.PULL) }
    }
    val running = s.transfers.values.sortedBy { it.path.lowercase() }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
        s.trouble?.let { t -> item(key = "trouble") { Trouble(t, onConnect) } }
        if (s.syncthing) item(key = "syncthing") { Banner(stringResource(R.string.sync_syncthing), danger = false) }
        // Each way: what moves now, what this pass moves next, and what waits and why.
        for (up in listOf(true, false)) {
            val moving = running.filter { it.up == up }
            val next = if (up) rows.pushNext else rows.pullNext
            val waits = if (up) rows.pushWaits else rows.pullWaits
            val count = moving.size + next.size + waits.size
            val bytes = moving.sumOf { it.total.coerceAtLeast(0L) } + next.sumOf { it.size.coerceAtLeast(0L) } + waits.sumOf { it.size.coerceAtLeast(0L) }
            val tag = if (up) "u" else "d"
            item(key = "$tag-head") { WayHead(up, count, bytes, first = up) }
            if (count == 0) {
                item(key = "$tag-empty") { EmptyRow(stringResource(if (up) R.string.sync_push_empty else R.string.sync_pull_empty)) }
                continue
            }
            if (table) item(key = "$tag-cols") { TableHead(stringResource(R.string.sync_col_change)) }
            items(moving, key = { "$tag-t:${SyncPaths.key(it.path)}" }) { t -> TransferRow(t, table) }
            items(next, key = { "$tag-p:${SyncPaths.key(it.path)}" }) { q -> PlannedRow(q, table) }
            items(waits, key = { "$tag-w:${SyncPaths.key(it.path)}" }) { w -> WaitingRow(w, up, s.status, prefs, table) }
        }
    }
    if (prefs.syncInterval <= 0) ManualHint { onOpen(SyncView.SETTINGS) }
}

/** To push or To pull, with how many notes and how much they weigh. */
@Composable
private fun WayHead(up: Boolean, count: Int, bytes: Long, first: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val parts = arrayListOf(stringResource(if (up) R.string.sync_to_push else R.string.sync_to_pull))
    if (count > 0) parts += "$count"
    if (bytes > 0L) parts += Formatter.formatShortFileSize(context, bytes)
    Row(Modifier.fillMaxWidth().padding(top = if (first) 8.dp else 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (up) XnotesIcons.push else XnotesIcons.pull, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(parts.joinToString(" · "), color = palette.textDim.toComposeColor(), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** The foot of Changes while checks are manual, with the way to Settings. */
@Composable
private fun ManualHint(onSettings: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.padding(bottom = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.small).background(panelColors().raised).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(XnotesIcons.stopwatch, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.sync_manual_hint), color = palette.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextAction(stringResource(R.string.sync_settings), onClick = onSettings)
    }
}

/** Recent: what sync did, newest first, one block a pass; the newest open, the rest a tap away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.RecentPage(s: SyncEngine.State, table: Boolean, onBack: (() -> Unit)?) {
    val blocks = remember(s.log) { LogBlock.of(s.log) }
    // Flipped from how each block starts: the newest open, the rest shut; keyed by when a block began.
    var flipped by remember { mutableStateOf(emptySet<Long>()) }
    var whole by remember { mutableStateOf(emptySet<Long>()) }
    PageHead(stringResource(R.string.sync_recent), stringResource(R.string.sync_recent_sub), table, onBack) {
        if (s.log.isNotEmpty()) OutlineButton(null, stringResource(R.string.sync_clear)) { SyncEngine.clearLog() }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (blocks.isEmpty()) item { EmptyRow(stringResource(R.string.sync_log_empty)) }
        blocks.forEachIndexed { i, b ->
            val id = b.startedAt
            val open = (i == 0) != (id in flipped)
            item { BlockHead(b, open, first = i == 0) { flipped = if (id in flipped) flipped - id else flipped + id } }
            if (!open) return@forEachIndexed
            if (b.byUser && b.newest.kind != LogKind.ANSWERED) {
                if (b.newest.path.isNotEmpty()) item {
                    FlowRow(Modifier.padding(start = 28.dp, top = 2.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (e in b.entries) PathChip(e.path)
                    }
                }
                return@forEachIndexed
            }
            val shown = if (id in whole) b.entries else b.entries.take(BLOCK_ROWS)
            if (table) item { TableHead(stringResource(R.string.sync_col_what)) }
            items(shown.size) { j -> LogRow(shown[j], table) }
            if (shown.size < b.entries.size) item {
                Box(Modifier.padding(top = 4.dp)) { TextAction(stringResource(R.string.sync_show_more, b.entries.size - shown.size)) { whole = whole + id } }
            }
        }
    }
}

/** A block's head: what it was and when, what it did, and the chevron that opens or shuts it. */
@Composable
private fun BlockHead(b: LogBlock, open: Boolean, first: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val e = b.newest
    val at = clockOf(context, b.startedAt)
    val everything = e.path.isEmpty()
    val (icon, title) = when {
        !b.byUser -> XnotesIcons.sync to stringResource(R.string.sync_block_pass, at)
        e.kind == LogKind.ANSWERED -> XnotesIcons.conflict to stringResource(R.string.sync_block_answered, at)
        e.kind == LogKind.IGNORED && everything -> XnotesIcons.thisDevice to stringResource(R.string.sync_block_ignored_all, at)
        e.kind == LogKind.IGNORED -> XnotesIcons.thisDevice to stringResource(R.string.sync_block_ignored, at)
        everything -> XnotesIcons.sync to stringResource(R.string.sync_block_synced_all, at)
        else -> XnotesIcons.sync to stringResource(R.string.sync_block_synced, at)
    }
    val what = if (b.byUser) stringResource(R.string.sync_block_by_you) else blockSummary(b)
    Column(Modifier.fillMaxWidth().padding(top = if (first) 4.dp else 8.dp)) {
        if (!first) Hairline(Modifier.padding(bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = if (b.byUser) palette.textDim.toComposeColor() else palette.accent.toComposeColor(), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                buildAnnotatedString {
                    append(title)
                    if (what.isNotEmpty()) withStyle(SpanStyle(color = palette.textDim.toComposeColor(), fontWeight = FontWeight.Normal)) { append(" · $what") }
                },
                color = palette.text.toComposeColor(), fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            )
            Icon(if (open) XnotesIcons.chevronUp else XnotesIcons.chevronDown, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.padding(start = 8.dp).size(16.dp))
        }
    }
}

/** What a pass did, in a line: what it pushed, pulled, moved and deleted, and what it asked. */
@Composable
private fun blockSummary(b: LogBlock): String {
    val parts = ArrayList<String>()
    b.count(LogKind.UPLOADED).let { if (it > 0) parts += stringResource(R.string.sync_sum_pushed, it) }
    b.count(LogKind.DOWNLOADED).let { if (it > 0) parts += stringResource(R.string.sync_sum_pulled, it) }
    b.count(LogKind.MERGED).let { if (it > 0) parts += stringResource(R.string.sync_sum_merged, it) }
    b.count(LogKind.MOVED_HERE, LogKind.MOVED_THERE).let { if (it > 0) parts += stringResource(R.string.sync_sum_moved, it) }
    b.count(LogKind.DELETED_THERE).let { if (it > 0) parts += stringResource(R.string.sync_sum_deleted_there, it) }
    b.count(LogKind.DELETED_HERE).let { if (it > 0) parts += stringResource(R.string.sync_sum_deleted_here, it) }
    b.count(LogKind.TRASHED_HERE).let { if (it > 0) parts += stringResource(R.string.sync_sum_trashed_here, it) }
    b.count(LogKind.ASKED).let { if (it > 0) parts += pluralStringResource(R.plurals.sync_last_asked, it, it) }
    return parts.joinToString(" · ")
}

/** A note or folder a Don't sync block names, by its path without the document extension. */
@Composable
private fun PathChip(path: String) {
    Box(Modifier.height(28.dp).clip(MaterialTheme.shapes.small).background(panelColors().raised).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(DocumentKind.stripSuffix(path), color = LocalPalette.current.text.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Settings: the account, when new notes come down, how often sync checks, and on which networks. */
@Composable
private fun ColumnScope.SettingsPage(editor: Editor, s: SyncEngine.State, prefs: Preferences, table: Boolean, onBack: (() -> Unit)?) {
    PageHead(stringResource(R.string.sync_settings), stringResource(R.string.sync_settings_sub), table, onBack)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Figure(stringResource(R.string.sync_account)) {
            Text(s.email.ifEmpty { stringResource(R.string.sync_drive) }, color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val auto = prefs.syncDownloads == "auto"
        Picker(stringResource(R.string.sync_download_label), stringResource(if (auto) R.string.sync_download_auto else R.string.sync_download_open)) { close ->
            DropdownMenuItem(text = { Text(stringResource(R.string.sync_download_open)) }, selected = !auto, onClick = {
                close()
                editor.applyHomePreferences(prefs.copy(syncDownloads = "open"))
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.sync_download_auto)) }, selected = auto, onClick = {
                close()
                editor.applyHomePreferences(prefs.copy(syncDownloads = "auto"))
                SyncEngine.check()
            })
        }
        Picker(stringResource(R.string.sync_interval), intervalLabel(prefs.syncInterval)) { close ->
            for (minutes in Preferences.SYNC_INTERVALS) {
                DropdownMenuItem(text = { Text(intervalLabel(minutes)) }, selected = minutes == prefs.syncInterval, onClick = {
                    close()
                    editor.applyHomePreferences(prefs.copy(syncInterval = minutes))
                })
            }
        }
        SwitchRow(stringResource(R.string.sync_wifi_only), prefs.syncWifiOnly) { editor.applyHomePreferences(prefs.copy(syncWifiOnly = it)) }
    }
}

@Composable
private fun EmptyRow(text: String) {
    Text(text, color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
}

/** The shares of a table row: the note with its mark, its folder, what is said of it, and its size. */
private const val NOTE_SHARE = 0.32f
private const val FOLDER_SHARE = 0.16f
private const val DETAIL_SHARE = 0.40f
private const val SIZE_SHARE = 0.12f

/** The column names over a table's rows; [detail] names the third. */
@Composable
private fun TableHead(detail: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
            HeadCell(stringResource(R.string.sync_col_note), NOTE_SHARE)
            HeadCell(stringResource(R.string.sync_col_folder), FOLDER_SHARE)
            HeadCell(detail, DETAIL_SHARE)
            HeadCell(stringResource(R.string.sync_col_size), SIZE_SHARE, end = true)
        }
        Hairline()
    }
}

@Composable
private fun RowScope.HeadCell(text: String, share: Float, end: Boolean = false) {
    Text(
        text, color = LocalPalette.current.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1,
        textAlign = if (end) TextAlign.End else TextAlign.Start,
        modifier = Modifier.weight(share).padding(end = if (end) 0.dp else 12.dp),
    )
}

/**
 * One row of a table: a mark, the name, the folder, what is said of it and its size, each in its
 * column ([table]), or the folder under the name and the size before what is said when narrow.
 * Without [sized], what is said takes the size's column too, at its end, as a list's actions do.
 */
@Composable
private fun TableRow(icon: ImageVector?, tint: Color, path: String, table: Boolean, size: Long = -1L, sized: Boolean = true, detail: @Composable RowScope.() -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val sizeText = if (size >= 0L) Formatter.formatShortFileSize(context, size) else ""
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (table) 40.dp else 50.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val mark = @Composable {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            if (table) {
                Row(Modifier.weight(NOTE_SHARE).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    mark()
                    Text(shownName(path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(shownFolder(path), color = palette.textDim.toComposeColor(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(FOLDER_SHARE).padding(end = 12.dp))
                if (sized) {
                    Row(Modifier.weight(DETAIL_SHARE).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, content = detail)
                    DetailText(sizeText, end = true, modifier = Modifier.weight(SIZE_SHARE))
                } else {
                    Row(Modifier.weight(DETAIL_SHARE + SIZE_SHARE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, content = detail)
                }
            } else {
                mark()
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(shownName(path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shownFolder(path), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (sizeText.isNotEmpty()) DetailText("$sizeText · ")
                Row(verticalAlignment = Alignment.CenterVertically, content = detail)
            }
        }
        Hairline()
    }
}

@Composable
private fun DetailText(text: String, color: Color = LocalPalette.current.textDim.toComposeColor(), width: Dp? = null, end: Boolean = width != null, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (end) TextAlign.End else TextAlign.Start,
        modifier = if (width != null) modifier.width(width) else modifier,
    )
}

/** A transfer moving now: how much of it, how fast. */
@Composable
private fun TransferRow(t: SyncEngine.Transfer, table: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val accent = palette.accent.toComposeColor()
    TableRow(XnotesIcons.dot, accent, t.path, table, size = t.total.takeIf { it > 0L } ?: -1L) {
        val elapsed = SystemClock.elapsedRealtime() - t.since
        LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.width(if (table) 72.dp else 56.dp).height(4.dp).clip(CircleShape), color = accent, trackColor = palette.border.toComposeColor())
        DetailText("${(t.fraction * 100).toInt()}%", palette.text.toComposeColor(), 44.dp)
        if (elapsed > 600L && t.done > 0L) DetailText(stringResource(R.string.sync_speed, Formatter.formatShortFileSize(context, t.done * 1000L / elapsed)), width = 72.dp)
    }
}

/** A transfer this pass will make next. */
@Composable
private fun PlannedRow(q: Queued, table: Boolean) {
    TableRow(XnotesIcons.dot, LocalPalette.current.accent.toComposeColor(), q.path, table, size = q.size) {
        DetailText(stringResource(R.string.sync_wait_queued))
    }
}

/** A note that has not moved yet, either way, with why; a delete says so, with the trash for its mark. */
@Composable
private fun WaitingRow(w: Waiting, up: Boolean, status: SyncEngine.Status, prefs: Preferences, table: Boolean) {
    val why = when {
        status == SyncEngine.Status.NO_WIFI -> stringResource(R.string.sync_wait_wifi)
        status == SyncEngine.Status.OFFLINE -> stringResource(R.string.sync_wait_offline)
        else -> stringResource(
            when (w.reason) {
                WaitReason.QUEUED -> R.string.sync_wait_queued
                WaitReason.OPEN -> R.string.sync_wait_open
                WaitReason.SAVING -> R.string.sync_wait_saving
                WaitReason.EXPORTING -> R.string.sync_wait_exporting
                WaitReason.NEXT_CHECK -> if (prefs.syncInterval <= 0) R.string.sync_wait_sync_now else R.string.sync_wait_next
            },
        )
    }
    val icon = if (w.delete) XnotesIcons.trash else XnotesIcons.dot
    val what = if (!w.delete) "" else stringResource(if (up) R.string.sync_wait_delete_there else R.string.sync_wait_trash_here) + " · "
    TableRow(icon, LocalPalette.current.textDim.toComposeColor(), w.path, table, size = w.size.takeIf { it > 0L } ?: -1L) {
        DetailText(what + why)
    }
}

/** One line of the log: what happened to which note, and its size when it went up. */
@Composable
private fun LogRow(e: LogEntry, table: Boolean) {
    val palette = LocalPalette.current
    val (icon, tint) = when (e.kind) {
        LogKind.UPLOADED -> XnotesIcons.push to palette.accent
        LogKind.DOWNLOADED -> XnotesIcons.pull to palette.accent
        LogKind.MOVED_HERE, LogKind.MOVED_THERE -> XnotesIcons.moveToFolder to palette.textDim
        LogKind.TRASHED_HERE, LogKind.DELETED_HERE, LogKind.DELETED_THERE -> XnotesIcons.trash to palette.textDim
        LogKind.ASKED -> XnotesIcons.conflict to palette.danger
        LogKind.ANSWERED -> XnotesIcons.conflict to palette.textDim
        LogKind.MERGED, LogKind.SYNCED_AGAIN -> XnotesIcons.sync to palette.textDim
        LogKind.IGNORED -> XnotesIcons.thisDevice to palette.textDim
    }
    val size = if (e.kind == LogKind.UPLOADED) e.detail.toLongOrNull() ?: -1L else -1L
    TableRow(icon, tint.toComposeColor(), e.path, table, size = size) {
        DetailText(if (size >= 0L) stringResource(R.string.sync_log_uploaded) else logText(e))
    }
}

/** What a log line says happened. */
@Composable
private fun logText(e: LogEntry): String {
    val context = LocalContext.current
    return when (e.kind) {
        LogKind.UPLOADED -> e.detail.toLongOrNull()?.takeIf { it >= 0L }?.let { stringResource(R.string.sync_log_uploaded_size, Formatter.formatShortFileSize(context, it)) }
            ?: stringResource(R.string.sync_log_uploaded)
        LogKind.DOWNLOADED -> if (e.device.isNotEmpty()) stringResource(R.string.sync_log_downloaded_from, e.device) else stringResource(R.string.sync_log_downloaded)
        LogKind.MOVED_HERE, LogKind.MOVED_THERE -> {
            val renamed = SyncPaths.parent(e.detail).equals(SyncPaths.parent(e.path), ignoreCase = true)
            val from = if (renamed) shownName(e.detail) else SyncPaths.parent(e.detail).ifEmpty { stringResource(R.string.sync_folder_top) }
            val here = e.kind == LogKind.MOVED_HERE
            stringResource(
                when {
                    renamed && here -> R.string.sync_log_renamed_here
                    renamed -> R.string.sync_log_renamed_there
                    here -> R.string.sync_log_moved_here
                    else -> R.string.sync_log_moved_there
                },
                from,
            )
        }
        LogKind.TRASHED_HERE -> stringResource(R.string.sync_log_trashed_here)
        LogKind.DELETED_HERE -> stringResource(R.string.sync_log_deleted_here)
        LogKind.ASKED -> when (e.detail) {
            Question.DELETED_THERE.name -> stringResource(R.string.sync_log_asked_deleted)
            Question.EDITED_THERE.name -> stringResource(R.string.sync_log_asked_edited)
            else -> if (e.device.isNotEmpty()) stringResource(R.string.sync_log_asked_conflict_on, e.device) else stringResource(R.string.sync_log_asked_conflict)
        }
        LogKind.MERGED -> stringResource(R.string.sync_log_merged)
        LogKind.ANSWERED -> stringResource(
            when (e.detail) {
                Answer.MINE.name -> R.string.sync_log_kept_mine
                Answer.THEIRS.name -> R.string.sync_log_kept_theirs
                Answer.BOTH.name -> R.string.sync_log_kept_both
                Answer.DELETE.name -> R.string.sync_log_deleted
                else -> R.string.sync_log_kept
            },
        )
        LogKind.DELETED_THERE -> stringResource(R.string.sync_log_deleted_there)
        LogKind.SYNCED_AGAIN -> stringResource(R.string.sync_log_synced_again)
        LogKind.IGNORED -> stringResource(R.string.sync_log_ignored)
    }
}

@Composable
private fun listTitle(listing: SyncList): String = stringResource(
    when (listing) {
        SyncList.SYNCED -> R.string.sync_count_synced
        SyncList.DRIVE_ONLY -> R.string.sync_count_drive
        SyncList.IGNORED -> R.string.sync_count_ignored
    },
)

@Composable
private fun listSub(listing: SyncList): String = stringResource(
    when (listing) {
        SyncList.SYNCED -> R.string.sync_synced_sub
        SyncList.DRIVE_ONLY -> R.string.sync_drive_sub
        SyncList.IGNORED -> R.string.sync_ignored_sub
    },
)

/** A note or folder a count lists, with what can be done to it. */
@Composable
private fun ListRow(editor: Editor, listing: SyncList, path: String, own: Boolean, table: Boolean, onDelete: (String) -> Unit) {
    val dim = LocalPalette.current.textDim.toComposeColor()
    val icon = when (listing) {
        SyncList.SYNCED -> XnotesIcons.synced
        SyncList.DRIVE_ONLY -> XnotesIcons.cloud
        SyncList.IGNORED -> XnotesIcons.thisDevice
    }
    TableRow(icon, dim, path, table, sized = false) {
        val failed = { ok: Boolean -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
        when (listing) {
            SyncList.SYNCED -> TextAction(stringResource(R.string.sync_dont_sync)) { SyncEngine.ignore(path, false, true, failed) }
            SyncList.DRIVE_ONLY -> {
                TextAction(stringResource(R.string.sync_download)) { SyncEngine.fetch(path) { uri -> if (uri == null) editor.say(editor.string(R.string.sync_fetch_failed)) } }
                TextAction(stringResource(R.string.delete), danger = true) { onDelete(path) }
            }
            // Only a note's own line can be taken out here; a folder's or a pattern's covers it still.
            SyncList.IGNORED -> if (own) TextAction(stringResource(R.string.sync_do_sync)) { SyncEngine.ignore(path, false, false, failed) }
        }
    }
}

@Composable
private fun troubleText(t: SyncEngine.Trouble): String = stringResource(
    when (t) {
        SyncEngine.Trouble.SIGNED_OUT -> R.string.sync_trouble_signed_out
        SyncEngine.Trouble.FULL -> R.string.sync_trouble_full
        SyncEngine.Trouble.NOT_GRANTED -> R.string.sync_trouble_not_granted
        SyncEngine.Trouble.OTHER_FOLDER -> R.string.sync_trouble_other_folder
        SyncEngine.Trouble.NO_FOLDER -> R.string.sync_trouble_no_folder
        SyncEngine.Trouble.NO_CLIENT -> R.string.sync_no_client
        SyncEngine.Trouble.FAILED -> R.string.sync_trouble_failed
        SyncEngine.Trouble.UNREADABLE -> R.string.sync_trouble_unreadable
    },
)

/** A problem that stops sync, in red, with what fixes it. */
@Composable
private fun Trouble(t: SyncEngine.Trouble, onConnect: () -> Unit) {
    Banner(troubleText(t), danger = t != SyncEngine.Trouble.FAILED) {
        when (t) {
            SyncEngine.Trouble.SIGNED_OUT, SyncEngine.Trouble.NOT_GRANTED -> TextAction(stringResource(R.string.sync_sign_in_again), onClick = onConnect)
            SyncEngine.Trouble.OTHER_FOLDER -> {
                TextAction(stringResource(R.string.sync_follow_folder)) { SyncEngine.followRoot() }
                TextAction(stringResource(R.string.sync_disconnect), danger = true) { SyncEngine.disconnect() }
            }
            else -> Unit
        }
    }
}

/** A note with a question waiting: what happened to it, and the answers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionRow(editor: Editor, r: SyncRecord, table: Boolean) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                Icon(XnotesIcons.conflict, null, tint = palette.danger.toComposeColor(), modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(shownName(r.path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shownFolder(r.path) + " · " + questionTitle(r), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (table) Row { Answers(editor, r) }
        }
        if (!table) FlowRow(Modifier.padding(start = 26.dp, bottom = 6.dp)) { Answers(editor, r) }
        Hairline()
    }
}

@Composable
private fun Answers(editor: Editor, r: SyncRecord) {
    when (r.question) {
        Question.CONFLICT -> {
            TextAction(stringResource(R.string.sync_mine)) { answer(editor, r.path, Answer.MINE) }
            TextAction(stringResource(R.string.sync_theirs)) { answer(editor, r.path, Answer.THEIRS) }
            TextAction(stringResource(R.string.sync_both)) { answer(editor, r.path, Answer.BOTH) }
            TextAction(stringResource(R.string.sync_compare)) { editor.compareSync(r.path) }
        }
        Question.DELETED_THERE -> {
            TextAction(stringResource(R.string.sync_keep)) { answer(editor, r.path, Answer.KEEP) }
            TextAction(stringResource(R.string.delete), danger = true) { answer(editor, r.path, Answer.DELETE) }
        }
        Question.EDITED_THERE -> {
            TextAction(stringResource(R.string.sync_keep_theirs)) { answer(editor, r.path, Answer.KEEP) }
            TextAction(stringResource(R.string.delete), danger = true) { answer(editor, r.path, Answer.DELETE) }
        }
        null -> Unit
    }
}

@Composable
private fun questionTitle(r: SyncRecord): String = when (r.question) {
    Question.CONFLICT -> if (r.theirDevice.isNotEmpty()) stringResource(R.string.sync_q_conflict, r.theirDevice) else stringResource(R.string.sync_q_conflict_other)
    Question.DELETED_THERE -> stringResource(R.string.sync_q_deleted_there)
    Question.EDITED_THERE -> stringResource(R.string.sync_q_edited_there)
    null -> ""
}

private fun answer(editor: Editor, path: String, a: Answer) {
    SyncEngine.answer(path, a) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
}

/** The question waiting on the note at [path], put as the user opens or leaves it; Later keeps the red mark for the Sync page. */
@Composable
internal fun SyncQuestionSheet(editor: Editor, path: String, onDismiss: () -> Unit) {
    val s by SyncEngine.state.collectAsState()
    val r = s.questions.firstOrNull { SyncPaths.key(it.path) == SyncPaths.key(path) }
    if (r == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val name = shownName(r.path)
    val text = when (r.question) {
        Question.CONFLICT -> stringResource(if (r.revision.isEmpty()) R.string.sync_q_first_body else R.string.sync_q_conflict_body, name)
        Question.DELETED_THERE -> stringResource(R.string.sync_q_deleted_there_body, name)
        Question.EDITED_THERE -> stringResource(R.string.sync_q_edited_there_body, name)
        null -> ""
    }
    SheetDialog(
        title = questionTitle(r),
        onDismiss = onDismiss,
        text = text,
        foot = {
            when (r.question) {
                Question.CONFLICT -> {
                    DialogButtons {
                        DialogButton(stringResource(R.string.sync_mine), ButtonKind.CHOICE) { onDismiss(); answer(editor, r.path, Answer.MINE) }
                        DialogButton(stringResource(R.string.sync_theirs), ButtonKind.CHOICE) { onDismiss(); answer(editor, r.path, Answer.THEIRS) }
                    }
                    DialogButtons {
                        DialogButton(stringResource(R.string.sync_both)) { onDismiss(); answer(editor, r.path, Answer.BOTH) }
                        DialogButton(stringResource(R.string.sync_compare)) { onDismiss(); editor.compareSync(r.path) }
                    }
                }
                Question.DELETED_THERE -> DialogButtons {
                    DialogButton(stringResource(R.string.delete), ButtonKind.DISCARD) { onDismiss(); answer(editor, r.path, Answer.DELETE) }
                    DialogButton(stringResource(R.string.sync_keep), ButtonKind.CONFIRM) { onDismiss(); answer(editor, r.path, Answer.KEEP) }
                }
                Question.EDITED_THERE -> DialogButtons {
                    DialogButton(stringResource(R.string.delete), ButtonKind.DISCARD) { onDismiss(); answer(editor, r.path, Answer.DELETE) }
                    DialogButton(stringResource(R.string.sync_keep_theirs), ButtonKind.CONFIRM) { onDismiss(); answer(editor, r.path, Answer.KEEP) }
                }
                null -> Unit
            }
            SheetButton(stringResource(R.string.sync_later), Modifier.fillMaxWidth(), onClick = onDismiss)
        },
    ) {
        if (r.question == Question.CONFLICT) {
            Text(stringResource(R.string.sync_both_hint), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
        }
    }
}

/** Asks before a note that is only on Drive is deleted from it, on every device; a copy goes to this device's Trash. */
@Composable
internal fun DeleteFromDriveDialog(editor: Editor, path: String, onDone: () -> Unit) {
    SheetDialog(
        title = stringResource(R.string.sync_delete_from_drive),
        onDismiss = onDone,
        text = stringResource(R.string.sync_delete_from_drive_body, shownName(path)),
        foot = {
            ConfirmButtons(stringResource(R.string.sync_delete_from_drive), onDone, ButtonKind.DESTROY) {
                onDone()
                SyncEngine.deleteCloudOnly(path) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
            }
        },
    )
}

// --- pieces ---

/** A message over the lists, outlined in red when it needs the user, with its actions at its end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Banner(text: String, danger: Boolean, actions: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val edge = if (danger) palette.danger.toComposeColor() else palette.border.toComposeColor()
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).border(1.dp, edge, shape).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(XnotesIcons.alert, null, tint = if (danger) edge else palette.textDim.toComposeColor(), modifier = Modifier.padding(top = 1.dp).size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(text, color = palette.text.toComposeColor(), fontSize = 13.5.sp, lineHeight = 19.sp)
            }
            if (actions != null) FlowRow(Modifier.padding(start = 18.dp)) { actions() }
        }
    }
}

/** A text button in the accent, or red when [danger]. */
@Composable
private fun TextAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Text(
        label,
        color = (if (danger) palette.danger else palette.accent).toComposeColor(),
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** The page's main action: filled with the accent. */
@Composable
private fun FilledButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val fill = if (enabled) palette.accent.toComposeColor() else palette.border.toComposeColor()
    val ink = if (enabled) palette.onAccent.toComposeColor() else palette.disabled.toComposeColor()
    Row(
        Modifier.height(40.dp).clip(shape).background(fill).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A page's outlined button, its icon in the accent. */
@Composable
private fun OutlineButton(icon: ImageVector?, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    val tint = if (enabled) palette.accent.toComposeColor() else palette.textDim.toComposeColor().copy(alpha = 0.5f)
    Row(
        Modifier.height(36.dp).clip(shape).border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(start = if (icon != null) 12.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Text(label, color = if (enabled) palette.text.toComposeColor() else tint, fontSize = 13.5.sp, maxLines = 1)
    }
}

/** The small red dot beside the Sync row while something there needs the user. */
@Composable
internal fun SyncAlertDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(LocalPalette.current.danger.toComposeColor()))
}

/** The colour a sync mark is drawn in. */
@Composable
internal fun syncMarkTint(mark: Mark): Color {
    val palette = LocalPalette.current
    return when (mark) {
        Mark.PROBLEM -> palette.danger.toComposeColor()
        Mark.SENDING, Mark.FETCHING, Mark.WAITING, Mark.BEHIND -> palette.accent.toComposeColor()
        else -> palette.textDim.toComposeColor()
    }
}

/** The icon and the words for a sync mark; null for none. */
@Composable
internal fun syncMarkIcon(mark: Mark): Pair<ImageVector, String>? = when (mark) {
    Mark.NONE -> null
    Mark.SYNCED -> null
    Mark.CLOUD -> XnotesIcons.fromDrive to stringResource(R.string.sync_mark_cloud)
    Mark.WAITING -> XnotesIcons.arrowUp to stringResource(R.string.sync_mark_waiting)
    Mark.BEHIND -> XnotesIcons.arrowDown to stringResource(R.string.sync_mark_behind)
    Mark.SENDING -> XnotesIcons.arrowUp to stringResource(R.string.sync_mark_sending)
    Mark.FETCHING -> XnotesIcons.arrowDown to stringResource(R.string.sync_mark_fetching)
    Mark.IGNORED -> XnotesIcons.thisDevice to stringResource(R.string.sync_mark_ignored)
    Mark.PROBLEM -> XnotesIcons.exclaim to stringResource(R.string.sync_mark_problem)
}
