package app.bulls.downloadmanager.ui

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppFont
import app.bulls.downloadmanager.data.Look
import app.bulls.downloadmanager.data.MotionStyle
import app.bulls.downloadmanager.data.ThemeMode

// Everything about the look of the app is in this file. Screens only use names such as "primary" and "medium".

/** Warm white surfaces and burnt orange, the colour of the bull. */
private val LightColors = lightColorScheme(
    primary = Color(0xFFA34400),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFEDCC7),
    onPrimaryContainer = Color(0xFF341900),
    secondary = Color(0xFF7C5635),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFEDCC2),
    onSecondaryContainer = Color(0xFF311A00),
    tertiary = Color(0xFF576428),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDE9A5),
    onTertiaryContainer = Color(0xFF1D2200),
    error = Color(0xFFBD0E1F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD4),
    onErrorContainer = Color(0xFF450600),
    background = Color(0xFFFEF8F4),
    surface = Color(0xFFFEF8F4),
    onBackground = Color(0xFF201B17),
    onSurface = Color(0xFF201B17),
    surfaceVariant = Color(0xFFF0DFD3),
    onSurfaceVariant = Color(0xFF51443A),
    outline = Color(0xFF837469),
    outlineVariant = Color(0xFFD4C3B7),
    inverseSurface = Color(0xFF352F2B),
    inverseOnSurface = Color(0xFFF7EFEA),
    inversePrimary = Color(0xFFFFB789),
    surfaceDim = Color(0xFFE0D9D3),
    surfaceBright = Color(0xFFFEF8F4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF2ED),
    surfaceContainer = Color(0xFFF4ECE7),
    surfaceContainerHigh = Color(0xFFEFE7E1),
    surfaceContainerHighest = Color(0xFFE9E1DC),
    surfaceTint = Color(0xFFA34400),
    scrim = Color(0xFF000000),
)

/** Warm, nearly black surfaces. The orange is lighter here, so it stays easy to read. */
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF9A4D),
    onPrimary = Color(0xFF502400),
    primaryContainer = Color(0xFF743401),
    onPrimaryContainer = Color(0xFFFEDCC7),
    secondary = Color(0xFFE5BFA2),
    onSecondary = Color(0xFF442B13),
    secondaryContainer = Color(0xFF5D4128),
    onSecondaryContainer = Color(0xFFFEDCC2),
    tertiary = Color(0xFFC1CC90),
    onTertiary = Color(0xFF293501),
    tertiaryContainer = Color(0xFF404B16),
    onTertiaryContainer = Color(0xFFDEE8AA),
    error = Color(0xFFFEB4A9),
    onError = Color(0xFF680109),
    errorContainer = Color(0xFF661E1A),
    onErrorContainer = Color(0xFFFFDAD4),
    background = Color(0xFF19120B),
    surface = Color(0xFF19120B),
    onBackground = Color(0xFFEAE1DA),
    onSurface = Color(0xFFEAE1DA),
    surfaceVariant = Color(0xFF524439),
    onSurfaceVariant = Color(0xFFD5C3B6),
    outline = Color(0xFF9F8E81),
    outlineVariant = Color(0xFF524439),
    inverseSurface = Color(0xFFEAE1DA),
    inverseOnSurface = Color(0xFF362F2A),
    inversePrimary = Color(0xFF994700),
    surfaceDim = Color(0xFF19120B),
    surfaceBright = Color(0xFF3F3832),
    surfaceContainerLowest = Color(0xFF150C04),
    surfaceContainerLow = Color(0xFF211A15),
    surfaceContainer = Color(0xFF251E19),
    surfaceContainerHigh = Color(0xFF2F2924),
    surfaceContainerHighest = Color(0xFF3B332E),
    surfaceTint = Color(0xFFFF9A4D),
    scrim = Color(0xFF000000),
)

/** Private tabs are always dark slate blue, so nobody mistakes them for normal ones. */
private val IncognitoColors = darkColorScheme(
    primary = Color(0xFFFFB27A),
    onPrimary = Color(0xFF502400),
    primaryContainer = Color(0xFF743401),
    onPrimaryContainer = Color(0xFFFEDCC7),
    secondary = Color(0xFFB1C9E4),
    onSecondary = Color(0xFF1A3247),
    secondaryContainer = Color(0xFF32495F),
    onSecondaryContainer = Color(0xFFCFE5FE),
    tertiary = Color(0xFF98CBFE),
    onTertiary = Color(0xFF003351),
    tertiaryContainer = Color(0xFF024B72),
    onTertiaryContainer = Color(0xFFCFE5FE),
    error = Color(0xFFFEB4A9),
    onError = Color(0xFF680109),
    errorContainer = Color(0xFF661E1A),
    onErrorContainer = Color(0xFFFFDAD4),
    background = Color(0xFF08141F),
    surface = Color(0xFF08141F),
    onBackground = Color(0xFFD7E4F3),
    onSurface = Color(0xFFD7E4F3),
    surfaceVariant = Color(0xFF37485A),
    onSurfaceVariant = Color(0xFFB6C8DE),
    outline = Color(0xFF8093A7),
    outlineVariant = Color(0xFF37485A),
    inverseSurface = Color(0xFFD7E4F3),
    inverseOnSurface = Color(0xFF26313D),
    inversePrimary = Color(0xFF994700),
    surfaceDim = Color(0xFF08141F),
    surfaceBright = Color(0xFF2F3A46),
    surfaceContainerLowest = Color(0xFF01101B),
    surfaceContainerLow = Color(0xFF111D27),
    surfaceContainer = Color(0xFF15212C),
    surfaceContainerHigh = Color(0xFF202B36),
    surfaceContainerHighest = Color(0xFF2B3642),
    surfaceTint = Color(0xFFFFB27A),
    scrim = Color(0xFF000000),
)

/** On top of a video there is no light or dark theme: white on see-through black is readable on every picture. */
object OverVideo {
    val background = Color.Black
    val content = Color.White
    val bar = Color(0x80000000)
    val message = Color(0xB3000000)
    val button = Color(0x40FFFFFF)
}

/** What the user has chosen, for the few places that need more than the names of Material. */
val LocalLook = staticCompositionLocalOf { Look() }

/** 1 is the app's own shape. Above that the corners grow more slowly, so they never cut off what is inside. */
private fun cornerFactor(percent: Int): Float = if (percent <= 100) percent / 100f else 1f + (percent - 100) / 200f

private fun shapesFor(look: Look): Shapes {
    val factor = cornerFactor(look.cornerPercent)
    fun corner(size: Int) = RoundedCornerShape((size * factor).dp)
    return Shapes(extraSmall = corner(6), small = corner(10), medium = corner(14), large = corner(18), extraLarge = corner(28))
}

/** Buttons and search fields: round at both ends, or squarer when the user wants that. */
val MaterialTheme.pill: RoundedCornerShape
    @Composable get() = RoundedCornerShape((LocalLook.current.cornerPercent / 2).coerceAtMost(50))

private fun typographyFor(look: Look): Typography {
    val size = look.textPercent / 100f
    // The joined letters of Bangla reach higher and lower than Latin ones.
    val line = if (look.font == AppFont.BANGLA) size * 1.15f else size
    val family = if (look.font == AppFont.SERIF) FontFamily.Serif else FontFamily.Default
    fun TextStyle.fit(weight: FontWeight? = fontWeight) = copy(fontSize = fontSize * size, lineHeight = lineHeight * line, fontFamily = family, fontWeight = weight)
    return Typography().run {
        Typography(
            displayLarge.fit(), displayMedium.fit(), displaySmall.fit(),
            headlineLarge.fit(), headlineMedium.fit(), headlineSmall.fit(FontWeight.SemiBold),
            titleLarge.fit(FontWeight.SemiBold), titleMedium.fit(FontWeight.SemiBold), titleSmall.fit(),
            bodyLarge.fit(), bodyMedium.fit(), bodySmall.fit(),
            labelLarge.fit(), labelMedium.fit(), labelSmall.fit(),
        )
    }
}

/** A text size outside the styles of the theme. It follows the text size that the user has chosen. */
@Composable
fun textSize(size: Int): TextUnit = (size * LocalLook.current.textPercent / 100f).sp

val canUseWallpaper: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The colours of [look] before the ones that were chosen one by one. */
@Composable
fun baseColors(look: Look, isDark: Boolean): ColorScheme {
    val context = LocalContext.current
    // A new wallpaper changes the colours of the phone, and then the configuration.
    val configuration = LocalConfiguration.current
    return remember(look.wallpaper, look.seed, isDark, configuration) {
        val seed = look.seed
        when {
            look.wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            seed != null -> schemeFrom(seed, isDark)
            else -> if (isDark) DarkColors else LightColors
        }
    }
}

@Composable
fun colorsOf(look: Look, isDark: Boolean): ColorScheme {
    val base = baseColors(look, isDark)
    val isBlack = isDark && look.mode == ThemeMode.BLACK
    return remember(base, look.own(isDark), isBlack) { base.with(look.own(isDark), isBlack) }
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.BLACK -> true
}

/** Colours, shapes and letters without touching the window. Also for the small preview. */
@Composable
fun LookTheme(look: Look, colors: ColorScheme, content: @Composable () -> Unit) {
    val shapes = remember(look.cornerPercent) { shapesFor(look) }
    val typography = remember(look.textPercent, look.font) { typographyFor(look) }
    CompositionLocalProvider(LocalLook provides look) {
        MaterialTheme(colorScheme = colors, shapes = shapes, typography = typography, content = content)
    }
}

/** Short and quick at the start, the way Material 3 asks for. Milliseconds. All are 0 when the user wants no movement. */
object Motion {
    var style by mutableStateOf(MotionStyle.PLAYFUL)
        internal set
    val LEAVE get() = time(90)
    val SHORT get() = time(150)
    val MEDIUM get() = time(220)
    val arrive = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    fun time(milliseconds: Int): Int = if (style == MotionStyle.OFF) 0 else milliseconds

    /** For small things that a finger has just touched. Playful ones swing a little before they rest. */
    fun <T> lively(): FiniteAnimationSpec<T> = when (style) {
        MotionStyle.OFF -> snap()
        MotionStyle.CALM -> tween(MEDIUM, easing = arrive)
        MotionStyle.PLAYFUL -> spring(0.5f, Spring.StiffnessMedium)
    }
}

/** The user may pick any background, so the background itself decides and not the name of the theme. */
fun needsDarkSymbols(background: Color): Boolean = contrast(0xFF000000.toInt(), background.toArgb()) > contrast(0xFFFFFFFF.toInt(), background.toArgb())

@Composable
fun BullsTheme(look: Look, incognito: Boolean, content: @Composable () -> Unit) {
    val own = colorsOf(look, isDark(look.mode))
    val colors = if (incognito) IncognitoColors else own
    val activity = LocalActivity.current
    LaunchedEffect(colors) {
        val window = activity?.window ?: return@LaunchedEffect
        // Dark symbols in the bars of the phone on light screens, white ones on dark screens. A video sets its own.
        val darkSymbols = needsDarkSymbols(colors.background)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = darkSymbols
            isAppearanceLightNavigationBars = darkSymbols
        }
        // Seen for a moment behind the keyboard and while the phone turns.
        window.setBackgroundDrawable(ColorDrawable(colors.surface.toArgb()))
        // The app draws up to the edge itself. Android's own grey strip behind the buttons is not needed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }
    SideEffect { Motion.style = look.motion }
    LaunchedEffect(look.mode, own) { activity?.let { StartColors.remember(it, look.mode, own.background.toArgb()) } }
    LookTheme(look, colors, content)
}

/** So that the app opens in the colours of the user, without a white flash before a dark page. */
object StartColors {
    private const val COLOR = "background"
    private fun store(activity: Activity) = activity.getSharedPreferences("start", Context.MODE_PRIVATE)

    fun remember(activity: Activity, mode: ThemeMode, background: Int) {
        // With "System", Android itself knows best whether it is dark at the next start.
        store(activity).edit().apply { if (mode == ThemeMode.SYSTEM) remove(COLOR) else putInt(COLOR, background) }.apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.splashScreen.setSplashScreenTheme(
                when (mode) {
                    ThemeMode.SYSTEM -> Resources.ID_NULL
                    ThemeMode.LIGHT -> R.style.Theme_Bulls_Light
                    ThemeMode.DARK -> R.style.Theme_Bulls_Dark
                    ThemeMode.BLACK -> R.style.Theme_Bulls_Black
                },
            )
        }
    }

    /** Before the first picture. */
    fun apply(activity: Activity) {
        val store = store(activity)
        if (store.contains(COLOR)) activity.window.setBackgroundDrawable(ColorDrawable(store.getInt(COLOR, 0)))
    }
}
