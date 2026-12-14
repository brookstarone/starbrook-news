package com.makrydensystems.news.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Shared spacing + border tokens. Premium parity (2026-12-14,
 * Build 46): generous spacing is the system — a 20dp screen inset
 * (web premium main padding), hairlines instead of boxes, one calm
 * row per action. Screens that predate this file use their own
 * literals — migrate them here when they are next touched, never
 * in a drive-by.
 */
object StarBrookSpacing {
    /** Screen edge padding (web premium: 20px main inset). */
    val screen = 20.dp

    /** Padding inside a panel. */
    val card = 14.dp

    /** Gap between sections in a scrolling column. */
    val section = 12.dp

    /** Gap between items inside a card / row. */
    val item = 8.dp

    /** Gap between chips in a row. */
    val chip = 8.dp
}

/** Shared border widths: 1dp hairlines everywhere, gold included. */
object StarBrookBorders {
    /** Card outline / divider hairline. */
    val card = 1.dp

    /** Gold outline (source pills, trust badges, secondary buttons). */
    val gold = 1.dp
}
