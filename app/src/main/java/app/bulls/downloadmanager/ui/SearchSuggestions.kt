package app.bulls.downloadmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.SearchEntry
import app.bulls.downloadmanager.data.SearchHistory
import kotlinx.coroutines.launch

/** The search bar at the top while somebody writes in it. The bar on the start page opens this one. */
@Stable
class SearchField {
    val focus = FocusRequester()
    var isOpen by mutableStateOf(false)
        private set
    var text by mutableStateOf(TextFieldValue(""))
        private set

    /** False while the field still holds the address of the page. That is no search, so all recent ones are shown. */
    var isTyped by mutableStateOf(false)
        private set

    /** Opened with the bar on the start page, which always searches with Google. */
    var isFromStart by mutableStateOf(false)
        private set

    /** An entry was pressed for long, and its question is on the screen. */
    var removing by mutableStateOf<SearchEntry?>(null)

    /** What the recent searches have to contain. */
    val filter: String get() = if (isTyped) text.text else ""

    fun openFromStart() {
        isFromStart = true
        focus.requestFocus()
    }

    /** The field got or lost the keyboard. */
    fun onFocus(hasFocus: Boolean, address: String) {
        if (hasFocus && !isOpen) {
            text = TextFieldValue(address, TextRange(0, address.length))
            isTyped = false
        }
        if (!hasFocus) isFromStart = false
        isOpen = hasFocus
    }

    fun onChange(value: TextFieldValue) {
        // Moving the cursor is a change too, but not a new text.
        if (value.text != text.text) isTyped = true
        text = value
    }

    fun clear() {
        text = TextFieldValue("")
        isTyped = true
    }

    /** Puts [query] into the field, ready for more words. */
    fun refine(query: String) {
        val longer = "$query "
        text = TextFieldValue(longer, TextRange(longer.length))
        isTyped = true
    }
}

/** Recent searches between the search bar and the keyboard. It lies over the page and never touches it. */
@Composable
fun SearchSuggestions(field: SearchField, incognito: Boolean, onSearch: (String) -> Unit, close: () -> Unit) {
    // Null until they have been read, so that no hint flashes up.
    val saved by remember { Graph.searches.recent() }.collectAsState(initial = null)
    val filter = field.filter
    val shown = remember(saved, filter) { saved?.let { SearchHistory.suggest(it, filter) } }
    val list = rememberLazyListState()
    LaunchedEffect(filter) { list.scrollToItem(0) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) { detectTapGestures { close() } }) {
        LazyColumn(
            Modifier.fillMaxWidth(),
            list,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (incognito) item { Text("Searches in incognito tabs are not saved.", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = quiet, style = MaterialTheme.typography.bodySmall) }
            else if (saved?.isEmpty() == true) item { Text("Your recent searches will appear here.", Modifier.padding(12.dp), color = quiet, style = MaterialTheme.typography.bodyMedium) }
            items(shown.orEmpty(), key = { it.folded }, contentType = { "search" }) { entry ->
                Suggestion(entry, { onSearch(entry.query) }, { field.refine(entry.query) }) { field.removing = entry }
            }
        }
    }
}

@Composable
private fun Suggestion(entry: SearchEntry, onSearch: () -> Unit, onRefine: () -> Unit, onRemove: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .combinedClickable(onClickLabel = "Search", onLongClickLabel = "Remove from search history", onLongClick = onRemove, onClick = onSearch)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(R.drawable.ic_history, null, size = 20.dp, tint = quiet)
            Text(
                entry.query,
                Modifier.weight(1f).padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AppIconButton(R.drawable.ic_up_left, "Put into the search bar", onClick = onRefine)
        }
    }
}

@Composable
fun RemoveSearchDialog(entry: SearchEntry, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Remove from search history?") },
        text = { Text(entry.query, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        confirmButton = {
            TextButton(onClick = {
                Graph.scope.launch { Graph.searches.remove(entry) }
                close()
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
