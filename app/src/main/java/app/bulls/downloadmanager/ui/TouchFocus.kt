package app.bulls.downloadmanager.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager

/**
 * Lets a text field take the cursor only when somebody wants to type in it. When a web page that has the cursor leaves the
 * screen, Android gives the cursor to the next best field, and the keyboard would open without anybody asking for it.
 * With a keyboard or a screen reader the field can be reached at any time.
 */
@Composable
fun Modifier.focusOnlyWhenTouched(isAllowed: () -> Boolean): Modifier {
    val allowed by rememberUpdatedState(isAllowed)
    var isTouched by remember { mutableStateOf(false) }
    val input = LocalInputModeManager.current
    val context = LocalContext.current
    val helpers = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    return pointerInput(Unit) {
        awaitEachGesture {
            try {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                isTouched = true
                // The field takes the cursor when the finger goes up, which is before the last pass of that event.
                do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed })
            } finally {
                isTouched = false
            }
        }
    }.focusProperties { canFocus = isTouched || allowed() || input.inputMode == InputMode.Keyboard || helpers.isEnabled }
}
