package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable

enum class SaverTime(val label: String) { OFF("Off"), MOBILE("Mobile data"), ALWAYS("Always") }

/** When the app holds back to save battery and memory. */
enum class LightTime(val label: String) {
    NEVER("Never"), BATTERY("Battery saver"), ALWAYS("Always");

    fun isOn(savesPower: Boolean): Boolean = this == ALWAYS || (this == BATTERY && savesPower)
}

/** What the browser leaves out to save data. */
@Immutable
data class DataSaver(
    val time: SaverTime = SaverTime.OFF,
    val noAutoplay: Boolean = true,
    val noFonts: Boolean = true,
    val noPictures: Boolean = false,
) {
    fun isOn(isMetered: Boolean): Boolean = time == SaverTime.ALWAYS || (time == SaverTime.MOBILE && isMetered)

    /** Letters that a page brings along. Without them it uses the ones of the phone. */
    fun leavesOut(url: String, accept: String?): Boolean {
        if (!noFonts) return false
        if (accept?.startsWith("font/") == true) return true
        val path = url.substringBefore('#').substringBefore('?')
        return fonts.any { path.endsWith(it, ignoreCase = true) }
    }

    companion object {
        private val fonts = listOf(".woff2", ".woff", ".ttf", ".otf")

        fun write(saver: DataSaver): String = listOf(saver.time.name, saver.noAutoplay, saver.noFonts, saver.noPictures).joinToString(";")

        fun read(text: String?): DataSaver {
            val usual = DataSaver()
            val parts = text?.split(";") ?: return usual
            fun switch(at: Int, other: Boolean) = parts.getOrNull(at)?.toBooleanStrictOrNull() ?: other
            return DataSaver(
                SaverTime.entries.firstOrNull { it.name == parts[0] } ?: usual.time,
                switch(1, usual.noAutoplay),
                switch(2, usual.noFonts),
                switch(3, usual.noPictures),
            )
        }
    }
}
