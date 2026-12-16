package com.example.floodgate.ui.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.example.floodgate.ui.theme.*

/** Dashboard aliases onto the shared FloodGate tokens (Color.kt, Spacing.kt). */
internal object DashboardTokens {
    val Body: Color @Composable @ReadOnlyComposable get() = FloodGateNeutral900
    val Information: Color @Composable @ReadOnlyComposable get() = FloodGatePrimaryStrong
    val Error: Color @Composable @ReadOnlyComposable get() = FloodGateDanger
    val ErrorSurface: Color @Composable @ReadOnlyComposable get() = FloodGateDangerSoft
    val Success: Color @Composable @ReadOnlyComposable get() = FloodGateChipGreenText
    val SuccessSurface: Color @Composable @ReadOnlyComposable get() = FloodGateChipGreenFill
    val Card: Color @Composable @ReadOnlyComposable get() = FloodGateNeutral0
    val SecondaryBorder: Color @Composable @ReadOnlyComposable get() = FloodGateNeutral200
    val ActivitySurface: Color @Composable @ReadOnlyComposable get() = FloodGateNeutral0
    val PagePadding = FloodGateSpacing.S20
    val SectionGap = FloodGateSpacing.S20
    val SmallGap = FloodGateSpacing.S8
    val CaptionGap = FloodGateSpacing.S4
    val CardRadius = FloodGateRadius.Card
    val Icon = FloodGateSize.Icon
    val NavigationIcon = FloodGateSize.Icon
    val TouchTarget = FloodGateSize.TouchTarget
    val CardVerticalPadding = FloodGateSpacing.S16
    val HeaderTopPadding = FloodGateSpacing.S24
}
