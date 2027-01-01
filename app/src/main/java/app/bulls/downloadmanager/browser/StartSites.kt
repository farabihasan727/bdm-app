package app.bulls.downloadmanager.browser

import androidx.compose.runtime.Immutable

@Immutable
data class SavedPage(val url: String, val title: String)

/** A website on the start page. */
@Immutable
data class StartSite(val name: String, val url: String)

/** Chooses what stands on the start page. */
object StartSites {
    const val MOST = 8

    val usual = listOf(
        StartSite("Google", "https://www.google.com"), StartSite("YouTube", "https://m.youtube.com"), StartSite("Facebook", "https://m.facebook.com"),
        StartSite("Instagram", "https://www.instagram.com"), StartSite("TikTok", "https://www.tiktok.com"), StartSite("Dailymotion", "https://www.dailymotion.com"),
        StartSite("Wikipedia", "https://www.wikipedia.org"), StartSite("Reddit", "https://www.reddit.com"),
    )

    /** Each website once: first the bookmarks, then the sites with the most pages in the history, then the [usual] ones. */
    fun pick(bookmarks: List<SavedPage>, history: List<SavedPage>, usual: List<StartSite>): List<StartSite> {
        val known = usual.associateBy { TabGroups.siteOf(it.url) }
        val chosen = LinkedHashMap<String, StartSite>()
        bookmarks.forEach { page ->
            val site = TabGroups.siteOf(page.url)
            if (site.isNotEmpty()) chosen.putIfAbsent(site, StartSite(page.title.ifBlank { nameOf(site) }, page.url))
        }
        history.groupBy { TabGroups.siteOf(it.url) }.filterKeys { it.isNotEmpty() }.entries.sortedByDescending { it.value.size }.forEach { (site, pages) ->
            chosen.putIfAbsent(site, known[site] ?: StartSite(nameOf(site), firstPage(pages.first().url)))
        }
        known.forEach { (site, one) -> chosen.putIfAbsent(site, one) }
        return chosen.values.take(MOST)
    }

    fun lastPages(history: List<SavedPage>, most: Int = 3): List<SavedPage> =
        history.filter { TabGroups.siteOf(it.url).isNotEmpty() }.distinctBy { TabGroups.siteOf(it.url) }.take(most)

    private fun firstPage(url: String) = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#') + "/"

    /** "YouTube" for youtube.com. */
    fun nameOf(site: String): String = usual.firstOrNull { TabGroups.siteOf(it.url) == site }?.name ?: if (site.first().isDigit() && site.last().isDigit()) site else site.substringBefore('.').replaceFirstChar(Char::uppercase)
}
