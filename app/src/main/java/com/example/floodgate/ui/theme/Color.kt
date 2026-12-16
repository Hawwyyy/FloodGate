package com.example.floodgate.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * FloodGate palette: one primary blue, one neutral (slate) ramp, danger red for floods and incidents,
 * and amber/green that appear only inside small status chips. Screens use these tokens, never raw hex.
 *
 * Every token resolves through the current palette, so a screen inside FloodGateTheme(darkTheme = true)
 * gets the dark values without changing its code. The token names describe the role in the light theme
 * ("Neutral0" = card surface, "Neutral900" = primary text); in dark the same role maps to the inverted step.
 * Contrast notes: light against white, dark against the dark card (#1E293B).
 */
@Immutable
data class FloodGatePalette(
    val primary: Color,          // selection, active device, focus, progress, icons (non-text ≥3:1)
    val primaryStrong: Color,    // filled buttons and primary-coloured text (AA); its fill takes neutral0 text
    val primarySoft: Color,
    val primaryBorder: Color,
    val neutral0: Color,         // cards, sheets
    val neutral50: Color,        // page background
    val neutral100: Color,       // tonal fills, skeletons, chart wells
    val neutral200: Color,       // decorative borders, dividers, tracks
    val neutral300: Color,       // disabled borders
    val neutral450: Color,       // control borders (≥3:1, non-text)
    val neutral500: Color,       // tertiary text
    val neutral600: Color,       // secondary text
    val neutral800: Color,
    val neutral900: Color,       // primary text, headings
    val danger: Color,           // flood fills and icons
    val dangerStrong: Color,     // text on danger-soft
    val dangerSoft: Color,
    val dangerBorder: Color,
    val amberText: Color,
    val amberFill: Color,
    val greenText: Color,
    val greenFill: Color,
    val isDark: Boolean
)

val FloodGateLightPalette = FloodGatePalette(
    primary = Color(0xFF3B82F6),        // 3.68:1
    primaryStrong = Color(0xFF2563EB),  // 5.17:1 with white text
    primarySoft = Color(0xFFEFF6FF),
    primaryBorder = Color(0xFFBFDBFE),
    neutral0 = Color(0xFFFFFFFF),
    neutral50 = Color(0xFFF8FAFC),
    neutral100 = Color(0xFFF1F5F9),
    neutral200 = Color(0xFFE2E8F0),
    neutral300 = Color(0xFFCBD5E1),
    neutral450 = Color(0xFF8592A6),     // 3.15:1
    neutral500 = Color(0xFF64748B),     // 4.76:1
    neutral600 = Color(0xFF475569),     // 7.2:1
    neutral800 = Color(0xFF1E293B),
    neutral900 = Color(0xFF0F172A),
    danger = Color(0xFFDC2626),         // 4.83:1
    dangerStrong = Color(0xFFB91C1C),   // 5.91:1 on danger-soft
    dangerSoft = Color(0xFFFEF2F2),
    dangerBorder = Color(0xFFFECACA),
    amberText = Color(0xFF92400E),      // 6.37:1 on amber fill
    amberFill = Color(0xFFFEF3C7),
    greenText = Color(0xFF166534),      // 6.49:1 on green fill
    greenFill = Color(0xFFDCFCE7),
    isDark = false
)

val FloodGateDarkPalette = FloodGatePalette(
    primary = Color(0xFF60A5FA),        // 6.1:1 on card
    primaryStrong = Color(0xFF60A5FA),  // text 6.1:1; as a fill it carries the dark card colour (5.6:1)
    primarySoft = Color(0xFF172554),
    primaryBorder = Color(0xFF1E40AF),
    neutral0 = Color(0xFF1E293B),
    neutral50 = Color(0xFF0F172A),
    neutral100 = Color(0xFF273449),
    neutral200 = Color(0xFF334155),
    neutral300 = Color(0xFF475569),
    neutral450 = Color(0xFF7C8BA1),     // 4.1:1
    neutral500 = Color(0xFF94A3B8),     // 5.7:1
    neutral600 = Color(0xFFCBD5E1),     // 10.9:1
    neutral800 = Color(0xFFE2E8F0),
    neutral900 = Color(0xFFF1F5F9),     // 13.9:1
    danger = Color(0xFFF87171),         // 4.9:1
    dangerStrong = Color(0xFFFCA5A5),   // 7.9:1 on danger-soft
    dangerSoft = Color(0xFF3B1219),
    dangerBorder = Color(0xFF7F1D1D),
    amberText = Color(0xFFFCD34D),      // 10:1 on amber fill
    amberFill = Color(0xFF3A2A0A),
    greenText = Color(0xFF86EFAC),      // 9.5:1 on green fill
    greenFill = Color(0xFF0D3320),
    isDark = true
)

val LocalFloodGatePalette = staticCompositionLocalOf { FloodGateLightPalette }

private val p: FloodGatePalette @Composable @ReadOnlyComposable get() = LocalFloodGatePalette.current

val FloodGatePrimary: Color @Composable @ReadOnlyComposable get() = p.primary
val FloodGatePrimaryStrong: Color @Composable @ReadOnlyComposable get() = p.primaryStrong
val FloodGatePrimarySoft: Color @Composable @ReadOnlyComposable get() = p.primarySoft
val FloodGatePrimaryBorder: Color @Composable @ReadOnlyComposable get() = p.primaryBorder

val FloodGateNeutral0: Color @Composable @ReadOnlyComposable get() = p.neutral0
val FloodGateNeutral50: Color @Composable @ReadOnlyComposable get() = p.neutral50
val FloodGateNeutral100Ramp: Color @Composable @ReadOnlyComposable get() = p.neutral100
val FloodGateNeutral200: Color @Composable @ReadOnlyComposable get() = p.neutral200
val FloodGateNeutral300: Color @Composable @ReadOnlyComposable get() = p.neutral300
val FloodGateNeutral450: Color @Composable @ReadOnlyComposable get() = p.neutral450
val FloodGateNeutral500: Color @Composable @ReadOnlyComposable get() = p.neutral500
val FloodGateNeutral600: Color @Composable @ReadOnlyComposable get() = p.neutral600
val FloodGateNeutral800: Color @Composable @ReadOnlyComposable get() = p.neutral800
val FloodGateNeutral900: Color @Composable @ReadOnlyComposable get() = p.neutral900

// Danger: flood and incident states only.
val FloodGateDanger: Color @Composable @ReadOnlyComposable get() = p.danger
val FloodGateDangerStrong: Color @Composable @ReadOnlyComposable get() = p.dangerStrong
val FloodGateDangerSoft: Color @Composable @ReadOnlyComposable get() = p.dangerSoft
val FloodGateDangerBorder: Color @Composable @ReadOnlyComposable get() = p.dangerBorder

// Status chips only. Never used for surfaces, buttons or banners.
val FloodGateChipAmberText: Color @Composable @ReadOnlyComposable get() = p.amberText
val FloodGateChipAmberFill: Color @Composable @ReadOnlyComposable get() = p.amberFill
val FloodGateChipGreenText: Color @Composable @ReadOnlyComposable get() = p.greenText
val FloodGateChipGreenFill: Color @Composable @ReadOnlyComposable get() = p.greenFill

// The strip for another floodgate's incident uses the primary-text colour as its surface (an inverted card).
val FloodGateStripSecondaryText: Color @Composable @ReadOnlyComposable get() = p.neutral300
val FloodGateStripAction: Color @Composable @ReadOnlyComposable get() = p.primaryBorder

// Legacy names, kept so existing screens resolve to the palette from one place.
val FloodGateAction: Color @Composable @ReadOnlyComposable get() = p.primaryStrong
val FloodGateAccent: Color @Composable @ReadOnlyComposable get() = p.primary
val FloodGateProgressInactive: Color @Composable @ReadOnlyComposable get() = p.neutral200
val FloodGateProgressActive: Color @Composable @ReadOnlyComposable get() = p.primary
val FloodGateTextPrimary: Color @Composable @ReadOnlyComposable get() = p.neutral50
val FloodGateSurfacePrimary: Color @Composable @ReadOnlyComposable get() = p.neutral50
val FloodGateDashboardBackground: Color @Composable @ReadOnlyComposable get() = p.neutral50
val FloodGateHeading: Color @Composable @ReadOnlyComposable get() = p.neutral900
val FloodGateOnActionCaption: Color @Composable @ReadOnlyComposable get() = p.neutral800
val FloodGateNeutralDefault: Color @Composable @ReadOnlyComposable get() = p.neutral600
val FloodGateNeutral400: Color @Composable @ReadOnlyComposable get() = p.neutral500
val FloodGateBorderAction: Color @Composable @ReadOnlyComposable get() = p.neutral450
val FloodGateDivider: Color @Composable @ReadOnlyComposable get() = p.neutral200
val FloodGateLink: Color @Composable @ReadOnlyComposable get() = p.primaryStrong
val FloodGateNeutral100: Color @Composable @ReadOnlyComposable get() = p.neutral200

// Figma's 20% vertical image treatment over the splash photograph, from neutral gray into black. Same in both themes.
val FloodGateSplashOverlayTop = Color(0x33666666)
val FloodGateSplashOverlayBottom = Color(0x33000000)
