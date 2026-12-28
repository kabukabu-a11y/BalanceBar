package com.kabukabu.balancebar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Immutable
data class BalanceAccentColors(
    val leftAccent: Color,
    val leftContainer: Color,
    val onLeftContainer: Color,
    val rightAccent: Color,
    val rightContainer: Color,
    val onRightContainer: Color,
    val centerDot: Color,
    val trackBackground: Color,
    val tickColor: Color,
    val okColor: Color,
    val okContainer: Color,
    val warnColor: Color,
    val warnContainer: Color
)

private val FallbackLightColorScheme = lightColorScheme(
    primary = Color(0xFF0061A4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1E4FF),
    onPrimaryContainer = Color(0xFF001D36),
    secondary = Color(0xFF535F70),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E3F7),
    onSecondaryContainer = Color(0xFF101C2B),
    tertiary = Color(0xFFB3541E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBC9),
    onTertiaryContainer = Color(0xFF341100),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFDFE2EB),
    onSurfaceVariant = Color(0xFF43474E),
    surfaceContainerLow = Color(0xFFF1F4F9),
    surfaceContainer = Color(0xFFECEEF4),
    surfaceContainerHigh = Color(0xFFE6E8EE),
    outline = Color(0xFF73777F),
    outlineVariant = Color(0xFFC3C7CF)
)

private val FallbackDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFFBBC7DB),
    onSecondary = Color(0xFF253140),
    secondaryContainer = Color(0xFF3B4858),
    onSecondaryContainer = Color(0xFFD7E3F7),
    tertiary = Color(0xFFFFB68F),
    onTertiary = Color(0xFF552100),
    tertiaryContainer = Color(0xFF7E3200),
    onTertiaryContainer = Color(0xFFFFDBC9),
    surface = Color(0xFF111418),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF43474E),
    onSurfaceVariant = Color(0xFFC3C7CF),
    surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F),
    outline = Color(0xFF8D9199),
    outlineVariant = Color(0xFF43474E)
)

val LocalBalanceColors = staticCompositionLocalOf {
    BalanceAccentColors(
        leftAccent = Color(0xFF0061A4),
        leftContainer = Color(0xFFD1E4FF),
        onLeftContainer = Color(0xFF001D36),
        rightAccent = Color(0xFFB3541E),
        rightContainer = Color(0xFFFFDBC9),
        onRightContainer = Color(0xFF341100),
        centerDot = Color(0xFF43474E),
        trackBackground = Color(0xFFE2E6EE),
        tickColor = Color(0xFF73777F),
        okColor = Color(0xFF146C2E),
        okContainer = Color(0xFFD7F2DD),
        warnColor = Color(0xFF9A5B00),
        warnContainer = Color(0xFFFFE5B8)
    )
}

@Composable
fun BalanceBarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> FallbackDarkColorScheme
        else -> FallbackLightColorScheme
    }

    val balanceColors = if (darkTheme) {
        BalanceAccentColors(
            leftAccent = colorScheme.primary,
            leftContainer = colorScheme.primaryContainer,
            onLeftContainer = colorScheme.onPrimaryContainer,
            rightAccent = colorScheme.tertiary,
            rightContainer = colorScheme.tertiaryContainer,
            onRightContainer = colorScheme.onTertiaryContainer,
            centerDot = colorScheme.onSurface,
            trackBackground = colorScheme.surfaceContainerHigh,
            tickColor = colorScheme.outline.copy(alpha = 0.65f),
            okColor = Color(0xFF81D996),
            okContainer = Color(0xFF193C23),
            warnColor = Color(0xFFFFC971),
            warnContainer = Color(0xFF473000)
        )
    } else {
        BalanceAccentColors(
            leftAccent = colorScheme.primary,
            leftContainer = colorScheme.primaryContainer,
            onLeftContainer = colorScheme.onPrimaryContainer,
            rightAccent = colorScheme.tertiary,
            rightContainer = colorScheme.tertiaryContainer,
            onRightContainer = colorScheme.onTertiaryContainer,
            centerDot = colorScheme.onSurface,
            trackBackground = colorScheme.surfaceContainerHigh,
            tickColor = colorScheme.outline.copy(alpha = 0.60f),
            okColor = Color(0xFF146C2E),
            okContainer = Color(0xFFD7F2DD),
            warnColor = Color(0xFF9A5B00),
            warnContainer = Color(0xFFFFE5B8)
        )
    }

    CompositionLocalProvider(LocalBalanceColors provides balanceColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
