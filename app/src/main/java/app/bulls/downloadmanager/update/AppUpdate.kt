package app.bulls.downloadmanager.update

import app.bulls.downloadmanager.subtitle.ModelFile
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** A version that can be installed. [code] is the number Android compares, [version] the one people read. */
class AppUpdate(val version: String, val code: Int, val file: ModelFile, val news: List<String>)

/** Reads update.json, which tools/build-apk.sh puts beside the APKs of every release. */
object UpdateFile {
    const val NAME = "update.json"
    private val versionFormat = Regex("\\d{1,4}(\\.\\d{1,6}){1,3}")
    private val nameFormat = Regex("[A-Za-z0-9._-]{1,80}\\.apk")
    private val sumFormat = Regex("[0-9a-f]{64}")
    private const val LARGEST = 1_000_000_000L

    /**
     * Null when the phone already has this version or a newer one. The address is made here from the app's own
     * [repository], so the file cannot send anyone to another place.
     */
    fun read(text: String, currentCode: Int, abis: List<String>, repository: String, bangla: Boolean): AppUpdate? {
        val unreadable = IOException("The answer about the newest version could not be read.")
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw unreadable
        val code = (root["code"] as? JsonPrimitive)?.intOrNull ?: throw unreadable
        if (code <= currentCode) return null
        val version = root.text("version")?.takeIf(versionFormat::matches) ?: throw unreadable
        val files = root["files"] as? JsonObject ?: throw unreadable
        // The phone's best kind of code comes first in its own list.
        val file = abis.firstNotNullOfOrNull { files[it] as? JsonObject } ?: throw IOException("Version $version is not made for this phone.")
        val name = file.text("name")?.takeIf(nameFormat::matches) ?: throw unreadable
        val bytes = (file["bytes"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..LARGEST } ?: throw unreadable
        val sum = file.text("sha256")?.takeIf(sumFormat::matches) ?: throw unreadable
        val news = (root[if (bangla) "bn" else "en"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.take(400) }.take(12)
        val address = "https://github.com/$repository/releases/download/v$version/$name"
        return AppUpdate(version, code, ModelFile("BDM-$code.apk", bytes, sum, address, label = "The new version"), news)
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
