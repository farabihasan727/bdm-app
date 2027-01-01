package app.bulls.downloadmanager.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.HistoryEntry
import app.bulls.downloadmanager.data.SearchEngine
import app.bulls.downloadmanager.data.SearchEntry
import app.bulls.downloadmanager.update.AutoUpdate
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.launch

private enum class Kind(val label: String) { PAGES("Pages"), SEARCHES("Searches") }

/** Everything that was visited and searched for, by day. Nothing from incognito tabs ever gets here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistorySheet(onSearch: (String) -> Unit, close: () -> Unit) {
    val dao = Graph.database.browser()
    val pages by remember { dao.history() }.collectAsState(initial = null)
    val searches by remember { Graph.searches.recent() }.collectAsState(initial = null)
    var kind by rememberSaveable { mutableStateOf(Kind.PAGES) }
    var wanted by rememberSaveable { mutableStateOf("") }
    val word = wanted.trim()
    val shownPages = remember(pages, word) { pages.orEmpty().filter { word.isEmpty() || it.title.contains(word, true) || it.url.contains(word, true) }.groupBy { AutoUpdate.dayOf(it.visitedAt) } }
    val shownSearches = remember(searches, word) { searches.orEmpty().filter { word.isEmpty() || it.query.contains(word, true) }.groupBy { AutoUpdate.dayOf(it.timestamp) } }
    val isEmpty = if (kind == Kind.PAGES) pages?.isEmpty() == true else searches?.isEmpty() == true
    val isReady = if (kind == Kind.PAGES) pages != null else searches != null

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("History", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (isReady && !isEmpty) TextButton(onClick = { if (kind == Kind.PAGES) clearPages(pages.orEmpty()) else clearSearches(searches.orEmpty()) }) {
                    Text(if (kind == Kind.PAGES) "Clear pages" else "Clear searches")
                }
            }
            Options(Kind.entries, kind, { it.label }) { kind = it }
            if (isReady && !isEmpty) OutlinedTextField(
                wanted, { wanted = it }, Modifier.fillMaxWidth(), placeholder = { Text("Find in the history") }, singleLine = true, shape = MaterialTheme.pill,
                leadingIcon = { AppIcon(R.drawable.ic_search, null, size = 20.dp) },
                trailingIcon = if (wanted.isEmpty()) null else ({ SlimIconButton(R.drawable.ic_close, "Clear") { wanted = "" } }),
            )
        }
        UndoRow()
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = 4.dp, bottom = 16.dp)) {
            if (isEmpty) item { Quiet(if (kind == Kind.PAGES) "Pages you visit appear here. Incognito pages never do." else "What you search for appears here. Incognito searches never do.") }
            else if (isReady && (if (kind == Kind.PAGES) shownPages.isEmpty() else shownSearches.isEmpty())) item { Quiet("Nothing found for \"$word\".") }
            if (kind == Kind.PAGES) shownPages.forEach { (day, entries) ->
                item(key = "day $day", contentType = "day") { Day(day) }
                items(entries, key = { it.id }, contentType = { "page" }) { page ->
                    val site = hostOf(page.url).removePrefix("www.")
                    Line(page.title.ifBlank { site }, site, { SitePicture(page.url, site, 38.dp) }, {
                        Graph.scope.launch { dao.removeHistory(page.id) }
                        Graph.undo.offer("Removed from the history") { dao.addHistory(listOf(page)) }
                    }) {
                        close()
                        Graph.tabs.load(page.url)
                    }
                }
            } else shownSearches.forEach { (day, entries) ->
                item(key = "day $day", contentType = "day") { Day(day) }
                items(entries, key = { it.folded }, contentType = { "search" }) { entry ->
                    Line(entry.query, null, { AppIcon(R.drawable.ic_search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }, {
                        Graph.scope.launch { Graph.searches.remove(entry) }
                        Graph.undo.offer("Search removed") { dao.addSearch(entry) }
                    }) {
                        close()
                        onSearch(entry.query)
                    }
                }
            }
        }
    }
}

private fun clearPages(all: List<HistoryEntry>) {
    val dao = Graph.database.browser()
    Graph.scope.launch { dao.clearHistory() }
    Graph.undo.offer("Visited pages cleared") { dao.addHistory(all) }
}

private fun clearSearches(all: List<SearchEntry>) {
    Graph.scope.launch { Graph.searches.clear() }
    Graph.undo.offer("Searches cleared") { all.forEach { Graph.database.browser().addSearch(it) } }
}

@Composable
private fun Quiet(text: String) = Text(text, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Day(text: String) =
    Text(text.replaceFirstChar { it.uppercase() }, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Line(title: String, detail: String?, picture: @Composable () -> Unit, onRemove: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SlimIconButton(R.drawable.ic_close, "Remove $title", tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onRemove)
    }
}

/** Where words from the address go. It opens when the address is held, and from the settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineSheet(chosen: SearchEngine, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp).selectableGroup()) {
            Text("Search with", Modifier.padding(start = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
            SearchEngine.entries.forEach { engine ->
                Row(
                    Modifier.fillMaxWidth().selectable(engine == chosen, role = Role.RadioButton) {
                        Graph.scope.launch { Graph.settings.setSearchEngine(engine) }
                        close()
                    }.heightIn(min = 56.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SitePicture(engine.queryUrl, engine.label, 38.dp)
                    Text(engine.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    RadioButton(engine == chosen, onClick = null)
                }
            }
        }
    }
}
