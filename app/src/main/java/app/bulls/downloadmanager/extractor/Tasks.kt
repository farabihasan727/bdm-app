package app.bulls.downloadmanager.extractor

import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.EngineKind

/** A yt-dlp rule for "at most this height". 0 means the best there is. */
fun formatUpTo(quality: Int): String =
    if (quality <= 0) "bv*+ba/b" else "bv*[height<=$quality][ext=mp4]+ba[ext=m4a]/bv*[height<=$quality]+ba/b[height<=$quality]/bv*+ba/b"

/** A download the user picked but has not confirmed yet. */
class DownloadRequest(
    val task: DownloadTask,
    /** Null when it has nothing to do with subtitles, like a song or a zip file. */
    val subtitles: Subtitles? = null,
) {
    /** [find] is asked again while the question is open, because players often load subtitles late. */
    class Subtitles(
        val onPage: Boolean,
        /** True when only yt-dlp can tell which subtitles there are. */
        val askYtDlp: Boolean = false,
        val find: () -> SubtitleMatcher.Match,
    )
}

/** Turns a choice made from yt-dlp's list into a download. */
class LinkTaskBuilder(private val info: MediaInfo, private val cookies: String?, private val userAgent: String?, private val isPrivate: Boolean) {

    fun video(option: VideoOption) = build(option.formatSpec, option.container, option.bytes, 0)

    fun sound(option: SoundOption) = build(option.formatSpec, option.container, option.bytes, if (option.isOriginal) 0 else option.kbps, isSound = true)

    private fun build(formatSpec: String, container: String, bytes: Long, kbps: Int, isSound: Boolean = false) = DownloadTask(
        url = info.pageUrl,
        title = info.title,
        fileName = "${info.title}.$container",
        engine = EngineKind.YTDLP,
        formatSpec = formatSpec,
        container = container,
        audioOnly = isSound,
        audioKbps = kbps,
        playlistItem = info.playlistItem,
        totalBytes = bytes,
        thumbnail = info.thumbnail,
        userAgent = userAgent,
        cookies = cookies,
        isPrivate = isPrivate,
    )
}
