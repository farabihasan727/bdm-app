package app.bulls.downloadmanager.util

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One step that can be taken back. [text] says what happened. */
class UndoOffer(val text: String, val undo: suspend () -> Unit)

/** Whoever deletes something puts the way back here. The screen then asks for a few seconds. */
@Stable
class UndoDesk {
    var offered by mutableStateOf<UndoOffer?>(null)
        private set

    fun offer(text: String, undo: suspend () -> Unit) {
        offered = UndoOffer(text, undo)
    }

    /** A newer offer stays. */
    fun isOver(offer: UndoOffer) {
        if (offered === offer) offered = null
    }
}
