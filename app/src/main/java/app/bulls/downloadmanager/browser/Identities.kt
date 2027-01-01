package app.bulls.downloadmanager.browser

/** What the browser says it is. Some sites look different then. An empty [agent] is the truth. */
enum class Identity(val label: String, val agent: String) {
    OWN("Usual", ""),
    IPHONE("iPhone", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"),
    FIREFOX("Firefox", "Mozilla/5.0 (Android 15; Mobile; rv:143.0) Gecko/143.0 Firefox/143.0"),
}

/** For people who build websites. All of it is off in a new app. */
data class DeveloperOptions(val pageTools: Boolean = false, val remote: Boolean = false, val agent: String = "")
