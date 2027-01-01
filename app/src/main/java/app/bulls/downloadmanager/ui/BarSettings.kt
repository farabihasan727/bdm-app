package app.bulls.downloadmanager.ui

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.BarItem
import app.bulls.downloadmanager.data.Controls
import app.bulls.downloadmanager.data.Glass
import app.bulls.downloadmanager.data.GlassColor
import app.bulls.downloadmanager.data.GlassStyles

/** The part of the Appearance page about the bar of the browser: its place, its glass and its buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BarSettings(controls: Controls, glass: Glass, keepControls: (Controls) -> Unit, tryGlass: (Glass) -> Unit, keepGlass: (Glass) -> Unit, onPickColor: () -> Unit) {
    Group("Style") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassStyles.forEach { style -> FilterChip(style.fits(glass), { keepGlass(style.on(glass)) }, { Text(style.label) }, shape = MaterialTheme.pill) }
        }
    }
    Group("Your own glass") {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            GlassColor.entries.forEach { color ->
                FilterChip(
                    glass.color == color,
                    { if (color == GlassColor.OWN) onPickColor() else keepGlass(glass.copy(color = color)) },
                    { Text(color.label) },
                    leadingIcon = if (color == GlassColor.OWN) ({ Swatch(glass.own, 18) }) else null,
                    shape = MaterialTheme.pill,
                )
            }
        }
        Note(
            when (glass.color) {
                GlassColor.APP -> "The bar has the colours of your theme, light or dark."
                GlassColor.BLACK -> "Always black, also in light mode. It saves battery on OLED screens."
                GlassColor.OWN -> "Tap \"My colour\" again to choose another one. Buttons stay easy to see on it."
            },
        )
        Steps("Shine", glass.shine, Glass.percent, 5, { tryGlass(glass.copy(shine = it)) }) { keepGlass(glass.copy(shine = it)) }
        Steps("See-through", glass.clear, Glass.percent, 5, { tryGlass(glass.copy(clear = it)) }) { keepGlass(glass.copy(clear = it)) }
        if (glass.clear > 0) Steps("Blur", glass.blur, Glass.percent, 5, { tryGlass(glass.copy(blur = it)) }) { keepGlass(glass.copy(blur = it)) }
        Steps("Roundness", glass.round, Glass.percent, 5, { tryGlass(glass.copy(round = it)) }) { keepGlass(glass.copy(round = it)) }
        Steps("Height", glass.size, Glass.sizes, 5, { tryGlass(glass.copy(size = it)) }) { keepGlass(glass.copy(size = it)) }
    }
    HorizontalDivider()
    Group("Layout") {
        Setting("Place") { Options(listOf(true, false), controls.addressAtBottom, { if (it) "Bottom" else "Top" }) { keepControls(controls.copy(addressAtBottom = it)) } }
        Setting("Rows") {
            Options(listOf(false, true), controls.isCompact, { if (it) "One" else "Two" }) { keepControls(controls.copy(isCompact = it)) }
            Note(if (controls.isCompact) "More room for the page. Up to ${Controls.MOST_IN_ONE_ROW} buttons stand beside the address." else "The address on top, and up to ${Controls.MOST_BUTTONS} buttons below it.")
        }
    }
    HorizontalDivider()
    val row = if (controls.isCompact) controls.bar else controls.buttons
    Group("Buttons, from left to right") {
        Column(Modifier.animateContentSize(Motion.lively())) {
            row.forEachIndexed { index, item ->
                key(item) {
                    BarItemRow(
                        item,
                        onEarlier = if (index > 0) ({ keepControls(controls.moved(item, -1)) }) else null,
                        onLater = if (index < row.lastIndex) ({ keepControls(controls.moved(item, 1)) }) else null,
                        onRemove = if (item in Controls.alwaysThere) null else ({ keepControls(controls.without(item)) }),
                    )
                }
            }
        }
        val waiting = if (controls.isCompact) controls.bar - controls.compactRow.toSet() else emptyList()
        if (waiting.isNotEmpty()) Note("One row has no room for ${waiting.joinToString(" and ") { it.label }}. They come back with two rows.")
    }
    Group("Add a button") {
        if (controls.hasRoom) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BarItem.entries.filter { it !in controls.bar }.forEach { item ->
                AssistChip({ keepControls(controls.plus(item)) }, { Text(item.label) }, leadingIcon = { AppIcon(item.icon, null, size = 18.dp) }, shape = MaterialTheme.pill)
            }
        } else Note("The bar is full. Remove a button to add another one.")
    }
}

/** Only a picture of the bar, with the real glass over a small painted page. A screen reader gets the list below it instead. */
@Composable
fun BarPreview(controls: Controls, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val glass = LocalLook.current.glass
    val painted = remember(scheme) { paintPage(scheme) }
    val reflection = remember(painted, glass.blur) {
        BarReflection().apply {
            val width = BarReflection.widthFor(glass.blur)
            showAtOnce(BarReflection.soften(Bitmap.createScaledBitmap(painted, width, (width * painted.height / painted.width).coerceAtLeast(4), true), glass.blur))
        }
    }
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).border(1.dp, scheme.outline, MaterialTheme.shapes.medium).clearAndSetSemantics {}) {
        Box(Modifier.fillMaxWidth().height(if (controls.isCompact) 92.dp else 138.dp)) {
            val atBottom = controls.addressAtBottom
            Image(painted.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            DockTheme(isIncognito = false) { CompositionLocalProvider(LocalBehindBar provides reflection.takeIf { atBottom }) {
                val style = LocalGlass.current ?: return@CompositionLocalProvider
                val size = glass.size / 100f
                val place = Modifier.align(if (atBottom) Alignment.BottomCenter else Alignment.TopCenter).fillMaxWidth()
                val back = if (atBottom) place.padding(8.dp) else place.barBack(style, null, false).padding(8.dp)
                val tray = if (atBottom) Modifier.floatingPane(barShape()) else Modifier.glassPane(barShape(), style, MaterialTheme.colorScheme.surfaceContainerHigh)
                val address = @Composable { room: Modifier, isAlone: Boolean ->
                    Row(room.addressField(isAlone).padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
                        Text("example.com", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val button = @Composable { item: BarItem ->
                    when (item) {
                        BarItem.TABS -> TabCount(3)
                        BarItem.NEW_TAB -> if (controls.isCompact) AppIcon(item.icon, null, size = 22.dp) else NewTabOrb(size, null)
                        else -> AppIcon(item.icon, null, size = 22.dp)
                    }
                }
                if (controls.isCompact) Row(back.then(if (atBottom) tray else Modifier).height(50.dp * size).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    controls.compactRow.forEach { if (it == BarItem.ADDRESS) address(Modifier.weight(1f).height(38.dp * size), false) else Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) { button(it) } }
                } else Column(back, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    address(Modifier.fillMaxWidth().height(36.dp * size), atBottom)
                    Row(Modifier.fillMaxWidth().height(42.dp * size).then(tray).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        controls.buttons.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { button(it) } }
                    }
                }
            } }
        }
    }
}

/** A page with a picture and some lines, so that shine, blur and clearness have something to show. */
private fun paintPage(scheme: ColorScheme): Bitmap {
    val bitmap = Bitmap.createBitmap(320, 64, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun box(left: Float, top: Float, right: Float, bottom: Float, color: Color) {
        paint.color = color.toArgb()
        canvas.drawRoundRect(left, top, right, bottom, 6f, 6f, paint)
    }
    canvas.drawColor(scheme.background.toArgb())
    box(12f, 10f, 104f, 64f, scheme.primary)
    box(112f, 10f, 204f, 64f, scheme.tertiary)
    box(220f, 14f, 306f, 20f, scheme.onSurfaceVariant)
    box(220f, 28f, 290f, 34f, scheme.onSurfaceVariant)
    box(220f, 44f, 308f, 64f, scheme.secondaryContainer)
    return bitmap
}

@Composable
private fun BarItemRow(item: BarItem, onEarlier: (() -> Unit)?, onLater: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(item.icon, null, size = 22.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(item.label, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // An empty place instead of a missing button, so the others stay where the finger expects them.
        RowButton(R.drawable.ic_up, "Move ${item.label} to the left", onEarlier)
        RowButton(R.drawable.ic_down, "Move ${item.label} to the right", onLater)
        RowButton(R.drawable.ic_close, "Remove ${item.label}", onRemove)
    }
}

@Composable
private fun RowButton(icon: Int, description: String, onClick: (() -> Unit)?) {
    Box(Modifier.size(44.dp, 48.dp)) { if (onClick != null) SlimIconButton(icon, description, width = 44.dp, onClick = onClick) }
}
