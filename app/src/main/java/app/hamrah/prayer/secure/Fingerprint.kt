// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.secure

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

enum class FingerState { READY, NOT_ENROLLED, NONE }

object Fingerprint {
    fun state(context: Context): FingerState = when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> FingerState.READY
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> FingerState.NOT_ENROLLED
        else -> FingerState.NONE
    }

    /**
     * Shows Android's prompt. Only [onSuccess] opens anything; a wrong finger, too many tries or
     * closing the prompt leave everything locked, and the PIN stays available.
     */
    fun ask(activity: FragmentActivity, title: String, usePin: String, cipher: Cipher, onSuccess: (Cipher) -> Unit) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                result.cryptoObject?.cipher?.let(onSuccess)
            }
        }
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(usePin)
                .setAllowedAuthenticators(BIOMETRIC_STRONG).build(),
            BiometricPrompt.CryptoObject(cipher),
        )
    }
}