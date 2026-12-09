package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.lock.LockPolicyMode
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Preferences pane section for configuring Common/Custom locks, Master recovery, Biometrics, and timing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SecuritySection(editor: Editor) {
    val palette = LocalPalette.current
    val locks = editor.locks
    val host = LocalLockHost.current ?: return
    val cfg = locks.config
    val relockedMsg = stringResource(R.string.lock_all_relocked)

    if (locks.isCorrupt) {
        Text(stringResource(R.string.lock_store_corrupt_err), color = palette.danger.toComposeColor(), fontSize = 13.sp)
        return
    }

    Text(stringResource(R.string.lock_setup_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)

    if (!cfg.isConfigured) {
        TextButton(onClick = { host.openInitialSetup() }) {
            Text(stringResource(R.string.lock_setup), fontSize = 14.sp)
        }
        return
    }

    val modeCommonTitle = stringResource(R.string.lock_mode_common)
    val bioTitle = stringResource(R.string.lock_biometric)
    val relockTitle = stringResource(R.string.lock_relock_timing)
    val hideRecentsTitle = stringResource(R.string.lock_hide_recents)

    Text(stringResource(R.string.lock_locked_count, cfg.entries.size), color = palette.textDim.toComposeColor(), fontSize = 12.sp)

    Text(stringResource(R.string.lock_mode), color = palette.text.toComposeColor(), fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecurityChip(stringResource(R.string.lock_mode_common), cfg.mode == LockPolicyMode.COMMON_ONLY) {
            if (cfg.mode == LockPolicyMode.PER_ITEM_CUSTOM) {
                host.openVerifiedAction(modeCommonTitle) {
                    if (!locks.setMode(LockPolicyMode.COMMON_ONLY)) host.notifySaveFailed()
                }
            }
        }
        SecurityChip(stringResource(R.string.lock_mode_custom), cfg.mode == LockPolicyMode.PER_ITEM_CUSTOM) {
            if (cfg.mode != LockPolicyMode.PER_ITEM_CUSTOM) {
                if (!locks.setMode(LockPolicyMode.PER_ITEM_CUSTOM)) host.notifySaveFailed()
            }
        }
    }
    Text(
        stringResource(if (cfg.mode == LockPolicyMode.COMMON_ONLY) R.string.lock_mode_common_help else R.string.lock_mode_custom_help),
        color = palette.textDim.toComposeColor(),
        fontSize = 12.sp,
    )

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = { host.openChangeCommon() }) {
            Text(stringResource(R.string.lock_common_change), fontSize = 13.sp)
        }
        TextButton(onClick = {
            locks.lockAllNow()
            editor.say(relockedMsg)
        }) {
            Text(stringResource(R.string.lock_now), fontSize = 13.sp)
        }
    }

    Text(stringResource(R.string.lock_master_label), color = palette.text.toComposeColor(), fontSize = 13.sp)
    Text(
        stringResource(if (cfg.master != null) R.string.lock_master_configured else R.string.lock_master_not_set),
        color = palette.textDim.toComposeColor(),
        fontSize = 12.sp,
    )
    TextButton(onClick = { host.openConfigureMaster() }) {
        Text(stringResource(if (cfg.master != null) R.string.lock_master_change else R.string.lock_master_set), fontSize = 13.sp)
    }

    if (locks.biometricAvailable) {
        val toggleBio = { target: Boolean ->
            host.openVerifiedAction(bioTitle) {
                if (!locks.setBiometricEnabled(target)) host.notifySaveFailed()
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { toggleBio(!cfg.biometricEnabled) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = cfg.biometricEnabled, onCheckedChange = toggleBio)
            Text(stringResource(R.string.lock_biometric), color = palette.text.toComposeColor(), fontSize = 14.sp)
        }
    }

    Text(stringResource(R.string.lock_relock_timing), color = palette.text.toComposeColor(), fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            0 to R.string.lock_relock_immediate,
            60 to R.string.lock_relock_1m,
            300 to R.string.lock_relock_5m,
            -1 to R.string.lock_relock_manual,
        ).forEach { (sec, res) ->
            SecurityChip(stringResource(res), cfg.relockTimeoutSec == sec) {
                if (sec == cfg.relockTimeoutSec) return@SecurityChip
                val weakens = sec < 0 || (cfg.relockTimeoutSec >= 0 && sec > cfg.relockTimeoutSec)
                if (weakens) {
                    host.openVerifiedAction(relockTitle) {
                        if (!locks.setRelockTimeoutSec(sec)) host.notifySaveFailed()
                    }
                } else {
                    if (!locks.setRelockTimeoutSec(sec)) host.notifySaveFailed()
                }
            }
        }
    }

    val toggleRecents = { target: Boolean ->
        if (!target) {
            host.openVerifiedAction(hideRecentsTitle) {
                if (!locks.setHideInRecents(false)) host.notifySaveFailed()
            }
        } else {
            if (!locks.setHideInRecents(true)) host.notifySaveFailed()
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable { toggleRecents(!cfg.hideInRecents) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = cfg.hideInRecents, onCheckedChange = toggleRecents)
        Text(stringResource(R.string.lock_hide_recents), color = palette.text.toComposeColor(), fontSize = 14.sp)
    }

    TextButton(onClick = { host.openDisableAll() }) {
        Text(stringResource(R.string.lock_disable_all), color = palette.danger.toComposeColor(), fontSize = 13.sp)
    }
}

@Composable
private fun SecurityChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.selectionBackground.toComposeColor() else palette.surface.toComposeColor())
            .border(1.dp, (if (selected) palette.accent else palette.border).toComposeColor(), MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor(),
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}
