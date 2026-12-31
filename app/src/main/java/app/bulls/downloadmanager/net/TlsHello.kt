package app.bulls.downloadmanager.net

import java.io.EOFException
import java.io.InputStream

/**
 * The first message of a secure connection names the site in plain text, and some networks block by reading it. The TLS
 * rules allow that message to be sent in two parts. Cutting it in the middle of the name keeps the name out of any one
 * part. Nothing is decrypted or changed: the server puts the parts together again.
 */
object TlsHello {
    private const val HANDSHAKE = 22
    private const val MAX_RECORD = 16_384
    private const val HEADER = 5

    /** Reads the first message from [input]. Returns what to send, in order. Anything unexpected is passed on as it is. */
    fun read(input: InputStream, host: String): List<ByteArray> {
        val header = ByteArray(HEADER)
        val got = input.readNBytesOrLess(header)
        if (got == 0) return emptyList()
        if (got < HEADER) return listOf(header.copyOf(got))
        val length = (header[3].toInt() and 0xFF shl 8) or (header[4].toInt() and 0xFF)
        if (header[0].toInt() != HANDSHAKE || length !in 2..MAX_RECORD) return listOf(header)
        val body = ByteArray(length)
        if (input.readNBytesOrLess(body) < length) throw EOFException()
        val name = host.toByteArray()
        val at = find(body, name)
        val cut = if (at >= 0) at + name.size / 2 else length / 2
        return listOf(record(header, body, 0, cut), record(header, body, cut, length))
    }

    private fun record(header: ByteArray, body: ByteArray, from: Int, to: Int): ByteArray {
        val size = to - from
        val result = header.copyOf(HEADER + size)
        result[3] = (size shr 8).toByte()
        result[4] = size.toByte()
        body.copyInto(result, HEADER, from, to)
        return result
    }

    private fun find(body: ByteArray, name: ByteArray): Int =
        if (name.size < 2) -1 else (0..body.size - name.size).firstOrNull { start -> name.indices.all { body[start + it] == name[it] } } ?: -1

    private fun InputStream.readNBytesOrLess(target: ByteArray): Int {
        var got = 0
        while (got < target.size) {
            val count = read(target, got, target.size - got)
            if (count < 0) break
            got += count
        }
        return got
    }
}
