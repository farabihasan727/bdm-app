package app.bulls.downloadmanager.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.media3.common.Timeline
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
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.extractor.SubtitleLanguage
import app.bulls.downloadmanager.subtitle.SubtitleSource
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

/**
 * The app's own player. It lives outside the screen, so sound can go on when the screen is off. A video covers the whole
 * screen. Something to listen to can also shrink into a small bar: see [isListening] and [isExpanded]. Main thread only.
 */
class PlayerManager(
    private val context: Context,
    private val positions: PositionDao,
    private val settings: SettingsStore,
    private val library: TrackLibrary,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var item by mutableStateOf<PlayItem?>(null)
        private set
    var option by mutableStateOf<PlayOption?>(null)
        private set
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    /** Like [isPlaying], but also true while it is still loading. This is what a play button shows. */
    var willPlay by mutableStateOf(false)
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

    /** True while the audio player is used, also for the sound of a video. */
    var isListening by mutableStateOf(false)
        private set

    /** The audio player fills the screen. Otherwise it is the small bar above the tabs. */
    var isExpanded by mutableStateOf(false)
        private set
    var queue by mutableStateOf(PlayQueue())
        private set

    /** The place in [queue] that plays right now. */
    var currentId by mutableStateOf<Long?>(null)
        private set
    var isShuffled by mutableStateOf(false)
        private set
    var repeat by mutableStateOf(RepeatChoice.OFF)
        private set

    /** Title, artist and cover from the file itself. Null until it has been read. */
    var info by mutableStateOf<TrackInfo?>(null)
        private set
    var audio by mutableStateOf(AudioSettings())
        private set
    val effects = AudioEffectsController()

    /** Counts up when new lyrics were made or chosen. */
    var lyricsVersion by mutableIntStateOf(0)
        private set

    /** 0 to 1. The sleep timer turns it down at its end. */
    private var fade = 1f
    private var wantedVolume = 1f
    private var isHidden = false
    private var lastId = 0L
    private var failures = 0
    private val resumeAt = HashMap<String, Long>()
    private val durations = HashMap<Long, Long>()
    private var audioSaver: Job? = null

    /** Mute, dragging, and holding for twice the speed. */
    val motion = PlayerMotion(scope, SystemClock::elapsedRealtime) { player?.let(::Movable) }

    val sleep = SleepTimer(scope, SystemClock::elapsedRealtime, object : SleepyPlayer {
        override val trackLeftMs: Long?
            get() {
                val active = player ?: return null
                val duration = active.duration.takeIf { it != C.TIME_UNSET } ?: return null
                return ((duration - active.currentPosition) / active.playbackParameters.speed.coerceAtLeast(0.1f)).toLong()
            }

        override fun fade(volume: Float) {
            fade = volume
            player?.volume = wantedVolume * volume
        }

        override fun pause() = this@PlayerManager.pause()

        override fun pauseAtTrackEnd(enabled: Boolean) {
            player?.pauseAtEndOfMediaItems = enabled
        }
    })

    /** True when there is a picture to switch to. */
    val hasVideo: Boolean get() = tracks.groups.any { group -> group.type == C.TRACK_TYPE_VIDEO && (0 until group.length).any { group.isTrackSupported(it) } }

    init {
        scope.launch {
            audio = settings.flow.first().audio
            if (isListening) applyAudio(withSpeed = item?.isAudio == true)
        }
    }

    /** Opens one file. A video with [asAudio] only plays its sound. */
    fun open(newItem: PlayItem, choice: PlayOption = newItem.options.first(), asAudio: Boolean = false) =
        start(listOf(newItem), 0, choice, newItem.isAudio || asAudio)

    /** Plays [items] one after the other, beginning with the one at [index]. */
    fun listen(items: List<PlayItem>, index: Int) {
        val wanted = items.getOrNull(index) ?: return
        val now = item
        if (now != null && isListening && now.options.first().url == wanted.options.first().url) {
            // It is playing already. Starting over would be a surprise.
            isExpanded = true
            player?.let { if (it.playbackState != Player.STATE_ENDED) it.play() else jump(currentId ?: return, 0) }
            return
        }
        val (shown, place) = PlayQueue.cut(items, index)
        start(shown, place, shown[place].options.first(), asAudio = true)
    }

    private fun start(items: List<PlayItem>, index: Int, choice: PlayOption, asAudio: Boolean) {
        // Someone who chooses another song still wants to fall asleep.
        if (!asAudio) sleep.cancel()
        release()
        val created = createPlayer(forMusic = items[index].isAudio)
        player = created
        session = MediaSession.Builder(context, created).setSessionActivity(openAppIntent()).setCallback(SessionRules).build()
        val entries = items.map { QueueEntry(++lastId, it) }
        val first = entries[index]
        queue = PlayQueue(entries).let { if (isShuffled && asAudio) it.shuffle(first.id) else it }
        isListening = asAudio
        isExpanded = asAudio
        isHidden = false
        setCurrent(first, choice)
        effects.attach(created.audioSessionId)
        created.pauseAtEndOfMediaItems = sleep.mode == SleepMode.TRACK
        if (asAudio) applyAudio(withSpeed = first.item.isAudio)
        try {
            context.startService(Intent(context, PlaybackService::class.java))
        } catch (_: IllegalStateException) {
            // The app is no longer in front. It still plays while it is visible.
        }
        scope.launch {
            positions.find(items.mapNotNull { it.positionKey }.distinct()).forEach { saved ->
                val isAudio = items.any { it.positionKey == saved.mediaKey && it.isAudio }
                resumeAt[saved.mediaKey] = SmartResume.startAt(isAudio, saved)
            }
            if (player !== created) return@launch
            load(created, currentId ?: first.id, startOf(first.item), start = true)
        }
        saver = scope.launch {
            while (true) {
                delay(5_000)
                if (isPlaying) savePosition()
            }
        }
    }

    private fun startOf(target: PlayItem): Long = target.positionKey?.let { resumeAt[it] } ?: 0L

    /** Gives the whole queue to the player. */
    private fun load(active: ExoPlayer, id: Long, startMs: Long, start: Boolean) {
        error = null
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon().quality(option).build()
        updatePicture()
        active.setMediaSources(queue.entries.map { mediaOf(it, if (it.id == id) option else null) }, queue.indexOf(id).coerceAtLeast(0), startMs)
        queue.shuffled?.let { active.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(it.toIntArray(), lastId)) }
        active.shuffleModeEnabled = queue.shuffled != null
        active.repeatMode = if (isListening) repeat.forPlayer else Player.REPEAT_MODE_OFF
        active.prepare()
        if (start) active.play()
    }

    /** From now on this is what plays. */
    private fun setCurrent(entry: QueueEntry, choice: PlayOption = entry.item.options.first()) {
        currentId = entry.id
        item = entry.item
        option = choice
        isWide = null
        error = null
        info = library.peek(entry.item)
        scope.launch {
            val found = library.info(entry.item)
            if (currentId != entry.id) return@launch
            info = found
            showTitle(entry, found)
            // The next one shows its cover without waiting, and the notification with it.
            val order = queue.inOrder
            order.getOrNull(order.indexOfFirst { it.id == entry.id } + 1)?.let { library.info(it.item) }
        }
    }

    /** The notification and the earbuds' display get the song's real name instead of that of the file. */
    private fun showTitle(entry: QueueEntry, found: TrackInfo) {
        val active = player ?: return
        val index = queue.indexOf(entry.id)
        if (entry.item.isSecret || found.title.isEmpty() || index !in 0 until active.mediaItemCount) return
        val media = active.getMediaItemAt(index)
        if (media.mediaId != entry.id.toString() || media.mediaMetadata.title == found.title) return
        val titled = media.mediaMetadata.buildUpon().setTitle(found.title).build()
        active.replaceMediaItem(index, media.buildUpon().setMediaMetadata(titled).build())
    }

    // region Listening

    fun expand() {
        if (isListening) isExpanded = true
    }

    fun collapse() {
        isExpanded = false
    }

    /** The picture goes away and the sound simply goes on: same player, same place. */
    fun playAsAudio() {
        if (player == null || isListening) return
        motion.endHold()
        motion.endScrub(isCancelled = false)
        motion.mute(false)
        isListening = true
        isExpanded = true
        updatePicture()
        applyAudio(withSpeed = false)
        player?.repeatMode = repeat.forPlayer
    }

    fun switchToVideo() {
        if (!isListening || !hasVideo) return
        isListening = false
        isExpanded = false
        effects.apply(SoundSettings())
        player?.skipSilenceEnabled = false
        player?.repeatMode = Player.REPEAT_MODE_OFF
        updatePicture()
    }

    fun togglePlay() {
        val active = player ?: return
        when {
            active.playWhenReady && active.playbackState != Player.STATE_ENDED && error == null -> pause()
            error != null -> retry()
            active.playbackState == Player.STATE_ENDED -> {
                active.seekTo(active.currentMediaItemIndex, 0)
                active.play()
            }
            else -> active.play()
        }
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0))
    }

    fun next() {
        player?.run {
            seekToNextMediaItem()
            play()
        }
    }

    /** Within the first seconds it goes to the one before. Later it starts this one again. */
    fun previous() {
        player?.run {
            seekToPrevious()
            play()
        }
    }

    fun jumpTo(id: Long) {
        val entry = queue.entries.firstOrNull { it.id == id } ?: return
        if (id == currentId) player?.play() else jump(id, startOf(entry.item))
    }

    private fun jump(id: Long, positionMs: Long) {
        val active = player ?: return
        val index = queue.indexOf(id).takeIf { it in 0 until active.mediaItemCount } ?: return
        active.seekTo(index, positionMs)
        if (active.playbackState == Player.STATE_IDLE) active.prepare()
        active.play()
    }

    fun shuffle(enabled: Boolean) {
        isShuffled = enabled
        val id = currentId ?: return
        useQueue(if (enabled) queue.shuffle(id) else queue.unshuffle())
    }

    fun repeat(choice: RepeatChoice) {
        repeat = choice
        if (isListening) player?.repeatMode = choice.forPlayer
    }

    fun remove(id: Long) {
        if (queue.entries.size <= 1) return close()
        if (id == currentId) savePosition()
        drop(setOf(id))
    }

    fun clearUpcoming() {
        drop(queue.after(currentId ?: return))
    }

    /** A file was deleted or hidden in the vault. It must not go on under its old name. */
    fun fileGone(address: String) {
        val ids = queue.entries.filter { it.item.options.first().url == address }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        if (ids.size == queue.entries.size) close() else drop(ids)
    }

    private fun drop(ids: Set<Long>) {
        val active = player ?: return
        val before = queue
        // The player tells about its new current file while it removes, and that one is looked up in the new queue.
        queue = before.without(ids)
        if (active.mediaItemCount == before.entries.size) {
            before.entries.indices.reversed().filter { before.entries[it].id in ids }.forEach(active::removeMediaItem)
        }
        useQueue(queue)
    }

    /** [place] counts in the order of playing. */
    fun move(id: Long, place: Int) {
        val active = player ?: return
        val from = queue.indexOf(id)
        val changed = queue.move(id, place)
        if (changed.shuffled == null && active.mediaItemCount == queue.entries.size && from >= 0) active.moveMediaItem(from, changed.indexOf(id))
        useQueue(changed)
    }

    private fun useQueue(changed: PlayQueue) {
        queue = changed
        val active = player ?: return
        val order = changed.shuffled
        if (order != null && order.size == active.mediaItemCount) active.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), lastId))
        active.shuffleModeEnabled = order != null
    }

    /** Speed, silence and equalizer. Used at once; written down when the finger has come to rest. */
    fun changeAudio(next: AudioSettings) {
        audio = next
        if (isListening) applyAudio(withSpeed = true)
        audioSaver?.cancel()
        audioSaver = scope.launch {
            delay(400)
            settings.setAudio(next)
        }
    }

    private fun applyAudio(withSpeed: Boolean) {
        val active = player ?: return
        if (withSpeed && active.playbackParameters.speed != audio.speed) active.setPlaybackSpeed(audio.speed)
        if (active.skipSilenceEnabled != audio.skipSilence) active.skipSilenceEnabled = audio.skipSilence
        effects.apply(audio.sound)
    }

    fun lyricsChanged() {
        lyricsVersion++
    }

    // endregion

    /** A file got a new address. "Continue where I stopped" goes with it. */
    fun fileMoved(old: String, new: String) {
        if (old == new) return
        scope.launch { positions.move("file:$old", "file:$new") }
        resumeAt.remove("file:$old")?.let { resumeAt["file:$new"] = it }
        val before = queue
        if (before.entries.none { it.item.options.first().url == old }) return
        queue = before.change { entry ->
            val first = entry.item.options.first()
            if (first.url != old) return@change entry
            entry.copy(item = entry.item.copy(options = listOf(first.copy(url = new)) + entry.item.options.drop(1), positionKey = entry.item.positionKey?.let { "file:$new" }))
        }
        val active = player ?: return
        queue.entries.forEachIndexed { index, entry ->
            if (entry === before.entries[index] || entry.item == before.entries[index].item) return@forEachIndexed
            if (entry.id == currentId) {
                // The open file goes on under its new name. Only the next start needs the address.
                item = entry.item
                option = entry.item.options.first()
            } else if (active.mediaItemCount == queue.entries.size) {
                active.addMediaSource(index + 1, mediaOf(entry, null))
                active.removeMediaItem(index)
            }
        }
        useQueue(queue)
    }

    fun choose(choice: PlayOption) {
        reload(choice, player?.currentPosition ?: 0)
    }

    fun retry() {
        failures = 0
        reload(option ?: return, player?.currentPosition ?: 0)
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
            queue = queue.change { if (it.item.source == source) it.copy(item = it.item.copy(subtitles = subtitles)) else it }
            lyricsVersion++
            val current = item?.takeIf { it.source == source } ?: return@launch
            val active = player ?: return@launch
            item = current.copy(subtitles = subtitles)
            // The audio player shows them as a text beside the sound, so the sound is left alone.
            if (current.isAudio) return@launch
            motion.endHold()
            motion.endScrub(isCancelled = false)
            // The new ones are shown, even when subtitles were switched off before.
            active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            reload(option ?: return@launch, active.currentPosition, active.playWhenReady)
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
        sleep.cancel()
        release()
        context.stopService(Intent(context, PlaybackService::class.java))
    }

    private fun release() {
        motion.reset()
        savePosition()
        saver?.cancel()
        session?.release()
        session = null
        effects.release()
        player?.release()
        player = null
        queue = PlayQueue()
        currentId = null
        info = null
        isListening = false
        isExpanded = false
        fade = 1f
        wantedVolume = 1f
        failures = 0
        durations.clear()
        item = null
        option = null
        isWide = null
        isPlaying = false
        willPlay = false
        tracks = Tracks.EMPTY
        speed = 1f
        error = null
    }

    /** With the screen off only the sound is decoded, which saves a lot of battery. */
    fun setPictureEnabled(enabled: Boolean) {
        isHidden = !enabled
        updatePicture()
    }

    private fun updatePicture() {
        val active = player ?: return
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isHidden || isListening)
            .build()
    }

    private fun createPlayer(forMusic: Boolean): ExoPlayer {
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (forMusic) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE).build()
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
                if (playing) failures = 0 else savePosition()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) = effects.attach(audioSessionId)

            override fun onTimelineChanged(timeline: Timeline, reason: Int) = noteDuration()

            override fun onPlaybackStateChanged(playbackState: Int) {
                noteDuration()
                noteWill()
                if (playbackState == Player.STATE_ENDED) sleep.onTrackEnd()
            }

            private fun noteWill() {
                willPlay = created.playWhenReady && created.playbackState != Player.STATE_ENDED && created.playbackState != Player.STATE_IDLE
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                noteWill()
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleep.onTrackEnd()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                // Also from a watch or a car. Videos never repeat, and that is not the user's choice for music.
                if (isListening) repeat = RepeatChoice.entries.first { it.forPlayer == repeatMode }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled != (queue.shuffled != null)) shuffle(shuffleModeEnabled)
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                val left = old.mediaItem?.mediaId?.toLongOrNull() ?: return
                if (reason == Player.DISCONTINUITY_REASON_REMOVE) return
                // Also when the same one starts again because of "repeat".
                val isOver = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                if (!isOver && old.mediaItemIndex == new.mediaItemIndex) return
                queue.entries.firstOrNull { it.id == left }?.let { remember(it, old.positionMs, isOver) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId?.toLongOrNull() ?: return
                if (id == currentId) return
                val entry = queue.entries.firstOrNull { it.id == id } ?: return
                setCurrent(entry)
                // A song among the sounds of videos, for example. It has no picture to show.
                if (entry.item.isAudio && !isListening) playAsAudio()
                // A jump from the queue brings its place with it.
                val start = startOf(entry.item)
                if (start > 0 && created.currentPosition < start) created.seekTo(start)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) isWide = videoSize.width >= videoSize.height
            }

            override fun onPlayerError(problem: PlaybackException) {
                ErrorLog.add("Player ${hostOf(option?.url.orEmpty())}", problem, isPrivate = item?.positionKey == null || item?.isSecret == true)
                val isSound = item?.isAudio == true
                error = if (isSound) "This file could not be played." else "This video could not be played. Try another quality, or download it."
                // One file that was deleted must not end the music. But a queue full of them must not run in circles.
                if (isListening && created.hasNextMediaItem() && ++failures < queue.entries.size) {
                    created.seekToNextMediaItem()
                    created.prepare()
                }
            }
        })
        return created
    }

    /** The same thing again in another quality, with other subtitles, or after a problem. */
    private fun reload(choice: PlayOption, startMs: Long, start: Boolean = true) {
        val active = player ?: return
        val id = currentId ?: return
        option = choice
        load(active, id, startMs, start)
    }

    private fun TrackSelectionParameters.Builder.quality(choice: PlayOption?): TrackSelectionParameters.Builder {
        val quality = choice?.maxQuality?.takeIf { it > 0 }
        return setMaxVideoSize(Int.MAX_VALUE, quality ?: Int.MAX_VALUE).setMinVideoSize(0, quality ?: 0)
    }

    private fun mediaOf(entry: QueueEntry, choice: PlayOption?): MediaSource {
        val wanted = choice ?: entry.item.options.first()
        val main = source(entry, wanted.url, wanted.isHls)
        return if (wanted.audioUrl != null) MergingMediaSource(main, source(entry, wanted.audioUrl, wanted.isHls)) else main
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
            get() = wantedVolume
            set(value) {
                wantedVolume = value
                active.volume = value * fade
            }

        override fun seekTo(positionMs: Long, exact: Boolean) {
            active.setSeekParameters(if (exact) SeekParameters.DEFAULT else SeekParameters.CLOSEST_SYNC)
            active.seekTo(positionMs)
        }
    }

    private fun source(entry: QueueEntry, url: String, isHls: Boolean): MediaSource {
        val target = entry.item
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
            .setMediaId(entry.id.toString())
            .setUri(Uri.parse(url))
            .setMediaMetadata(if (target.isSecret) masked() else MediaMetadata.Builder().setTitle(target.title).build())
        if (isHls) media.setMimeType(MimeTypes.APPLICATION_M3U8)
        // Songs show their words as a text beside the music. The player itself does not need them.
        val files = if (target.isAudio) emptyList() else target.subtitles.mapIndexed { i, subtitle ->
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

    /**
     * For the lock screen and the notification. What is set here wins over what the file says, so every field that could
     * tell something is filled, and the cover is the app's own sign.
     */
    private fun masked(): MediaMetadata {
        val name = if (isListening) "Private Audio" else "Private video"
        return MediaMetadata.Builder()
            .setTitle(name).setDisplayTitle(name)
            .setArtist("").setAlbumTitle("").setAlbumArtist("").setSubtitle("").setDescription("")
            .setGenre("").setComposer("").setWriter("").setConductor("").setStation("")
            .setArtworkUri(Uri.parse("android.resource://${context.packageName}/${R.drawable.private_cover}"))
            .build()
    }

    private fun noteDuration() {
        val duration = player?.duration ?: return
        val id = currentId ?: return
        if (duration != C.TIME_UNSET && duration > 0 && player?.currentMediaItem?.mediaId == id.toString()) durations[id] = duration
    }

    private fun savePosition() {
        val active = player ?: return
        val entry = queue.entries.firstOrNull { it.id == currentId } ?: return
        if (active.currentMediaItem?.mediaId != entry.id.toString()) return
        noteDuration()
        remember(entry, active.currentPosition, isOver = false)
    }

    private fun remember(entry: QueueEntry, positionMs: Long, isOver: Boolean) {
        val key = entry.item.positionKey ?: return
        val duration = durations[entry.id] ?: return
        when (if (isOver) SmartResume.Step.FORGET else SmartResume.step(entry.item.isAudio, positionMs, duration)) {
            SmartResume.Step.NOTHING -> Unit
            SmartResume.Step.FORGET -> if (resumeAt.remove(key) != null || isOver) scope.launch { positions.forget(key) }
            SmartResume.Step.KEEP -> {
                val position = SavedPosition(key, positionMs, duration)
                resumeAt[key] = SmartResume.startAt(entry.item.isAudio, position)
                scope.launch { positions.save(position) }
            }
        }
    }

    private val RepeatChoice.forPlayer: Int
        get() = when (this) {
            RepeatChoice.OFF -> Player.REPEAT_MODE_OFF
            RepeatChoice.ALL -> Player.REPEAT_MODE_ALL
            RepeatChoice.ONE -> Player.REPEAT_MODE_ONE
        }

    /** Earbuds, watches and the lock screen may play, pause and jump. Nobody outside may put something else into the queue. */
    private object SessionRules : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_SET_MEDIA_ITEM)
                        .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                        .build(),
                )
                .build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        2,
        Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_PLAYER),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
