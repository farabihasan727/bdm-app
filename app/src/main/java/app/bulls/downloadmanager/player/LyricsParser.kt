package app.bulls.downloadmanager.player

import app.bulls.downloadmanager.extractor.SubtitleText
import app.bulls.downloadmanager.subtitle.SubtitleLine

/** Reads timed text for a song or a talk: .lrc lyrics, and the .srt and .vtt files that videos use. */
object LyricsParser {
    private val stamp = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val offsetTag = Regex("\\[offset:\\s*([+-]?\\d{1,7})\\s*]", RegexOption.IGNORE_CASE)

    /** Some files also time every single word. */
    private val wordStamp = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")
    private val style = Regex("</?[biu]>")
    private const val LAST_LINE_MS = 10_000L

    /** Empty when the text has no times in it. The content decides, not the name of the file. */
    fun parse(raw: String): List<SubtitleLine> {
        val text = raw.removePrefix("\uFEFF")
        val timed = if ("-->" in text || "[Events]" in text) SubtitleText.lines(text) else lrc(text)
        return timed.map { it.copy(text = it.text.replace(style, "").trim()) }.filter { it.text.isNotEmpty() }
    }

    private fun lrc(text: String): List<SubtitleLine> {
        // A positive number means that the words should come earlier.
        val offset = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val found = ArrayList<Pair<Long, String>>()
        for (line in text.lineSequence()) {
            var rest = line.trim()
            val times = ArrayList<Long>()
            // A chorus can have several times in front of it.
            while (true) {
                val match = stamp.matchAt(rest, 0) ?: break
                val (minutes, seconds, part) = match.destructured
                val millis = part.padEnd(3, '0').toLong()
                times.add((minutes.toLong() * 60 + seconds.toLong()) * 1_000 + millis)
                rest = rest.substring(match.range.last + 1).trimStart()
            }
            val words = rest.replace(wordStamp, "").replace(Regex(" {2,}"), " ").trim()
            times.forEach { found.add((it - offset).coerceAtLeast(0) to words) }
        }
        found.sortBy { it.first }
        // An empty line is a pause. It is not shown, but it ends the line before it.
        return found.mapIndexed { i, (start, words) ->
            val next = found.drop(i + 1).firstOrNull { it.first > start }?.first ?: (start + LAST_LINE_MS)
            SubtitleLine(start, next, words)
        }
    }

    /** The line to light up at [positionMs], or -1 before the first one. */
    fun activeIndex(lines: List<SubtitleLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val middle = (low + high) / 2
            if (lines[middle].startMs <= positionMs) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }
}
