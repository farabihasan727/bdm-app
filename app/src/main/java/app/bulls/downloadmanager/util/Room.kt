package app.bulls.downloadmanager.util

/** Whether words have room next to each other. Large letters on a small phone need fewer columns. */
object Room {
    private const val FEWEST = 2

    fun fits(width: Int, widest: Int, places: Int): Boolean = widest * places <= width

    /** How many columns of the same size can hold the [widest] word without breaking it. */
    fun columns(width: Int, widest: Int, most: Int): Int = (most downTo FEWEST + 1).firstOrNull { fits(width, widest, it) } ?: FEWEST
}
