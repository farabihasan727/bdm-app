package app.bulls.downloadmanager.util

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Keeps the technical text of recent errors, so it can be copied and sent when something fails. */
object ErrorLog {
    private const val MAX = 15
    private val entries = ArrayDeque<String>()
    private var file: File? = null

    @Synchronized
    fun open(target: File) {
        file = target
        if (target.exists()) entries += target.readText().split(SEPARATOR).filter { it.isNotBlank() }.takeLast(MAX)
    }

    /** Private entries stay in memory and are gone when the app closes. */
    @Synchronized
    fun add(where: String, error: Throwable, isPrivate: Boolean = false) {
        val time = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date())
        val messages = generateSequence(error) { it.cause }.take(4).mapNotNull { it.message?.trim() }.distinct().joinToString("\n")
        val details = messages.ifEmpty { error.toString() }.takeLast(2500)
        val entry = "$time  $where\n" + if (isPrivate) withoutLinks(details) else details
        entries += entry
        while (entries.size > MAX) entries.removeFirst()
        if (isPrivate) return
        try {
            file?.appendText(entry + SEPARATOR)
            file?.let { if (it.length() > 60_000) it.writeText(it.readText().takeLast(30_000)) }
        } catch (_: Exception) {
            // Logging must never break the app.
        }
    }

    private fun withoutLinks(text: String) =
        text.replace(Regex("https?://\\S+"), "(link removed)").replace(Regex("(\\[[\\w:]+]) [\\w-]+:"), "$1 (removed):")

    @Synchronized
    fun text(): String = entries.joinToString("\n\n").ifEmpty { "No errors recorded." }

    private const val SEPARATOR = "\n-----\n"
}
