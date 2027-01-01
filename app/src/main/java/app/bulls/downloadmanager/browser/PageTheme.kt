package app.bulls.downloadmanager.browser

import android.content.Context
import android.view.ContextThemeWrapper
import android.webkit.WebSettings
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import app.bulls.downloadmanager.R

/** How websites look: like the app, or always the same. */
enum class PageMode(val label: String) { APP("Like the app"), LIGHT("Light"), DARK("Dark") }

/** [isForced] also darkens sites that have no dark colours of their own. */
data class PageTheme(val isDark: Boolean, val isForced: Boolean) {
    /** Chrome's part of the app reads from here whether a page may use its dark colours. */
    fun dress(context: Context): Context = ContextThemeWrapper(context, if (isDark) R.style.Pages_Dark else R.style.Pages_Light)

    fun apply(settings: WebSettings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, isDark && isForced)
    }

    companion object {
        fun of(mode: PageMode, isAppDark: Boolean) = PageTheme(if (mode == PageMode.APP) isAppDark else mode == PageMode.DARK, isForced = mode == PageMode.DARK)
    }
}
