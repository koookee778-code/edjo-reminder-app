package com.edjo.reminder

import android.content.Context
import androidx.biometric.BiometricManager

/**
 * Whether this phone can confirm a payment with a fingerprint right now.
 * False when there is no sensor or no fingerprint enrolled — the typed code is
 * the fallback in that case, so the app never depends on biometrics alone.
 */
object Biometrics {
    /** Test hook only: forces the answer without a real sensor. Null asks the phone. */
    var overrideForTests: Boolean? = null

    fun available(ctx: Context): Boolean = overrideForTests ?: runCatching {
        BiometricManager.from(ctx)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)
}
