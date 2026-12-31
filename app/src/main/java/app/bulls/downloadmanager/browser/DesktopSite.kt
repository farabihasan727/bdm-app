package app.bulls.downloadmanager.browser

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/** What it takes to get the version of a site that computers see. */
object DesktopSite {
    /**
     * Most sites have one page that adapts to the width of the screen, whatever browser asks for it. This tells such a
     * page that the screen is as wide as a small laptop's.
     */
    const val WIDE_PAGE = """(function(){if(window.top!==window||window.__bullsWide)return;window.__bullsWide=true;
var wide='width=1100';function fix(){var all=document.getElementsByTagName('meta');for(var i=0;i<all.length;i++){var m=all[i];
if((m.getAttribute('name')||'').toLowerCase()==='viewport'&&m.getAttribute('content')!==wide)m.setAttribute('content',wide)}}
var watch=new MutationObserver(fix);watch.observe(document,{childList:true,subtree:true});fix();
document.addEventListener('DOMContentLoaded',function(){fix();watch.disconnect();
if(document.head)watch.observe(document.head,{childList:true,subtree:true,attributes:true,attributeFilter:['content']})})})();"""

    /** [chrome] is the version of the WebView on this phone. An invented one would look like an outdated browser later. */
    fun userAgent(chrome: String) = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"

    /**
     * m.example.com and en.m.example.org show the small version even to a computer. Null when the address has no such
     * part.
     */
    fun withoutMobilePart(url: String): String? {
        val match = Regex("(https?://)([^/:?#]+)(.*)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).matchEntire(url) ?: return null
        val (start, host, rest) = match.destructured
        val names = host.split('.')
        val at = when {
            names[0].lowercase() in setOf("m", "mobile") && names.size >= 3 -> 0
            // Wikipedia and its sister sites.
            names.size >= 4 && names[1].lowercase() == "m" -> 1
            else -> return null
        }
        return start + names.filterIndexed { i, _ -> i != at }.joinToString(".") + rest
    }

    /** Newer sites ask the browser with separate "client hints" and ignore the user agent. */
    class Hints {
        private var phone: UserAgentMetadata? = null

        fun apply(settings: WebSettings, desktop: Boolean) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
            try {
                if (!desktop) {
                    phone?.let { WebSettingsCompat.setUserAgentMetadata(settings, it) }
                    return
                }
                val own = phone ?: WebSettingsCompat.getUserAgentMetadata(settings).also { phone = it }
                val computer = UserAgentMetadata.Builder(own)
                    .setMobile(false)
                    .setPlatform("Windows")
                    .setPlatformVersion("10.0.0")
                    .setArchitecture("x86")
                    .setBitness(64)
                    .setModel("")
                    .build()
                WebSettingsCompat.setUserAgentMetadata(settings, computer)
            } catch (_: RuntimeException) {
                // Only a hint. The user agent and the page width still ask for the desktop version.
            }
        }
    }
}
