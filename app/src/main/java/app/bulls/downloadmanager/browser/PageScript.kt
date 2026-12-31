package app.bulls.downloadmanager.browser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Something a page reported. Pages can send anything here, so every field is only a hint to check. */
data class PageMessage(
    val type: String,
    val url: String,
    val frameUrl: String,
    val width: Int = 0,
    val height: Int = 0,
    val label: String = "",
    val seconds: Double = 0.0,
    val duration: Double = 0.0,
    /** Heading or caption next to the player. */
    val title: String = "",
    /** Files with the same group are the same video in different qualities. */
    val group: String = "",
) {
    /** Height of the picture as people name it: a vertical 1080x1920 clip is 1080p. */
    val quality: Int get() = if (width > 0) minOf(width, height) else height
}

/** A small script that runs in every frame, reports what its video player is doing and obeys simple commands. */
object PageScript {
    /** In app/src/main/scripts. */
    const val FILE = "page.js"
    const val BRIDGE = "bullsBridge"

    fun parse(text: String?): PageMessage? = try {
        val json = Json.parseToJsonElement(text.orEmpty()) as JsonObject
        fun field(name: String) = (json[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
        fun number(name: String) = field(name).toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        PageMessage(
            field("t"), field("u").take(8000), field("f").take(8000), number("w").toInt(), number("h").toInt(),
            field("l").take(80), number("s"), number("d"), field("n").trim().take(150), field("g").take(40),
        )
    } catch (_: Exception) {
        null
    }

    fun seek(seconds: Int) = "seek $seconds"
    fun jumpTo(seconds: Double) = "jump $seconds"
    fun speed(rate: Float) = "speed $rate"
    const val PAUSE = "pause 0"
}
