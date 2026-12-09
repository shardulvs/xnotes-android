package com.xnotes.platform

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Activity-scoped AndroidX BiometricPrompt holder that binds each authentication prompt to a
 * request token, cancels superseded prompts, and clears callbacks on completion or disposal.
 */
class ActivityBiometricPrompt(activity: FragmentActivity) {
    private data class Request(
        val token: Long,
        val onSuccess: () -> Unit,
        val onFallbackOrCancel: () -> Unit,
        val onError: (String) -> Unit,
    )

    private var nextToken = 0L
    private var activeRequest: Request? = null

    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val req = activeRequest ?: return
                activeRequest = null
                req.onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val req = activeRequest ?: return
                activeRequest = null
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                ) {
                    req.onFallbackOrCancel()
                } else {
                    req.onError(errString.toString())
                }
            }
        },
    )

    fun authenticate(
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onFallbackOrCancel: () -> Unit,
        onError: (String) -> Unit,
    ): Long {
        if (activeRequest != null) {
            activeRequest = null
            prompt.cancelAuthentication()
        }
        val token = ++nextToken
        activeRequest = Request(token, onSuccess, onFallbackOrCancel, onError)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(ALLOWED)
            .setNegativeButtonText(negativeButtonText)
            .build()
        prompt.authenticate(info)
        return token
    }

    fun cancel(token: Long? = null) {
        val current = activeRequest ?: return
        if (token != null && current.token != token) return
        activeRequest = null
        prompt.cancelAuthentication()
    }

    companion object {
        private const val ALLOWED = BIOMETRIC_STRONG or BIOMETRIC_WEAK

        fun isAvailable(context: Context): Boolean =
            runCatching { BiometricManager.from(context).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS }
                .getOrDefault(false)
    }
}
