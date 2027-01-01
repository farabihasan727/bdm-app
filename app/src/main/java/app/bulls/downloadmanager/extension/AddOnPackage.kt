package app.bulls.downloadmanager.extension

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipFile

/** Opens the file in which a store hands out an add-on. */
object AddOnPackage {
    private const val MARK = "Cr24"
    private const val START = 12
    private const val MOST = 40_000_000L
    private val WANTED = setOf("js", "mjs", "css", "json", "svg", "png", "gif", "webp", "jpg", "html", "txt", "woff2")

    /**
     * The files in it that can be of use. A package from Chrome or Edge has to be signed by [signer], the add-on's own id,
     * because Edge sends its packages over a line on which others could change them.
     */
    fun open(data: ByteArray, signer: String?): Map<String, ByteArray> {
        val isSigned = data.size > START && data.decodeToString(0, 4) == MARK
        if (!isSigned && signer != null) throw IOException("The store did not send an add-on. It may not be free, or not be offered any more.")
        return unzip(if (isSigned) archiveOf(data, signer) else data)
    }

    private fun archiveOf(data: ByteArray, signer: String?): ByteArray {
        val numbers = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val size = numbers.getInt(8)
        if (numbers.getInt(4) != 3 || size < 0 || size > data.size - START) throw IOException("This add-on is packed in a way that is not known here.")
        val archive = data.copyOfRange(START + size, data.size)
        if (signer != null && !isSignedBy(signer, fields(data.copyOfRange(START, START + size)), archive)) throw IOException("This add-on was changed on its way, so it is not safe to add it.")
        return archive
    }

    private fun isSignedBy(signer: String, header: List<Pair<Int, ByteArray>>, archive: ByteArray): Boolean {
        val about = header.firstOrNull { it.first == 10_000 }?.second ?: return false
        val id = fields(about).firstOrNull { it.first == 1 }?.second ?: return false
        if (nameOf(id) != signer) return false
        val signed = "CRX3 SignedData\u0000".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(about.size).array() + about
        return header.any { (kind, proof) ->
            val (family, way) = when (kind) {
                2 -> "RSA" to "SHA256withRSA"
                3 -> "EC" to "SHA256withECDSA"
                else -> return@any false
            }
            val parts = fields(proof)
            val key = parts.firstOrNull { it.first == 1 }?.second ?: return@any false
            val signature = parts.firstOrNull { it.first == 2 }?.second ?: return@any false
            // The id is made from the key, so only its owner can sign for it.
            if (!MessageDigest.getInstance("SHA-256").digest(key).copyOf(16).contentEquals(id)) return@any false
            try {
                Signature.getInstance(way).run {
                    initVerify(KeyFactory.getInstance(family).generatePublic(X509EncodedKeySpec(key)))
                    update(signed)
                    update(archive)
                    verify(signature)
                }
            } catch (_: GeneralSecurityException) {
                false
            }
        }
    }

    /** Chrome writes the id with the letters a to p. */
    private fun nameOf(id: ByteArray) = id.joinToString("") { "" + ('a' + (it.toInt() shr 4 and 15)) + ('a' + (it.toInt() and 15)) }

    /** The header is a list of numbered fields, each with its length. */
    private fun fields(data: ByteArray): List<Pair<Int, ByteArray>> = buildList {
        val input = ByteArrayInputStream(data)
        fun number(): Int {
            var value = 0
            for (shift in 0..28 step 7) {
                val byte = input.read()
                if (byte < 0) throw IOException("This add-on is damaged.")
                value = value or (byte and 127 shl shift)
                if (byte < 128) return value
            }
            throw IOException("This add-on is damaged.")
        }
        while (input.available() > 0) {
            val key = number()
            val size = number()
            if (key and 7 != 2 || size < 0 || size > input.available()) throw IOException("This add-on is damaged.")
            val value = ByteArray(size)
            input.read(value)
            add(key ushr 3 to value)
        }
    }

    private fun unzip(archive: ByteArray): Map<String, ByteArray> {
        val file = File.createTempFile("addon", ".zip")
        try {
            file.writeBytes(archive)
            ZipFile(file).use { zip ->
                var left = MOST
                return buildMap {
                    for (entry in zip.entries()) {
                        if (entry.isDirectory || entry.name.substringAfterLast('.').lowercase() !in WANTED) continue
                        // Counted while reading, because the size that the file gives for itself may be a lie.
                        val bytes = zip.getInputStream(entry).use { input ->
                            val all = java.io.ByteArrayOutputStream()
                            val piece = ByteArray(16_384)
                            while (true) {
                                val count = input.read(piece)
                                if (count < 0) break
                                left -= count
                                if (left < 0) throw IOException("This add-on is too big for a phone.")
                                all.write(piece, 0, count)
                            }
                            all.toByteArray()
                        }
                        put(entry.name, bytes)
                    }
                }
            }
        } catch (e: IllegalArgumentException) {
            throw IOException("This add-on is damaged.", e)
        } catch (e: java.util.zip.ZipException) {
            throw IOException("The store did not send an add-on.", e)
        } finally {
            file.delete()
        }
    }
}
