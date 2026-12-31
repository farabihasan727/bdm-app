package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.download.StreamVariant
import app.bulls.downloadmanager.extractor.MediaInfo
import app.bulls.downloadmanager.extractor.VideoOption

/** Where one quality of a video comes from. */
sealed interface BatchSource {
    data class File(val media: FoundMedia) : BatchSource
    data class Stream(val media: FoundMedia, val variant: StreamVariant?) : BatchSource

    /** Downloaded by yt-dlp with a height limit: DASH streams and embedded YouTube or Vimeo players. */
    data class Limited(val media: FoundMedia, val quality: Int) : BatchSource
    data class Link(val info: MediaInfo, val option: VideoOption) : BatchSource
}

data class BatchOption(val quality: Int, val label: String, val bytes: Long, val source: BatchSource)

/** One video in the batch list. [options] are sorted best first and never empty. */
data class BatchVideo(val id: String, val title: String, val format: String, val options: List<BatchOption>, val files: List<FoundMedia> = emptyList())

/** Turns everything found on a page into one row per video, whatever number of files each video has. */
object BatchBuilder {
    const val ORIGINAL = "Original / Default"
    val COMMON_QUALITIES = listOf(1080, 720, 480, 360)

    fun videos(media: List<FoundMedia>, search: PageSearch, pageTitle: String): List<BatchVideo> {
        val fromLink = (search as? PageSearch.Found)?.items.orEmpty().mapNotNull(::fromLink)
        val fromPage = fromPage(media)
        // Both lists can describe the same videos, so the fuller one is used instead of adding them up.
        val videos = if (fromLink.isNotEmpty() && fromLink.size >= fromPage.size) fromLink else fromPage
        val titles = numbered(videos.map { it.title.ifBlank { pageTitle }.ifBlank { "Video" } })
        return videos.mapIndexed { index, video -> video.copy(title = titles[index]) }
    }

    /** The option closest to [target] without going over it. 0 means the best there is. */
    fun pick(options: List<BatchOption>, target: Int): BatchOption {
        if (target <= 0) return options.first()
        return options.filter { it.quality in 1..target }.maxByOrNull { it.quality } ?: options.last()
    }

    /** Adds 01, 02 and so on to names that appear more than once. */
    fun numbered(titles: List<String>): List<String> {
        val repeated = titles.groupingBy { it }.eachCount().filterValues { it > 1 }
        val used = HashMap<String, Int>()
        return titles.map { title ->
            if (title !in repeated) return@map title
            val number = used.merge(title, 1, Int::plus)!!
            "$title ${number.toString().padStart(2, '0')}"
        }
    }

    private fun fromLink(info: MediaInfo): BatchVideo? {
        val options = info.videos.filter { it.container == "mp4" }
            .map { BatchOption(it.quality, it.label, it.bytes, BatchSource.Link(info, it)) }
        if (options.isEmpty()) return null
        return BatchVideo("link-${info.playlistItem}", info.title, "MP4", options)
    }

    private fun fromPage(media: List<FoundMedia>): List<BatchVideo> =
        // One player can offer the same video as several files, for example 1080p and 720p.
        media.filter { !(it.result is ProbeResult.File && it.result.isAudio) }
            .groupBy { it.group.ifEmpty { it.key } }
            .mapNotNull { (id, files) -> fromFiles(id, files) }

    private fun fromFiles(id: String, files: List<FoundMedia>): BatchVideo? {
        val options = files.flatMap(::optionsOf)
            .sortedWith(compareByDescending<BatchOption> { it.quality }.thenByDescending { it.bytes })
            .distinctBy { if (it.quality > 0) it.quality else it.source }
        if (options.isEmpty()) return null
        val format = when (options.first().source) {
            is BatchSource.Stream -> "HLS"
            is BatchSource.Limited -> if (files.first().result is ProbeResult.Dash) "DASH" else "LINK"
            else -> files.first().name.substringAfterLast('.', "").uppercase().takeIf { it.length in 3..4 } ?: "MP4"
        }
        return BatchVideo(id, files.firstNotNullOfOrNull { it.title.ifBlank { null } }.orEmpty(), format, options, files)
    }

    private fun optionsOf(media: FoundMedia): List<BatchOption> = when (val result = media.result) {
        is ProbeResult.File -> listOf(BatchOption(media.quality, labelOf(media.quality), result.bytes, BatchSource.File(media)))
        is ProbeResult.Stream -> result.variants.map { variant ->
            val bytes = if (result.seconds > 0 && variant.bandwidth > 0) variant.bandwidth / 8 * result.seconds else -1L
            val label = if (variant.quality > 0) labelOf(variant.quality) else "${variant.bandwidth / 1000} kbps"
            BatchOption(variant.quality, label, bytes, BatchSource.Stream(media, variant))
        }.ifEmpty { listOf(BatchOption(media.quality, labelOf(media.quality), -1, BatchSource.Stream(media, null))) }
        is ProbeResult.Dash -> result.qualities.ifEmpty { listOf(0) }
            .map { BatchOption(it, labelOf(it), -1, BatchSource.Limited(media, it)) }
        ProbeResult.Embed -> COMMON_QUALITIES.map { BatchOption(it, "Up to ${it}p", -1, BatchSource.Limited(media, it)) }
        else -> emptyList() // Live, protected or refused by the site.
    }

    private fun labelOf(quality: Int) = if (quality > 0) "${quality}p" else ORIGINAL
}
