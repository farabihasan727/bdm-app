package app.bulls.downloadmanager.util

/** One part of a long page: how far the page is scrolled, which part of the window is new, and where that belongs in the picture. */
data class PageStrip(val scrollTop: Int, val from: Int, val height: Int, val at: Int)

object PageStrips {
    /** Cuts a page of [pageHeight] into pictures of a window that shows [windowHeight] of it. The picture ends at [most]. */
    fun of(pageHeight: Int, windowHeight: Int, most: Int): List<PageStrip> {
        if (pageHeight <= 0 || windowHeight <= 0) return emptyList()
        val whole = minOf(pageHeight, most)
        val lowest = (pageHeight - windowHeight).coerceAtLeast(0)
        return (0 until whole step windowHeight).map { at ->
            val top = minOf(at, lowest)
            PageStrip(top, at - top, minOf(windowHeight, whole - at), at)
        }
    }
}
