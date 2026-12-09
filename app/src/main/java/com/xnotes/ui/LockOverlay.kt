package com.xnotes.ui

import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.xnotes.R
import com.xnotes.core.lock.LockCrypto
import com.xnotes.core.lock.LockKind
import com.xnotes.core.lock.LockMatchSource
import com.xnotes.core.lock.LockPolicyMode
import com.xnotes.core.lock.PatternCodec
import com.xnotes.core.lock.ResolvedLock
import com.xnotes.platform.ActivityBiometricPrompt
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** App-level CompositionLocal letting Explorer, Backstage, Tabs, and Settings trigger lock modals cleanly. */
val LocalLockHost = staticCompositionLocalOf<LockUiHost?> { null }

internal data class UnlockRequest(
    val uris: List<String>,
    val label: String,
    val resolved: ResolvedLock,
    val onUnlocked: () -> Unit,
)

internal sealed interface SetupModal {
    data class InitialSetup(val pendingLockUri: String? = null, val onComplete: (() -> Unit)? = null) : SetupModal
    data object ChangeCommon : SetupModal
    data object ConfigureMaster : SetupModal
    data class VerifyAction(val title: String, val action: () -> Unit) : SetupModal
    data class ItemOptions(val uri: String, val label: String, val onChanged: () -> Unit) : SetupModal
    data class SetCustomItem(val uri: String, val label: String, val onChanged: () -> Unit) : SetupModal
    data object DisableAll : SetupModal
}

@Stable
class LockUiHost(
    private val editor: Editor,
    private val locks: LockController,
    private val scope: CoroutineScope,
    private val notify: (String) -> Unit,
    private val invalidateThumb: (String) -> Unit,
    private val lockDoneString: String,
    private val corruptStoreString: String,
    private val saveFailedString: String,
    private val treeErrorString: String = corruptStoreString,
) {
    internal var pendingUnlock by mutableStateOf<UnlockRequest?>(null)
        private set
    internal var activeSetup by mutableStateOf<SetupModal?>(null)
        private set

    fun guard(uris: List<String>, label: String, onUnlocked: () -> Unit) {
        if (locks.isCorrupt) {
            notify(corruptStoreString)
            return
        }
        if (!locks.isConfigured) {
            onUnlocked()
            return
        }
        scope.launch {
            val next = locks.anyRequiredForResolved(uris)
            if (next == null) {
                onUnlocked()
            } else {
                pendingUnlock = UnlockRequest(uris, label, next.second) {
                    guard(uris, label, onUnlocked)
                }
            }
        }
    }

    fun guardFresh(uris: List<String>, label: String, onVerified: () -> Unit) {
        if (locks.isCorrupt) {
            notify(corruptStoreString)
            return
        }
        if (!locks.isConfigured) {
            onVerified()
            return
        }
        scope.launch {
            val next = locks.anyRequiredForResolved(uris, ignoreSession = true)
            if (next == null) {
                onVerified()
            } else {
                pendingUnlock = UnlockRequest(uris, label, next.second, onVerified)
            }
        }
    }

    fun guardTree(treeUri: String, entries: List<BrowseEntry>, label: String, onUnlocked: () -> Unit) {
        if (locks.isCorrupt) {
            notify(corruptStoreString)
            return
        }
        if (!locks.isConfigured) {
            onUnlocked()
            return
        }
        scope.launch {
            val allUris = withContext(Dispatchers.IO) { editor.collectTreeUris(treeUri, entries) }
            if (allUris == null) {
                notify(if (locks.isCorrupt) corruptStoreString else treeErrorString)
                return@launch
            }
            val next = locks.anyRequiredForResolved(allUris)
            if (next == null) {
                onUnlocked()
            } else {
                pendingUnlock = UnlockRequest(allUris, label, next.second) {
                    guardTree(treeUri, entries, label, onUnlocked)
                }
            }
        }
    }

    fun dismissUnlock() {
        pendingUnlock = null
    }

    fun dismissSetup() {
        activeSetup = null
    }

    fun openInitialSetup(onComplete: (() -> Unit)? = null) {
        if (locks.isCorrupt) { notify(corruptStoreString); return }
        activeSetup = SetupModal.InitialSetup(null, onComplete)
    }

    fun openChangeCommon() {
        if (locks.isCorrupt) { notify(corruptStoreString); return }
        activeSetup = SetupModal.ChangeCommon
    }

    fun openConfigureMaster() {
        if (locks.isCorrupt) { notify(corruptStoreString); return }
        activeSetup = SetupModal.ConfigureMaster
    }

    fun openVerifiedAction(title: String, action: () -> Unit) {
        if (locks.isCorrupt) { notify(corruptStoreString); return }
        activeSetup = SetupModal.VerifyAction(title, action)
    }

    fun openDisableAll() {
        activeSetup = SetupModal.DisableAll
    }

    fun openItemLockAction(uri: String, label: String, onChanged: () -> Unit) {
        if (locks.isCorrupt) {
            notify(corruptStoreString)
            return
        }
        if (!locks.isConfigured) {
            activeSetup = SetupModal.InitialSetup(uri) {
                invalidateThumb(uri)
                onChanged()
                notify(lockDoneString)
            }
            return
        }
        val directLocked = locks.isDirectProtected(uri)
        if (!directLocked) {
            if (locks.mode == LockPolicyMode.COMMON_ONLY) {
                // Default "common only" mode: locking immediately protects with Common Lock.
                pendingActionProtectCommon(uri, onChanged)
            } else {
                activeSetup = SetupModal.ItemOptions(uri, label, onChanged)
            }
        } else {
            // Removing or modifying a lock always requires fresh proof of ownership.
            guardFresh(listOf(uri), label) {
                if (locks.mode == LockPolicyMode.COMMON_ONLY) {
                    if (locks.unprotect(uri)) {
                        invalidateThumb(uri)
                        onChanged()
                    } else {
                        notify(saveFailedString)
                    }
                } else {
                    activeSetup = SetupModal.ItemOptions(uri, label, onChanged)
                }
            }
        }
    }

    fun openSetCustom(uri: String, label: String, onChanged: () -> Unit) {
        activeSetup = SetupModal.SetCustomItem(uri, label, onChanged)
    }

    internal var pendingCommonProtect by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set

    internal fun clearPendingCommonProtect() {
        pendingCommonProtect = null
    }

    private fun pendingActionProtectCommon(uri: String, onChanged: () -> Unit) {
        pendingCommonProtect = uri to {
            invalidateThumb(uri)
            onChanged()
        }
    }

    internal fun notifySaveFailed() = notify(saveFailedString)
}

@Composable
private fun SecureDialogEffect(enabled: Boolean) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    DisposableEffect(window, enabled) {
        if (window != null && enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Composes active lock modals, biometric auto-triggers, and the opaque active-document shield. */
@Composable
fun LockHostLayer(
    editor: Editor,
    host: LockUiHost,
    shieldUris: List<String>,
    shieldReq: ResolvedLock?,
    shieldBlocked: Boolean,
    biometricPrompt: ActivityBiometricPrompt?,
    onBackHomeFromShield: () -> Unit,
) {
    val locks = editor.locks
    val scope = rememberCoroutineScope()

    val pendingProtect = host.pendingCommonProtect
    LaunchedEffect(pendingProtect) {
        if (pendingProtect != null) {
            val saved = locks.protect(pendingProtect.first)
            host.clearPendingCommonProtect()
            if (saved) pendingProtect.second() else host.notifySaveFailed()
        }
    }

    if (locks.isCorrupt && shieldUris.isNotEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(LocalPalette.current.bg.toComposeColor())
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            SheetDialog(
                title = stringResource(R.string.lock_protected_desc),
                text = stringResource(R.string.lock_store_corrupt_err),
                onDismiss = onBackHomeFromShield,
                foot = { SheetButton(stringResource(R.string.lock_back_home), Modifier.fillMaxWidth(), onClick = onBackHomeFromShield) },
            )
        }
        return
    }

    // Active full-screen opaque shield: covers SplitHost whenever an open note/canvas/tab is locked.
    if (shieldReq != null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(LocalPalette.current.bg.toComposeColor())
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            UnlockCardContent(
                locks = locks,
                title = editor.shownName ?: stringResource(R.string.lock_protected_desc),
                resolved = shieldReq,
                biometricPrompt = biometricPrompt,
                allowDismiss = false,
                onDismissOrBackHome = onBackHomeFromShield,
                onSuccess = { /* lockVersion bump triggers recomposition and drops shield automatically */ },
            )
        }
        return
    }
    if (shieldBlocked && shieldUris.isNotEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(LocalPalette.current.bg.toComposeColor())
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial)
                    }
                },
        )
        return
    }

    // Dialog-based unlock prompt (Explorer taps, folders, Share, Export, Delete, Rename, Remove Lock).
    host.pendingUnlock?.let { req ->
        SheetDialog(
            title = stringResource(R.string.lock_unlock_title, req.label),
            onDismiss = host::dismissUnlock,
            width = 360.dp,
        ) {
            SecureDialogEffect(locks.hideInRecents)
            UnlockCardContent(
                locks = locks,
                title = req.label,
                resolved = req.resolved,
                biometricPrompt = biometricPrompt,
                allowDismiss = true,
                onDismissOrBackHome = host::dismissUnlock,
                onSuccess = {
                    val cb = req.onUnlocked
                    host.dismissUnlock()
                    cb()
                },
            )
        }
    }

    val modal = host.activeSetup
    if (modal != null) {
        key(modal) {
            when (modal) {
        is SetupModal.InitialSetup -> LockCredentialSetupDialog(
            title = stringResource(R.string.lock_setup),
            includeMasterOption = true,
            includeBiometricOption = locks.biometricAvailable,
            defaultBiometric = false,
            secureDialog = locks.hideInRecents,
            onDismiss = host::dismissSetup,
        ) { kind, secret, master, bio ->
            scope.launch {
                val ok = locks.setupInitial(kind, secret, master, bio) &&
                    (modal.pendingLockUri?.let { uri -> locks.protect(uri) } != false)
                host.dismissSetup()
                if (ok) modal.onComplete?.invoke() else host.notifySaveFailed()
            }
        }

        SetupModal.ChangeCommon -> VerifiedCredentialModal(
            locks = locks,
            title = stringResource(R.string.lock_common_change),
            biometricPrompt = biometricPrompt,
            onDismiss = host::dismissSetup,
        ) {
            LockCredentialSetupDialog(
                title = stringResource(R.string.lock_common_change),
                includeMasterOption = false,
                includeBiometricOption = false,
                defaultBiometric = false,
                secureDialog = locks.hideInRecents,
                onDismiss = host::dismissSetup,
            ) { kind, secret, _, _ ->
                scope.launch {
                    val ok = locks.changeCommon(kind, secret)
                    host.dismissSetup()
                    if (!ok) host.notifySaveFailed()
                }
            }
        }

        SetupModal.ConfigureMaster -> VerifiedCredentialModal(
            locks = locks,
            title = stringResource(if (locks.hasMasterPassword) R.string.lock_master_change else R.string.lock_master_set),
            biometricPrompt = biometricPrompt,
            onDismiss = host::dismissSetup,
        ) {
            MasterPasswordSetupDialog(
                title = stringResource(if (locks.hasMasterPassword) R.string.lock_master_change else R.string.lock_master_set),
                secureDialog = locks.hideInRecents,
                onDismiss = host::dismissSetup,
            ) { masterSecret ->
                scope.launch {
                    val ok = locks.setMasterPassword(masterSecret)
                    host.dismissSetup()
                    if (!ok) host.notifySaveFailed()
                }
            }
        }

        is SetupModal.VerifyAction -> VerifiedCredentialModal(
            locks = locks,
            title = modal.title,
            biometricPrompt = biometricPrompt,
            onDismiss = host::dismissSetup,
        ) {
            LaunchedEffect(modal) {
                modal.action()
                host.dismissSetup()
            }
        }

        is SetupModal.ItemOptions -> ItemLockOptionsDialog(
            uri = modal.uri,
            label = modal.label,
            locks = locks,
            onDismiss = host::dismissSetup,
            onUseCommon = {
                host.guardFresh(listOf(modal.uri), modal.label) {
                    scope.launch {
                        val ok = locks.protect(modal.uri, null, null)
                        host.dismissSetup()
                        if (ok) {
                            editor.invalidateThumb(modal.uri)
                            modal.onChanged()
                        } else {
                            host.notifySaveFailed()
                        }
                    }
                }
            },
            onSetCustom = {
                host.guardFresh(listOf(modal.uri), modal.label) {
                    host.openSetCustom(modal.uri, modal.label, modal.onChanged)
                }
            },
            onRemove = {
                host.guardFresh(listOf(modal.uri), modal.label) {
                    val ok = locks.unprotect(modal.uri)
                    host.dismissSetup()
                    if (ok) {
                        editor.invalidateThumb(modal.uri)
                        modal.onChanged()
                    } else {
                        host.notifySaveFailed()
                    }
                }
            },
        )

        is SetupModal.SetCustomItem -> LockCredentialSetupDialog(
            title = stringResource(R.string.lock_set_custom),
            includeMasterOption = false,
            includeBiometricOption = false,
            defaultBiometric = false,
            secureDialog = locks.hideInRecents,
            onDismiss = host::dismissSetup,
        ) { kind, secret, _, _ ->
            scope.launch {
                val ok = locks.protect(modal.uri, kind, secret)
                host.dismissSetup()
                if (ok) {
                    editor.invalidateThumb(modal.uri)
                    modal.onChanged()
                } else {
                    host.notifySaveFailed()
                }
            }
        }

        SetupModal.DisableAll -> VerifiedCredentialModal(
            locks = locks,
            title = stringResource(R.string.lock_disable_all),
            biometricPrompt = biometricPrompt,
            onDismiss = host::dismissSetup,
        ) {
            SheetDialog(
                title = stringResource(R.string.lock_disable_all),
                onDismiss = host::dismissSetup,
                text = stringResource(R.string.lock_disable_confirm),
                foot = {
                    ConfirmButtons(
                        confirm = stringResource(R.string.lock_disable_all),
                        onCancel = host::dismissSetup,
                        kind = ButtonKind.DESTROY,
                    ) {
                        val ok = locks.disableAllLocks()
                        host.dismissSetup()
                        if (!ok) host.notifySaveFailed()
                    }
                },
            ) {
                SecureDialogEffect(locks.hideInRecents)
            }
        }
            }
        }
    }
}

@Composable
private fun UnlockCardContent(
    locks: LockController,
    title: String,
    resolved: ResolvedLock,
    biometricPrompt: ActivityBiometricPrompt?,
    allowDismiss: Boolean,
    onDismissOrBackHome: () -> Unit,
    onSuccess: () -> Unit,
) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var usingMaster by remember(resolved) { mutableStateOf(false) }
    var password by remember(resolved, usingMaster) { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var error by remember(resolved, usingMaster) { mutableStateOf<String?>(null) }
    var verifiedMasterState by remember(resolved) { mutableStateOf<Pair<Long, com.xnotes.core.lock.LockConfig>?>(null) }
    var cooldownSec by remember(resolved) { mutableStateOf(locks.remainingCooldownSec()) }

    val wrongText = stringResource(R.string.lock_err_wrong)
    val wrongMasterText = stringResource(R.string.lock_err_wrong_master)
    val throttledFmt = stringResource(R.string.lock_err_throttled)
    val saveFailedText = stringResource(R.string.lock_save_failed_err)
    val bioSubtitle = stringResource(R.string.lock_biometric_subtitle, title)
    val bioTitle = stringResource(R.string.lock_unlock_title, title)
    val bioNeg = stringResource(if (resolved.effectiveDigest.kind == LockKind.PATTERN) R.string.lock_use_pattern else R.string.lock_use_password)

    LaunchedEffect(locks.version) {
        val state = verifiedMasterState
        if (state != null && (locks.currentEpoch() != state.first || locks.currentSnapshot() != state.second)) {
            verifiedMasterState = null
        }
    }

    var activeBioToken by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(biometricPrompt) {
        onDispose {
            activeBioToken?.let { biometricPrompt?.cancel(it) }
            activeBioToken = null
        }
    }

    fun launchBiometric() {
        val prompt = biometricPrompt ?: return
        if (!locks.biometricEnabled) return
        val capturedEpoch = locks.currentEpoch()
        val capturedConfig = locks.currentSnapshot()
        activeBioToken = prompt.authenticate(
            title = bioTitle,
            subtitle = bioSubtitle,
            negativeButtonText = bioNeg,
            onSuccess = {
                activeBioToken = null
                scope.launch {
                    if (locks.unlockViaBiometric(resolved, capturedEpoch, capturedConfig)) onSuccess()
                    else error = wrongText
                }
            },
            onFallbackOrCancel = { activeBioToken = null },
            onError = { msg ->
                activeBioToken = null
                error = msg
            },
        )
    }

    LaunchedEffect(resolved.protectedKey, locks.biometricEnabled, biometricPrompt) {
        if (locks.biometricEnabled && biometricPrompt != null) launchBiometric()
    }

    LaunchedEffect(cooldownSec) {
        if (cooldownSec > 0) {
            error = String.format(throttledFmt, cooldownSec)
            delay(1000L)
            cooldownSec = (cooldownSec - 1).coerceAtLeast(0)
            if (cooldownSec == 0) error = null
        }
    }

    fun handleOutcome(outcome: UnlockOutcome, masterAttempt: Boolean) {
        when (outcome) {
            UnlockOutcome.Success -> onSuccess()
            UnlockOutcome.Cancelled -> error = wrongText
            is UnlockOutcome.Failed -> error = outcome.message
            is UnlockOutcome.WrongSecret -> {
                if (outcome.cooldownMs > 0L) {
                    val secs = ((outcome.cooldownMs + 999L) / 1000L).toInt()
                    cooldownSec = secs
                    error = String.format(throttledFmt, secs)
                } else {
                    error = if (masterAttempt) wrongMasterText else wrongText
                }
            }
            is UnlockOutcome.Throttled -> {
                val secs = ((outcome.remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                cooldownSec = secs
                error = String.format(throttledFmt, secs)
            }
        }
    }

    fun submitSecret() {
        scope.launch {
            if (usingMaster) {
                val cfgSnap = locks.currentSnapshot()
                val res = locks.verifyMasterForUnlock(resolved, password)
                if (res.outcome == UnlockOutcome.Success) {
                    if (res.allowResetToCommon) verifiedMasterState = res.capturedEpoch to cfgSnap else onSuccess()
                } else {
                    handleOutcome(res.outcome, masterAttempt = true)
                }
            } else {
                handleOutcome(locks.attemptUnlock(resolved, password), masterAttempt = false)
            }
        }
    }

    Column(
        Modifier
            .widthIn(max = 360.dp)
            .clip(MaterialTheme.shapes.large)
            .background(panelColors().sheet)
            .border(1.dp, palette.border.toComposeColor(), MaterialTheme.shapes.large)
            .padding(16.dp)
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(XnotesIcons.lock, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.text.toComposeColor(), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = buildString {
                    append(stringResource(if (resolved.usesCommon) R.string.lock_common_badge else R.string.lock_custom_badge))
                    if (resolved.source == LockMatchSource.ANCESTOR_FOLDER) {
                        append(" · ")
                        append(stringResource(R.string.lock_folder_banner))
                    }
                }
                Text(subtitle, color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            }
        }

        val masterState = verifiedMasterState
        if (masterState != null) {
            Text(stringResource(R.string.lock_reset_after_master), color = palette.text.toComposeColor(), fontSize = 14.sp)
            if (error != null) Text(error!!, color = palette.danger.toComposeColor(), fontSize = 12.sp)
            DialogButtons {
                DialogButton(stringResource(R.string.lock_keep_and_open)) {
                    scope.launch {
                        if (locks.grantAfterVerify(resolved.protectedKey, masterState.first, masterState.second)) {
                            onSuccess()
                        } else {
                            verifiedMasterState = null
                            error = wrongText
                        }
                    }
                }
                DialogButton(stringResource(R.string.lock_reset_to_common), ButtonKind.CONFIRM) {
                    scope.launch {
                        if (locks.resetKeyToCommonAndUnlock(resolved.protectedKey, masterState.first, masterState.second)) {
                            onSuccess()
                        } else {
                            verifiedMasterState = null
                            error = saveFailedText
                        }
                    }
                }
            }
            return@Column
        }

        if (usingMaster || resolved.effectiveDigest.kind == LockKind.PASSWORD) {
            SecretField(
                value = password,
                onValueChange = { password = it; error = null },
                placeholder = stringResource(if (usingMaster) R.string.lock_master_enter else R.string.lock_enter_password),
                revealed = reveal,
                onToggleReveal = { reveal = !reveal },
                error = error,
                onDone = ::submitSecret,
            )
            DialogButtons {
                DialogButton(stringResource(if (allowDismiss) R.string.cancel else R.string.lock_back_home), onClick = onDismissOrBackHome)
                DialogButton(stringResource(R.string.open), ButtonKind.CONFIRM, enabled = cooldownSec == 0 && password.isNotEmpty(), onClick = ::submitSecret)
            }
        } else {
            val shortPatternMsg = stringResource(R.string.lock_err_short_pattern)
            Text(stringResource(R.string.lock_draw_pattern), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
            PatternPad(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                isError = error != null,
                enabled = cooldownSec == 0,
                onTooShort = { error = shortPatternMsg },
            ) { encoded ->
                if (encoded == null) {
                    error = null
                    return@PatternPad
                }
                scope.launch {
                    handleOutcome(locks.attemptUnlock(resolved, encoded), masterAttempt = false)
                }
            }
            if (error != null) {
                Text(error!!, color = palette.danger.toComposeColor(), fontSize = 12.sp)
            }
            SheetButton(stringResource(if (allowDismiss) R.string.cancel else R.string.lock_back_home), Modifier.fillMaxWidth(), onClick = onDismissOrBackHome)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (locks.biometricEnabled && biometricPrompt != null) {
                TextButton(onClick = ::launchBiometric) {
                    Icon(Icons.Rounded.Fingerprint, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.lock_use_fingerprint), fontSize = 12.sp)
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }
            if (locks.hasMasterPassword) {
                TextButton(onClick = { usingMaster = !usingMaster; error = null }) {
                    Text(
                        stringResource(
                            if (usingMaster) {
                                if (resolved.effectiveDigest.kind == LockKind.PATTERN) R.string.lock_use_pattern else R.string.lock_use_password
                            } else R.string.lock_forgot_master,
                        ),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun VerifiedCredentialModal(
    locks: LockController,
    title: String,
    biometricPrompt: ActivityBiometricPrompt?,
    onDismiss: () -> Unit,
    verifiedContent: @Composable () -> Unit,
) {
    var verifiedEpoch by remember { mutableStateOf<Pair<Long, com.xnotes.core.lock.LockConfig>?>(null) }
    val curEpoch = locks.currentEpoch()
    val curConfig = locks.config
    val verified = !locks.isConfigured || (verifiedEpoch?.let { it.first == curEpoch && it.second == curConfig } == true)
    if (verified) {
        verifiedContent()
        return
    }
    val scope = rememberCoroutineScope()
    val commonKind = locks.config.common?.kind ?: LockKind.PASSWORD
    var secret by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var usingMaster by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cooldownSec by remember { mutableStateOf(locks.remainingCooldownSec()) }
    val wrongText = stringResource(R.string.lock_err_wrong)
    val wrongMasterText = stringResource(R.string.lock_err_wrong_master)
    val throttledFmt = stringResource(R.string.lock_err_throttled)
    val shortPatternMsg = stringResource(R.string.lock_err_short_pattern)
    val bioNeg = stringResource(if (commonKind == LockKind.PATTERN) R.string.lock_use_pattern else R.string.lock_use_password)
    val bioSub = stringResource(R.string.lock_verify_current_detail)

    var activeBioToken by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(biometricPrompt) {
        onDispose {
            activeBioToken?.let { biometricPrompt?.cancel(it) }
            activeBioToken = null
        }
    }

    LaunchedEffect(cooldownSec) {
        if (cooldownSec > 0) {
            error = String.format(throttledFmt, cooldownSec)
            delay(1000L)
            cooldownSec = (cooldownSec - 1).coerceAtLeast(0)
            if (cooldownSec == 0) error = null
        }
    }

    fun handleVerify(outcome: UnlockOutcome) {
        when (outcome) {
            UnlockOutcome.Success -> verifiedEpoch = locks.currentEpoch() to locks.currentSnapshot()
            UnlockOutcome.Cancelled -> error = wrongText
            is UnlockOutcome.Failed -> error = outcome.message
            is UnlockOutcome.WrongSecret -> {
                if (outcome.cooldownMs > 0L) {
                    cooldownSec = ((outcome.cooldownMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                } else {
                    error = if (usingMaster) wrongMasterText else wrongText
                }
            }
            is UnlockOutcome.Throttled -> {
                cooldownSec = ((outcome.remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            }
        }
    }

    SheetDialog(
        title = title,
        text = stringResource(R.string.lock_verify_current_detail),
        onDismiss = onDismiss,
        foot = {
            if (usingMaster || commonKind == LockKind.PASSWORD) {
                ConfirmButtons(
                    confirm = stringResource(R.string.lock_continue),
                    onCancel = onDismiss,
                    enabled = cooldownSec == 0 && secret.isNotEmpty(),
                ) {
                    scope.launch {
                        val res = if (usingMaster) locks.attemptVerifyMaster(secret) else locks.attemptVerifyCommon(secret)
                        handleVerify(res)
                    }
                }
            } else {
                SheetButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss)
            }
        },
    ) {
        SecureDialogEffect(locks.hideInRecents)
        if (usingMaster || commonKind == LockKind.PASSWORD) {
            SecretField(
                value = secret,
                onValueChange = { secret = it; error = null },
                placeholder = stringResource(if (usingMaster) R.string.lock_master_enter else R.string.lock_enter_password),
                revealed = reveal,
                onToggleReveal = { reveal = !reveal },
                error = error,
                onDone = {
                    if (cooldownSec == 0) {
                        scope.launch {
                            val res = if (usingMaster) locks.attemptVerifyMaster(secret) else locks.attemptVerifyCommon(secret)
                            handleVerify(res)
                        }
                    }
                },
            )
        } else {
            PatternPad(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                isError = error != null,
                enabled = cooldownSec == 0,
                onTooShort = { error = shortPatternMsg },
            ) { encoded ->
                if (encoded == null) { error = null; return@PatternPad }
                scope.launch { handleVerify(locks.attemptVerifyCommon(encoded)) }
            }
            if (error != null) Text(error!!, color = LocalPalette.current.danger.toComposeColor(), fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (locks.biometricEnabled && biometricPrompt != null) {
                TextButton(onClick = {
                    val snapEpoch = locks.currentEpoch()
                    val snapCfg = locks.currentSnapshot()
                    activeBioToken = biometricPrompt.authenticate(
                        title = title,
                        subtitle = bioSub,
                        negativeButtonText = bioNeg,
                        onSuccess = {
                            activeBioToken = null
                            if (locks.currentEpoch() == snapEpoch && locks.currentSnapshot() == snapCfg) {
                                verifiedEpoch = snapEpoch to snapCfg
                            } else {
                                error = wrongText
                            }
                        },
                        onFallbackOrCancel = { activeBioToken = null },
                        onError = {
                            activeBioToken = null
                            error = it
                        },
                    )
                }) {
                    Icon(Icons.Rounded.Fingerprint, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.lock_use_fingerprint), fontSize = 12.sp)
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }
            if (locks.hasMasterPassword) {
                TextButton(onClick = { usingMaster = !usingMaster; secret = ""; error = null }) {
                    Text(
                        stringResource(
                            if (usingMaster) {
                                if (commonKind == LockKind.PATTERN) R.string.lock_use_pattern else R.string.lock_use_password
                            } else R.string.lock_forgot_master,
                        ),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun LockCredentialSetupDialog(
    title: String,
    includeMasterOption: Boolean,
    includeBiometricOption: Boolean,
    defaultBiometric: Boolean,
    secureDialog: Boolean,
    onDismiss: () -> Unit,
    onSave: (LockKind, String, String?, Boolean) -> Unit,
) {
    val palette = LocalPalette.current
    var kind by remember { mutableStateOf(LockKind.PASSWORD) }
    var pass1 by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var pattern1 by remember { mutableStateOf<String?>(null) }
    var pattern2 by remember { mutableStateOf<String?>(null) }
    var master1 by remember { mutableStateOf("") }
    var master2 by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf(defaultBiometric) }
    var reveal by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val shortPassErr = stringResource(R.string.lock_err_short_password)
    val shortPatternErr = stringResource(R.string.lock_err_short_pattern)
    val mismatchErr = stringResource(R.string.lock_err_mismatch)
    val patternMismatchErr = stringResource(R.string.lock_err_pattern_mismatch)

    fun validateAndSubmit() {
        val secret = when (kind) {
            LockKind.PASSWORD -> {
                if (!LockCrypto.isValidSecret(LockKind.PASSWORD, pass1)) { error = shortPassErr; return }
                if (pass1 != pass2) { error = mismatchErr; return }
                pass1
            }
            LockKind.PATTERN -> {
                val p1 = pattern1
                if (p1 == null || !LockCrypto.isValidSecret(LockKind.PATTERN, p1)) { error = shortPatternErr; return }
                if (p1 != pattern2) { error = patternMismatchErr; return }
                p1
            }
        }
        val masterOut = if (includeMasterOption && master1.isNotEmpty()) {
            if (!LockCrypto.isValidSecret(LockKind.PASSWORD, master1)) { error = shortPassErr; return }
            if (master1 != master2) { error = mismatchErr; return }
            master1
        } else null
        onSave(kind, secret, masterOut, bio)
    }

    SheetDialog(
        title = title,
        onDismiss = onDismiss,
        width = 380.dp,
        foot = { ConfirmButtons(stringResource(R.string.save), onDismiss, onConfirm = ::validateAndSubmit) },
    ) {
        SecureDialogEffect(secureDialog)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(LockKind.PASSWORD to R.string.lock_kind_password, LockKind.PATTERN to R.string.lock_kind_pattern).forEach { (k, res) ->
                val sel = kind == k
                Box(
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.small)
                        .background(if (sel) palette.selectionBackground.toComposeColor() else panelColors().card)
                        .border(1.dp, (if (sel) palette.accent else palette.border).toComposeColor(), MaterialTheme.shapes.small)
                        .clickable { kind = k; error = null }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(res),
                        color = if (sel) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (kind == LockKind.PASSWORD) {
            SecretField(pass1, { pass1 = it; error = null }, stringResource(R.string.lock_new_password), reveal, { reveal = !reveal })
            SecretField(pass2, { pass2 = it; error = null }, stringResource(R.string.lock_confirm_password), reveal, { reveal = !reveal }, onDone = ::validateAndSubmit)
        } else {
            val confirming = pattern1 != null
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (confirming) R.string.lock_confirm_pattern else R.string.lock_draw_pattern),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                )
                if (confirming) {
                    TextButton(onClick = { pattern1 = null; pattern2 = null; error = null }) {
                        Text(stringResource(R.string.lock_pattern_clear), fontSize = 12.sp)
                    }
                }
            }
            PatternPad(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp),
                isError = error != null,
                onTooShort = { error = shortPatternErr },
            ) { encoded ->
                if (encoded == null) return@PatternPad
                if (pattern1 == null) {
                    if (!LockCrypto.isValidSecret(LockKind.PATTERN, encoded)) {
                        error = shortPatternErr
                    } else {
                        pattern1 = encoded
                        error = null
                    }
                } else if (encoded == pattern1) {
                    pattern2 = encoded
                    error = null
                } else {
                    pattern2 = null
                    error = patternMismatchErr
                }
            }
        }

        if (includeMasterOption) {
            Text(stringResource(R.string.lock_master_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            SecretField(master1, { master1 = it; error = null }, stringResource(R.string.lock_master_optional), reveal, { reveal = !reveal })
            if (master1.isNotEmpty()) {
                SecretField(master2, { master2 = it; error = null }, stringResource(R.string.lock_master_confirm), reveal, { reveal = !reveal })
            }
        }

        if (includeBiometricOption) {
            Row(
                Modifier.fillMaxWidth().clickable { bio = !bio },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = bio, onCheckedChange = { bio = it })
                Text(stringResource(R.string.lock_biometric), color = palette.text.toComposeColor(), fontSize = 13.sp)
            }
        }

        if (error != null) {
            Text(error!!, color = palette.danger.toComposeColor(), fontSize = 12.sp)
        }
    }
}

@Composable
private fun MasterPasswordSetupDialog(
    title: String,
    secureDialog: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var m1 by remember { mutableStateOf("") }
    var m2 by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val shortErr = stringResource(R.string.lock_err_short_password)
    val mismatchErr = stringResource(R.string.lock_err_mismatch)

    fun submit() {
        if (!LockCrypto.isValidSecret(LockKind.PASSWORD, m1)) { error = shortErr; return }
        if (m1 != m2) { error = mismatchErr; return }
        onSave(m1)
    }

    SheetDialog(
        title = title,
        text = stringResource(R.string.lock_master_help),
        onDismiss = onDismiss,
        foot = { ConfirmButtons(stringResource(R.string.save), onDismiss, onConfirm = ::submit) },
    ) {
        SecureDialogEffect(secureDialog)
        SecretField(m1, { m1 = it; error = null }, stringResource(R.string.lock_new_password), reveal, { reveal = !reveal }, error = error)
        SecretField(m2, { m2 = it; error = null }, stringResource(R.string.lock_master_confirm), reveal, { reveal = !reveal }, onDone = ::submit)
    }
}

@Composable
private fun ItemLockOptionsDialog(
    uri: String,
    label: String,
    locks: LockController,
    onDismiss: () -> Unit,
    onUseCommon: () -> Unit,
    onSetCustom: () -> Unit,
    onRemove: () -> Unit,
) {
    val isLocked = locks.isDirectProtected(uri)
    SheetDialog(
        title = label,
        onDismiss = onDismiss,
        foot = { SheetButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss) },
    ) {
        SecureDialogEffect(locks.hideInRecents)
        DialogChoice(stringResource(R.string.lock_use_common), stringResource(R.string.lock_use_common_detail), onUseCommon)
        DialogChoice(stringResource(R.string.lock_set_custom), stringResource(R.string.lock_set_custom_detail), onSetCustom)
        if (isLocked) {
            DialogChoice(stringResource(R.string.lock_action_unlock), stringResource(R.string.lock_remove_detail), onRemove)
        }
    }
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    error: String? = null,
    onDone: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(panelColors().card)
                .then(if (error != null) Modifier.border(1.5.dp, palette.danger.toComposeColor(), shape) else Modifier)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = palette.textDim.toComposeColor(), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(color = palette.text.toComposeColor(), fontSize = 15.sp),
                    visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                    cursorBrush = SolidColor(palette.accent.toComposeColor()),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IconButton(onClick = onToggleReveal) {
                Icon(if (revealed) XnotesIcons.eyeOff else XnotesIcons.eye, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(18.dp))
            }
        }
        if (error != null) {
            Text(error, color = palette.danger.toComposeColor(), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

/**
 * 3x3 Android-style pattern input grid supporting finger and stylus dragging, automatic
 * midpoint node bridging, and live drag line preview.
 */
@Composable
internal fun PatternPad(
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    enabled: Boolean = true,
    onTooShort: (() -> Unit)? = null,
    onFinished: (String?) -> Unit,
) {
    val palette = LocalPalette.current
    val activeNodes = remember { mutableStateListOf<Int>() }
    var dragTip by remember { mutableStateOf<Offset?>(null) }

    val lineColor = if (isError) palette.danger.toComposeColor() else palette.accent.toComposeColor()
    val dotIdle = palette.textDim.toComposeColor().copy(alpha = 0.45f)
    val cardBg = panelColors().card

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun centerOf(node: Int, w: Float, h: Float): Offset {
                    val col = node % 3
                    val row = node / 3
                    return Offset(w * (0.2f + col * 0.3f), h * (0.2f + row * 0.3f))
                }
                fun hitNode(pos: Offset, w: Float, h: Float): Int? {
                    val radius = minOf(w, h) * 0.13f
                    for (i in 0..8) {
                        val c = centerOf(i, w, h)
                        if (hypot((pos.x - c.x).toDouble(), (pos.y - c.y).toDouble()) <= radius) return i
                    }
                    return null
                }
                fun addNodeWithMidpoint(hit: Int) {
                    val last = activeNodes.lastOrNull()
                    if (last != null && last != hit) {
                        val r0 = last / 3
                        val c0 = last % 3
                        val r1 = hit / 3
                        val c1 = hit % 3
                        if ((r0 + r1) % 2 == 0 && (c0 + c1) % 2 == 0) {
                            val mid = ((r0 + r1) / 2) * 3 + ((c0 + c1) / 2)
                            if (mid !in activeNodes) activeNodes.add(mid)
                        }
                    }
                    if (hit !in activeNodes) activeNodes.add(hit)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    activeNodes.clear()
                    onFinished(null)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    dragTip = down.position
                    hitNode(down.position, w, h)?.let(::addNodeWithMidpoint)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val change = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                        change.consume()
                        dragTip = change.position
                        hitNode(change.position, w, h)?.let(::addNodeWithMidpoint)
                        if (!change.pressed) break
                    }
                    dragTip = null
                    val encoded = PatternCodec.normalize(activeNodes.toList())
                    if (encoded != null) {
                        onFinished(encoded)
                    } else {
                        val hadNodes = activeNodes.isNotEmpty()
                        activeNodes.clear()
                        if (hadNodes) onTooShort?.invoke()
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        fun center(node: Int): Offset {
            val col = node % 3
            val row = node / 3
            return Offset(w * (0.2f + col * 0.3f), h * (0.2f + row * 0.3f))
        }
        val strokePx = minOf(w, h) * 0.025f
        val nodeRadius = minOf(w, h) * 0.036f
        val haloRadius = minOf(w, h) * 0.085f

        for (i in 0 until activeNodes.size - 1) {
            drawLine(
                color = lineColor,
                start = center(activeNodes[i]),
                end = center(activeNodes[i + 1]),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }
        val last = activeNodes.lastOrNull()
        val tip = dragTip
        if (last != null && tip != null) {
            drawLine(
                color = lineColor.copy(alpha = 0.6f),
                start = center(last),
                end = tip,
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }

        for (i in 0..8) {
            val c = center(i)
            val chosen = i in activeNodes
            if (chosen) {
                drawCircle(color = lineColor.copy(alpha = 0.2f), radius = haloRadius, center = c)
            }
            drawCircle(color = if (chosen) lineColor else dotIdle, radius = if (chosen) nodeRadius * 1.3f else nodeRadius, center = c)
        }
    }
}
