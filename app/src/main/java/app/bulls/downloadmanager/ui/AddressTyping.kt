package app.bulls.downloadmanager.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.bulls.downloadmanager.data.SearchEntry

/**
 * What stands in the address field while the user types. Before that the field shows only the name of the site.
 */
@Stable
class AddressTyping {
    var value by mutableStateOf(TextFieldValue(""))
        private set

    var isOpen by mutableStateOf(false)
        private set

    /** False while the field still holds the link of the page. That is no search, so all recent ones are shown. */
    var isTyped by mutableStateOf(false)
        private set

    /** A search that was held, while the question about it is on the screen. */
    var removing by mutableStateOf<SearchEntry?>(null)

    /** What the suggestions have to contain. */
    val filter: String get() = if (isTyped) value.text else ""

    /** The name, until the user has really typed something. */
    private var untouched: String? = null

    /** Shows the whole link, selected, so the next letter replaces it. [name] is what the field showed until now. */
    fun begin(url: String, name: String) {
        value = TextFieldValue(url, TextRange(0, url.length))
        untouched = name
        isTyped = false
        isOpen = true
    }

    fun end() {
        isOpen = false
    }

    fun change(next: TextFieldValue) {
        // The tap that opened the field still moves the cursor in the old text. Taken as it is, it would bring that back.
        if (next.text == untouched) return
        untouched = null
        // Moving the cursor is a change too, but not a new text.
        if (next.text != value.text) isTyped = true
        value = next
    }

    fun clear() {
        untouched = null
        isTyped = true
        value = TextFieldValue("")
    }

    /** Puts [query] into the field, ready for more words. */
    fun refine(query: String) {
        val longer = "$query "
        untouched = null
        isTyped = true
        value = TextFieldValue(longer, TextRange(longer.length))
    }
}
