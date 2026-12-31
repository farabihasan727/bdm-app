package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.download.HlsEngine
import app.bulls.downloadmanager.download.HlsParser
import app.bulls.downloadmanager.download.HttpEngine
import app.bulls.downloadmanager.download.HttpSource
import app.bulls.downloadmanager.download.StreamVariant
import app.bulls.downloadmanager.extractor.SubtitleTrack
import java.io.IOException

sealed interface ProbeResult {
    data class File(val bytes: Long, val isAudio: Boolean) : ProbeResult

    /** [variants] is empty when the stream has a single quality. */
    data class Stream(val variants: List<StreamVariant>, val seconds: Long, val subtitles: List<SubtitleTrack> = emptyList()) : ProbeResult
    data class Dash(val qualities: List<Int>) : ProbeResult

    /** A YouTube, Vimeo or similar player inside another page. yt-dlp downloads it by its own link. */
    data object Embed : ProbeResult
    data object Live : ProbeResult
    data object Protected : ProbeResult
    data object NotMedia : ProbeResult
    data class Failed(val error: IOException) : ProbeResult
}

/** Asks the server what a detected address really is: its size, or the qualities a stream has. */
class MediaProbe(private val http: HttpEngine, private val hls: HlsEngine) {

    suspend fun check(source: HttpSource, kind: MediaKind?): ProbeResult = try {
        when {
            kind != MediaKind.STREAM -> checkFile(source, kind)
            source.url.substringBefore('?').endsWith(".mpd", ignoreCase = true) -> checkDash(source)
            else -> checkStream(source)
        }
    } catch (e: IOException) {
        if (kind == null) ProbeResult.NotMedia else ProbeResult.Failed(e)
    } catch (_: IllegalArgumentException) {
        ProbeResult.NotMedia // Not a valid web address.
    }

    /** The text of a subtitle file a page loaded. */
    suspend fun readText(source: HttpSource): String = hls.readText(source, source.url)

    private suspend fun checkFile(source: HttpSource, kind: MediaKind?): ProbeResult {
        val info = http.probe(source)
        val mime = info.mimeType.orEmpty()
        return when {
            "mpegurl" in mime -> checkStream(source)
            "dash+xml" in mime -> checkDash(source)
            info.totalBytes in 0..MIN_BYTES -> ProbeResult.NotMedia // A slice, a sound effect or a preview.
            mime.startsWith("video/") && mime != "video/mp2t" -> ProbeResult.File(info.totalBytes, false)
            mime.startsWith("audio/") -> ProbeResult.File(info.totalBytes, true)
            kind == null || mime.startsWith("text/") || mime.startsWith("image/") -> ProbeResult.NotMedia
            else -> ProbeResult.File(info.totalBytes, kind == MediaKind.AUDIO)
        }
    }

    private suspend fun checkDash(source: HttpSource): ProbeResult {
        val text = hls.readText(source, source.url)
        if (!text.contains("<MPD")) return ProbeResult.NotMedia
        if (text.contains("<ContentProtection")) return ProbeResult.Protected
        if (text.contains("type=\"dynamic\"")) return ProbeResult.Live
        return ProbeResult.Dash(dashQualities(text))
    }

    private suspend fun checkStream(source: HttpSource): ProbeResult {
        val text = hls.readText(source, source.url)
        if (!text.contains("#EXTM3U")) return ProbeResult.NotMedia
        if (HlsParser.isProtected(text)) return ProbeResult.Protected
        if (HlsParser.isSubtitleList(text)) return ProbeResult.NotMedia
        val variants = HlsParser.variants(text, source.url)
        val subtitles = HlsParser.subtitles(text, source.url).map { it.copy(referer = source.headers["Referer"]) }
        val single = if (variants.isEmpty()) {
            text
        } else {
            try {
                hls.readText(source, variants.first().url)
            } catch (_: IOException) {
                return ProbeResult.Stream(variants, 0, subtitles)
            }
        }
        if (HlsParser.isProtected(single)) return ProbeResult.Protected
        if (HlsParser.isLive(single)) return ProbeResult.Live
        return ProbeResult.Stream(variants, HlsParser.durationSeconds(single), subtitles)
    }

    companion object {
        fun dashQualities(manifest: String): List<Int> = Regex("<Representation[^>]*>").findAll(manifest).mapNotNull { tag ->
            val height = Regex("\\bheight=\"(\\d+)\"").find(tag.value)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            val width = Regex("\\bwidth=\"(\\d+)\"").find(tag.value)?.groupValues?.get(1)?.toInt() ?: height
            minOf(width, height)
        }.distinct().sortedDescending().toList()

        private const val MIN_BYTES = 150_000L
    }
}
