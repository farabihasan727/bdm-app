package app.bulls.downloadmanager.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.extractor.ShareAndClipboardHandler
import app.bulls.downloadmanager.passwords.DeviceOwner
import app.bulls.downloadmanager.passwords.LoginSite
import app.bulls.downloadmanager.passwords.PasswordRepository
import app.bulls.downloadmanager.passwords.SavedLogin
import app.bulls.downloadmanager.vault.PinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HIDDEN = "••••••••"

/** Everything about saved passwords. BullsRoot keeps it out of screenshots while it is open. */
@Composable
fun PasswordScreen(settings: AppSettings) {
    val lock = Graph.passwordLock
    BackHandler { lock.close() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(R.drawable.ic_back, "Close password manager") { lock.close() }
                Text("Password Manager", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            }
            if (lock.isUnlocked) Unlocked(settings) else PinPage(R.drawable.ic_key) { OwnerQuestion() }
        }
        MessageOnTop()
    }
}

// region The door

@Composable
private fun OwnerQuestion() {
    val lock = Graph.passwordLock
    val activity: Activity? = LocalActivity.current
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val way = remember { DeviceOwner.way(context) }
    val page = remember { if (way == DeviceOwner.Way.PAGE) DeviceOwner.page(context) else null }
    val opened = {
        haptics.confirm()
        lock.unlocked()
    }
    val pageResult = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) opened()
    }

    fun ask() {
        if (way == DeviceOwner.Way.DIALOG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (activity != null) DeviceOwner.ask(activity, opened)
        } else if (page != null) {
            pageResult.launch(page)
        }
    }

    if (way == DeviceOwner.Way.DIALOG || page != null) {
        LaunchedEffect(Unit) { ask() }
        Text("Your passwords are locked", style = MaterialTheme.typography.titleMedium)
        Text("Open them the same way you unlock this phone.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = ::ask, Modifier.fillMaxWidth()) { Text("Unlock") }
    } else if (Graph.vaultLock.isSetUp) {
        VaultPinQuestion(opened)
    } else {
        Text("This phone has no screen lock", style = MaterialTheme.typography.titleMedium)
        Warning("Anyone who holds this phone can open your passwords. Set a PIN, pattern or fingerprint in the phone's settings first.")
        Button(onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Graph.tabs.message = "Open the phone's settings and look for \"Screen lock\"."
            }
        }, Modifier.fillMaxWidth()) { Text("Set a screen lock") }
        TextButton(onClick = opened, Modifier.fillMaxWidth()) { Text("Open without a lock") }
    }
}

/** The phone has no lock of its own, but the Private Vault has a PIN. Then that one protects the passwords too. */
@Composable
private fun VaultPinQuestion(onOpen: () -> Unit) {
    val vault = Graph.vaultLock
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var pin by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }

    fun check() {
        if (pin.length < 4) return
        scope.launch {
            when (val result = vault.tryPin(pin)) {
                PinResult.Correct -> {
                    // The PIN was meant for the passwords. The vault itself stays closed.
                    vault.lock()
                    onOpen()
                }
                PinResult.Wrong -> problem = "Wrong PIN"
                is PinResult.Wait -> problem = "Too many wrong tries. Wait ${result.seconds} seconds."
            }
            if (problem != null) haptics.refuse()
            pin = ""
        }
    }

    Text("Enter the PIN of your Private Vault", style = MaterialTheme.typography.titleMedium)
    PinField(pin, "PIN", true, ::check) {
        pin = it
        problem = null
    }
    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = ::check, Modifier.fillMaxWidth(), enabled = pin.length >= 4) { Text("Open") }
}

// endregion

@Composable
private fun Unlocked(settings: AppSettings) {
    var tab by remember { mutableIntStateOf(0) }
    PrimaryTabRow(tab) {
        Tab(tab == 0, { tab = 0 }, text = { Text("Passwords") })
        Tab(tab == 1, { tab = 1 }, text = { Text("Options") })
    }
    if (tab == 0) LoginList() else LoginOptions(settings)
}

@Composable
private fun LoginList() {
    val passwords = Graph.passwords
    val all by remember { passwords.logins }.collectAsState(initial = null)
    var search by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf<SavedLogin?>(null) }
    var adding by remember { mutableStateOf(false) }
    val list = all ?: return
    val shown by produceState(list, list, search) {
        val wanted = search.trim()
        value = if (wanted.isEmpty()) list else withContext(Dispatchers.Default) {
            list.filter { it.domain.contains(wanted, true) || it.username.contains(wanted, true) || it.siteTitle.contains(wanted, true) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true,
                label = { Text("Search site or username") },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = if (search.isEmpty()) null else { { AppIconButton(R.drawable.ic_close, "Clear search") { search = "" } } },
            )
            when {
                list.isEmpty() -> EmptyState(R.drawable.ic_key, "No saved passwords", "Sign in to a website and choose \"Save\", or press + to add one yourself.")
                shown.isEmpty() -> EmptyState(R.drawable.ic_search, "Nothing found", "No saved password has this text in its site or username.")
                // Room at the end, so the last one is not under the + button.
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(shown, key = { it.id }, contentType = { "login" }) { login ->
                        LoginRow(login) { opened = login }
                        HorizontalDivider()
                    }
                }
            }
        }
        FloatingActionButton(onClick = { adding = true }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AppIcon(R.drawable.ic_add, "Add a password") }
    }

    // The newest state of it, also right after a change.
    opened?.let { last ->
        val login = list.firstOrNull { it.id == last.id }
        if (login == null) opened = null else LoginSheet(login) { opened = null }
    }
    if (adding) {
        ModalBottomSheet(onDismissRequest = { adding = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LoginEditor("Add a password", "", "", "", { adding = false }) { address, username, password -> passwords.add(address, username, password) }
        }
    }
}

@Composable
private fun LoginRow(login: SavedLogin, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(login.domain.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(login.domain, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(login.username, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(HIDDEN, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One saved sign-in. The password is decrypted only when it is shown, copied or changed. */
@Composable
private fun LoginSheet(login: SavedLogin, close: () -> Unit) {
    val passwords = Graph.passwords
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var visible by remember(login) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }

    fun read(use: (String) -> Unit) {
        scope.launch {
            val password = passwords.passwordOf(login)
            if (password == null) Graph.tabs.message = "This password can no longer be read. Delete it and save it again." else use(password)
        }
    }

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val old = editing
        if (old != null) {
            LoginEditor("Edit", login.originUrl.removePrefix("https://"), login.username, old, { editing = null }) { address, username, password ->
                passwords.edit(login, address, username, password)
            }
            return@ModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(login.domain, style = MaterialTheme.typography.titleLarge)
                if (login.siteTitle.isNotEmpty()) {
                    Text(login.siteTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ValueRow("Username", login.username) {
                AppIconButton(R.drawable.ic_copy, "Copy username") { copy(context, login.username, isSecret = false) }
            }
            ValueRow("Password", visible ?: HIDDEN) {
                if (visible == null) {
                    AppIconButton(R.drawable.ic_eye, "Show password") { read { visible = it } }
                } else {
                    AppIconButton(R.drawable.ic_eye_off, "Hide password") { visible = null }
                }
                AppIconButton(R.drawable.ic_copy, "Copy password") { read { copy(context, it, isSecret = true) } }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { deleting = true }, Modifier.weight(1f)) { Text("Delete") }
                Button(onClick = { read { editing = it } }, Modifier.weight(1f)) { Text("Edit") }
            }
        }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this password?") },
            text = { Text("${login.username} on ${login.domain}. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    haptics.confirm()
                    Graph.scope.launch { passwords.delete(login) }
                    close()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun ValueRow(title: String, value: String, buttons: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        buttons()
    }
}

/** Android 13 and later then show dots instead of the password in the small picture of what was copied. */
private fun copy(context: Context, text: String, isSecret: Boolean) {
    val clip = ClipData.newPlainText(ShareAndClipboardHandler.OWN_LABEL, text)
    if (isSecret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    Graph.tabs.message = if (isSecret) "Password copied" else "Username copied"
}

/** The form for a new entry and for changes. */
@Composable
private fun LoginEditor(
    title: String,
    site: String,
    username: String,
    password: String,
    close: () -> Unit,
    save: suspend (address: String, username: String, password: String) -> PasswordRepository.Result,
) {
    val scope = rememberCoroutineScope()
    var newSite by remember { mutableStateOf(site) }
    var newName by remember { mutableStateOf(username) }
    var newPassword by remember { mutableStateOf(password) }
    var isVisible by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = newSite,
            onValueChange = {
                newSite = it
                problem = null
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Website, for example example.com") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            value = newName,
            onValueChange = {
                newName = it
                problem = null
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Username or e-mail") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Password") },
            visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
            // The keyboard then does not learn it.
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                AppIconButton(if (isVisible) R.drawable.ic_eye_off else R.drawable.ic_eye, if (isVisible) "Hide password" else "Show password") { isVisible = !isVisible }
            },
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = close, Modifier.weight(1f)) { Text("Cancel") }
            Button(
                onClick = {
                    val address = LoginSite.addressOf(newSite)
                    if (address == null) {
                        problem = "Enter a website such as example.com. Only secure sites (https) are possible."
                        return@Button
                    }
                    saving = true
                    scope.launch {
                        when (save(address, newName.trim(), newPassword)) {
                            PasswordRepository.Result.DONE -> close()
                            PasswordRepository.Result.ALREADY_THERE -> problem = "This username is already saved for this website."
                            PasswordRepository.Result.NOT_ENCRYPTED -> problem = "It could not be encrypted, so it was not saved."
                        }
                        saving = false
                    }
                },
                Modifier.weight(1f),
                enabled = !saving && newSite.isNotBlank() && newName.isNotBlank() && newPassword.isNotEmpty(),
            ) { Text("Save") }
        }
    }
}

@Composable
private fun LoginOptions(settings: AppSettings) {
    val store = Graph.settings
    val passwords = Graph.passwords
    val never by remember { passwords.neverSaved }.collectAsState(initial = emptyList())
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { OptionRow("Offer to save passwords", "Asks after you sign in to a website.", settings.offerPasswords) { Graph.scope.launch { store.setOfferPasswords(it) } } }
        item { OptionRow("Auto-fill suggestions", "Shows a button on pages where you have a saved password. Nothing is filled before you tap it.", settings.fillPasswords) { Graph.scope.launch { store.setFillPasswords(it) } } }
        item {
            Text(
                "Neither works in incognito tabs or on pages without https. Your passwords are encrypted, stay on this phone, and are deleted when the app is uninstalled.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text("Never saved sites", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            if (never.isEmpty()) Text("None", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(never, key = { it.domain }, contentType = { "site" }) { site ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(site.domain, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                AppIconButton(R.drawable.ic_delete, "Ask again on ${site.domain}") { Graph.scope.launch { passwords.askAgain(site.domain) } }
            }
        }
    }
}

@Composable
private fun OptionRow(title: String, note: String, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(isOn, onCheckedChange = null)
    }
}
