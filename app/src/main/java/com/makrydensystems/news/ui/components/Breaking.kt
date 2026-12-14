package com.makrydensystems.news.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makrydensystems.news.data.isNonBadgeStory
import com.makrydensystems.news.data.model.Breaking
import com.makrydensystems.news.data.outletKey
import com.makrydensystems.news.data.model.LiveItem
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookType

/**
 * R-39 (2026-11-25): the strip's age — a live relative time from
 * detectedAt when the row carries it, so hour 5 no longer reads
 * "34m ago". Falls back to the server's display string when
 * detectedAt is unknown (old cache rows), and to null when neither
 * exists. Pure (no Android) so unit tests can cover it directly.
 */
internal fun breakingAgeText(breaking: Breaking, nowMillis: Long = System.currentTimeMillis()): String? {
    if (breaking.detectedAtMs > 0) return formatRelativeTime(breaking.detectedAtMs, nowMillis)
    return breaking.age?.takeIf { it.isNotBlank() }
}

/**
 * The breaking strip. It renders ONLY when [breaking] is non-null —
 * when nothing qualifies, the strip is gone entirely (no empty red
 * bar, no "no breaking news" text), exactly like the web: the strip
 * clears. Web `.breaking`: a full-width red band (#B91C1C) with a
 * 3px #7F1D1D bottom border, a WHITE pulsing 8dp dot (a red dot on
 * the red strip is invisible), "LIVE — BREAKING", the title, and
 * 13px #FCA5A5 meta (source · age · N outlets). One event = one
 * treatment. The strip sits inside the feed's 16dp edge padding, so
 * it is inset rather than edge-to-edge — the band styling is the
 * web's, the inset is the list's.
 *
 * 2026-12-01 UI upgrade — the strip is a ticker, not a banner: the
 * headline wraps in full (no truncation — a breaking headline must
 * never lose its ending to an ellipsis), the verified feed excerpt
 * ("e") renders as a short summary under it when the pipeline
 * carries one, and [onWatch] adds a gold Watch button when a
 * breaking video exists for this story (Home passes it only then).
 * Content changes animate instead of jumping.
 */
@Composable
fun BreakingStrip(
    breaking: Breaking?,
    onClick: () -> Unit,
    onWatch: (() -> Unit)? = null,
) {
    if (breaking == null) return
    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .clickable(onClick = onClick),
            shape = RectangleShape,
            color = StarBrookColors.liveRed,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                BreakingDot(size = 8.dp, modifier = Modifier.padding(top = 5.dp))
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "LIVE — BREAKING",
                        style = StarBrookType.label.copy(letterSpacing = 1.4.sp),
                        color = StarBrookColors.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = breaking.title,
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                    )
                    if (!breaking.excerpt.isNullOrBlank()) {
                        Text(
                            text = breaking.excerpt,
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.redsoft,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val meta = buildList {
                        add(breaking.source)
                        breakingAgeText(breaking)?.let { add(it) }
                        // Badge integrity (Wave 1 parity): recount
                        // distinct outlets, primary excluded; a
                        // non-badge headline never claims outlets.
                        val gatedOutlets = if (isNonBadgeStory(breaking.title)) 1
                        else if (breaking.outlets.isNotEmpty()) {
                            val seen = mutableSetOf(outletKey(breaking.source, breaking.url))
                            1 + breaking.outlets.count { o ->
                                val key = outletKey(o.source, o.url)
                                key.isNotEmpty() && seen.add(key)
                            }
                        } else breaking.outletCount
                        if (gatedOutlets > 1) add("$gatedOutlets outlets")
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = StarBrookType.caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = StarBrookColors.redsoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (onWatch != null) {
                        // Quiet in-flow action on the red band (premium):
                        // no gold pill shouting over a breaking story.
                        Text(
                            text = "▶ Watch the flash",
                            style = StarBrookType.label.copy(fontSize = 13.sp),
                            color = StarBrookColors.textPrimary,
                            modifier = Modifier
                                .clickable(onClick = onWatch)
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(StarBrookColors.reddeep),
        )
    }
}

/**
 * One Live now timeline entry (2026-12-01 UI upgrade): a real
 * timeline, not a flat list — a red pulsing dot on a vertical rail
 * (the rail connects to the next entry unless [isLast]), the
 * timestamp on its own line above the headline, and the headline
 * wrapping to two lines. The order is the feed's own order
 * (latest.json, newest first) — the timeline never re-sorts data.
 * Tapping opens the story.
 */
@Composable
fun LiveNowRow(
    item: LiveItem,
    onClick: () -> Unit,
    isLast: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .width(16.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RedLiveDot(modifier = Modifier.padding(top = 5.dp))
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .weight(1f)
                        .padding(top = 4.dp)
                        .background(StarBrookColors.border),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val time = item.age?.takeIf { it.isNotBlank() }
                ?: formatStoryRelativeTime(item.published)
            if (time.isNotBlank()) {
                Text(
                    text = time,
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                    maxLines = 1,
                )
            }
            Text(
                text = item.title,
                style = StarBrookType.title.copy(fontSize = 17.sp, lineHeight = 23.sp),
                color = StarBrookColors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A section heading — web premium rowhead, native (Build 46): a
 * 2dp gold rule over a serif heading, generous air above. The
 * optional trailing action ("Pause", "Check for update") is one
 * quiet gold text action in the same row — a real 48dp handler,
 * never a pill. When [onAction] is null the title stands alone.
 */
@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(StarBrookColors.gold),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = StarBrookType.headline.copy(fontSize = 25.sp, lineHeight = 30.sp),
                color = StarBrookColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    style = StarBrookType.label.copy(fontSize = 13.sp),
                    color = StarBrookColors.gold,
                    maxLines = 1,
                    modifier = Modifier
                        .clickable(onClick = onAction)
                        .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}
