package app.bulls.downloadmanager.extension

import androidx.compose.runtime.Immutable
import java.util.regex.PatternSyntaxException

enum class RunAt { START, END, IDLE }

/** A small program that changes websites, in the format of Tampermonkey and Greasemonkey. */
@Immutable
data class UserScript(
    val name: String,
    val description: String,
    val version: String,
    /** Regular expressions for the addresses on which it runs, and on which it does not. */
    val runsOn: List<String>,
    val notOn: List<String>,
    /** What the user may read about that, as the author wrote it. */
    val places: List<String>,
    val runAt: RunAt,
    val inFrames: Boolean,
    /** Addresses of other scripts that have to run before it. */
    val needs: List<String>,
    /** Abilities it asks for that this browser does not have. */
    val missing: List<String>,
    val code: String,
    /** The store page of an add-on. Empty for a script. */
    val source: String = "",
    /** What the user should know before adding it. */
    val notes: List<String> = emptyList(),
) {
    val isAddOn: Boolean get() = source.isNotEmpty()

    /** The same question as gm.js asks in the page. */
    fun isFor(address: String): Boolean {
        val page = address.substringBefore('#')
        return runsOn.any { fits(it, page) } && notOn.none { fits(it, page) }
    }

    private fun fits(rule: String, page: String): Boolean = try {
        Regex(rule).containsMatchIn(page)
    } catch (_: PatternSyntaxException) {
        false
    }

    companion object {
        /** Lines that only this browser writes. */
        internal const val SOURCE = "bulls-source"
        internal const val NOTE = "bulls-note"

        private val BLOCK = Regex("""//[ \t]*==UserScript==(.*?)//[ \t]*==/UserScript==""", RegexOption.DOT_MATCHES_ALL)
        private val LINE = Regex("""^//[ \t]*@(\S+)[ \t]*(.*)$""")
        private val MATCH = Regex("""^(\*|https?)://(\*|(?:\*\.)?[^/*]+)(/.*)$""")
        private val KNOWN = setOf(
            "none", "unsafeWindow", "GM_info", "GM_addStyle", "GM_getValue", "GM_setValue", "GM_deleteValue", "GM_listValues", "GM_openInTab", "GM_setClipboard", "GM_log",
        )

        /** Null when [code] does not say what it is and where it runs. */
        fun read(code: String): UserScript? {
            val block = BLOCK.find(code)?.groupValues?.get(1) ?: return null
            val says = block.lines().mapNotNull { LINE.find(it.trim()) }.groupBy({ it.groupValues[1] }, { it.groupValues[2].trim() })
            fun one(key: String) = says[key]?.firstOrNull().orEmpty()
            fun all(key: String) = says[key].orEmpty().filter { it.isNotEmpty() }
            val name = one("name").ifEmpty { return null }
            val runsOn = all("match").mapNotNull(::matchToRegex) + all("include").map(::includeToRegex)
            if (runsOn.isEmpty()) return null
            return UserScript(
                name = name,
                description = one("description"),
                version = one("version"),
                runsOn = runsOn,
                notOn = all("exclude").map(::includeToRegex) + all("exclude-match").mapNotNull(::matchToRegex),
                places = all("match") + all("include"),
                runAt = when (one("run-at")) {
                    "document-start" -> RunAt.START
                    "document-idle" -> RunAt.IDLE
                    else -> RunAt.END
                },
                inFrames = "noframes" !in says,
                needs = all("require"),
                // "GM.getValue" is the newer name of "GM_getValue".
                missing = all("grant").filter { it.replaceFirst("GM.", "GM_") !in KNOWN && !it.startsWith("window.") }.distinct(),
                code = code,
                source = one(SOURCE),
                notes = all(NOTE),
            )
        }

        /** Turns an address with stars into a regular expression. Null when it is no such pattern. */
        fun matchToRegex(pattern: String): String? {
            if (pattern == "<all_urls>") return "^https?://"
            val (scheme, host, path) = MATCH.find(pattern)?.destructured ?: return null
            val site = when {
                host == "*" -> "[^/]+"
                host.startsWith("*.") -> "(?:[^/?#]+\\.)?" + escape(host.drop(2))
                else -> escape(host)
            }
            val port = if (':' in host) "" else "(?::\\d+)?"
            return "^" + (if (scheme == "*") "https?" else scheme) + "://" + site + port + path.split("*").joinToString(".*", transform = ::escape) + "$"
        }

        /** The sites for which the page engine has to keep a program ready. "*" when that cannot be told from [places]. */
        fun originsOf(places: List<String>): Set<String> {
            val all = places.flatMap { place ->
                val (scheme, host) = MATCH.find(place)?.destructured ?: return setOf("*")
                if (host == "*") return setOf("*")
                val hosts = if (host.startsWith("*.")) listOf(host, host.drop(2)) else listOf(host)
                (if (scheme == "*") listOf("http", "https") else listOf(scheme)).flatMap { way -> hosts.map { "$way://$it" } }
            }
            return all.toSet().ifEmpty { setOf("*") }
        }

        /** The older and looser form, which may also be a regular expression between slashes. */
        fun includeToRegex(pattern: String): String {
            if (pattern.length > 2 && pattern.startsWith("/") && pattern.endsWith("/")) return pattern.substring(1, pattern.length - 1)
            return "^" + pattern.split("*").joinToString(".*", transform = ::escape).replaceFirst("\\.tld", "\\.[a-z]+(?:\\.[a-z]+)?") + "$"
        }

        /** Only signs that mean the same in Kotlin and in JavaScript. */
        private fun escape(text: String): String = buildString {
            for (c in text) {
                if (c in "\\^$.|?+()[]{}") append('\\')
                append(c)
            }
        }
    }
}
