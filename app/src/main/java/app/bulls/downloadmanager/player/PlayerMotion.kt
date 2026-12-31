package app.bulls.downloadmanager.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The few things that moving through a video needs from the player. */
interface MovablePlayer {
    val positionMs: Long

    /** 0 when it is not known. */
    val durationMs: Long
    val canSeek: Boolean
    val isLoading: Boolean

    /** True for files on the phone, where every jump shows its picture at once. */
    val isLocal: Boolean
    var wantsToPlay: Boolean
    var speed: Float
    var volume: Float

    /** [exact] shows precisely this moment. Otherwise the nearest full picture, which is much faster. */
    fun seekTo(positionMs: Long, exact: Boolean)
}

/**
 * Sound on or off, dragging through the video, and twice the speed forwards or backwards while a finger is held.
 * Main thread only.
 */
class PlayerMotion(private val scope: CoroutineScope, private val now: () -> Long, private val player: () -> MovablePlayer?) {
    /** The user's own choice. Everything that changes the volume for a moment comes back to it. */
    var isMuted by mutableStateOf(false)
        private set

    /** Where the video will go on, while the finger is still moving. */
    var target by mutableStateOf<Long?>(null)
        private set
    var startedAt = 0L
        private set

    private enum class Kind { SCRUB, FORWARD, REWIND }

    private var kind: Kind? = null
    private var wasPlaying = false
    private var speedBefore = 1f
    private var rewind: Job? = null
    private var lastJump = 0L

    fun mute(muted: Boolean) {
        isMuted = muted
        applyVolume()
    }

    private fun applyVolume() {
        player()?.volume = if (isMuted || kind == Kind.REWIND) 0f else 1f
    }

    /** A new video starts with sound, at normal speed. */
    fun reset() {
        rewind?.cancel()
        kind = null
        target = null
        isMuted = false
    }

    fun startScrub(): Boolean {
        val video = player()?.takeIf { kind == null && it.canSeek && it.durationMs > 0 } ?: return false
        begin(Kind.SCRUB, video)
        video.wantsToPlay = false
        return true
    }

    /** [part] of the width of the screen. The whole width is 100 seconds, or the whole video when it is shorter. */
    fun scrub(part: Float) {
        val video = player()?.takeIf { kind == Kind.SCRUB } ?: return
        val width = minOf(SCREEN_MS, video.durationMs)
        val wanted = (startedAt + (part * width).toLong()).coerceIn(0, video.durationMs)
        target = wanted
        // Over the internet each jump would load again, so there the picture only follows at the end.
        if (video.isLocal) preview(video, wanted)
    }

    fun endScrub(isCancelled: Boolean) {
        if (kind != Kind.SCRUB) return
        finish(if (isCancelled) startedAt else target)
    }

    fun startForward(): Boolean {
        val video = player()?.takeIf { kind == null } ?: return false
        begin(Kind.FORWARD, video)
        target = null
        video.speed = 2f
        video.wantsToPlay = true
        return true
    }

    /**
     * No player can run backwards, so this jumps back half a second, four times a second. It counts for itself: a jump
     * lands on the nearest full picture, which can be seconds away, and asking the player where it is would get stuck
     * on that picture for ever.
     */
    fun startRewind(): Boolean {
        val video = player()?.takeIf { kind == null && it.canSeek } ?: return false
        begin(Kind.REWIND, video)
        video.wantsToPlay = false
        applyVolume()
        rewind = scope.launch {
            var position = startedAt
            while (true) {
                delay(STEP_MS)
                position = (position - STEP_MS * 2).coerceAtLeast(0)
                target = position
                preview(player() ?: break, position)
            }
        }
        return true
    }

    fun endHold() {
        when (kind) {
            Kind.FORWARD -> finish(null)
            Kind.REWIND -> finish(target)
            else -> Unit
        }
    }

    private fun begin(next: Kind, video: MovablePlayer) {
        kind = next
        wasPlaying = video.wantsToPlay
        speedBefore = video.speed
        startedAt = video.positionMs
        target = startedAt
        lastJump = 0
    }

    private fun preview(video: MovablePlayer, position: Long) {
        // The picture before has to arrive first, or a slow phone would show none at all.
        if (video.isLoading || now() - lastJump < JUMP_MS) return
        lastJump = now()
        video.seekTo(position, exact = false)
    }

    /** Puts everything back exactly as it was, except for the place in the video. */
    private fun finish(position: Long?) {
        rewind?.cancel()
        val ended = kind
        kind = null
        target = null
        val video = player() ?: return
        if (position != null) video.seekTo(position, exact = true)
        if (ended == Kind.FORWARD) video.speed = speedBefore
        applyVolume()
        video.wantsToPlay = wasPlaying
    }

    private companion object {
        const val SCREEN_MS = 100_000L
        const val STEP_MS = 250L
        const val JUMP_MS = 120L
    }
}
