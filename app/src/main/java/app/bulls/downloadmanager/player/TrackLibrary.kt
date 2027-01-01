package app.bulls.downloadmanager.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Immutable
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What an audio file tells about itself. Empty texts when it says nothing. */
@Immutable
class TrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    /** Such as "MP3 • 320 kbps". */
    val badge: String = "",
    /** Such as "44.1 kHz". */
    val sampling: String = "",
    val cover: Bitmap? = null,
)

/** Reads titles and covers out of audio files, in the background and only once for each file. */
class TrackLibrary(private val context: Context) {
    private val known = object : LruCache<String, TrackInfo>(MEMORY_BYTES) {
        // The texts are small. 2 KB stand for them, so that many files without a cover do not pile up either.
        override fun sizeOf(key: String, value: TrackInfo) = 2_048 + (value.cover?.byteCount ?: 0)
    }

    /** What is known already, without waiting. */
    fun peek(item: PlayItem): TrackInfo? = known.get(item.options.first().url)

    suspend fun info(item: PlayItem): TrackInfo {
        val address = item.options.first().url
        // Reading something on the internet twice would only cost data.
        if (!address.startsWith("content:") && !address.startsWith("file:")) return TrackInfo()
        known.get(address)?.let { return it }
        return withContext(Dispatchers.IO) { read(Uri.parse(address)) }.also { known.put(address, it) }
    }

    private fun read(address: Uri): TrackInfo {
        val (mime, bitrate, rate) = format(address)
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, address)
            fun text(key: Int) = reader.extractMetadata(key).orEmpty().trim().take(200)
            val bits = bitrate.takeIf { it > 0 } ?: reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            TrackInfo(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifEmpty { text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) },
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                badge = badge(mime, reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE), bits),
                sampling = sampling(rate),
                cover = reader.embeddedPicture?.let(::decode),
            )
        } catch (_: RuntimeException) {
            TrackInfo(badge = badge(mime, null, bitrate), sampling = sampling(rate)) // Android cannot read this kind of file.
        } finally {
            try {
                reader.release()
            } catch (_: IOException) {
                // Nothing is lost.
            }
        }
    }

    /** Kind, bits and samples a second of the sound. */
    private fun format(address: Uri): Triple<String?, Int, Int> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, address, null)
            val sound = (0 until extractor.trackCount).map(extractor::getTrackFormat).firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            fun number(key: String) = if (sound != null && sound.containsKey(key)) sound.getInteger(key) else 0
            Triple(sound?.getString(MediaFormat.KEY_MIME), number(MediaFormat.KEY_BIT_RATE), number(MediaFormat.KEY_SAMPLE_RATE))
        } catch (_: IOException) {
            Triple(null, 0, 0)
        } catch (_: RuntimeException) {
            Triple(null, 0, 0)
        } finally {
            extractor.release()
        }
    }

    /** Some files carry covers of several thousand points. They are made smaller while they are read. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var step = 1
        while (minOf(size.outWidth, size.outHeight) / (step * 2) >= COVER) step *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = step
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }

    companion object {
        private const val COVER = 600
        private const val MEMORY_BYTES = 12 * 1024 * 1024
        private val lossless = setOf("FLAC", "ALAC", "WAV")

        /** [sound] is the kind of the sound itself, [file] that of the file around it. An .m4a file holds AAC. */
        fun badge(sound: String?, file: String?, bitsPerSecond: Int): String {
            val name = when (sound?.lowercase(Locale.ROOT)) {
                "audio/mpeg" -> "MP3"
                "audio/flac" -> "FLAC"
                "audio/alac" -> "ALAC"
                "audio/raw" -> "WAV"
                "audio/opus" -> "OPUS"
                "audio/vorbis" -> "OGG"
                "audio/mp4a-latm" -> if (file?.contains("mp4") == true || file?.contains("m4a") == true) "M4A" else "AAC"
                "audio/ac3", "audio/eac3" -> "DOLBY"
                null -> ""
                else -> sound.substringAfter('/').uppercase(Locale.ROOT).take(8)
            }
            return when {
                name.isEmpty() -> ""
                name in lossless -> "$name • Lossless"
                bitsPerSecond >= 8_000 -> "$name • ${(bitsPerSecond / 1_000f).roundToInt()} kbps"
                else -> name
            }
        }

        fun sampling(hertz: Int): String = when {
            hertz <= 0 -> ""
            hertz % 1_000 == 0 -> "${hertz / 1_000} kHz"
            else -> "%.1f kHz".format(Locale.US, hertz / 1_000f)
        }
    }
}
