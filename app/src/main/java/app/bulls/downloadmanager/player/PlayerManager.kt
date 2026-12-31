package app.bulls.downloadmanager.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.session.MediaSession
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.extractor.SubtitleLanguage
import app.bulls.downloadmanager.subtitle.SubtitleSource
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One quality to play. [audioUrl] is set when picture and sound are separate files. */
data class PlayOption(
    val label: String,
    val url: String,
    val audioUrl: String? = null,
    val isHls: Boolean = false,
    /** For streams: the highest quality to use. 0 lets the player follow the connection speed. */
    val maxQuality: Int = 0,
)

/** A subtitle file on the phone. */
data class PlaySubtitle(val uri: String, val isVtt: Boolean, val language: String?, val label: String = "Subtitles")

/** One sound, subtitle or quality that is inside the video. */
class TrackChoice(val label: String, val isSelected: Boolean, val select: () -> Unit)

data class PlayItem(
    val title: String,
    val options: List<PlayOption>,
    val headers: Map<String, String> = emptyMap(),
    /** Identifies the video for "continue where I stopped". Null for incognito. */
    val positionKey: String? = null,
    val isAudio: Boolean = false,
    /** From the Private Vault: its name stays out of notifications and it closes with the app. */
    val isSecret: Boolean = false,
    /** The first one is shown. */
    val subtitles: List<PlaySubtitle> = emptyList(),
    /** Set for videos on this phone, which can get subtitles of their own. */
    val source: SubtitleSource? = null,
)

/** The app's own player. It lives outside the screen, so sound can go on when the screen is off. Main thread only. */
class PlayerManager(private val context: Context, private val positions: PositionDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var item by mutableStateOf<PlayItem?>(null)
        private set
    var option by mutableStateOf<PlayOption?>(null)
        private set
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    /** Null until the shape of the picture is known. */
    var isWide by mutableStateOf<Boolean?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var session: MediaSession? = null
        private set
    private var saver: Job? = null
    private var tracks by mutableStateOf(Tracks.EMPTY)
    var speed by mutableStateOf(1f)
        private set

    /** Mute, dragging, and holding for twice the speed. */
    val motion = PlayerMotion(scope, SystemClock::elapsedRealtime) { player?.let(::Movable) }

    fun open(newItem: PlayItem, choice: PlayOption = newItem.options.first()) {
        close()
        val created = createPlayer()
        player = created
        session = MediaSession.Builder(context, created).setSessionActivity(openAppIntent()).build()
        item = newItem
        try {
            context.startService(Intent(context, PlaybackService::class.java))
        } catch (_: IllegalStateException) {
            // The app is no longer in front. The video still plays while it is visible.
        }
        scope.launch {
            val saved = newItem.positionKey?.let { positions.get(it) }?.takeIf { it.worthResuming }
            if (item === newItem) play(newItem, choice, saved?.positionMs ?: 0)
        }
        saver = scope.launch {
            while (true) {
                delay(5_000)
                if (isPlaying) savePosition()
            }
        }
    }

    /** A file got a new address. "Continue where I stopped" goes with it. */
    fun fileMoved(old: String, new: String) {
        if (old != new) scope.launch { positions.move("file:$old", "file:$new") }
    }

    fun choose(choice: PlayOption) {
        val current = item ?: return
        play(current, choice, player?.currentPosition ?: 0)
    }

    fun retry() {
        val current = item ?: return
        play(current, option ?: return, player?.currentPosition ?: 0)
    }

    fun seekBy(seconds: Int) {
        val active = player ?: return
        val end = active.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        active.seekTo((active.currentPosition + seconds * 1000L).coerceIn(0, end))
    }

    fun pause() {
        player?.pause()
        savePosition()
    }

    fun chooseSpeed(value: Float) {
        player?.setPlaybackSpeed(value)
    }

    /** New subtitles for the video that is open right now. It goes on from the same place. */
    fun replaceSubtitles(source: SubtitleSource, subtitles: List<PlaySubtitle>) {
        scope.launch {
            val current = item?.takeIf { it.source == source } ?: return@launch
            val active = player ?: return@launch
            val changed = current.copy(subtitles = subtitles)
            item = changed
            motion.endHold()
            motion.endScrub(isCancelled = false)
            // The new ones are shown, even when subtitles were switched off before.
            active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            play(changed, option ?: return@launch, active.currentPosition, active.playWhenReady)
        }
    }

    // region Sound, subtitles and quality inside the video

    val sounds: List<TrackChoice> get() = choices(C.TRACK_TYPE_AUDIO) { format, number ->
        val name = format.label ?: format.language?.let(SubtitleLanguage::nameOf) ?: "Sound $number"
        if (format.channelCount > 2) "$name, surround" else name
    }

    val subtitles: List<TrackChoice> get() {
        val found = choices(C.TRACK_TYPE_TEXT) { format, number -> format.label ?: format.language?.let(SubtitleLanguage::nameOf) ?: "Subtitles $number" }
        if (found.isEmpty()) return found
        return listOf(TrackChoice("Off", found.none { it.isSelected }) { change { setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) } }) + found
    }

    /** Only for videos that hold several qualities in themselves. The others offer theirs through PlayItem.options. */
    val qualities: List<TrackChoice> get() {
        if (item?.options.orEmpty().size > 1) return emptyList()
        val found = choices(C.TRACK_TYPE_VIDEO) { format, number -> if (format.height > 0) "${format.height}p" else "Quality $number" }
        return if (found.size > 1) found else emptyList()
    }

    private fun choices(type: Int, name: (Format, Int) -> String): List<TrackChoice> {
        var number = 0
        return tracks.groups.filter { it.type == type }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                TrackChoice(name(group.getTrackFormat(index), ++number), group.isTrackSelected(index)) {
                    change {
                        setTrackTypeDisabled(type, false)
                        setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    }
                }
            }
        }
    }

    private fun change(edit: TrackSelectionParameters.Builder.() -> Unit) {
        val active = player ?: return
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon().apply(edit).build()
    }

    // endregion

    fun close() {
        motion.reset()
        savePosition()
        saver?.cancel()
        session?.release()
        session = null
        player?.release()
        player = null
        item = null
        option = null
        isWide = null
        isPlaying = false
        tracks = Tracks.EMPTY
        speed = 1f
        error = null
        context.stopService(Intent(context, PlaybackService::class.java))
    }

    /** With the screen off only the sound is decoded, which saves a lot of battery. */
    fun setPictureEnabled(enabled: Boolean) {
        val active = player ?: return
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
    }

    private fun createPlayer(): ExoPlayer {
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        // The phone's own hardware decoder first. If it fails at the start, the next one gets a try.
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
        // Starts and jumps quickly, and keeps the last ten seconds, so a double tap back does not load again.
        val buffers = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 60_000, 1_000, 2_000)
            .setBackBuffer(10_000, true)
            .build()
        val created = ExoPlayer.Builder(context, renderers)
            .setLoadControl(buffers)
            // The screen follows the film's frame rate, but only when that does not make it go black for a moment.
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setAudioAttributes(sound, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        created.trackSelectionParameters = created.trackSelectionParameters.buildUpon()
            // Without this, streams never go above the resolution of the phone's screen.
            .clearViewportSizeConstraints()
            .build()
        created.addListener(object : Player.Listener {
            override fun onTracksChanged(found: Tracks) {
                tracks = found
            }

            override fun onPlaybackParametersChanged(parameters: PlaybackParameters) {
                speed = parameters.speed
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) savePosition()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) isWide = videoSize.width >= videoSize.height
            }

            override fun onPlayerError(problem: PlaybackException) {
                ErrorLog.add("Player ${hostOf(option?.url.orEmpty())}", problem, isPrivate = item?.positionKey == null || item?.isSecret == true)
                error = "This video could not be played. Try another quality, or download it."
            }
        })
        return created
    }

    private fun play(target: PlayItem, choice: PlayOption, startMs: Long, start: Boolean = true) {
        val active = player ?: return
        option = choice
        error = null
        val video = source(target, choice.url, choice.isHls)
        val media = if (choice.audioUrl != null) MergingMediaSource(video, source(target, choice.audioUrl, choice.isHls)) else video
        val quality = choice.maxQuality.takeIf { it > 0 }
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, quality ?: Int.MAX_VALUE)
            .setMinVideoSize(0, quality ?: 0)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .build()
        active.setMediaSource(media, startMs)
        active.prepare()
        if (start) active.play()
    }

    /** What PlayerMotion may do with the player. */
    private inner class Movable(private val active: ExoPlayer) : MovablePlayer {
        override val positionMs get() = active.currentPosition
        override val durationMs get() = active.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        override val canSeek get() = active.isCurrentMediaItemSeekable
        override val isLoading get() = active.playbackState == Player.STATE_BUFFERING
        override val isLocal get() = option?.url.orEmpty().let { it.startsWith("content:") || it.startsWith("file:") }
        override var wantsToPlay
            get() = active.playWhenReady
            set(value) {
                active.playWhenReady = value
            }
        override var speed
            get() = active.playbackParameters.speed
            set(value) = active.setPlaybackSpeed(value)
        override var volume
            get() = active.volume
            set(value) {
                active.volume = value
            }

        override fun seekTo(positionMs: Long, exact: Boolean) {
            active.setSeekParameters(if (exact) SeekParameters.DEFAULT else SeekParameters.CLOSEST_SYNC)
            active.seekTo(positionMs)
        }
    }

    private fun source(target: PlayItem, url: String, isHls: Boolean): MediaSource {
        val agent = target.headers["User-Agent"]
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        if (agent != null) http.setUserAgent(agent)
        val home = hostOf(url)
        // Cookies go only to the video's own site, never to other servers a stream points at.
        val withHeaders = ResolvingDataSource.Factory(http) { request ->
            val sameSite = hostOf(request.uri.toString()) == home
            request.withAdditionalHeaders(target.headers.filterKeys { it != "User-Agent" && (it != "Cookie" || sameSite) })
        }
        val media = MediaItem.Builder()
            .setUri(Uri.parse(url))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(if (target.isSecret) "Private video" else target.title).build())
        if (isHls) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        val files = target.subtitles.mapIndexed { i, subtitle ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.uri))
                .setMimeType(if (subtitle.isVtt) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(subtitle.language)
                .setLabel(subtitle.label)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        media.setSubtitleConfigurations(files)
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(context, withHeaders)).createMediaSource(media.build())
    }

    private fun savePosition() {
        val active = player ?: return
        val key = item?.positionKey ?: return
        val duration = active.duration
        if (duration == C.TIME_UNSET || duration < 60_000 || active.currentPosition <= 0) return
        val position = SavedPosition(key, active.currentPosition, duration)
        scope.launch { positions.save(position) }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        2,
        Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_PLAYER),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
