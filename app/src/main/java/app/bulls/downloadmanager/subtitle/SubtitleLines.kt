package app.bulls.downloadmanager.subtitle

import kotlin.math.abs

/** One subtitle on the screen. */
data class SubtitleLine(val startMs: Long, val endMs: Long, val text: String)

/** Turns sentences into subtitles that can be read: at most two short rows, and long enough on the screen. */
object SubtitleLines {
    private const val MIN_MS = 1_200L
    private const val LINGER_MS = 600L

    fun of(speech: List<Speech>): List<SubtitleLine> {
        val lines = speech.sortedBy { it.startMs }.flatMap { part ->
            val texts = split(part.text, limit(part.text) * 2)
            val letters = texts.sumOf { it.length }.coerceAtLeast(1)
            var start = part.startMs
            texts.map { text ->
                val end = start + (part.endMs - part.startMs) * text.length / letters
                SubtitleLine(start, end, rows(text)).also { start = end }
            }
        }
        return lines.mapIndexed { i, line ->
            // Stays a little longer than the voice, but never into the next one.
            val next = lines.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
            val end = maxOf(line.endMs + LINGER_MS, line.startMs + MIN_MS).coerceAtMost(next)
            line.copy(endMs = maxOf(end, line.startMs + 1))
        }
    }

    /** Letters in one row. Chinese, Japanese and Korean letters are twice as wide. */
    private fun limit(text: String): Int = if (text.count { it in '\u3000'..'\u9FFF' || it in '\uAC00'..'\uD7AF' } * 2 > text.length) 20 else 42

    /** Pieces of at most [limit] letters, cut at the end of a sentence if possible, else between words. */
    fun split(text: String, limit: Int): List<String> {
        val left = text.trim()
        if (left.length <= limit) return if (left.isEmpty()) emptyList() else listOf(left)
        // The aim is even pieces: two of 50 letters read better than 80 and 20.
        val pieces = (left.length + limit - 1) / limit
        val cut = cutAt(left, left.length / pieces, limit)
        return listOf(left.take(cut).trim()) + split(left.drop(cut), limit)
    }

    private fun rows(text: String): String {
        val limit = limit(text)
        if (text.length <= limit) return text
        val cut = cutAt(text, text.length / 2, minOf(text.length - 1, limit + limit / 4))
        return "${text.take(cut).trim()}\n${text.drop(cut).trim()}"
    }

    private fun cutAt(text: String, wanted: Int, most: Int): Int {
        val places = 1..most.coerceAtMost(text.length - 1)
        fun best(cost: Int, isPlace: (Int) -> Boolean) = places.filter(isPlace).minByOrNull { abs(it - wanted) }?.let { it to abs(it - wanted) + cost }
        val options = listOfNotNull(
            best(0) { text[it - 1] in ".!?।。！？…" && !(text[it - 1] == '.' && text[it].isLetterOrDigit()) },
            best(4) { text[it - 1] in ",;:،、，" && !text[it].isDigit() },
            best(12) { text[it].isWhitespace() },
            // Nothing else: between two letters, but never inside a Bengali or other joined letter.
            best(1_000) { !isJoined(text, it) },
        )
        return options.minByOrNull { it.second }?.first ?: wanted.coerceIn(places)
    }

    private fun isJoined(text: String, at: Int): Boolean {
        val type = Character.getType(text[at])
        return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() || Character.isLowSurrogate(text[at]) ||
            text[at] == '\u200D' || text[at - 1] == '\u200D' || text[at - 1] == '\u09CD' || text[at - 1] == '\u094D'
    }
}
