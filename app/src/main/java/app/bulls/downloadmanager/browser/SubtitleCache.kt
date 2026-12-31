package app.bulls.downloadmanager.browser

/** The text of subtitles that were seen on pages, in memory only. The oldest go first. */
class SubtitleCache {
    private val texts = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > MAX_FILES
    }

    @Synchronized
    fun put(url: String, text: String) {
        if (text.length <= MAX_LETTERS) texts[url] = text
    }

    @Synchronized
    fun get(url: String): String? = texts[url]

    private companion object {
        const val MAX_FILES = 40
        const val MAX_LETTERS = 600_000
    }
}
