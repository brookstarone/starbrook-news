package com.makrydensystems.news.ui.components

// Lane A trust receipts (2026-12-14) — app parity with web.
// Tappable "Confirmed by N outlets — see receipts" badge expanding to
// the gated outlet list (lead first, headline + time per outlet), the
// honest single-source label, and the "How we know" verify strip for
// the lead story / breaking. Data is already on the models:
// Story.coverage (CoverageStory title/source/link/published) gated by
// BadgeRules.gatedCoverage; Breaking.outlets ({s,u,a}).
// Wiring (landing): in Cards.kt replace both
//   TrustBadge(outletCount = gatedOutletCount(story))
// with TrustReceipts(story = story, onOutletClick = { onClick() })
// (or a per-outlet open callback when ReadScreen accepts a link), and
// pass verify = true for the lead card. In Breaking.kt add
// BreakingVerifyStrip(breaking) under the meta line. Until wired,
// this file is additive only — nothing existing changes behavior.

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.data.gatedCoverage
import com.makrydensystems.news.data.gatedOutletCount
import com.makrydensystems.news.data.model.Breaking
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ReceiptRow(
    val source: String,
    val headline: String,
    val link: String,
    val publishedMs: Long,
    val ageText: String?,
    val lead: Boolean,
)

/** Pure receipt model — unit-testable, mirrors web receiptModel(). */
fun receiptRows(story: Story): List<ReceiptRow> {
    val rows = mutableListOf(
        ReceiptRow(story.source, story.title, story.link, story.published, null, true)
    )
    gatedCoverage(story).forEach { c ->
        rows += ReceiptRow(c.source, c.title, c.link, c.published, null, false)
    }
    return rows
}

fun receiptRows(breaking: Breaking): List<ReceiptRow> {
    val rows = mutableListOf(
        ReceiptRow(breaking.source, breaking.title, breaking.url, 0L, breaking.age, true)
    )
    breaking.outlets
        .filter { it.source.isNotBlank() && it.source != breaking.source }
        .distinctBy { it.source.lowercase() }
        .forEach { o -> rows += ReceiptRow(o.source, "", o.url, 0L, o.age, false) }
    return rows
}

fun receiptTimeText(row: ReceiptRow): String {
    if (row.publishedMs > 0) {
        val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("America/Chicago")
        val rel = formatStoryRelativeTime(row.publishedMs)
        return fmt.format(Date(row.publishedMs)) + " CT" +
            if (rel.isNotBlank()) " · $rel" else ""
    }
    return row.ageText?.takeIf { it.isNotBlank() }
        ?.plus(" (exact time not in this edition)")
        ?: "time not in this edition"
}

/** Pure verify line — mirrors web verifyText(). */
fun verifyText(rows: List<ReceiptRow>, breaking: Boolean = false, original: Boolean = false): String {
    if (original) {
        return "How we know: this is a StarBrook Original, reported from " +
            "named primary sources linked in the story. If we get it wrong, " +
            "the correction goes in our public log."
    }
    if (rows.size >= 2) {
        val names = rows.map { it.source }.filter { it.isNotBlank() }
        val first = rows.filter { it.publishedMs > 0 }.minByOrNull { it.publishedMs }
        val whenText = first?.let { " First report we counted: ${receiptTimeText(it)}." } ?: ""
        return "How we know: ${rows.size} outlets we monitor are reporting " +
            "this same event — ${names.joinToString(", ")}.$whenText" +
            if (breaking) {
                " Breaking here means a fresh lead report (90 minutes or " +
                    "newer) confirmed by 3 or more outlets before we shout."
            } else {
                " Tap the badge to see each outlet, its headline and time."
            }
    }
    if (rows.size == 1) {
        return "How we know: so far only ${rows[0].source.ifBlank { "one outlet" }} " +
            "is reporting this. We are showing it as single-source, not " +
            "confirmed, until another outlet we monitor reports the same event."
    }
    return "How we know: this edition does not carry corroboration data " +
        "for this story, so we are not claiming any."
}

@Composable
fun ReceiptPanel(rows: List<ReceiptRow>, onOutletClick: (ReceiptRow) -> Unit) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            text = if (rows.size >= 2) {
                "Confirmed by ${rows.size} outlets — the receipts"
            } else {
                "The receipts"
            },
            style = StarBrookType.label,
            color = StarBrookColors.textSecondary,
        )
        Text(
            text = if (rows.size >= 2) {
                "Each outlet below independently reported this same event. " +
                    "Same-outlet repeats and unrelated headlines never count."
            } else {
                "Only the outlet below is reporting this so far, so there " +
                    "is no confirmation badge."
            },
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        rows.forEach { row ->
            Column(
                modifier = Modifier
                    .clickable(role = Role.Button) { onOutletClick(row) }
                    .padding(vertical = 6.dp)
                    .semantics { contentDescription = "Read the ${row.source} report" },
            ) {
                Text(
                    text = row.source + if (row.lead) " (lead report)" else "",
                    style = StarBrookType.label,
                    color = StarBrookColors.gold,
                )
                if (row.headline.isNotBlank()) {
                    Text(
                        text = "“${row.headline}”",
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                    )
                }
                Text(
                    text = receiptTimeText(row),
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                )
            }
        }
        Text(
            text = "Wrong anyway? We say so in public — starbrooknews.com/corrections",
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Badge + expandable receipts. Gold only at 2+ gated outlets; the
 * lead card ([verify] = true) also gets the honest single-source
 * label and the verify strip. Cached rows without coverage keep the
 * server-gated count but the panel honestly lists only what the
 * device actually holds.
 */
@Composable
fun TrustReceipts(
    story: Story,
    onOutletClick: (ReceiptRow) -> Unit,
    verify: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val rows = receiptRows(story)
    val count = gatedOutletCount(story)
    var expanded by remember(story.link) { mutableStateOf(false) }
    Column(modifier = modifier) {
        if (count >= 2 || verify) {
            val gold = count >= 2
            Surface(
                modifier = Modifier
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        contentDescription =
                            if (gold) "Confirmed by $count outlets. Tap to see receipts."
                            else "Single source so far. Tap to see receipts."
                    },
                shape = StarBrookShapes.chip,
                color = if (gold) StarBrookColors.gold else StarBrookColors.surface,
                border = BorderStroke(StarBrookBorders.gold, StarBrookColors.gold),
            ) {
                Text(
                    text = if (gold) {
                        "Confirmed by $count outlets — see receipts"
                    } else {
                        "Single source so far — see receipts"
                    },
                    style = StarBrookType.label,
                    color = if (gold) StarBrookColors.onGold else StarBrookColors.textSecondary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                )
            }
            if (expanded) ReceiptPanel(rows, onOutletClick)
        }
        if (verify) {
            Text(
                text = verifyText(rows, original = story.isOriginal),
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
fun BreakingVerifyStrip(breaking: Breaking, onOutletClick: (ReceiptRow) -> Unit) {
    val rows = receiptRows(breaking)
    var expanded by remember(breaking.url) { mutableStateOf(false) }
    Column {
        Text(
            text = verifyText(rows, breaking = true),
            style = StarBrookType.caption,
            color = StarBrookColors.textPrimary,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = if (rows.size >= 2) {
                "Confirmed by ${rows.size} outlets — see receipts"
            } else {
                "Single source so far — see receipts"
            },
            style = StarBrookType.label,
            color = StarBrookColors.textPrimary,
            modifier = Modifier
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 6.dp),
        )
        if (expanded) ReceiptPanel(rows, onOutletClick)
    }
}
