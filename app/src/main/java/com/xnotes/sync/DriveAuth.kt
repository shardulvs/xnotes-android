package com.xnotes.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.xnotes.BuildConfig
import com.xnotes.platform.JsonStore
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Who is syncing, and the hour-long permission to do it — the only file in the app that knows
 * Google Play services exists, so a build without it is a folder of sync code with one file
 * missing rather than a search through the editor.
 *
 * The two questions are asked by the two APIs that answer them, in that order and for a reason.
 * Credential Manager says **who**: the user picks an account, and the address is the one thing
 * about them this app keeps. `AuthorizationClient` then says **may it**, for
 * `drive.file` alone — the files this app creates, nothing else in the Drive, a scope Google
 * classes as non-sensitive — because an authorization answer carries a token and no identity
 * at all, and a sync that cannot name its account cannot tell one library's ledger from
 * another's. The account is named on every request after that, so a device signed into three
 * Google accounts syncs the one that was connected and not whichever the platform felt like.
 *
 * There is no server behind this app, so there is no refresh token and no client secret
 * anywhere near it: an access token is asked of Play services when a sync needs one, held in
 * memory for that sync, and written nowhere. Once granted, asking again is silent; where it is
 * not — the grant revoked, or expired while the OAuth project is still in Testing, which
 * Google does to a grant after seven days — the answer is [DriveAuthorization.NeedsConsent]
 * and the user is asked in the open, never worked around.
 */

const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

/** What asking for a token got. Consent is an answer, not an error, and is shown as one. */
sealed interface DriveAuthorization {
    /** An access token for about an hour. In memory, for one sync, and nowhere else. */
    data class Token(val token: String) : DriveAuthorization

    /** The user has to say yes first: [pendingIntent] is Google's own screen for asking. */
    data class NeedsConsent(val pendingIntent: PendingIntent) : DriveAuthorization

    data class Failed(val reason: String) : DriveAuthorization
}

/** The user closed the account picker. Not a failure, and nothing is shown for it. */
class DriveSignInCancelled : Exception()

/**
 * The account a sync was connected with, as much of it as is kept: the address, the Drive
 * folder, and the notes folder it was connected for. No token, no name, no picture — the
 * address is kept because the ledger is keyed by it and the settings screen should be able to
 * say whose Drive this is, and the rest was never asked for.
 *
 * [localRoot] is kept so that pointing the app at another notes folder does not quietly pour
 * that folder into this library's Drive folder. Another folder is another library, with its
 * own ledger; joining it to this Drive folder is a thing the user says out loud.
 */
data class DriveConnection(
    val account: String,
    val driveRootId: String,
    val driveRootName: String,
    val localRoot: String,
    /** Drive held more than one folder of this app's, and the oldest was taken. Said, not hidden. */
    val multipleRoots: Boolean = false,
    val lastSync: LastSync? = null,
)

/** The last sync that finished, in the counts the settings screen shows between syncs. */
data class LastSync(
    val at: Long,
    val uploaded: Int,
    val downloaded: Int,
    val conflicts: Int,
    val deferred: Int,
    val failures: Int,
) {
    constructor(report: SyncReport) : this(
        at = report.finishedAt,
        uploaded = report.uploaded,
        downloaded = report.downloaded,
        conflicts = report.conflicts.size,
        deferred = report.deferred.size,
        failures = report.failures.size,
    )
}

/**
 * The connection on disk, beside the ledgers under `filesDir/sync/` rather than in the app's
 * settings: it is this feature's own state, a settings backup carried to another device should
 * not carry an account with it, and upstream's settings file stays upstream's. Read forgivingly,
 * unlike a ledger — a connection that cannot be read is no connection, and connecting again
 * finds the same Drive folder by its property and the same ledger by its key.
 */
class DriveConnectionStore(syncDir: File) {

    private val store = JsonStore(File(syncDir, "connection.json"))
    private val file = File(syncDir, "connection.json")

    fun load(): DriveConnection? {
        val obj = store.read()
        val account = obj.optString("account").ifEmpty { return null }
        val rootId = obj.optString("drive_root_id").ifEmpty { return null }
        val localRoot = obj.optString("local_root").ifEmpty { return null }
        return DriveConnection(
            account = account,
            driveRootId = rootId,
            driveRootName = obj.optString("drive_root_name").ifEmpty { DRIVE_ROOT_NAME },
            localRoot = localRoot,
            multipleRoots = obj.optBoolean("multiple_roots", false),
            lastSync = obj.optJSONObject("last_sync")?.let { held ->
                LastSync(
                    at = held.optLong("at"),
                    uploaded = held.optInt("uploaded"),
                    downloaded = held.optInt("downloaded"),
                    conflicts = held.optInt("conflicts"),
                    deferred = held.optInt("deferred"),
                    failures = held.optInt("failures"),
                ).takeIf { it.at > 0L }
            },
        )
    }

    fun save(connection: DriveConnection) {
        val obj = JSONObject()
            .put("version", 1)
            .put("account", connection.account)
            .put("drive_root_id", connection.driveRootId)
            .put("drive_root_name", connection.driveRootName)
            .put("local_root", connection.localRoot)
            .put("multiple_roots", connection.multipleRoots)
        connection.lastSync?.let { held ->
            obj.put(
                "last_sync",
                JSONObject()
                    .put("at", held.at)
                    .put("uploaded", held.uploaded)
                    .put("downloaded", held.downloaded)
                    .put("conflicts", held.conflicts)
                    .put("deferred", held.deferred)
                    .put("failures", held.failures),
            )
        }
        store.write(obj)
    }

    /** Forgotten here. The ledgers stay: connecting the same account again should remember the library. */
    fun clear() {
        file.delete()
    }
}

/**
 * Play services, asked the few questions sync has. [context] is the activity's where a screen
 * may have to be shown — the account picker is one — and the application's will do for the
 * rest, which is why this is made where it is used rather than kept.
 */
class DriveAuth(private val context: Context) {

    /** Whether this device can do any of this at all. Without Play services the section says so and stops. */
    fun isAvailable(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /**
     * The account the user picks, by address. Every account on the device is offered rather
     * than only ones that have signed into this app before, because this is the explicit
     * Connect button and the first time there are no others. The ID token that comes back is
     * not kept, sent or looked at beyond the address inside it: there is no server to prove
     * anything to, and Drive's token is a separate question asked next.
     */
    suspend fun pickAccount(): String {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(BuildConfig.DRIVE_WEB_CLIENT_ID)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val answer = try {
            CredentialManager.create(context).getCredential(context, request)
        } catch (e: GetCredentialCancellationException) {
            throw DriveSignInCancelled()
        }
        val credential = answer.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw DriveException("Google answered with something that is not a Google account")
        }
        return GoogleIdTokenCredential.createFrom(credential.data).id // googleid 1.1.1: id is the account address
            ?: throw DriveException("Google did not give an address for that account")
    }

    /**
     * A token for [account], silent where the grant stands. Blocking, because a sync is: it is
     * called off the main thread, and again from inside one where Drive refused a token halfway
     * through a library. A minute is long enough for Play services to wake up and short enough
     * that a sync is not left hanging on it.
     */
    fun authorize(account: String): DriveAuthorization = try {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setAccount(Account(account, GOOGLE_ACCOUNT_TYPE))
            .build()
        val result = Tasks.await(Identity.getAuthorizationClient(context).authorize(request), 60, TimeUnit.SECONDS)
        val pending = result.pendingIntent
        val token = result.accessToken
        when {
            result.hasResolution() && pending != null -> DriveAuthorization.NeedsConsent(pending)
            token != null && token.isNotEmpty() -> DriveAuthorization.Token(token)
            else -> DriveAuthorization.Failed("Google gave neither a token nor a way to ask for one")
        }
    } catch (e: Exception) {
        DriveAuthorization.Failed(e.cause?.message ?: e.message ?: e.javaClass.simpleName)
    }

    /** The token out of Google's consent screen, or null where the user said no or backed out. */
    fun tokenFromConsent(data: Intent?): String? {
        if (data == null) return null
        return runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken
        }.getOrNull()?.ifEmpty { null }
    }

    /**
     * A fresh token in place of one Drive refused, or null where getting one needs the user.
     * The refused token is cleared from the platform's cache first, or the same one is handed
     * straight back and the sync fails twice for one reason.
     */
    fun reauthorize(account: String, stale: String): String? {
        runCatching {
            Tasks.await(
                Identity.getAuthorizationClient(context)
                    .clearToken(ClearTokenRequest.builder().setToken(stale).build()),
                30,
                TimeUnit.SECONDS,
            )
        }
        return (authorize(account) as? DriveAuthorization.Token)?.token
    }

    /**
     * The grant handed back and the account forgotten here, best effort in that order: what is
     * in Drive stays in Drive, restorable and readable by its owner, and connecting again asks
     * for consent again and finds the same folder. A revocation that would not go through —
     * no network, most likely — does not keep the user connected against their word; the grant
     * can also be taken back in their Google account, which the settings screen says.
     */
    suspend fun disconnect(account: String) {
        runCatching {
            Tasks.await(
                Identity.getAuthorizationClient(context).revokeAccess(
                    RevokeAccessRequest.builder()
                        .setAccount(Account(account, GOOGLE_ACCOUNT_TYPE))
                        .setScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                        .build(),
                ),
                30,
                TimeUnit.SECONDS,
            )
        }
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    private companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
