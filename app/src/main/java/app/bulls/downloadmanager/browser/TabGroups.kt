package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.extractor.CookieFile

/** Open pages of one website. [site] is empty for tabs without a page. */
data class TabGroup<T>(val site: String, val tabs: List<T>) {
    val isStack: Boolean get() = tabs.size > 1
}

/** Tabs of the same website stay together. */
object TabGroups {
    private val machine = Regex("[0-9.]+|.*:.*")

    /** "youtube.com" for the phone page and for the computer page. Empty without a website. */
    fun siteOf(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return ""
        val place = TranslateProxy.original(url).substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        val host = (if (place.startsWith("[")) place.substringBefore(']') + "]" else place.substringBefore(':')).lowercase()
        return if (machine.matches(host)) host else CookieFile.baseDomain(host)
    }

    /** Each group stands where its first tab is. */
    fun <T> of(tabs: List<T>, url: (T) -> String): List<TabGroup<T>> {
        val bySite = LinkedHashMap<Any, MutableList<T>>()
        tabs.forEachIndexed { index, tab -> bySite.getOrPut(siteOf(url(tab)).ifEmpty { index }) { mutableListOf() } += tab }
        return bySite.map { (site, group) -> TabGroup(site as? String ?: "", group) }
    }

    /** The order in which the tab overview shows them, so a swipe goes to the same neighbour. */
    fun inOrder(tabs: List<BrowserTab>, areGrouped: Boolean): List<BrowserTab> = if (areGrouped) of(tabs) { it.url }.flatMap { it.tabs } else tabs

    /** Empty tabs pile up quickly and hold nothing, so only one stays: the [selected] one, or else the newest. */
    fun <T> withOneEmpty(tabs: List<T>, selected: T?, isEmpty: (T) -> Boolean): List<T> {
        val stays = if (selected != null && isEmpty(selected)) selected else tabs.lastOrNull(isEmpty)
        return tabs.filter { !isEmpty(it) || it === stays }
    }
}
