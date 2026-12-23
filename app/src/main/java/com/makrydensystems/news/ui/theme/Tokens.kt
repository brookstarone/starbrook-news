package com.makrydensystems.news.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The ONE spacing system (Build 51 uniform pass, 2026-12-23).
 *
 * Matthew's verdict on Build 50 was "not consistent / not uniformed":
 * every screen had invented its own gaps (4/6/10/12/14/22/26dp) and its
 * own font sizes via `.copy(fontSize = ...)`. From Build 51 the rule is
 * simple -- screens and components take spacing from here and type from
 * [StarBrookType]; a raw `.dp` / `.sp` literal in a screen is drift.
 *
 * The rhythm: 20dp screen inset everywhere, hairline rows with 18dp of
 * air above and below, 8dp inside a row, 12dp between a heading and its
 * content, 28dp of air before a new section, 32dp at the page foot.
 * Controls are 48dp tall, fully round; panels and photos are 12dp;
 * sheets and dialogs are 24dp. Nothing else. No boxes in boxes: a row
 * sits on the background with a hairline under it, never inside a card
 * inside a card.
 */
object StarBrookSpacing {
    /** Screen edge padding -- every tab, every inner screen. */
    val screen = 20.dp

    /** Air at the top of a scrolling page, under the masthead. */
    val pageTop = 16.dp

    /** Air at the foot of a scrolling page, above the bottom nav. */
    val pageBottom = 32.dp

    /** Legacy column gap, kept for screens that predate Build 51. */
    val section = 12.dp

    /** Air before a new section heading. */
    val sectionGap = 28.dp

    /** Tight stack: kicker to headline, label to description. */
    val stackTight = 4.dp

    /** Stack inside one row / card. */
    val stack = 8.dp

    /** Stack between a heading and its content, or between controls. */
    val stackLoose = 12.dp

    /** Stack between blocks inside a section. */
    val stackXl = 16.dp

    /** Vertical padding of a hairline story / list row. */
    val rowVertical = 18.dp

    /** Gap between quiet text tabs (sections, editions). */
    val tabGap = 24.dp

    /** Gap between chips in a row. */
    val chip = 8.dp

    /** Padding inside a true panel (dialog, alert, player). */
    val card = 16.dp

    /** Gap between items inside a card / row. */
    val item = 8.dp

    /** Every button and field is this tall. */
    val controlHeight = 48.dp

    /** Minimum touch target, everywhere. */
    val touchTarget = 48.dp

    /** Bottom navigation bar height (plus the system inset). */
    val bottomNavHeight = 72.dp

    /** Masthead height -- identical on every tab, no jump on switch. */
    val mastheadHeight = 84.dp
}

/** Shared border widths: 1dp hairlines, 2dp gold rules. Nothing else. */
object StarBrookBorders {
    /** Hairline divider under rows, sections and the masthead. */
    val hairline = 1.dp

    /** Card outline -- same hairline, kept for older call sites. */
    val card = 1.dp

    /** Gold rule above a section heading / under the selected tab. */
    val goldRule = 2.dp

    /** Gold outline (secondary button). */
    val gold = 1.dp
}
