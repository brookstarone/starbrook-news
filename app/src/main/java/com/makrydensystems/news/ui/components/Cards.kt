package com.makrydensystems.news.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.makrydensystems.news.data.model.BriefingVideo
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.data.model.isBusinessVideo
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookType

/**
 * Story rows — premium parity with the web (2026-12-14, Build 46).
 * Web premium .card: no box, no fill, no radius — a hairline under
 * each story, serif display headline, gold kicker, generous padding.
 * The headline is the design. A real photo shows at 12dp radius; a
 * story with no real photo is a clean text row — NEVER placeholder
 * art (the old Live-Star fallback box is gone, same as web).
 * Actions are one calm row: meta left, quiet Save text-button right.
 * No pills anywhere on a card.
 */

/**
 * A real story photo, or nothing. Null/blank URL renders nothing;
 * a failed load collapses the frame instead of leaving a hole or
 * placeholder art. While loading, a quiet deep panel reserves the
 * 16:9 space so text never jumps.
 */
@Composable
private fun StoryImage(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    if (imageUrl.isNullOrBlank()) return
    var failed by remember(imageUrl) { mutableStateOf(false) }
    if (failed) return
    // CADE Shield: label-only by default; blur only if reader chose it.
    CadeShieldedImage(imageUrl, contentDescription, modifier = modifier) { shieldModifier ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(StarBrookShapes.cardImage)
                .background(StarBrookColors.surfaceVariant),
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.matchParentSize().then(shieldModifier),
            )
        }
    }
}

/**
 * The StarBrook Original mark: a gold kicker line, not a pill
 * (web premium .pill restyle). Originals are the newsroom's own
 * reporting — always gold, always the same words.
 */
@Composable
fun GoldOriginalBadge(modifier: Modifier = Modifier) {
    Text(
        text = "STARBROOK ORIGINAL",
        style = StarBrookType.kicker,
        color = StarBrookColors.gold,
        maxLines = 1,
        modifier = modifier,
    )
}

/**
 * Press feedback for buttons (DESIGN.md §8): 0.96 scale on press,
 * spring back. The button's own ripple still fires — the scale is
 * on top of it, never instead of it. Hand [PressScale.interactionSource]
 * to the button and [PressScale.scale] to its graphicsLayer.
 */
internal class PressScale(
    val interactionSource: MutableInteractionSource,
    val scale: Float,
)

@Composable
internal fun rememberPressScale(): PressScale {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(stiffness = 400f, dampingRatio = 0.8f),
        label = "pressScale",
    )
    return PressScale(interactionSource, scale)
}

/**
 * The trust line (web .trust): "Confirmed by N outlets" as quiet
 * gold text, shown only when 2+ distinct outlets cover the same
 * event — the web Wave 1 rule. A single-source story (and every
 * betting/odds, listicle, opinion or guide headline, whatever its
 * payload `n` claims) carries no badge. [outletCount] must already
 * be gated (BadgeRules.gatedOutletCount); cards compute it from
 * the story. The expandable receipts live in TrustReceipts.
 */
@Composable
fun TrustBadge(
    outletCount: Int = 1,
    modifier: Modifier = Modifier,
) {
    if (outletCount < 2) return
    Text(
        text = "✓ Confirmed by $outletCount outlets",
        style = StarBrookType.label,
        color = StarBrookColors.gold,
        maxLines = 1,
        modifier = modifier,
    )
}

/** A bookmark glyph, drawn — no icon-font dependency. Filled when saved. */
@Composable
private fun BookmarkGlyph(
    filled: Boolean,
    glyphSize: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(glyphSize)) {
        val path = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.14f)
            lineTo(size.width * 0.72f, size.height * 0.14f)
            lineTo(size.width * 0.72f, size.height * 0.86f)
            lineTo(size.width * 0.50f, size.height * 0.68f)
            lineTo(size.width * 0.28f, size.height * 0.86f)
            close()
        }
        if (filled) {
            drawPath(path, color)
        } else {
            drawPath(
                path,
                color,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Honest save label (lane B): signed in, a save lands on your
 * Shelf (account, every device); signed out it is on this device
 * only until sign-in. The button must say which — a bare "Saved
 * to Shelf" while signed out promised an account save that had
 * not happened.
 */
internal fun shelfSaveLabel(isSaved: Boolean, signedIn: Boolean): String = when {
    isSaved && signedIn -> "Saved to Shelf"
    isSaved -> "Saved on this device"
    signedIn -> "Save to Shelf"
    else -> "Save on this device"
}

/**
 * The card's bookmark toggle — one quiet text action in the meta
 * row (web premium .cardbtns), 48dp touch height, bookmark glyph +
 * honest label. Gold when saved, dim when not. The state lives in
 * the caller (the Room saved-stories flow); this only renders it
 * and reports taps. Press: ripple + 0.96 scale.
 */
@Composable
private fun SaveButton(
    isSaved: Boolean,
    onClick: () -> Unit,
    signedIn: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val press = rememberPressScale()
    val color = if (isSaved) StarBrookColors.gold else StarBrookColors.textSecondary
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer(scaleX = press.scale, scaleY = press.scale)
            .clickable(
                interactionSource = press.interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = saveButtonLabel(isSaved, signedIn)
            }
            .padding(start = StarBrookSpacing.stackLoose),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
    ) {
        BookmarkGlyph(filled = isSaved, glyphSize = 16.dp, color = color)
        Text(
            text = saveButtonLabel(isSaved = isSaved, signedIn = signedIn),
            style = StarBrookType.label,
            color = color,
            maxLines = 1,
        )
    }
}

/** Kicker line: Originals own it; otherwise the desk / source. */
@Composable
private fun StoryKicker(story: Story, fallback: String) {
    val text = when {
        story.isOriginal -> "STARBROOK ORIGINAL"
        fallback.isNotBlank() -> fallback.uppercase()
        else -> return
    }
    Text(
        text = text,
        style = StarBrookType.kicker,
        color = StarBrookColors.gold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun OriginalByline(story: Story) {
    if (story.isOriginal && !story.beat.isNullOrBlank()) {
        Text(
            text = "Reported by the StarBrook Newsroom — ${story.beat?.replaceFirstChar { it.uppercaseChar() }} Desk. Edited by CADE.",
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The one calm action row under a story: time meta left, Save
 * right. A missing/implausible timestamp renders no time element —
 * never "Source · ~2920w ago" (R-41 + the 2026-11-28 guard live in
 * formatStoryRelativeTime).
 */
@Composable
private fun MetaSaveRow(
    story: Story,
    isSaved: Boolean,
    onBookmarkClick: (() -> Unit)?,
    signedIn: Boolean,
) {
    val time = formatStoryRelativeTime(story.published)
    if (time.isBlank() && onBookmarkClick == null) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = time,
            style = StarBrookType.meta,
            color = StarBrookColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onBookmarkClick != null) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                SaveButton(
                    isSaved = isSaved,
                    onClick = onBookmarkClick,
                    signedIn = signedIn,
                )
            }
        }
    }
}

/**
 * The featured lead — web premium .card.featured, native. Real
 * photo first (with a Photo credit), gold kicker, big serif
 * headline, deck, trust receipts, one calm meta/save row, hairline
 * under. No box. Text-only when the story carries no real photo.
 */
@Composable
fun FeaturedCard(
    story: Story,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSaved: Boolean = false,
    onBookmarkClick: (() -> Unit)? = null,
    // Web parity (Build 44): signed-out saves read "Saved on this
    // device", never an account Shelf claim. Default is the honest
    // signed-out label; Home passes the real session state.
    signedIn: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(
                top = StarBrookSpacing.stackTight,
                bottom = StarBrookSpacing.rowVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
        ) {
            if (!story.image.isNullOrBlank()) {
                StoryImage(
                    imageUrl = story.image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
                if (story.source.isNotBlank()) {
                    Text(
                        text = "Photo: ${story.source}",
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StoryKicker(story, formatSection(story.section))
            Text(
                text = story.title,
                style = StarBrookType.headline,
                color = StarBrookColors.textPrimary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (!story.excerpt.isNullOrBlank()) {
                Text(
                    text = story.excerpt,
                    style = StarBrookType.body,
                    color = StarBrookColors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OriginalByline(story)
            TrustReceipts(story = story, onOutletClick = { onClick() }, verify = true)
            MetaSaveRow(story, isSaved, onBookmarkClick, signedIn)
        }
        HorizontalDivider(
            color = StarBrookColors.border,
            thickness = StarBrookBorders.hairline,
        )
    }
}

/**
 * The standard story row — web premium .card, native. Gold source
 * kicker, serif headline, excerpt, trust receipts, one calm
 * meta/save row, hairline under. Real photo above the headline
 * when the story carries one; otherwise clean text. No box, no
 * pills, no placeholder art.
 *
 * [isSaved] / [onBookmarkClick] wire the bookmark toggle to the
 * caller's saved-stories flow (Room DAO / repository — no new API);
 * when [onBookmarkClick] is null no bookmark renders.
 */
@Composable
fun NewsCard(
    story: Story,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSaved: Boolean = false,
    onBookmarkClick: (() -> Unit)? = null,
    // Web parity (Build 44): signed-out saves read "Saved on this
    // device", never an account Shelf claim. Default is the honest
    // signed-out label; Home passes the real session state.
    signedIn: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(vertical = StarBrookSpacing.rowVertical),
            verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
        ) {
            if (!story.image.isNullOrBlank()) {
                StoryImage(
                    imageUrl = story.image,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .padding(bottom = StarBrookSpacing.stack),
                )
            }
            StoryKicker(story, story.source)
            Text(
                text = story.title,
                style = StarBrookType.title,
                color = StarBrookColors.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (!story.excerpt.isNullOrBlank()) {
                Text(
                    text = story.excerpt,
                    style = StarBrookType.deck,
                    color = StarBrookColors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OriginalByline(story)
            TrustReceipts(story = story, onOutletClick = { onClick() })
            MetaSaveRow(story, isSaved, onBookmarkClick, signedIn)
        }
        HorizontalDivider(
            color = StarBrookColors.border,
            thickness = StarBrookBorders.hairline,
        )
    }
}

/** A gold play triangle, drawn — no icon-font dependency. */
@Composable
private fun PlayBadge(modifier: Modifier = Modifier) {
    val gold = StarBrookColors.gold
    val onGold = StarBrookColors.onGold
    Box(
        modifier = modifier
            .size(StarBrookSpacing.controlHeight)
            .clip(CircleShape)
            .background(gold),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val path = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.16f)
                lineTo(size.width * 0.84f, size.height * 0.5f)
                lineTo(size.width * 0.28f, size.height * 0.84f)
                close()
            }
            drawPath(path, onGold)
        }
    }
}

/**
 * R-42 (2026-11-25): video display names in one place. Daily
 * briefings are named by edition ("Morning briefing" / "Evening
 * briefing"); business editions likewise ("Midday business report" /
 * "Market close") instead of the raw "business-midday briefing"
 * slug. Breaking flashes keep the manifest title — that branch is
 * untouched. Pure (no Android) so unit tests can cover it directly.
 */
internal fun videoDisplayTitle(video: BriefingVideo): String {
    if (video.isBreaking) return video.title
    return when {
        video.edition.equals("morning", ignoreCase = true) -> "Morning briefing"
        video.edition.equals("evening", ignoreCase = true) -> "Evening briefing"
        video.edition.equals("business-midday", ignoreCase = true) -> "Midday business report"
        video.edition.equals("business-close", ignoreCase = true) -> "Market close"
        else -> video.title
    }
}

/** Caption under the title: runtime + date for named briefings
 * (daily + business); the manifest title's edition slug + date for
 * anything else — and for breaking flashes, whose title stays raw. */
internal fun videoDisplayCaption(video: BriefingVideo): String {
    if (video.isBreaking) return "${video.edition} briefing · ${video.date}"
    return when {
        video.edition.equals("morning", ignoreCase = true) ||
            video.edition.equals("evening", ignoreCase = true) ||
            video.isBusinessVideo -> "${video.duration} · ${video.date}"
        else -> "${video.edition} briefing · ${video.date}"
    }
}

/**
 * A daily briefing video — hairline row like every story (premium,
 * Build 46). Poster 16:9 with a gold play badge; duration sits in
 * the quiet meta line, not a chip over the poster. A fresh flash
 * carries a red BREAKING kicker; an old flash keeps its title, not
 * the alarm (6h rule, isFreshBreakingVideo). Tapping opens the
 * native Media3 player — never a WebView, never a browser.
 *
 * Label (Build #26): a daily briefing is named by its edition, not
 * by the manifest title — "Morning briefing" / "Evening briefing"
 * — with its runtime ("0:57", "1:26") in the meta line.
 */
@Composable
fun VideoCard(
    video: BriefingVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val freshBreaking = com.makrydensystems.news.ui.isFreshBreakingVideo(video)
    Column(modifier = modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(vertical = StarBrookSpacing.rowVertical),
            verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
        ) {
            Box(
                modifier = if (video.posterUrl.isNullOrBlank()) {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(StarBrookShapes.cardImage)
                        .background(StarBrookColors.surfaceVariant)
                } else {
                    Modifier
                },
            ) {
                StoryImage(
                    imageUrl = video.posterUrl,
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
                // Dim the poster slightly so the play badge reads.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(StarBrookShapes.cardImage)
                        .background(StarBrookColors.background.copy(alpha = 0.2f)),
                )
                PlayBadge(modifier = Modifier.align(Alignment.Center))
            }
            if (freshBreaking) {
                Text(
                    text = "BREAKING",
                    style = StarBrookType.kicker,
                    color = StarBrookColors.redsoft,
                    maxLines = 1,
                )
            }
            Text(
                text = videoDisplayTitle(video),
                style = StarBrookType.title,
                color = StarBrookColors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = videoDisplayCaption(video) +
                    if (video.duration.isNotBlank()) " · ${video.duration}" else "",
                style = StarBrookType.meta,
                color = StarBrookColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(
            color = StarBrookColors.border,
            thickness = StarBrookBorders.hairline,
        )
    }
}
