package com.example.floodgate.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/** Light theme only. Roles resolve to the FloodGate palette in Color.kt. */
private val FloodGateColorScheme = lightColorScheme(
    primary = FloodGatePrimaryStrong,
    onPrimary = FloodGateNeutral0,
    primaryContainer = FloodGatePrimarySoft,
    onPrimaryContainer = FloodGatePrimaryStrong,
    secondary = FloodGatePrimary,
    onSecondary = FloodGateNeutral0,
    secondaryContainer = FloodGatePrimarySoft,
    onSecondaryContainer = FloodGatePrimaryStrong,
    background = FloodGateNeutral50,
    onBackground = FloodGateNeutral900,
    surface = FloodGateNeutral0,
    onSurface = FloodGateNeutral900,
    surfaceVariant = FloodGateNeutral100Ramp,
    onSurfaceVariant = FloodGateNeutral600,
    surfaceTint = FloodGateNeutral0,
    outline = FloodGateNeutral450,
    outlineVariant = FloodGateNeutral200,
    error = FloodGateDanger,
    onError = FloodGateNeutral0,
    errorContainer = FloodGateDangerSoft,
    onErrorContainer = FloodGateDangerStrong
)

private val FloodGateShapes = Shapes(
    extraSmall = RoundedCornerShape(FloodGateRadius.Chip),
    small = RoundedCornerShape(FloodGateRadius.Input),
    medium = RoundedCornerShape(FloodGateRadius.Card),
    large = RoundedCornerShape(FloodGateRadius.Sheet),
    extraLarge = RoundedCornerShape(FloodGateRadius.Sheet)
)

@Composable
fun FloodGateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FloodGateColorScheme,
        typography = Typography,
        shapes = FloodGateShapes,
        content = content
    )
}
