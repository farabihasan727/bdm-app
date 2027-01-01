package app.bulls.downloadmanager.update

import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.SettingsStore
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/** Keeps the ad filters and yt-dlp fresh. Looks each time the app comes to the screen, and works behind it. */
class AutoUpdate(
    private val settings: SettingsStore,
    private val isOnline: () -> Boolean,
    private val parts: List<Part>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Part(val everyMs: Long, val last: (AppSettings) -> Long, val update: suspend () -> Unit)

    private val looking = Mutex()
    private val failedAt = HashMap<Part, Long>()

    suspend fun look() {
        if (!looking.tryLock()) return
        try {
            // The page that the user opens comes first.
            delay(5_000)
            for (part in parts) {
                val saved = settings.flow.first()
                if (!saved.autoUpdate || !isOnline()) return
                if (!isDue(part.last(saved), part.everyMs) || !isDue(failedAt[part] ?: 0, PAUSE_MS)) continue
                try {
                    part.update()
                    failedAt.remove(part)
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    // What is on the phone stays in use. Not again at once, because the user may come and go often.
                    failedAt[part] = now()
                }
            }
        } finally {
            looking.unlock()
        }
    }

    // A time in the future comes from a clock that was wrong. It must not stop the updates for years.
    private fun isDue(last: Long, everyMs: Long) = now() - last !in 0 until everyMs

    companion object {
        private const val HOUR = 60 * 60 * 1000L
        private const val PAUSE_MS = HOUR / 2
        const val FILTERS_MS = 4 * 24 * HOUR
        const val YT_DLP_MS = 24 * HOUR

        /** Such as "yesterday". */
        fun dayOf(time: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
            if (time <= 0) return "not yet"
            val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(time).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            return when {
                days <= 0 -> "today"
                days == 1L -> "yesterday"
                else -> "$days days ago"
            }
        }
    }
}
