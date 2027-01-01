package app.bulls.downloadmanager.extension

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AddOnPackageTest {
    private val keys: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val hash = MessageDigest.getInstance("SHA-256").digest(keys.public.encoded).copyOf(16)
    private val id = hash.joinToString("") { b -> "" + ('a' + (b.toInt() shr 4 and 15)) + ('a' + (b.toInt() and 15)) }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    private fun number(n: Int) = ByteArray(4) { (n shr 8 * it).toByte() }
    private fun field(number: Int, value: ByteArray): ByteArray = varint(number shl 3 or 2) + varint(value.size) + value
    private fun varint(n: Int): ByteArray = if (n < 128) byteArrayOf(n.toByte()) else byteArrayOf((n and 127 or 128).toByte()) + varint(n ushr 7)

    private fun crx(archive: ByteArray, signed: ByteArray = archive): ByteArray {
        val about = field(1, hash)
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(keys.private)
            update("CRX3 SignedData\u0000".toByteArray() + number(about.size) + about + signed)
        }.sign()
        val header = field(2, field(1, keys.public.encoded) + field(2, signature)) + field(10000, about)
        return "Cr24".toByteArray() + number(3) + number(header.size) + header + archive
    }

    @Test fun `opens a package that its author has signed`() {
        val files = AddOnPackage.open(crx(zip("manifest.json" to "{}", "js/a.js" to "go()")), id)
        assertEquals("go()", files.getValue("js/a.js").decodeToString())
    }

    @Test fun `a package that was changed on the way is refused`() {
        val changed = crx(zip("manifest.json" to "{ }"), signed = zip("manifest.json" to "{}"))
        assertThrows(IOException::class.java) { AddOnPackage.open(changed, id) }
    }

    @Test fun `a package of somebody else is refused`() {
        assertThrows(IOException::class.java) { AddOnPackage.open(crx(zip("manifest.json" to "{}")), "a".repeat(32)) }
        assertThrows(IOException::class.java) { AddOnPackage.open(zip("manifest.json" to "{}"), id) }
    }

    @Test fun `an add-on for Firefox is a plain archive`() =
        assertEquals(setOf("manifest.json"), AddOnPackage.open(zip("manifest.json" to "{}", "film.mp4" to "x"), null).keys)

    @Test fun `no archive at all is refused and does not crash`() {
        assertThrows(IOException::class.java) { AddOnPackage.open("<html>".toByteArray(), null) }
        assertThrows(IOException::class.java) { AddOnPackage.open("Cr24".toByteArray(), id) }
        assertThrows(IOException::class.java) { AddOnPackage.open("Cr24".toByteArray() + number(3) + number(-5) + ByteArray(50), id) }
    }
}
