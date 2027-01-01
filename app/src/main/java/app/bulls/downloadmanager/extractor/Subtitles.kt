package app.bulls.downloadmanager.extractor

import app.bulls.downloadmanager.subtitle.SubtitleLine
import app.bulls.downloadmanager.util.FileNames
import java.util.Locale

/** Subtitles that a video offers. [url] is set when a web page or stream names the file itself. */
data class SubtitleTrack(
    /** A language code such as bn or en-US. Empty when nothing tells the language. */
    val code: String,
    val name: String,
    val isAutomatic: Boolean = false,
    val url: String? = null,
    /** The page or player that loaded the file. */
    val referer: String? = null,
    /** The player on the page it belongs to, if the page says so. */
    val group: String = "",
    /** Only a link on the page, so its name has to show which video it belongs to. */
    val isLinked: Boolean = false,
) {
    val label: String get() = if (isAutomatic) "$name (automatic)" else name
    val language: String get() = code.substringBefore('-').lowercase()

    companion object {
        /** Lets yt-dlp choose, for videos whose subtitles are not known before the download. */
        val BEST = SubtitleTrack("best", "Best available")
    }
}

enum class SubtitleFormat { SRT, VTT }

/** The subtitles to save with a download. */
data class SubtitleChoice(val track: SubtitleTrack, val format: SubtitleFormat) {
    /** The part of the file name that tells players the language, as in Movie.en.srt. [found] is what yt-dlp chose. */
    fun suffix(found: String = ""): String {
        val code = if (track == SubtitleTrack.BEST) found else track.code.removeSuffix("-orig")
        return "${code.filter { it.isLetterOrDigit() || it == '-' }.take(12).ifEmpty { "sub" }}.${format.name.lowercase()}"
    }

    fun encode() = listOf(format.name, if (track.isAutomatic) "auto" else "", track.code, track.name, track.url.orEmpty(), track.referer.orEmpty())
        .joinToString("\n") { it.replace('\n', ' ') }

    companion object {
        fun decode(text: String?): SubtitleChoice? {
            val parts = text?.split('\n')?.takeIf { it.size in 5..6 } ?: return null
            val format = SubtitleFormat.entries.firstOrNull { it.name == parts[0] } ?: return null
            val track = SubtitleTrack(parts[2], parts[3], parts[1] == "auto", parts[4].ifEmpty { null }, parts.getOrNull(5)?.ifEmpty { null })
            return SubtitleChoice(track, format)
        }
    }
}

/** Finds the subtitles that go with one video, and the ones the user most likely wants. */
object SubtitleMatcher {
    /** [isSure] is false when nothing connects the tracks to the video. They are then only offered. */
    class Match(val tracks: List<SubtitleTrack>, val isSure: Boolean)

    fun forVideo(tracks: List<SubtitleTrack>, videoUrl: String, group: String = ""): Match {
        val own = tracks.filter { belongs(it, videoUrl, group) }
        return if (own.isNotEmpty()) Match(own, true) else Match(tracks.filter { it.isLinked }, false)
    }

    private fun belongs(track: SubtitleTrack, videoUrl: String, group: String): Boolean {
        if (track.isLinked) return sameName(FileNames.fromUrl(track.url.orEmpty()), FileNames.fromUrl(videoUrl))
        return group.isEmpty() || track.group.isEmpty() || track.group == group
    }

    /** Movie.2013.1080p.mkv goes with Movie.srt and Movie.2013.1080p.en.srt. Episodes go by their number. */
    fun sameName(subtitle: String, video: String): Boolean {
        val a = episode(subtitle)
        val b = episode(video)
        if (a != null || b != null) return a == b
        val first = plain(subtitle)
        val second = plain(video)
        return first.length >= 4 && second.length >= 4 && (first.startsWith(second) || second.startsWith(first))
    }

    private fun episode(name: String): List<Int>? =
        Regex("s(\\d{1,2})[ ._-]*e(\\d{1,3})(?!\\d)", RegexOption.IGNORE_CASE).find(name)?.groupValues?.drop(1)?.map { it.toInt() }

    private fun plain(name: String) = name.substringBeforeLast('.').lowercase().filter { it.isLetterOrDigit() }

    /** The user's last language first, then Bangla and English. Automatic ones only when they were chosen before. */
    fun pick(tracks: List<SubtitleTrack>, lastLanguage: String): SubtitleTrack? {
        val written = tracks.filter { !it.isAutomatic }
        val wanted = wanted(lastLanguage)
        return wanted.firstNotNullOfOrNull { code -> written.firstOrNull { it.language == code } }
            ?: tracks.firstOrNull { lastLanguage.isNotEmpty() && it.language == lastLanguage }
            ?: written.firstOrNull()
    }

    fun wanted(lastLanguage: String) = listOf(lastLanguage, "bn", "en").filter { it.isNotEmpty() }.distinct()
}

/** Names the language of a subtitle file from whatever is known about it. */
object SubtitleLanguage {
    private val names = mapOf(
        "bn" to "bengali bangla ben বাংলা", "en" to "english eng", "hi" to "hindi hin हिन्दी", "ur" to "urdu urd", "ar" to "arabic ara العربية",
        "es" to "spanish spa español", "fr" to "french fre fra français", "de" to "german ger deu deutsch", "pt" to "portuguese por português",
        "ru" to "russian rus", "tr" to "turkish tur", "id" to "indonesian ind indonesia", "ms" to "malay msa may", "ko" to "korean kor",
        "ja" to "japanese jpn", "zh" to "chinese chi zho", "ta" to "tamil tam", "te" to "telugu tel", "ml" to "malayalam mal", "th" to "thai tha",
        "vi" to "vietnamese vie", "it" to "italian ita", "fa" to "persian farsi per fas", "nl" to "dutch nld dut", "pl" to "polish pol",
    ).mapValues { it.value.split(' ') }

    fun nameOf(code: String): String =
        if (code.isEmpty()) "Subtitles" else Locale.forLanguageTag(code.replace('_', '-')).getDisplayName(Locale.ENGLISH).ifBlank { code }

    /** Looks at the code from the page, then the label, then the end of the file name, then the letters of the text. */
    fun guess(code: String, label: String, fileName: String, text: String): String {
        if (Regex("[a-zA-Z]{2,3}([-_][a-zA-Z0-9]+)*").matches(code)) return names.entries.firstOrNull { code.lowercase() in it.value }?.key ?: code.replace('_', '-')
        fun words(from: String) = from.lowercase().split(Regex("[^\\p{L}\\p{M}]+")).filter { it.isNotEmpty() }
        val inName = words(fileName.substringBeforeLast('.'))
        // Two letters mean a language only at the very end: "sub_bn.vtt", but not "no_time.vtt".
        inName.lastOrNull()?.takeIf { it in names }?.let { return it }
        (words(label) + inName).firstNotNullOfOrNull { word -> names.entries.firstOrNull { word in it.value }?.key }?.let { return it }
        return byLetters(text)
    }

    private fun byLetters(text: String): String {
        val sample = text.take(20_000)
        fun share(vararg ranges: CharRange) = sample.count { letter -> ranges.any { letter in it } }
        val scripts = listOf(
            "bn" to share('\u0980'..'\u09FF'), "hi" to share('\u0900'..'\u097F'), "ar" to share('\u0600'..'\u06FF'), "ru" to share('\u0400'..'\u04FF'),
            "ko" to share('\uAC00'..'\uD7AF'), "ja" to share('\u3040'..'\u30FF'), "th" to share('\u0E00'..'\u0E7F'), "ta" to share('\u0B80'..'\u0BFF'),
            "te" to share('\u0C00'..'\u0C7F'), "ml" to share('\u0D00'..'\u0D7F'),
        )
        scripts.maxBy { it.second }.takeIf { it.second > 40 }?.let { return it.first }
        if (share('\u4E00'..'\u9FFF') > 40) return "zh"
        val english = Regex("\\b(the|you|and|what|this|that|is)\\b", RegexOption.IGNORE_CASE).findAll(sample).count()
        return if (english > 15) "en" else ""
    }
}

/** Turns one subtitle format into the other. */
object SubtitleText {
    private const val STREAM_CLOCK = "X-TIMESTAMP-MAP="

    private class Cue(val start: Long, val end: Long, val text: String)

    private val timing = Regex("((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{3})\\s*-->\\s*((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{3})")

    /** Null when [raw] holds no subtitles, for example because the site sent an error page. */
    fun convert(raw: String, format: SubtitleFormat): String? = convert(listOf(raw), format)

    /** Streams cut their subtitles into many small [pieces]. They become one file again. */
    fun convert(pieces: List<String>, format: SubtitleFormat): String? {
        val cues = join(pieces)
        if (cues.isEmpty()) return null
        return if (format == SubtitleFormat.SRT) {
            cues.withIndex().joinToString("\n") { (i, cue) -> "${i + 1}\n${time(cue.start, ',')} --> ${time(cue.end, ',')}\n${cue.text}\n" }
        } else {
            "WEBVTT\n\n" + cues.joinToString("\n") { "${time(it.start, '.')} --> ${time(it.end, '.')}\n${it.text}\n" }
        }
    }

    fun srt(lines: List<SubtitleLine>): String =
        lines.withIndex().joinToString("\n") { (i, line) -> "${i + 1}\n${time(line.startMs, ',')} --> ${time(line.endMs, ',')}\n${line.text}\n" }

    /** The lines with their times, for showing them as a text. */
    fun lines(raw: String): List<SubtitleLine> = read(raw).map { SubtitleLine(it.start, it.end, it.text) }

    /** True for text a person reads. Players also load files of the same kind that list preview pictures. */
    fun isReadable(raw: String): Boolean {
        val cues = read(raw)
        if (cues.isEmpty()) return false
        val pictures = cues.count { Regex("#xywh=|\\.(jpe?g|png|webp|avif)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.text) }
        if (pictures * 2 > cues.size) return false
        // One small piece of a stream's subtitles. The stream itself offers the whole.
        return !raw.contains(STREAM_CLOCK) || cues.last().end - cues.first().start > 300_000
    }

    private fun join(pieces: List<String>): List<Cue> {
        var first: Long? = null
        val all = pieces.flatMap { piece ->
            val cues = read(piece)
            // Each piece says how its own clock relates to the video's. Only the difference to the first piece matters.
            val clock = clockOf(piece) ?: return@flatMap cues
            val shift = clock - (first ?: clock.also { first = it })
            if (shift == 0L) cues else cues.map { Cue(it.start + shift, it.end + shift, it.text) }
        }
        // A line that is on screen between two pieces is in both.
        return all.distinctBy { Triple(it.start, it.end, it.text) }.sortedBy { it.start }
    }

    private fun clockOf(piece: String): Long? {
        val line = piece.lineSequence().take(12).firstOrNull { it.startsWith(STREAM_CLOCK) } ?: return null
        val ticks = Regex("MPEGTS:(\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: return null
        val local = Regex("LOCAL:((?:\\d+:)?\\d{1,2}:\\d{2}\\.\\d{3})").find(line)?.groupValues?.get(1)?.let(::millis) ?: 0L
        return ticks / 90 - local
    }

    /** The .ass files of anime sites: styled text, one "Dialogue" line for each cue. */
    private fun readStyled(lines: List<String>): List<Cue> {
        val order = lines.lastOrNull { it.startsWith("Format:") && it.contains("Text") }?.removePrefix("Format:")?.split(',')?.map { it.trim() }
            ?: listOf("Layer", "Start", "End", "Style", "Name", "MarginL", "MarginR", "MarginV", "Effect", "Text")
        return lines.filter { it.startsWith("Dialogue:") }.mapNotNull { line ->
            val fields = line.removePrefix("Dialogue:").split(',', limit = order.size)
            if (fields.size < order.size) return@mapNotNull null
            val start = styledTime(fields[order.indexOf("Start")]) ?: return@mapNotNull null
            val end = styledTime(fields[order.indexOf("End")]) ?: return@mapNotNull null
            val text = fields.last()
            // Drawings are shapes written as numbers.
            if (Regex("\\\\p[1-9]").containsMatchIn(text)) return@mapNotNull null
            val shown = text.replace(Regex("\\{[^}]*\\}"), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            if (shown.isEmpty()) null else Cue(start, end, shown)
        }.sortedBy { it.start }
    }

    private fun styledTime(text: String): Long? =
        Regex("(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})").find(text)?.groupValues?.drop(1)?.map { it.toLong() }
            ?.let { (h, m, s, part) -> (h * 3600 + m * 60 + s) * 1000 + part * 10 }

    private fun read(raw: String): List<Cue> {
        val lines = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        if (lines.any { it.trim() == "[Events]" }) return readStyled(lines)
        val cues = mutableListOf<Cue>()
        var i = 0
        while (i < lines.size) {
            val times = timing.find(lines[i++]) ?: continue
            val text = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank()) text += clean(lines[i++])
            val shown = text.filter { it.isNotBlank() }.joinToString("\n")
            if (shown.isNotEmpty()) cues += Cue(millis(times.groupValues[1]), millis(times.groupValues[2]), shown)
        }
        return cues
    }

    /** Keeps bold, italic and underline. Everything else in <> is for web players only. */
    private fun clean(line: String) = line.replace(Regex("<(?!/?[biu]>)[^>]*>"), "").trim()

    private fun millis(text: String): Long {
        val parts = text.replace(',', '.').split(':')
        val seconds = parts.last().substringBefore('.').toLong()
        val minutes = parts[parts.size - 2].toLong()
        val hours = if (parts.size > 2) parts[0].toLong() else 0
        return (hours * 3600 + minutes * 60 + seconds) * 1000 + parts.last().substringAfter('.').toLong()
    }

    private fun time(millis: Long, separator: Char): String =
        "%02d:%02d:%02d%c%03d".format(java.util.Locale.US, millis / 3_600_000, millis / 60_000 % 60, millis / 1000 % 60, separator, millis % 1000)
}
