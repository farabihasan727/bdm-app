package app.bulls.downloadmanager.extractor

import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class VideoOption(
    /** 1080, 720 and so on. 0 means the site did not say. */
    val quality: Int,
    val container: String,
    val formatSpec: String,
    val bytes: Long,
    /** Addresses the built-in player can open. Null when the site gave none. */
    val playUrl: String? = null,
    val playAudioUrl: String? = null,
    val isHls: Boolean = false,
) {
    val label: String get() = if (quality > 0) "${quality}p" else "Best quality"
}

/** Only the sound of a video. */
data class SoundOption(
    val container: String,
    /** 0 means the site did not say. */
    val kbps: Int,
    val formatSpec: String,
    val bytes: Long,
    /** True when the file stays exactly as the site has it. Changing sound into another format always loses a little. */
    val isOriginal: Boolean,
) {
    val label: String get() = if (container == "opus") "Opus" else container.uppercase()
    val detail: String get() = listOfNotNull(if (kbps > 0) "$kbps kbps" else null, if (isOriginal) "original" else null).joinToString()
}

data class MediaInfo(
    val pageUrl: String,
    val title: String,
    val uploader: String?,
    val thumbnail: String?,
    val durationSeconds: Long,
    val site: String,
    val videos: List<VideoOption>,
    val hasAudio: Boolean,
    /** The best ones first. */
    val sounds: List<SoundOption>,
    /** Position inside a post with several videos. 0 for a single video. */
    val playlistItem: Int,
    /** Headers the site expects when the video is played. */
    val playHeaders: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleTrack> = emptyList(),
)

/** Reads the JSON that yt-dlp prints and turns it into the choices shown on screen. */
object MediaInfoParser {
    private class Format(
        val id: String,
        val ext: String,
        val quality: Int,
        val hasVideo: Boolean,
        val hasAudio: Boolean,
        val videoCodec: String,
        val audioCodec: String,
        val audioBitrate: Double,
        val bitrate: Double,
        val bytes: Long,
        val url: String?,
        val isHls: Boolean,
        val isDirect: Boolean,
    )

    fun parse(output: String, pageUrl: String): List<MediaInfo> {
        val line = output.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("{") }
            ?: throw IllegalStateException("No video was found at this link.")
        val root = Json.parseToJsonElement(line) as JsonObject
        val entries = root["entries"] as? JsonArray
        if (entries == null) return listOf(parseOne(root, pageUrl, 0))
        val items = entries.mapIndexedNotNull { index, entry ->
            (entry as? JsonObject)?.let { parseOne(it, pageUrl, index + 1) }
        }
        check(items.isNotEmpty()) { "No video was found at this link." }
        return items
    }

    private fun parseOne(json: JsonObject, pageUrl: String, item: Int): MediaInfo {
        val duration = json.number("duration")?.toLong() ?: -1L
        val rawFormats = (json["formats"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        val formats = rawFormats.ifEmpty { listOf(json) }
            .filter { it.text("ext") != "mhtml" && it.text("has_drm") != "true" }
            .map { readFormat(it, duration) }
        return MediaInfo(
            pageUrl = pageUrl,
            title = json.text("title")?.takeIf { it.isNotBlank() } ?: "Video",
            uploader = json.text("uploader") ?: json.text("channel"),
            thumbnail = json.text("thumbnail") ?: (json["thumbnails"] as? JsonArray)
                ?.filterIsInstance<JsonObject>()?.lastOrNull()?.text("url"),
            durationSeconds = duration,
            site = json.text("extractor_key") ?: "",
            videos = videoOptions(formats),
            hasAudio = formats.any { it.hasAudio },
            sounds = soundOptions(formats),
            playlistItem = item,
            playHeaders = (rawFormats.lastOrNull { it["http_headers"] is JsonObject }?.get("http_headers") ?: json["http_headers"]).let { it as? JsonObject }
                ?.mapNotNull { (name, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { name to it } }?.toMap()
                ?.filterKeys { it == "User-Agent" || it == "Referer" }.orEmpty(),
            subtitles = subtitles(json),
        )
    }

    /**
     * Subtitles made by people first, then automatic ones. YouTube offers a machine translation into every language, so
     * only the spoken language and a few common ones are listed.
     */
    private fun subtitles(json: JsonObject): List<SubtitleTrack> {
        fun read(field: String, isAutomatic: Boolean) = (json[field] as? JsonObject)?.entries.orEmpty().mapNotNull { (code, formats) ->
            val first = (formats as? JsonArray)?.filterIsInstance<JsonObject>()?.firstOrNull { it.text("ext") != "json" } ?: return@mapNotNull null
            if (code == "live_chat" || code == "rechat" || code == "danmaku") return@mapNotNull null
            val name = first.text("name")?.takeIf { it.isNotBlank() } ?: languageName(code)
            SubtitleTrack(code, name, isAutomatic)
        }
        val written = read("subtitles", false).sortedBy { it.name }
        val automatic = read("automatic_captions", true).filter { it.code.endsWith("-orig") || it.code in COMMON_LANGUAGES }
            .sortedBy { if (it.code.endsWith("-orig")) -1 else COMMON_LANGUAGES.indexOf(it.code) }
        return written + automatic
    }

    private fun languageName(code: String): String =
        java.util.Locale.forLanguageTag(code.replace('_', '-')).getDisplayName(java.util.Locale.ENGLISH).ifBlank { code }

    private val COMMON_LANGUAGES = listOf("bn", "en", "hi", "ur", "ar")

    private fun readFormat(json: JsonObject, duration: Long): Format {
        val protocol = json.text("protocol") ?: if (json.text("url")?.startsWith("http") == true) "https" else ""
        val videoCodec = json.text("vcodec")
        val audioCodec = json.text("acodec")
        val width = json.number("width")?.toInt() ?: 0
        val height = json.number("height")?.toInt() ?: 0
        // A vertical 1080x1920 clip is still "1080p".
        val quality = if (width > 0 && height > 0) minOf(width, height) else height
        val bitrate = json.number("tbr") ?: 0.0
        val bytes = json.number("filesize")?.toLong()
            ?: json.number("filesize_approx")?.toLong()
            ?: if (bitrate > 0 && duration > 0) (bitrate * 125 * duration).toLong() else -1L
        // Some sites leave the codecs out. Then a file with a height, or a plain mp4, is a normal video.
        val hasVideo = if (videoCodec != null) videoCodec != "none" else height > 0 || json.text("ext") in setOf("mp4", "webm", "mkv")
        val hasAudio = if (audioCodec != null) audioCodec != "none" else videoCodec == null || videoCodec == "none"
        return Format(json.text("format_id").orEmpty(), json.text("ext").orEmpty(), quality, hasVideo, hasAudio, videoCodec.orEmpty(), audioCodec.orEmpty(), json.number("abr") ?: bitrate, bitrate, bytes,
            json.text("url"), protocol.startsWith("m3u8"), protocol.startsWith("m3u8") || protocol == "https" || protocol == "http")
    }

    private fun soundOptions(formats: List<Format>): List<SoundOption> {
        if (formats.none { it.hasAudio }) return emptyList()
        val originals = formats.filter { it.hasAudio && !it.hasVideo && it.id.isNotEmpty() }.mapNotNull { format ->
            val container = when {
                format.audioCodec.startsWith("mp4a") || format.ext == "m4a" -> "m4a"
                format.audioCodec.startsWith("opus") || format.ext == "opus" -> "opus"
                format.audioCodec.startsWith("mp3") || format.ext == "mp3" -> "mp3"
                else -> return@mapNotNull null
            }
            SoundOption(container, format.audioBitrate.roundToInt(), "${format.id}/ba/b", format.bytes, isOriginal = true)
        }.groupBy { it.container }.map { (_, same) -> same.maxBy { it.kbps } }.sortedByDescending { it.kbps }
        return originals + listOf(320, 192, 128).map { SoundOption("mp3", it, "ba/b", -1, isOriginal = false) }
    }

    private fun videoOptions(formats: List<Format>): List<VideoOption> {
        val videos = formats.filter { it.hasVideo }
        if (videos.isEmpty()) return emptyList()
        val sounds = formats.filter { it.hasAudio && !it.hasVideo }
        val audioBytes = sounds.maxByOrNull { it.bitrate }?.bytes?.coerceAtLeast(0) ?: 0L

        fun option(quality: Int, container: String, format: Format): VideoOption {
            val limit = if (quality > 0) "[height<=${maxOf(quality, 360)}]" else ""
            val fallback = "bv*$limit+ba/b$limit/bv*+ba/b"
            val spec = when {
                format.id.isEmpty() -> "bv*+ba/b"
                format.hasAudio -> "${format.id}/$fallback"
                container == "mp4" -> "${format.id}+ba[ext=m4a]/${format.id}+ba/${format.id}/$fallback"
                container == "webm" -> "${format.id}+ba[ext=webm]/${format.id}+ba/$fallback"
                else -> "${format.id}+ba/${format.id}/$fallback"
            }
            val size = if (format.bytes > 0) format.bytes + (if (format.hasAudio) 0 else audioBytes) else -1L
            val sound = if (format.hasAudio) null else sounds.filter { it.isDirect && it.isHls == format.isHls && it.url != null }.maxByOrNull { it.bitrate }
            val playable = format.isDirect && (format.hasAudio || sound != null)
            return VideoOption(quality, container, spec, size, format.url.takeIf { playable }, sound?.url, format.isHls)
        }

        val result = mutableListOf<VideoOption>()
        videos.map { it.quality }.filter { it >= 144 }.distinct().sortedDescending().forEach { quality ->
            val same = videos.filter { it.quality == quality }
            // H.264 plays on every phone, so it comes first for MP4.
            val mp4 = same.filter { it.videoCodec.startsWith("avc") || it.videoCodec.startsWith("h264") }.maxByOrNull { it.bitrate }
                ?: same.filter { it.ext == "mp4" }.maxByOrNull { it.bitrate }
                ?: same.maxByOrNull { it.bitrate }
            if (mp4 != null) result += option(quality, "mp4", mp4)
            same.maxByOrNull { it.bitrate }?.let { result += option(quality, "mkv", it) }
            same.filter { it.ext == "webm" }.maxByOrNull { it.bitrate }?.let { result += option(quality, "webm", it) }
        }
        if (result.isEmpty()) {
            val whole = videos.lastOrNull { it.hasAudio && it.isDirect }
            result += VideoOption(0, "mp4", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b", videos.maxOf { it.bytes }, whole?.url, null, whole?.isHls == true)
            result += VideoOption(0, "mkv", "bv*+ba/b", videos.maxOf { it.bytes })
        }
        return result
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? {
        val value: JsonElement? = this[key]
        return value as? JsonPrimitive
    }

    private fun JsonObject.text(key: String): String? = primitive(key)?.contentOrNull
    private fun JsonObject.number(key: String): Double? = primitive(key)?.contentOrNull?.toDoubleOrNull()
}

/** Replaces yt-dlp's long technical errors with something a person can act on. */
fun friendlyError(raw: String?): String {
    val text = raw.orEmpty()
    val lower = text.lowercase()
    return when {
        "drm" in lower -> "This video is DRM-protected and cannot be downloaded."
        "unsupported url" in lower -> "This site or link is not supported."
        "private" in lower || "log in" in lower || "login" in lower || "sign in" in lower || "cookies" in lower ->
            "This video needs a sign-in. Sign in to the site in the Browser tab, turn on \"Use my sign-in\" and try again."
        "not available in your country" in lower || "geo" in lower && "restrict" in lower -> "This video is blocked in your country."
        "video unavailable" in lower || "removed" in lower || "404" in lower -> "This video is no longer available."
        "requested format is not available" in lower -> "That quality is no longer offered. Fetch the link again."
        "403" in lower -> "The site refused the download. Update yt-dlp in Settings and try again."
        "unable to resolve host" in lower || "name resolution" in lower || "no address associated" in lower || "timed out" in lower ||
            "tunnel connection failed" in lower || "unable to connect to proxy" in lower ->
            "No internet connection, or the site is not answering."
        "no space left" in lower -> "Not enough free space on this phone."
        else -> text.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()?.take(220)
            ?: text.trim().take(220).ifEmpty { "Something went wrong." }
    }
}
