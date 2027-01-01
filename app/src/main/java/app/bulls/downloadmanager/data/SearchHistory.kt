package app.bulls.downloadmanager.data

import app.bulls.downloadmanager.util.hostOf
import java.util.Locale

/** What the user typed into the search bars. Words from incognito tabs never get here. */
class SearchHistory(private val dao: BrowserDao) {
    fun recent() = dao.searches()

    /** The same words again only move to the top, also when their letters have another size. */
    suspend fun save(input: String) {
        val query = clean(input) ?: return
        dao.saveSearch(SearchEntry(fold(query), query))
    }

    suspend fun remove(entry: SearchEntry) = dao.removeSearch(entry.folded)

    suspend fun clear() = dao.clearSearches()

    companion object {
        private const val SHOWN = 20
        private const val LONGEST = 500
        private val spaces = Regex("\\s+")
        private val inner = Regex("^(about|javascript|file|data|blob|content|chrome|intent|view-source|android\\.resource):", RegexOption.IGNORE_CASE)
        private val address = Regex("^https?://", RegexOption.IGNORE_CASE)

        /** Without needless spaces. Null for what is no search and no address of a website. */
        fun clean(input: String): String? {
            val text = input.replace(spaces, " ").trim()
            if (text.isEmpty() || text.length > LONGEST || inner.containsMatchIn(text)) return null
            return text.takeUnless { address.containsMatchIn(it) && isPassage(it) }
        }

        /** Addresses that only lead to another one, or belong to this phone. */
        private fun isPassage(url: String): Boolean {
            val host = hostOf(url).removePrefix("www.")
            val rest = url.substringAfter("://")
            val path = "/" + rest.substringAfter('/', "")
            return when {
                // A name and a password in front of the address.
                '@' in rest.substringBefore('/').substringBefore('?').substringBefore('#') -> true
                host.isEmpty() || host == "localhost" || host.startsWith("127.") || host == "[::1]" -> true
                host.endsWith(".translate.goog") || host.startsWith("translate.google.") -> true
                host.startsWith("google.") -> path.startsWith("/url?")
                host == "l.facebook.com" || host == "lm.facebook.com" || host == "l.instagram.com" -> true
                else -> false
            }
        }

        fun fold(query: String): String = query.lowercase(Locale.ROOT)

        /** What fits to [typed], the newest first. Words that begin with it come before words that only contain it. */
        fun suggest(saved: List<SearchEntry>, typed: String): List<SearchEntry> {
            val part = fold(typed.replace(spaces, " ").trim())
            if (part.isEmpty()) return saved.take(SHOWN)
            val (first, others) = saved.filter { part in it.folded }.partition { it.folded.startsWith(part) }
            return (first + others).take(SHOWN)
        }
    }
}
