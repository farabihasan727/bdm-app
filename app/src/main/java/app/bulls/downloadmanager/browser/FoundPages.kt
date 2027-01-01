package app.bulls.downloadmanager.browser

/**
 * What was read from the last videos, so going back to one of them shows its qualities at once. The links in it go stale
 * after some hours. Only in memory, and apart for incognito.
 */
class FoundPages(private val now: () -> Long = System::currentTimeMillis) {
    private class Entry(val at: Long, val page: PageSearch.Found)

    private val entries = object : LinkedHashMap<Pair<String, Boolean>, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Pair<String, Boolean>, Entry>) = size > MOST
    }

    fun get(name: String, isIncognito: Boolean): PageSearch.Found? = entries[name to isIncognito]?.takeIf { now() - it.at < FRESH }?.page

    fun put(name: String, isIncognito: Boolean, page: PageSearch.Found) {
        entries[name to isIncognito] = Entry(now(), page)
    }

    private companion object {
        const val MOST = 12
        const val FRESH = 60 * 60 * 1000L
    }
}
