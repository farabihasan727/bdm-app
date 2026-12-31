package app.bulls.downloadmanager.browser

import android.content.res.AssetManager
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The format of a packed script: one version byte, a 12-byte nonce, then the AES-GCM text with its check value.
 * The ProtectScripts task in app/build.gradle.kts writes it, so both must change together.
 */
object ProtectedFormat {
    private const val VERSION: Byte = 1
    private const val NONCE_BYTES = 12
    private const val HEADER_BYTES = 1 + NONCE_BYTES
    private const val TAG_BITS = 128

    fun open(name: String, data: ByteArray, secret: String): ByteArray {
        if (data.size <= HEADER_BYTES || data[0] != VERSION) throw IOException("The script $name has an unknown format.")
        val key = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, data, 1, NONCE_BYTES))
        // The name is part of the check, so one script cannot be put in the place of another.
        cipher.updateAAD(name.toByteArray())
        return try {
            cipher.doFinal(data, HEADER_BYTES, data.size - HEADER_BYTES)
        } catch (e: GeneralSecurityException) {
            throw IOException("The script $name was changed or is damaged.", e)
        }
    }
}

/** Reads the app's own scripts. They are packed in the APK, and opened and checked once. */
class ProtectedAssetLoader(private val assets: AssetManager, private val secret: String) {
    private val opened = ConcurrentHashMap<String, ByteArray>()

    /** [name] is the name of the file in app/src/main/scripts. */
    fun bytes(name: String): ByteArray = opened.getOrPut(name) {
        ProtectedFormat.open(name, assets.open(assetName(name)).use { it.readBytes() }, secret)
    }

    fun text(name: String): String = bytes(name).toString(Charsets.UTF_8)

    private fun assetName(name: String) = name.substringBeforeLast('.') + ".dat"
}
