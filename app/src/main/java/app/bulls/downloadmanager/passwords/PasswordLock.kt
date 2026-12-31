package app.bulls.downloadmanager.passwords

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The door of the password manager. It closes by itself whenever the app leaves the screen. */
class PasswordLock {
    var isOpen by mutableStateOf(false)
        private set
    var isUnlocked by mutableStateOf(false)
        private set

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
        isUnlocked = false
    }

    fun lock() {
        isUnlocked = false
    }

    fun unlocked() {
        if (isOpen) isUnlocked = true
    }
}

/** Asks Android who is holding the phone: fingerprint, face, or the phone's own PIN, pattern or password. */
object DeviceOwner {
    enum class Way {
        /** One dialog for all of them. */
        DIALOG,

        /** Android's own page for the PIN, pattern or password. */
        PAGE,

        /** The phone has no screen lock at all. */
        NONE,
    }

    fun way(context: Context): Way {
        if (!context.getSystemService(KeyguardManager::class.java).isDeviceSecure) return Way.NONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val answer = context.getSystemService(BiometricManager::class.java)?.canAuthenticate(allowed())
            if (answer == BiometricManager.BIOMETRIC_SUCCESS) return Way.DIALOG
        }
        return Way.PAGE
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun allowed() = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /** [onResult] is called only when the person was recognised. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun ask(activity: Activity, onResult: () -> Unit) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult()
        }
        BiometricPrompt.Builder(activity)
            .setTitle("Open Password Manager")
            .setAllowedAuthenticators(allowed())
            .build()
            .authenticate(CancellationSignal(), activity.mainExecutor, callback)
    }

    /** For phones without that dialog. Null when there is no such page. */
    @Suppress("DEPRECATION")
    fun page(context: Context): Intent? =
        context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Open Password Manager", null)
}
