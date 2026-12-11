package com.xnotes.sync

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Google Drive section of the preferences, kept in the sync package so the pane itself
 * gains a title and one call. Drive is not connected in this slice, and the section does not
 * pretend otherwise: it says what sync will be, and it offers the one thing that can be done
 * honestly without a network — a preview of this device's half of a sync, from the real scan,
 * the real ledger and the real planner. Connecting, the account, and syncing itself land here
 * when there is an account to show.
 *
 * [browseRoot] is the notes folder as the editor holds it, and all this section needs of the
 * editor: changing folders clears the preview with it, since a plan for one library shown
 * under another is a lie of exactly the kind the dry run is careful not to tell.
 */
@Composable
fun DriveSyncPreferences(browseRoot: String?) {
    val palette = LocalPalette.current
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var fullRescan by remember(browseRoot) { mutableStateOf(false) }
    // Files taken so far, while a preview is running; null when none is.
    var scanning by remember(browseRoot) { mutableStateOf<Int?>(null) }
    var outcome by remember(browseRoot) { mutableStateOf<DryRunOutcome?>(null) }
    var failure by remember(browseRoot) { mutableStateOf<String?>(null) }

    Text(stringResource(R.string.pref_drive_sync_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    val root = browseRoot ?: run {
        Text(stringResource(R.string.pref_drive_sync_no_folder), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        return
    }
    Text(stringResource(R.string.pref_drive_sync_preview_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            enabled = scanning == null,
            onClick = {
                scanning = 0
                outcome = null
                failure = null
                val rescan = fullRescan
                scope.launch {
                    try {
                        outcome = withContext(Dispatchers.IO) {
                            runDryRun(context.contentResolver, File(context.filesDir, "sync"), root, rescan) { files ->
                                scanning = files
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A folder that could not be read whole, above all: the scan stops rather
                        // than hand the planner part of a library, and the reason is the result.
                        failure = e.message ?: e.javaClass.simpleName
                    } finally {
                        scanning = null
                    }
                }
            },
        ) { Text(stringResource(R.string.pref_drive_sync_preview), fontSize = 13.sp) }
        Spacer(Modifier.width(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(enabled = scanning == null) { fullRescan = !fullRescan },
        ) {
            Checkbox(checked = fullRescan, onCheckedChange = { fullRescan = it }, enabled = scanning == null)
            Spacer(Modifier.width(2.dp))
            Text(stringResource(R.string.pref_drive_sync_full_rescan), color = palette.text.toComposeColor(), fontSize = 14.sp)
        }
    }
    scanning?.let { files ->
        Text(stringResource(R.string.pref_drive_sync_scanning, files), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    }
    failure?.let { reason ->
        Text(stringResource(R.string.pref_drive_sync_failed, reason), color = palette.text.toComposeColor(), fontSize = 12.sp)
    }
    when (val done = outcome) {
        null -> Unit
        is DryRunOutcome.LedgerCorrupt ->
            Text(stringResource(R.string.pref_drive_sync_corrupt, done.reason), color = palette.text.toComposeColor(), fontSize = 12.sp)
        is DryRunOutcome.Done -> {
            DryRunLines(done.report)
            if (!done.cacheRemembered) {
                Text(stringResource(R.string.pref_drive_sync_cache_not_saved), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            }
        }
    }
}

/**
 * One preview in words: what the folder holds, then what a sync would do with it — or that it
 * would refuse, which is shown as the whole answer rather than beside counts of a sync that
 * is not going to happen. The first few files are named, because a count is hard to check
 * against a folder and a name is not.
 */
@Composable
private fun DryRunLines(report: DryRunReport) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val dim = palette.textDim.toComposeColor()
    Column {
        Text(
            stringResource(
                R.string.pref_drive_sync_found,
                report.scan.files.size, Formatter.formatFileSize(context, report.scan.bytes),
                report.notes, report.canvases, report.pdfs, report.sidecarFiles, report.scan.ignored,
            ),
            color = palette.text.toComposeColor(), fontSize = 12.sp,
        )
        Text(stringResource(R.string.pref_drive_sync_hashed, report.hashed, report.fromCache), color = dim, fontSize = 12.sp)
        val refused = report.plan.aborted
        when {
            // The planner's own words for why, untranslated for now: they carry the numbers the
            // guard tripped on, and a paraphrase here would be a second guard to keep in step.
            refused != null ->
                Text(stringResource(R.string.pref_drive_sync_refused, refused), color = palette.text.toComposeColor(), fontSize = 12.sp)
            report.plan.actions.isEmpty() && !report.firstSync ->
                Text(stringResource(R.string.pref_drive_sync_quiet), color = palette.text.toComposeColor(), fontSize = 12.sp)
            report.firstSync -> Text(
                stringResource(
                    R.string.pref_drive_sync_first,
                    report.newUploads.size, Formatter.formatFileSize(context, report.uploadBytes),
                ),
                color = palette.text.toComposeColor(), fontSize = 12.sp,
            )
            else -> Text(
                stringResource(
                    R.string.pref_drive_sync_plan,
                    report.newUploads.size, report.updatedUploads.size,
                    Formatter.formatFileSize(context, report.uploadBytes),
                    report.moves.size, report.deletions.size, report.unchanged,
                ),
                color = palette.text.toComposeColor(), fontSize = 12.sp,
            )
        }
        val shown = report.plan.actions.take(ACTIONS_SHOWN)
        for (action in shown) {
            Text(
                when (action) {
                    is SyncAction.UploadNew -> stringResource(R.string.pref_drive_sync_action_new, action.path)
                    is SyncAction.UploadUpdate -> stringResource(R.string.pref_drive_sync_action_changed, action.path)
                    is SyncAction.MoveRemote -> stringResource(R.string.pref_drive_sync_action_move, action.fromPath, action.toPath)
                    is SyncAction.TrashRemote -> stringResource(R.string.pref_drive_sync_action_trash, action.path)
                    // A plan made without Drive holds no downloads, conflicts or adoptions; if
                    // one ever appears here it is named rather than dropped from the count.
                    else -> action.path
                },
                color = dim, fontSize = 12.sp,
            )
        }
        val rest = report.plan.actions.size - shown.size
        if (rest > 0) Text(stringResource(R.string.pref_drive_sync_more, rest), color = dim, fontSize = 12.sp)
    }
}

/** Files a preview names before it starts counting instead. */
private const val ACTIONS_SHOWN = 12
