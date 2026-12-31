package app.bulls.downloadmanager.download

import app.bulls.downloadmanager.util.formatBytes

/**
 * Speed as a moving average over the last few seconds, so the number on screen stays calm when data arrives in bursts.
 * It falls to zero by itself when a download stalls.
 */
class DownloadSpeedTracker(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private class Sample(val time: Long, val bytes: Long)

    private val samples = ArrayDeque<Sample>()
    private var speed = 0L

    /** Call it regularly with the bytes received so far. Returns bytes per second. */
    fun update(bytes: Long): Long {
        val time = now()
        // Fewer bytes than before means the file started again.
        if (samples.isNotEmpty() && bytes < samples.last().bytes) samples.clear()
        samples.addLast(Sample(time, bytes))
        // The oldest sample is kept until the next one is old enough to take its place.
        while (samples.size > 2 && time - samples[1].time >= WINDOW_MS) samples.removeFirst()
        val first = samples.first()
        val elapsed = time - first.time
        if (samples.size == 1) speed = 0 else if (elapsed >= SHORTEST_MS) speed = (bytes - first.bytes) * 1000 / elapsed
        return speed
    }

    private companion object {
        const val WINDOW_MS = 5_000L
        const val SHORTEST_MS = 400L
    }
}

fun etaSeconds(done: Long, total: Long, speed: Long): Long =
    if (total <= 0 || speed <= 0 || done >= total) -1 else (total - done) / speed

fun formatSpeed(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"

/** 45s, 1m 32s or 2h 5m. */
fun formatEta(seconds: Long): String = when {
    seconds < 0 -> ""
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds / 3600}h ${seconds % 3600 / 60}m"
}

/** For example "145 MB / 500 MB • 3.8 MB/s • 1m 32s left". Parts that are not known are left out. */
fun progressText(done: Long, total: Long, speed: Long): String {
    val eta = etaSeconds(done, total, speed)
    return listOfNotNull(
        if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else formatBytes(done),
        if (speed > 0) formatSpeed(speed) else null,
        if (eta >= 0) "${formatEta(eta)} left" else null,
    ).joinToString(" • ")
}
