package app.bulls.downloadmanager.download

import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/**
 * Decides whether a download starts again by itself after its connection broke. It may do so as long as it gets further:
 * only breaks at the same place are counted.
 */
class AutomaticRetries(private val limit: Int = 5) {
    private class Breaks(val furthest: Long, val count: Int)

    private val breaks = ConcurrentHashMap<Long, Breaks>()

    /** Called when the connection broke. False when it is time to give up. */
    fun mayRetry(id: Long, downloadedBytes: Long): Boolean {
        val before = breaks[id]
        // Compared with the furthest place, because some servers cannot continue a file and always start from zero.
        val now = if (before == null || downloadedBytes > before.furthest) Breaks(downloadedBytes, 1) else Breaks(before.furthest, before.count + 1)
        breaks[id] = now
        return now.count <= limit
    }

    /** The download is finished, or the user started it again. */
    fun forget(id: Long) {
        breaks.remove(id)
    }
}

/** Whether trying again later can help: the connection broke, and the site itself did not say no. */
internal fun isConnectionProblem(error: Throwable): Boolean {
    if (error is HttpStatusException || error !is IOException) return false
    return generateSequence<Throwable>(error) { it.cause }.any {
        it is SocketException || it is SocketTimeoutException || it is UnknownHostException || it is SSLException ||
            it.message.orEmpty().startsWith("No internet connection") || it.message.orEmpty().startsWith("The connection closed early") ||
            // OkHttp says this when the other side simply closes the connection.
            it.message.orEmpty().startsWith("unexpected end of stream")
    }
}
