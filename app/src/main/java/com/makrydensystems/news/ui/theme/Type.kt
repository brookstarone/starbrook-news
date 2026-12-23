package com.makrydensystems.news.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.makrydensystems.news.R

/**
 * StarBrook type — premium parity with the web (2026-12-14, Build 46).
 *
 * Display / headlines: Liberation Serif Bold — the native match for
 * the web premium system's Georgia serif display headlines. The
 * headline is the design; it reads like a newspaper, not a dashboard.
 * Body / UI: Inter, the most legible screen sans at small sizes.
 * Liberation Sans Bold stays bundled for the wordmark-adjacent
 * moments that already use it directly.
 *
 * Fonts are bundled in res/font (downloaded at build time by
 * gradle/font-download.gradle — never committed as binaries).
 * If a font file is ever missing, the system fallback still renders;
 * nothing here may crash on a missing font.
 */
val LiberationSansBold = FontFamily(
    Font(R.font.liberation_sans_bold, FontWeight.Bold),
)

val LiberationSerif = FontFamily(
    Font(R.font.liberation_serif_regular, FontWeight.Normal),
    Font(R.font.liberation_serif_bold, FontWeight.Bold),
)

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * The StarBrook type scale. Line heights are generous on purpose:
 * headlines breathe, body copy never feels cramped on a phone.
 * Long headlines are the norm in news — every style here is used with
 * maxLines + ellipsis in components, never with fixed heights.
 */
object StarBrookType {
    /** Article headline / hero lead. Web premium: clamp(30px,7.6vw,42px). */
    val display = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 39.sp,
        letterSpacing = (-0.2).sp,
    )

    /** Page title on inner screens (Search, Local, Closings, Portal). */
    val pageTitle = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.1).sp,
    )

    /** Featured lead. Web premium featured ~30-42px. */
    val headline = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 27.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.1).sp,
    )

    /**
     * Section heading under the gold rule. This is the size
     * SectionHeader has always rendered (25/30); naming it here ends
     * the `.copy(fontSize = 25.sp)` drift -- every section heading in
     * the app is this style, no exceptions.
     */
    val sectionTitle = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.1).sp,
    )

    /** Story-row headlines, subheads, dialog titles. Web card-title 22px. */
    val title = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
    )

    /** Subhead inside a section (Local headlines, district groups). */
    val titleSmall = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    )

    /** Kicker / eyebrow: gold, tracked open, uppercase at the call site. */
    val kicker = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.4.sp,
    )

    /** Article excerpts, read-view paragraphs, chat messages. */
    val body = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    )

    /**
     * Deck: card excerpts, section introductions, empty-state copy.
     * The size call sites kept copying bodySmall to (15/22), named.
     */
    val deck = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    )

    /** Secondary copy, list subtitles, toggle descriptions. */
    val bodySmall = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )

    /**
     * Meta line: source / time / runtime under a headline. The size
     * call sites kept copying caption to (13/17), named.
     */
    val meta = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 17.sp,
    )

    /** Source lines, timestamps, footnotes, photo credits. */
    val caption = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )

    /**
     * Buttons, back links, quiet tabs, actions. Build 51: 14/18 --
     * the size eight call sites were already copying the old 12sp
     * label up to. One label size for every control in the app.
     */
    val label = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
    )

    /** Bottom-nav tab label: quiet, semibold, never tracked open. */
    val navLabel = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )

    /**
     * Weather hero temperature (56sp): the current-conditions card
     * leads with one big number. Display / headline stay the text
     * styles for everything else.
     */
    val heroTemp = TextStyle(
        fontFamily = LiberationSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 56.sp,
        lineHeight = 60.sp,
    )
}
