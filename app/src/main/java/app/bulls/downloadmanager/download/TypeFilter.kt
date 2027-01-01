package app.bulls.downloadmanager.download

import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.util.FileNames

/**
 * The kinds of files that the menu can show alone. This only chooses what the list shows. Which folder a file is saved
 * in is decided by FileCategory, which has other groups.
 */
enum class TypeFilter(val label: String, private val extensions: Set<String>, private val types: List<String>) {
    EVERYTHING("Everything", emptySet(), emptyList()),
    COMPRESSED(
        "Compressed",
        setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
        listOf("application/zip", "application/x-zip", "application/vnd.rar", "application/x-rar", "application/x-7z", "application/x-tar", "application/gzip", "application/x-gzip", "application/x-bzip", "application/x-xz"),
    ),
    DOCUMENTS(
        "Documents",
        setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "epub"),
        listOf("application/pdf", "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument", "application/epub", "text/plain", "text/csv"),
    ),
    MUSIC("Music", setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus"), listOf("audio/")),
    VIDEOS("Videos", setOf("mp4", "mkv", "webm", "avi", "mov", "ts", "3gp", "m4v"), listOf("video/")),
    SUBTITLES("Subtitles", setOf("srt", "vtt", "ass", "ssa", "sub", "lrc"), listOf("application/x-subrip", "text/vtt", "text/x-ssa")),
    PHOTOS("Photos", setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "svg"), listOf("image/"));

    fun shows(task: DownloadTask): Boolean = when {
        this == EVERYTHING -> true
        // On its way to the vault. Not even its kind is told.
        task.toVault -> false
        // Subtitles that came with a video, or were made for it, have no row of their own.
        this == SUBTITLES && (task.subtitleUri != null || task.madeSubtitles != null) -> true
        else -> of(task) == this
    }

    companion object {
        /** Null for files that belong to none of the groups, such as apps. */
        fun of(task: DownloadTask): TypeFilter? {
            if (task.audioOnly) return MUSIC
            val extension = FileNames.extensionOf(task.fileName).lowercase()
            entries.firstOrNull { extension in it.extensions }?.let { return it }
            // The name says nothing, or something unusual. Then the server's description decides.
            val type = task.mimeType?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { group -> group.types.any(type::startsWith) }
        }
    }
}
