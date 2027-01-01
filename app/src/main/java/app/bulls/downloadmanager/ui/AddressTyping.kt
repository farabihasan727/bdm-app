package app.bulls.downloadmanager.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * What stands in the address field while the user types. Before that the field shows only the name of the site.
 */
@Stable
class AddressTyping {
    var value by mutableStateOf(TextFieldValue(""))
        private set

    /** The name, until the user has really typed something. */
    private var untouched: String? = null

    /** Shows the whole link, selected, so the next letter replaces it. [name] is what the field showed until now. */
    fun begin(url: String, name: String) {
        value = TextFieldValue(url, TextRange(0, url.length))
        untouched = name
    }

    fun change(next: TextFieldValue) {
        // The tap that opened the field still moves the cursor in the old text. Taken as it is, it would bring that back.
        if (next.text == untouched) return
        untouched = null
        value = next
    }

    fun clear() {
        untouched = null
        value = TextFieldValue("")
    }
}
