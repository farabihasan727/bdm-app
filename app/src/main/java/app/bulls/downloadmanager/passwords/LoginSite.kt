package app.bulls.downloadmanager.passwords

import java.net.URI

/** Decides which website a password belongs to. Everything that saves or fills a password goes through here. */
object LoginSite {
    /**
     * The name a sign-in is stored under, such as example.com, or null when no password may be saved or filled there.
     * Only https, and only this exact host: m.example.com is another site. "www." is left out, because it always belongs
     * to the same owner. A special port stays part of the name.
     */
    fun of(address: String): String? {
        val uri = try {
            URI(address)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.trimEnd('.')?.removePrefix("www.")
        // Pages that Google Translate passes on are Google's, whatever they look like.
        if (host.isNullOrEmpty() || host.endsWith(".translate.goog")) return null
        return if (uri.port == -1 || uri.port == HTTPS) host else "$host:${uri.port}"
    }

    /** What the user typed into the form, as an address. Null when it is not a website with https. */
    fun addressOf(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val address = if ("://" in text) text else "https://$text"
        val site = of(address) ?: return null
        return if ('.' in site) originOf(address) else null
    }

    /** Without the path, which can hold private things such as a key from an e-mail. */
    fun originOf(address: String): String {
        val uri = URI(address)
        return "https://${uri.host.lowercase()}" + if (uri.port == -1 || uri.port == HTTPS) "" else ":${uri.port}"
    }

    private const val HTTPS = 443
}
