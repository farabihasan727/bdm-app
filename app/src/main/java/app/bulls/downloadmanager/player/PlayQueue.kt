package app.bulls.downloadmanager.player

import androidx.compose.runtime.Immutable
import kotlin.random.Random

/** One place in the queue. The same file may be there twice, so the place has a number of its own. */
@Immutable
data class QueueEntry(val id: Long, val item: PlayItem)

enum class RepeatChoice(val label: String) {
    OFF("Repeat is off"),
    ALL("Repeat all"),
    ONE("Repeat this one");

    val next: RepeatChoice get() = entries[(ordinal + 1) % entries.size]
}

/**
 * What is played, in which order. ExoPlayer holds the same list, so it can go from one file to the next without a gap
 * and with the screen off. [shuffled] holds places in [entries]; null while nothing is mixed.
 */
@Immutable
data class PlayQueue(val entries: List<QueueEntry> = emptyList(), val shuffled: List<Int>? = null) {
    /** As they are played. */
    val inOrder: List<QueueEntry> get() = shuffled?.map { entries[it] } ?: entries

    fun indexOf(id: Long): Int = entries.indexOfFirst { it.id == id }

    /** The one that plays right now comes first, so that all the others are still to come. */
    fun shuffle(firstId: Long, random: Random = Random.Default): PlayQueue {
        val first = indexOf(firstId)
        val others = entries.indices.filter { it != first }.shuffled(random)
        return copy(shuffled = if (first < 0) others else listOf(first) + others)
    }

    fun unshuffle(): PlayQueue = copy(shuffled = null)

    fun without(ids: Set<Long>): PlayQueue {
        val kept = entries.indices.filter { entries[it].id !in ids }
        val newPlace = kept.withIndex().associate { (new, old) -> old to new }
        return PlayQueue(kept.map { entries[it] }, shuffled?.mapNotNull { newPlace[it] })
    }

    /** Everything that would be played after [id]. */
    fun after(id: Long): Set<Long> = inOrder.dropWhile { it.id != id }.drop(1).map { it.id }.toSet()

    /** [place] counts in the order of playing. */
    fun move(id: Long, place: Int): PlayQueue {
        val from = inOrder.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = place.coerceIn(0, entries.size - 1)
        return if (shuffled != null) copy(shuffled = shuffled.moved(from, to)) else copy(entries = entries.moved(from, to))
    }

    fun change(edit: (QueueEntry) -> QueueEntry): PlayQueue = copy(entries = entries.map(edit))

    private fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

    companion object {
        private const val LONGEST = 500

        /** A very long list would only fill the memory. What is around [index] stays. */
        fun <T> cut(items: List<T>, index: Int): Pair<List<T>, Int> {
            if (items.size <= LONGEST) return items to index
            val start = (index - LONGEST / 4).coerceIn(0, items.size - LONGEST)
            return items.subList(start, start + LONGEST).toList() to index - start
        }
    }
}

/** "Continue where I stopped". Songs start over, lectures and long recordings do not. */
object SmartResume {
    enum class Step { KEEP, FORGET, NOTHING }

    private const val LONG_AUDIO_MS = 5 * 60_000L
    private const val LONG_VIDEO_MS = 60_000L
    private const val BACK_MS = 2_000L

    fun isOver(positionMs: Long, durationMs: Long): Boolean = durationMs > 0 && positionMs >= durationMs * 95 / 100

    /** What to do with the place that was just reached. */
    fun step(isAudio: Boolean, positionMs: Long, durationMs: Long): Step = when {
        durationMs < (if (isAudio) LONG_AUDIO_MS else LONG_VIDEO_MS) || positionMs <= 0 -> Step.NOTHING
        isAudio && isOver(positionMs, durationMs) -> Step.FORGET
        else -> Step.KEEP
    }

    /** Speech goes on two seconds earlier, because nobody remembers half a sentence. */
    fun startAt(isAudio: Boolean, saved: SavedPosition?): Long = when {
        saved == null -> 0
        !isAudio -> if (saved.worthResuming) saved.positionMs else 0
        saved.durationMs < LONG_AUDIO_MS || isOver(saved.positionMs, saved.durationMs) -> 0
        else -> (saved.positionMs - BACK_MS).coerceAtLeast(0)
    }
}
