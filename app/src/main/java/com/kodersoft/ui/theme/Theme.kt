package com.kodersoft.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TacticalDarkColorScheme = darkColorScheme(
    primary = TacticalCyan,
    onPrimary = TacticalOnCyan,
    primaryContainer = TacticalCyanContainer,
    onPrimaryContainer = TacticalCyan,
    secondary = SignalStrongGreen,
    onSecondary = TacticalObsidian,
    secondaryContainer = SignalStrongContainer,
    onSecondaryContainer = SignalStrongGreen,
    tertiary = SignalModerateYellow,
    onTertiary = TacticalObsidian,
    tertiaryContainer = SignalModerateContainer,
    onTertiaryContainer = SignalModerateYellow,
    error = SignalWeakRed,
    onError = TacticalInk,
    errorContainer = SignalWeakContainer,
    onErrorContainer = SignalWeakRed,
    background = TacticalObsidian,
    onBackground = TacticalInk,
    surface = TacticalSurface,
    onSurface = TacticalInk,
    surfaceVariant = TacticalSurfaceElevated,
    onSurfaceVariant = TacticalInkSecondary,
    surfaceContainerLowest = TacticalObsidian,
    surfaceContainerLow = TacticalSurface,
    surfaceContainer = TacticalSurfaceElevated,
    surfaceContainerHigh = TacticalSurfaceBright,
    outline = TacticalBorder,
    outlineVariant = TacticalBorderBright
)

val TacticalShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun SignalArTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TacticalDarkColorScheme,
        typography = SignalArTypography,
        shapes = TacticalShapes,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    SignalArTheme(content = content)
}
