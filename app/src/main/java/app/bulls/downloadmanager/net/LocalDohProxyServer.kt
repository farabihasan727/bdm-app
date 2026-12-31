package app.bulls.downloadmanager.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Dns

/**
 * A small proxy inside the app. WebView and yt-dlp cannot use another DNS by themselves, so they ask this one to connect
 * and it looks the names up with [dns]. Secure pages pass through as closed bytes. Only this phone can reach it.
 */
class LocalDohProxyServer(private val dns: Dns, private val splitHello: () -> Boolean = { false }) : Closeable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val open = ConcurrentHashMap.newKeySet<Socket>()

    // Every connection waits in its own two threads, and a browser keeps many open. The normal limit of 64 is too low.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(256))
    val port: Int = server.localPort
    val openConnections: Int get() = open.size

    fun start() {
        scope.launch {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    if (!server.isClosed) delay(200) // For a moment there are too many open files.
                    continue
                }
                open += client
                scope.launch { serve(client) }
            }
        }
    }

    /** Frees the port and ends every connection. Threads that wait for data wake up because their socket is gone. */
    override fun close() {
        server.closeQuietly()
        open.forEach { it.closeQuietly() }
        open.clear()
        scope.cancel()
    }

    private suspend fun serve(client: Socket) {
        try {
            client.tcpNoDelay = true
            client.soTimeout = HEAD_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream(), BUFFER)
            val head = HttpHead.read(input) ?: return
            val words = head.first.split(' ')
            if (words.size != 3) return answer(client, "400 Bad Request")
            if (words[0].equals("CONNECT", ignoreCase = true)) tunnel(client, input, words[1]) else forward(client, input, head, words)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // One broken connection. The browser shows its own message or tries again.
        } finally {
            client.closeQuietly()
            open -= client
        }
    }

    private suspend fun tunnel(client: Socket, input: InputStream, target: String) {
        val (host, port) = hostAndPort(target, 443) ?: return answer(client, "400 Bad Request")
        withServer(client, host, port) { server ->
            client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
            val output = server.getOutputStream()
            // Each part has to leave the phone as a packet of its own.
            if (port == 443 && splitHello()) TlsHello.read(input, host).forEach { output.write(it) }
            val activity = Activity()
            coroutineScope {
                launch { pump(input, server, client, server, activity) }
                pump(server.getInputStream(), client, client, server, activity)
            }
        }
    }

    /** A page without https. Each connection carries one request, so an answer can never go to the wrong site. */
    private suspend fun forward(client: Socket, input: InputStream, head: HttpHead, words: List<String>) {
        val address = words[1]
        val isFull = address.startsWith("http://", ignoreCase = true)
        val place = if (isFull) address.substring(7).substringBefore('/').substringBefore('?') else head["Host"].orEmpty()
        val path = if (isFull) address.substring(7 + place.length).let { if (it.startsWith("/")) it else "/$it" } else address
        val (host, port) = hostAndPort(place.substringAfterLast('@'), 80) ?: return answer(client, "400 Bad Request")
        withServer(client, host, port) { server ->
            val output = server.getOutputStream()
            output.write(head.rewritten("${words[0]} $path ${words[2]}"))
            val activity = Activity()
            val length = head["Content-Length"]?.toLongOrNull() ?: 0
            val hasBody = length > 0 || head["Transfer-Encoding"] != null
            coroutineScope {
                if (hasBody) launch { pump(input, server, client, server, activity, if (length > 0) length else Long.MAX_VALUE) }
                val source = BufferedInputStream(server.getInputStream(), BUFFER)
                server.soTimeout = IDLE_CHECK_MS * 2
                var reply = HttpHead.read(source)
                // "100 Continue" comes before the real answer.
                while (reply != null && reply.first.split(' ').getOrNull(1)?.startsWith("1") == true) {
                    client.getOutputStream().write(reply.raw)
                    reply = HttpHead.read(source)
                }
                if (reply != null) {
                    client.getOutputStream().write(reply.rewritten(reply.first))
                    pump(source, client, client, server, activity)
                }
                // The answer is complete, so a request body that is still on its way is no longer needed.
                server.closeQuietly()
                client.closeQuietly()
            }
        }
    }

    private suspend fun withServer(client: Socket, host: String, port: Int, use: suspend (Socket) -> Unit) {
        val server = try {
            connect(host, port)
        } catch (_: UnknownHostException) {
            return answer(client, "502 Bad Gateway")
        } catch (_: IOException) {
            return answer(client, "504 Gateway Timeout")
        }
        try {
            use(server)
        } finally {
            server.closeQuietly()
            open -= server
        }
    }

    private fun connect(host: String, port: Int): Socket {
        var problem: IOException? = null
        for (address in dns.lookup(host).take(4)) {
            // A web page must not reach other apps on this phone through a name that points back to it.
            if (address.isLoopbackAddress || address.isAnyLocalAddress) throw UnknownHostException(host)
            val socket = Socket()
            open += socket
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
                return socket
            } catch (e: IOException) {
                socket.closeQuietly()
                open -= socket
                problem = e
            }
        }
        throw problem ?: UnknownHostException(host)
    }

    /** What both directions of one connection know about each other. */
    private class Activity {
        @Volatile
        var lastByte = now()

        /** One side has said goodbye. Some servers never answer that, so the wait gets short. */
        @Volatile
        var isHalfClosed = false

        fun isOver() = now() - lastByte > if (isHalfClosed) HALF_CLOSED_MS else IDLE_MS
    }

    /**
     * Copies one direction until it ends. When it ends in order, only the other side's input is closed, so an answer that
     * is still coming arrives. [activity] is shared: a long download is not idle just because nothing is sent.
     */
    private fun pump(from: InputStream, to: Socket, client: Socket, server: Socket, activity: Activity, limit: Long = Long.MAX_VALUE) {
        client.soTimeout = IDLE_CHECK_MS
        server.soTimeout = IDLE_CHECK_MS
        val buffer = ByteArray(BUFFER)
        var left = limit
        try {
            val output: OutputStream = to.getOutputStream()
            while (left > 0) {
                val count = try {
                    from.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                } catch (e: SocketTimeoutException) {
                    if (activity.isOver()) throw e
                    continue
                }
                if (count < 0) break
                output.write(buffer, 0, count)
                activity.lastByte = now()
                left -= count
            }
            if (left > 0) {
                activity.isHalfClosed = true
                to.shutdownOutput()
            }
        } catch (_: IOException) {
            // One side is gone, so the other has nobody to talk to.
            client.closeQuietly()
            server.closeQuietly()
        }
    }

    private fun answer(client: Socket, status: String) {
        val text = "HTTP/1.1 $status\r\nContent-Type: text/plain\r\nContent-Length: ${status.length}\r\nConnection: close\r\n\r\n$status"
        client.getOutputStream().write(text.toByteArray())
    }

    private fun Closeable.closeQuietly() = try {
        close()
    } catch (_: IOException) {
        // Already gone.
    }

    companion object {
        private const val BUFFER = 32 * 1024
        private const val HEAD_TIMEOUT_MS = 60_000
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val IDLE_CHECK_MS = 30_000
        private const val IDLE_MS = 4 * 60_000L
        private const val HALF_CLOSED_MS = 20_000L

        private fun now() = System.nanoTime() / 1_000_000

        /** Reads site.com, site.com:8080 and [::1]:443. */
        fun hostAndPort(text: String, normal: Int): Pair<String, Int>? {
            val host = if (text.startsWith("[")) text.substring(1).substringBefore(']') else text.substringBeforeLast(':')
            val rest = if (text.startsWith("[")) text.substringAfter(']', "").removePrefix(":") else text.substringAfterLast(':', "")
            val port = if (rest.isEmpty()) normal else rest.toIntOrNull() ?: return null
            return if (host.isEmpty() || port !in 1..65535) null else host to port
        }
    }
}

/** The lines before the body of a request or answer. */
class HttpHead private constructor(val first: String, private val fields: List<String>, val raw: ByteArray) {
    operator fun get(name: String): String? =
        fields.firstOrNull { it.substringBefore(':').trim().equals(name, ignoreCase = true) }?.substringAfter(':')?.trim()

    /** The same lines for the next station: fields that are meant for one connection only are replaced. */
    fun rewritten(newFirst: String): ByteArray {
        val kept = fields.filter { it.substringBefore(':').trim().lowercase() !in ONE_CONNECTION }
        return (listOf(newFirst) + kept + "Connection: close").joinToString("\r\n", postfix = "\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
    }

    companion object {
        private const val LIMIT = 64 * 1024
        private val ONE_CONNECTION = setOf("connection", "proxy-connection", "keep-alive", "proxy-authorization")

        /** Null when the other side closed the connection first or sends something else. */
        fun read(input: InputStream): HttpHead? {
            val bytes = ByteArrayOutputStream(1024)
            var ends = 0
            while (ends < 2) {
                val next = input.read()
                if (next < 0 || bytes.size() >= LIMIT) return null
                bytes.write(next)
                if (next == '\n'.code) ends++ else if (next != '\r'.code) ends = 0
            }
            val raw = bytes.toByteArray()
            val lines = raw.toString(Charsets.ISO_8859_1).split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
            return if (lines.isEmpty()) null else HttpHead(lines[0], lines.drop(1), raw)
        }
    }
}
