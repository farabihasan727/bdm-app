package app.bulls.downloadmanager.webapp

/** A picture that a site offers as its icon. [size] is the longer side, 0 when the site does not say. */
data class SiteIcon(val url: String, val size: Int, val isMaskable: Boolean = false)

object SiteIcons {
    /** Sharp enough for a home screen. More only costs data. */
    const val GOOD = 192

    /** Reads "180x180 192x192". The word "any" has no size. */
    fun sizeOf(text: String): Int = text.lowercase().split(' ').maxOfOrNull { it.substringBefore('x').toIntOrNull() ?: 0 } ?: 0

    /** The order in which they are tried. Not every one can be loaded and read. */
    fun bestFirst(icons: List<SiteIcon>): List<SiteIcon> {
        val readable = icons.filterNot { it.url.substringBefore('#').substringBefore('?').endsWith(".svg", ignoreCase = true) }
        val (sharp, small) = readable.partition { it.size >= GOOD }
        return sharp.sortedWith(compareBy({ it.size }, { !it.isMaskable })) + small.sortedWith(compareBy({ -it.size }, { !it.isMaskable }))
    }
}
