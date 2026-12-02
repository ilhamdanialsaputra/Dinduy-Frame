package app.dinduy.frame.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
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

// Palet "Dinduy Electric": indigo-violet vivid (seed hue 300) dengan tertiary magenta. Dibuat dengan peta tone Material 3
// (primary T40/T80, container T90/T30, surface netral T98/T6) supaya kontras tetap aman. Dipakai saat warna dinamis mati,
// dan selalu di editor.
private val BrandLight = lightColorScheme(
    primary = Color(0xFF4B4DCF), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6DEFE), onPrimaryContainer = Color(0xFF011257),
    secondary = Color(0xFF6D567A), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2DAFF), onSecondaryContainer = Color(0xFF261333),
    tertiary = Color(0xFFB02064), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD9E4), onTertiaryContainer = Color(0xFF3E001E),
    error = Color(0xFFBE0131), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDDAD8), onErrorContainer = Color(0xFF400004),
    background = Color(0xFFFAF8FE), onBackground = Color(0xFF1C1B20),
    surface = Color(0xFFFAF8FE), onSurface = Color(0xFF1C1B20),
    surfaceVariant = Color(0xFFE4E0F1), onSurfaceVariant = Color(0xFF484553),
    outline = Color(0xFF797584), outlineVariant = Color(0xFFC8C4D5),
    inverseSurface = Color(0xFF313035), inverseOnSurface = Color(0xFFF2F0F7),
    inversePrimary = Color(0xFFCBBEFF), surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F2FA), surfaceContainer = Color(0xFFEFEDF4),
    surfaceContainerHigh = Color(0xFFE9E7EF), surfaceContainerHighest = Color(0xFFE3E1E9),
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFFCBBEFF), onPrimary = Color(0xFF032289),
    primaryContainer = Color(0xFF2536B3), onPrimaryContainer = Color(0xFFE6DEFE),
    secondary = Color(0xFFD8BDE6), onSecondary = Color(0xFF3D2849),
    secondaryContainer = Color(0xFF543E61), onSecondaryContainer = Color(0xFFF2DAFF),
    tertiary = Color(0xFFFFB0CA), onTertiary = Color(0xFF640134),
    tertiaryContainer = Color(0xFF8D014B), onTertiaryContainer = Color(0xFFFFD9E4),
    error = Color(0xFFFFB3B0), onError = Color(0xFF670116),
    errorContainer = Color(0xFF920123), onErrorContainer = Color(0xFFFDDAD8),
    background = Color(0xFF141218), onBackground = Color(0xFFE3E1E9),
    surface = Color(0xFF141218), onSurface = Color(0xFFE3E1E9),
    surfaceVariant = Color(0xFF484553), onSurfaceVariant = Color(0xFFC8C4D5),
    outline = Color(0xFF928F9E), outlineVariant = Color(0xFF484553),
    inverseSurface = Color(0xFFE3E1E9), inverseOnSurface = Color(0xFF313035),
    inversePrimary = Color(0xFF4B4DCF), surfaceContainerLowest = Color(0xFF0F0D14),
    surfaceContainerLow = Color(0xFF1C1B20), surfaceContainer = Color(0xFF201F24),
    surfaceContainerHigh = Color(0xFF2A292F), surfaceContainerHighest = Color(0xFF35343A),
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
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(32.dp),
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
            listOf(400, 600, 700).map { w ->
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ClipaEditorTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIsDark provides true) {
        MaterialExpressiveTheme(
            colorScheme = BrandDark,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = rememberTypography(),
            content = content,
        )
    }
}
