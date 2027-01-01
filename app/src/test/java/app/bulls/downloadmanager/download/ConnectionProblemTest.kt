package app.bulls.downloadmanager.download

import app.bulls.downloadmanager.data.Segment
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The errors come from real connections to a small server on this computer. */
class ConnectionProblemTest {
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()

    private object NoStore : SegmentStore {
        override suspend fun load(taskId: Long) = emptyList<Segment>()
        override suspend fun replace(taskId: Long, segments: List<Segment>) = Unit
        override suspend fun save(segments: List<Segment>) = Unit
    }

    /** What the download code reports when the server treats every connection like [answer]. */
    private fun errorFrom(answer: (Socket) -> Unit, ask: (String) -> Unit): IOException =
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                try {
                    while (true) server.accept().use(answer)
                } catch (_: IOException) {
                    // The test is over.
                }
            }
            try {
                ask("http://127.0.0.1:${server.localPort}/file.bin")
            } catch (e: IOException) {
                return e
            }
            fail("There was no error.")
            throw AssertionError()
        }

    private fun probe(address: String) {
        runBlocking { HttpEngine(client, NoStore).probe(HttpSource(address, emptyMap())) }
    }

    private fun Socket.reply(text: String) {
        getInputStream().read(ByteArray(8192))
        getOutputStream().apply { write(text.toByteArray()) }.flush()
    }

    @Test
    fun `a connection that is closed without an answer is a connection problem`() {
        val error = errorFrom({ it.getInputStream().read(ByteArray(8192)) }, ::probe)
        assertTrue("$error", isConnectionProblem(error))
    }

    @Test
    fun `a connection that is closed in the middle of the file is a connection problem`() {
        val error = errorFrom({ it.reply("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\nonly a little") }) { address ->
            client.newCall(Request.Builder().url(address).build()).execute().use { it.body.bytes() }
        }
        assertTrue("$error", isConnectionProblem(error))
    }

    @Test
    fun `a refusal by the site is not a connection problem`() {
        val error = errorFrom({ it.reply("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n") }, ::probe)
        assertFalse("$error", isConnectionProblem(error))
    }

    @Test
    fun `a full phone is not a connection problem`() {
        assertFalse(isConnectionProblem(IOException("Not enough free space on this phone.")))
    }
}
