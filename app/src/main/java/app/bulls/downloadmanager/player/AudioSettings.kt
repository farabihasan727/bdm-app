package app.bulls.downloadmanager.player

import androidx.compose.runtime.Immutable
import kotlin.math.ln
import kotlin.math.roundToInt

/** How the audio player plays. Kept for the next time. */
@Immutable
data class AudioSettings(
    val speed: Float = 1f,
    /** Jumps over the quiet parts of a lecture. */
    val skipSilence: Boolean = false,
    val sound: SoundSettings = SoundSettings(),
) {
    companion object {
        const val SLOWEST = 0.5f
        const val FASTEST = 2.5f
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)

        /** To steps of 0.05, without the tails of computer numbers such as 1.1500001. */
        fun tidy(speed: Float): Float = (speed.coerceIn(SLOWEST, FASTEST) * 20).roundToInt() / 20f
    }
}

/** A point of the equalizer's curve. [level] is in thousandths of a bel: 100 are one decibel. */
@Immutable
data class BandGain(val hertz: Int, val level: Int)

enum class SoundPreset(val label: String, private val levels: List<Int>) {
    NORMAL("Normal", listOf(0, 0, 0, 0, 0)),
    BASS("Bass Boost", listOf(600, 400, 0, 0, 0)),
    VOICE("Vocal / Podcast", listOf(-300, 0, 400, 400, 100)),
    POP("Pop", listOf(-100, 200, 400, 200, -100)),
    ROCK("Rock", listOf(500, 300, -100, 300, 500)),
    CLASSICAL("Classical", listOf(400, 200, -100, 200, 400)),
    CUSTOM("Custom", listOf(0, 0, 0, 0, 0));

    val curve: List<BandGain> get() = HERTZ.zip(levels, ::BandGain)

    private companion object {
        /** Where the five bands of most phones are. */
        val HERTZ = listOf(60, 230, 910, 3_600, 14_000)
    }
}

@Immutable
data class SoundSettings(
    val isOn: Boolean = false,
    val preset: SoundPreset = SoundPreset.NORMAL,
    /** The user's own curve. Used with [SoundPreset.CUSTOM]. */
    val custom: List<BandGain> = SoundPreset.NORMAL.curve,
    /** 0 to 1000, as Android counts it. */
    val bass: Int = 0,
    /** 0 to 1000 thousandths of a bel, which is 10 dB. */
    val boost: Int = 0,
) {
    /** The level for each band of this phone. Phones differ in number and place of their bands, so the curve is read between its points. */
    fun levels(bands: EqualizerBands): List<Int> {
        val curve = if (preset == SoundPreset.CUSTOM) custom else preset.curve
        return bands.hertz.map { levelAt(curve, it).coerceIn(bands.lowest, bands.highest) }
    }

    /** One slider was moved. The other bands stay where they are, whichever preset they came from. */
    fun withBand(bands: EqualizerBands, index: Int, level: Int): SoundSettings {
        val now = levels(bands).toMutableList()
        now[index] = level.coerceIn(bands.lowest, bands.highest)
        return copy(preset = SoundPreset.CUSTOM, custom = bands.hertz.zip(now, ::BandGain))
    }

    companion object {
        const val MOST = 1_000

        /** Above this, small speakers can begin to rattle. */
        const val LOUD = 600

        fun write(curve: List<BandGain>): String = curve.joinToString(",") { "${it.hertz}:${it.level}" }

        fun read(text: String?): List<BandGain> = text.orEmpty().split(',').mapNotNull { point ->
            val (hertz, level) = point.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return@mapNotNull null
            BandGain(hertz, level).takeIf { hertz in 1..30_000 && level in -3_000..3_000 }
        }.sortedBy { it.hertz }.ifEmpty { SoundPreset.NORMAL.curve }

        /** Between two points on a straight line, with the pitch counted as the ear hears it. */
        private fun levelAt(curve: List<BandGain>, hertz: Int): Int {
            if (curve.isEmpty()) return 0
            val above = curve.firstOrNull { it.hertz >= hertz } ?: return curve.last().level
            val below = curve.lastOrNull { it.hertz <= hertz } ?: return above.level
            if (above.hertz == below.hertz) return above.level
            val part = ln(hertz / below.hertz.toFloat()) / ln(above.hertz / below.hertz.toFloat())
            return (below.level + (above.level - below.level) * part).roundToInt()
        }
    }
}

/** What the equalizer of this phone can do. */
@Immutable
data class EqualizerBands(val hertz: List<Int>, val lowest: Int, val highest: Int)
