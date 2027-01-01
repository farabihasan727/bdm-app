package app.bulls.downloadmanager.reader

import app.bulls.downloadmanager.browser.MediaDetector
import app.bulls.downloadmanager.browser.TranslateProxy
import app.bulls.downloadmanager.util.hostOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The text of one page, checked and ready to show. */
data class Article(
    /** The page it comes from, as the tab names it. */
    val address: String,
    val title: String,
    val site: String,
    val author: String,
    /** Safe HTML from [HtmlCleaner]. */
    val html: String,
    val paragraphs: List<String>,
    /** Language code from the page, or from the letters. Empty when unknown. */
    val language: String,
    val isRightToLeft: Boolean,
    val words: Int,
) {
    val minutes: Int get() = ((words + WORDS_A_MINUTE - 1) / WORDS_A_MINUTE).coerceAtLeast(1)
    val isBangla: Boolean get() = language == "bn"

    companion object {
        const val WORDS_A_MINUTE = 200
    }
}

/** Joins the two scripts to one function that leaves nothing behind in the page. */
object ReaderScript {
    /** Mozilla's file, letter by letter as they publish it, in app/src/main/assets. */
    const val MOZILLA = "readability.js"

    /** In app/src/main/scripts. */
    const val FILE = "reader.js"

    // "module" is hidden, because Mozilla's file would hand itself to a page that uses that name.
    fun join(mozilla: String, own: String) = "(function(){var module;\n$mozilla\n$own\nreturn bdmReadPage();})()"
}

object ArticleReader {
    private const val FEWEST_LETTERS = 300
    private const val LONGEST = 6_000_000
    private val spaces = Regex("\\s+")
    private val tag = Regex("<[^>]*>")
    private val blankLine = Regex("\\n\\s*\\n")
    private val searchPage = Regex(
        "(^|\\.)(google\\.[a-z.]+/(search|imgres|maps)|bing\\.com/(search|images|videos)|duckduckgo\\.com/(html/?|lite/?)?\\?|yahoo\\.com/search|" +
            "yandex\\.[a-z.]+/search|baidu\\.com/s\\?|search\\.brave\\.com/|ecosia\\.org/search|startpage\\.com/)",
        RegexOption.IGNORE_CASE,
    )

    /** False for pages that are known to be something else: the start page, search results and video sites. */
    fun mayBeArticle(address: String): Boolean {
        val page = TranslateProxy.original(address)
        if (!page.startsWith("http", ignoreCase = true) || MediaDetector.isLinkSite(page)) return false
        return !searchPage.containsMatchIn(page.substringAfter("://"))
    }

    /** Null when the page has no article. [answer] comes from the page, so nothing in it is trusted. Slow: not for the main thread. */
    fun read(answer: String?, address: String): Article? {
        if (answer == null || answer.length > LONGEST) return null
        val json = try {
            Json.parseToJsonElement(answer) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        fun field(name: String, longest: Int = 300) =
            (json[name] as? JsonPrimitive)?.contentOrNull.orEmpty().replace(spaces, " ").trim().take(longest)

        val clean = HtmlCleaner.clean((json["content"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        fun lettersOf(lines: List<String>) = lines.sumOf { line -> line.count { it.isLetterOrDigit() } }
        // Program code is no text to listen to. But some old pages are written in fixed lines from top to bottom.
        val fixed = if (lettersOf(clean.paragraphs) < FEWEST_LETTERS) clean.fixedText.joinToString("").split(blankLine).map { it.replace(spaces, " ").trim() } else emptyList()
        val all = clean.paragraphs + fixed.filter { line -> line.any { it.isLetterOrDigit() } }
        val letters = lettersOf(all)
        // Short texts are notices, and lists of links are front pages.
        if (letters < FEWEST_LETTERS || clean.linkLetters * 2 > letters) return null

        val host = hostOf(TranslateProxy.original(address)).removePrefix("www.")
        val site = field("siteName", 80).ifEmpty { host }
        val author = field("byline", 120).takeUnless { it.equals(site, ignoreCase = true) || it.startsWith("http") }.orEmpty()
        val title = withoutSite(field("title"), site).ifEmpty { host }
        // The headline and the author stand above the article already.
        val html = without(author, without(title, clean.html, "h[1-3]"), "p|div")
        val paragraphs = all.filterIndexed { index, line -> index > 3 || (line != title && line != author) }
        val sample = paragraphs.joinToString(" ")
        val script = Script.of(sample)
        return Article(
            address = address,
            title = title,
            site = site,
            author = author,
            html = html,
            paragraphs = paragraphs,
            language = script.language ?: field("lang", 20).substringBefore('-').lowercase().filter { it in 'a'..'z' }.takeIf { it.length in 2..3 && it != "bn" }.orEmpty(),
            isRightToLeft = script == Script.RIGHT_TO_LEFT || (script == Script.OTHER && field("dir", 5).equals("rtl", ignoreCase = true)),
            words = countWords(sample),
        )
    }

    /** Takes out the first [tags] element near the beginning, if [text] is all that it says. */
    private fun without(text: String, html: String, tags: String): String {
        if (text.isEmpty()) return html
        val start = html.take(text.length * 6 + 1500)
        val same = Regex("<($tags)(?: [^>]*)?>([^<]*(?:<(?!/?(?:$tags|img|picture))[^>]*>[^<]*)*)</\\1>").findAll(start)
            .firstOrNull { Entities.decode(it.groupValues[2].replace(tag, "")).replace(spaces, " ").trim() == text } ?: return html
        return html.removeRange(same.range)
    }

    /** "Headline - The Daily News" without the last part, which stands in the next line anyway. */
    private fun withoutSite(title: String, site: String): String {
        val short = title.removeSuffix(site).trimEnd()
        val sign = short.lastOrNull()
        return if (short.length < title.length && sign != null && sign in "-–—|·:»«") short.dropLast(1).trimEnd().ifEmpty { title } else title
    }

    /** Chinese and Japanese have no spaces. Two of their letters are about as long as one word. */
    fun countWords(text: String): Int {
        var words = 0
        var signs = 0
        var inside = false
        for (letter in text) {
            if (letter in '\u3040'..'\u30ff' || letter in '\u3400'..'\u9fff') {
                signs++
                inside = false
            } else if (letter.isWhitespace()) {
                inside = false
            } else if (!inside && letter.isLetterOrDigit()) {
                inside = true
                words++
            }
        }
        return words + (signs + 1) / 2
    }

    /** True when a page that Google Translate shows in Bangla still has long parts in another script. */
    fun isHalfTranslated(article: Article): Boolean {
        if (!TranslateProxy.isTranslated(article.address)) return false
        val long = article.paragraphs.filter { it.length > 60 }
        return long.isNotEmpty() && long.count { Script.of(it) != Script.BANGLA } * 5 > long.size
    }
}

/** The alphabet that most of a text uses. */
enum class Script(val language: String?) {
    BANGLA("bn"), RIGHT_TO_LEFT(null), OTHER(null);

    companion object {
        fun of(text: String): Script {
            var bangla = 0
            var rightToLeft = 0
            var other = 0
            for (letter in text) when {
                letter in '\u0980'..'\u09ff' -> bangla++
                letter in '\u0590'..'\u08ff' || letter in '\ufb1d'..'\ufdff' || letter in '\ufe70'..'\ufeff' -> rightToLeft++
                letter.isLetter() -> other++
            }
            return when {
                bangla > other && bangla >= rightToLeft -> BANGLA
                rightToLeft > other -> RIGHT_TO_LEFT
                else -> OTHER
            }
        }
    }
}
