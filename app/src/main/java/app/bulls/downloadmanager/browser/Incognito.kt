package app.bulls.downloadmanager.browser

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * One private browsing session. It uses its own WebView profile, so its cookies and storage never mix with
 * normal tabs, and wiping it does not sign anyone out elsewhere.
 */
class IncognitoSession private constructor(private val profileName: String) {
    private val profile = ProfileStore.getInstance().getOrCreateProfile(profileName)
    val cookies: CookieManager get() = profile.cookieManager

    /** Must run before anything else touches the new WebView. */
    fun attach(webView: WebView) = WebViewCompat.setProfile(webView, profileName)

    /** Call after every WebView of this session has been destroyed. */
    fun wipe() {
        profile.cookieManager.removeAllCookies(null)
        profile.cookieManager.flush()
        profile.webStorage.deleteAllData()
        profile.geolocationPermissions.clearAll()
        try {
            ProfileStore.getInstance().deleteProfile(profileName)
        } catch (_: IllegalStateException) {
            // Android may keep the empty profile until the app restarts. deleteLeftovers() removes it then.
        }
    }

    companion object {
        private const val PREFIX = "incognito-"

        val isSupported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

        fun start(): IncognitoSession? =
            if (isSupported) IncognitoSession(PREFIX + System.currentTimeMillis()) else null

        /** Removes private data left behind when Android closed the app in the middle of a session. */
        fun deleteLeftovers() {
            try {
                if (!isSupported) return
                val store = ProfileStore.getInstance()
                store.allProfileNames.filter { it.startsWith(PREFIX) }.forEach { store.deleteProfile(it) }
            } catch (_: Exception) {
                // WebView is missing or being updated. The next start tries again.
            }
        }
    }
}
