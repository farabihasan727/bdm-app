package app.bulls.downloadmanager.ui

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.FindInPage

/** Takes the place of the address while the user looks for words in the page. */
@Composable
fun FindBar(tab: BrowserTab, find: FindInPage) {
    val tabs = LocalTabs.current
    val focus = remember { FocusRequester() }
    BackHandler { tabs.endFind(tab) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(ONE_ROW).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            find.text,
            { tabs.find(tab, it) },
            Modifier.weight(1f).focusRequester(focus),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions { tabs.findNext(tab, true) },
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                if (find.text.isEmpty()) Text("Find in page", color = colors.onSurfaceVariant)
                field()
            },
        )
        if (find.text.isNotEmpty()) Text(
            if (find.count == 0) "Not found" else "${find.number} of ${find.count}",
            Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        SlimIconButton(R.drawable.ic_up, "Previous place") { tabs.findNext(tab, false) }
        SlimIconButton(R.drawable.ic_down, "Next place") { tabs.findNext(tab, true) }
        SlimIconButton(R.drawable.ic_close, "End the search") { tabs.endFind(tab) }
    }
}
