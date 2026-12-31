package app.bulls.downloadmanager.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** Short vibrations for the few actions that matter. Android leaves them out when the user has switched them off. */
class Haptics(private val view: View) {
    /** Something opened or was confirmed. */
    fun confirm() = perform(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK)

    /** Something was refused, such as a wrong PIN. */
    fun refuse() = perform(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)

    /** Something small went away, such as a tab. */
    fun tick() = perform(HapticFeedbackConstants.CONTEXT_CLICK)

    private fun perform(kind: Int) {
        view.performHapticFeedback(kind)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
