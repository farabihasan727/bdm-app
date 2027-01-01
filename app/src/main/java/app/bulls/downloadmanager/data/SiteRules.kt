package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable

/** What the user has chosen for single sites. A site is its host name, with or without "www.". */
@Immutable
data class SiteRules(
    val adsAllowed: Set<String> = emptySet(),
    /** BDM changes and blocks nothing on these sites, because something there broke. */
    val compatible: Set<String> = emptySet(),
    /** Sites that forbid to select and copy, although the user wants to. */
    val copyFree: Set<String> = emptySet(),
) {
    fun isCompatible(host: String): Boolean = nameOf(host) in compatible
    fun blocksAds(host: String): Boolean = nameOf(host) !in adsAllowed && !isCompatible(host)
    fun freesCopy(host: String): Boolean = nameOf(host) in copyFree && !isCompatible(host)
    fun isUsual(host: String): Boolean = this == without(host)

    fun withAds(host: String, areBlocked: Boolean): SiteRules = copy(adsAllowed = adsAllowed.with(host, !areBlocked))
    fun withCompatible(host: String, isOn: Boolean): SiteRules = copy(compatible = compatible.with(host, isOn))
    fun withCopy(host: String, isFree: Boolean): SiteRules = copy(copyFree = copyFree.with(host, isFree))
    fun without(host: String): SiteRules = withAds(host, true).withCompatible(host, false).withCopy(host, false)

    /** The addresses on which a page gets the script for copying as soon as it starts. */
    val copyOrigins: Set<String>
        get() = (copyFree - compatible).flatMapTo(mutableSetOf()) { listOf("https://$it", "https://www.$it", "http://$it", "http://www.$it") }

    private fun Set<String>.with(host: String, isIn: Boolean): Set<String> {
        val name = nameOf(host)
        return if (name.isEmpty()) this else if (isIn) this + name else this - name
    }

    private companion object {
        fun nameOf(host: String) = host.lowercase().removePrefix("www.")
    }
}
