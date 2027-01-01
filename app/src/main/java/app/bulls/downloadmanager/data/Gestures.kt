package app.bulls.downloadmanager.data

import androidx.compose.runtime.Immutable

/** One straight piece of a drawn gesture. */
enum class Way(internal val mark: Char) { UP('U'), DOWN('D'), LEFT('L'), RIGHT('R') }

/** A shape that the user draws on a page with two fingers, and what it does. */
@Immutable
data class OwnGesture(val ways: List<Way>, val action: GestureAction) {
    internal val isWhole: Boolean get() = ways.isNotEmpty() && action != GestureAction.NOTHING
}

object OwnGestures {
    val usual: List<OwnGesture> = listOf(OwnGesture(listOf(Way.LEFT), GestureAction.NEXT_TAB), OwnGesture(listOf(Way.RIGHT), GestureAction.PREVIOUS_TAB))

    /** "DR:CLOSE_TAB;U:TOP" */
    fun write(gestures: List<OwnGesture>): String = gestures.joinToString(";") { one -> one.ways.joinToString("") { "${it.mark}" } + ":" + one.action.name }

    /** Null means that nothing was ever saved. Skips what it does not know. */
    fun read(text: String?): List<OwnGesture> {
        if (text == null) return usual
        return text.split(";").mapNotNull { entry ->
            val shape = entry.substringBefore(":")
            val ways = shape.mapNotNull { mark -> Way.entries.firstOrNull { it.mark == mark } }
            val action = GestureAction.entries.firstOrNull { it.name == entry.substringAfter(":", "") }
            if (action == null || ways.size != shape.length) null else OwnGesture(ways, action).takeIf { it.isWhole }
        }.distinctBy { it.ways }
    }
}
