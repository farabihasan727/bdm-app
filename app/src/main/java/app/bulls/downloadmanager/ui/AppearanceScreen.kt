package app.bulls.downloadmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.PageMode
import app.bulls.downloadmanager.data.AppFont
import app.bulls.downloadmanager.data.ColorRole
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.GlassColor
import app.bulls.downloadmanager.data.Look
import app.bulls.downloadmanager.data.MotionStyle
import app.bulls.downloadmanager.data.ThemeMode
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Ready-made themes. The first one is the app's own. */
private val themes: List<Pair<String, Int?>> = listOf(
    "Bull" to null,
    "Ocean" to 0xFF0B6BCB.toInt(),
    "Teal" to 0xFF00796B.toInt(),
    "Forest" to 0xFF2E7D32.toInt(),
    "Gold" to 0xFFB28900.toInt(),
    "Ruby" to 0xFFC62828.toInt(),
    "Rose" to 0xFFC2185B.toInt(),
    "Violet" to 0xFF6A3FC4.toInt(),
    "Graphite" to 0xFF5F6368.toInt(),
)

/** For the row in the settings: what is chosen now. */
fun describe(look: Look): String {
    val colors = when {
        look.wallpaper -> "Wallpaper colours"
        else -> themes.firstOrNull { it.second == look.seed }?.first ?: "My colour"
    }
    return if (look.light.isEmpty() && look.dark.isEmpty()) colors else "$colors, changed"
}

private fun ColorScheme.of(role: ColorRole): Int = when (role) {
    ColorRole.MAIN -> primary
    ColorRole.BACKGROUND -> background
    ColorRole.CARDS -> surfaceContainerHigh
    ColorRole.BARS -> surfaceContainer
    ColorRole.TEXT -> onSurface
    ColorRole.LINES -> outlineVariant
    ColorRole.ERRORS -> error
}.toArgb()

private fun Look.withOwn(isDark: Boolean, own: Map<ColorRole, Int>) = if (isDark) copy(dark = own) else copy(light = own)

/** A new theme stands for all colours, so the ones that were chosen one by one go. */
private fun Look.themed(seed: Int?, wallpaper: Boolean = false) = copy(seed = seed, wallpaper = wallpaper, light = emptyMap(), dark = emptyMap())

/** What the colour picker is open for. Without a role it is for the whole theme. */
private data class Picking(val role: ColorRole?, val start: Int, val before: Look)

@Composable
fun AppearanceScreen(saved: Look, savedControls: Controls, pageMode: PageMode, onBack: () -> Unit) {
    val editor = Graph.lookEditor
    val look = editor.current(saved)
    val bar = Graph.controlsEditor
    val controls = bar.current(savedControls)
    // Which of the two was changed, step by step: true is the bar. So one Undo button serves both.
    val steps = remember { mutableStateListOf<Boolean>() }
    var page by rememberSaveable { mutableStateOf(LookPage.COLOURS) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    var pickingGlass by remember { mutableStateOf<Look?>(null) }
    val isDarkNow = isDark(look.mode)
    // Which of the two sets of colours is shown. It starts with the one the user sees.
    var showsDark by rememberSaveable { mutableStateOf(isDarkNow) }
    // Another mode, or a reset: back to what the user sees.
    LaunchedEffect(isDarkNow) { showsDark = isDarkNow }
    val colors = colorsOf(look, showsDark)
    val base = baseColors(look, showsDark)
    val isBlack = showsDark && look.mode == ThemeMode.BLACK
    val hard = remember(colors) { colors.hardToRead() }
    val now = MaterialTheme.colorScheme
    val isHardNow = remember(now) { now.hardToRead().isNotEmpty() }

    BackHandler { onBack() }
    DisposableEffect(Unit) {
        onDispose {
            // Left in the middle of picking, for example with the Home button: nothing was chosen.
            picking?.let { editor.tryOut(it.before) }
            pickingGlass?.let(editor::tryOut)
            editor.forgetSteps()
            bar.forgetSteps()
        }
    }

    fun keep(next: Look) {
        // A slider that is back where it began is no step.
        if (editor.keep(saved, next)) steps += false
    }
    fun keepControls(next: Controls) {
        if (bar.keep(savedControls, next)) steps += true
    }
    val usual = Controls()
    val resetControls = controls.copy(addressAtBottom = usual.addressAtBottom, bar = usual.bar, isCompact = usual.isCompact)
    fun keepTheme(next: Look) {
        if (look.light.isNotEmpty() || look.dark.isNotEmpty()) Graph.tabs.message = "The colours you chose one by one were replaced. Undo brings them back."
        keep(next)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a phone held sideways the preview would leave no room for anything else.
        val staysOnTop = maxHeight > 520.dp
        Column(Modifier.fillMaxSize()) {
            // The way back can always be read, whatever was chosen.
            SafeColors(isDarkNow, onlyIf = isHardNow) {
                Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    SettingsHeader("Appearance", onBack) {
                        TextButton(onClick = { if (steps.removeAt(steps.lastIndex)) bar.undo() else editor.undo() }, enabled = steps.isNotEmpty()) { Text("Undo") }
                        TextButton(onClick = {
                            keep(Look())
                            keepControls(resetControls)
                        }, enabled = look != Look() || controls != resetControls) { Text("Reset") }
                    }
                }
            }
            if (staysOnTop) Preview(look, colors, controls, page, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            WordTabs(LookPage.entries.map { it.label }, page.ordinal) { page = LookPage.entries[it] }
            // Each page keeps its own place.
            key(page) { Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (!staysOnTop) Preview(look, colors, controls, page, Modifier)
                if (hard.isNotEmpty()) SafeColors(isDarkNow) {
                    ReadingWarning(hard, if (showsDark) "dark" else "light") { keep(look.withOwn(showsDark, readable(base, look.own(showsDark), isBlack))) }
                }
                when (page) {
                    LookPage.COLOURS -> {
                        Setting("Mode") {
                            Options(ThemeMode.entries, look.mode, { it.label }) { keep(look.copy(mode = it)) }
                            if (look.mode == ThemeMode.BLACK) Note("A truly black background. On OLED screens it saves battery.")
                        }
                        Setting("Websites") {
                            Options(PageMode.entries, pageMode, { it.label }) { Graph.scope.launch { Graph.settings.setPageMode(it) } }
                            if (pageMode == PageMode.DARK) Note("Sites without dark colours of their own are darkened too. Some look odd then.")
                        }
                        Setting("Theme") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                themes.forEach { (name, seed) ->
                                    ThemeDot(name, seed ?: BULL, !look.wallpaper && look.seed == seed) { keepTheme(look.themed(seed)) }
                                }
                                val isOwn = !look.wallpaper && themes.none { it.second == look.seed }
                                ThemeDot("My colour", look.seed ?: BULL, isOwn, isAdd = !isOwn) {
                                    picking = Picking(null, look.seed ?: colors.primary.toArgb(), look)
                                }
                            }
                            if (canUseWallpaper) SwitchSetting("Match my wallpaper", "Takes the colours from the wallpaper of your phone.", look.wallpaper) {
                                keepTheme(look.themed(look.seed, wallpaper = it))
                            }
                        }
                        HorizontalDivider()
                        Setting("Every colour") {
                            Options(listOf(false, true), showsDark, { if (it) "Dark pages" else "Light pages" }) { showsDark = it }
                            ColorRole.entries.forEach { role ->
                                val isFixed = isBlack && role == ColorRole.BACKGROUND
                                RoleRow(
                                    role,
                                    if (isFixed) "Always black in Black mode" else role.note,
                                    colors.of(role),
                                    isEnabled = !isFixed,
                                    onReset = if (role in look.own(showsDark) && !isFixed) ({ keep(look.withOwn(showsDark, look.own(showsDark) - role)) }) else null,
                                ) { picking = Picking(role, colors.of(role), look) }
                            }
                            Note("Incognito tabs keep their own dark blue colours, so you always know where you are.")
                        }
                    }
                    LookPage.BAR -> BarSettings(
                        controls,
                        look.glass,
                        ::keepControls,
                        tryGlass = { editor.tryOut(look.copy(glass = it)) },
                        keepGlass = { keep(look.copy(glass = it)) },
                        onPickColor = { pickingGlass = look },
                    )
                    LookPage.TEXT -> {
                        Steps("Text size", look.textPercent, Look.textRange, 5, { editor.tryOut(look.copy(textPercent = it)) }) { keep(look.copy(textPercent = it)) }
                        Setting("Font") {
                            Options(AppFont.entries, look.font, { it.label }) { keep(look.copy(font = it)) }
                            Note(if (look.font == AppFont.BANGLA) "The Bangla letters of your phone, with taller lines so joined letters are not cut off." else "Uses the fonts of your phone.")
                        }
                        Steps("Round corners", look.cornerPercent, Look.cornerRange, 25, { editor.tryOut(look.copy(cornerPercent = it)) }) { keep(look.copy(cornerPercent = it)) }
                        Setting("Animations") {
                            Options(MotionStyle.entries, look.motion, { it.label }) { keep(look.copy(motion = it)) }
                            Note("Buttons, tabs and menus. They also rest when animations are off in the settings of your phone.")
                        }
                    }
                }
            } }
        }
    }

    pickingGlass?.let { before ->
        fun with(color: Int) = before.copy(glass = before.glass.copy(color = GlassColor.OWN, own = color))
        SafeColors(isDarkNow) {
            ColorPickerSheet(
                "Colour of the bar",
                before.glass.own,
                onTry = { editor.tryOut(with(it)) },
                onDone = {
                    pickingGlass = null
                    keep(with(it))
                },
                onCancel = {
                    pickingGlass = null
                    editor.tryOut(before)
                },
            )
        }
    }

    picking?.let { open ->
        fun with(color: Int): Look =
            if (open.role == null) open.before.themed(color) else open.before.withOwn(showsDark, open.before.own(showsDark) + (open.role to color))
        // Safe colours here too: someone may just be making text and cards the same colour.
        SafeColors(isDarkNow) {
            ColorPickerSheet(
                open.role?.label ?: "My colour",
                open.start,
                onTry = { editor.tryOut(with(it)) },
                onDone = {
                    picking = null
                    keep(with(it))
                },
                onCancel = {
                    picking = null
                    editor.tryOut(open.before)
                },
            )
        }
    }
}

/** The parts of this page. Each has its own subject. */
private enum class LookPage(val label: String) { COLOURS("Colours"), BAR("Browser bar"), TEXT("Text and shape") }

private val BULL = 0xFFA34400.toInt()

/** The app's own colours, with the shapes and letters of the user. */
@Composable
private fun SafeColors(isDark: Boolean, onlyIf: Boolean = true, content: @Composable () -> Unit) =
    MaterialTheme(if (onlyIf) baseColors(Look(), isDark) else MaterialTheme.colorScheme, MaterialTheme.shapes, MaterialTheme.typography, content)

@Composable
private fun ReadingWarning(hard: List<ColorRole>, pages: String, onFix: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val names = hard.joinToString(" and ") { it.label.lowercase() }
            Text("Hard to see on $pages pages: $names.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onFix) { Text("Fix it") }
        }
    }
}

/** A small picture of the app. It shows the chosen set of colours, also when the app itself is in the other one. */
@Composable
private fun Preview(look: Look, colors: ColorScheme, controls: Controls, page: LookPage, modifier: Modifier) = LookTheme(look, colors) {
    if (page == LookPage.BAR) BarPreview(controls, modifier) else PagePreview(modifier)
}

@Composable
private fun PagePreview(modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth().border(1.dp, scheme.outlineVariant, MaterialTheme.shapes.large).clearAndSetSemantics { contentDescription = "Preview" },
        shape = MaterialTheme.shapes.large,
        color = scheme.background,
        contentColor = scheme.onBackground,
    ) {
        Column {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainerHigh) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppIcon(R.drawable.ic_globe, null, tint = scheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("Morning news  সকালের খবর", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("news.example, 5 minutes ago", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                        Box(Modifier.background(scheme.primary, MaterialTheme.pill).padding(horizontal = 14.dp, vertical = 6.dp)) {
                            Text("Open", style = MaterialTheme.typography.labelLarge, color = scheme.onPrimary)
                        }
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                Text("This page could not be opened", style = MaterialTheme.typography.bodySmall, color = scheme.error, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ThemeDot(name: String, color: Int, isSelected: Boolean, isAdd: Boolean = false, onClick: () -> Unit) {
    val ring = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        Modifier.width(68.dp).selectable(isSelected, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(48.dp).border(2.dp, ring, CircleShape).padding(5.dp), contentAlignment = Alignment.Center) {
            if (isAdd) {
                Box(Modifier.fillMaxSize().border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape), contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_edit, null, size = 18.dp) }
            } else {
                Box(Modifier.fillMaxSize().background(Color(color), CircleShape), contentAlignment = Alignment.Center) {
                    val mark = if (contrast(0xFFFFFFFF.toInt(), color) >= 3) Color.White else Color.Black
                    if (isSelected) AppIcon(R.drawable.ic_check, null, size = 20.dp, tint = mark)
                }
            }
        }
        Text(name, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RoleRow(role: ColorRole, note: String, color: Int, isEnabled: Boolean, onReset: (() -> Unit)?, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(isEnabled, "Change", Role.Button, onClick = onPick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Swatch(color, 36)
        Column(Modifier.weight(1f)) {
            Text(role.label, style = MaterialTheme.typography.titleSmall)
            Note(note)
        }
        if (onReset != null) TextButton(onClick = onReset) { Text("Reset") }
    }
}
