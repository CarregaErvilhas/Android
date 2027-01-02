package com.ocarroeletrico.uikit

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** System, light or dark, as the three-state switch in the profile sheet. */
enum class ThemeChoice { System, Light, Dark }

/** Per-app visual palette so each app can carry its own colour identity while sharing [BrandTheme]. */
enum class AppThemePalette { Default, Carro }

/** One site's accent: the mascot colour and a darker (light theme) or lighter (dark theme) ink for text. */
data class SiteAccent(val colour: Color, val inkLight: Color, val inkDark: Color)

/**
 * The group's site colours from `brand/group.json` (and the mockup). Text and controls use [SiteAccent.inkLight]
 * or [SiteAccent.inkDark] whenever the raw colour does not reach 4.5:1.
 */
object BrandPalette {
    val carro = SiteAccent(Color(0xFFFF6B4A), Color(0xFF9A3412), Color(0xFFFF947A))
    val lince = SiteAccent(Color(0xFF6D28D9), Color(0xFF5B21B6), Color(0xFFC4B5FD))
    val renovaveis = SiteAccent(Color(0xFF4D7C0F), Color(0xFF3F6212), Color(0xFFA3E635))
    val ohmigo = SiteAccent(Color(0xFF22C55E), Color(0xFF166534), Color(0xFF4ADE80))
    val voltaria = SiteAccent(Color(0xFF2F5BD0), Color(0xFF2448A8), Color(0xFF8EAAFF))
    val ceme = SiteAccent(Color(0xFFDB2777), Color(0xFFBE185D), Color(0xFFF472B6))
    val nap = SiteAccent(Color(0xFF0284C7), Color(0xFF0369A1), Color(0xFF38BDF8))
    val oop = SiteAccent(Color(0xFFF2B33D), Color(0xFF92400E), Color(0xFFFCD34D))
    val cabosolto = SiteAccent(Color(0xFF0F5C59), Color(0xFF0F5C59), Color(0xFF5EEAD4))
    val ampere = SiteAccent(Color(0xFF8B5CF6), Color(0xFF6D28D9), Color(0xFFC4B5FD))
    val bolt = Color(0xFFFACC15)
}

/** Colours that are not Material roles: the neutral surfaces of the group and the site accents. */
data class BrandColors(
    val appBackground: Color,
    val card: Color,
    val subtle: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkSoft: Color,
    val line: Color,
    val highContrast: Boolean,
    val dark: Boolean,
) {
    /** Text colour for a site accent, readable in this theme. */
    fun ink(accent: SiteAccent): Color = if (highContrast) (if (dark) Color.White else Color.Black) else if (dark) accent.inkDark else accent.inkLight

    /** Container tint of an accent: a light wash that keeps the ink readable. */
    fun wash(accent: SiteAccent): Color = if (dark) accent.colour.copy(alpha = 0.18f) else accent.colour.copy(alpha = 0.14f)
}

val LocalBrandColors = staticCompositionLocalOf {
    BrandColors(
        appBackground = Color(0xFFF6F8FB), card = Color.White, subtle = Color(0xFFEDF1F7), ink = Color(0xFF0F172A),
        inkMuted = Color(0xFF475569), inkSoft = Color(0xFF64748B), line = Color(0xFFDBE2EC), highContrast = false, dark = false,
    )
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFFC2410C), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4D9), onPrimaryContainer = Color(0xFF3B0E00),
    secondary = Color(0xFF475569), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0), onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF6F8FB), onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEDF1F7), onSurfaceVariant = Color(0xFF475569),
    surfaceTint = Color(0xFFC2410C),
    surfaceBright = Color.White, surfaceDim = Color(0xFFE2E8F0),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAFC), surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE9EEF5), surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFF64748B), outlineVariant = Color(0xFFDBE2EC),
    error = Color(0xFFB91C1C), onError = Color.White, errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF450A0A),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFF947A), onPrimary = Color(0xFF3B0E00),
    primaryContainer = Color(0xFF7C2D12), onPrimaryContainer = Color(0xFFFFE4D9),
    secondary = Color(0xFFCBD5E1), onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B), onSecondaryContainer = Color(0xFFF1F5F9),
    background = Color(0xFF0D1321), onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF162033), onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B), onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceTint = Color(0xFFFF947A),
    surfaceBright = Color(0xFF263449), surfaceDim = Color(0xFF0D1321),
    surfaceContainerLowest = Color(0xFF090E1A), surfaceContainerLow = Color(0xFF111827), surfaceContainer = Color(0xFF162033),
    surfaceContainerHigh = Color(0xFF1E293B), surfaceContainerHighest = Color(0xFF283548),
    outline = Color(0xFF94A3B8), outlineVariant = Color(0xFF283548),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

// Mega App (O Carro Elétrico · Lince): Ameixa & Mel palette.
private val CarroLightScheme = lightColorScheme(
    primary = Color(0xFF6D28D9), onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE), onPrimaryContainer = Color(0xFF2E1065),
    secondary = Color(0xFFB45309), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7), onSecondaryContainer = Color(0xFF451A03),
    tertiary = Color(0xFFF59E0B), onTertiary = Color(0xFF211338),
    tertiaryContainer = Color(0xFFFEF3C7), onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFFAF6FF), onBackground = Color(0xFF211338),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF211338),
    surfaceVariant = Color(0xFFF0E8FC), onSurfaceVariant = Color(0xFF5B487A),
    surfaceTint = Color(0xFF6D28D9),
    surfaceBright = Color.White, surfaceDim = Color(0xFFE6DCF6),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFDFBFF), surfaceContainer = Color(0xFFF5EEFF),
    surfaceContainerHigh = Color(0xFFEEE5FA), surfaceContainerHighest = Color(0xFFE5D9F8),
    outline = Color(0xFF7B679E), outlineVariant = Color(0xFFE4D7F5),
    error = Color(0xFFB91C1C), onError = Color.White, errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF450A0A),
)

private val CarroDarkScheme = darkColorScheme(
    primary = Color(0xFFF59E0B), onPrimary = Color(0xFF1E1033),
    primaryContainer = Color(0xFF4C1D95), onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = Color(0xFFC4B5FD), onSecondary = Color(0xFF211338),
    secondaryContainer = Color(0xFF2E1B52), onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = Color(0xFFFBBF24), onTertiary = Color(0xFF211338),
    tertiaryContainer = Color(0xFF5B21B6), onTertiaryContainer = Color(0xFFFEF3C7),
    background = Color(0xFF150C26), onBackground = Color(0xFFF5F0FF),
    surface = Color(0xFF1F1336), onSurface = Color(0xFFF5F0FF),
    surfaceVariant = Color(0xFF2A1B47), onSurfaceVariant = Color(0xFFCFC2E8),
    surfaceTint = Color(0xFFC4B5FD),
    surfaceBright = Color(0xFF342256), surfaceDim = Color(0xFF150C26),
    surfaceContainerLowest = Color(0xFF0E071B), surfaceContainerLow = Color(0xFF1A0F2E), surfaceContainer = Color(0xFF1F1336),
    surfaceContainerHigh = Color(0xFF2A1B47), surfaceContainerHighest = Color(0xFF362459),
    outline = Color(0xFFA794C8), outlineVariant = Color(0xFF3A285E),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

// High contrast: pure black or pure white surfaces, full-contrast text and stronger outlines. Colour
// is never the only signal in the UI, so raising contrast cannot hide a state.
private val LightHighContrast = lightColorScheme(
    primary = Color(0xFF7A2A00), onPrimary = Color.White,
    primaryContainer = Color.White, onPrimaryContainer = Color.Black,
    secondary = Color.Black, onSecondary = Color.White,
    secondaryContainer = Color.White, onSecondaryContainer = Color.Black,
    background = Color.White, onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color.White, onSurfaceVariant = Color.Black,
    surfaceTint = Color.Black,
    surfaceBright = Color.White, surfaceDim = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    outline = Color.Black, outlineVariant = Color.Black,
    error = Color(0xFF8B0000), onError = Color.White, errorContainer = Color.White, onErrorContainer = Color.Black,
)

private val DarkHighContrast = darkColorScheme(
    primary = Color(0xFFFFD7C2), onPrimary = Color.Black,
    primaryContainer = Color.Black, onPrimaryContainer = Color.White,
    secondary = Color.White, onSecondary = Color.Black,
    secondaryContainer = Color.Black, onSecondaryContainer = Color.White,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceVariant = Color.Black, onSurfaceVariant = Color.White,
    surfaceTint = Color.White,
    surfaceBright = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color.Black, surfaceContainer = Color.Black,
    surfaceContainerHigh = Color.Black, surfaceContainerHighest = Color.Black,
    outline = Color.White, outlineVariant = Color.White,
    error = Color(0xFFFFB4AB), onError = Color.Black, errorContainer = Color.Black, onErrorContainer = Color.White,
)

@OptIn(ExperimentalTextApi::class)
private val Nunito = FontFamily(listOf(500, 600, 800).map {
    Font(R.font.nunito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private val BrandTypography = Typography().run {
    fun TextStyle.n(w: Int) = copy(fontFamily = Nunito, fontWeight = FontWeight(w), letterSpacing = 0.sp)
    copy(
        displaySmall = displaySmall.n(800), headlineLarge = headlineLarge.n(800), headlineMedium = headlineMedium.n(800),
        headlineSmall = headlineSmall.n(800), titleLarge = titleLarge.n(800), titleMedium = titleMedium.n(800),
        titleSmall = titleSmall.n(800),
        // Nunito is thin at 400, and light text on dark looks thinner still.
        bodyLarge = bodyLarge.n(500), bodyMedium = bodyMedium.n(500), bodySmall = bodySmall.n(500),
        labelLarge = labelLarge.n(800), labelMedium = labelMedium.n(600), labelSmall = labelSmall.n(600),
    )
}

private val BrandShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

/** Syncs Android's per-app night mode (API 31+) so system sheets, dialogs and window frames match [choice]. */
fun applyThemeMode(context: Context, choice: ThemeChoice) {
    if (Build.VERSION.SDK_INT >= 31) {
        val mode = when (choice) {
            ThemeChoice.System -> UiModeManager.MODE_NIGHT_AUTO
            ThemeChoice.Light -> UiModeManager.MODE_NIGHT_NO
            ThemeChoice.Dark -> UiModeManager.MODE_NIGHT_YES
        }
        context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(mode)
    }
}

/** The group's theme: system/light/dark, high contrast option, Nunito, and per-app [palette]. */
@Composable
fun BrandTheme(
    theme: ThemeChoice = ThemeChoice.System,
    highContrast: Boolean = false,
    palette: AppThemePalette = AppThemePalette.Default,
    content: @Composable () -> Unit,
) {
    val dark = when (theme) {
        ThemeChoice.System -> isSystemInDarkTheme()
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
    }
    val targetScheme = when {
        highContrast && dark -> DarkHighContrast
        highContrast -> LightHighContrast
        palette == AppThemePalette.Carro && dark -> CarroDarkScheme
        palette == AppThemePalette.Carro -> CarroLightScheme
        dark -> DarkScheme
        else -> LightScheme
    }
    val targetBrand = if (highContrast) {
        BrandColors(
            appBackground = if (dark) Color.Black else Color.White, card = if (dark) Color.Black else Color.White,
            subtle = if (dark) Color.Black else Color.White, ink = if (dark) Color.White else Color.Black,
            inkMuted = if (dark) Color.White else Color.Black, inkSoft = if (dark) Color.White else Color.Black,
            line = if (dark) Color.White else Color.Black, highContrast = true, dark = dark,
        )
    } else if (palette == AppThemePalette.Carro && dark) {
        BrandColors(Color(0xFF150C26), Color(0xFF1F1336), Color(0xFF2A1B47), Color(0xFFF5F0FF), Color(0xFFCFC2E8), Color(0xFFA794C8), Color(0xFF3A285E), false, true)
    } else if (palette == AppThemePalette.Carro) {
        BrandColors(Color(0xFFFAF6FF), Color.White, Color(0xFFF0E8FC), Color(0xFF211338), Color(0xFF5B487A), Color(0xFF6D598E), Color(0xFFE4D7F5), false, false)
    } else if (dark) {
        BrandColors(Color(0xFF0D1321), Color(0xFF162033), Color(0xFF1E293B), Color(0xFFF1F5F9), Color(0xFFCBD5E1), Color(0xFF94A3B8), Color(0xFF283548), false, true)
    } else {
        BrandColors(Color(0xFFF6F8FB), Color.White, Color(0xFFEDF1F7), Color(0xFF0F172A), Color(0xFF475569), Color(0xFF64748B), Color(0xFFDBE2EC), false, false)
    }
    val anim = tween<Color>(durationMillis = 220)
    val appBg by animateColorAsState(targetBrand.appBackground, anim, label = "appBg")
    val cardBg by animateColorAsState(targetBrand.card, anim, label = "cardBg")
    val subtleBg by animateColorAsState(targetBrand.subtle, anim, label = "subtleBg")
    val ink by animateColorAsState(targetBrand.ink, anim, label = "ink")
    val inkMuted by animateColorAsState(targetBrand.inkMuted, anim, label = "inkMuted")
    val inkSoft by animateColorAsState(targetBrand.inkSoft, anim, label = "inkSoft")
    val line by animateColorAsState(targetBrand.line, anim, label = "line")
    val brand = targetBrand.copy(
        appBackground = appBg,
        card = cardBg,
        subtle = subtleBg,
        ink = ink,
        inkMuted = inkMuted,
        inkSoft = inkSoft,
        line = line,
    )
    val scheme = animateThemeScheme(targetScheme, anim)
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, dark, targetBrand.appBackground) {
            val activity = findHostActivity(view.context)
            if (activity is ComponentActivity) {
                val style = if (dark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            var pending: Runnable? = null
            if (activity != null) {
                // Keep the native window background aligned with the active theme so no black
                // flash appears behind sheets or configuration transitions.
                activity.window.setBackgroundDrawable(ColorDrawable(targetBrand.appBackground.toArgb()))
                val decorView = activity.window.decorView
                val applyBars = Runnable {
                    val controller = WindowCompat.getInsetsController(activity.window, decorView)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                applyBars.run()
                decorView.post(applyBars)
                pending = applyBars
            }
            onDispose {
                if (activity != null && pending != null) {
                    activity.window.decorView.removeCallbacks(pending)
                }
            }
        }
    }
    CompositionLocalProvider(LocalBrandColors provides brand) {
        MaterialTheme(colorScheme = scheme, typography = BrandTypography, shapes = BrandShapes, content = content)
    }
}

@Composable
private fun animateThemeScheme(target: ColorScheme, spec: androidx.compose.animation.core.TweenSpec<Color>): ColorScheme {
    val background by animateColorAsState(target.background, spec, label = "schemeBg")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "schemeOnBg")
    val surface by animateColorAsState(target.surface, spec, label = "schemeSurface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "schemeOnSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "schemeSurfaceVar")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "schemeOnSurfaceVar")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "schemeContLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "schemeContLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "schemeCont")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "schemeContHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "schemeContHighest")
    val outline by animateColorAsState(target.outline, spec, label = "schemeOutline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "schemeOutlineVar")
    return target.copy(
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant,
    )
}

private fun findHostActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
