package app.bulls.downloadmanager.player

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import app.bulls.downloadmanager.util.ErrorLog

/**
 * The equalizer, the bass and the extra volume, which Android puts on the sound of one player. They exist only while they
 * are switched on or shown, because a phone plays with less power without them. Some phones have none of them or fail in
 * odd ways, so every single call may go wrong without harm. Main thread only.
 */
class AudioEffectsController {
    /** Null until an equalizer exists, and when this phone has none. */
    var bands by mutableStateOf<EqualizerBands?>(null)
        private set

    private var sessionId = C.AUDIO_SESSION_ID_UNSET
    private var sound = SoundSettings()
    private var isShown = false
    private var equalizer: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null

    /** The player has a new sound output. Effects on the old one do nothing any more. */
    fun attach(id: Int) {
        if (id == sessionId) return
        freeAll()
        sessionId = id
        update()
    }

    fun apply(next: SoundSettings) {
        sound = next
        update()
    }

    /** While the sliders are on the screen, the equalizer has to exist, because only it knows its bands. */
    fun show(shown: Boolean) {
        isShown = shown
        update()
    }

    /** The player is gone. Without this, Android would keep the effects until the app closes. */
    fun release() {
        freeAll()
        sessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun update() {
        // 0 is the sound of the whole phone, which this app must not change.
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        if (sound.isOn || isShown) {
            val active = equalizer ?: attempt("Equalizer") { Equalizer(0, sessionId) }?.also { equalizer = it }
            if (active != null) {
                if (bands == null) bands = attempt("Equalizer bands") { read(active) }
                bands?.let { known -> sound.levels(known).forEachIndexed { band, level -> attempt("Equalizer level") { active.setBandLevel(band.toShort(), level.toShort()) } } }
                attempt("Equalizer switch") { active.setEnabled(sound.isOn) }
            }
        } else {
            equalizer = free(equalizer)
        }
        if (sound.isOn && sound.bass > 0) {
            val active = bass ?: attempt("Bass") { BassBoost(0, sessionId) }?.also { bass = it }
            if (active != null) attempt("Bass strength") {
                active.setStrength(sound.bass.coerceIn(0, SoundSettings.MOST).toShort())
                active.setEnabled(true)
            }
        } else {
            bass = free(bass)
        }
        if (sound.isOn && sound.boost > 0) {
            val active = loudness ?: attempt("Loudness") { LoudnessEnhancer(sessionId) }?.also { loudness = it }
            if (active != null) attempt("Loudness gain") {
                active.setTargetGain(sound.boost.coerceIn(0, SoundSettings.MOST))
                active.setEnabled(true)
            }
        } else {
            loudness = free(loudness)
        }
    }

    private fun read(active: Equalizer): EqualizerBands? {
        val range = active.bandLevelRange
        val hertz = (0 until active.numberOfBands).map { active.getCenterFreq(it.toShort()) / 1_000 }
        return if (hertz.isEmpty() || range.size < 2 || range[0] >= range[1]) null else EqualizerBands(hertz, range[0].toInt(), range[1].toInt())
    }

    private fun freeAll() {
        equalizer = free(equalizer)
        bass = free(bass)
        loudness = free(loudness)
    }

    private fun <T : AudioEffect> free(effect: T?): T? {
        if (effect != null) {
            attempt("Effect off") { effect.setEnabled(false) }
            attempt("Effect release") { effect.release() }
        }
        return null
    }

    private fun <T> attempt(name: String, action: () -> T): T? = runCatching(action).onFailure { problem ->
        // Once is enough: a phone without equalizer would fill the whole report.
        if (reported.add(name) && problem is Exception) ErrorLog.add(name, problem)
    }.getOrNull()

    private val reported = HashSet<String>()
}
