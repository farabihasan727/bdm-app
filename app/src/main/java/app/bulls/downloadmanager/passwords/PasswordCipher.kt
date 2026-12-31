package app.bulls.downloadmanager.passwords

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM. Every password gets a new random IV, which the cipher makes itself. The name of the site is part of the
 * check, so an encrypted password that is moved to another site in the database cannot be opened there.
 */
class PasswordCipher(private val key: () -> SecretKey) {
    class Sealed(val text: String, val iv: String)

    fun seal(password: String, domain: String): Sealed {
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(domain.toByteArray())
        val text = cipher.doFinal(password.toByteArray())
        val encoder = Base64.getEncoder()
        return Sealed(encoder.encodeToString(text), encoder.encodeToString(cipher.iv))
    }

    /** Null when it cannot be opened, for example because the phone has lost the key. */
    fun open(login: SavedLogin): String? = try {
        val decoder = Base64.getDecoder()
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, decoder.decode(login.iv)))
        cipher.updateAAD(login.domain.toByteArray())
        cipher.doFinal(decoder.decode(login.encryptedPassword)).toString(Charsets.UTF_8)
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null // The phone's key storage does not answer.
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        private const val MODE = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val STORE = "AndroidKeyStore"
        private const val ALIAS = "bdm_passwords"

        /** The key is made inside the phone's own key storage and never leaves it. Not even this app can read it. */
        @Synchronized
        fun phoneKey(): SecretKey {
            val store = KeyStore.getInstance(STORE).apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }
    }
}
