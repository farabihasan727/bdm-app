package app.bulls.downloadmanager.extractor

import app.bulls.downloadmanager.util.hostOf

/** Writes browser cookies in the text format yt-dlp reads. */
object CookieFile {
    fun build(url: String, cookieHeader: String): String {
        val domain = "." + baseDomain(hostOf(url))
        val expires = System.currentTimeMillis() / 1000 + 86_400
        return buildString {
            append("# Netscape HTTP Cookie File\n")
            cookieHeader.split(';').forEach { part ->
                val name = part.substringBefore('=').trim()
                val value = part.substringAfter('=', "").trim()
                if (name.isNotEmpty()) append("$domain\tTRUE\t/\tTRUE\t$expires\t$name\t$value\n")
            }
        }
    }

    fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val twoPartEnding = parts[parts.size - 2] in setOf("co", "com", "net", "org", "gov", "ac", "edu") && parts.last().length == 2
        return parts.takeLast(if (twoPartEnding) 3 else 2).joinToString(".")
    }
}
