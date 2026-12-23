package com.makrydensystems.news.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType

/**
 * Shimmer. One animation, shared by every skeleton in the app:
 * a soft diagonal sheen sweeping across the card, 1.1s, endless.
 * No spinners anywhere in the app — the instant standard means a
 * cached feed shows instantly and a cold start shows skeletons
 * shaped like the content coming, never a blank screen.
 */
private fun Modifier.shimmer(): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val offset by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerOffset",
    )
    val base = StarBrookColors.surface
    val sheen = StarBrookColors.surfaceVariant
    background(
        Brush.linearGradient(
            colors = listOf(base, sheen, base),
            start = Offset(offset * 300f, 0f),
            end = Offset(offset * 300f + 300f, 300f),
        ),
    )
}

/** A skeleton shaped like a [NewsCard] row: kicker, headline, meta,
 * hairline under — the premium row shape, never a box. */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = StarBrookSpacing.rowVertical),
            verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.3f)
                    .height(12.dp)
                    .shimmer(),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .shimmer(),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(20.dp)
                    .shimmer(),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(12.dp)
                    .shimmer(),
            )
        }
        HorizontalDivider(
            color = StarBrookColors.border,
            thickness = StarBrookBorders.hairline,
        )
    }
}

/** [count] skeleton cards, spaced like the real list. */
@Composable
fun SkeletonList(count: Int) {
    // Rows carry their own padding and hairline; no extra gap, so a
    // skeleton list has exactly the rhythm of the real list.
    Column {
        repeat(count.coerceIn(1, 10)) {
            SkeletonCard()
        }
    }
}

/**
 * Empty state — a real outcome, not a failure. "You're caught up",
 * "Nothing saved yet", "No video for this ZIP yet". Always a title,
 * always a body that says what to do next, optionally an action that
 * does it. The Live Star marks the spot so the screen never feels bare.
 */
@Composable
fun EmptyState(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = StarBrookSpacing.pageBottom,
                vertical = 40.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stackLoose),
    ) {
        LiveStarMark(size = 52.dp)
        Text(
            text = title,
            style = StarBrookType.title,
            color = StarBrookColors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = StarBrookType.deck,
            color = StarBrookColors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            // One button system (2026-12-01): the old bare gold Button
            // had no fixed height and read smaller than every other
            // primary button. Same label, same onClick.
            PortalGoldButton(
                text = actionLabel,
                onClick = onAction,
                fillWidth = false,
                modifier = Modifier.padding(top = StarBrookSpacing.stackTight),
            )
        }
    }
}

/**
 * Error state — plain language, no codes, one way out: Retry.
 * Network failures, stale caches, and empty editions all land here
 * with a message the reader can act on. Never a raw exception, never
 * a dead end.
 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = StarBrookSpacing.pageBottom,
                vertical = 40.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stackLoose),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(StarBrookColors.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "!",
                style = StarBrookType.display,
                color = StarBrookColors.liveRed,
            )
        }
        Text(
            text = "Something went wrong",
            style = StarBrookType.title,
            color = StarBrookColors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = StarBrookType.deck,
            color = StarBrookColors.textSecondary,
            textAlign = TextAlign.Center,
        )
        // One button system (2026-12-01): same "Try again", now the
        // 48dp gold primary every other retry in the app uses.
        PortalGoldButton(
            text = "Try again",
            onClick = onRetry,
            fillWidth = false,
            modifier = Modifier.padding(top = StarBrookSpacing.stackTight),
        )
    }
}
