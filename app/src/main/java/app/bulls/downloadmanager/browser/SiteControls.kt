package app.bulls.downloadmanager.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.data.SiteRules

/** The rules for single sites. What is chosen in an incognito tab is never saved, because it would tell which sites were open. */
@Stable
class SiteControls(private val save: ((SiteRules) -> SiteRules) -> Unit) {
    private var usual by mutableStateOf(SiteRules())

    /** Null while the incognito tabs use the same rules as the others. */
    private var secret by mutableStateOf<SiteRules?>(null)
    private val early = mutableListOf<(SiteRules) -> SiteRules>()
    private var isLoaded = false

    /** Also called by WebView's network threads. */
    fun of(isIncognito: Boolean): SiteRules = if (isIncognito) secret ?: usual else usual

    fun load(rules: SiteRules) {
        usual = early.fold(rules) { all, edit -> edit(all) }
        early.clear()
        isLoaded = true
    }

    fun change(isIncognito: Boolean, edit: (SiteRules) -> SiteRules) {
        if (isIncognito) {
            secret = edit(of(true))
            return
        }
        if (!isLoaded) early += edit
        usual = edit(usual)
        save(edit)
    }

    /** The last incognito tab has closed. */
    fun forgetIncognito() {
        secret = null
    }
}
