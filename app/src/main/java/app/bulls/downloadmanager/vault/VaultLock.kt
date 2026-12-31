package app.bulls.downloadmanager.vault

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Turns a PIN into a value that cannot be read back. Only this value is ever stored. */
object PinHash {
    private const val ROUNDS = 150_000

    fun create(pin: String, rounds: Int = ROUNDS): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val encoder = Base64.getEncoder()
        return "$rounds:${encoder.encodeToString(salt)}:${encoder.encodeToString(derive(pin, salt, rounds))}"
    }

    fun matches(pin: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 3) return false
        val rounds = parts[0].toIntOrNull() ?: return false
        val salt = Base64.getDecoder().decode(parts[1])
        return MessageDigest.isEqual(derive(pin, salt, rounds), Base64.getDecoder().decode(parts[2]))
    }

    private fun derive(pin: String, salt: ByteArray, rounds: Int): ByteArray {
        val key = PBEKeySpec(pin.toCharArray(), salt, rounds, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).encoded
        } finally {
            key.clearPassword()
        }
    }
}

/** How long to wait after wrong PINs. Four tries are free, then the wait doubles up to 15 minutes. */
object WrongPinDelay {
    fun afterFailures(failures: Int): Long =
        if (failures < 5) 0 else (30_000L shl (failures - 5).coerceAtMost(10)).coerceAtMost(15 * 60_000L)
}

sealed interface PinResult {
    data object Correct : PinResult
    data object Wrong : PinResult
    data class Wait(val seconds: Long) : PinResult
}

/** The door of the Private Vault. It closes by itself whenever the app leaves the screen. */
class VaultLock(context: Context) {
    private val store = context.getSharedPreferences("vault_lock", Context.MODE_PRIVATE)

    /** True while the vault screen is on top. */
    var isOpen by mutableStateOf(false)
        private set
    var isUnlocked by mutableStateOf(false)
        private set
    var isSetUp by mutableStateOf(store.contains(PIN))
        private set
    var useFingerprint by mutableStateOf(store.getBoolean(FINGERPRINT, false))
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

    suspend fun setPin(pin: String) {
        val hash = withContext(Dispatchers.Default) { PinHash.create(pin) }
        store.edit().putString(PIN, hash).putInt(FAILURES, 0).putLong(WAIT_UNTIL, 0).apply()
        isSetUp = true
    }

    fun setFingerprint(enabled: Boolean) {
        store.edit().putBoolean(FINGERPRINT, enabled).apply()
        useFingerprint = enabled
    }

    suspend fun tryPin(pin: String): PinResult {
        val now = System.currentTimeMillis()
        // A clock that was turned back must not turn a short wait into years.
        val wait = (store.getLong(WAIT_UNTIL, 0) - now).coerceAtMost(15 * 60_000L)
        if (wait > 0) return PinResult.Wait(wait / 1000 + 1)
        val stored = store.getString(PIN, null) ?: return PinResult.Wrong
        if (withContext(Dispatchers.Default) { PinHash.matches(pin, stored) }) {
            unlocked()
            return PinResult.Correct
        }
        val failures = store.getInt(FAILURES, 0) + 1
        val delay = WrongPinDelay.afterFailures(failures)
        store.edit().putInt(FAILURES, failures).putLong(WAIT_UNTIL, if (delay > 0) now + delay else 0).apply()
        return if (delay > 0) PinResult.Wait(delay / 1000) else PinResult.Wrong
    }

    /** Called after the right PIN, or after Android itself has confirmed the fingerprint or face. */
    fun unlocked() {
        store.edit().putInt(FAILURES, 0).putLong(WAIT_UNTIL, 0).apply()
        isUnlocked = true
    }

    private companion object {
        const val PIN = "pin"
        const val FINGERPRINT = "fingerprint"
        const val FAILURES = "failures"
        const val WAIT_UNTIL = "wait_until"
    }
}
