package com.xnotes.sync.gdrive

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.xnotes.R
import com.xnotes.sync.CloudService
import com.xnotes.ui.ButtonKind
import com.xnotes.ui.ConfirmButtons
import com.xnotes.ui.SheetButton
import com.xnotes.ui.SheetDialog
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch

/** Sign-in for the services only this flavor has. */
@Composable
fun FlavorSignIn(service: CloudService, onSignedIn: () -> Unit) {
    if (service == GoogleDriveService) GoogleDriveSignIn(onSignedIn)
}

@Composable
private fun GoogleDriveSignIn(onSignedIn: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf(false) }

    fun finish(result: Result<AuthorizationResult>) {
        scope.launch {
            val done = result.fold({ GoogleDriveService.finishSignIn(context, it) }, { Result.failure(it) })
            busy = false
            done.fold({ onSignedIn() }, { error = it.message ?: resources.getString(R.string.sync_sign_in_failed) })
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        finish(runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(it.data) })
    }

    fun start() {
        error = null
        busy = true
        Identity.getAuthorizationClient(context).authorize(GoogleDriveService.request())
            .addOnSuccessListener { r ->
                val pending = r.pendingIntent
                if (r.hasResolution() && pending != null) consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                else finish(Result.success(r))
            }
            .addOnFailureListener { finish(Result.failure(it)) }
    }

    if (notice) SheetDialog(
        title = stringResource(R.string.sync_gdrive_notice_title),
        onDismiss = { notice = false },
        text = stringResource(R.string.sync_gdrive_notice),
        foot = { ConfirmButtons(stringResource(R.string.onboarding_continue), onCancel = { notice = false }) { notice = false; start() } },
    )

    Text(stringResource(R.string.sync_gdrive_hint), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    error?.let { Text(it, color = palette.accent.toComposeColor(), fontSize = 12.sp) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton(stringResource(R.string.sync_sign_in), kind = ButtonKind.CONFIRM, enabled = !busy) { notice = true }
        if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = palette.accent.toComposeColor(), strokeWidth = 2.dp)
    }
}
