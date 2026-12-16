package com.example.floodgate.ui.theme

import androidx.compose.ui.unit.dp

/** 4dp grid. Every padding, gap and offset in the app comes from this scale. */
object FloodGateSpacing {
    val S4 = 4.dp
    val S8 = 8.dp
    val S12 = 12.dp
    val S16 = 16.dp
    val S20 = 20.dp
    val S24 = 24.dp
    val S32 = 32.dp
    val S40 = 40.dp
    val S48 = 48.dp

    // Existing names.
    val Xxs = S4
    val Xs = S8
    val Sm = S16
}

/** Corner radii on the 4 grid: chips and inputs 8, cards 12, sheets 16. */
object FloodGateRadius {
    val Chip = 8.dp
    val Input = 8.dp
    val Card = 12.dp
    val Sheet = 16.dp
}

/** Shared component sizes. */
object FloodGateSize {
    /** Border width. Borders are lines, not spacing, so this is the one value off the 4dp grid. */
    val Hairline = 1.dp
    val TouchTarget = 48.dp
    val ButtonHeight = 48.dp
    /** Gate commands are the primary and emergency actions, so they get the largest target (Fitts). */
    val CommandHeight = 56.dp
    /** Icons inline with text: chips, fact rows, hints. */
    val IconSmall = 16.dp
    /** Icons inside buttons and the navigation bar. */
    val Icon = 20.dp
    /** Standalone and status icons: icon buttons, banners, notices, empty states. */
    val IconLarge = 24.dp
    val ChartHeight = 120.dp
}
