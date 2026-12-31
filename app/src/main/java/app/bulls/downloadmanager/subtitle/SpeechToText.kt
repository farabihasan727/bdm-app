package app.bulls.downloadmanager.subtitle

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable
import java.io.File

/** Something that was said, with its place in the video. [language] is a code such as ja, or empty when unknown. */
data class Speech(val startMs: Long, val endMs: Long, val text: String, val language: String)

/**
 * Listens to 16 kHz mono sound and writes down what is said. Silero VAD cuts out the parts with a voice, so music and
 * silence cost almost nothing, and SenseVoice or Whisper turns each part into text. Runs on the phone only.
 * With [SpeechModel.WHISPER_ENGLISH] the text is English, whatever is spoken.
 *
 * Not safe for several threads. The files must be complete: the library ends the whole app when a model is damaged,
 * which is why SubtitleModelManager checks every download.
 */
class SpeechToText(private val model: SpeechModel, folder: File, private val spoken: SpokenLanguage, threads: Int) : Closeable {
    private val voice = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = File(folder, SpeechModel.VOICE_DETECTOR.name).absolutePath,
                threshold = 0.4f,
                minSilenceDuration = 0.3f,
                minSpeechDuration = 0.2f,
                windowSize = WINDOW,
                // Longer sentences are cut at the next short pause. One subtitle should not stay for half a minute.
                maxSpeechDuration = 8f,
            ),
            sampleRate = SAMPLE_RATE,
        ),
    )
    private val recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(modelConfig = settings(model, folder, threads)))
    private val window = FloatArray(WINDOW)
    private var filled = 0

    // The last half minute of sound. The detector notices a voice a moment too late, so the start is taken from here.
    private val recent = FloatArray(SAMPLE_RATE * 30)
    private var heard = 0L
    private var lastEnd = 0L

    private fun settings(model: SpeechModel, folder: File, threads: Int): OfflineModelConfig {
        fun path(index: Int) = File(folder, model.files[index].name).absolutePath
        return when (model) {
            SpeechModel.SENSE_VOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(model = path(0), language = spoken.code, useInverseTextNormalization = true),
                tokens = path(1),
                numThreads = threads,
            )
            SpeechModel.WHISPER, SpeechModel.WHISPER_ENGLISH -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(encoder = path(0), decoder = path(1), language = spoken.code, task = if (model == SpeechModel.WHISPER_ENGLISH) "translate" else "transcribe"),
                tokens = path(2),
                numThreads = threads,
                modelType = "whisper",
            )
        }
    }

    /** Takes the next [count] samples. [onSpeech] is called for each finished sentence. */
    fun listen(samples: FloatArray, count: Int = samples.size, onSpeech: (Speech) -> Unit) {
        var from = 0
        while (from < count) {
            val piece = minOf(WINDOW - filled, count - from)
            samples.copyInto(window, filled, from, from + piece)
            filled += piece
            from += piece
            if (filled == WINDOW) {
                hear()
                writeDown(onSpeech)
            }
        }
    }

    private fun hear() {
        for (sample in window) recent[(heard++ % recent.size).toInt()] = sample
        voice.acceptWaveform(window)
        filled = 0
    }

    /** Call this after the last sample. */
    fun finish(onSpeech: (Speech) -> Unit) {
        if (filled > 0) {
            window.fill(0f, filled)
            hear()
        }
        voice.flush()
        writeDown(onSpeech)
    }

    private fun writeDown(onSpeech: (Speech) -> Unit) {
        while (!voice.empty()) {
            val part = voice.front()
            voice.pop()
            val first = part.start.toLong()
            val end = first + part.samples.size
            val sound = lead(first) + part.samples
            lastEnd = end
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(sound, SAMPLE_RATE)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val start = (end - sound.size) * 1000 / SAMPLE_RATE
                val length = sound.size * 1000L / SAMPLE_RATE
                val text = SpokenText.clean(result.text, length) ?: continue
                val language = if (model == SpeechModel.WHISPER_ENGLISH) "en" else spoken.code.ifEmpty { SpokenText.languageCode(result.lang) ?: SpokenText.byLetters(text) }
                onSpeech(Speech(start, start + length, text, language))
            } finally {
                stream.release()
            }
        }
    }

    /** The sound just before sample [first], but nothing that belongs to the sentence before. */
    private fun lead(first: Long): FloatArray {
        val from = maxOf(first - LEAD, lastEnd, heard - recent.size, 0)
        return if (from >= first) FloatArray(0) else FloatArray((first - from).toInt()) { recent[((from + it) % recent.size).toInt()] }
    }

    override fun close() {
        voice.release()
        recognizer.release()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val WINDOW = 512
        private const val LEAD = SAMPLE_RATE / 5
    }
}

/** Repairs and judges what a speech model wrote. */
object SpokenText {
    private val repeated = Regex("(.{1,12}?)\\1{4,}")

    // Japanese and Chinese have no spaces between words. SenseVoice sometimes writes them.
    private val falseSpace = Regex("(?<=[\u3000-\u30FF\u4E00-\u9FFF\uFF00-\uFFEF]) (?=[\u3000-\u30FF\u4E00-\u9FFF\uFF00-\uFFEF0-9])|(?<=[0-9]) (?=[\u3040-\u30FF\u4E00-\u9FFF])")

    /** Null when it is only a noise, or the endless repetition that these models sometimes produce for music. */
    fun clean(raw: String, lengthMs: Long): String? {
        val text = raw.replace(Regex("<\\|[^|]*\\|>"), " ").replace(Regex("\\s+"), " ").trim().replace(falseSpace, "")
            .replace(repeated) { it.groupValues[1].repeat(3) }
        if (text.none { it.isLetterOrDigit() }) return null
        // "[Music]", "(applause)", sometimes without the closing bracket.
        if (Regex("[\\[(（【♪*][^\\])）】]*[\\])）】♪*]?").matches(text)) return null
        // Nobody speaks this fast.
        if (text.length > 20 && text.length * 1000L / lengthMs.coerceAtLeast(1) > 45) return null
        return text
    }

    /** SenseVoice answers with "<|ja|>" and Whisper with "ja". */
    fun languageCode(raw: String): String? {
        val code = raw.trim().removePrefix("<|").removeSuffix("|>").lowercase()
        // Cantonese is written with Chinese letters.
        return if (code == "yue") "zh" else code.takeIf { Regex("[a-z]{2}").matches(it) }
    }

    fun byLetters(text: String): String {
        fun has(vararg ranges: CharRange) = text.any { letter -> ranges.any { letter in it } }
        return when {
            has('\u3040'..'\u30FF') -> "ja"
            has('\uAC00'..'\uD7AF') -> "ko"
            has('\u4E00'..'\u9FFF') -> "zh"
            has('\u0980'..'\u09FF') -> "bn"
            has('\u0900'..'\u097F') -> "hi"
            has('\u0600'..'\u06FF') -> "ar"
            has('\u0400'..'\u04FF') -> "ru"
            has('\u0E00'..'\u0E7F') -> "th"
            else -> "en"
        }
    }

    /** The language that was spoken for the longest time. Single words in another one are usually mistakes. */
    fun mainLanguage(speech: List<Speech>): String =
        speech.groupBy { it.language }.maxByOrNull { (_, parts) -> parts.sumOf { it.endMs - it.startMs } }?.key.orEmpty()
}
