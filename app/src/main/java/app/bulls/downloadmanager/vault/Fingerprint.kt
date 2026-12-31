package app.bulls.downloadmanager.vault

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi

/** Android's own fingerprint and face dialog. The app only learns yes or no, never the fingerprint itself. */
object Fingerprint {
    fun isAvailable(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            context.getSystemService(BiometricManager::class.java)
                ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
            @Suppress("DEPRECATION")
            context.getSystemService(BiometricManager::class.java)?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        else -> false
    }

    /** Shows the dialog. [onResult] is called only when the person was recognised. */
    fun ask(activity: Activity, onResult: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) show(activity, onResult)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun show(activity: Activity, onResult: () -> Unit) {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle("Open Private Vault")
            .setNegativeButton("Use PIN", activity.mainExecutor) { _, _ -> }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult()
        }
        builder.build().authenticate(CancellationSignal(), activity.mainExecutor, callback)
    }
}
