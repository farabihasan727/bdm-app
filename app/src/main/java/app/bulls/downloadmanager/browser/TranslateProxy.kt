package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.util.hostOf

/**
 * Turns the address of a page into the one where Google Translate shows it, and back. It follows Google's own
 * description of "translate.goog" addresses. The rest of the address is kept letter by letter.
 */
object TranslateProxy {
    private const val SUFFIX = ".translate.goog"
    private const val PARAMETER = "_x_tr_"
    private const val LONGEST_LABEL = 63
    private val address = Regex("(https?)://([^/?#]*)([^?#]*)(?:\\?([^#]*))?(#.*)?", RegexOption.IGNORE_CASE)
    private val singleHyphen = Regex("(?<!-)-(?!-)")

    // Names on the home network, and names that belong to no website.
    private val localEndings = listOf(".local", ".lan", ".home", ".internal", ".localhost", ".home.arpa", ".test", ".invalid")

    private class Parts(val scheme: String, val host: String, val path: String, val query: List<String>, val fragment: String)

    private fun parse(url: String): Parts? {
        val match = address.matchEntire(url.trim()) ?: return null
        val (scheme, server, path, query, fragment) = match.destructured
        return Parts(scheme.lowercase(), server.lowercase().removeSuffix(if (scheme.equals("http", true)) ":80" else ":443"), path, query.split('&').filter { it.isNotEmpty() }, fragment)
    }

    fun isTranslated(url: String): Boolean = hostOf(url).endsWith(SUFFIX)

    /** Null when Google cannot reach the page: start page, files, IP addresses, special ports and the home network. */
    fun translate(url: String, language: String): String? {
        val parts = parse(url) ?: return null
        val host = parts.host.trimEnd('.')
        if (!Regex("([a-z0-9_]([a-z0-9_-]*[a-z0-9_])?\\.)+[a-z][a-z0-9-]*[a-z0-9]").matches(host)) return null
        if (localEndings.any { host.endsWith(it) } || host.endsWith(SUFFIX)) return null

        val marks = mutableListOf<String>()
        val isForeign = host.startsWith("xn--")
        var name = host.removePrefix("xn--").replace("-", "--").replace('.', '-')
        if (isForeign) {
            name = "0-$name"
            marks += "0"
        }
        // Two hyphens in this place are reserved for names in other alphabets.
        if (name.startsWith("--", 2)) {
            name = "1-$name"
            marks += "1"
        }
        var cut = (name.length - LONGEST_LABEL).coerceAtLeast(0)
        while (cut > 0 && name[cut] == '-') cut++

        val query = parts.query + listOfNotNull(
            if (parts.scheme == "http") "${PARAMETER}sch=http" else null,
            if (marks.isNotEmpty()) "${PARAMETER}enc=${marks.joinToString(",")}" else null,
            if (cut > 0) "${PARAMETER}hp=${name.take(cut)}" else null,
            "${PARAMETER}sl=auto", "${PARAMETER}tl=$language", "${PARAMETER}hl=$language",
        )
        return "https://${name.drop(cut)}$SUFFIX${parts.path.ifEmpty { "/" }}?${query.joinToString("&")}${parts.fragment}"
    }

    /** The address of the real page. Every other address comes back unchanged. */
    fun original(url: String): String {
        // This runs for every file that a page loads, so the usual case has to be quick.
        if (SUFFIX !in url) return url
        val parts = parse(url)?.takeIf { it.host.endsWith(SUFFIX) } ?: return url
        val given = parts.query.filter { it.startsWith(PARAMETER) }.associate { it.removePrefix(PARAMETER).substringBefore('=') to it.substringAfter('=', "") }
        val marks = given["enc"].orEmpty().replace("%2C", ",", ignoreCase = true).split(',')
        var name = given["hp"].orEmpty() + parts.host.removeSuffix(SUFFIX)
        if (name.isEmpty()) return url
        if ("1" in marks) name = name.removePrefix("1-")
        val isForeign = "0" in marks && name.startsWith("0-")
        if (isForeign) name = name.removePrefix("0-")
        val host = (if (isForeign) "xn--" else "") + name.replace(singleHyphen, ".").replace("--", "-")
        val query = parts.query.filterNot { it.startsWith(PARAMETER) }
        val scheme = if (given["sch"] == "http") "http" else "https"
        return "$scheme://$host${parts.path}${if (query.isEmpty()) "" else query.joinToString("&", "?")}${parts.fragment}"
    }

    /** The site a page really comes from. */
    fun realHost(url: String): String = hostOf(original(url))
}
