package org.librehu.service.ui

import android.content.Context
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.service.R

/*
 * The service's look: a page of Android's own Settings in the Material 3 Expressive style, sized for a car (rows of
 * 88 dp, body text at 24 sp, nothing under 20 sp).
 * Wallpaper colours (Material You) on Android 12 and later, a blue seed scheme below (stock Android 9 and LineageOS
 * 16 / 17); dark with the headlights (night mode of Android, or LibreHU Launcher's theme). Google Sans Flex (SIL OFL
 * 1.1, third_party/GoogleSansFlex-OFL.txt).
 */

/** Colours the screens read directly ([CarColors]): derived from the Material scheme of the moment. */
data class CarPalette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val textDim: Color,
) {
    companion object {
        /** Before the first composition: the seed scheme. */
        fun of(
            dark: Boolean,
            @Suppress("UNUSED_PARAMETER") accent: Color? = null,
        ): CarPalette = from(if (dark) SeedDark else SeedLight, dark)

        fun from(
            s: ColorScheme,
            dark: Boolean,
        ) = CarPalette(
            dark = dark,
            background = s.surfaceContainer,
            surface = s.surfaceContainerHigh,
            surfaceHigh = s.surfaceContainerHighest,
            accent = s.primary,
            onAccent = s.onPrimary,
            text = s.onSurface,
            textDim = s.onSurfaceVariant,
        )
    }
}

/** Car UI colours; snapshot state so the screens recompose when the theme changes (headlights). */
object CarColors {
    var palette: CarPalette by mutableStateOf(CarPalette.of(true))

    val Background: Color get() = palette.background
    val Surface: Color get() = palette.surface
    val SurfaceHigh: Color get() = palette.surfaceHigh
    val Accent: Color get() = palette.accent
    val OnAccent: Color get() = palette.onAccent
    val Text: Color get() = palette.text
    val TextDim: Color get() = palette.textDim
}

internal val SeedDark =
    darkColorScheme(
        primary = Color(0xFF94CDF7),
        onPrimary = Color(0xFF00344F),
        primaryContainer = Color(0xFF004C70),
        onPrimaryContainer = Color(0xFFCAE6FF),
        secondary = Color(0xFFB6C9D8),
        onSecondary = Color(0xFF21323E),
        secondaryContainer = Color(0xFF374955),
        onSecondaryContainer = Color(0xFFD2E5F5),
        tertiary = Color(0xFFE9BF8F),
        onTertiary = Color(0xFF442B07),
        tertiaryContainer = Color(0xFF5E411B),
        onTertiaryContainer = Color(0xFFFFDDB8),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0F1417),
        onBackground = Color(0xFFDFE3E7),
        surface = Color(0xFF0F1417),
        onSurface = Color(0xFFDFE3E7),
        surfaceVariant = Color(0xFF41484D),
        onSurfaceVariant = Color(0xFFC1C7CE),
        outline = Color(0xFF8B9198),
        outlineVariant = Color(0xFF41484D),
        inverseSurface = Color(0xFFDFE3E7),
        inverseOnSurface = Color(0xFF2C3134),
        inversePrimary = Color(0xFF2A6A92),
        surfaceDim = Color(0xFF0F1417),
        surfaceBright = Color(0xFF353A3D),
        surfaceContainerLowest = Color(0xFF0A0F12),
        surfaceContainerLow = Color(0xFF171C20),
        surfaceContainer = Color(0xFF1B2024),
        surfaceContainerHigh = Color(0xFF262B2E),
        surfaceContainerHighest = Color(0xFF303539),
    )

internal val SeedLight =
    lightColorScheme(
        primary = Color(0xFF2A6A92),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCAE6FF),
        onPrimaryContainer = Color(0xFF001E30),
        secondary = Color(0xFF4F6170),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD2E5F5),
        onSecondaryContainer = Color(0xFF0B1D29),
        tertiary = Color(0xFF775A2F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDDB8),
        onTertiaryContainer = Color(0xFF2A1800),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        background = Color(0xFFF6FAFE),
        onBackground = Color(0xFF171C20),
        surface = Color(0xFFF6FAFE),
        onSurface = Color(0xFF171C20),
        surfaceVariant = Color(0xFFDDE3EA),
        onSurfaceVariant = Color(0xFF41484D),
        outline = Color(0xFF71787E),
        outlineVariant = Color(0xFFC1C7CE),
        inverseSurface = Color(0xFF2C3134),
        inverseOnSurface = Color(0xFFEDF1F5),
        inversePrimary = Color(0xFF94CDF7),
        surfaceDim = Color(0xFFD6DADF),
        surfaceBright = Color(0xFFF6FAFE),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F4F8),
        surfaceContainer = Color(0xFFEAEEF2),
        surfaceContainerHigh = Color(0xFFE4E9ED),
        surfaceContainerHighest = Color(0xFFDFE3E7),
    )

private fun sans(w: Int) = Font(R.font.google_sans_flex, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

internal val GoogleSans = FontFamily(sans(400), sans(500), sans(600), sans(700))

private fun style(
    size: Int,
    line: Int,
    weight: Int = 400,
) = TextStyle(fontFamily = GoogleSans, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))

/** The Material type scale, enlarged for a car screen seen from the driver's seat (body 24 sp, nothing under 20 sp). */
internal val CarTypography =
    Typography(
        displayLarge = style(72, 80),
        displayMedium = style(60, 68),
        displaySmall = style(52, 60),
        headlineLarge = style(44, 52),
        headlineMedium = style(36, 44),
        headlineSmall = style(30, 38),
        titleLarge = style(28, 36, 500),
        titleMedium = style(26, 32, 500),
        titleSmall = style(24, 30, 500),
        bodyLarge = style(24, 32),
        bodyMedium = style(22, 30),
        bodySmall = style(20, 28),
        labelLarge = style(22, 28, 500),
        labelMedium = style(20, 26, 500),
        labelSmall = style(20, 26, 500),
        // M3E emphasized styles at the same car sizes (titles, key actions), weight one step up.
        displayLargeEmphasized = style(72, 80, 500),
        displayMediumEmphasized = style(60, 68, 500),
        displaySmallEmphasized = style(52, 60, 500),
        headlineLargeEmphasized = style(44, 52, 500),
        headlineMediumEmphasized = style(36, 44, 500),
        headlineSmallEmphasized = style(30, 38, 500),
        titleLargeEmphasized = style(28, 36, 700),
        titleMediumEmphasized = style(26, 32, 700),
        titleSmallEmphasized = style(24, 30, 700),
        bodyLargeEmphasized = style(24, 32, 500),
        bodyMediumEmphasized = style(22, 30, 500),
        bodySmallEmphasized = style(20, 28, 500),
        labelLargeEmphasized = style(22, 28, 700),
        labelMediumEmphasized = style(20, 26, 700),
        labelSmallEmphasized = style(20, 26, 700),
    )

/** Light / dark from [ThemeFollower] (headlights → night mode, or the launcher's theme). */
object CarThemeState {
    var dark: Boolean by mutableStateOf(true)

    /** Accent chosen in LibreHU Launcher (ARGB), 0 without the launcher: then the wallpaper's or the seed colours. */
    var accent: Int by mutableStateOf(0)
}

/**
 * Colours for [dark] and the launcher's [accent] (ARGB, 0 = none): the launcher's colour on every role
 * ([accentScheme]), else the wallpaper's where the system has them (Android 12+: crDroid, LineageOS 19+), else the
 * seed scheme (Android 9 to 11). The accent wins over the wallpaper: the user chose it for all LibreHU apps.
 */
internal fun appScheme(
    context: Context,
    dark: Boolean,
    accent: Int,
    preview: Boolean = false,
): ColorScheme {
    val seed = if (dark) SeedDark else SeedLight
    return when {
        accent != 0 -> accentScheme(seed, Color(accent), dark)
        Build.VERSION.SDK_INT >= 31 && !preview -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> seed
    }
}

@Composable
fun CarTheme(content: @Composable () -> Unit) {
    val scheme = rememberCarScheme(CarThemeState.dark, CarThemeState.accent)
    val dark = CarThemeState.dark
    val palette = remember(scheme, dark) { CarPalette.from(scheme, dark) }
    SideEffect { if (CarColors.palette != palette) CarColors.palette = palette }
    CarMaterial(scheme, content)
}

/**
 * The app draws behind Android's bars (edge to edge: Android 15 imposes it, the older ones then look the same) and the
 * bars' icons follow the theme. The screens keep their content clear of them (`safeDrawingPadding`).
 */
@Composable
internal fun SystemBars(activity: ComponentActivity) {
    val dark = CarThemeState.dark
    LaunchedEffect(activity, dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}

@Composable
internal fun rememberCarScheme(
    dark: Boolean,
    accent: Int,
): ColorScheme {
    val context = LocalContext.current
    val preview = LocalInspectionMode.current
    return remember(dark, preview, accent) { appScheme(context, dark, accent, preview) }
}

/** The Material 3 Expressive theme of the app and of its panels over the other apps. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CarMaterial(
    scheme: ColorScheme,
    content: @Composable () -> Unit,
) = MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = CarTypography) { CarTouchTargets(content) }

/**
 * Touch areas of 76 dp (car) around components that keep their Material size. Two settings are needed: material3
 * only keeps the place free around a smaller component, Compose itself decides how far a touch still reaches it (48 dp
 * by default: a touch in the rest of that place was lost). Given by the theme ([CarMaterial]).
 */
@Composable
private fun CarTouchTargets(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides CAR_TOUCH) { WindowTouch(content) }

/** The touch areas of the theme in a window of its own: a dialog sets Android's 48 dp back for what it holds. */
@Composable
internal fun WindowTouch(content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    val car =
        remember(base) {
            object : ViewConfiguration by base {
                override val minimumTouchTargetSize = DpSize(CAR_TOUCH, CAR_TOUCH)
            }
        }
    CompositionLocalProvider(LocalViewConfiguration provides car, content = content)
}

internal val CAR_TOUCH = 76.dp
