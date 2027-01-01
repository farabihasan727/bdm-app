package app.bulls.downloadmanager.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The search for words in an open page. [number] is the place that is shown, counted from one. */
@Stable
class FindInPage {
    var text by mutableStateOf("")
        internal set
    var number by mutableIntStateOf(0)
        internal set
    var count by mutableIntStateOf(0)
        internal set
}
