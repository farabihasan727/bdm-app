package app.bulls.downloadmanager.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.extension.Extension
import app.bulls.downloadmanager.extension.Store
import app.bulls.downloadmanager.extension.StoreLink
import app.bulls.downloadmanager.extension.UserScript
import app.bulls.downloadmanager.util.hostOf
import java.io.IOException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val LIBRARY = "https://greasyfork.org/"

private val START = """
// ==UserScript==
// @name         My script
// @description  What it does
// @version      1.0
// @match        https://example.com/*
// @grant        GM_addStyle
// ==/UserScript==

GM_addStyle('body { font-size: 120% }');
""".trimStart()

/** Add-ons from the stores and user scripts: small programs that change websites. */
@Composable
fun ExtensionsScreen(onOpen: (String) -> Unit, onBack: () -> Unit) {
    val store = Graph.extensions
    val all by store.all.collectAsState()
    val scope = rememberCoroutineScope()
    // The script that is being written. An empty name is a new one.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var address by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onBack)
    val edited = editing
    if (edited != null) {
        ScriptEditor(all.orEmpty().firstOrNull { it.id == edited }) { editing = null }
        return
    }
    SettingsPage("Extensions", onBack) {
        val (ready, others) = all.orEmpty().partition { it.isReady }
        val (addOns, own) = others.partition { it.script.isAddOn }
        val remove: (Extension) -> Unit = { one ->
            Graph.scope.launch {
                val undo = store.remove(one)
                Graph.undo.offer("${one.script.name} removed", undo)
            }
        }
        Group("Add-ons from the stores") {
            if (addOns.isEmpty()) Note("Open a store and then the page of an add-on. A button to add it appears there.")
            addOns.forEach { one ->
                ExtensionRow(one) { scope.launch { store.setOn(one.id, it) } }
                Row {
                    TextButton(onClick = { Graph.tabs.scriptOffer = one.script.source }) { Text("Update") }
                    TextButton(onClick = { remove(one) }) { Text("Remove") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Store.entries.forEach { FilledTonalButton(onClick = { onOpen(it.home) }) { Text(it.label) } }
            }
        }
        HorizontalDivider()
        Group("Ready to use") { ready.forEach { one -> ExtensionRow(one) { scope.launch { store.setOn(one.id, it) } } } }
        HorizontalDivider()
        Group("Your scripts") {
            if (own.isEmpty()) Note("None yet. Thousands of free ones are on greasyfork.org: open one there and tap \"Install this script\".")
            own.forEach { one ->
                ExtensionRow(one) { scope.launch { store.setOn(one.id, it) } }
                Row {
                    TextButton(onClick = { editing = one.id }) { Text("Edit") }
                    TextButton(onClick = { remove(one) }) { Text("Remove") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { onOpen(LIBRARY) }) { Text("Find scripts") }
                FilledTonalButton(onClick = { editing = "" }) { Text("Write one") }
            }
        }
        HorizontalDivider()
        Group("Add by link") {
            val go = {
                if (address.isNotBlank()) Graph.tabs.scriptOffer = address.trim().let { if ("://" in it) it else "https://$it" }
            }
            OutlinedTextField(
                address,
                { address = it },
                Modifier.fillMaxWidth(),
                label = { Text("Link of an add-on or a script") },
                placeholder = { Text("https://…") },
                singleLine = true,
                trailingIcon = { AppIconButton(R.drawable.ic_download, "Look at it", onClick = go) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions { go() },
            )
        }
        HorizontalDivider()
        Group("Good to know") {
            Note("Add-ons and scripts can read and change everything on the pages they run on. Only add what you trust.")
            Note("They rest in incognito tabs and on sites in compatibility mode. Changes count when a page loads again.")
            Note("The part of an add-on that works inside pages runs here. Android has no place for the rest: its own menu, and blocking what pages load. Before you add one, you see what will be missing.")
        }
    }
}

@Composable
private fun ExtensionRow(one: Extension, onChange: (Boolean) -> Unit) =
    SwitchSetting(one.script.name, one.script.description.ifEmpty { places(one.script) }, one.isOn, onChange = onChange)

private fun places(script: UserScript): String {
    val names = script.places.map { place -> if (place == "*" || place == "<all_urls>" || place.contains("://*/")) "every website" else place.substringAfter("://").substringBefore('/').removePrefix("*.") }.distinct()
    return names.take(4).joinToString() + if (names.size > 4) " and ${names.size - 4} more" else ""
}

@Composable
private fun ScriptEditor(old: Extension?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf(old?.script?.code ?: START) }
    var problem by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    val leave = { if (code == (old?.script?.code ?: START)) close() else askLeave = true }
    BackHandler(onBack = leave)
    Column(Modifier.fillMaxSize()) {
        SettingsHeader(old?.script?.name ?: "New script", leave) {
            TextButton(
                onClick = {
                    val script = UserScript.read(code)
                    if (script == null) problem = "The lines at the top need a @name and a @match with the address of a website, such as https://example.com/*" else {
                        isSaving = true
                        scope.launch {
                            try {
                                Graph.extensions.install(script, old?.id)
                                close()
                            } catch (e: IOException) {
                                problem = e.message ?: "It could not be saved."
                            }
                            isSaving = false
                        }
                    }
                },
                enabled = !isSaving,
            ) { Text("Save") }
        }
        problem?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        BasicTextField(
            code,
            {
                code = it
                problem = null
            },
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).semantics { contentDescription = "Code of the script" },
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        )
    }
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave without saving?") },
        text = { Text("Your changes to this script would be lost.") },
        confirmButton = { TextButton(onClick = close) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Text("Keep writing") } },
    )
}

/** Shows what a script is before it is added. Opens by itself when a page leads to one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptInstallSheet(address: String, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var script by remember(address) { mutableStateOf<UserScript?>(null) }
    var problem by remember(address) { mutableStateOf<String?>(null) }
    val link = remember(address) { StoreLink.of(address) }
    var isBusy by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(address, attempt) {
        problem = null
        try {
            script = Graph.extensions.look(address)
        } catch (e: IOException) {
            problem = e.message ?: "It could not be loaded."
        }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            val found = script
            Text(found?.name ?: if (link != null) "Add an add-on" else "Add a script", style = MaterialTheme.typography.titleLarge)
            if (found == null && problem == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (found != null) {
                if (found.description.isNotEmpty()) Text(found.description)
                Text("Runs on ${places(found)}", style = MaterialTheme.typography.titleSmall)
                if (found.missing.isNotEmpty()) Text("It also wants something this browser does not have (${found.missing.take(3).joinToString()}), so parts of it may not work.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (found.notes.isNotEmpty()) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium).padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    found.notes.forEach { Text(it, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium) }
                }
                Text("From ${link?.let { "the ${it.store.label} store" } ?: hostOf(address)}. It can read and change everything on these pages, so only add it if you trust its author.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = close) { Text("Cancel") }
                if (found == null) Button(onClick = { attempt++ }, enabled = problem != null) { Text("Try again") }
                else Button(
                    onClick = {
                        isBusy = true
                        scope.launch {
                            try {
                                Graph.extensions.install(found)
                                Graph.tabs.message = "${found.name} added. It starts when a page loads."
                                close()
                            } catch (e: IOException) {
                                problem = e.message ?: "It could not be saved."
                            }
                            isBusy = false
                        }
                    },
                    enabled = !isBusy,
                ) { Text("Add") }
            }
        }
    }
}
