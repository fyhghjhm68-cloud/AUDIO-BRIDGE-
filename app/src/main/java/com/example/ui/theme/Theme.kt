package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val AudioBridgeDarkColorScheme =
    darkColorScheme(
        primary = ElectricCyan,
        onPrimary = OnElectricCyan,
        primaryContainer = ElectricCyanContainer,
        onPrimaryContainer = ElectricCyan,
        secondary = WarmAmber,
        onSecondary = OnWarmAmber,
        secondaryContainer = WarmAmberContainer,
        onSecondaryContainer = WarmAmber,
        tertiary = SignalEmerald,
        onTertiary = OnElectricCyan,
        tertiaryContainer = SignalEmeraldContainer,
        onTertiaryContainer = SignalEmerald,
        error = AlertCoral,
        onError = InkPrimary,
        errorContainer = AlertCoralContainer,
        onErrorContainer = AlertCoral,
        background = ObsidianBg,
        onBackground = InkPrimary,
        surface = ConsoleSurface,
        onSurface = InkPrimary,
        surfaceVariant = ConsoleSurfaceElevated,
        onSurfaceVariant = InkSecondary,
        surfaceContainerLowest = ObsidianBg,
        surfaceContainerLow = ConsoleSurface,
        surfaceContainer = ConsoleSurfaceElevated,
        surfaceContainerHigh = ConsoleSurfaceHigh,
        outline = ConsoleOutline,
        outlineVariant = ConsoleOutline.copy(alpha = 0.6f),
    )

@Composable
fun AudioBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AudioBridgeDarkColorScheme,
        typography = AudioBridgeTypography,
        content = content,
    )
}
