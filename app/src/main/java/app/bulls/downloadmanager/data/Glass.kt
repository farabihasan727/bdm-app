package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable

/** What the glass of the browser's bar is made of. */
enum class GlassColor(val label: String) { APP("App"), BLACK("Black"), OWN("My colour") }

/** How the bar of the browser looks. All numbers are percent. */
@Immutable
data class Glass(
    val color: GlassColor = GlassColor.APP,
    /** Kept also while another one is chosen. */
    val own: Int = 0xFF3A2A6B.toInt(),
    /** How strongly light is reflected by its surface. */
    val shine: Int = 60,
    /** How much of the page can be seen in it. */
    val clear: Int = 50,
    /** How soft that is. */
    val blur: Int = 60,
    /** 0 is square, 100 fully round. */
    val round: Int = 100,
    val size: Int = 100,
) {
    companion object {
        val percent = 0..100
        val sizes = 80..130

        fun write(glass: Glass): String =
            listOf(glass.color.name, Look.toHex(glass.own), glass.shine, glass.clear, glass.blur, glass.round, glass.size).joinToString(";")

        /** A part that is missing or damaged falls back to the usual one. */
        fun read(text: String?): Glass {
            val usual = Glass()
            val parts = text?.split(";") ?: return usual
            fun number(at: Int, range: IntRange, other: Int) = parts.getOrNull(at)?.toIntOrNull()?.coerceIn(range) ?: other
            return Glass(
                GlassColor.entries.firstOrNull { it.name == parts[0] } ?: usual.color,
                parts.getOrNull(1)?.let(Look::parseHex) ?: usual.own,
                number(2, percent, usual.shine),
                number(3, percent, usual.clear),
                number(4, percent, usual.blur),
                number(5, percent, usual.round),
                number(6, sizes, usual.size),
            )
        }
    }
}

/** A look of the bar for one tap. The height stays, because it fits the fingers of the user. So does the own colour. */
class GlassLook(val label: String, private val glass: Glass) {
    fun on(current: Glass): Glass = glass.copy(own = current.own, size = current.size)
    fun fits(current: Glass): Boolean = on(current) == current
}

val GlassStyles = listOf(
    GlassLook("Crystal", Glass()),
    GlassLook("Frosted", Glass(shine = 25, clear = 80, blur = 100)),
    GlassLook("Polished", Glass(shine = 100, clear = 25, blur = 40)),
    GlassLook("Plain", Glass(shine = 0, clear = 0, blur = 0, round = 60)),
    GlassLook("Black glass", Glass(GlassColor.BLACK, shine = 70, clear = 35, blur = 70)),
    GlassLook("Pure black", Glass(GlassColor.BLACK, shine = 0, clear = 0, blur = 0)),
)
