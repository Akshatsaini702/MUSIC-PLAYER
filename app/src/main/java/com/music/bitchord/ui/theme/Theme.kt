package com.music.bitchord.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.music.bitchord.R
import com.music.bitchord.data.settings.ThemeMode

// Apple Music's signature red. No longer the primary accent, but kept for the
// spots (Replay's rank badge) that want that specific red regardless of theme.
val AccentRed = Color(0xFFFA2D48)

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFF2C2C2E),
)

private val LightColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color(0xFFF7F7F9),
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6E6E73),
    outline = Color(0xFFE5E5EA),
)

/** Midnight: near-black with a violet cast, so glass over it reads as frosted night. */
private val MidnightColors = darkColorScheme(
    primary = Color(0xFFC9B8FF),
    onPrimary = Color(0xFF14102A),
    secondary = Color(0xFF8F7CFF),
    background = Color(0xFF07060F),
    onBackground = Color(0xFFEDEAFF),
    surface = Color(0xFF0E0C1C),
    onSurface = Color(0xFFEDEAFF),
    surfaceVariant = Color(0xFF1A1730),
    onSurfaceVariant = Color(0xFF9C97C2),
    outline = Color(0xFF2A2647),
)

/** Ivory: warm off-white with an amber undertone, so glass over it reads as paper. */
private val IvoryColors = lightColorScheme(
    primary = Color(0xFF3B2A12),
    onPrimary = Color(0xFFFFF8EC),
    secondary = Color(0xFFB7791F),
    background = Color(0xFFFBF6EC),
    onBackground = Color(0xFF2A2116),
    surface = Color(0xFFF6EFE1),
    onSurface = Color(0xFF2A2116),
    surfaceVariant = Color(0xFFEFE5D2),
    onSurfaceVariant = Color(0xFF7A6A52),
    outline = Color(0xFFE2D5BD),
)

/** Gamma: irradiated green over a green-black ground, with a violet counter-accent. */
private val GammaColors = darkColorScheme(
    primary = Color(0xFF7CF03A),
    onPrimary = Color(0xFF07180A),
    secondary = Color(0xFFA974FF),
    background = Color(0xFF050B06),
    onBackground = Color(0xFFE6FFE1),
    surface = Color(0xFF0B1A0D),
    onSurface = Color(0xFFE6FFE1),
    surfaceVariant = Color(0xFF142B17),
    onSurfaceVariant = Color(0xFF8FB78C),
    outline = Color(0xFF1F4024),
)

/** Scarlet: crimson over midnight blue — the red leads, the cobalt answers it. */
private val ScarletColors = darkColorScheme(
    primary = Color(0xFFFF3B47),
    onPrimary = Color(0xFF1A0407),
    secondary = Color(0xFF2E6BFF),
    background = Color(0xFF07080F),
    onBackground = Color(0xFFF2EEF2),
    surface = Color(0xFF12101C),
    onSurface = Color(0xFFF2EEF2),
    surfaceVariant = Color(0xFF1E1A2E),
    onSurfaceVariant = Color(0xFFA79BB0),
    outline = Color(0xFF34263C),
)

/** Nocturne: true black with a single gold accent, so the glass reads as cut metal. */
private val NocturneColors = darkColorScheme(
    primary = Color(0xFFFFC928),
    onPrimary = Color(0xFF17130A),
    secondary = Color(0xFF6E7681),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF4F1E8),
    surface = Color(0xFF0B0B0C),
    onSurface = Color(0xFFF4F1E8),
    surfaceVariant = Color(0xFF17171A),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFF26262B),
)

/**
 * SF Pro Display, the face Apple Music itself is set in. Only the weights the
 * type scale actually asks for are bundled; Compose synthesises nothing, so a
 * missing weight would silently fall back to the nearest one shipped.
 */
val SFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

// Heavy, tight typography — the backbone of the Apple Music look.
private val BitChordTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp),
).withFamily(SFProDisplay)

/** Applies [family] to every style in the scale, so nothing is left on Roboto. */
private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

@Composable
fun BitChordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    mode: ThemeMode? = null,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = when (mode) {
            ThemeMode.MIDNIGHT -> MidnightColors
            ThemeMode.IVORY -> IvoryColors
            ThemeMode.GAMMA -> GammaColors
            ThemeMode.SCARLET -> ScarletColors
            ThemeMode.NOCTURNE -> NocturneColors
            else -> if (darkTheme) DarkColors else LightColors
        },
        typography = BitChordTypography,
        content = content,
    )
}

/**
 * Draws the status and navigation bar glyphs dark or light.
 *
 * `enableEdgeToEdge()` decides this from the *system* dark-mode setting, which
 * is the wrong input the moment the in-app theme disagrees with it: Light theme
 * on a phone in dark mode left white icons on a white bar, invisible. The bars
 * have to follow the content the app is actually painting. The player supplies
 * its own stable light-icon value and paints contrast behind it; every other
 * surface follows the theme. Hence a parameter rather than reading it here.
 */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = findWindow(view) ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }
}

