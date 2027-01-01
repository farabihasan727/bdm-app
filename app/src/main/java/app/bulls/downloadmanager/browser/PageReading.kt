package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.util.hostOf

/** Decides when a page is read for the qualities of its video. */
object PageReading {
    enum class Cause { OPENED, PLAYING }

    enum class Moment {
        NEVER,

        /** After a short while, so pages that are only passed through cost nothing. */
        SOON,
        NOW,

        /** When the player gave no file away after a moment. */
        IF_NOTHING_IS_FOUND,
    }

    /**
     * [mayPrepare] is false while battery or data is saved. That only stops what nobody asked for: whoever plays a video
     * wants to see it, and is most likely to want to keep it.
     */
    fun momentFor(cause: Cause, url: String, isRead: Boolean, isWanted: Boolean, mayPrepare: Boolean): Moment = when {
        !isWanted || isRead -> Moment.NEVER
        MediaDetector.isVideoPage(url) -> if (cause == Cause.PLAYING) Moment.NOW else if (mayPrepare) Moment.SOON else Moment.NEVER
        cause == Cause.PLAYING && !MediaDetector.isLinkSite(url) && url.startsWith("http") -> Moment.IF_NOTHING_IS_FOUND
        else -> Moment.NEVER
    }

    private val youTubeId = Regex("(?:[?&]v=|youtu\\.be/|/shorts/|/live/|/embed/)([\\w-]{6,})")

    /** What is the same as long as the page shows the same video. YouTube changes the rest of its address at will. */
    fun nameOf(url: String): String {
        val page = url.substringBefore('#')
        val host = hostOf(page)
        if (host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")) youTubeId.find(page)?.let { return "youtube:${it.groupValues[1]}" }
        return page
    }
}
