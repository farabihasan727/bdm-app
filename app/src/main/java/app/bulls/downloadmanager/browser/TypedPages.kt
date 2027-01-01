package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.util.hostOf

/** Finds pages that were visited before, while the user types. */
object TypedPages {
    private const val SHOWN = 4

    /** [pages] has the newest first. A site whose name begins with [typed] comes before a page that only mentions it. */
    fun suggest(pages: List<SavedPage>, typed: String): List<SavedPage> {
        val words = typed.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return pages.filter { page -> words.all { it in page.url.lowercase() || it in page.title.lowercase() } }
            .distinctBy { it.url.substringBefore('#').trimEnd('/') }
            .sortedBy { if (hostOf(it.url).removePrefix("www.").removePrefix("m.").startsWith(words[0])) 0 else 1 }
            .take(SHOWN)
    }
}
