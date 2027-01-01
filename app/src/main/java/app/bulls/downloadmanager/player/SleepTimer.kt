package app.bulls.downloadmanager.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the timer may do with the player. */
interface SleepyPlayer {
    /** Until the end of the track, as the clock on the wall counts it. Null when it is not known. */
    val trackLeftMs: Long?

    /** 1 is the usual volume. A muted player stays muted. */
    fun fade(volume: Float)
    fun pause()

    /** The player then stops by itself when the track ends, exactly and also with the screen off. */
    fun pauseAtTrackEnd(enabled: Boolean)
}

enum class SleepMode { OFF, TIME, TRACK }

/** Stops the sound after a while. The last seconds become quieter, so the silence does not wake anybody. Main thread only. */
class SleepTimer(private val scope: CoroutineScope, private val now: () -> Long, private val player: SleepyPlayer) {
    var mode by mutableStateOf(SleepMode.OFF)
        private set

    /** Changes once a second. Only for [SleepMode.TIME]. */
    var leftMs by mutableLongStateOf(0L)
        private set
    private var running: Job? = null
    private var isFading = false

    /** Also for more time: the volume comes back at once. */
    fun start(minutes: Int) {
        cancel()
        val end = now() + minutes.coerceIn(1, LONGEST_MINUTES) * 60_000L
        mode = SleepMode.TIME
        leftMs = end - now()
        running = scope.launch {
            while (true) {
                val left = end - now()
                leftMs = left.coerceAtLeast(0)
                if (left <= 0) break
                follow(left)
                // Exactly on the second, and exactly at the beginning of the fading.
                delay(if (left <= FADE_MS) STEP_MS else minOf((left - 1) % 1_000 + 1, left - FADE_MS))
            }
            finish(shouldPause = true)
        }
    }

    fun startAtTrackEnd() {
        cancel()
        mode = SleepMode.TRACK
        player.pauseAtTrackEnd(true)
        running = scope.launch {
            while (true) {
                val left = player.trackLeftMs
                if (left != null) follow(left)
                delay(if (left != null && left <= FADE_MS + STEP_MS) STEP_MS else 500)
            }
        }
    }

    /** The player has stopped at the end of a track, or there was nothing after it. */
    fun onTrackEnd() {
        if (mode == SleepMode.TRACK) finish(shouldPause = true)
    }

    fun cancel() = finish(shouldPause = false)

    private fun follow(left: Long) {
        if (left <= FADE_MS) {
            isFading = true
            player.fade((left / FADE_MS.toFloat()).coerceIn(0f, 1f))
        } else if (isFading) {
            // The user has jumped back, away from the end of the track.
            isFading = false
            player.fade(1f)
        }
    }

    private fun finish(shouldPause: Boolean) {
        if (mode == SleepMode.OFF) return
        val job = running
        running = null
        if (mode == SleepMode.TRACK) player.pauseAtTrackEnd(false)
        mode = SleepMode.OFF
        leftMs = 0
        if (shouldPause) player.pause()
        // Right after the pause, or the next thing that is played would be silent.
        isFading = false
        player.fade(1f)
        job?.cancel()
    }

    companion object {
        const val LONGEST_MINUTES = 600
        private const val FADE_MS = 4_000L
        private const val STEP_MS = 100L
    }
}
