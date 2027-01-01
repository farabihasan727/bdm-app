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
class AppUpdate(
    val version: String,
    val code: Int,
    val file: ModelFile,
    /** What is new since the installed version, the newest first. */
    val news: List<VersionNews>,
    /** Where the large parts of the APK are. Empty when the release does not say it. */
    val parts: List<ApkPart> = emptyList(),
    /** Those of them that are on the phone already. */
    val known: List<KnownPart> = emptyList(),
) {
    /** What really has to come over the internet. */
    val download: Long get() = file.bytes - known.sumOf { it.bytes }

    fun with(known: List<KnownPart>) = AppUpdate(version, code, file, news, parts, known)
}

/** What one version brought. [version] is short, such as "3.1". */
class VersionNews(val version: String, val points: List<String>)

/** Reads update.json, which tools/build-apk.sh puts beside the APKs of every release. */
object UpdateFile {
    const val NAME = "update.json"
    private val versionFormat = Regex("\\d{1,4}(\\.\\d{1,6}){1,3}")
    private val nameFormat = Regex("[A-Za-z0-9._-]{1,80}\\.apk")
    private val sumFormat = Regex("[0-9a-f]{64}")
    private const val LARGEST = 1_000_000_000L
    private const val MOST_PARTS = 200

    /**
     * Null when the phone already has this version or a newer one. The address is made here from the app's own
     * [repository], so the file cannot send anyone to another place.
     */
    fun read(text: String, currentCode: Int, currentVersion: String, abis: List<String>, repository: String, bangla: Boolean): AppUpdate? {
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
        val language = if (bangla) "bn" else "en"
        val current = shortVersion(currentVersion)
        // Someone who skipped a version also wants to know what that one brought.
        val missed = (root["history"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { entry ->
            val name = entry.text("version")?.takeIf(versionFormat::matches) ?: return@mapNotNull null
            VersionNews(name, entry.points(language)).takeIf { isNewer(shortVersion(name), current) && it.points.isNotEmpty() }
        }.take(10)
        val news = missed.ifEmpty { listOf(VersionNews(version, root.points(language))).filter { it.points.isNotEmpty() } }
        val address = "https://github.com/$repository/releases/download/v$version/$name"
        return AppUpdate(version, code, ModelFile("BDM-$code.apk", bytes, sum, address, label = "The new version"), news, parts(file["parts"] as? JsonArray, bytes))
    }

    /** Anything odd in this list only means that the whole file is downloaded. */
    private fun parts(list: JsonArray?, size: Long): List<ApkPart> {
        var end = 0L
        return list.orEmpty().take(MOST_PARTS).map { item ->
            val entry = item as? JsonArray ?: return emptyList()
            val offset = (entry.getOrNull(0) as? JsonPrimitive)?.longOrNull ?: return emptyList()
            val bytes = (entry.getOrNull(1) as? JsonPrimitive)?.longOrNull ?: return emptyList()
            val sum = (entry.getOrNull(2) as? JsonPrimitive)?.contentOrNull?.takeIf(sumFormat::matches) ?: return emptyList()
            if (offset < end || bytes !in 1..size || offset + bytes > size) return emptyList()
            end = offset + bytes
            ApkPart(offset, bytes, sum)
        }
    }

    /** "3.1.25" is the 25th build of 3.1. Only the first two numbers say what is in it. */
    private fun shortVersion(name: String): List<Int> = name.split('.').take(2).map { it.toIntOrNull() ?: 0 }
    private fun isNewer(one: List<Int>, other: List<Int>): Boolean = compareValuesBy(one, other, { it.getOrElse(0) { 0 } }, { it.getOrElse(1) { 0 } }) > 0

    private fun JsonObject.points(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.take(400) }.take(12)

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
