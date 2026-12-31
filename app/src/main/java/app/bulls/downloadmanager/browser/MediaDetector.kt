package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.hostOf

enum class MediaKind { VIDEO, AUDIO, STREAM }

object MediaDetector {
    private val video = setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp", "flv", "avi")
    private val audio = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    private val streams = setOf("m3u8", "mpd")
    private val neverMedia = setOf(
        "ts", "m4s", "js", "css", "html", "json", "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico",
        "woff", "woff2", "ttf", "pdf", "zip", "apk", "vtt", "srt", "key", "wasm",
    )
    private val pieceName = Regex("(^|[-_.])(seg|segment|frag|fragment|chunk|init|part)[-_]?\\d*([-_.]|$)", RegexOption.IGNORE_CASE)

    // Made once: these are asked for every file that a page loads.
    private val notSubtitle = Regex("chapter|sprite|storyboard|thumb", RegexOption.IGNORE_CASE)
    private val subtitleFiles = setOf("vtt", "webvtt", "srt", "ass", "ssa")
    private val subtitleQuery = Regex("[?&](fmt|format|type|ext)=(web)?(vtt|srt)\\b", RegexOption.IGNORE_CASE)

    /** Sites whose players load video in small pieces. yt-dlp reads their page link instead. */
    private val linkSites = listOf(
        "youtube.com", "youtu.be", "facebook.com", "fb.watch", "instagram.com", "tiktok.com", "twitter.com", "x.com",
        "vimeo.com", "dailymotion.com", "dai.ly", "reddit.com", "twitch.tv", "pinterest.com", "soundcloud.com",
    )
    private val videoPage = Regex(
        "youtube\\.com/(watch\\?|shorts/|live/|embed/)|youtu\\.be/\\w|fb\\.watch/\\w|" +
            "facebook\\.com/(reel/|watch/?\\?|share/|.+/videos/|story\\.php|permalink\\.php)|" +
            "instagram\\.com/(.+/)?(reels?|p|tv)/[\\w-]+|tiktok\\.com/.+/(video|photo)/\\d|(twitter|x)\\.com/.+/status/\\d|" +
            "vimeo\\.com/(.+/)?\\d+|dailymotion\\.com/video/|dai\\.ly/\\w|reddit\\.com/r/.+/comments/|twitch\\.tv/(videos/|.+/clip/)|" +
            "pinterest\\.com/pin/|soundcloud\\.com/[^/?]+/[^/?]+",
        RegexOption.IGNORE_CASE,
    )

    /** The kind of media an address points to, judging by its file name. Null when the name says nothing. */
    fun kindOf(url: String): MediaKind? {
        if (!url.startsWith("http")) return null
        val file = fileOf(url)
        if (pieceName.containsMatchIn(file.substringBeforeLast('.'))) return null
        return when (file.substringAfterLast('.', "").lowercase()) {
            in video -> MediaKind.VIDEO
            in audio -> MediaKind.AUDIO
            in streams -> MediaKind.STREAM
            else -> null
        }
    }

    /** True for an address that looks like a subtitle file. Its text is checked before it is offered. */
    fun isSubtitle(url: String): Boolean {
        if (!url.startsWith("http")) return false
        val file = fileOf(url)
        if (notSubtitle.containsMatchIn(file)) return false
        return file.substringAfterLast('.', "").lowercase() in subtitleFiles || subtitleQuery.containsMatchIn(url)
    }

    /** True when the player asked for part of a file whose name gives nothing away. Worth asking the server about. */
    fun mayBeMedia(url: String, headers: Map<String, String>): Boolean {
        if (!url.startsWith("http")) return false
        val file = fileOf(url)
        if (file.substringAfterLast('.', "").lowercase() in neverMedia || pieceName.containsMatchIn(file)) return false
        return headers.keys.any { it.equals("Range", ignoreCase = true) }
    }

    /** Players often ask for a slice of a file. Without the slice, the address gives the whole video. */
    fun wholeFileUrl(url: String): String {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return url
        val kept = query.split('&').filter { it.substringBefore('=').lowercase() !in setOf("bytestart", "byteend", "range", "rn", "rbuf") }
        return url.substringBefore('?') + if (kept.isEmpty()) "" else kept.joinToString("&", "?")
    }

    /** The page yt-dlp understands for an embedded player, or null. */
    fun pageOfEmbed(url: String): String? {
        Regex("youtube(?:-nocookie)?\\.com/embed/([\\w-]{6,})").find(url)?.let { return "https://www.youtube.com/watch?v=${it.groupValues[1]}" }
        // Vimeo needs the player address, because it carries the key of unlisted videos.
        if (Regex("player\\.vimeo\\.com/video/\\d+").containsMatchIn(url)) return url.substringBefore('#')
        Regex("dailymotion\\.com/(?:embed/video/|player[^?]*\\?(?:.*&)?video=)([a-zA-Z0-9]+)").find(url)
            ?.let { return "https://www.dailymotion.com/video/${it.groupValues[1]}" }
        Regex("facebook\\.com/plugins/video\\.php\\?(?:.*&)?href=([^&]+)").find(url)
            ?.let { return java.net.URLDecoder.decode(it.groupValues[1], "UTF-8").takeIf { page -> page.startsWith("http") } }
        return null
    }

    fun nameOf(url: String): String = FileNames.fromUrl(url)

    fun qualityOf(text: String): Int =
        Regex("(?<!\\d)(2160|1440|1080|720|540|480|360|240)p(?![a-z0-9])", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toInt() ?: 0

    fun isLinkSite(pageUrl: String): Boolean {
        val host = TranslateProxy.realHost(pageUrl)
        return linkSites.any { host == it || host.endsWith(".$it") }
    }

    /** True for a page about one video, as opposed to a home page or feed. */
    fun isVideoPage(pageUrl: String): Boolean = isLinkSite(pageUrl) && videoPage.containsMatchIn(pageUrl)

    private fun fileOf(url: String) = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
}
