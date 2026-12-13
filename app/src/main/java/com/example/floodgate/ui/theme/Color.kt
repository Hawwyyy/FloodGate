package com.example.floodgate.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * FloodGate palette: one primary blue, one neutral (slate) ramp, danger red for floods and incidents,
 * and amber/green that appear only inside small status chips. Screens use these tokens, never raw hex.
 * Contrast notes are against white unless stated.
 */

// Primary. #3B82F6 marks selection, the active device, focus, progress and icons (3.68:1, non-text ≥3:1).
val FloodGatePrimary = Color(0xFF3B82F6)
// Same hue, one step darker: filled primary buttons and primary-coloured text (5.17:1, AA).
val FloodGatePrimaryStrong = Color(0xFF2563EB)
val FloodGatePrimarySoft = Color(0xFFEFF6FF)
val FloodGatePrimaryBorder = Color(0xFFBFDBFE)

// Neutral ramp.
val FloodGateNeutral0 = Color(0xFFFFFFFF)   // cards, sheets
val FloodGateNeutral50 = Color(0xFFF8FAFC)  // page background
val FloodGateNeutral100Ramp = Color(0xFFF1F5F9) // tonal fills, skeletons, chart wells
val FloodGateNeutral200 = Color(0xFFE2E8F0) // decorative borders, dividers, tracks
val FloodGateNeutral300 = Color(0xFFCBD5E1) // disabled borders
val FloodGateNeutral450 = Color(0xFF8592A6) // control borders (3.15:1, non-text)
val FloodGateNeutral500 = Color(0xFF64748B) // tertiary text on white / neutral-50 only (4.76:1)
val FloodGateNeutral600 = Color(0xFF475569) // secondary text (7.2:1)
val FloodGateNeutral800 = Color(0xFF1E293B)
val FloodGateNeutral900 = Color(0xFF0F172A) // primary text, headings

// Danger: flood and incident states only.
val FloodGateDanger = Color(0xFFDC2626)        // fills, icons (4.83:1)
val FloodGateDangerStrong = Color(0xFFB91C1C)  // text on danger-soft (5.91:1)
val FloodGateDangerSoft = Color(0xFFFEF2F2)
val FloodGateDangerBorder = Color(0xFFFECACA)

// Status chips only. Never used for surfaces, buttons or banners.
val FloodGateChipAmberText = Color(0xFF92400E) // on amber fill 6.37:1
val FloodGateChipAmberFill = Color(0xFFFEF3C7)
val FloodGateChipGreenText = Color(0xFF166534) // on green fill 6.49:1
val FloodGateChipGreenFill = Color(0xFFDCFCE7)

// Dark strip for another floodgate's incident (neutral-900 surface).
val FloodGateStripSecondaryText = FloodGateNeutral300 // 12:1 on neutral-900
val FloodGateStripAction = FloodGatePrimaryBorder     // 9.9:1-class contrast on neutral-900

// Legacy names, kept so existing screens resolve to the new palette from one place.
val FloodGateAction = FloodGatePrimaryStrong
val FloodGateAccent = FloodGatePrimary
val FloodGateProgressInactive = FloodGateNeutral200
val FloodGateProgressActive = FloodGatePrimary
val FloodGateTextPrimary = FloodGateNeutral50
val FloodGateSurfacePrimary = FloodGateNeutral50
val FloodGateDashboardBackground = FloodGateNeutral50
val FloodGateHeading = FloodGateNeutral900
val FloodGateOnActionCaption = FloodGateNeutral800
val FloodGateNeutralDefault = FloodGateNeutral600
val FloodGateNeutral400 = FloodGateNeutral500
val FloodGateBorderAction = FloodGateNeutral450
val FloodGateDivider = FloodGateNeutral200
val FloodGateLink = FloodGatePrimaryStrong
val FloodGateNeutral100 = FloodGateNeutral200

// Figma's 20% vertical image treatment over the splash photograph, from neutral gray into black.
val FloodGateSplashOverlayTop = Color(0x33666666)
val FloodGateSplashOverlayBottom = Color(0x33000000)
