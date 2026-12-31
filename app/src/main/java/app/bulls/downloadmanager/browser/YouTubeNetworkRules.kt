package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.util.hostOf

enum class YouTubeVerdict { ALLOW, BLOCK, NOT_YOUTUBE }

/**
 * Exact rules for YouTube pages, checked before the general filter list. ALLOW also overrules that list, because one
 * wrong block here stops every video.
 */
object YouTubeNetworkRules {
    private val playbackHosts = listOf("googlevideo.com", "ytimg.com", "ggpht.com")
    private val adHosts = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com")
    private val adPaths = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_info")
    private val googleHosts = listOf("youtube.com", "youtube-nocookie.com", "google.com")

    fun isYouTube(host: String) = isOn(host, "youtube.com")

    fun check(url: String, pageHost: String): YouTubeVerdict {
        if (!isYouTube(pageHost)) return YouTubeVerdict.NOT_YOUTUBE
        val host = hostOf(url)
        if (playbackHosts.any { isOn(host, it) }) return YouTubeVerdict.ALLOW
        if (adHosts.any { isOn(host, it) }) return YouTubeVerdict.BLOCK
        val path = "/" + url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
        if (isYouTube(host) && path.startsWith("/youtubei/")) return YouTubeVerdict.ALLOW
        if (googleHosts.any { isOn(host, it) } && adPaths.any { path.startsWith(it) }) return YouTubeVerdict.BLOCK
        return YouTubeVerdict.NOT_YOUTUBE
    }

    private fun isOn(host: String, domain: String) = host == domain || host.endsWith(".$domain")
}
