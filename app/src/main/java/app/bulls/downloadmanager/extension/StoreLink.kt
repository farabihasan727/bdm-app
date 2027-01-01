package app.bulls.downloadmanager.extension

import java.net.URI
import java.net.URISyntaxException

enum class Store(val label: String, val home: String) {
    CHROME("Chrome", "https://chromewebstore.google.com/category/extensions"),
    FIREFOX("Firefox", "https://addons.mozilla.org/android/"),
    EDGE("Edge", "https://microsoftedge.microsoft.com/addons/Microsoft-Edge-Extensions-Home"),
}

/** The page of one add-on in one of the three stores. */
data class StoreLink(val store: Store, val id: String) {
    /** The page without everything that is only for counting visitors. */
    val page: String
        get() = when (store) {
            Store.CHROME -> "https://chromewebstore.google.com/detail/$id"
            Store.FIREFOX -> "https://addons.mozilla.org/firefox/addon/$id/"
            Store.EDGE -> "https://microsoftedge.microsoft.com/addons/detail/$id"
        }

    val packageAddress: String
        get() = when (store) {
            Store.CHROME -> "https://clients2.google.com/service/update2/crx?response=redirect&prodversion=$BROWSER&acceptformat=crx3&x=id%3D$id%26uc"
            Store.FIREFOX -> "https://addons.mozilla.org/firefox/downloads/latest/$id/latest.xpi"
            Store.EDGE -> "https://edge.microsoft.com/extensionwebstorebase/v1/crx?response=redirect&prod=chromiumcrx&prodchannel=&x=id%3D$id%26installsource%3Dondemand%26uc"
        }

    /** Who must have signed the package. Firefox packages are no such files, but come over a safe connection. */
    val signer: String? get() = id.takeIf { store != Store.FIREFOX }

    companion object {
        /** Edge sends every phone away from its store, to its own app. A computer may look around. */
        fun wantsComputer(address: String): Boolean = address.startsWith("https://microsoftedge.microsoft.com/addons")

        /** Some add-ons are only handed out to a browser that is new enough. */
        private const val BROWSER = "150.0.0.0"
        private val CHROME_ID = Regex("[a-p]{32}")
        private val NAME = Regex("[\\w~@+{}%-][\\w.~@+{}%-]*")

        /** Null when [address] is no page of an add-on. */
        fun of(address: String): StoreLink? {
            val uri = try { URI(address.trim()) } catch (_: URISyntaxException) { return null }
            if (uri.scheme != "https") return null
            val parts = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            fun idAfter(word: String) = parts.drop(parts.indexOf(word) + 1).firstOrNull { CHROME_ID.matches(it) }.takeIf { word in parts }
            return when (uri.host) {
                "chromewebstore.google.com" -> idAfter("detail")?.let { StoreLink(Store.CHROME, it) }
                "chrome.google.com" -> if (parts.firstOrNull() == "webstore") idAfter("detail")?.let { StoreLink(Store.CHROME, it) } else null
                "microsoftedge.microsoft.com" -> if (parts.firstOrNull() == "addons") idAfter("detail")?.let { StoreLink(Store.EDGE, it) } else null
                "addons.mozilla.org" -> parts.getOrNull(parts.indexOf("addon") + 1)?.takeIf { "addon" in parts && NAME.matches(it) }?.let { StoreLink(Store.FIREFOX, it) }
                else -> null
            }
        }
    }
}
