package com.example.floodgate.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Material roles from the FloodGate palette, so stock components (dialogs, switches, fields) follow the theme. */
private fun schemeOf(p: FloodGatePalette) = (if (p.isDark) darkColorScheme() else lightColorScheme()).copy(
    primary = p.primaryStrong,
    onPrimary = p.neutral0,
    primaryContainer = p.primarySoft,
    onPrimaryContainer = p.primaryStrong,
    secondary = p.primary,
    onSecondary = p.neutral0,
    secondaryContainer = p.primarySoft,
    onSecondaryContainer = p.primaryStrong,
    background = p.neutral50,
    onBackground = p.neutral900,
    surface = p.neutral0,
    onSurface = p.neutral900,
    surfaceVariant = p.neutral100,
    onSurfaceVariant = p.neutral600,
    surfaceTint = p.neutral0,
    outline = p.neutral450,
    outlineVariant = p.neutral200,
    error = p.danger,
    onError = p.neutral0,
    errorContainer = p.dangerSoft,
    onErrorContainer = p.dangerStrong
)

private val LightScheme = schemeOf(FloodGateLightPalette)
private val DarkScheme = schemeOf(FloodGateDarkPalette)

private val FloodGateShapes = Shapes(
    extraSmall = RoundedCornerShape(FloodGateRadius.Chip),
    small = RoundedCornerShape(FloodGateRadius.Input),
    medium = RoundedCornerShape(FloodGateRadius.Card),
    large = RoundedCornerShape(FloodGateRadius.Sheet),
    extraLarge = RoundedCornerShape(FloodGateRadius.Sheet)
)

/**
 * Light by default. The signed-in console passes [darkTheme] from the system setting; the auth and
 * onboarding screens sit on photography and stay light.
 */
@Composable
fun FloodGateTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFloodGatePalette provides if (darkTheme) FloodGateDarkPalette else FloodGateLightPalette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = Typography,
            shapes = FloodGateShapes,
            content = content
        )
    }
}
