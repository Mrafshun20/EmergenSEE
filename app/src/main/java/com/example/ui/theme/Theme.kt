package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val MirrorBridgeDarkScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = OnSignalCyan,
    primaryContainer = SignalCyanContainer,
    onPrimaryContainer = SignalCyan,
    secondary = TelemetryAmber,
    onSecondary = OnTelemetryAmber,
    secondaryContainer = TelemetryAmberContainer,
    onSecondaryContainer = TelemetryAmber,
    tertiary = SuccessMint,
    onTertiary = OnSignalCyan,
    background = ObsidianCanvas,
    onBackground = IceWhite,
    surface = CarbonSurface,
    onSurface = IceWhite,
    surfaceVariant = CarbonSurfaceHigh,
    onSurfaceVariant = CoolSlate,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = CarbonSurface,
    surfaceContainer = CarbonSurfaceHigh,
    surfaceContainerHigh = CarbonSurfaceHighest,
    outline = HairlineBorder,
    outlineVariant = MutedSlate,
    error = CriticalCoral,
    onError = OnCriticalCoral,
    errorContainer = CriticalCoralContainer,
    onErrorContainer = CriticalCoral
)

@Composable
fun MirrorBridgeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MirrorBridgeDarkScheme,
        typography = MirrorBridgeTypography,
        content = content
    )
}
