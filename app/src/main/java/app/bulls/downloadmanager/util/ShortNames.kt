package app.bulls.downloadmanager.util

private const val COUNT = "\\d[\\d.,]*(?: \\d+)?\\s?[KMB]?\\s(?:views?|reactions?|likes?|shares?|comments?|plays?)"
// Always two or more of them. "100 views of Dhaka" is a real name.
private val countsInFront = Regex("^$COUNT(?:\\s*[·•|,_-]?\\s*$COUNT)+\\s*[·•|:_-]*\\s*", RegexOption.IGNORE_CASE)

/**
 * Facebook puts "24K views · 386 reactions" in front of a video's name. In a list with one line for each file, nothing
 * else would be left to read. Only for showing: the file keeps its whole name.
 */
fun withoutCounts(name: String): String {
    val rest = name.replaceFirst(countsInFront, "")
    // Without the ending, because ".mp4" alone is no name either.
    return if (rest.substringBeforeLast('.').any(Char::isLetterOrDigit)) rest else name
}
