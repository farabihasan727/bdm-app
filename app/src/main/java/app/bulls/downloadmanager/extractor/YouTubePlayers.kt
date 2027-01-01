package app.bulls.downloadmanager.extractor

import app.bulls.downloadmanager.util.hostOf

/**
 * YouTube answers each of its own players differently, and switches parts of its service off for some of them without
 * warning. So there is an order in which they are tried.
 */
object YouTubePlayers {
    /** Its links work as they are. For the others a puzzle has to be solved first, which takes a phone many seconds. */
    const val FAST = "visionos"

    private val OTHER_MAY_HELP = listOf("403", "requested format is not available", "only images", "needs to be reloaded", "no longer supported", "no video formats")
    private val NO_NETWORK = listOf("no address associated", "name resolution", "network is unreachable", "timed out")

    /** Null is yt-dlp's own choice. */
    fun orderFor(url: String): List<String?> = if (isYouTube(url)) listOf(FAST, null, "web_embedded,default", "tv") else listOf(null)

    fun isYouTube(url: String): Boolean {
        val host = hostOf(url)
        return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    }

    /** [message] is why [player] did not work. */
    fun mayTryNext(player: String?, message: String): Boolean {
        val text = message.lowercase()
        return if (player == FAST) NO_NETWORK.none { it in text } else OTHER_MAY_HELP.any { it in text }
    }
}
