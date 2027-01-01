package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark"), BLACK("Black") }

/** The phone's own fonts, so the app does not grow. Bangla has taller lines, because its joined letters need more room. */
enum class AppFont(val label: String) { SANS("Sans"), SERIF("Serif"), BANGLA("Bangla") }

/** How lively the app is. */
enum class MotionStyle(val label: String) { OFF("Off"), CALM("Calm"), PLAYFUL("Playful") }

/** The colours that can be chosen one by one. */
enum class ColorRole(val label: String, val note: String) {
    MAIN("Main colour", "Buttons, switches and links"),
    BACKGROUND("Background", "Behind every page"),
    CARDS("Cards", "Search fields, cards and windows"),
    BARS("Bars", "The bars of the browser and menus"),
    TEXT("Text", "Titles and descriptions"),
    LINES("Lines", "Borders and dividers"),
    ERRORS("Errors", "Warnings and failed downloads"),
}

/** How the user wants the app to look. */
@Immutable
data class Look(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    /** The colour that all others are made from. Null is the app's own orange. */
    val seed: Int? = null,
    /** Colours from the wallpaper instead. Android 12 and newer. */
    val wallpaper: Boolean = false,
    /** Colours chosen one by one, for light and for dark pages. */
    val light: Map<ColorRole, Int> = emptyMap(),
    val dark: Map<ColorRole, Int> = emptyMap(),
    /** Comes on top of the text size of the phone. */
    val textPercent: Int = 100,
    val font: AppFont = AppFont.SANS,
    /** 0 is square, 100 the app's own shapes, 200 very round. */
    val cornerPercent: Int = 100,
    val motion: MotionStyle = MotionStyle.PLAYFUL,
    /** The bar of the browser. */
    val glass: Glass = Glass(),
) {
    fun own(isDark: Boolean): Map<ColorRole, Int> = if (isDark) dark else light

    companion object {
        val textRange = 80..140
        val cornerRange = 0..200

        private val hex = Regex("#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})")

        fun writeColors(colors: Map<ColorRole, Int>): String = colors.entries.joinToString(",") { "${it.key.name}=${toHex(it.value)}" }

        /** Skips what it does not know, so a damaged or newer entry never costs the other colours. */
        fun readColors(text: String?): Map<ColorRole, Int> = text.orEmpty().split(",").mapNotNull { entry ->
            val role = ColorRole.entries.firstOrNull { it.name == entry.substringBefore("=") }
            val color = parseHex(entry.substringAfter("=", ""))
            if (role == null || color == null) null else role to color
        }.toMap()

        /** "#1A2B3C", "1a2b3c" or the short "abc". Null if it is not a colour. */
        fun parseHex(text: String): Int? {
            val digits = hex.matchEntire(text.trim())?.groupValues?.get(1) ?: return null
            val long = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
            return (0xFF000000 or long.toLong(16)).toInt()
        }

        fun toHex(color: Int): String = "#%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF)
    }
}
