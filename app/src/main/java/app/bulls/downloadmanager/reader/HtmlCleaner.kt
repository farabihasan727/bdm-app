package app.bulls.downloadmanager.reader

/** What is left of a page: safe HTML, and the same words as plain paragraphs. */
class CleanText(
    val html: String,
    val paragraphs: List<String>,
    /** Program code and other text with fixed lines. */
    val fixedText: List<String>,
    /** Letters inside links. */
    val linkLetters: Int,
)

/**
 * Writes an article anew, with only the tags and attributes in the lists below. Nothing is copied through: every tag is
 * put together here, every address is checked, and every other "<" becomes plain text. So whatever a page sends, no
 * script, frame, form or "on..." attribute can come out at the other end.
 */
object HtmlCleaner {
    /** These go, and so does everything inside them. */
    private val dropped = setOf(
        "script", "style", "iframe", "noscript", "object", "svg", "math", "template", "canvas", "audio", "video", "textarea", "select",
        "button", "head", "title", "applet", "frameset", "noembed", "noframes", "xmp", "plaintext", "dialog", "map", "datalist",
    )

    /** Their text is no HTML. It ends only at their own closing tag. */
    private val rawText = setOf("script", "style", "iframe", "noscript", "textarea", "title", "noembed", "noframes", "xmp", "plaintext")

    private val kept = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "dl", "dt", "dd", "blockquote", "q", "cite", "pre", "code", "kbd", "samp", "var",
        "em", "strong", "b", "i", "u", "s", "del", "ins", "sub", "sup", "small", "mark", "abbr", "time", "br", "wbr", "hr", "a", "img", "picture", "source",
        "figure", "figcaption", "table", "thead", "tbody", "tfoot", "tr", "td", "th", "caption", "ruby", "rt", "rp", "bdi", "bdo", "details", "summary",
        "div", "section", "article", "span",
    )
    private val empty = setOf("br", "wbr", "hr", "img", "source")

    /** A new paragraph begins and ends with these. */
    private val blocks = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "dl", "dt", "dd", "blockquote", "pre", "hr", "figure", "figcaption", "table", "tr",
        "caption", "details", "summary", "div", "section", "article",
    )

    private val name = Regex("[A-Za-z0-9_:.\\u0080-\\uFFFF-]{1,120}")
    private val language = Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8}){0,3}")
    private val number = Regex("\\d{1,4}")
    private val web = Regex("https?://[^\\s\\u0000-\\u001f]+", RegexOption.IGNORE_CASE)
    private val picture = Regex("data:image/(png|jpe?g|gif|webp|avif|bmp|svg\\+xml)[;,][^\\s]+", RegexOption.IGNORE_CASE)
    private val choice = Regex("https?://\\S*[^,\\s](\\s+[\\d.]+[xw])?", RegexOption.IGNORE_CASE)
    private val mime = Regex("image/[a-z0-9.+-]{1,30}")
    private val media = Regex("[a-zA-Z0-9 :().,-]{1,200}")
    private val footnote = Regex("\\[\\s*[\\d০-৯a-z]{1,3}\\s*]")
    private val spaces = Regex("[\\s\\u00a0]+")
    private const val DEEPEST = 120

    fun clean(source: String): CleanText = Writer(source).run()

    private class Writer(private val source: String) {
        private val out = StringBuilder(source.length)
        private val open = ArrayList<String>()
        private val line = StringBuilder()
        private val paragraphs = ArrayList<String>()
        private val fixedText = ArrayList<String>()
        private var linkLetters = 0
        private var at = 0

        fun run(): CleanText {
            while (at < source.length) {
                if (source[at] != '<') text(source.indexOf('<', at).let { if (it < 0) source.length else it }) else tag()
            }
            while (open.isNotEmpty()) closeLast()
            endParagraph()
            return CleanText(out.toString(), paragraphs, fixedText, linkLetters)
        }

        private fun text(end: Int) {
            val piece = source.substring(at, end)
            at = end
            out.append(piece.replace(">", "&gt;"))
            val words = Entities.decode(piece)
            if ("pre" in open) {
                fixedText.add(words)
                return
            }
            line.append(words)
            if ("a" in open) linkLetters += words.count { it.isLetterOrDigit() }
        }

        private fun tag() {
            val next = source.getOrNull(at + 1)
            when {
                next != null && next.isAsciiLetter() -> openingTag()
                next == '/' && source.getOrNull(at + 2)?.isAsciiLetter() == true -> {
                    at += 2
                    val tag = tagName()
                    skipPast(">")
                    close(tag)
                }
                source.startsWith("<!--", at) -> skipPast("-->")
                next == '!' || next == '?' || next == '/' -> skipPast(">")
                else -> {
                    // Only a "less than" sign.
                    at++
                    out.append("&lt;")
                    line.append('<')
                }
            }
        }

        private fun openingTag() {
            at++
            val tag = tagName()
            val attributes = attributes()
            if (tag in dropped) return skipContent(tag)
            if (tag !in kept) return // The words inside an unknown tag stay.
            if (tag in blocks) endParagraph()
            if (tag == "br" || tag == "td" || tag == "th") line.append(' ')
            val given = keep(tag, attributes) ?: return
            if (tag !in empty && open.size >= DEEPEST) return
            out.append('<').append(tag)
            given.forEach { (key, value) -> out.append(' ').append(key).append("=\"").append(Entities.escape(value)).append('"') }
            out.append('>')
            if (tag !in empty) open.add(tag)
        }

        /** The attributes that stay. Null when the tag is of no use without the ones that go. */
        private fun keep(tag: String, given: Map<String, String>): Map<String, String>? {
            val result = LinkedHashMap<String, String>()
            fun take(key: String, rule: Regex) = given[key]?.trim()?.takeIf { rule.matches(it) }?.let { result[key] = it }
            given["dir"]?.lowercase()?.takeIf { it == "rtl" || it == "ltr" || it == "auto" }?.let { result["dir"] = it }
            take("lang", language)
            // Links to another place in the same article need these.
            take("id", name)
            when (tag) {
                "span" -> {
                    // Google Translate puts two of these around every sentence.
                    if (result["dir"] == "auto") result.remove("dir")
                    return result.ifEmpty { null }
                }
                "a" -> {
                    take("name", name)
                    val address = given["href"]?.trim().orEmpty()
                    if (web.matches(address) || (address.startsWith("#") && name.matches(address.drop(1)))) result["href"] = address
                    return result.ifEmpty { null }
                }
                "img" -> {
                    val address = given["src"]?.trim().orEmpty()
                    if (web.matches(address) || picture.matches(address)) result["src"] = address
                    sources(given)?.let { result["srcset"] = it }
                    if ("src" !in result && "srcset" !in result) return null
                    result["alt"] = given["alt"].orEmpty().take(500)
                    take("width", number)
                    take("height", number)
                    result["decoding"] = "async"
                }
                "source" -> {
                    result["srcset"] = sources(given) ?: return null
                    take("type", mime)
                    take("media", media)
                }
                "td", "th" -> {
                    take("colspan", number)
                    take("rowspan", number)
                }
                "ol" -> {
                    take("start", number)
                    if ("reversed" in given) result["reversed"] = ""
                }
                "li" -> take("value", number)
                "abbr" -> given["title"]?.let { result["title"] = it.take(200) }
            }
            return result
        }

        /** The list of sizes of one picture. One address that is not from the web makes the whole list useless. */
        private fun sources(given: Map<String, String>): String? {
            val list = given["srcset"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val parts = list.split(Regex(",\\s+")).map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }
            return if (parts.isNotEmpty() && parts.all { choice.matches(it) }) parts.joinToString(", ") else null
        }

        private fun close(tag: String) {
            if (tag !in open) return
            while (true) if (closeLast() == tag) return
        }

        private fun closeLast(): String {
            val tag = open.removeAt(open.lastIndex)
            out.append("</").append(tag).append('>')
            if (tag in blocks) endParagraph()
            return tag
        }

        private fun endParagraph() {
            val words = line.toString().replace(footnote, "").replace(spaces, " ").trim()
            line.clear()
            if (words.any { it.isLetterOrDigit() }) paragraphs.add(words)
        }

        private fun skipContent(tag: String) {
            if (tag in rawText) {
                val end = source.indexOf("</$tag", at, ignoreCase = true)
                at = if (end < 0) source.length else end
                if (end >= 0) skipPast(">")
                return
            }
            var depth = 1
            while (depth > 0 && at < source.length) {
                val next = source.indexOf('<', at)
                if (next < 0) break
                at = next + 1
                val closing = source.getOrNull(at) == '/'
                if (closing) at++
                if (source.getOrNull(at)?.isAsciiLetter() != true) continue
                val inner = tagName()
                if (closing) skipPast(">") else attributes()
                if (inner == tag) depth += if (closing) -1 else 1
            }
            if (depth > 0) at = source.length
        }

        private fun tagName(): String {
            val start = at
            while (at < source.length && !source[at].isBlank() && source[at] != '>' && source[at] != '/') at++
            return source.substring(start, at).lowercase()
        }

        /** Reads to the end of the tag. The first of two attributes with the same name counts, as in a browser. */
        private fun attributes(): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            while (at < source.length) {
                while (at < source.length && (source[at].isBlank() || source[at] == '/')) at++
                if (at >= source.length) break
                if (source[at] == '>') {
                    at++
                    break
                }
                val start = at++
                while (at < source.length && !source[at].isBlank() && source[at] != '=' && source[at] != '>' && source[at] != '/') at++
                val key = source.substring(start, at).lowercase()
                while (at < source.length && source[at].isBlank()) at++
                val value = if (source.getOrNull(at) == '=') value() else ""
                if (key !in result) result[key] = value
            }
            return result
        }

        private fun value(): String {
            at++
            while (at < source.length && source[at].isBlank()) at++
            val quote = source.getOrNull(at)
            val start: Int
            val end: Int
            if (quote == '"' || quote == '\'') {
                start = at + 1
                end = source.indexOf(quote, start).let { if (it < 0) source.length else it }
                at = (end + 1).coerceAtMost(source.length)
            } else {
                start = at
                while (at < source.length && !source[at].isBlank() && source[at] != '>') at++
                end = at
            }
            return Entities.decode(source.substring(start, end))
        }

        private fun skipPast(mark: String) {
            val end = source.indexOf(mark, at)
            at = if (end < 0) source.length else end + mark.length
        }
    }

    /** What HTML takes for a space. */
    private fun Char.isBlank() = this == ' ' || this == '\n' || this == '\t' || this == '\r' || this == '\u000c'
    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'
}

/** The few names that browsers use when they write a page as text. */
internal object Entities {
    private val pattern = Regex("&(#[xX][0-9a-fA-F]{1,6}|#\\d{1,7}|amp|lt|gt|quot|apos|nbsp);")

    fun decode(text: String): String = if ('&' !in text) text else pattern.replace(text) { match ->
        when (val name = match.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> "\u00a0"
            else -> {
                val code = if (name[1] == 'x' || name[1] == 'X') name.drop(2).toInt(16) else name.drop(1).toInt()
                if (Character.isValidCodePoint(code) && code > 0) String(Character.toChars(code)) else ""
            }
        }
    }

    fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
