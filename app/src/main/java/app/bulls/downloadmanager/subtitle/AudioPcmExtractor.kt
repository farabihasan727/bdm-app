package app.bulls.downloadmanager.subtitle

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.bulls.downloadmanager.download.Ffmpeg
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.MissingResourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The video has no sound at all. */
class NoSoundException : IOException("This video has no sound, so there is nothing to write down.")

/**
 * Reads the sound of a video as 16 kHz mono samples, piece by piece. Nothing is written to storage: an hour of sound
 * would take 115 MB. FFmpeg helps with the few formats that the phone itself cannot read, such as AC3 and AVI.
 */
class AudioPcmExtractor(private val context: Context, private val ffmpeg: Ffmpeg) {
    /**
     * Calls [onSamples] with a buffer that is used again afterwards, and the number of valid samples in it.
     * [onProgress] gets a value from 0 to 1, or -1 while there is nothing to measure.
     */
    suspend fun read(video: Uri, language: String, work: File, onProgress: (Float) -> Unit, onSamples: (FloatArray, Int) -> Unit) {
        try {
            decode(video, language, onProgress, onSamples)
        } catch (e: NoSoundException) {
            throw e
        } catch (e: UnreadableSoundException) {
            onProgress(-1f)
            readWithFfmpeg(video, work, onProgress, onSamples)
        }
    }

    /** Thrown before the first samples, so FFmpeg can start from the beginning. */
    private class UnreadableSoundException(cause: Throwable?) : IOException("The phone cannot read this sound.", cause)

    private suspend fun decode(video: Uri, language: String, onProgress: (Float) -> Unit, onSamples: (FloatArray, Int) -> Unit) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var delivered = false
        try {
            extractor.setDataSource(context, video, null)
            val tracks = (0 until extractor.trackCount).map { it to extractor.getTrackFormat(it) }
            val sounds = tracks.filter { (_, format) -> format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            if (sounds.isEmpty()) throw if (tracks.isEmpty()) UnreadableSoundException(null) else NoSoundException()
            // A film with several languages: the one that was chosen, else the first, which players also use.
            val (track, format) = sounds.firstOrNull { (_, format) -> isLanguage(format, language) } ?: sounds.first()
            extractor.selectTrack(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME).orEmpty()).also { decoder = it }
            codec.configure(format, null, null, 0)
            codec.start()
            pump(extractor, codec, format) { positionUs, samples, count ->
                delivered = true
                onSamples(samples, count)
                onProgress(if (duration > 0) (positionUs.toFloat() / duration).coerceIn(0f, 1f) else -1f)
            }
            if (!delivered) throw UnreadableSoundException(null)
        } catch (e: CancellationException) {
            throw e // Also an IllegalStateException, but nothing is wrong with the video.
        } catch (e: NoSoundException) {
            throw e
        } catch (e: Exception) {
            if (e !is IOException && e !is IllegalStateException && e !is IllegalArgumentException) throw e
            // A video that is damaged somewhere in the middle still gets subtitles up to that place.
            if (!delivered) throw UnreadableSoundException(e)
        } finally {
            decoder?.release()
            extractor.release()
        }
    }

    private suspend fun pump(extractor: MediaExtractor, codec: MediaCodec, input: MediaFormat, deliver: (Long, FloatArray, Int) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var sound = PcmSound.of(input)
        var inputDone = false
        var idle = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(WAIT_US)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index) ?: throw IOException("The sound could not be read.")
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, WAIT_US)
            // Some decoders never say that they are finished.
            idle = if (inputDone && index < 0) idle + 1 else 0
            if (idle > MAX_IDLE) return
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // Only now is the real rate known: AAC in films often says half of it at first.
                sound = PcmSound.of(codec.outputFormat, sound)
            } else if (index >= 0) {
                val buffer = codec.getOutputBuffer(index)
                if (buffer != null && info.size > 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    sound.convert(buffer.order(ByteOrder.nativeOrder()), info.presentationTimeUs) { samples, count ->
                        deliver(info.presentationTimeUs, samples, count)
                    }
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    private fun PcmSound.Companion.of(format: MediaFormat, before: PcmSound? = null) = PcmSound(
        format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        format.containsKey(MediaFormat.KEY_PCM_ENCODING) && format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT,
        before?.written ?: 0,
    )

    private fun isLanguage(format: MediaFormat, wanted: String): Boolean {
        val name = format.getString(MediaFormat.KEY_LANGUAGE) ?: return false
        if (wanted.isEmpty()) return false
        return try {
            // Files say "jpn", the app says "ja".
            Locale.forLanguageTag(name).isO3Language == Locale.forLanguageTag(wanted).isO3Language
        } catch (_: MissingResourceException) {
            false
        }
    }

    private suspend fun readWithFfmpeg(video: Uri, work: File, onProgress: (Float) -> Unit, onSamples: (FloatArray, Int) -> Unit) {
        val file = ffmpeg.toPcm(video, work, SpeechToText.SAMPLE_RATE)
        try {
            if (file.length() == 0L) throw NoSoundException()
            val bytes = ByteArray(32 * 1024)
            val samples = FloatArray(bytes.size / 2)
            var done = 0L
            file.inputStream().use { stream ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = stream.readFully(bytes)
                    if (count < 2) break
                    val shorts = ByteBuffer.wrap(bytes, 0, count).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val length = shorts.remaining()
                    for (i in 0 until length) samples[i] = shorts.get(i) / 32768f
                    onSamples(samples, length)
                    done += count
                    onProgress(done.toFloat() / file.length())
                }
            }
        } finally {
            file.delete()
        }
    }

    /** A stream may give less than asked for. Half a sample must not shift everything after it. */
    private fun InputStream.readFully(target: ByteArray): Int {
        var filled = 0
        while (filled < target.size) {
            val count = read(target, filled, target.size - filled)
            if (count < 0) break
            filled += count
        }
        return filled
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val MAX_IDLE = 300
    }
}

/**
 * Turns decoded sound into 16 kHz mono: mixes the channels, filters out what 16 kHz cannot hold, and follows the time
 * stamps, so that a gap in the file does not move every later subtitle. [written] is how many samples came out so far.
 */
class PcmSound(private val rate: Int, private val channels: Int, private val isFloat: Boolean, written: Long = 0) {
    var written = written
        private set
    private var mono = FloatArray(0)
    private var output = FloatArray(0)
    private var silence = FloatArray(0)

    // Each new sample is the average of the old ones it covers, which is enough for speech.
    private val step = rate.toDouble() / SpeechToText.SAMPLE_RATE
    private var sum = 0.0
    private var weight = 0.0

    fun convert(buffer: ByteBuffer, timeUs: Long, deliver: (FloatArray, Int) -> Unit) {
        var frames = read(buffer)
        var from = 0
        val expected = timeUs.coerceAtLeast(0) * SpeechToText.SAMPLE_RATE / 1_000_000
        if (expected - written > TOLERANCE) {
            fillGap(expected - written, deliver)
        } else if (written - expected > TOLERANCE) {
            // Sound from before the start of the picture, or a piece that comes twice.
            from = ((written - expected) * step).toLong().coerceAtMost(frames.toLong()).toInt()
            frames -= from
        }
        val count = resample(from, frames)
        if (count > 0) {
            written += count
            deliver(output, count)
        }
    }

    private fun fillGap(length: Long, deliver: (FloatArray, Int) -> Unit) {
        // A damaged time stamp can point days ahead. More than ten minutes of nothing is not believed.
        if (length > 600L * SpeechToText.SAMPLE_RATE) return
        if (silence.isEmpty()) silence = FloatArray(SpeechToText.SAMPLE_RATE)
        var left = length
        while (left > 0) {
            val count = minOf(left, silence.size.toLong()).toInt()
            deliver(silence, count)
            left -= count
        }
        written += length
    }

    private fun read(buffer: ByteBuffer): Int {
        val size = if (isFloat) 4 else 2
        val frames = buffer.remaining() / (size * channels)
        if (mono.size < frames) mono = FloatArray(frames)
        val start = buffer.position()
        for (frame in 0 until frames) {
            var total = 0f
            for (channel in 0 until channels) {
                val at = start + (frame * channels + channel) * size
                total += if (isFloat) buffer.getFloat(at) else buffer.getShort(at) / 32768f
            }
            mono[frame] = total / channels
        }
        return frames
    }

    private fun resample(from: Int, frames: Int): Int {
        val room = (frames / step).toInt() + 2
        if (output.size < room) output = FloatArray(room)
        var count = 0
        for (i in from until from + frames) {
            val value = mono[i].toDouble()
            var left = 1.0
            while (left > 0) {
                val part = minOf(left, step - weight)
                sum += value * part
                weight += part
                left -= part
                if (step - weight < 1e-9) {
                    if (count == output.size) output = output.copyOf(output.size * 2)
                    output[count++] = (sum / step).toFloat()
                    sum = 0.0
                    weight = 0.0
                }
            }
        }
        return count
    }

    companion object {
        /** 0.12 seconds. Smaller differences are rounding, and nobody sees them. */
        private const val TOLERANCE = SpeechToText.SAMPLE_RATE * 12L / 100
    }
}
