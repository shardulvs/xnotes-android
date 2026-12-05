package com.xnotes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.sync.Block
import com.xnotes.core.sync.Question
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.sync.SyncRecord
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.sync.SyncEngine
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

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

/**
 * The Sync page: before connecting, what sync does and the button that starts it; after, the
 * account, how the last check went, what needs the user, transfers going on and what stands apart.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncPane(editor: Editor, sidebarOpen: Boolean, onShowSidebar: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val s by SyncEngine.state.collectAsState()
    var confirmDisconnect by remember { mutableStateOf(false) }
    // Last checked reads as a time ago, so it moves on by itself.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = System.currentTimeMillis()
        }
    }
    val connect = {
        SyncEngine.connect { url -> if (!openSignIn(context, url)) SyncEngine.cancelSignIn() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!sidebarOpen) {
                Tooltip(stringResource(R.string.show_sidebar)) {
                    IconButton(onClick = onShowSidebar) {
                        Icon(XnotesIcons.menu, stringResource(R.string.show_sidebar), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
                    }
                }
            }
            Text(stringResource(R.string.sync), color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, modifier = Modifier.weight(1f))
            if (s.connected) {
                OutlineButton(XnotesIcons.refresh, stringResource(R.string.sync_refresh), enabled = s.status != SyncEngine.Status.CHECKING) {
                    SyncEngine.check(full = true)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!s.connected) {
                Intro(s, onConnect = connect)
                return@Column
            }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(XnotesIcons.cloud, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.sync_drive), color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (s.email.isNotEmpty()) Text(s.email, color = palette.textDim.toComposeColor(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextAction(stringResource(R.string.sync_disconnect), danger = true) { confirmDisconnect = true }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (s.status) {
                        SyncEngine.Status.CHECKING, SyncEngine.Status.SIGNING_IN -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.accent.toComposeColor())
                        SyncEngine.Status.OFFLINE -> Icon(XnotesIcons.cloudOff, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
                        else -> Icon(XnotesIcons.check, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    val status = when (s.status) {
                        SyncEngine.Status.CHECKING -> stringResource(R.string.sync_checking)
                        SyncEngine.Status.SIGNING_IN -> stringResource(R.string.sync_signing_in)
                        SyncEngine.Status.OFFLINE -> stringResource(R.string.sync_offline)
                        else -> if (s.lastChecked <= 0L) stringResource(R.string.sync_not_checked)
                        else if (now - s.lastChecked < 60_000L) stringResource(R.string.sync_checked_now)
                        else stringResource(
                            R.string.sync_last_checked,
                            android.text.format.DateUtils.getRelativeTimeSpanString(s.lastChecked, maxOf(now, s.lastChecked), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString(),
                        )
                    }
                    Text(status, color = palette.textDim.toComposeColor(), fontSize = 13.sp)
                }
            }
            s.trouble?.let { Trouble(it, connect) }
            s.block?.let { block ->
                Banner(
                    pluralStringResource(if (block == Block.GONE_HERE) R.plurals.sync_block_gone_here else R.plurals.sync_block_gone_there, s.blocked, s.blocked),
                    danger = true,
                ) {
                    TextAction(stringResource(if (block == Block.GONE_HERE) R.string.sync_block_download else R.string.sync_block_upload)) { SyncEngine.restoreBlocked() }
                    TextAction(stringResource(if (block == Block.GONE_HERE) R.string.sync_block_delete_there else R.string.sync_block_trash_here), danger = true) { SyncEngine.allowBlockedDeletes() }
                }
            }
            if (s.syncthing) Banner(stringResource(R.string.sync_syncthing), danger = false)
            Caption(stringResource(R.string.sync_download_label))
            val prefs = remember(editor.prefsVersion) { editor.preferences }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExplorerChip(stringResource(R.string.sync_download_open), prefs.syncDownloads == "open") {
                    editor.applyHomePreferences(prefs.copy(syncDownloads = "open"))
                }
                ExplorerChip(stringResource(R.string.sync_download_auto), prefs.syncDownloads == "auto") {
                    editor.applyHomePreferences(prefs.copy(syncDownloads = "auto"))
                    SyncEngine.check()
                }
            }
            if (s.questions.isNotEmpty()) {
                Caption(stringResource(R.string.sync_needs_you))
                Card(gap = 0.dp) {
                    s.questions.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        QuestionRow(editor, r)
                    }
                }
            }
            if (s.transfers.isNotEmpty()) {
                Caption(stringResource(R.string.sync_transfers))
                Card {
                    for (t in s.transfers.values.sortedBy { it.path.lowercase() }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (t.up) XnotesIcons.cloudUp else XnotesIcons.cloudDown, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(shownName(t.path), color = palette.text.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LinearProgressIndicator(
                                    progress = { t.fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = palette.accent.toComposeColor(),
                                    trackColor = palette.border.toComposeColor(),
                                )
                            }
                        }
                    }
                }
            }
            if (s.paused.isNotEmpty()) {
                Caption(stringResource(R.string.sync_paused_items))
                Card(gap = 0.dp) {
                    s.paused.forEachIndexed { i, path ->
                        if (i > 0) Hairline()
                        ItemRow(XnotesIcons.pause, path) { TextAction(stringResource(R.string.sync_resume)) { SyncEngine.setPaused(path, false) } }
                    }
                }
            }
            if (s.localOnly.isNotEmpty()) {
                Caption(stringResource(R.string.sync_local_items))
                Card(gap = 0.dp) {
                    s.localOnly.forEachIndexed { i, path ->
                        if (i > 0) Hairline()
                        ItemRow(XnotesIcons.cloudOff, path) { TextAction(stringResource(R.string.sync_again)) { SyncEngine.syncAgain(path) } }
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
}

/** What sync does, before it is connected, and the button that connects it. */
@Composable
private fun Intro(s: SyncEngine.State, onConnect: () -> Unit) {
    val palette = LocalPalette.current
    Card {
        Icon(XnotesIcons.cloud, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(28.dp))
        Text(stringResource(R.string.sync_intro), color = palette.text.toComposeColor(), fontSize = 15.sp, lineHeight = 21.sp)
        for (point in listOf(R.string.sync_point_upload, R.string.sync_point_cloud, R.string.sync_point_conflict, R.string.sync_point_scope)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(XnotesIcons.check, null, tint = palette.accent.toComposeColor(), modifier = Modifier.padding(top = 2.dp).size(15.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(point), color = palette.textDim.toComposeColor(), fontSize = 13.5.sp, lineHeight = 19.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        if (s.status == SyncEngine.Status.SIGNING_IN) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent.toComposeColor())
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.sync_signing_in), color = palette.text.toComposeColor(), fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextAction(stringResource(R.string.cancel)) { SyncEngine.cancelSignIn() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledButton(XnotesIcons.cloud, stringResource(R.string.sync_connect_drive), enabled = SyncEngine.configured, onClick = onConnect)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(if (SyncEngine.configured) R.string.sync_connect_hint else R.string.sync_no_client),
                    color = palette.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        s.trouble?.takeIf { it == SyncEngine.Trouble.NOT_GRANTED || it == SyncEngine.Trouble.FAILED || it == SyncEngine.Trouble.NO_CLIENT }?.let {
            Text(troubleText(it), color = palette.danger.toComposeColor(), fontSize = 13.5.sp)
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
private fun QuestionRow(editor: Editor, r: SyncRecord) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(XnotesIcons.alert, null, tint = palette.danger.toComposeColor(), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(shownName(r.path), color = palette.text.toComposeColor(), fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(questionTitle(r), color = palette.textDim.toComposeColor(), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FlowRow(Modifier.padding(start = 30.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
    Text(text, color = LocalPalette.current.textDim.toComposeColor(), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

/** A block on the page: the surface, outlined, with [content] spaced by [gap]. */
@Composable
private fun Card(gap: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp).clip(shape).background(palette.surface.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), shape).padding(horizontal = 16.dp, vertical = if (gap > 0.dp) 14.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** A message on the page, outlined in red when it needs the user, with its actions beneath. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Banner(text: String, danger: Boolean, actions: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val edge = if (danger) palette.danger.toComposeColor() else palette.border.toComposeColor()
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp).clip(shape).background(palette.surface.toComposeColor())
            .border(1.dp, edge, shape).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(XnotesIcons.alert, null, tint = if (danger) edge else palette.textDim.toComposeColor(), modifier = Modifier.padding(top = 1.dp).size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, color = palette.text.toComposeColor(), fontSize = 13.5.sp, lineHeight = 19.sp)
        }
        if (actions != null) FlowRow(Modifier.padding(start = 24.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
    }
}

/** A note or folder by its path, with an action at its end. */
@Composable
private fun ItemRow(icon: ImageVector, path: String, action: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(shownName(path), color = palette.text.toComposeColor(), fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shownFolder(path), color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action()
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
internal fun syncMarkTint(mark: com.xnotes.core.sync.Mark): Color {
    val palette = LocalPalette.current
    return when (mark) {
        com.xnotes.core.sync.Mark.PROBLEM -> palette.danger.toComposeColor()
        com.xnotes.core.sync.Mark.SENDING, com.xnotes.core.sync.Mark.FETCHING -> palette.accent.toComposeColor()
        else -> palette.textDim.toComposeColor()
    }
}

/** The icon and the words for a sync mark; null for none. */
@Composable
internal fun syncMarkIcon(mark: com.xnotes.core.sync.Mark): Pair<ImageVector, String>? = when (mark) {
    com.xnotes.core.sync.Mark.NONE, com.xnotes.core.sync.Mark.SYNCED -> null
    com.xnotes.core.sync.Mark.BEHIND -> XnotesIcons.cloudDown to stringResource(R.string.sync_mark_fetching)
    com.xnotes.core.sync.Mark.CLOUD -> XnotesIcons.cloud to stringResource(R.string.sync_mark_cloud)
    com.xnotes.core.sync.Mark.WAITING -> XnotesIcons.cloudUp to stringResource(R.string.sync_mark_waiting)
    com.xnotes.core.sync.Mark.SENDING -> XnotesIcons.cloudUp to stringResource(R.string.sync_mark_sending)
    com.xnotes.core.sync.Mark.FETCHING -> XnotesIcons.cloudDown to stringResource(R.string.sync_mark_fetching)
    com.xnotes.core.sync.Mark.PAUSED -> XnotesIcons.pause to stringResource(R.string.sync_mark_paused)
    com.xnotes.core.sync.Mark.LOCAL_ONLY -> XnotesIcons.cloudOff to stringResource(R.string.sync_mark_local)
    com.xnotes.core.sync.Mark.PROBLEM -> XnotesIcons.alert to stringResource(R.string.sync_mark_problem)
}
