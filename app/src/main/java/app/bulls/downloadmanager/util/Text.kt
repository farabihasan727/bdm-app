package app.bulls.downloadmanager.util

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "Unknown size"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
}

fun formatDuration(totalSeconds: Long): String {
    if (totalSeconds < 0) return ""
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** Finds the first web link inside shared or copied text. */
fun findUrl(text: String): String? =
    Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '।', '\'')

fun hostOf(url: String): String {
    val host = try {
        URI(url).host
    } catch (_: Exception) {
        null
    }
    // URI refuses some addresses that websites really use, such as names with an underscore.
    return (host ?: url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':')).lowercase()
}

/** Turns address-bar text into a web address or a search. */
fun toBrowserUrl(input: String, searchUrl: String): String {
    val text = input.trim()
    if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) return text
    // example.com and 192.168.0.1, but not 3.14: the last part is a word, or all four are numbers.
    val looksLikeHost = Regex("^([\\w-]+(\\.[\\w-]+)*\\.[^\\W\\d_][\\w-]+|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#]\\S*)?$").matches(text)
    return if (looksLikeHost) "https://$text" else searchUrl + java.net.URLEncoder.encode(text, "UTF-8")
}

object FileNames {
    private val mimeByExtension = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm",
        "mov" to "video/quicktime", "3gp" to "video/3gpp", "mp3" to "audio/mpeg", "m4a" to "audio/mp4",
        "aac" to "audio/aac", "ogg" to "audio/ogg", "opus" to "audio/ogg", "wav" to "audio/x-wav",
        "flac" to "audio/flac", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
        "gif" to "image/gif", "webp" to "image/webp", "pdf" to "application/pdf", "zip" to "application/zip",
        "apk" to "application/vnd.android.package-archive", "txt" to "text/plain", "avi" to "video/x-msvideo",
        "srt" to "application/x-subrip", "vtt" to "text/vtt", "epub" to "application/epub+zip", "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed", "tar" to "application/x-tar",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

    fun mimeOf(fileName: String): String =
        mimeByExtension[fileName.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

    fun extensionFor(mime: String?): String? {
        val clean = mime?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return mimeByExtension.entries.firstOrNull { it.value == clean }?.key
    }

    fun sanitize(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.')
        if (clean.isEmpty()) return "download"
        // Android limits names to 255 bytes, and Bangla letters use three bytes each.
        val extension = clean.substringAfterLast('.', "").takeIf { it.length in 1..5 && clean.contains('.') }
        var base = if (extension != null) clean.substringBeforeLast('.') else clean
        while (base.toByteArray().size > 180) base = base.dropLast(if (base.last().isLowSurrogate()) 2 else 1)
        return if (extension != null) "${base.trim()}.$extension" else base.trim()
    }

    /** The file type at the end of a name, or empty when the end is not a type. */
    fun extensionOf(name: String): String {
        val end = name.substringAfterLast('.', "")
        return if (end.length in 2..5 && end.all { it.isLetterOrDigit() } && end.any { it.isLetter() }) end else ""
    }

    /** What is wrong with a typed name, without its file type. Null when it can be used. */
    fun problemOf(base: String, extension: String): String? {
        val name = base.trim()
        return when {
            name.isEmpty() -> "Enter a name."
            name.any { it in FORBIDDEN || it.isISOControl() } -> "Not allowed in a name: ${FORBIDDEN.toList().joinToString(" ")}"
            name.startsWith('.') || name.endsWith('.') -> "A name cannot start or end with a dot."
            // Android allows 255 bytes. The rest is for " (1)" and for the language in the name of a subtitle.
            "$name.$extension".toByteArray().size > 230 -> "This name is too long."
            else -> null
        }
    }

    /** Someone who types "clip.mp4" for a file that is an mp4 means "clip". */
    fun baseOf(typed: String, extension: String): String {
        val name = typed.trim()
        val end = ".$extension"
        return if (extension.isNotEmpty() && name.length > end.length && name.endsWith(end, ignoreCase = true)) name.dropLast(end.length) else name
    }

    private const val FORBIDDEN = "/\\:*?\"<>|"

    /** Puts a typed name and a file type together. The type cannot be changed by what was typed. */
    fun join(base: String, extension: String): String {
        val clean = base.trim().trim('.').ifBlank { "download" }
        return if (extension.isEmpty()) sanitize(clean) else sanitize("${clean.removeSuffix(".$extension")}.$extension")
    }

    /** "video.mp4" becomes "video (1).mp4". */
    fun numbered(name: String, number: Int): String {
        val extension = extensionOf(name)
        return if (extension.isEmpty()) "$name ($number)" else "${name.dropLast(extension.length + 1)} ($number).$extension"
    }

    fun fromUrl(url: String): String {
        val path = url.substringBefore('#').substringBefore('?').substringAfter("://", "").substringAfter('/', "")
        return sanitize(decode(path.trimEnd('/').substringAfterLast('/')))
    }

    fun fromContentDisposition(header: String?): String? {
        if (header == null) return null
        val extended = Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(header)
        if (extended != null) return sanitize(decode(extended.groupValues[1].trim().trim('"')))
        val plain = Regex("filename\\s*=\\s*(\"[^\"]*\"|[^;]+)", RegexOption.IGNORE_CASE).find(header) ?: return null
        val name = plain.groupValues[1].trim().trim('"')
        return if (name.isBlank()) null else sanitize(decode(name))
    }

    /** Adds the extension the server reported when the name has none. */
    fun withExtension(name: String, mime: String?): String {
        val current = name.substringAfterLast('.', "").lowercase()
        if (current in mimeByExtension || (current.length in 2..4 && current.all { it.isLetterOrDigit() })) return name
        val extension = extensionFor(mime) ?: return name
        return "$name.$extension"
    }

    private fun decode(text: String): String = try {
        URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        text
    }
}
