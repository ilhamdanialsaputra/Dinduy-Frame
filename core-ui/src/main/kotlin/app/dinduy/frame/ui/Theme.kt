package app.dinduy.frame.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

/** True when the user wants the left-handed layout. Kept for stored settings; the new layouts are symmetric. */
val LocalLeftHanded = compositionLocalOf { false }

/** True when the active scheme is dark, for drawing code that needs to pick light or dark ink. */
val LocalIsDark = compositionLocalOf { true }

// Baseline Material 3 palette, used when dynamic color is off or unavailable (Android 11 and below).
private val BrandLight = lightColorScheme(
    primary = Color(0xFF6750A4), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEADDFF), onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF625B71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DEF8), onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7D5260), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8E4), onTertiaryContainer = Color(0xFF31111D),
    background = Color(0xFFFEF7FF), onBackground = Color(0xFF1D1B20),
    surface = Color(0xFFFEF7FF), onSurface = Color(0xFF1D1B20),
    surfaceVariant = Color(0xFFE7E0EC), onSurfaceVariant = Color(0xFF49454F),
    outline = Color(0xFF79747E), outlineVariant = Color(0xFFCAC4D0),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF322F35), inverseOnSurface = Color(0xFFF5EFF7), inversePrimary = Color(0xFFD0BCFF),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF3EDF7), surfaceContainerHigh = Color(0xFFECE6F0), surfaceContainerHighest = Color(0xFFE6E0E9),
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    tertiary = Color(0xFFEFB8C8), onTertiary = Color(0xFF492532),
    tertiaryContainer = Color(0xFF633B48), onTertiaryContainer = Color(0xFFFFD8E4),
    background = Color(0xFF141218), onBackground = Color(0xFFE6E0E9),
    surface = Color(0xFF141218), onSurface = Color(0xFFE6E0E9),
    surfaceVariant = Color(0xFF49454F), onSurfaceVariant = Color(0xFFCAC4D0),
    outline = Color(0xFF938F99), outlineVariant = Color(0xFF49454F),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFFE6E0E9), inverseOnSurface = Color(0xFF322F35), inversePrimary = Color(0xFF6750A4),
    surfaceContainerLowest = Color(0xFF0F0D13), surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F26), surfaceContainerHigh = Color(0xFF2B2930), surfaceContainerHighest = Color(0xFF36343B),
)

private fun amoled(base: ColorScheme) = base.copy(
    background = Color.Black, surface = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0B0A0E),
    surfaceContainer = Color(0xFF141218), surfaceContainerHigh = Color(0xFF1D1B20), surfaceContainerHighest = Color(0xFF26242A),
)

/** Material 3 shape scale. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Google Sans Flex (variable) from the bundled asset. Weight is an axis, so one file gives every weight.
 * ROND rounds the letter terminals; it is used on the large expressive styles only.
 */
@Composable
private fun rememberTypography(): Typography {
    val context = LocalContext.current
    return remember(context) {
        val assets = context.assets
        fun family(rounded: Boolean) = FontFamily(
            listOf(400, 500, 600, 700, 800).map { w ->
                Font(
                    path = "fonts/google_sans_flex.ttf", assetManager = assets, weight = FontWeight(w),
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(w), FontVariation.Setting("ROND", if (rounded) 100f else 0f),
                    ),
                )
            },
        )
        val text = family(false)
        val display = family(true)
        fun s(f: FontFamily, size: Int, line: Int, w: Int, track: Float = 0f) =
            TextStyle(fontFamily = f, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w), letterSpacing = track.sp)
        Typography(
            displayLarge = s(display, 57, 64, 700, -0.25f), displayMedium = s(display, 45, 52, 700), displaySmall = s(display, 36, 44, 700),
            headlineLarge = s(display, 32, 40, 700), headlineMedium = s(display, 28, 36, 700), headlineSmall = s(display, 24, 32, 600),
            titleLarge = s(display, 22, 28, 600), titleMedium = s(text, 16, 24, 600, 0.15f), titleSmall = s(text, 14, 20, 600, 0.1f),
            bodyLarge = s(text, 16, 24, 400, 0.5f), bodyMedium = s(text, 14, 20, 400, 0.25f), bodySmall = s(text, 12, 16, 400, 0.4f),
            labelLarge = s(text, 14, 20, 600, 0.1f), labelMedium = s(text, 12, 16, 600, 0.5f), labelSmall = s(text, 11, 16, 600, 0.5f),
        )
    }
}

/** App theme: Material 3 Expressive with Material You dynamic color (Android 12+), light, dark and AMOLED modes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DinduyFrameTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    leftHanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val ctx = LocalContext.current
    val base = when {
        dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> BrandDark
        else -> BrandLight
    }
    val scheme = if (mode == ThemeMode.AMOLED) amoled(base) else base
    CompositionLocalProvider(LocalLeftHanded provides leftHanded, LocalIsDark provides dark) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = rememberTypography(),
            content = content,
        )
    }
}
