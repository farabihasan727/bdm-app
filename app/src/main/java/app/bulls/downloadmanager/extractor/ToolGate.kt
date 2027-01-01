package app.bulls.downloadmanager.extractor

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An update deletes the old yt-dlp before it puts the new one there. A download that runs at that moment would lose the
 * file it lives from. So nothing is replaced while it is in use, and who wants to use it waits for the new one.
 */
class ToolGate(private val now: () -> Long) {
    private class Change(val startedAt: Long) {
        val isOver = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private var users = 0
    private var change: Change? = null

    suspend fun <T> use(action: suspend () -> T): T {
        while (true) {
            val running = synchronized(lock) {
                // On a bad network an update can hang. Then the link matters more.
                change?.takeIf { left(it) > 0 } ?: run {
                    users++
                    null
                }
            } ?: break
            withTimeoutOrNull(left(running)) { running.isOver.await() }
        }
        try {
            return action()
        } finally {
            synchronized(lock) { users-- }
        }
    }

    /** False when nothing was done, because the tool is in use or is being replaced already. */
    suspend fun replace(action: suspend () -> Unit): Boolean {
        val mine = Change(now())
        synchronized(lock) {
            if (users > 0 || change != null) return false
            change = mine
        }
        try {
            action()
            return true
        } finally {
            synchronized(lock) { change = null }
            mine.isOver.complete(Unit)
        }
    }

    private fun left(running: Change): Long = running.startedAt + LONGEST_WAIT_MS - now()

    private companion object {
        const val LONGEST_WAIT_MS = 20_000L
    }
}
