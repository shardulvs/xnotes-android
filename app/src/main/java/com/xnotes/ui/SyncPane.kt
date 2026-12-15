package com.xnotes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.sync.LegacyBlock
import com.xnotes.core.sync.LogEntry
import com.xnotes.core.sync.LogKind
import com.xnotes.core.sync.Mark
import com.xnotes.core.sync.Queued
import com.xnotes.core.sync.Question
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

/** Which notes a count on the Sync page lists on the right. */
private enum class SyncList { SYNCED, DRIVE_ONLY, LOCAL_ONLY, PAUSED }

/** The width from which the figures and the lists sit side by side, and the figures' share of it. */
private val TWO_PANES = 720.dp
private val FIGURES_WIDTH = 320.dp

/** The table's folder and detail columns, on a page wide enough for them. */
private val FOLDER_COLUMN = 180.dp
private val DETAIL_COLUMN = 240.dp

/**
 * The Sync page. Before connecting: the button that starts it. After: the figures and settings on
 * the left, and on the right what needs the user, the queue and the log, or the notes a count lists.
 * While a note covers it ([live] false) it holds still, so nothing under the note recomposes or animates.
 */
@Composable
internal fun SyncPane(editor: Editor, sidebarOpen: Boolean, onShowSidebar: () -> Unit, live: Boolean = true) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val s by remember(live) { if (live) SyncEngine.state else emptyFlow<SyncEngine.State>() }.collectAsState(SyncEngine.state.value)
    val prefs = remember(editor.prefsVersion) { editor.preferences }
    var listing by remember { mutableStateOf<SyncList?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val connect = {
        SyncEngine.connect { url -> if (!openSignIn(context, url)) SyncEngine.cancelSignIn() }
    }
    LaunchedEffect(s.connected) { if (!s.connected) listing = null }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!sidebarOpen) {
                Tooltip(stringResource(R.string.show_sidebar)) {
                    IconButton(onClick = onShowSidebar) {
                        Icon(XnotesIcons.menu, stringResource(R.string.show_sidebar), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                    }
                }
            }
            Text(stringResource(R.string.sync), color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
            AboutSync()
            Spacer(Modifier.weight(1f))
            if (s.connected) {
                val busy = s.status == SyncEngine.Status.CHECKING || s.status == SyncEngine.Status.SIGNING_IN
                OutlineButton(XnotesIcons.sync, stringResource(R.string.sync_now), enabled = !busy && !prefs.syncPaused) {
                    SyncEngine.check(asked = true)
                }
                SyncOverflow(onDisconnect = { confirmDisconnect = true })
            }
        }
        if (!s.connected) {
            NotConnected(s, connect, Modifier.weight(1f).fillMaxWidth())
        } else {
            // Worked out again when a list changes, not on every step of a transfer.
            val rows = remember(s.queue, s.waiting, s.transfers.keys) { queueRows(s) }
            val listed = remember(listing, s.synced, s.driveOnly, s.localOnly, s.paused) { listing?.let { listedPaths(s, it) } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= TWO_PANES
                val lists: LazyListScope.() -> Unit = {
                    syncItems(editor, s, prefs, wide, listing, listed, rows, onList = { listing = it }, onRemove = { removing = it }, onDelete = { deleting = it }, onConnect = connect)
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.width(FIGURES_WIDTH).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 4.dp, end = 16.dp, bottom = 24.dp)) {
                            Figures(editor, s, prefs, listing, live) { listing = if (listing == it) null else it }
                        }
                        Box(Modifier.fillMaxHeight().width(1.dp).background(palette.border.toComposeColor()))
                        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(start = 20.dp, top = 4.dp, bottom = 24.dp)) { lists() }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
                        item(key = "figures") { Figures(editor, s, prefs, listing, live) { listing = if (listing == it) null else it } }
                        lists()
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
    removing?.let { RemoveFromDriveDialog(editor, it) { removing = null } }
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
                        Icon(XnotesIcons.check, null, tint = palette.accent.toComposeColor(), modifier = Modifier.padding(top = 2.dp).size(14.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(point), color = palette.textDim.toComposeColor(), fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

/** The header's ⋮: reading all of Drive again, and disconnecting. */
@Composable
private fun SyncOverflow(onDisconnect: () -> Unit) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Tooltip(stringResource(R.string.more)) {
            IconButton(onClick = { open = true }) {
                Icon(XnotesIcons.more, stringResource(R.string.more), tint = palette.text.toComposeColor(), modifier = Modifier.size(20.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(stringResource(R.string.sync_read_all), XnotesIcons.sync, onClick = { open = false; SyncEngine.check(full = true) })
            MenuDivider()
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

// --- the figures ---

/** The left pane: the account and its state, the checks, Drive's storage, the counts and the settings. */
@Composable
private fun Figures(editor: Editor, s: SyncEngine.State, prefs: Preferences, listing: SyncList?, live: Boolean, onList: (SyncList) -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(s.email.ifEmpty { stringResource(R.string.sync_drive) }, color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (s.email.isNotEmpty()) Text(stringResource(R.string.sync_drive), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp)
        }
        StateLine(s, live)
        if (s.upLeft > 0L) UploadLeft(s)
        Spacer(Modifier.height(6.dp))
        Figure(stringResource(R.string.sync_next_check)) { NextCheck(s, prefs) }
        val last = s.lastPass
        Figure(stringResource(R.string.sync_last_check)) {
            Column(horizontalAlignment = Alignment.End) {
                val at = last?.at ?: s.lastChecked
                Text(
                    when {
                        last != null -> stringResource(R.string.sync_last_value, clockOf(context, last.at), "%.1f".format(last.tookMs / 1000.0))
                        at > 0L -> clockOf(context, at)
                        else -> stringResource(R.string.sync_last_never)
                    },
                    color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 1,
                )
                if (last != null) Text(summaryText(last), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.End)
            }
        }
        if (s.driveUsed >= 0L) {
            Figure(stringResource(R.string.sync_space)) {
                Text(
                    if (s.driveLimit > 0L) stringResource(R.string.sync_space_of, Formatter.formatShortFileSize(context, s.driveUsed), Formatter.formatShortFileSize(context, s.driveLimit))
                    else stringResource(R.string.sync_space_used, Formatter.formatShortFileSize(context, s.driveUsed)),
                    color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 1,
                )
            }
        }
        Caption(stringResource(R.string.sync_notes))
        CountRow(XnotesIcons.check, stringResource(R.string.sync_count_synced), s.synced.size, listing == SyncList.SYNCED) { onList(SyncList.SYNCED) }
        CountRow(XnotesIcons.fromDrive, stringResource(R.string.sync_count_drive), s.driveOnly.size, listing == SyncList.DRIVE_ONLY) { onList(SyncList.DRIVE_ONLY) }
        CountRow(XnotesIcons.thisDevice, stringResource(R.string.sync_count_local), s.localOnly.size, listing == SyncList.LOCAL_ONLY) { onList(SyncList.LOCAL_ONLY) }
        CountRow(XnotesIcons.pause, stringResource(R.string.sync_count_paused), s.paused.size, listing == SyncList.PAUSED) { onList(SyncList.PAUSED) }
        Caption(stringResource(R.string.sync_settings))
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
        SwitchRow(stringResource(R.string.sync_pause_all), prefs.syncPaused) { editor.applyHomePreferences(prefs.copy(syncPaused = it)) }
        SwitchRow(stringResource(R.string.sync_wifi_only), prefs.syncWifiOnly) { editor.applyHomePreferences(prefs.copy(syncWifiOnly = it)) }
    }
}

/** The state in a word or two, with its mark: a spinner while a pass runs. */
@Composable
private fun StateLine(s: SyncEngine.State, live: Boolean) {
    val palette = LocalPalette.current
    val danger = palette.danger.toComposeColor()
    val dim = palette.textDim.toComposeColor()
    val accent = palette.accent.toComposeColor()
    val running = s.status == SyncEngine.Status.CHECKING || s.status == SyncEngine.Status.SIGNING_IN
    // What the next pass moves: a paused note waits on the user, not on sync.
    val send = s.waiting.count { it.reason != WaitReason.PAUSED }
    val fetch = s.behind.size
    val (icon, tint, text) = when {
        s.status == SyncEngine.Status.SIGNING_IN -> Triple(null, accent, stringResource(R.string.sync_state_signing_in))
        s.status == SyncEngine.Status.CHECKING && s.queueTotal > 0 ->
            Triple(null, accent, stringResource(R.string.sync_state_moving, (s.queueTotal - s.queue.size + 1).coerceIn(1, s.queueTotal), s.queueTotal))
        s.status == SyncEngine.Status.CHECKING -> Triple(null, accent, stringResource(R.string.sync_state_checking))
        s.trouble != null -> Triple(XnotesIcons.alert, danger, stringResource(R.string.sync_state_stopped))
        s.questions.isNotEmpty() || s.block != null -> Triple(XnotesIcons.alert, danger, stringResource(R.string.sync_state_needs_you))
        s.status == SyncEngine.Status.PAUSED -> Triple(XnotesIcons.pause, dim, stringResource(R.string.sync_state_paused))
        s.status == SyncEngine.Status.NO_WIFI -> Triple(XnotesIcons.pause, dim, stringResource(R.string.sync_state_no_wifi))
        s.status == SyncEngine.Status.OFFLINE -> Triple(XnotesIcons.alert, dim, stringResource(R.string.sync_state_offline))
        fetch == 0 && send > 0 -> Triple(XnotesIcons.arrowUp, accent, pluralStringResource(R.plurals.sync_state_to_send, send, send))
        send == 0 && fetch > 0 -> Triple(XnotesIcons.arrowDown, accent, pluralStringResource(R.plurals.sync_state_to_fetch, fetch, fetch))
        send > 0 -> Triple(
            XnotesIcons.sync, accent,
            stringResource(R.string.sync_state_send_fetch, pluralStringResource(R.plurals.sync_state_to_send, send, send), pluralStringResource(R.plurals.sync_state_to_fetch, fetch, fetch)),
        )
        else -> Triple(XnotesIcons.check, accent, stringResource(R.string.sync_state_up_to_date))
    }
    Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            // Under a note the spinner would keep asking for frames nobody sees.
            if ((running || icon == null) && live) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = tint)
            else if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = if (tint == danger) danger else palette.text.toComposeColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How much is left to upload, and one bar for all of it: what moves now, what this pass sends next and what waits. */
@Composable
private fun UploadLeft(s: SyncEngine.State) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val done = s.upDone
    val fraction = (done.toFloat() / (done + s.upLeft)).coerceIn(0f, 1f)
    Figure(stringResource(R.string.sync_up_left)) {
        Text(Formatter.formatFileSize(context, s.upLeft), color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 1)
    }
    Row(Modifier.fillMaxWidth().height(20.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.weight(1f).height(4.dp).clip(CircleShape),
            color = palette.accent.toComposeColor(),
            trackColor = palette.border.toComposeColor(),
        )
        Text("${(fraction * 100).toInt()}%", color = palette.text.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(48.dp).padding(end = 8.dp))
    }
}

/** When the next check comes, counting down each second; or why none is coming. */
@Composable
private fun NextCheck(s: SyncEngine.State, prefs: Preferences) {
    val palette = LocalPalette.current
    val now = rememberNow(1_000L)
    val text = when {
        prefs.syncPaused -> stringResource(R.string.sync_state_paused)
        prefs.syncInterval <= 0 -> stringResource(R.string.sync_next_manual)
        s.status == SyncEngine.Status.CHECKING -> stringResource(R.string.sync_next_now)
        s.nextCheck > 0L -> {
            val left = ((s.nextCheck - now + 999L) / 1000L).coerceAtLeast(0L)
            "%d:%02d".format(left / 60, left % 60)
        }
        else -> stringResource(R.string.sync_next_off)
    }
    Text(text, color = palette.text.toComposeColor(), fontSize = 13.sp, maxLines = 1)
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

/** What a check did, in a line: what went up and down, moved, went, and was asked. */
@Composable
private fun summaryText(p: com.xnotes.core.sync.PassSummary): String {
    if (p.quiet) return stringResource(R.string.sync_last_quiet)
    val parts = ArrayList<String>()
    if (p.up > 0) parts += stringResource(R.string.sync_last_up, p.up)
    if (p.down > 0) parts += stringResource(R.string.sync_last_down, p.down)
    if (p.moved > 0) parts += stringResource(R.string.sync_last_moved, p.moved)
    if (p.removed > 0) parts += stringResource(R.string.sync_last_removed, p.removed)
    if (p.asked > 0) parts += pluralStringResource(R.plurals.sync_last_asked, p.asked, p.asked)
    return parts.joinToString(", ")
}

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

/** A count of notes that lists them on the right when tapped; filled while it does. */
@Composable
private fun CountRow(icon: ImageVector, label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val fg = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor()
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.selectionBackground.toComposeColor() else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) fg else palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("$count", color = if (selected) fg else palette.textDim.toComposeColor(), fontSize = 13.sp)
        Icon(XnotesIcons.chevronRight, null, tint = if (selected) fg else palette.textDim.toComposeColor(), modifier = Modifier.padding(start = 6.dp).size(16.dp))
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

/** The queue below what moves now: what this pass moves next, then what waits here; each note once. */
private class QueueRows(val planned: List<Queued>, val waiting: List<Waiting>)

private fun queueRows(s: SyncEngine.State): QueueRows {
    val seen = HashSet(s.transfers.keys)
    val planned = s.queue.filter { seen.add(SyncPaths.key(it.path)) }
    val waiting = s.waiting.filter { seen.add(SyncPaths.key(it.path)) }
    return QueueRows(planned, waiting)
}

/** The notes a count lists, each once. */
private fun listedPaths(s: SyncEngine.State, listing: SyncList): List<String> = when (listing) {
    SyncList.SYNCED -> s.synced
    SyncList.DRIVE_ONLY -> s.driveOnly
    SyncList.LOCAL_ONLY -> s.localOnly
    SyncList.PAUSED -> s.paused
}.distinctBy { SyncPaths.key(it) }

/** The right pane's rows: a count's notes, or what needs the user, the queue and the log. */
private fun LazyListScope.syncItems(
    editor: Editor,
    s: SyncEngine.State,
    prefs: Preferences,
    wide: Boolean,
    listing: SyncList?,
    listed: List<String>?,
    rows: QueueRows,
    onList: (SyncList?) -> Unit,
    onRemove: (String) -> Unit,
    onDelete: (String) -> Unit,
    onConnect: () -> Unit,
) {
    if (listing != null) {
        val paths = listed.orEmpty()
        item(key = "list") { ListHead(listing, paths.size) { onList(null) } }
        if (paths.isEmpty()) item(key = "list-empty") { EmptyRow(stringResource(R.string.sync_log_empty)) }
        items(paths, key = { "l:${SyncPaths.key(it)}" }) { path -> ListRow(editor, listing, path, wide, onRemove, onDelete) }
        return
    }
    s.trouble?.let { t -> item(key = "trouble") { Trouble(t, onConnect) } }
    s.block?.let { block ->
        item(key = "block") {
            Banner(pluralStringResource(if (block == LegacyBlock.GONE_HERE) R.plurals.sync_block_gone_here else R.plurals.sync_block_gone_there, s.blocked, s.blocked), danger = true) {
                TextAction(stringResource(if (block == LegacyBlock.GONE_HERE) R.string.sync_block_download else R.string.sync_block_upload)) { SyncEngine.restoreBlocked() }
                TextAction(stringResource(if (block == LegacyBlock.GONE_HERE) R.string.sync_block_delete_there else R.string.sync_block_trash_here), danger = true) { SyncEngine.allowBlockedDeletes() }
            }
        }
    }
    if (s.syncthing) item(key = "syncthing") { Banner(stringResource(R.string.sync_syncthing), danger = false) }
    if (s.questions.isNotEmpty()) {
        item(key = "q") { SectionHead(stringResource(R.string.sync_needs_you), s.questions.size) }
        items(s.questions.distinctBy { SyncPaths.key(it.path) }, key = { "q:${SyncPaths.key(it.path)}" }) { r -> QuestionRow(editor, r, wide) }
    }
    // The queue: what moves now, what this pass will move next, and what waits here and why.
    val running = s.transfers.values.sortedBy { it.path.lowercase() }
    val planned = rows.planned
    val waiting = rows.waiting
    item(key = "queue") { SectionHead(stringResource(R.string.sync_queue), running.size + planned.size + waiting.size) }
    if (running.isEmpty() && planned.isEmpty() && waiting.isEmpty()) item(key = "queue-empty") { EmptyRow(stringResource(R.string.sync_queue_empty)) }
    items(running, key = { "t:${SyncPaths.key(it.path)}" }) { t -> TransferRow(t, wide) }
    items(planned, key = { "p:${SyncPaths.key(it.path)}" }) { q -> PlannedRow(q, wide) }
    items(waiting, key = { "w:${SyncPaths.key(it.path)}" }) { w -> WaitingRow(w, s.status, prefs, wide) }
    item(key = "log") {
        SectionHead(stringResource(R.string.sync_recent), null) {
            if (s.log.isNotEmpty()) TextAction(stringResource(R.string.sync_clear)) { SyncEngine.clearLog() }
        }
    }
    if (s.log.isEmpty()) item(key = "log-empty") { EmptyRow(stringResource(R.string.sync_log_empty)) }
    items(s.log.size) { i -> LogRow(s.log[i], wide) }
}

/** A section's caption with its count, and room for an action at its end. */
@Composable
private fun SectionHead(text: String, count: Int?, action: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), color = palette.textDim.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
        if (count != null && count > 0) Text("  $count", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun EmptyRow(text: String) {
    Text(text, color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
}

/** One row of the table: a mark, the name, the folder in its column (under the name when narrow), and what is said of it. */
@Composable
private fun TableRow(
    icon: ImageVector?,
    tint: Color,
    path: String,
    wide: Boolean,
    lead: (@Composable () -> Unit)? = null,
    detail: @Composable RowScope.() -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (wide) 38.dp else 50.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            lead?.invoke()
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(12.dp))
            if (wide) {
                Text(shownName(path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
                Text(shownFolder(path), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(FOLDER_COLUMN).padding(end = 12.dp))
                Row(Modifier.width(DETAIL_COLUMN), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, content = detail)
            } else {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(shownName(path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shownFolder(path), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, content = detail)
            }
        }
        Hairline()
    }
}

@Composable
private fun DetailText(text: String, color: Color = LocalPalette.current.textDim.toComposeColor(), width: Dp? = null) {
    Text(text, color = color, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = if (width != null) Modifier.width(width) else Modifier)
}

/** A transfer moving now: how much of it, how fast. */
@Composable
private fun TransferRow(t: SyncEngine.Transfer, wide: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val accent = palette.accent.toComposeColor()
    TableRow(if (t.up) XnotesIcons.arrowUp else XnotesIcons.arrowDown, accent, t.path, wide) {
        val elapsed = SystemClock.elapsedRealtime() - t.since
        if (wide && t.total > 0) DetailText(stringResource(R.string.sync_progress_of, Formatter.formatShortFileSize(context, t.done), Formatter.formatShortFileSize(context, t.total)))
        Spacer(Modifier.width(10.dp))
        LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.width(if (wide) 64.dp else 56.dp).height(4.dp).clip(CircleShape), color = accent, trackColor = palette.border.toComposeColor())
        DetailText("${(t.fraction * 100).toInt()}%", palette.text.toComposeColor(), 40.dp)
        if (elapsed > 600L && t.done > 0L) DetailText(stringResource(R.string.sync_speed, Formatter.formatShortFileSize(context, t.done * 1000L / elapsed)), width = 64.dp)
    }
}

/** A transfer this pass will make next. */
@Composable
private fun PlannedRow(q: Queued, wide: Boolean) {
    val context = LocalContext.current
    TableRow(if (q.up) XnotesIcons.arrowUp else XnotesIcons.arrowDown, LocalPalette.current.textDim.toComposeColor(), q.path, wide) {
        val size = if (q.size >= 0L) Formatter.formatShortFileSize(context, q.size) + " · " else ""
        DetailText(size + stringResource(R.string.sync_wait_queued))
    }
}

/** A note changed here that has not gone up, with why. */
@Composable
private fun WaitingRow(w: Waiting, status: SyncEngine.Status, prefs: Preferences, wide: Boolean) {
    val context = LocalContext.current
    val why = when {
        prefs.syncPaused || status == SyncEngine.Status.PAUSED -> stringResource(R.string.sync_wait_paused_all)
        status == SyncEngine.Status.NO_WIFI -> stringResource(R.string.sync_wait_wifi)
        status == SyncEngine.Status.OFFLINE -> stringResource(R.string.sync_wait_offline)
        else -> stringResource(
            when (w.reason) {
                WaitReason.QUEUED -> R.string.sync_wait_queued
                WaitReason.OPEN -> R.string.sync_wait_open
                WaitReason.SAVING -> R.string.sync_wait_saving
                WaitReason.EXPORTING -> R.string.sync_wait_exporting
                WaitReason.PAUSED -> R.string.sync_wait_paused
                WaitReason.NEXT_CHECK -> if (prefs.syncInterval <= 0) R.string.sync_wait_sync_now else R.string.sync_wait_next
            },
        )
    }
    TableRow(XnotesIcons.arrowUp, LocalPalette.current.textDim.toComposeColor(), w.path, wide) {
        DetailText((if (w.size >= 0L) Formatter.formatShortFileSize(context, w.size) + " · " else "") + why)
    }
}

/** One line of the log: when, what, and to which note. */
@Composable
private fun LogRow(e: LogEntry, wide: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val (icon, tint) = when (e.kind) {
        LogKind.UPLOADED -> XnotesIcons.arrowUp to palette.accent
        LogKind.DOWNLOADED -> XnotesIcons.arrowDown to palette.accent
        LogKind.MOVED_HERE, LogKind.MOVED_THERE -> XnotesIcons.moveToFolder to palette.textDim
        LogKind.TRASHED_HERE, LogKind.TRASHED_THERE, LogKind.DELETED_HERE, LogKind.DELETED_THERE -> XnotesIcons.trash to palette.textDim
        LogKind.ASKED -> XnotesIcons.alert to palette.danger
        LogKind.ANSWERED -> XnotesIcons.check to palette.textDim
        LogKind.MERGED, LogKind.SYNCED_AGAIN -> XnotesIcons.sync to palette.textDim
        LogKind.PAUSED -> XnotesIcons.pause to palette.textDim
        LogKind.RESUMED -> XnotesIcons.play to palette.textDim
        LogKind.KEPT_HERE, LogKind.IGNORED -> XnotesIcons.thisDevice to palette.textDim
    }
    TableRow(icon, tint.toComposeColor(), e.path, wide, lead = {
        Text(clockOf(context, e.at), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.width(56.dp))
    }) {
        DetailText(logText(e))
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
        LogKind.TRASHED_THERE -> stringResource(R.string.sync_log_trashed_there)
        LogKind.DELETED_HERE -> stringResource(R.string.sync_log_deleted_here)
        LogKind.ASKED -> when (e.detail) {
            Question.DELETED_THERE.name -> stringResource(R.string.sync_log_asked_deleted)
            Question.EDITED_THERE.name -> stringResource(R.string.sync_log_asked_edited)
            else -> if (e.device.isNotEmpty()) stringResource(R.string.sync_log_asked_conflict_on, e.device) else stringResource(R.string.sync_log_asked_conflict)
        }
        LogKind.MERGED -> stringResource(R.string.sync_log_merged)
        LogKind.ANSWERED -> stringResource(
            when (e.detail) {
                SyncEngine.Answer.MINE.name -> R.string.sync_log_kept_mine
                SyncEngine.Answer.THEIRS.name -> R.string.sync_log_kept_theirs
                SyncEngine.Answer.BOTH.name -> R.string.sync_log_kept_both
                SyncEngine.Answer.DELETE.name -> R.string.sync_log_deleted
                else -> R.string.sync_log_kept
            },
        )
        LogKind.PAUSED -> stringResource(R.string.sync_log_paused)
        LogKind.RESUMED -> stringResource(R.string.sync_log_resumed)
        LogKind.KEPT_HERE -> stringResource(R.string.sync_log_kept_here)
        LogKind.DELETED_THERE -> stringResource(R.string.sync_log_deleted_there)
        LogKind.SYNCED_AGAIN -> stringResource(R.string.sync_log_synced_again)
        LogKind.IGNORED -> stringResource(R.string.sync_log_ignored)
    }
}

/** The head of a count's list: the way back to the queue, its name and how many. */
@Composable
private fun ListHead(listing: SyncList, count: Int, onBack: () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Tooltip(stringResource(R.string.back)) {
            IconButton(onClick = onBack) {
                Icon(XnotesIcons.prev, stringResource(R.string.back), tint = palette.text.toComposeColor(), modifier = Modifier.size(20.dp))
            }
        }
        Text(listTitle(listing), color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("  $count", color = palette.textDim.toComposeColor(), fontSize = 14.sp)
    }
}

@Composable
private fun listTitle(listing: SyncList): String = stringResource(
    when (listing) {
        SyncList.SYNCED -> R.string.sync_count_synced
        SyncList.DRIVE_ONLY -> R.string.sync_count_drive
        SyncList.LOCAL_ONLY -> R.string.sync_count_local
        SyncList.PAUSED -> R.string.sync_count_paused
    },
)

/** A note or folder a count lists, with what can be done to it. */
@Composable
private fun ListRow(editor: Editor, listing: SyncList, path: String, wide: Boolean, onRemove: (String) -> Unit, onDelete: (String) -> Unit) {
    val dim = LocalPalette.current.textDim.toComposeColor()
    val icon = when (listing) {
        SyncList.SYNCED -> XnotesIcons.check
        SyncList.DRIVE_ONLY -> XnotesIcons.fromDrive
        SyncList.LOCAL_ONLY -> XnotesIcons.thisDevice
        SyncList.PAUSED -> XnotesIcons.pause
    }
    TableRow(icon, dim, path, wide) {
        val failed = { ok: Boolean -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
        when (listing) {
            SyncList.SYNCED -> {
                TextAction(stringResource(R.string.sync_pause)) { SyncEngine.setPaused(path, true, failed) }
                TextAction(stringResource(R.string.sync_keep_here)) { onRemove(path) }
            }
            SyncList.DRIVE_ONLY -> {
                TextAction(stringResource(R.string.sync_download)) { SyncEngine.fetch(path) { uri -> if (uri == null) editor.say(editor.string(R.string.sync_fetch_failed)) } }
                TextAction(stringResource(R.string.delete), danger = true) { onDelete(path) }
            }
            SyncList.LOCAL_ONLY -> TextAction(stringResource(R.string.sync_again)) { SyncEngine.syncAgain(path) }
            SyncList.PAUSED -> TextAction(stringResource(R.string.sync_resume)) { SyncEngine.setPaused(path, false, failed) }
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
private fun QuestionRow(editor: Editor, r: SyncRecord, wide: Boolean) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                Icon(XnotesIcons.alert, null, tint = palette.danger.toComposeColor(), modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(shownName(r.path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shownFolder(r.path) + " · " + questionTitle(r), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (wide) Row { Answers(editor, r) }
        }
        if (!wide) FlowRow(Modifier.padding(start = 26.dp, bottom = 6.dp)) { Answers(editor, r) }
        Hairline()
    }
}

@Composable
private fun Answers(editor: Editor, r: SyncRecord) {
    when (r.question) {
        Question.CONFLICT -> {
            TextAction(stringResource(R.string.sync_mine)) { answer(editor, r.path, SyncEngine.Answer.MINE) }
            TextAction(stringResource(R.string.sync_theirs)) { answer(editor, r.path, SyncEngine.Answer.THEIRS) }
            TextAction(stringResource(R.string.sync_both)) { answer(editor, r.path, SyncEngine.Answer.BOTH) }
            TextAction(stringResource(R.string.sync_compare)) { editor.compareSync(r.path) }
        }
        Question.DELETED_THERE -> {
            TextAction(stringResource(R.string.sync_keep)) { answer(editor, r.path, SyncEngine.Answer.KEEP) }
            TextAction(stringResource(R.string.delete), danger = true) { answer(editor, r.path, SyncEngine.Answer.DELETE) }
        }
        Question.EDITED_THERE -> {
            TextAction(stringResource(R.string.sync_keep_theirs)) { answer(editor, r.path, SyncEngine.Answer.KEEP) }
            TextAction(stringResource(R.string.delete), danger = true) { answer(editor, r.path, SyncEngine.Answer.DELETE) }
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

private fun answer(editor: Editor, path: String, a: SyncEngine.Answer) {
    SyncEngine.answer(path, a) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
}

/**
 * The question waiting on the note at [path], put when the user leaves that note: never while it is
 * on screen. Later keeps the red mark for the Sync page.
 */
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
                        DialogButton(stringResource(R.string.sync_mine), ButtonKind.CHOICE) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.MINE) }
                        DialogButton(stringResource(R.string.sync_theirs), ButtonKind.CHOICE) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.THEIRS) }
                    }
                    DialogButtons {
                        DialogButton(stringResource(R.string.sync_both)) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.BOTH) }
                        DialogButton(stringResource(R.string.sync_compare)) { onDismiss(); editor.compareSync(r.path) }
                    }
                }
                Question.DELETED_THERE -> DialogButtons {
                    DialogButton(stringResource(R.string.delete), ButtonKind.DISCARD) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.DELETE) }
                    DialogButton(stringResource(R.string.sync_keep), ButtonKind.CONFIRM) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.KEEP) }
                }
                Question.EDITED_THERE -> DialogButtons {
                    DialogButton(stringResource(R.string.delete), ButtonKind.DISCARD) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.DELETE) }
                    DialogButton(stringResource(R.string.sync_keep_theirs), ButtonKind.CONFIRM) { onDismiss(); answer(editor, r.path, SyncEngine.Answer.KEEP) }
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

/** Asks before a note or folder leaves Drive while staying here. */
@Composable
internal fun RemoveFromDriveDialog(editor: Editor, path: String, onDone: () -> Unit) {
    SheetDialog(
        title = stringResource(R.string.sync_remove_title),
        onDismiss = onDone,
        text = stringResource(R.string.sync_remove_body, shownName(path)),
        foot = {
            ConfirmButtons(stringResource(R.string.sync_remove_from_drive), onDone, ButtonKind.DESTROY) {
                onDone()
                SyncEngine.removeFromDrive(path) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
            }
        },
    )
}

/** Asks before a note that is only on Drive goes to Drive's trash. */
@Composable
internal fun DeleteFromDriveDialog(editor: Editor, path: String, onDone: () -> Unit) {
    SheetDialog(
        title = stringResource(R.string.sync_delete_from_drive),
        onDismiss = onDone,
        text = stringResource(R.string.sync_delete_from_drive_body, shownName(path)),
        foot = {
            ConfirmButtons(stringResource(R.string.sync_delete_from_drive), onDone, ButtonKind.DESTROY) {
                onDone()
                SyncEngine.deleteFromDrive(path) { ok -> if (!ok) editor.say(editor.string(R.string.sync_action_failed)) }
            }
        },
    )
}

// --- pieces ---

@Composable
private fun Caption(text: String) {
    Text(
        text.uppercase(),
        color = LocalPalette.current.textDim.toComposeColor(),
        fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp),
    )
}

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
        Modifier.height(44.dp).clip(shape).background(fill).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** An outlined button with an icon, as Trash's Empty trash is. */
@Composable
private fun OutlineButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val tint = if (enabled) palette.accent.toComposeColor() else palette.textDim.toComposeColor().copy(alpha = 0.5f)
    Row(
        Modifier.height(40.dp).clip(shape).border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = if (enabled) palette.text.toComposeColor() else tint, fontSize = 14.sp, maxLines = 1)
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
    Mark.SYNCED -> XnotesIcons.check to stringResource(R.string.sync_mark_synced)
    Mark.CLOUD -> XnotesIcons.fromDrive to stringResource(R.string.sync_mark_cloud)
    Mark.WAITING -> XnotesIcons.arrowUp to stringResource(R.string.sync_mark_waiting)
    Mark.BEHIND -> XnotesIcons.arrowDown to stringResource(R.string.sync_mark_behind)
    Mark.SENDING -> XnotesIcons.arrowUp to stringResource(R.string.sync_mark_sending)
    Mark.FETCHING -> XnotesIcons.arrowDown to stringResource(R.string.sync_mark_fetching)
    Mark.PAUSED -> XnotesIcons.pause to stringResource(R.string.sync_mark_paused)
    Mark.LOCAL_ONLY -> XnotesIcons.thisDevice to stringResource(R.string.sync_mark_local)
    Mark.PROBLEM -> XnotesIcons.exclaim to stringResource(R.string.sync_mark_problem)
}
