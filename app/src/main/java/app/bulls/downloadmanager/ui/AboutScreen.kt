package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.BuildConfig
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Work of other people that is inside the app, or that it downloads when you use it. */
private class Part(val name: String, val licence: String, val address: String)

private val inside = listOf(
    Part("youtubedl-android", "GPL-3.0", "https://github.com/JunkFood02/youtubedl-android"),
    Part("yt-dlp", "Unlicense", "https://github.com/yt-dlp/yt-dlp"),
    Part("FFmpeg", "GPL-3.0", "https://ffmpeg.org"),
    Part("aria2", "GPL-2.0 or later", "https://github.com/aria2/aria2"),
    Part("Python", "PSF License", "https://www.python.org"),
    Part("sherpa-onnx", "Apache-2.0", "https://github.com/k2-fsa/sherpa-onnx"),
    Part("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime"),
    Part("OkHttp", "Apache-2.0", "https://github.com/square/okhttp"),
    Part("Readability by Mozilla", "Apache-2.0", "https://github.com/mozilla/readability"),
    Part("Coil", "Apache-2.0", "https://github.com/coil-kt/coil"),
    Part("AndroidX, Compose and Media3", "Apache-2.0", "https://github.com/androidx/androidx"),
    Part("Kotlin and its libraries", "Apache-2.0", "https://github.com/JetBrains/kotlin"),
    Part("Jackson and Commons Compress", "Apache-2.0", "https://github.com/FasterXML/jackson"),
)

private val downloaded = listOf(
    Part("EasyList and EasyPrivacy", "GPL-3.0 or CC BY-SA 3.0", "https://easylist.to"),
    Part("Whisper", "MIT", "https://github.com/openai/whisper"),
    Part("SenseVoice", "FunASR Model License", "https://github.com/FunAudioLLM/SenseVoice"),
    Part("Silero VAD", "MIT", "https://github.com/snakers4/silero-vad"),
)

/** Who made the app, what you may do with it, and where its source code is. [onOpen] gets a web address. */
@Composable
fun AboutScreen(checkUpdates: Boolean, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val source = "https://github.com/${BuildConfig.REPOSITORY}"
    var showLicence by remember { mutableStateOf(false) }
    BackHandler { if (showLicence) showLicence = false else onBack() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(R.drawable.ic_back, "Back") { if (showLicence) showLicence = false else onBack() }
                Text(if (showLicence) "GNU General Public License" else "About and licences", style = MaterialTheme.typography.titleLarge)
            }
            if (showLicence) {
                LicenceText()
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(painterResource(R.drawable.logo), null, Modifier.size(56.dp))
                        Column {
                            Text("BULL DOWNLOAD MANAGER", style = MaterialTheme.typography.titleMedium)
                            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        "Copyright © 2026 ${BuildConfig.REPOSITORY.substringBefore('/')}. This is free software: you may use, share and change it under " +
                            "the GNU General Public License, version 3 or later. It comes with ABSOLUTELY NO WARRANTY, as far as the law allows.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = { onOpen(source) }) { Text("Source code") }
                        FilledTonalButton(onClick = { showLicence = true }) { Text("Read the licence") }
                    }
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().toggleable(checkUpdates, role = Role.Switch) { wanted -> Graph.scope.launch { Graph.settings.setCheckUpdates(wanted) } }.padding(vertical = 8.dp),
                        Arrangement.spacedBy(16.dp),
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Look for new versions")
                            Text("Asks GitHub once a day. Nothing is installed without you.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checkUpdates, null)
                    }
                    HorizontalDivider()
                    Text("Your data", style = MaterialTheme.typography.titleMedium)
                    Text("There is no account, no advertising and no tracking. Your downloads, vault, passwords and history stay on this phone. The app talks to the websites you open, to the search engine and DNS you chose, and to GitHub, EasyList and Hugging Face for updates and AI models. The photos on the start page come from Bing, which you can turn off in the settings. Translate to Bangla opens the page through Google Translate, so Google sees that page.")
                    HorizontalDivider()
                    Parts("Inside the app", inside, onOpen)
                    Parts("Downloaded when needed", downloaded, onOpen)
                    Text(
                        "Download only what you have permission to save. This app is not connected to YouTube, Facebook or any other website.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Parts(title: String, parts: List<Part>, onOpen: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Column {
        parts.forEach { part ->
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(part.address) }.padding(vertical = 8.dp)) {
                Text(part.name)
                Text(part.licence, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LicenceText() {
    val resources = LocalContext.current.resources
    val text by produceState("") {
        value = withContext(Dispatchers.IO) { resources.openRawResource(R.raw.license).use { it.readBytes().decodeToString() } }
    }
    Text(text, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), style = MaterialTheme.typography.bodySmall)
}
