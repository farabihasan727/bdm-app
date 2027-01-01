package app.bulls.downloadmanager.ui

import android.net.Network
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.ConsoleLine
import app.bulls.downloadmanager.browser.DeveloperOptions
import app.bulls.downloadmanager.browser.Identity
import app.bulls.downloadmanager.browser.LineKind
import java.io.IOException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONTokener

@Composable
fun DeveloperScreen(options: DeveloperOptions, onBack: () -> Unit) {
    val store = Graph.settings
    BackHandler(onBack = onBack)
    fun keep(next: DeveloperOptions) {
        Graph.scope.launch { store.setDeveloper(next) }
    }
    SettingsPage(SettingsPlace.DEVELOPER.label, onBack) {
        Group("Look into pages") {
            SwitchSetting("Page tools", "Adds a button to the page menu with the console, everything the page loads, and its source.", options.pageTools) { keep(options.copy(pageTools = it)) }
            SwitchSetting("Inspect from a computer", "Connect the phone by USB and open chrome://inspect in Chrome. Turn it off afterwards, because a connected computer can then read your pages.", options.remote) { keep(options.copy(remote = it)) }
        }
        HorizontalDivider()
        Group("What websites see") {
            val known = Identity.entries.firstOrNull { it.agent == options.agent }
            var isOwn by rememberSaveable { mutableStateOf(known == null) }
            Options(Identity.entries + null, if (isOwn) null else known, { it?.label ?: "My own" }) { chosen ->
                isOwn = chosen == null
                if (chosen != null) keep(options.copy(agent = chosen.agent))
            }
            if (isOwn) {
                var text by rememberSaveable { mutableStateOf(options.agent) }
                OutlinedTextField(
                    text,
                    { text = it.filter { c -> c in ' '..'~' } },
                    Modifier.fillMaxWidth(),
                    label = { Text("User agent") },
                    supportingText = { Text("Leave it empty for the usual one") },
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { keep(options.copy(agent = text.trim())) },
                    trailingIcon = { if (text.trim() != options.agent) AppIconButton(R.drawable.ic_check, "Use it") { keep(options.copy(agent = text.trim())) } },
                )
            }
            Note("Sites may refuse a sign-in or look broken with another identity. It counts when a page loads again.")
        }
    }
}

private enum class PagePart(val label: String) { CONSOLE("Console"), NETWORK("Network"), SOURCE("Source") }

/** The console, the network and the source of the open page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageToolsSheet(tab: BrowserTab, close: () -> Unit) {
    var part by rememberSaveable { mutableStateOf(PagePart.CONSOLE) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            WordTabs(PagePart.entries.map { it.label }, part.ordinal, Color.Transparent) { part = PagePart.entries[it] }
            when (part) {
                PagePart.CONSOLE -> Console(tab)
                PagePart.NETWORK -> Network(tab)
                PagePart.SOURCE -> Source(tab)
            }
        }
    }
}

@Composable
private fun ColumnScope.Console(tab: BrowserTab) {
    val log = tab.log
    val lines by log.console.collectAsState()
    val list = rememberLazyListState()
    var typed by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex) }
    val run = {
        val code = typed.trim()
        if (code.isNotEmpty()) {
            log.add(ConsoleLine(LineKind.TYPED, code))
            tab.webView?.evaluateJavascript(code) { log.add(ConsoleLine(LineKind.ANSWER, it ?: "null")) }
            typed = ""
        }
    }
    if (lines.isEmpty()) Empty("The page has written nothing. Type some JavaScript below to try it out.")
    else SelectionContainer(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = 8.dp)) {
            items(lines) { line ->
                val colors = MaterialTheme.colorScheme
                val mark = when (line.kind) {
                    LineKind.TYPED -> "> "
                    LineKind.ANSWER -> "< "
                    else -> ""
                }
                Column(Modifier.fillMaxWidth().background(if (line.kind == LineKind.ERROR) colors.errorContainer.copy(alpha = 0.5f) else if (line.kind == LineKind.WARNING) colors.tertiaryContainer.copy(alpha = 0.5f) else Color.Transparent).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Code(mark + line.text, if (line.kind == LineKind.ERROR) colors.onErrorContainer else colors.onSurface)
                    if (line.place.isNotEmpty()) Note(line.place)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            typed,
            { typed = it },
            Modifier.weight(1f),
            placeholder = { Text("document.title") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions { run() },
        )
        AppIconButton(R.drawable.ic_play, "Run", onClick = run)
        AppIconButton(R.drawable.ic_clear_data, "Clear the console", onClick = log::clearConsole)
    }
}

@Composable
private fun ColumnScope.Network(tab: BrowserTab) {
    val all by tab.log.requests.collectAsState()
    var onlyBlocked by rememberSaveable { mutableStateOf(false) }
    val blocked = all.count { it.isBlocked }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        FilterChip(!onlyBlocked, { onlyBlocked = false }, { Text("All ${all.size}") })
        FilterChip(onlyBlocked, { onlyBlocked = true }, { Text("Blocked $blocked") })
    }
    val shown = if (onlyBlocked) all.filter { it.isBlocked } else all
    if (shown.isEmpty()) Empty(if (onlyBlocked) "Nothing was blocked on this page." else "Nothing yet. Reload the page to see what it loads.")
    else SelectionContainer(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(shown) { one ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Code(one.address.take(400), if (one.isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Note(listOfNotNull("Blocked".takeIf { one.isBlocked }, one.kind.label, one.method).joinToString())
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Source(tab: BrowserTab) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source by produceState<String?>(null, tab) {
        val view = tab.webView
        if (view == null) value = "" else view.evaluateJavascript("document.documentElement.outerHTML") { answer ->
            value = try {
                JSONTokener(answer ?: "\"\"").nextValue() as? String ?: ""
            } catch (_: JSONException) {
                ""
            }
        }
    }
    val text = source
    if (text == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (text.isEmpty()) Empty("This page has no source to show.")
    else {
        // A line without end would make the list very slow.
        val lines = remember(text) { text.lines().flatMap { if (it.length <= LONG_LINE) listOf(it) else it.chunked(LONG_LINE) } }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${lines.size} lines, as the page is now", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                scope.launch {
                    try {
                        context.startActivity(Graph.pictures.share("page.html.txt", "text/plain") { it.write(text.toByteArray()) })
                    } catch (e: IOException) {
                        Graph.tabs.message = e.message
                    }
                }
            }) { Text("Share as file") }
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                items(lines) { Code(it, MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
}

private const val LONG_LINE = 500

@Composable
private fun Code(text: String, color: Color) = Text(text, color = color, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)

@Composable
private fun ColumnScope.Empty(text: String) = Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
