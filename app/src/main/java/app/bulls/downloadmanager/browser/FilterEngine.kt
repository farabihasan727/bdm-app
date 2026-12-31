package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.extractor.CookieFile

enum class ResourceType { SCRIPT, IMAGE, STYLESHEET, FONT, MEDIA, SUBDOCUMENT, OTHER }

/** Matches addresses against EasyList-style rules. Built once, then only read, so any thread may use it. */
class FilterEngine(lines: Sequence<String>) {
    private class Rule(
        val pattern: String,
        val hostAnchor: Boolean,
        val startAnchor: Boolean,
        val endAnchor: Boolean,
        /** null = any site, true = only third-party, false = only first-party. */
        val thirdParty: Boolean?,
        val types: Set<ResourceType>?,
        val notTypes: Set<ResourceType>,
        val onDomains: Set<String>,
        val notOnDomains: Set<String>,
    ) {
        /** The plain text at the start of the pattern. An address without it cannot match. */
        val lead = pattern.takeWhile { it != '*' && it != '^' }
    }

    private val blockedHosts = HashSet<String>()
    private val blockRules = HashMap<String, MutableList<Rule>>()
    private val allowRules = HashMap<String, MutableList<Rule>>()
    var ruleCount = 0
        private set

    init {
        lines.forEach(::addLine)
    }

    fun shouldBlock(url: String, host: String, pageHost: String, type: ResourceType): Boolean {
        val lowerUrl = url.lowercase()
        val thirdParty = pageHost.isNotEmpty() && CookieFile.baseDomain(host) != CookieFile.baseDomain(pageHost)
        val tokens = tokensOf(lowerUrl)
        val pageNames = namesOf(pageHost)
        val blocked = hostBlocked(host) || matches(blockRules, tokens, lowerUrl, host, pageNames, thirdParty, type)
        return blocked && !matches(allowRules, tokens, lowerUrl, host, pageNames, thirdParty, type)
    }

    private fun hostBlocked(host: String): Boolean {
        var part = host
        while (part.contains('.')) {
            if (part in blockedHosts) return true
            part = part.substringAfter('.')
        }
        return false
    }

    /** Runs for every file of every page. Each word is looked up directly, so only the few rules with that word are read. */
    private fun matches(
        rules: Map<String, List<Rule>>,
        tokens: List<String>,
        url: String,
        host: String,
        pageNames: List<String>,
        thirdParty: Boolean,
        type: ResourceType,
    ): Boolean {
        for (token in tokens) {
            val found = rules[token] ?: continue
            for (rule in found) {
                if ((rule.thirdParty == null || rule.thirdParty == thirdParty) &&
                    (rule.types == null || type in rule.types) && type !in rule.notTypes &&
                    (rule.onDomains.isEmpty() || isOn(pageNames, rule.onDomains)) &&
                    (rule.notOnDomains.isEmpty() || !isOn(pageNames, rule.notOnDomains)) &&
                    matchesPattern(rule, url, host)
                ) {
                    return true
                }
            }
        }
        return false
    }

    /** m.example.com gives m.example.com, example.com and com. A rule for one of them is a rule for the page. */
    private fun namesOf(host: String): List<String> {
        val names = ArrayList<String>(4)
        var part = host
        while (true) {
            names += part
            val dot = part.indexOf('.')
            if (dot < 0) return names
            part = part.substring(dot + 1)
        }
    }

    // Some rules name hundreds of sites, so the page is looked up in the rule and not the other way round.
    private fun isOn(pageNames: List<String>, domains: Set<String>): Boolean {
        for (name in pageNames) if (name in domains) return true
        return false
    }

    private fun addLine(raw: String) {
        var line = raw.trim()
        if (line.isEmpty() || line[0] == '!' || line[0] == '[' || line.contains("##") || line.contains("#@#") ||
            line.contains("#?#") || line.contains("#$#")
        ) {
            return
        }
        // Plain "0.0.0.0 host" lists also work.
        if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) line = "||${line.substringAfter(' ').trim()}^"
        val allow = line.startsWith("@@")
        if (allow) line = line.substring(2)

        var options = ""
        val dollar = line.lastIndexOf('$')
        if (dollar > 0 && OPTIONS.matches(line.substring(dollar + 1))) {
            options = line.substring(dollar + 1)
            line = line.substring(0, dollar)
        }
        if (line.length > 1 && line.startsWith("/") && line.endsWith("/")) return // Regular expressions are too slow here.

        var thirdParty: Boolean? = null
        val types = HashSet<ResourceType>()
        val notTypes = HashSet<ResourceType>()
        var onDomains = emptySet<String>()
        var notOnDomains = emptySet<String>()
        for (option in options.split(',').filter { it.isNotEmpty() }) {
            when (option) {
                "third-party", "3p" -> thirdParty = true
                "~third-party", "1p" -> thirdParty = false
                "match-case", "important", "all" -> Unit
                else -> if (option.startsWith("domain=")) {
                    val names = option.removePrefix("domain=").split('|')
                    onDomains = names.filterTo(HashSet()) { !it.startsWith("~") }
                    notOnDomains = names.filter { it.startsWith("~") }.mapTo(HashSet()) { it.drop(1) }
                } else {
                    val type = typeNames[option.removePrefix("~")] ?: return // An option this engine cannot honour.
                    if (option.startsWith("~")) notTypes += type else types += type
                }
            }
        }

        val hostAnchor = line.startsWith("||")
        if (hostAnchor) line = line.substring(2)
        val startAnchor = !hostAnchor && line.startsWith("|")
        if (startAnchor) line = line.substring(1)
        val endAnchor = line.endsWith("|")
        if (endAnchor) line = line.dropLast(1)
        line = line.trim('*').lowercase()
        if (line.length < 3) return
        ruleCount++

        val plainHost = line.removeSuffix("^")
        if (!allow && hostAnchor && options.isEmpty() && line.endsWith("^") && HOST.matches(plainHost)) {
            blockedHosts += plainHost
            return
        }
        val rule = Rule(
            line, hostAnchor, startAnchor, endAnchor, thirdParty, types.ifEmpty { null }, notTypes, onDomains, notOnDomains,
        )
        (if (allow) allowRules else blockRules).getOrPut(indexToken(line, hostAnchor || startAnchor, endAnchor)) { ArrayList(1) } += rule
    }

    /** The longest word that must appear whole in any matching address. Rules are looked up by it. */
    private fun indexToken(pattern: String, anchoredStart: Boolean, anchoredEnd: Boolean): String {
        var best = ""
        for (match in WORD.findAll(pattern)) {
            val before = pattern.getOrNull(match.range.first - 1)
            val after = pattern.getOrNull(match.range.last + 1)
            val edgeBefore = if (before == null) anchoredStart else before != '*'
            val edgeAfter = if (after == null) anchoredEnd else after != '*'
            if (edgeBefore && edgeAfter && match.value.length > best.length && match.value !in COMMON) best = match.value
        }
        return best
    }

    /** The same words as [WORD] finds, but several times faster. The empty one stands for rules without a word. */
    private fun tokensOf(url: String): List<String> {
        val words = ArrayList<String>(16)
        var start = -1
        for (i in 0..url.length) {
            val isPart = i < url.length && (url[i] in 'a'..'z' || url[i] in '0'..'9')
            if (isPart) {
                if (start < 0) start = i
            } else if (start >= 0) {
                if (i - start >= 2) url.substring(start, i).let { if (it !in words) words += it }
                start = -1
            }
        }
        words += ""
        return words
    }

    private fun matchesPattern(rule: Rule, url: String, host: String): Boolean {
        val pattern = rule.pattern
        if (rule.hostAnchor) {
            val hostStart = url.indexOf("://") + 3
            var position = hostStart
            val hostEnd = hostStart + host.length
            while (position < hostEnd) {
                if (matchAt(pattern, 0, url, position, rule.endAnchor)) return true
                val dot = url.indexOf('.', position)
                if (dot < 0 || dot >= hostEnd) return false
                position = dot + 1
            }
            return false
        }
        if (rule.startAnchor) return matchAt(pattern, 0, url, 0, rule.endAnchor)
        var start = url.indexOf(rule.lead)
        while (start >= 0 && start < url.length) {
            if (matchAt(pattern, 0, url, start, rule.endAnchor)) return true
            start = url.indexOf(rule.lead, start + 1)
        }
        return false
    }

    private fun matchAt(pattern: String, patternStart: Int, url: String, urlStart: Int, endAnchor: Boolean): Boolean {
        var p = patternStart
        var u = urlStart
        while (p < pattern.length) {
            when (val c = pattern[p]) {
                '*' -> {
                    for (next in u..url.length) if (matchAt(pattern, p + 1, url, next, endAnchor)) return true
                    return false
                }
                '^' -> {
                    if (u == url.length) return p == pattern.length - 1
                    val x = url[u]
                    if (x.isLetterOrDigit() || x == '_' || x == '-' || x == '.' || x == '%') return false
                    u++
                }
                else -> {
                    if (u >= url.length || url[u] != c) return false
                    u++
                }
            }
            p++
        }
        return !endAnchor || u == url.length
    }

    companion object {
        private val HOST = Regex("[a-z0-9.-]+\\.[a-z0-9-]+")
        private val OPTIONS = Regex("^[~\\w,=|.\\-*]+$")
        private val WORD = Regex("[a-z0-9]{2,}")
        private val COMMON = setOf("http", "https", "www", "com", "net", "org", "html", "php")
        private val imageFiles = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif")
        private val fontFiles = setOf("woff", "woff2", "ttf", "otf")
        private val mediaFiles = setOf("mp4", "webm", "mp3", "m4a", "m3u8", "ts", "m4s")
        private val typeNames = mapOf(
            "script" to ResourceType.SCRIPT,
            "image" to ResourceType.IMAGE,
            "stylesheet" to ResourceType.STYLESHEET,
            "font" to ResourceType.FONT,
            "media" to ResourceType.MEDIA,
            "subdocument" to ResourceType.SUBDOCUMENT,
            "xmlhttprequest" to ResourceType.OTHER,
            "other" to ResourceType.OTHER,
            "websocket" to ResourceType.OTHER,
            "ping" to ResourceType.OTHER,
        )

        fun guessType(url: String, accept: String?): ResourceType {
            val extension = url.substringBefore('#').substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return when {
                extension == "js" || extension == "mjs" -> ResourceType.SCRIPT
                extension == "css" || accept?.startsWith("text/css") == true -> ResourceType.STYLESHEET
                extension in imageFiles || accept?.startsWith("image/") == true ->
                    ResourceType.IMAGE
                extension in fontFiles -> ResourceType.FONT
                extension in mediaFiles -> ResourceType.MEDIA
                accept?.startsWith("text/html") == true -> ResourceType.SUBDOCUMENT
                else -> ResourceType.OTHER
            }
        }
    }
}
