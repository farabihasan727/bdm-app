package app.bulls.downloadmanager.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A setting while it is being changed, such as the look of the app. The whole app follows it at once, and [save] is only called when a change is done.
 * Writing to the phone's storage with every step of a finger would be slow.
 */
@Stable
class LiveEditor<T : Any>(private val save: (T) -> Unit) {
    private var shown by mutableStateOf<T?>(null)
    private var kept: T? = null
    private val before = mutableStateListOf<T>()

    val canUndo: Boolean get() = before.isNotEmpty()

    /** What the app shows now. [saved] counts until something is changed. */
    fun current(saved: T): T = shown ?: saved

    fun tryOut(look: T) {
        shown = look
    }

    /** False when nothing is different from before. */
    fun keep(saved: T, look: T): Boolean {
        val last = kept ?: saved
        shown = look
        if (look == last) return false
        before += last
        kept = look
        save(look)
        return true
    }

    fun undo() {
        val look = before.removeLastOrNull() ?: return
        shown = look
        kept = look
        save(look)
    }

    /** Steps back belong to one visit of the page. */
    fun forgetSteps() = before.clear()
}
