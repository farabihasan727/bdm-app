package app.bulls.downloadmanager.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.bulls.downloadmanager.data.ColorRole
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// Makes all colours of the app from a few. Plain arithmetic, so it can be tested without a phone.
// A colour here is hue and strength (OKLab, where blue stays blue when it gets lighter) and a tone from 0, black, to 100, white.

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

/** What small letters need, and what symbols and large letters need. The limits of the web's rules for readable pages. */
private const val LETTERS = 4.5
private const val SYMBOLS = 3.0
private const val COMFORTABLE = 7.0

private fun linear(part: Int): Double = (part / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

private fun part(linear: Double): Int {
    val value = linear.coerceIn(0.0, 1.0)
    return ((if (value <= 0.0031308) value * 12.92 else 1.055 * value.pow(1 / 2.4) - 0.055) * 255).roundToInt()
}

private fun light(red: Double, green: Double, blue: Double) = 0.2126 * red + 0.7152 * green + 0.0722 * blue

private fun light(color: Int) = light(linear(color shr 16 and 255), linear(color shr 8 and 255), linear(color and 255))

private fun toneOf(light: Double): Double = if (light <= 216.0 / 24389) light * 24389 / 27 else 116 * cbrt(light) - 16

/** From 1, the same, to 21, black on white. */
fun contrast(one: Int, other: Int): Double {
    val a = light(one)
    val b = light(other)
    return (max(a, b) + 0.05) / (min(a, b) + 0.05)
}

private class Hue(val angle: Double, val strength: Double) {
    fun turned(degrees: Double) = Hue(angle + Math.toRadians(degrees), strength)
    fun atMost(limit: Double) = Hue(angle, min(strength, limit))

    fun tone(tone: Double): Int {
        if (tone <= 0) return BLACK
        if (tone >= 100) return WHITE
        shade(tone, strength)?.let { return it }
        // So strong does not exist this light or dark. The strongest that does.
        var possible = 0.0
        var impossible = strength
        repeat(10) {
            val middle = (possible + impossible) / 2
            if (shade(tone, middle) != null) possible = middle else impossible = middle
        }
        return shade(tone, possible) ?: Hue(0.0, 0.0).tone(tone)
    }

    private fun shade(tone: Double, strength: Double): Int? {
        val a = strength * cos(angle)
        val b = strength * sin(angle)
        var low = 0.0
        var high = 1.0
        var rgb = doubleArrayOf(0.0, 0.0, 0.0)
        repeat(18) {
            val middle = (low + high) / 2
            val l = (middle + 0.3963377774 * a + 0.2158037573 * b).pow(3)
            val m = (middle - 0.1055613458 * a - 0.0638541728 * b).pow(3)
            val s = (middle - 0.0894841775 * a - 1.2914855480 * b).pow(3)
            rgb = doubleArrayOf(
                4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
                -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
            )
            if (toneOf(light(rgb[0], rgb[1], rgb[2])) < tone) low = middle else high = middle
        }
        if (rgb.any { it < -0.002 || it > 1.002 }) return null
        return BLACK or (part(rgb[0]) shl 16) or (part(rgb[1]) shl 8) or part(rgb[2])
    }
}

private fun hueOf(color: Int): Hue {
    val red = linear(color shr 16 and 255)
    val green = linear(color shr 8 and 255)
    val blue = linear(color and 255)
    val l = cbrt(0.4122214708 * red + 0.5363325363 * green + 0.0514459929 * blue)
    val m = cbrt(0.2119034982 * red + 0.6806995451 * green + 0.1073969566 * blue)
    val s = cbrt(0.0883024619 * red + 0.2817188376 * green + 0.6299787005 * blue)
    val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val b = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    val strength = hypot(a, b)
    // Grey has no hue. What is left there is only rounding.
    return if (strength < 0.005) Hue(0.0, 0.0) else Hue(atan2(b, a), strength)
}

/** The same hue, as light as [tone] says. */
fun toned(color: Int, tone: Double): Int = hueOf(color).tone(tone)

/** A whole set of colours that fit to [seed], with the steps of Material 3. */
fun schemeFrom(seed: Int, isDark: Boolean): ColorScheme {
    val main = hueOf(seed)
    val soft = main.atMost(0.09)
    val second = main.atMost(0.05)
    val third = main.turned(60.0).atMost(0.08)
    val plain = main.atMost(0.008)
    val tinted = main.atMost(0.018)
    fun Hue.at(tone: Int) = Color(tone(tone.toDouble()))
    return if (isDark) darkColorScheme(
        primary = main.atMost(0.16).at(80), onPrimary = soft.at(20), primaryContainer = soft.at(30), onPrimaryContainer = soft.at(90),
        secondary = second.at(80), onSecondary = second.at(20), secondaryContainer = second.at(30), onSecondaryContainer = second.at(90),
        tertiary = third.at(80), onTertiary = third.at(20), tertiaryContainer = third.at(30), onTertiaryContainer = third.at(90),
        error = Color(0xFFFEB4A9), onError = Color(0xFF680109), errorContainer = Color(0xFF661E1A), onErrorContainer = Color(0xFFFFDAD4),
        background = plain.at(6), surface = plain.at(6), onBackground = plain.at(90), onSurface = plain.at(90),
        surfaceVariant = tinted.at(30), onSurfaceVariant = tinted.at(80), outline = tinted.at(60), outlineVariant = tinted.at(30),
        inverseSurface = plain.at(90), inverseOnSurface = plain.at(20), inversePrimary = main.at(40),
        surfaceDim = plain.at(6), surfaceBright = plain.at(24), surfaceContainerLowest = plain.at(4), surfaceContainerLow = plain.at(10),
        surfaceContainer = plain.at(12), surfaceContainerHigh = plain.at(17), surfaceContainerHighest = plain.at(22),
        surfaceTint = main.at(80), scrim = Color(BLACK),
    ) else lightColorScheme(
        primary = main.at(40), onPrimary = Color(WHITE), primaryContainer = soft.at(90), onPrimaryContainer = soft.at(10),
        secondary = second.at(40), onSecondary = Color(WHITE), secondaryContainer = second.at(90), onSecondaryContainer = second.at(10),
        tertiary = third.at(40), onTertiary = Color(WHITE), tertiaryContainer = third.at(90), onTertiaryContainer = third.at(10),
        error = Color(0xFFBD0E1F), onError = Color(WHITE), errorContainer = Color(0xFFFFDAD4), onErrorContainer = Color(0xFF450600),
        background = plain.at(98), surface = plain.at(98), onBackground = plain.at(10), onSurface = plain.at(10),
        surfaceVariant = tinted.at(90), onSurfaceVariant = tinted.at(30), outline = tinted.at(50), outlineVariant = tinted.at(80),
        inverseSurface = plain.at(20), inverseOnSurface = plain.at(95), inversePrimary = main.at(80),
        surfaceDim = plain.at(87), surfaceBright = plain.at(98), surfaceContainerLowest = Color(WHITE), surfaceContainerLow = plain.at(96),
        surfaceContainer = plain.at(94), surfaceContainerHigh = plain.at(92), surfaceContainerHighest = plain.at(90),
        surfaceTint = main.at(40), scrim = Color(BLACK),
    )
}

/** [part] of [other] in [color]. */
private fun mix(color: Int, other: Int, part: Double): Int {
    fun one(shift: Int) = ((color shr shift and 255) * (1 - part) + (other shr shift and 255) * part).roundToInt() shl shift
    return BLACK or one(16) or one(8) or one(0)
}

/** Letters for a coloured button: white if it can be read, else dark. */
private fun wordsOn(color: Int): Int = listOf(WHITE, toned(color, 10.0), BLACK).first { contrast(it, color) >= LETTERS }

/** A card on [background]. It goes towards the letters only as long as they stay easy to read on it. */
private fun raised(background: Int, text: Int, part: Double): Int {
    val towards = if (contrast(text, background) > 7) text else if (light(text) > light(background)) BLACK else WHITE
    return mix(background, towards, part)
}

private fun ColorScheme.blackened(): ColorScheme {
    fun tone(tone: Double) = Color(toned(surfaceContainer.toArgb(), tone))
    return copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = tone(4.0), surfaceContainer = tone(5.0), surfaceContainerHigh = tone(11.0), surfaceContainerHighest = tone(17.0),
        surfaceBright = tone(20.0), surfaceVariant = tone(20.0), outlineVariant = tone(25.0),
    )
}

/**
 * These colours with the ones in [own] in their places. What belongs to a chosen colour follows it: cards and bars follow
 * the background, quiet text follows the text. [isBlack] is for OLED screens: there the background is always black.
 */
fun ColorScheme.with(own: Map<ColorRole, Int>, isBlack: Boolean): ColorScheme {
    var colors = if (isBlack) blackened() else this
    val isDark = light(onSurface.toArgb()) > light(surface.toArgb())
    val text = own[ColorRole.TEXT] ?: onSurface.toArgb()
    own[ColorRole.MAIN]?.let { main ->
        val around = schemeFrom(main, isDark)
        colors = colors.copy(
            primary = Color(main), onPrimary = Color(wordsOn(main)), surfaceTint = Color(main), inversePrimary = around.inversePrimary,
            primaryContainer = around.primaryContainer, onPrimaryContainer = around.onPrimaryContainer,
            secondary = around.secondary, onSecondary = around.onSecondary,
            secondaryContainer = around.secondaryContainer, onSecondaryContainer = around.onSecondaryContainer,
            tertiary = around.tertiary, onTertiary = around.onTertiary,
            tertiaryContainer = around.tertiaryContainer, onTertiaryContainer = around.onTertiaryContainer,
        )
    }
    own[ColorRole.BACKGROUND]?.takeIf { !isBlack }?.let { background ->
        fun step(part: Double) = Color(raised(background, text, part))
        colors = colors.copy(
            background = Color(background), surface = Color(background), surfaceDim = Color(background), surfaceBright = Color(background),
            surfaceContainerLowest = Color(background), surfaceContainerLow = step(0.03), surfaceContainer = step(0.05),
            surfaceContainerHigh = step(0.08), surfaceContainerHighest = step(0.12), surfaceVariant = step(0.12),
            outlineVariant = Color(mix(background, text, 0.2)), outline = Color(mix(background, text, 0.5)),
        )
    }
    own[ColorRole.CARDS]?.let { cards ->
        val above = Color(raised(cards, text, 0.06))
        colors = colors.copy(surfaceContainerLow = Color(cards), surfaceContainerHigh = Color(cards), surfaceContainerHighest = above, surfaceVariant = above)
    }
    own[ColorRole.BARS]?.let { colors = colors.copy(surfaceContainer = Color(it)) }
    own[ColorRole.TEXT]?.let {
        val quiet = listOf(0.3, 0.2, 0.1).map { part -> mix(text, colors.background.toArgb(), part) }.firstOrNull { colors.carries(it, LETTERS) } ?: text
        colors = colors.copy(onSurface = Color(text), onBackground = Color(text), onSurfaceVariant = Color(quiet))
    }
    own[ColorRole.LINES]?.let { colors = colors.copy(outline = Color(it), outlineVariant = Color(it)) }
    own[ColorRole.ERRORS]?.let { error ->
        colors = colors.copy(
            error = Color(error), onError = Color(wordsOn(error)),
            errorContainer = Color(toned(error, if (isDark) 20.0 else 90.0)), onErrorContainer = Color(toned(error, if (isDark) 90.0 else 10.0)),
        )
    }
    return colors
}

/** Whether [color] can be seen on everything that lies behind text. */
private fun ColorScheme.carries(color: Int, limit: Double): Boolean =
    listOf(background, surfaceContainer, surfaceContainerHigh).all { contrast(color, it.toArgb()) >= limit }

/** The chosen colours that are hard to see on the others. */
fun ColorScheme.hardToRead(): List<ColorRole> = buildList {
    if (!carries(primary.toArgb(), SYMBOLS)) add(ColorRole.MAIN)
    if (!carries(onSurface.toArgb(), LETTERS) || !carries(onSurfaceVariant.toArgb(), LETTERS)) add(ColorRole.TEXT)
    if (!carries(error.toArgb(), SYMBOLS)) add(ColorRole.ERRORS)
}

/** The closest lighter or darker shade of [color] that is good enough. */
private fun nearest(color: Int, isGood: (Int) -> Boolean): Int? {
    if (isGood(color)) return color
    val tone = toneOf(light(color))
    for (step in 1..100) {
        for (next in listOf(tone - step, tone + step)) {
            val shade = toned(color, next.coerceIn(0.0, 100.0))
            if (isGood(shade)) return shade
        }
    }
    return null
}

/** [own] with as few changes as possible, so that everything can be read. The background always stays as it was chosen. */
fun readable(base: ColorScheme, own: Map<ColorRole, Int>, isBlack: Boolean): Map<ColorRole, Int> {
    var fixed = own
    if (ColorRole.TEXT in base.with(own, isBlack).hardToRead()) {
        val text = own[ColorRole.TEXT] ?: base.onSurface.toArgb()
        // Comfortable if the colours allow it, else just readable. If no letters fit at all, cards or bars follow the background again.
        val comfortable = nearest(text) { shade ->
            val colors = base.with(own - ColorRole.MAIN - ColorRole.ERRORS + (ColorRole.TEXT to shade), isBlack)
            colors.carries(shade, COMFORTABLE) && colors.carries(colors.onSurfaceVariant.toArgb(), LETTERS)
        }
        if (comfortable != null) fixed = own + (ColorRole.TEXT to comfortable)
        val letGo = listOf(emptySet(), setOf(ColorRole.BARS), setOf(ColorRole.CARDS), setOf(ColorRole.BARS, ColorRole.CARDS))
        if (comfortable == null) for (roles in letGo) {
            val rest = own - roles
            val behind = rest - ColorRole.MAIN - ColorRole.ERRORS
            val shade = nearest(text) { ColorRole.TEXT !in base.with(behind + (ColorRole.TEXT to it), isBlack).hardToRead() } ?: continue
            fixed = rest + (ColorRole.TEXT to shade)
            break
        }
    }
    val colors = base.with(fixed, isBlack)
    val hard = colors.hardToRead()
    if (ColorRole.MAIN in hard) nearest(colors.primary.toArgb()) { colors.carries(it, SYMBOLS) }?.let { fixed = fixed + (ColorRole.MAIN to it) }
    if (ColorRole.ERRORS in hard) nearest(colors.error.toArgb()) { colors.carries(it, SYMBOLS) }?.let { fixed = fixed + (ColorRole.ERRORS to it) }
    return fixed
}
