package app.bulls.downloadmanager.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import java.util.MissingResourceException

/** One or a few sentences, spoken by one voice. [language] is a three-letter code, such as "ben". */
data class SpokenPart(val text: String, val language: String)

object SpeechText {
    private const val COMFORTABLE = 220
    private const val LONGEST = 900
    private val sentence = Regex("(?<=[.!?।॥。！？؟])[\"'”’)\\]]*\\s+")

    /** Short parts, so that Pause can go on almost where it stopped. */
    fun parts(article: Article): List<SpokenPart> {
        val fallback = threeLetters(Locale.forLanguageTag(article.language)).takeIf { it.isNotEmpty() && it != BANGLA } ?: ENGLISH
        return (listOf(article.title) + article.paragraphs).flatMap { paragraph ->
            split(paragraph).map { SpokenPart(it, if (Script.of(it) == Script.BANGLA) BANGLA else fallback) }
        }
    }

    internal fun split(paragraph: String): List<String> {
        val result = ArrayList<String>()
        val part = StringBuilder()
        fun finish() {
            if (part.any { it.isLetterOrDigit() }) result.add(part.toString())
            part.clear()
        }
        var from = 0
        val sentences = sentence.findAll(paragraph).map { end -> paragraph.substring(from, end.range.last + 1).also { from = end.range.last + 1 } }.toMutableList()
        sentences.add(paragraph.substring(from))
        for (one in sentences.map { it.trim() }.filter { it.isNotEmpty() }) {
            if (part.isNotEmpty() && part.length + one.length > COMFORTABLE) finish()
            var rest = one
            // The speech engine refuses very long texts.
            while (rest.length > LONGEST) {
                finish()
                val cut = rest.lastIndexOf(' ', LONGEST).let { if (it < LONGEST / 2) LONGEST else it }
                part.append(rest, 0, cut)
                rest = rest.substring(cut).trim()
                finish()
            }
            if (part.isNotEmpty()) part.append(' ')
            part.append(rest)
        }
        finish()
        return result
    }

    /** Some engines call Bangla "bn", others "ben". */
    fun threeLetters(locale: Locale): String = try {
        locale.isO3Language
    } catch (_: MissingResourceException) {
        ""
    }

    const val BANGLA = "ben"
    const val ENGLISH = "eng"
}

/**
 * Reads an article aloud with the voices of the phone. Only voices that work without internet are used, so the text never
 * leaves the phone. Main thread only.
 */
class ReadAloud(
    private val context: Context,
    /** Other sound in the app stops first. */
    private val beforeSpeaking: () -> Unit,
    /** Speaking has ended or paused. */
    private val onQuiet: () -> Unit,
) {
    /** The article that is being read or paused. */
    var page by mutableStateOf<ReaderPage?>(null)
        private set
    var isSpeaking by mutableStateOf(false)
        private set

    /** Name of the language that has no voice on this phone. Empty when there is no speech engine at all. */
    var missingVoice by mutableStateOf<String?>(null)

    private val mainThread = Handler(Looper.getMainLooper())
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private var engine: TextToSpeech? = null
    private var isReady = false
    private var voices: Map<String, Voice> = emptyMap()
    private var parts: List<SpokenPart> = emptyList()
    private var position = 0
    private var queued = 0
    private var failures = 0
    private var speed = 1f

    /** Goes up with every start and stop. What the engine still says about an older one is ignored. */
    private var session = 0

    private val focus: AudioFocusRequest by lazy {
        val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) pause() }, mainThread).build()
    }

    fun toggle(target: ReaderPage, speed: Float) = if (isSpeaking && page === target) pause() else play(target, speed)

    private fun play(target: ReaderPage, speed: Float) {
        pause()
        if (page !== target) {
            page = target
            parts = SpeechText.parts(target.article)
            position = 0
        }
        this.speed = speed
        if (parts.isEmpty()) return
        isSpeaking = true
        if (isReady) return begin()
        if (engine != null) return // Still starting. It begins as soon as it is ready.
        var made: TextToSpeech? = null
        made = TextToSpeech(context) { status -> mainThread.post { if (engine === made) onReady(status) } }
        engine = made
    }

    private fun onReady(status: Int) {
        val speaker = engine ?: return
        if (status != TextToSpeech.SUCCESS) {
            shutDown()
            missingVoice = ""
            return
        }
        isReady = true
        voices = offlineVoices(speaker)
        speaker.setOnUtteranceProgressListener(listener)
        if (isSpeaking) begin()
    }

    private fun begin() {
        val speaker = engine ?: return
        val main = parts.groupingBy { it.language }.eachCount().maxByOrNull { it.value }?.key ?: return
        if (main !in voices) {
            // Voices can be added at any time, so the next try looks again.
            voices = offlineVoices(speaker)
            if (main !in voices) {
                shutDown()
                missingVoice = if (main == SpeechText.BANGLA) "Bangla" else Locale.forLanguageTag(main).getDisplayLanguage(Locale.ENGLISH).ifEmpty { main }
                return
            }
        }
        beforeSpeaking()
        if (audio?.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            isSpeaking = false
            return
        }
        session++
        failures = 0
        queued = position
        speaker.setSpeechRate(speed)
        fillQueue()
    }

    /** Two parts wait behind the one that is spoken, so there is no gap between them. */
    private fun fillQueue() {
        val speaker = engine ?: return
        while (queued < parts.size && queued <= position + 2) {
            val part = parts[queued]
            // A short piece in another language, without a voice of its own, is read by the voice of the article.
            val voice = voices[part.language] ?: voices[SpeechText.ENGLISH] ?: voices.values.first()
            speaker.voice = voice
            val mode = if (queued == position) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (speaker.speak(part.text, mode, Bundle(), "$session:$queued") != TextToSpeech.SUCCESS) {
                stop()
                missingVoice = ""
                return
            }
            queued++
        }
    }

    fun pause() {
        if (!isSpeaking) return
        stop()
        onQuiet()
    }

    private fun stop() {
        session++
        isSpeaking = false
        if (isReady) engine?.stop()
        audio?.abandonAudioFocusRequest(focus)
    }

    fun changeSpeed(value: Float) {
        speed = value
        if (isSpeaking && isReady) begin()
    }

    /** The article is closed. Frees the speech engine. */
    fun forget(target: ReaderPage) {
        if (page !== target) return
        shutDown()
    }

    private fun shutDown() {
        val wasSpeaking = isSpeaking
        stop()
        engine?.shutdown()
        engine = null
        isReady = false
        page = null
        parts = emptyList()
        position = 0
        if (wasSpeaking) onQuiet()
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String) = tell(id) { index ->
            position = index
            fillQueue()
        }

        override fun onDone(id: String) = tell(id) { index ->
            failures = 0
            finishPart(index)
        }

        @Deprecated("Android asks for it")
        override fun onError(id: String) = tell(id) { index ->
            if (++failures >= 3) pause() else finishPart(index)
        }
    }

    private fun finishPart(index: Int) {
        if (index < parts.lastIndex) return
        position = 0
        pause()
    }

    /** The engine calls from its own threads. */
    private fun tell(id: String, action: (Int) -> Unit) {
        mainThread.post {
            val (from, index) = id.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return@post
            if (from == session && isSpeaking) action(index)
        }
    }

    /** The best voice of each language that is on the phone. */
    private fun offlineVoices(speaker: TextToSpeech): Map<String, Voice> {
        val all = try {
            speaker.voices.orEmpty()
        } catch (_: RuntimeException) {
            emptySet() // Some engines fail here instead of giving an empty list.
        }
        val usual = try {
            speaker.defaultVoice?.name
        } catch (_: RuntimeException) {
            null
        }
        return all.filter { it != null && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .groupBy { SpeechText.threeLetters(it.locale) }
            .filterKeys { it.isNotEmpty() }
            .mapValues { (_, list) ->
                list.maxWith(compareBy({ it.name == usual }, { it.locale.country == "BD" || it.locale.country == "BGD" }, { it.quality }, { it.name }))
            }
    }
}
