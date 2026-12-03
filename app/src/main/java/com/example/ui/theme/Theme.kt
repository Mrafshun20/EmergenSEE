package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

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

private val MirrorBridgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MirrorBridgeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MirrorBridgeDarkScheme,
        typography = MirrorBridgeTypography,
        shapes = MirrorBridgeShapes,
        content = content
    )
}
