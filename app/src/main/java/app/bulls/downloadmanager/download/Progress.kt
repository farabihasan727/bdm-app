package app.bulls.downloadmanager.download

data class YtDlpProgress(val done: Long, val total: Long, val speed: Long, val eta: Long)

/**
 * Turns yt-dlp output into one steady progress value. A 1080p video arrives as two files (picture, then sound),
 * so the counter carries on instead of starting again from zero.
 */
class YtDlpProgressParser(private val expectedTotal: Long) {
    private var finishedBytes = 0L
    private var currentBytes = 0L
    private var currentTotal = 0L

    fun parse(line: String): YtDlpProgress? {
        val fields = when {
            line.contains(MARK) -> line.substringAfter(MARK).split('|').map { it.trim().toDoubleOrNull()?.toLong() ?: -1L }
            line.startsWith("[#") -> parseAria(line) ?: return null
            else -> return null
        }
        if (fields.size < 5) return null
        val done = fields[0].coerceAtLeast(0)
        val total = if (fields[1] > 0) fields[1] else fields[2]
        if (done < currentBytes && done < currentBytes / 2) {
            finishedBytes += maxOf(currentBytes, currentTotal)
        }
        currentBytes = done
        currentTotal = total
        val allDone = finishedBytes + done
        val allTotal = maxOf(expectedTotal, finishedBytes + total, allDone).takeIf { total > 0 || expectedTotal > 0 } ?: -1L
        val speed = fields[3].coerceAtLeast(0)
        return YtDlpProgress(allDone, allTotal, speed, etaSeconds(allDone, allTotal, speed))
    }

    // [#2089b0 400.0KiB/33.2MiB(1%) CN:8 DL:115.7KiB ETA:4m51s]
    private fun parseAria(line: String): List<Long>? {
        val sizes = Regex("([\\d.]+)([KMG]?i?B)/([\\d.]+)([KMG]?i?B)").find(line) ?: return null
        val (a, unitA, b, unitB) = sizes.destructured
        val speed = Regex("DL:([\\d.]+)([KMG]?i?B)").find(line)?.let { bytes(it.groupValues[1], it.groupValues[2]) } ?: 0L
        return listOf(bytes(a, unitA), bytes(b, unitB), -1L, speed, -1L)
    }

    private fun bytes(value: String, unit: String): Long {
        val factor = when (unit.first()) {
            'K' -> 1024.0
            'M' -> 1024.0 * 1024
            'G' -> 1024.0 * 1024 * 1024
            else -> 1.0
        }
        return ((value.toDoubleOrNull() ?: 0.0) * factor).toLong()
    }

    companion object {
        private const val MARK = "[bulls]"
        const val TEMPLATE = "download:$MARK%(progress.downloaded_bytes)s|%(progress.total_bytes)s|" +
            "%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"
    }
}
