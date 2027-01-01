package app.bulls.downloadmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.SavedPage
import app.bulls.downloadmanager.browser.TypedPages
import app.bulls.downloadmanager.data.SearchEntry
import app.bulls.downloadmanager.data.SearchHistory
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Recent searches and visited pages between the address and the keyboard. It lies over the page and never touches it. With
 * the address [atBottom] the best ones are lowest, next to the finger.
 */
@Composable
fun SearchSuggestions(typing: AddressTyping, incognito: Boolean, atBottom: Boolean, onSearch: (String) -> Unit, onPage: (String) -> Unit, close: () -> Unit) {
    // Null until they have been read, so that no hint flashes up.
    val saved by remember { Graph.searches.recent() }.collectAsState(initial = null)
    val visited by remember { Graph.database.browser().history().map { all -> all.map { SavedPage(it.url, it.title) } }.flowOn(Dispatchers.Default) }.collectAsState(initial = emptyList())
    val filter = typing.filter
    val searches = remember(saved, filter) { saved?.let { SearchHistory.suggest(it, filter) }.orEmpty() }
    val pages = remember(visited, filter) { TypedPages.suggest(visited, filter) }
    val list = rememberLazyListState()
    LaunchedEffect(filter) { list.scrollToItem(0) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }, contentAlignment = if (atBottom) Alignment.BottomCenter else Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxWidth().widthIn(max = 720.dp),
            list,
            reverseLayout = atBottom,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (incognito) item { Text("Searches in incognito tabs are not saved.", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = quiet, style = MaterialTheme.typography.bodySmall) }
            else if (saved?.isEmpty() == true && pages.isEmpty()) item { Text("Your recent searches will appear here.", Modifier.padding(12.dp), color = quiet, style = MaterialTheme.typography.bodyMedium) }
            items(pages, key = { "page " + it.url }, contentType = { "page" }) { page -> PageSuggestion(page) { onPage(page.url) } }
            items(searches, key = { it.folded }, contentType = { "search" }) { entry ->
                Suggestion(entry, { onSearch(entry.query) }, { typing.refine(entry.query) }) { typing.removing = entry }
            }
        }
    }
}

@Composable
private fun PageSuggestion(page: SavedPage, onOpen: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val site = hostOf(page.url).removePrefix("www.")
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            SitePicture(page.url, site, 34.dp)
            Column(Modifier.weight(1f)) {
                Text(page.title.ifBlank { site }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(page.url.substringAfter("://").removePrefix("www."), color = quiet, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
