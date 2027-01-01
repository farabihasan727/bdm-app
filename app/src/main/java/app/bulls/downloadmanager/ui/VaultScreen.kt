package app.bulls.downloadmanager.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.player.PlayItem
import app.bulls.downloadmanager.player.PlayOption
import app.bulls.downloadmanager.subtitle.SubtitleProgress
import app.bulls.downloadmanager.subtitle.SubtitleSource
import app.bulls.downloadmanager.subtitle.playSubtitles
import app.bulls.downloadmanager.util.formatBytes
import app.bulls.downloadmanager.vault.Fingerprint
import app.bulls.downloadmanager.vault.PinResult
import app.bulls.downloadmanager.vault.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WARNING = "Warning: Hidden videos are stored privately inside BULL DOWNLOAD MANAGER. If you uninstall the app or clear app data, " +
    "these videos will be permanently deleted. Use 'Unhide' to move important videos back to your Gallery."

/** The Private Vault: first a PIN is chosen, then it is asked for, then the hidden videos appear. */
@Composable
fun VaultScreen() {
    val lock = Graph.vaultLock
    BackHandler { lock.close() }
    // It only arrives. Leaving is instant, so nothing private stays on the screen.
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(Motion.MEDIUM, easing = Motion.arrive)) }
    Surface(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = shown.value
            translationY = (1f - shown.value) * 24.dp.toPx()
        },
        color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(R.drawable.ic_back, "Close vault") { lock.close() }
                Text("Private Vault", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (lock.isUnlocked) VaultMenu()
            }
            when {
                !lock.isSetUp -> PinPage { PinSetup { lock.unlocked() } }
                !lock.isUnlocked -> PinPage { PinEntry() }
                else -> {
                    Box(Modifier.weight(1f)) { VaultList() }
                    if (Graph.player.isListening) MiniPlayer(Modifier)
                }
            }
        }
        // The app's normal message bar is behind this screen.
        MessageOnTop()
    }
}

/** For screens that cover the whole app. */
@Composable
internal fun MessageOnTop() {
    val text = Graph.tabs.message ?: return
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(text, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
internal fun PinPage(@DrawableRes icon: Int = R.drawable.ic_lock, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(icon, null, size = 56.dp, tint = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
internal fun PinField(value: String, label: String, isLast: Boolean, onDone: () -> Unit, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter { it.isDigit() }.take(8)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = if (isLast) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

/** Choosing the PIN. Used in the vault and, as a dialog, the first time something is saved to it. */
@Composable
private fun PinSetup(onDone: () -> Unit) {
    val lock = Graph.vaultLock
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val canUseFingerprint = remember { activity != null && Fingerprint.isAvailable(activity) }
    var fingerprint by remember { mutableStateOf(canUseFingerprint) }
    val ready = first.length >= 4 && first == second

    fun save() {
        if (!ready) return
        scope.launch {
            lock.setPin(first)
            lock.setFingerprint(fingerprint)
            onDone()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choose a PIN of 4 to 8 digits. Write it down somewhere safe: a forgotten PIN cannot be recovered, only a saved fingerprint or face can still open the vault.")
        PinField(first, "New PIN", false, {}) { first = it }
        PinField(second, "Repeat PIN", true, ::save) { second = it }
        if (second.length >= first.length && second.isNotEmpty() && first != second) {
            Text("The two PINs are different.", color = MaterialTheme.colorScheme.error)
        }
        if (canUseFingerprint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Also open with fingerprint or face", Modifier.weight(1f))
                Switch(fingerprint, { fingerprint = it })
            }
        }
        Button(onClick = ::save, Modifier.fillMaxWidth(), enabled = ready) { Text("Save PIN") }
    }
}

@Composable
private fun PinEntry() {
    val lock = Graph.vaultLock
    val scope = rememberCoroutineScope()
    val activity: Activity? = LocalActivity.current
    var pin by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val haptics = rememberHaptics()
    val canUseFingerprint = remember { lock.useFingerprint && activity != null && Fingerprint.isAvailable(activity) }

    fun askFingerprint() {
        if (canUseFingerprint && activity != null) Fingerprint.ask(activity) {
            haptics.confirm()
            lock.unlocked()
        }
    }

    fun check() {
        if (pin.length < 4) return
        scope.launch {
            val result = lock.tryPin(pin)
            if (result == PinResult.Correct) haptics.confirm() else haptics.refuse()
            problem = when (result) {
                PinResult.Correct -> null
                PinResult.Wrong -> "Wrong PIN"
                is PinResult.Wait -> "Too many wrong tries. Wait ${result.seconds} seconds."
            }
            pin = ""
        }
    }

    LaunchedEffect(Unit) { askFingerprint() }
    Text("Enter your PIN", style = MaterialTheme.typography.titleMedium)
    PinField(pin, "PIN", true, ::check) { pin = it }
    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = ::check, Modifier.fillMaxWidth(), enabled = pin.length >= 4) { Text("Open") }
    if (canUseFingerprint) {
        FilledTonalButton(onClick = ::askFingerprint, Modifier.fillMaxWidth()) {
            AppIcon(R.drawable.ic_fingerprint, null)
            Text("Fingerprint or face", Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun VaultMenu() {
    val lock = Graph.vaultLock
    val activity = LocalActivity.current
    var open by remember { mutableStateOf(false) }
    var changingPin by remember { mutableStateOf(false) }
    val canUseFingerprint = remember { activity != null && Fingerprint.isAvailable(activity) }
    Box {
        AppIconButton(R.drawable.ic_more, "Vault options") { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Change PIN") }, {
                open = false
                changingPin = true
            })
            if (canUseFingerprint) {
                DropdownMenuItem({ Text(if (lock.useFingerprint) "Turn off fingerprint" else "Turn on fingerprint") }, {
                    open = false
                    lock.setFingerprint(!lock.useFingerprint)
                })
            }
        }
    }
    if (changingPin) PinSetupDialog({ changingPin = false }) { changingPin = false }
}

@Composable
fun PinSetupDialog(onCancel: () -> Unit, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Private Vault PIN") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { PinSetup(onDone) } },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** Shown above download buttons. The first use asks for a PIN, because an unlocked vault hides nothing. */
@Composable
fun VaultCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) {
    val lock = Graph.vaultLock
    var settingUp by remember { mutableStateOf(false) }
    val toggle: (Boolean) -> Unit = { wanted -> if (wanted && !lock.isSetUp) settingUp = true else onChange(wanted) }
    Row(Modifier.fillMaxWidth().clickable { toggle(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, toggle)
        Text("Save directly to Private Vault (Hide from Gallery)", Modifier.weight(1f))
    }
    if (settingUp) {
        PinSetupDialog({ settingUp = false }) {
            settingUp = false
            onChange(true)
        }
    }
}

@Composable
private fun VaultList() {
    val vault = Graph.vault
    val items by remember { vault.items }.collectAsState(initial = null)
    val busy by vault.isBusy.collectAsState()
    var renaming by remember { mutableStateOf<VaultItem?>(null) }
    var deleting by remember { mutableStateOf<VaultItem?>(null) }
    val haptics = rememberHaptics()
    val subtitleJobs by Graph.subtitleMaker.jobs.collectAsState()
    val list = items ?: return

    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Card(
                Modifier.fillMaxWidth().padding(16.dp),
                colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
            ) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon(R.drawable.ic_warning, null)
                    Text(WARNING, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    "Nothing is hidden yet. Tick \"Save directly to Private Vault\" when downloading, or choose \"Move to Private Vault\" in the Downloads tab.",
                    Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(list, key = { it.id }, contentType = { "video" }) { item ->
            VaultRow(item, list, subtitleJobs.firstOrNull { it.job.source == SubtitleSource.Hidden(item.id) }, { renaming = item }, { deleting = item })
            HorizontalDivider()
        }
    }

    renaming?.let { item -> RenameDialog(item.name.substringBeforeLast('.'), { renaming = null }) { vault.rename(item, it) } }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete permanently?") },
            text = { Text("${item.name} will be deleted from the phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    Graph.player.fileGone(addressOf(item))
                    vault.delete(item)
                    deleting = null
                }) { Text("Delete Permanently") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
}

private fun addressOf(item: VaultItem) = Uri.fromFile(Graph.vault.fileOf(item)).toString()

private val VaultItem.isAudio get() = mimeType.startsWith("audio")

/** Only the number of the file is remembered for "continue where I stopped", never its name or folder. */
private fun playItem(item: VaultItem) = PlayItem(
    title = item.name.substringBeforeLast('.'),
    options = listOf(PlayOption("Original", addressOf(item))),
    positionKey = "vault:${item.id}",
    isAudio = item.isAudio,
    isSecret = true,
    subtitles = Graph.vault.playSubtitles(item),
    source = SubtitleSource.Hidden(item.id),
)

@Composable
private fun VaultRow(item: VaultItem, list: List<VaultItem>, subtitleJob: SubtitleProgress?, onRename: () -> Unit, onDelete: () -> Unit) {
    val vault = Graph.vault
    val isAudio = item.isAudio
    var menu by remember { mutableStateOf(false) }

    var makingSubtitles by remember { mutableStateOf(false) }
    var showsInfo by remember { mutableStateOf(false) }
    if (showsInfo) FileInfoSheet(item) { showsInfo = false }
    val scope = rememberCoroutineScope()
    if (makingSubtitles) {
        SubtitleMakerSheet(SubtitleSource.Hidden(item.id), item.name.substringBeforeLast('.'), isSecret = true, askPermission = {}) { makingSubtitles = false }
    }

    fun play(asAudio: Boolean = false) = scope.launch {
        // Looks into the vault's folder, so it does not run on the thread that draws the screen.
        val queue = if (isAudio) list.filter { it.isAudio } else listOf(item)
        val items = withContext(Dispatchers.IO) { queue.map { playItem(it) } }
        // The app may have left the screen in the meantime, and that locks the vault.
        if (!Graph.vaultLock.isUnlocked) return@launch
        Graph.tabs.pauseMedia()
        if (isAudio) Graph.player.listen(items, queue.indexOf(item)) else Graph.player.open(items.first(), asAudio = asAudio)
    }

    Row(
        Modifier.fillMaxWidth().clickable { play() }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FileThumbnail(vault.fileOf(item).takeIf { !isAudio }, if (isAudio) R.drawable.ic_music else R.drawable.ic_movie, isPrivate = true)
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatBytes(item.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (subtitleJob != null) {
                Text(subtitleStatus(subtitleJob), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                SubtitleBar(subtitleJob)
            }
        }
        Box {
            AppIconButton(R.drawable.ic_more, "More") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Unhide / Export to Gallery") }, {
                    menu = false
                    Graph.player.fileGone(addressOf(item))
                    vault.unhide(item)
                }, leadingIcon = { AppIcon(R.drawable.ic_eye, null) })
                if (!isAudio) {
                    DropdownMenuItem({ Text("Play as Audio") }, {
                        menu = false
                        play(asAudio = true)
                    }, leadingIcon = { AppIcon(R.drawable.ic_headphones, null) })
                    DropdownMenuItem({ Text("Generate Subtitles (.srt)") }, {
                        menu = false
                        makingSubtitles = true
                    }, leadingIcon = { AppIcon(R.drawable.ic_subtitles, null) })
                }
                DropdownMenuItem({ Text("Rename") }, {
                    menu = false
                    onRename()
                }, leadingIcon = { AppIcon(R.drawable.ic_edit, null) })
                DropdownMenuItem({ Text("File Info") }, {
                    menu = false
                    showsInfo = true
                }, leadingIcon = { AppIcon(R.drawable.ic_info, null) })
                DropdownMenuItem({ Text("Delete Permanently") }, {
                    menu = false
                    onDelete()
                }, leadingIcon = { AppIcon(R.drawable.ic_delete, null) })
            }
        }
    }
}
