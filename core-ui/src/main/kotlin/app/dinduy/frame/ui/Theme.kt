package app.dinduy.frame.ui

import android.os.Build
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

// Clipa palette (blue-slate seed 415f91). Used when dynamic color is off or unavailable, and always in the editor.
private val BrandLight = lightColorScheme(
    primary = Color(0xFF415F91), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF284777),
    secondary = Color(0xFF565F71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF3E4759),
    tertiary = Color(0xFF705575), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFAD8FD), onTertiaryContainer = Color(0xFF573E5C),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474E),
    outline = Color(0xFF74777F), outlineVariant = Color(0xFFC4C6D0),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF93000A),
    inverseSurface = Color(0xFF2E3036), inverseOnSurface = Color(0xFFF0F0F7), inversePrimary = Color(0xFFAAC7FF),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF3F3FA),
    surfaceContainer = Color(0xFFEDEDF4), surfaceContainerHigh = Color(0xFFE7E8EE), surfaceContainerHighest = Color(0xFFE2E2E9),
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFFAAC7FF), onPrimary = Color(0xFF0A305F),
    primaryContainer = Color(0xFF284777), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFBEC6DC), onSecondary = Color(0xFF283141),
    secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFDDBCE0), onTertiary = Color(0xFF3F2844),
    tertiaryContainer = Color(0xFF573E5C), onTertiaryContainer = Color(0xFFFAD8FD),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474E), onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474E),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE2E2E9), inverseOnSurface = Color(0xFF2E3036), inversePrimary = Color(0xFF415F91),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024), surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
)

/** The one color every video editor needs: a "keyframe yellow" for Motion point diamonds, readable on the dark editor. */
val KeyframeYellow = Color(0xFFFFD54F)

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
internal fun rememberTypography(): Typography {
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

/** App theme: Material 3 (expressive look, spring motion from FrameMotion) with Material You dynamic color (Android 12+), light, dark and AMOLED modes. */
@Composable
fun DinduyFrameTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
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
        MaterialTheme(
            colorScheme = scheme,
            shapes = AppShapes,
            typography = rememberTypography(),
            content = content,
        )
    }
}

/**
 * The editor is always dark, like Clipa and CapCut: footage looks right on a dark surround whatever the app theme is.
 * Wrap the editor in this; everything inside (sheets, sliders, dialogs) picks up the dark Clipa scheme.
 */
@Composable
fun ClipaEditorTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIsDark provides true) {
        MaterialTheme(
            colorScheme = BrandDark,
            shapes = AppShapes,
            typography = rememberTypography(),
            content = content,
        )
    }
}
