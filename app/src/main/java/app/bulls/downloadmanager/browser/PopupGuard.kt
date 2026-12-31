package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.extractor.CookieFile
import app.bulls.downloadmanager.util.hostOf

/** Decides whether a new window or a jump to another site is what the user wanted. */
object PopupGuard {
    /** Sign-in windows that break when they are blocked. */
    private val signInHosts = listOf(
        "accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com",
        "www.facebook.com", "m.facebook.com", "api.twitter.com", "discord.com", "github.com",
    )

    /** [tappedLink] is the visible link the user touched a moment ago, or null. */
    fun allowsWindow(target: String, page: String, tappedLink: String?): Boolean {
        val host = hostOf(target)
        if (host.isEmpty()) return false
        if (sameSite(host, hostOf(page))) return true
        if (host in signInHosts && Regex("oauth|login|signin|auth", RegexOption.IGNORE_CASE).containsMatchIn(target)) return true
        return tappedLink != null && sameSite(host, hostOf(tappedLink))
    }

    fun sameSite(first: String, second: String) =
        first.isNotEmpty() && second.isNotEmpty() && CookieFile.baseDomain(first) == CookieFile.baseDomain(second)
}
