package app.bulls.downloadmanager.ui

import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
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

private val BullsShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val BullsTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Short and quick at the start, the way Material 3 asks for. Milliseconds. */
object Motion {
    const val LEAVE = 90
    const val SHORT = 150
    const val MEDIUM = 220
    val arrive = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
}

@Composable
fun BullsTheme(mode: ThemeMode, incognito: Boolean, content: @Composable () -> Unit) {
    val dark = incognito || when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = when {
        incognito -> IncognitoColors
        dark -> DarkColors
        else -> LightColors
    }
    val activity = LocalActivity.current
    LaunchedEffect(colors) {
        val window = activity?.window ?: return@LaunchedEffect
        // Dark symbols in the bars of the phone on light screens, white ones on dark screens. A video sets its own.
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        // Seen for a moment behind the keyboard and while the phone turns.
        window.setBackgroundDrawable(ColorDrawable(colors.surface.toArgb()))
        // The app draws up to the edge itself. Android's own grey strip behind the buttons is not needed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }
    MaterialTheme(colorScheme = colors, shapes = BullsShapes, typography = BullsTypography, content = content)
}
