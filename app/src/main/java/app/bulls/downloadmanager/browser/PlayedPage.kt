package app.bulls.downloadmanager.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Remembers on which page something was played. The download button waits for that. */
@Stable
class PlayedPage {
    private var played by mutableStateOf("")

    fun onPlaying(url: String) {
        played = pageOf(url)
    }

    fun isOn(url: String): Boolean = played.isNotEmpty() && played == pageOf(url)

    private fun pageOf(url: String) = url.substringBefore('#')
}
