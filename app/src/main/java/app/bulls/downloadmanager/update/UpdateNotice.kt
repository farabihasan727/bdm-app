package app.bulls.downloadmanager.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/**
 * Tells about a new version exactly once: with the window in the app while the app is open, or with one notification
 * when the answer arrives after the user has left. Whoever wants to see it again finds it in the menu.
 */
class UpdateNotice(
    private val updater: AppUpdater,
    private val settings: SettingsStore,
    /** Shows a notification about this version. False when the user does not want any. */
    private val post: (version: String) -> Boolean,
) {
    /** The app is on the screen. */
    @Volatile
    var isVisible = false

    /** The notification was tapped. */
    var isWanted by mutableStateOf(false)

    /** Two looks at the same time would only ask GitHub twice. */
    private val looking = Mutex()

    /** Asks at most once a day, whenever the app comes to the screen. */
    suspend fun look() {
        if (!looking.tryLock()) return
        try {
            AppUpdater.checkDaily(updater, settings)
            val update = updater.found ?: return
            // While the app is open, its own window tells about it. See BullsRoot.
            if (isVisible || settings.flow.first().toldUpdate == update.code) return
            if (post(update.version)) settings.setToldUpdate(update.code)
        } finally {
            looking.unlock()
        }
    }
}
