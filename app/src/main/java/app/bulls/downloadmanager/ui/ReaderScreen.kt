package app.bulls.downloadmanager.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.reader.ReaderFont
import app.bulls.downloadmanager.reader.ReaderHtml
import app.bulls.downloadmanager.reader.ReaderLook
import app.bulls.downloadmanager.reader.ReaderPage
import app.bulls.downloadmanager.reader.ReaderSpacing
import app.bulls.downloadmanager.reader.ReaderTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Lies over the page and covers it completely. The page stays open below, so leaving this needs no loading. */
@Composable
fun ReaderScreen(tab: BrowserTab, reader: ReaderPage, saved: ReaderLook, bars: HidingBars) {
    val mode = Graph.tabs.readerMode
    val voice = Graph.tabs.readAloud
    // Changes at once. The phone's storage follows.
    var look by remember(saved) { mutableStateOf(saved) }
    var showLook by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val theme = look.themeFor(isDark)
    val variables = ReaderHtml.variables(look, isDark)
    fun save(value: ReaderLook) {
        look = value
        Graph.scope.launch { Graph.settings.setReader(value) }
    }

    LaunchedEffect(reader, reader.view, variables) { mode.show(tab, reader, variables, theme.paper) }

    Box(Modifier.fillMaxSize().background(Color(theme.paper))) {
        val view = reader.view
        FollowScrolling(view, bars)
        AndroidView(
            factory = { FrameLayout(it) },
            update = { frame ->
                if (view == null) {
                    frame.removeAllViews()
                } else if (view.parent !== frame) {
                    frame.removeAllViews()
                    (view.parent as? ViewGroup)?.removeView(view)
                    frame.addView(view)
                }
            },
            onRelease = { it.removeAllViews() },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = reader.showTools || showLook,
            modifier = Modifier.align(Alignment.BottomCenter).aboveBottomBar(bars),
            enter = fadeIn(tween(Motion.SHORT)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.arrive)) { it / 2 },
            exit = fadeOut(tween(Motion.LEAVE)) + slideOutVertically(tween(Motion.SHORT)) { it / 2 },
        ) {
            val isSpeaking = voice.isSpeaking && voice.page === reader
            Surface(
                Modifier.padding(bottom = 12.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 4.dp,
            ) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SlimIconButton(R.drawable.ic_close, "Exit Reading Mode") { mode.close(tab) }
                    TextButton(onClick = { showLook = true }, modifier = Modifier.semantics { contentDescription = "Appearance" }) {
                        Text("Aa", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    }
                    SlimIconButton(
                        if (isSpeaking) R.drawable.ic_pause else R.drawable.ic_play,
                        if (isSpeaking) "Pause reading aloud" else "Read aloud",
                        tint = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    ) { voice.toggle(reader, look.speed) }
                    TextButton(
                        onClick = {
                            val next = ReaderLook.speeds[(ReaderLook.speeds.indexOf(look.speed) + 1) % ReaderLook.speeds.size]
                            save(look.copy(speed = next))
                            voice.changeSpeed(next)
                        },
                        modifier = Modifier.semantics { contentDescription = "Reading speed ${speedLabel(look.speed)}" },
                    ) { Text(speedLabel(look.speed)) }
                }
            }
        }
    }

    if (showLook) LookSheet(look, theme, onTry = { look = it }, onTried = { save(look) }, onSave = ::save) { showLook = false }
    voice.missingVoice?.let { VoiceDialog(it) { voice.missingVoice = null } }
}

/** The page behind it is not darkened, so every change can be seen at once. */
@Composable
private fun LookSheet(look: ReaderLook, theme: ReaderTheme, onTry: (ReaderLook) -> Unit, onTried: () -> Unit, onSave: (ReaderLook) -> Unit, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), scrimColor = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderTheme.entries.forEach { option -> ThemeChoice(option, option == theme, Modifier.weight(1f)) { onSave(look.copy(theme = option)) } }
            }
            Part("Font") { Choices(ReaderFont.entries, look.font, { it.label }) { onSave(look.copy(font = it)) } }
            Part("Text size: ${look.size}") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { onSave(look.copy(size = look.size - 1)) },
                        enabled = look.size > ReaderLook.SMALLEST,
                        modifier = Modifier.semantics { contentDescription = "Smaller text" },
                    ) { Text("A-", fontSize = 15.sp) }
                    Slider(
                        value = look.size.toFloat(),
                        onValueChange = { if (it.roundToInt() != look.size) onTry(look.copy(size = it.roundToInt())) },
                        modifier = Modifier.weight(1f),
                        valueRange = ReaderLook.SMALLEST.toFloat()..ReaderLook.LARGEST.toFloat(),
                        steps = ReaderLook.LARGEST - ReaderLook.SMALLEST - 1,
                        onValueChangeFinished = onTried,
                    )
                    TextButton(
                        onClick = { onSave(look.copy(size = look.size + 1)) },
                        enabled = look.size < ReaderLook.LARGEST,
                        modifier = Modifier.semantics { contentDescription = "Larger text" },
                    ) { Text("A+", fontSize = 19.sp) }
                }
            }
            Part("Line spacing and margins") { Choices(ReaderSpacing.entries, look.spacing, { it.label }) { onSave(look.copy(spacing = it)) } }
        }
    }
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            // Without the check mark, which would push the longer names out of their button.
            SegmentedButton(option == selected, { onSelect(option) }, SegmentedButtonDefaults.itemShape(index, options.size), icon = {}) {
                Text(label(option), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A small sheet of paper in the colours of the theme. */
@Composable
private fun ThemeChoice(theme: ReaderTheme, isSelected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.clip(shape).selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val edge = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        Box(
            Modifier.fillMaxWidth().height(56.dp).background(Color(theme.paper), shape).border(if (isSelected) 2.dp else 1.dp, edge, shape),
            contentAlignment = Alignment.Center,
        ) { Text("Aa", color = Color(theme.ink), fontSize = 20.sp, fontWeight = FontWeight.Medium) }
        Text(theme.label, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** [language] is empty when the phone has no speech engine at all. */
@Composable
private fun VoiceDialog(language: String, close: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (language.isEmpty()) "Reading aloud does not work" else "No $language voice") },
        text = {
            Text(
                if (language.isEmpty()) "This phone's speech engine did not answer. Check it in Android's text-to-speech settings."
                else "This phone has no $language voice that works without internet. Open the text-to-speech settings, install the voice data for $language, and try again.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                close()
                openVoiceSettings(context)
            }) { Text("Open settings") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } },
    )
}

private fun openVoiceSettings(context: Context) {
    for (action in listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_SETTINGS)) {
        try {
            context.startActivity(Intent(action))
            return
        } catch (_: ActivityNotFoundException) {
            // Some phones hide that page. Then the main settings open.
        }
    }
}
