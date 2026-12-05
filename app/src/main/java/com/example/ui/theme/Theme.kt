package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AccentTheme
import com.example.data.prefs.AppSettings
import com.example.data.prefs.ThemeMode

data class LiquidGlassTokens(
    val isDark: Boolean,
    val glassIntensity: Float,
    val reducedMotion: Boolean,
    val cardBackground: Color,
    val cardBorder: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val outgoingBubble: Color,
    val incomingBubble: Color
)

val LocalGlassTokens = staticCompositionLocalOf {
    LiquidGlassTokens(
        isDark = true,
        glassIntensity = 0.72f,
        reducedMotion = false,
        cardBackground = Color(0xCC0F1F40),
        cardBorder = Color(0x38FFFFFF),
        accentPrimary = ElectricBlue,
        accentSecondary = SubtlePurple,
        outgoingBubble = Color(0xFF1D4ED8),
        incomingBubble = Color(0xD913254A)
    )
}

val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun CampusMeshTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit
) {
    val isDark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val (primaryAccent, secondaryAccent) = when (settings.accentTheme) {
        AccentTheme.SAPPHIRE -> ElectricBlue to SubtlePurple
        AccentTheme.CYAN -> SkyCyan to ElectricBlue
        AccentTheme.AMETHYST -> SubtlePurple to SkyCyan
        AccentTheme.EMERALD -> EmeraldRelay to SkyCyan
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = primaryAccent,
            onPrimary = CrispWhite,
            secondary = secondaryAccent,
            onSecondary = CrispWhite,
            tertiary = SkyCyan,
            background = NavyDeep,
            onBackground = CrispWhite,
            surface = NavySurface,
            onSurface = CrispWhite,
            surfaceVariant = NavyElevated,
            onSurfaceVariant = MistGray,
            error = EmergencyRed,
            onError = CrispWhite,
            outline = Color(0x33FFFFFF)
        )
    } else {
        lightColorScheme(
            primary = primaryAccent,
            onPrimary = CrispWhite,
            secondary = secondaryAccent,
            onSecondary = CrispWhite,
            tertiary = SkyCyan,
            background = IceBackground,
            onBackground = NavyTextPrimary,
            surface = IceSurface,
            onSurface = NavyTextPrimary,
            surfaceVariant = IceSurfaceVariant,
            onSurfaceVariant = NavyTextSecondary,
            error = EmergencyRed,
            onError = CrispWhite,
            outline = Color(0x331D4ED8)
        )
    }

    val alphaFactor = (0.45f + settings.glassIntensity * 0.45f).coerceIn(0.45f, 0.92f)
    val tokens = if (isDark) {
        LiquidGlassTokens(
            isDark = true,
            glassIntensity = settings.glassIntensity,
            reducedMotion = settings.reducedMotion,
            cardBackground = NavyElevated.copy(alpha = alphaFactor),
            cardBorder = Color.White.copy(alpha = 0.14f + settings.glassIntensity * 0.12f),
            accentPrimary = primaryAccent,
            accentSecondary = secondaryAccent,
            outgoingBubble = primaryAccent.copy(alpha = 0.88f),
            incomingBubble = NavyElevated.copy(alpha = 0.88f)
        )
    } else {
        LiquidGlassTokens(
            isDark = false,
            glassIntensity = settings.glassIntensity,
            reducedMotion = settings.reducedMotion,
            cardBackground = Color.White.copy(alpha = alphaFactor),
            cardBorder = primaryAccent.copy(alpha = 0.18f),
            accentPrimary = primaryAccent,
            accentSecondary = secondaryAccent,
            outgoingBubble = primaryAccent,
            incomingBubble = Color.White.copy(alpha = 0.94f)
        )
    }

    val isUrdu = settings.languageCode == "ur"
    val layoutDirection = if (isUrdu) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalGlassTokens provides tokens,
        LocalLayoutDirection provides layoutDirection
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = campusMeshTypography(isUrdu),
            shapes = AppShapes,
            content = content
        )
    }
}
