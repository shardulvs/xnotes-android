package com.xnotes.sync

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import java.text.DateFormat
import java.util.Date

/**
 * The Google Drive section of the preferences, kept in the sync package so the pane itself
 * gains a title and one call. Connecting, syncing by hand, whether sync may also start on its
 * own and on what network, and the preview that came before any of it.
 *
 * This section is also where automatic sync answers for itself, since a worker has nobody to
 * tell: a grant found to need granting again, the guard's refusal with its numbers, and the
 * last automatic failure all stand here until a sync settles them. There is no mark on Home
 * for any of it, deliberately — the editor is upstream's and eleven thousand lines of it, a
 * badge would be one more thread through it to keep following, and nothing automatic sync
 * leaves standing is urgent in the way a badge claims: the notes are safe on this device, and
 * the settings are where the settling is done anyway.
 *
 * What is shown is the whole state, because a sync that fails quietly is worse than one that
 * was never offered: whose Drive, which folder there, when it last finished and in what counts,
 * a grant that needs granting again, the mass-deletion guard's refusal with the numbers it
 * tripped on and the explicit word that overrules it, the copies conflicts left, the notes
 * held off because they are open, and every file that did not sync with the reason beside it.
 *
 * [browseRoot] is the notes folder as the editor holds it, and [openDocumentKeys] every tab
 * open on a document — on screen, set aside, or recording in either — asked at the moment a
 * sync starts rather than when this section was drawn. That, and nothing else, is what this
 * section needs of the editor. Changing folders clears what was shown for the old one, since a
 * plan or a result for one library shown under another is a lie of exactly the kind the rest
 * of this package is careful not to tell.
 */

/** What a consent screen was opened in the middle of, so its answer can finish that and not something else. */
private sealed interface AfterConsent {
    data class Connect(val account: String) : AfterConsent
    data class Sync(val allowMassDeletion: Boolean) : AfterConsent
}

@Composable
fun DriveSyncPreferences(browseRoot: String?, openDocumentKeys: () -> Set<String> = { emptySet() }) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    // The activity's context, not the application's: the account picker is a screen, and
    // Credential Manager will only show it for an activity.
    val auth = remember(context) { DriveAuth(context) }
    val available = remember(auth) { auth.isAvailable() }
    val syncDir = remember(appContext) { SyncRunner.syncDirOf(appContext) }
    val store = remember(syncDir) { DriveConnectionStore(syncDir) }
    var connection by remember(store) { mutableStateOf(store.load()) }
    // A sync travelling now, by hand or on its own: the section says so, offers no second one,
    // and reads the connection again when it ends, so a worker that finished while somebody
    // was looking at this screen is not described by what stood before it started.
    val syncRunning by SyncRunner.running.collectAsState()
    LaunchedEffect(syncRunning) { if (!syncRunning) connection = store.load() }

    var fullRescan by remember(browseRoot) { mutableStateOf(false) }
    // Not keyed by the folder, unlike everything shown below: a sync still running is still
    // running whichever folder the explorer has moved on to, and a second one must not start.
    var working by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<SyncProgress?>(null) }
    var report by remember(browseRoot) { mutableStateOf<SyncReport?>(null) }
    var failure by remember(browseRoot) { mutableStateOf<String?>(null) }
    var needsReauthorization by remember(browseRoot) { mutableStateOf(false) }
    // The guard's refusal, in the planner's words, and whether the user has read it and is
    // being asked the second time. Overruling it is two deliberate taps, never one stray one.
    var refused by remember(browseRoot) { mutableStateOf<String?>(null) }
    var confirmRefused by remember(browseRoot) { mutableStateOf(false) }
    var confirmDisconnect by remember(browseRoot) { mutableStateOf(false) }
    // Files taken so far, while a preview is running; null when none is.
    var scanning by remember(browseRoot) { mutableStateOf<Int?>(null) }
    var outcome by remember(browseRoot) { mutableStateOf<DryRunOutcome?>(null) }
    var previewFailure by remember(browseRoot) { mutableStateOf<String?>(null) }

    var pendingConsent by remember { mutableStateOf<AfterConsent?>(null) }
    var consentAnswer by remember { mutableStateOf<Pair<AfterConsent, String?>?>(null) }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { answer ->
        val held = pendingConsent
        pendingConsent = null
        if (held != null) consentAnswer = held to auth.tokenFromConsent(answer.data)
    }

    val dim = palette.textDim.toComposeColor()
    val bright = palette.text.toComposeColor()
    Text(stringResource(R.string.pref_drive_sync_help), color = dim, fontSize = 12.sp)
    val root = browseRoot ?: run {
        Text(stringResource(R.string.pref_drive_sync_no_folder), color = dim, fontSize = 12.sp)
        return
    }

    fun clientFor(account: String, token: String): DriveClient =
        DriveClient(token, reauthorize = { stale -> auth.reauthorize(account, stale) })

    /** The Drive folder found or made, and the connection put down. The token goes no further. */
    suspend fun finishConnect(account: String, token: String) {
        try {
            connection = withContext(Dispatchers.IO) {
                val client = clientFor(account, token)
                val roots = client.findRoots()
                val held = roots.firstOrNull() ?: client.createRoot()
                DriveConnection(
                    account = account,
                    driveRootId = held.id,
                    driveRootName = held.name,
                    localRoot = root,
                    multipleRoots = roots.size > 1,
                ).also { store.save(it) }
            }
            needsReauthorization = false
            SyncScheduler.settingsChanged(appContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveAuthException) {
            needsReauthorization = true
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        } finally {
            working = false
            progress = null
        }
    }

    suspend fun runSync(held: DriveConnection, token: String, allowMassDeletion: Boolean) {
        // Asked here, on the main thread, at the moment the sync starts: the tabs open now are
        // the notes held off, a recording's among them. The sync itself goes through the one
        // door automatic sync uses, so the two can never travel one library at once, and what
        // it ends as — counts, a refusal, a grant gone — is written down there.
        val protectedKeys = openDocumentKeys()
        try {
            val done = SyncRunner.manual(
                context = appContext,
                connection = held,
                token = token,
                allowMassDeletion = allowMassDeletion,
                fullRescan = fullRescan,
                protectedKeys = protectedKeys,
                onProgress = { progress = it },
            )
            connection = store.load() ?: held
            when (done) {
                is SyncOutcome.Done -> {
                    report = done.report
                    needsReauthorization = false
                }
                is SyncOutcome.Refused -> {
                    refused = done.reason
                    confirmRefused = false
                }
                is SyncOutcome.LedgerCorrupt ->
                    failure = appContext.getString(R.string.pref_drive_sync_corrupt, done.reason)
                is SyncOutcome.NeedsReauthorization -> {
                    report = done.report
                    needsReauthorization = true
                }
                is SyncOutcome.Failed -> {
                    report = done.report
                    failure = done.reason
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        } finally {
            working = false
            progress = null
        }
    }

    /**
     * A token for [account], and [then] with it — or Google's consent screen, with [after]
     * remembered so its answer finishes this and not whatever the section shows by then.
     */
    suspend fun withToken(account: String, after: AfterConsent, then: suspend (String) -> Unit) {
        when (val held = withContext(Dispatchers.IO) { auth.authorize(account) }) {
            is DriveAuthorization.Token -> then(held.token)
            is DriveAuthorization.NeedsConsent -> {
                pendingConsent = after
                consentLauncher.launch(IntentSenderRequest.Builder(held.pendingIntent.intentSender).build())
            }
            is DriveAuthorization.Failed -> {
                failure = held.reason
                working = false
            }
        }
    }

    LaunchedEffect(consentAnswer) {
        val (after, token) = consentAnswer ?: return@LaunchedEffect
        consentAnswer = null
        if (token == null) {
            // Said no, or backed out. Nothing was connected and nothing synced, and the section
            // says which of those it was rather than going quiet.
            failure = appContext.getString(R.string.pref_drive_sync_consent_declined)
            working = false
            return@LaunchedEffect
        }
        needsReauthorization = false
        when (after) {
            is AfterConsent.Connect -> finishConnect(after.account, token)
            is AfterConsent.Sync -> {
                val held = connection
                if (held == null) working = false else runSync(held, token, after.allowMassDeletion)
            }
        }
    }

    /**
     * A sync setting thrown: applied to the connection as it stands on disk rather than as this
     * screen remembers it, so a worker that recorded something meanwhile is not overwritten by
     * a toggle, and the queue is told at once — off cancels what stands queued, Wi-Fi only is
     * the constraint the next period waits under.
     */
    fun changeConnection(change: (DriveConnection) -> DriveConnection) {
        connection = store.update(change) ?: return
        SyncScheduler.settingsChanged(appContext)
    }

    fun begin() {
        working = true
        failure = null
        report = null
        refused = null
        confirmRefused = false
        confirmDisconnect = false
    }

    if (!available) {
        Text(stringResource(R.string.pref_drive_sync_unavailable), color = bright, fontSize = 12.sp)
    } else {
        val held = connection
        if (held == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = !working && scanning == null,
                    onClick = {
                        begin()
                        scope.launch {
                            try {
                                val account = auth.pickAccount()
                                withToken(account, AfterConsent.Connect(account)) { finishConnect(account, it) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: DriveSignInCancelled) {
                                working = false
                            } catch (e: Exception) {
                                failure = e.message ?: e.javaClass.simpleName
                                working = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.pref_drive_sync_connect), fontSize = 13.sp) }
            }
        } else {
            Text(stringResource(R.string.pref_drive_sync_connected, held.account, held.driveRootName), color = bright, fontSize = 12.sp)
            if (held.multipleRoots) {
                Text(stringResource(R.string.pref_drive_sync_multiple_roots), color = dim, fontSize = 12.sp)
            }
            Text(
                held.lastSync?.let {
                    stringResource(
                        R.string.pref_drive_sync_last,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.at)),
                        it.uploaded, it.downloaded, it.conflicts, it.deferred, it.failures,
                    )
                } ?: stringResource(R.string.pref_drive_sync_never),
                color = dim, fontSize = 12.sp,
            )
            SyncCheckRow(
                label = stringResource(R.string.pref_drive_sync_auto),
                checked = held.autoSync,
                enabled = !working,
            ) { on -> changeConnection { it.copy(autoSync = on) } }
            SyncCheckRow(
                label = stringResource(R.string.pref_drive_sync_wifi_only),
                checked = held.wifiOnly,
                enabled = !working && held.autoSync,
            ) { on -> changeConnection { it.copy(wifiOnly = on) } }
            Text(stringResource(R.string.pref_drive_sync_auto_help), color = dim, fontSize = 12.sp)
            if (syncRunning && !working && scanning == null) {
                Text(stringResource(R.string.pref_drive_sync_running), color = dim, fontSize = 12.sp)
            }
            held.lastAutoError?.let { reason ->
                Text(
                    stringResource(
                        R.string.pref_drive_sync_auto_failed,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(held.lastAutoErrorAt)),
                        reason,
                    ),
                    color = bright, fontSize = 12.sp,
                )
            }
            if (held.localRoot != root) {
                // Another notes folder is another library. Pouring it into this Drive folder
                // because the account happened to still be connected is not a thing sync does
                // on its own; it is offered, in words, and the ledger for it is its own.
                Text(stringResource(R.string.pref_drive_sync_other_folder), color = bright, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !working && !syncRunning,
                        onClick = {
                            // Another library, so nothing the old one left standing — a refusal,
                            // a failure, an attempt — is said about this one, and with no last
                            // sync its first is by hand like any folder's.
                            connection = store.update { current ->
                                current.copy(
                                    localRoot = root, lastSync = null,
                                    guardRefusal = null, guardRefusedAt = 0L, lastAttemptAt = 0L,
                                    lastAutoError = null, lastAutoErrorAt = 0L,
                                )
                            } ?: held
                            SyncScheduler.settingsChanged(appContext)
                            report = null
                            failure = null
                            refused = null
                        },
                    ) { Text(stringResource(R.string.pref_drive_sync_use_this_folder), fontSize = 13.sp) }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !working && !syncRunning && scanning == null,
                        onClick = {
                            begin()
                            scope.launch {
                                withToken(held.account, AfterConsent.Sync(allowMassDeletion = false)) {
                                    runSync(held, it, allowMassDeletion = false)
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.pref_drive_sync_now), fontSize = 13.sp) }
                    Spacer(Modifier.width(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = !working && scanning == null) { fullRescan = !fullRescan },
                    ) {
                        Checkbox(checked = fullRescan, onCheckedChange = { fullRescan = it }, enabled = !working && scanning == null)
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.pref_drive_sync_full_rescan), color = bright, fontSize = 14.sp)
                    }
                }
            }
            // Standing from an automatic sync nobody was watching, or found by one just now:
            // the same words either way, and Sync now is what settles both.
            if (needsReauthorization || held.needsReauthorization) {
                Text(stringResource(R.string.pref_drive_sync_needs_reauthorization), color = bright, fontSize = 12.sp)
            }
            if (held.localRoot == root) (refused ?: held.guardRefusal)?.let { reason ->
                Text(stringResource(R.string.pref_drive_sync_guard, reason), color = bright, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!confirmRefused) {
                        TextButton(enabled = !working && !syncRunning && scanning == null, onClick = { confirmRefused = true }) {
                            Text(stringResource(R.string.pref_drive_sync_anyway), fontSize = 13.sp)
                        }
                    } else {
                        TextButton(
                            enabled = !working && !syncRunning && scanning == null,
                            onClick = {
                                begin()
                                scope.launch {
                                    withToken(held.account, AfterConsent.Sync(allowMassDeletion = true)) {
                                        runSync(held, it, allowMassDeletion = true)
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.pref_drive_sync_anyway_confirm), fontSize = 13.sp) }
                        TextButton(
                            enabled = !working,
                            onClick = {
                                confirmRefused = false
                                refused = null
                                // The words are dismissed; the stamp stands, so automatic sync
                                // still waits out its hour before it may refuse and say so again.
                                changeConnection { it.copy(guardRefusal = null) }
                            },
                        ) {
                            Text(stringResource(R.string.cancel), fontSize = 13.sp)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!confirmDisconnect) {
                    TextButton(enabled = !working && !syncRunning, onClick = { confirmDisconnect = true }) {
                        Text(stringResource(R.string.pref_drive_sync_disconnect), fontSize = 13.sp)
                    }
                } else {
                    TextButton(
                        enabled = !working && !syncRunning,
                        onClick = {
                            working = true
                            scope.launch {
                                withContext(Dispatchers.IO) { auth.disconnect(held.account) }
                                store.clear()
                                SyncScheduler.settingsChanged(appContext)
                                connection = null
                                report = null
                                refused = null
                                needsReauthorization = false
                                confirmDisconnect = false
                                working = false
                            }
                        },
                    ) { Text(stringResource(R.string.pref_drive_sync_disconnect_confirm), fontSize = 13.sp) }
                    TextButton(enabled = !working, onClick = { confirmDisconnect = false }) {
                        Text(stringResource(R.string.cancel), fontSize = 13.sp)
                    }
                }
            }
            Text(stringResource(R.string.pref_drive_sync_disconnect_help), color = dim, fontSize = 12.sp)
        }
        progress?.let { held ->
            Text(
                when (held.phase) {
                    SyncPhase.READING_FOLDER -> stringResource(R.string.pref_drive_sync_scanning, held.done)
                    SyncPhase.ASKING_DRIVE -> stringResource(R.string.pref_drive_sync_asking)
                    SyncPhase.PLANNING -> stringResource(R.string.pref_drive_sync_planning)
                    SyncPhase.WORKING -> stringResource(
                        R.string.pref_drive_sync_working, held.done, held.total, held.path ?: "",
                    )
                },
                color = dim, fontSize = 12.sp,
            )
        }
        if (working && progress == null) {
            Text(stringResource(R.string.pref_drive_sync_waiting), color = dim, fontSize = 12.sp)
        }
        failure?.let { Text(it, color = bright, fontSize = 12.sp) }
        report?.let { SyncReportLines(it) }
    }

    Text(stringResource(R.string.pref_drive_sync_preview_help), color = dim, fontSize = 12.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            enabled = scanning == null && !working && !syncRunning,
            onClick = {
                scanning = 0
                outcome = null
                previewFailure = null
                val rescan = fullRescan
                val held = connection?.takeIf { it.localRoot == root }
                val key = if (held == null) {
                    SyncLedgerKey(account = null, localRoot = root, driveRootId = null)
                } else {
                    SyncLedgerKey(held.account, root, held.driveRootId)
                }
                scope.launch {
                    try {
                        // Under the sync lock, though nothing travels: a preview puts its hash
                        // cache down in the ledger, and a worker travelling the same library at
                        // that moment would have its own ledger written over by a scan made
                        // before it landed anything.
                        outcome = SyncRunner.exclusively {
                            withContext(Dispatchers.IO) {
                                runDryRun(appContext.contentResolver, syncDir, root, rescan, key) { files ->
                                    scanning = files
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A folder that could not be read whole, above all: the scan stops rather
                        // than hand the planner part of a library, and the reason is the result.
                        previewFailure = e.message ?: e.javaClass.simpleName
                    } finally {
                        scanning = null
                    }
                }
            },
        ) { Text(stringResource(R.string.pref_drive_sync_preview), fontSize = 13.sp) }
        if (connection == null || !available) {
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(enabled = scanning == null && !working) { fullRescan = !fullRescan },
            ) {
                Checkbox(checked = fullRescan, onCheckedChange = { fullRescan = it }, enabled = scanning == null && !working)
                Spacer(Modifier.width(2.dp))
                Text(stringResource(R.string.pref_drive_sync_full_rescan), color = bright, fontSize = 14.sp)
            }
        }
    }
    scanning?.let { files ->
        Text(stringResource(R.string.pref_drive_sync_scanning, files), color = dim, fontSize = 12.sp)
    }
    previewFailure?.let { reason ->
        Text(stringResource(R.string.pref_drive_sync_failed, reason), color = bright, fontSize = 12.sp)
    }
    when (val done = outcome) {
        null -> Unit
        is DryRunOutcome.LedgerCorrupt ->
            Text(stringResource(R.string.pref_drive_sync_corrupt, done.reason), color = bright, fontSize = 12.sp)
        is DryRunOutcome.Done -> {
            DryRunLines(done.report)
            if (!done.cacheRemembered) {
                Text(stringResource(R.string.pref_drive_sync_cache_not_saved), color = dim, fontSize = 12.sp)
            }
        }
    }
}

/**
 * A sync setting as a row that can be tapped anywhere, in the shape the rest of the preferences
 * use. The settings are this section's own, so the row is too rather than the pane's being
 * reached into for.
 */
@Composable
private fun SyncCheckRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Spacer(Modifier.width(2.dp))
        Text(label, color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp)
    }
}

/**
 * One finished sync in words. The counts first, then the names behind the ones somebody may
 * want to go and look at: a conflict copy is a note now standing in the folder, a deferred
 * note is one to close and sync again, and a failure without its file is only a worry.
 */
@Composable
private fun SyncReportLines(report: SyncReport) {
    val palette = LocalPalette.current
    val dim = palette.textDim.toComposeColor()
    val bright = palette.text.toComposeColor()
    Column {
        Text(
            if (report.changed == 0 && report.failures.isEmpty()) {
                stringResource(R.string.pref_drive_sync_done_quiet)
            } else {
                stringResource(
                    R.string.pref_drive_sync_done,
                    report.uploaded, report.downloaded, report.moved,
                    report.deletedLocal, report.trashedRemote, report.conflicts.size,
                )
            },
            color = bright, fontSize = 12.sp,
        )
        for (copy in report.conflicts.take(ACTIONS_SHOWN)) {
            Text(stringResource(R.string.pref_drive_sync_conflict_copy, copy), color = dim, fontSize = 12.sp)
        }
        if (report.deferred.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.pref_drive_sync_deferred,
                    report.deferred.size, report.deferred.take(ACTIONS_SHOWN).joinToString(", "),
                ),
                color = dim, fontSize = 12.sp,
            )
        }
        if (report.skipped.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.pref_drive_sync_skipped,
                    report.skipped.size, report.skipped.take(ACTIONS_SHOWN).joinToString(", "),
                ),
                color = dim, fontSize = 12.sp,
            )
        }
        for (warning in report.warnings) {
            Text(warning, color = dim, fontSize = 12.sp)
        }
        if (report.failures.isNotEmpty()) {
            Text(stringResource(R.string.pref_drive_sync_failures, report.failures.size), color = bright, fontSize = 12.sp)
            for (held in report.failures.take(ACTIONS_SHOWN)) {
                Text(stringResource(R.string.pref_drive_sync_failure_line, held.path, held.reason), color = dim, fontSize = 12.sp)
            }
            val rest = report.failures.size - ACTIONS_SHOWN
            if (rest > 0) Text(stringResource(R.string.pref_drive_sync_more, rest), color = dim, fontSize = 12.sp)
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
