package app.bulls.downloadmanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.data.Glass
import app.bulls.downloadmanager.data.GlassColor
import kotlin.math.roundToInt

/** How the bar of the browser is drawn. Null outside of it. */
@Immutable
class GlassStyle(val glass: Glass, val base: Color) {
    val isLight = needsDarkSymbols(base)
    val shine = glass.shine / 100f
    val clear = glass.clear / 100f
}

val LocalGlass = staticCompositionLocalOf<GlassStyle?> { null }

/** The page that shows through the floating bar. Null where nothing floats. */
val LocalBehindBar = staticCompositionLocalOf<BarReflection?> { null }

/** All corners in the bar. */
@Composable
fun barShape(): Shape = RoundedCornerShape(LocalLook.current.glass.round / 2)

private fun black(dark: ColorScheme, accent: Color, onAccent: Color): ColorScheme {
    val isVisible = contrast(accent.toArgb(), 0xFF000000.toInt()) >= 4.5
    return dark.copy(
        primary = if (isVisible) accent else dark.primary,
        onPrimary = if (isVisible) onAccent else dark.onPrimary,
        surface = Color.Black,
        onSurface = Color(0xFFF7F7F7),
        onSurfaceVariant = Color(0xFFC9C9C9),
        surfaceContainer = Color.Black,
        surfaceContainerHigh = Color(0xFF202020),
        outlineVariant = Color(0xFF3A3A3A),
    )
}

/** Everything that stands on [color] stays easy to read. */
private fun tinted(scheme: ColorScheme, color: Color): ColorScheme {
    val words = if (needsDarkSymbols(color)) Color.Black else Color.White
    val isVisible = contrast(scheme.primary.toArgb(), color.toArgb()) >= 3
    return scheme.copy(
        primary = if (isVisible) scheme.primary else words,
        onPrimary = if (isVisible) scheme.onPrimary else color,
        surface = color,
        onSurface = words,
        onSurfaceVariant = lerp(words, color, 0.18f),
        surfaceContainer = color,
        surfaceContainerHigh = lerp(color, words, 0.1f),
        outlineVariant = lerp(color, words, 0.25f),
    )
}

/** The colours of the bar, and of the menu that comes out of it. */
@Composable
fun barColors(isIncognito: Boolean): ColorScheme {
    val look = LocalLook.current
    val own = MaterialTheme.colorScheme
    val dark = baseColors(look, isDark = true)
    val light = baseColors(look, isDark = false)
    return remember(look.glass.color, look.glass.own, own, dark, light, isIncognito) {
        when {
            // Incognito keeps its slate blue, so nobody mistakes it for a normal tab.
            isIncognito || look.glass.color == GlassColor.APP -> own
            look.glass.color == GlassColor.BLACK -> black(dark, own.primary, own.onPrimary)
            else -> Color(look.glass.own).let { tinted(if (needsDarkSymbols(it)) light else dark, it) }
        }
    }
}

/** The colours that count around the bar. What is not part of it uses them through [OutsideBar]. */
internal val LocalAround = staticCompositionLocalOf<ColorScheme?> { null }

/** Something inside a [DockTheme] that is no glass, such as the page. */
@Composable
fun OutsideBar(content: @Composable () -> Unit) {
    val around = LocalAround.current ?: MaterialTheme.colorScheme
    MaterialTheme(around, MaterialTheme.shapes, MaterialTheme.typography) {
        CompositionLocalProvider(LocalGlass provides null, LocalContentColor provides around.onBackground, content = content)
    }
}

@Composable
fun DockTheme(isIncognito: Boolean, content: @Composable () -> Unit) {
    val around = MaterialTheme.colorScheme
    val colors = barColors(isIncognito)
    val glass = LocalLook.current.glass
    val style = remember(glass, colors.surfaceContainer) { GlassStyle(glass, colors.surfaceContainer) }
    MaterialTheme(colors, MaterialTheme.shapes, MaterialTheme.typography) {
        CompositionLocalProvider(LocalAround provides around, LocalGlass provides style, LocalContentColor provides colors.onSurface, content = content)
    }
}

/**
 * A piece of glass. Its upper half catches the light, and the light ends in a clear line in the middle, as on a polished
 * stone. Without any shine it is one plain colour.
 */
fun Modifier.glassPane(shape: Shape, style: GlassStyle, color: Color, /** Over a picture of the page, which may be dark below dark letters. */ isOver: Boolean = false): Modifier = drawWithCache {
    val shine = style.shine
    val isLight = needsDarkSymbols(color)
    val pane = Brush.verticalGradient(
        0f to lerp(color, Color.White, (if (isLight) 0.9f else 0.3f) * shine),
        0.48f to lerp(color, Color.White, (if (isLight) 0.4f else 0.1f) * shine),
        0.5f to color,
        1f to lerp(color, if (isLight) Color.Black else Color.White, (if (isLight) 0.08f else 0.07f) * shine),
    )
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (isLight) 1f else 0.5f * shine + 0.06f),
        1f to if (isLight) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f),
    )
    val outline = shape.createOutline(size, layoutDirection, this)
    val line = Stroke(1.dp.toPx())
    onDrawBehind {
        drawOutline(outline, pane, alpha = 1f - (if (isOver) 0.3f else 0.45f) * style.clear)
        drawOutline(outline, rim, style = line)
    }
}

/**
 * A piece of the bar that floats over the page. The page shows through it, softly, and never so clearly that the buttons
 * would be hard to read. A little shade lifts it off a page of the same colour.
 */
@Composable
fun Modifier.floatingPane(shape: Shape): Modifier {
    val style = LocalGlass.current ?: return this
    val behind = LocalBehindBar.current
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    return dropShadow(shape, Shadow(10.dp, Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = if (style.isLight) 0.22f else 0.5f))
        .drawWithCache {
            val outline = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            val whole = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
            onDrawBehind {
                drawPath(outline, style.base)
                if (behind != null && style.clear > 0f) clipPath(outline) {
                    // Upside down, as in water.
                    scale(1f, -1f) {
                        val part = behind.part
                        behind.before?.let { if (part < 1f) drawImage(it, dstSize = whole, filterQuality = FilterQuality.High) }
                        behind.now?.let { drawImage(it, dstSize = whole, alpha = part, filterQuality = FilterQuality.High) }
                    }
                }
            }
        }
        .glassPane(shape, style, color, isOver = true)
}

/** What lies behind the pieces of glass: the colour of the bar, and in it the soft reflection of the page above. */
fun Modifier.barBack(style: GlassStyle, reflection: BarReflection?, isAtBottom: Boolean): Modifier = drawWithCache {
    val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = (if (style.isLight) 0.55f else 0.14f) * style.shine), 1f to Color.Transparent, endY = 40.dp.toPx())
    // Never so clear that the page makes the buttons hard to read, and plain at the lower edge, where the phone's own navigation begins.
    val veil = Brush.verticalGradient(0f to style.base.copy(alpha = 1f - 0.65f * style.clear), 0.6f to style.base.copy(alpha = 1f - 0.4f * style.clear), 1f to style.base)
    val edge = if (style.isLight) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.1f + 0.3f * style.shine)
    val line = Size(size.width, 1.dp.toPx())
    val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
    onDrawBehind {
        drawRect(style.base)
        if (reflection != null && style.clear > 0f) {
            // Upside down, as in water.
            scale(1f, -1f) {
                val part = reflection.part
                reflection.before?.let { if (part < 1f) drawImage(it, dstSize = whole, filterQuality = FilterQuality.High) }
                reflection.now?.let { drawImage(it, dstSize = whole, alpha = part, filterQuality = FilterQuality.High) }
            }
            drawRect(veil)
        }
        drawRect(sheen)
        drawRect(edge, topLeft = Offset(0f, if (isAtBottom) 0f else size.height - line.height), size = line)
    }
}

/** For search fields and the address. In the bar they are glass. */
@Composable
fun Modifier.addressField(/** Alone over the page, without a tray around it. */ isFloating: Boolean = false): Modifier {
    val style = LocalGlass.current ?: return background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.pill)
    if (isFloating) return floatingPane(barShape())
    return glassPane(barShape(), style, MaterialTheme.colorScheme.surfaceContainerHigh)
}
