package com.xnotes.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.xnotes.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.settings.CloudFolder
import com.xnotes.settings.Preferences
import com.xnotes.sync.CloudService
import com.xnotes.sync.CloudServices
import com.xnotes.sync.CloudStorage
import com.xnotes.sync.SyncLog
import com.xnotes.sync.SyncManager
import com.xnotes.sync.dropbox.DropboxApi
import com.xnotes.sync.dropbox.DropboxService
import com.xnotes.sync.filen.FilenService
import com.xnotes.sync.gdrive.FlavorSignIn
import com.xnotes.sync.nextcloud.NextcloudService
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.WarningColor
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SYNC_INTERVALS = listOf(
    0 to R.string.sync_never,
    15 to R.string.sync_every_15_minutes,
    30 to R.string.sync_every_30_minutes,
    60 to R.string.sync_every_hour,
    180 to R.string.sync_every_3_hours,
    360 to R.string.sync_every_6_hours,
    720 to R.string.sync_every_12_hours,
    1440 to R.string.sync_once_a_day,
)

@Composable
private fun syncDirections(service: String) = listOf(
    "both" to stringResource(R.string.sync_both_ways),
    "up" to stringResource(R.string.sync_direction_up, service),
    "down" to stringResource(R.string.sync_direction_down, service),
    "off" to stringResource(R.string.sync_none_off),
)

@Composable
fun CloudSyncSection(editor: Editor, onOpenLog: (() -> Unit)?) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(editor.preferences) }
    fun update(p: Preferences) {
        prefs = p
        editor.applyPreferences(p)
        SyncManager.reschedule(context)
    }
    LaunchedEffect(editor.prefsVersion) { prefs = editor.preferences }
    LaunchedEffect(prefs.cloudService) { SyncManager.primeStatus(context) }

    val status by SyncManager.status.collectAsState()
    val service = CloudServices.byId(prefs.cloudService)
    var accountVersion by remember { mutableStateOf(0) }
    val account = remember(service, accountVersion) { service?.account(context) }
    val setUp = service != null && account != null && !prefs.cloudFolders[service.id]?.id.isNullOrEmpty()
    // Kept across recreation, since Dropbox sign-in sends the user to the browser mid-setup.
    var setupOpen by rememberSaveable { mutableStateOf(false) }
    var confirmLogOut by remember { mutableStateOf(false) }
    // Asked at sign-in so the sync progress and error notifications can show; a refusal only hides them.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun logOut() {
        service?.let { update(SyncManager.removeSetup(context, it, prefs)) }
        accountVersion++
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Fixed to the button's height, so the header does not shift when Exit or Log out comes and goes.
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (setUp && !setupOpen) service!!.displayName else stringResource(R.string.pref_cloud_sync),
                color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f),
            )
            when {
                setupOpen -> SheetButton(stringResource(R.string.sync_exit)) { setupOpen = false }
                setUp -> SheetButton(stringResource(R.string.sync_log_out), kind = ButtonKind.DISCARD) { confirmLogOut = true }
            }
        }
        Text(
            stringResource(R.string.sync_intro),
            color = palette.textDim.toComposeColor(), fontSize = 12.sp,
        )
        when {
            setupOpen -> CloudSetupFlow(
                prefs = prefs,
                account = account,
                onUpdate = ::update,
                onSignedIn = {
                    accountVersion++
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onDone = { setupOpen = false },
            )
            setUp -> SignedIn(
                service = service!!,
                account = account!!,
                prefs = prefs,
                status = status,
                onUpdate = ::update,
                onOpenLog = onOpenLog,
            )
            else -> {
                Text(stringResource(R.string.sync_new_warning), color = WarningColor, fontSize = 12.sp)
                Text(
                    stringResource(R.string.sync_supported_services, CloudServices.all.joinToString { it.displayName }),
                    color = palette.text.toComposeColor(), fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (service == null) {
                        OutlinedSheetButton(stringResource(R.string.sync_start_setup), ButtonKind.CONFIRM) { setupOpen = true }
                    } else {
                        OutlinedSheetButton(stringResource(R.string.sync_continue_setup), ButtonKind.CONFIRM) { setupOpen = true }
                        OutlinedSheetButton(stringResource(R.string.sync_start_over), ButtonKind.DISCARD) { logOut() }
                    }
                }
            }
        }
    }

    if (confirmLogOut && service != null) SheetDialog(
        title = stringResource(R.string.sync_log_out_title, service.displayName),
        onDismiss = { confirmLogOut = false },
        text = stringResource(R.string.sync_log_out_text),
        foot = {
            ConfirmButtons(stringResource(R.string.sync_log_out), onCancel = { confirmLogOut = false }, kind = ButtonKind.DESTROY) {
                confirmLogOut = false
                logOut()
            }
        },
    )
}

private enum class SetupStep { SERVICE, NOTICE, SIGN_IN, FOLDER, OPTIONS }

/** Where setup picks up: the service, its sign-in and its folder are all kept, so leaving midway loses nothing. */
private fun resumeStep(service: CloudService?, account: String?, prefs: Preferences) = when {
    service == null -> SetupStep.SERVICE
    account == null -> if (service.setupNotice != null) SetupStep.NOTICE else SetupStep.SIGN_IN
    prefs.cloudFolders[service.id]?.id.isNullOrEmpty() -> SetupStep.FOLDER
    else -> SetupStep.OPTIONS
}

/** Setup as steps on the page: pick the service, read its notice if it has one, sign in, pick the folder, then when to sync. */
@Composable
private fun CloudSetupFlow(prefs: Preferences, account: String?, onUpdate: (Preferences) -> Unit, onSignedIn: () -> Unit, onDone: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val driveRoot = stringResource(R.string.sync_drive_root)
    val service = CloudServices.byId(prefs.cloudService)
    var step by rememberSaveable { mutableStateOf(resumeStep(service, account, prefs)) }
    var folderStack by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    val shown = if (service == null) SetupStep.SERVICE else step
    val stack = if (service != null && shown == SetupStep.FOLDER) folderStack.ifEmpty { listOf(service.rootFolderId(context) to driveRoot) } else folderStack

    Text(
        when (shown) {
            SetupStep.SERVICE -> stringResource(R.string.sync_setup_title)
            SetupStep.FOLDER -> stringResource(R.string.sync_choose_folder, service!!.displayName)
            SetupStep.OPTIONS -> stringResource(R.string.sync_when)
            else -> service!!.displayName
        },
        color = palette.text.toComposeColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium,
    )
    when (shown) {
        SetupStep.SERVICE -> {
            Text(stringResource(R.string.sync_new_warning), color = WarningColor, fontSize = 12.sp)
            CloudServices.all.forEach { s ->
                DialogChoice(s.displayName) {
                    onUpdate(prefs.copy(cloudService = s.id))
                    step = resumeStep(s, s.account(context), prefs)
                }
            }
        }
        SetupStep.NOTICE -> {
            Text(stringResource(service!!.setupNotice!!), color = WarningColor, fontSize = 13.sp)
            DialogButtons {
                DialogButton(stringResource(R.string.back)) { step = SetupStep.SERVICE }
                DialogButton(stringResource(R.string.onboarding_continue), ButtonKind.CONFIRM) { step = SetupStep.SIGN_IN }
            }
        }
        SetupStep.SIGN_IN -> ServiceSignIn(
            service!!,
            onBack = { step = if (service.setupNotice != null) SetupStep.NOTICE else SetupStep.SERVICE },
            onSignedIn = {
                onSignedIn()
                step = resumeStep(service, service.account(context), prefs)
            },
        )
        SetupStep.FOLDER -> {
            FolderBrowser(service!!, stack) { folderStack = it }
            DialogButtons {
                DialogButton(stringResource(R.string.sync_use_this_folder), ButtonKind.CONFIRM) {
                    pickFolder(context, service, prefs, onUpdate, stack.last().first, folderPath(stack, driveRoot))
                    step = SetupStep.OPTIONS
                }
            }
        }
        SetupStep.OPTIONS -> {
            SyncOptions(service!!, prefs, onUpdate)
            DialogButtons {
                DialogButton(stringResource(R.string.back)) { step = SetupStep.FOLDER }
                DialogButton(stringResource(R.string.done), ButtonKind.CONFIRM, onClick = onDone)
            }
        }
    }
}

/** Each service signs in its own way, so this is the one place that knows the concrete services. */
@Composable
private fun ServiceSignIn(service: CloudService, onBack: () -> Unit, onSignedIn: () -> Unit) {
    when (service) {
        FilenService -> FilenSignIn(onBack, onSignedIn)
        NextcloudService -> NextcloudSignIn(onBack, onSignedIn)
        DropboxService -> DropboxSignIn(onBack, onSignedIn)
        else -> FlavorSignIn(service, onBack, onSignedIn)
    }
}

/** The end of a sign-in form: its error, a bar while it works, then Back beside Sign in. */
@Composable
internal fun SignInFoot(error: String?, busy: Boolean, enabled: Boolean, onBack: () -> Unit, afterField: Boolean = false, onSignIn: () -> Unit) {
    val palette = LocalPalette.current
    // Stands in for the label a next field would have, so the gap to the buttons matches the gap between fields.
    if (afterField) Text(" ", fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp).alpha(0f))
    error?.let { Text(it, color = palette.danger.toComposeColor(), fontSize = 12.sp) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent.toComposeColor(), trackColor = palette.border.toComposeColor())
    DialogButtons {
        DialogButton(stringResource(R.string.back), onClick = onBack)
        DialogButton(stringResource(R.string.sync_sign_in), ButtonKind.CONFIRM, enabled && !busy, onSignIn)
    }
}

@Composable
private fun DropboxSignIn(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // Saved so the code still matches after the app is recreated while the user is in the browser.
    val verifier = rememberSaveable { DropboxApi.newVerifier() }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Text(stringResource(R.string.sync_dropbox_hint), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
    OutlinedSheetButton(stringResource(R.string.sync_dropbox_open)) {
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, DropboxApi.authorizeUrl(verifier).toUri())) }
    }
    DialogField(code, { code = it }, label = stringResource(R.string.sync_dropbox_code))
    SignInFoot(error, busy, enabled = code.isNotBlank(), onBack = onBack, afterField = true) {
        error = null
        busy = true
        scope.launch {
            val result = DropboxService.signIn(context, code, verifier)
            busy = false
            result.fold({ onSignedIn() }, { error = it.message ?: resources.getString(R.string.sync_sign_in_failed) })
        }
    }
}

@Composable
private fun NextcloudSignIn(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var httpsOnly by remember { mutableStateOf(true) }
    var confirmHttp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    DialogField(server, { server = it }, label = stringResource(R.string.sync_server_address), keyboard = KeyboardType.Uri)
    DialogField(user, { user = it }, label = stringResource(R.string.sync_user_name))
    DialogField(password, { password = it }, label = stringResource(R.string.sync_app_password), keyboard = KeyboardType.Password, mask = true)
    Text(
        stringResource(R.string.sync_nextcloud_app_password_hint),
        color = palette.textDim.toComposeColor(), fontSize = 12.sp,
    )
    PanelToggle(stringResource(R.string.sync_https_only), httpsOnly) { if (it) httpsOnly = true else confirmHttp = true }
    SignInFoot(error, busy, enabled = server.isNotBlank() && user.isNotBlank() && password.isNotBlank(), onBack = onBack) {
        error = null
        busy = true
        scope.launch {
            val result = NextcloudService.signIn(context, server, user, password, httpsOnly)
            busy = false
            result.fold({ onSignedIn() }, { error = it.message ?: resources.getString(R.string.sync_sign_in_failed) })
        }
    }

    if (confirmHttp) SheetDialog(
        title = stringResource(R.string.sync_https_off_title),
        onDismiss = { confirmHttp = false },
        text = stringResource(R.string.sync_https_off_text),
        foot = {
            DialogButtons {
                DialogButton(stringResource(R.string.sync_turn_off)) { httpsOnly = false; confirmHttp = false }
                DialogButton(stringResource(R.string.sync_turn_back_on), ButtonKind.CONFIRM) { confirmHttp = false }
            }
        },
    )
}

@Composable
private fun FilenSignIn(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var twoFactor by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    DialogField(email, { email = it }, label = stringResource(R.string.sync_email), keyboard = KeyboardType.Email)
    DialogField(password, { password = it }, label = stringResource(R.string.sync_password), keyboard = KeyboardType.Password, mask = true)
    DialogField(twoFactor, { twoFactor = it }, label = stringResource(R.string.sync_two_factor_code), keyboard = KeyboardType.Number)
    SignInFoot(error, busy, enabled = email.isNotBlank() && password.isNotBlank(), onBack = onBack, afterField = true) {
        error = null
        busy = true
        scope.launch {
            val result = FilenService.signIn(context, email, password, twoFactor)
            busy = false
            result.fold({ onSignedIn() }, { error = it.message ?: resources.getString(R.string.sync_sign_in_failed) })
        }
    }
}

@Composable
private fun SignedIn(
    service: CloudService,
    account: String,
    prefs: Preferences,
    status: SyncManager.Status,
    onUpdate: (Preferences) -> Unit,
    onOpenLog: (() -> Unit)?,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPicker by remember { mutableStateOf(false) }
    val folder = prefs.cloudFolders[service.id]

    Text(stringResource(R.string.sync_signed_in_as, account), color = palette.text.toComposeColor(), fontSize = 13.sp)

    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val statusLine = buildString {
                if (status.lastSyncMs > 0) append(stringResource(R.string.sync_last, SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(status.lastSyncMs))))
                if (status.message.isNotEmpty()) {
                    if (isNotEmpty()) append("  -  ")
                    append(status.message)
                }
            }
            Text(statusLine.ifEmpty { stringResource(R.string.sync_nothing_yet) }, color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            if (status.running) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (status.total > 0) {
                        LinearProgressIndicator(
                            progress = { status.done.toFloat() / status.total },
                            modifier = Modifier.weight(1f),
                            color = palette.accent.toComposeColor(), trackColor = palette.border.toComposeColor(),
                        )
                        Text("${status.done}/${status.total}", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                    } else {
                        // Both sides are still being listed, so the total is not known yet.
                        LinearProgressIndicator(modifier = Modifier.weight(1f), color = palette.accent.toComposeColor(), trackColor = palette.border.toComposeColor())
                        Text(stringResource(R.string.sync_listing_files), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedSheetButton(
                    stringResource(R.string.sync_now),
                    ButtonKind.CONFIRM,
                    enabled = !status.running && prefs.syncDirection != "off",
                ) { scope.launch { SyncManager.syncNow(context) } }
                onOpenLog?.let { OutlinedSheetButton(stringResource(R.string.sync_log), onClick = it) }
            }
        }
    }

    if (prefs.syncIntervalMinutes > 0 && !rememberBatteryUnrestricted()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.sync_battery_restricted),
                color = WarningColor, fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            OutlinedSheetButton(stringResource(R.string.battery_allow)) { BatteryRestriction.requestLift(context) }
        }
    }

    PanelCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SyncLabel(stringResource(R.string.sync_backup_folder))
                Text(folder?.name.orEmpty(), color = palette.text.toComposeColor(), fontSize = 13.sp)
            }
            OutlinedSheetButton(stringResource(R.string.sync_choose)) { showPicker = true }
        }
    }

    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { SyncOptions(service, prefs, onUpdate) }
    }

    if (showPicker) {
        FolderPicker(
            service = service,
            onDismiss = { showPicker = false },
            onSelected = { id, path ->
                showPicker = false
                pickFolder(context, service, prefs, onUpdate, id, path)
            },
        )
    }
}

/** When and how to sync, shared by the page and the last setup step. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncOptions(service: CloudService, prefs: Preferences, onUpdate: (Preferences) -> Unit) {
    val context = LocalContext.current
    PanelCheck(stringResource(R.string.sync_wifi_only), prefs.syncWifiOnly) { onUpdate(prefs.copy(syncWifiOnly = it)) }
    PanelCheck(stringResource(R.string.sync_keep_screen_on), prefs.syncKeepScreenOn) { onUpdate(prefs.copy(syncKeepScreenOn = it)) }

    SyncLabel(stringResource(R.string.sync_when))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CheckChip(stringResource(R.string.sync_on_note_close), prefs.syncOnNoteExit) { onUpdate(prefs.copy(syncOnNoteExit = !prefs.syncOnNoteExit)) }
        CheckChip(stringResource(R.string.sync_on_app_open), prefs.syncOnAppOpen) { onUpdate(prefs.copy(syncOnAppOpen = !prefs.syncOnAppOpen)) }
        CheckChip(stringResource(R.string.sync_on_app_close), prefs.syncOnAppClose) { onUpdate(prefs.copy(syncOnAppClose = !prefs.syncOnAppClose)) }
    }
    Text(stringResource(R.string.sync_many_options_warning), color = WarningColor, fontSize = 12.sp)

    SyncLabel(stringResource(R.string.sync_direction))
    OptionDropdown(syncDirections(service.displayName), prefs.syncDirection) { onUpdate(prefs.copy(syncDirection = it)) }

    SyncLabel(stringResource(R.string.sync_frequency))
    OptionDropdown(SYNC_INTERVALS.map { it.first.toString() to stringResource(it.second) }, prefs.syncIntervalMinutes.toString()) {
        val minutes = it.toInt()
        onUpdate(prefs.copy(syncIntervalMinutes = minutes))
        if (prefs.syncIntervalMinutes == 0 && minutes > 0 && !BatteryRestriction.lifted(context)) BatteryRestriction.requestLift(context)
    }
}

private fun pickFolder(context: Context, service: CloudService, prefs: Preferences, onUpdate: (Preferences) -> Unit, id: String, path: String) {
    onUpdate(prefs.copy(cloudFolders = prefs.cloudFolders + (service.id to CloudFolder(id, path))))
    // Picking the folder finishes the setup, so this is when automatic sync first needs the battery exemption.
    if (prefs.syncIntervalMinutes > 0 && !BatteryRestriction.lifted(context)) BatteryRestriction.requestLift(context)
}


private class SyncRun(val header: String, val details: List<String>, val result: String?)

/** Groups the log into runs, newest first: a run starts at an unindented line, its indented lines follow and end in OK or FAILED. */
private fun syncRuns(lines: List<String>): List<SyncRun> {
    val runs = mutableListOf<Pair<String, MutableList<String>>>()
    lines.forEach { line ->
        if (!line.startsWith(" ") || runs.isEmpty()) runs.add(line to mutableListOf()) else runs.last().second.add(line.trim())
    }
    return runs.map { (header, body) ->
        val result = body.lastOrNull()?.takeIf { it.startsWith("OK") || it.startsWith("FAILED") }
        SyncRun(header, if (result != null) body.dropLast(1) else body, result)
    }.asReversed()
}

@Composable
private fun syncLineColor(line: String) = when {
    line.startsWith("FAILED") || line.startsWith("Error") -> com.xnotes.core.model.Rgba(255, 92, 92, 255).toComposeColor()
    line.startsWith("Conflict") || line.startsWith("Skipped") -> WarningColor
    line.startsWith("OK") -> LocalPalette.current.accent.toComposeColor()
    else -> LocalPalette.current.textDim.toComposeColor()
}

/** The last sync runs as a page, one row per run that opens to show what it changed. */
@Composable
fun SyncLogPage(onBack: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var lines by remember { mutableStateOf<List<String>?>(null) }
    // Read off the main thread, and again whenever a running sync adds to it.
    LaunchedEffect(Unit) {
        var seen = -1L
        while (true) {
            val modified = SyncLog.lastModified(context)
            if (modified != seen) {
                seen = modified
                lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SyncLog.read(context) }
            }
            kotlinx.coroutines.delay(1_000)
        }
    }
    val runs = remember(lines) { syncRuns(lines.orEmpty()) }
    var open by remember { mutableStateOf(emptySet<String>()) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(XnotesIcons.prev, stringResource(R.string.link_back), tint = palette.text.toComposeColor(), modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.sync_log), color = palette.text.toComposeColor(), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            if (runs.isNotEmpty()) SheetButton(stringResource(R.string.clear), kind = ButtonKind.DISCARD) { SyncLog.clear(context); lines = emptyList() }
        }
        if (lines != null && runs.isEmpty()) {
            Text(stringResource(R.string.sync_nothing_yet), color = palette.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            items(runs) { run ->
                val expanded = run.header in open
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = run.details.isNotEmpty()) { open = if (expanded) open - run.header else open + run.header }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(run.header, color = palette.text.toComposeColor(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(run.result ?: stringResource(R.string.sync_running), color = syncLineColor(run.result ?: ""), fontSize = 12.sp)
                        }
                        if (run.details.isNotEmpty()) {
                            Text("${run.details.size}", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
                            Icon(
                                if (expanded) XnotesIcons.chevronUp else XnotesIcons.chevronDown, stringResource(if (expanded) R.string.sync_hide_details else R.string.sync_show_details),
                                tint = palette.textDim.toComposeColor(), modifier = Modifier.padding(start = 4.dp).size(18.dp),
                            )
                        }
                    }
                    if (expanded) {
                        Column(Modifier.padding(top = 6.dp)) {
                            run.details.forEach { line ->
                                Text(line, color = syncLineColor(line), fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun folderPath(stack: List<Pair<String, String>>, rootLabel: String) =
    if (stack.size == 1) rootLabel else stack.drop(1).joinToString("/") { it.second }

@Composable
private fun FolderPicker(service: CloudService, onDismiss: () -> Unit, onSelected: (String, String) -> Unit) {
    val context = LocalContext.current
    val driveRoot = stringResource(R.string.sync_drive_root)
    var stack by remember { mutableStateOf(listOf(service.rootFolderId(context) to driveRoot)) }
    SheetDialog(
        title = stringResource(R.string.sync_choose_folder, service.displayName),
        onDismiss = onDismiss,
        foot = { ConfirmButtons(stringResource(R.string.sync_use_this_folder), onCancel = onDismiss) { onSelected(stack.last().first, folderPath(stack, driveRoot)) } },
    ) { FolderBrowser(service, stack) { stack = it } }
}

/** The remote folders under the last of [stack], (folder id, name) pairs from the root down. */
@Composable
private fun FolderBrowser(service: CloudService, stack: List<Pair<String, String>>, onStack: (List<Pair<String, String>>) -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val driveRoot = stringResource(R.string.sync_drive_root)
    var folders by remember { mutableStateOf<List<CloudStorage.RemoteFolder>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolder by remember { mutableStateOf("") }
    var reloadKey by remember { mutableStateOf(0) }
    val current = stack.last()

    LaunchedEffect(current.first, reloadKey) {
        loading = true
        error = null
        SyncManager.listFolders(context, service, current.first).fold(
            { folders = it.sortedWith(compareBy(naturalOrder) { f -> f.name }); loading = false },
            { error = it.message; loading = false },
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stack.size > 1) SheetButton(stringResource(R.string.sync_folder_up)) { onStack(stack.dropLast(1)) }
        Text(folderPath(stack, driveRoot), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
    }
    Box(Modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.medium).background(panelColors().card)) {
        when {
            loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = palette.accent.toComposeColor(), strokeWidth = 2.dp)
            error != null -> Text(error!!, color = palette.danger.toComposeColor(), fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(16.dp))
            folders.isEmpty() -> Text(stringResource(R.string.sync_no_subfolders), color = palette.textDim.toComposeColor(), fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                folders.forEach { folder ->
                    Text(
                        folder.name, color = palette.text.toComposeColor(), fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onStack(stack + (folder.id to folder.name)) }
                            .padding(vertical = 12.dp, horizontal = 16.dp),
                    )
                }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            DialogField(newFolder, { newFolder = it }, placeholder = stringResource(R.string.sync_new_folder_name))
        }
        SheetButton(stringResource(R.string.create), enabled = newFolder.isNotBlank()) {
            val name = newFolder.trim()
            newFolder = ""
            scope.launch {
                SyncManager.createFolder(context, service, current.first, name).onSuccess { reloadKey++ }
            }
        }
    }
}

@Composable
private fun SyncLabel(text: String) {
    val palette = LocalPalette.current
    Text(text, color = palette.accent.toComposeColor(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
}
