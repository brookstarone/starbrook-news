package com.makrydensystems.news.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType

/** Navigation routes, matching CONTRACT.md. */
object StarBrookRoutes {
    const val NEWS = "news"
    const val WEATHER = "weather"
    const val SAVED = "saved"
    const val SETTINGS = "settings"
    const val MY = "my" // My StarBrook (lane D)
}

/**
 * The masthead -- ONE structure on every tab (Build 51 uniform pass).
 *
 * Before Build 51 News had a tall centred masthead with a meta line
 * and every other tab had a short lockup-plus-title row, so the whole
 * screen jumped ~28dp on every tab switch: the single loudest
 * "not uniformed" signal in the app. Now every top-level screen --
 * News, Weather, Saved, Settings, Portal -- renders the identical
 * 84dp masthead: the canonical lockup centred at its true 2.2:1
 * aspect, one quiet meta row under it, a hairline under that.
 *
 * The meta row carries the screen's name as a gold kicker on the left
 * (on News: the LIVE dot and sources, the name already being in the
 * lockup) and the edition on the right when the caller knows it.
 * No pills, no tagline row, no gold slab.
 */
@Composable
fun StarBrookTopBar(
    title: String,
    editionLabel: String? = null,
    sourcesLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = StarBrookColors.background,
    ) {
        Column(modifier = Modifier.height(StarBrookSpacing.mastheadHeight)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                SbnLockup(height = 36.dp)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = StarBrookSpacing.screen),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
            ) {
                if (title == "StarBrook News") {
                    LiveDot(size = 6.dp)
                    Text(
                        text = "LIVE",
                        style = StarBrookType.kicker,
                        color = StarBrookColors.textSecondary,
                        maxLines = 1,
                    )
                    if (sourcesLabel != null) {
                        Text(
                            text = "\u00b7 $sourcesLabel",
                            style = StarBrookType.meta,
                            color = StarBrookColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = title.uppercase(),
                        style = StarBrookType.kicker,
                        color = StarBrookColors.gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (editionLabel != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = editionLabel,
                        style = StarBrookType.meta,
                        color = StarBrookColors.gold,
                        maxLines = 1,
                    )
                }
            }
            HorizontalDivider(
                color = StarBrookColors.border,
                thickness = StarBrookBorders.hairline,
            )
        }
    }
}

/**
 * The one quiet text tab (Build 51): sections on News, editions on
 * News and Settings -- gold label + 2dp gold underline when selected,
 * dim otherwise, 48dp touch height, no pill, no chip. Every tab row
 * in the app is this composable, so they can never drift apart again.
 */
@Composable
fun QuietTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = StarBrookSpacing.touchTarget)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.contentDescription = label
                this.role = Role.Tab
                this.selected = selected
            }
            .padding(top = StarBrookSpacing.stackLoose),
    ) {
        Text(
            text = label,
            style = StarBrookType.label,
            color = if (selected) StarBrookColors.gold
            else StarBrookColors.textSecondary,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .padding(top = StarBrookSpacing.stack)
                .fillMaxWidth()
                .height(StarBrookBorders.goldRule)
                .background(
                    if (selected) StarBrookColors.gold
                    else androidx.compose.ui.graphics.Color.Transparent,
                ),
        )
    }
}

/**
 * The one back link (Build 51): gold label, 48dp touch height, same
 * words and same size on Search, Video and every inner screen.
 * Navigation is a text link; actions are buttons -- never mixed.
 */
@Composable
fun BackLink(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "\u2039 Back",
) {
    Text(
        text = label,
        style = StarBrookType.label,
        color = StarBrookColors.gold,
        maxLines = 1,
        modifier = modifier
            .heightIn(min = StarBrookSpacing.touchTarget)
            .clickable(onClick = onBack)
            .padding(vertical = StarBrookSpacing.stackLoose),
    )
}

/**
 * Bottom-nav glyphs, hand-drawn on Canvas so the design layer has
 * zero icon-font dependencies. Four geometric marks, 24dp, 1.8dp
 * stroke, round caps — newspaper, sun-behind-cloud, bookmark,
 * sliders. They read at arm's length and stay crisp at any density.
 */
@Composable
private fun StarBrookNavIcon(route: String, selected: Boolean) {
    val color = if (selected) StarBrookColors.gold else StarBrookColors.textSecondary
    Canvas(modifier = Modifier.size(24.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val w = size.width
        val h = size.height
        when (route) {
            StarBrookRoutes.NEWS -> {
                // Newspaper: outline + headline rule + text lines.
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.14f),
                    size = androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.72f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = stroke,
                )
                drawLine(color, Offset(w * 0.24f, h * 0.32f), Offset(w * 0.76f, h * 0.32f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.24f, h * 0.50f), Offset(w * 0.62f, h * 0.50f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.24f, h * 0.66f), Offset(w * 0.62f, h * 0.66f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            StarBrookRoutes.WEATHER -> {
                // Sun (upper left) behind a cloud (lower right).
                drawCircle(color, radius = 3.2.dp.toPx(), center = Offset(w * 0.32f, h * 0.32f), style = stroke)
                drawCircle(color, radius = 2.6.dp.toPx(), center = Offset(w * 0.52f, h * 0.62f))
                drawCircle(color, radius = 3.4.dp.toPx(), center = Offset(w * 0.66f, h * 0.58f))
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.30f, h * 0.60f),
                    size = androidx.compose.ui.geometry.Size(w * 0.52f, h * 0.22f),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
            }
            StarBrookRoutes.SAVED -> {
                // Bookmark outline.
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.14f)
                    lineTo(w * 0.72f, h * 0.14f)
                    lineTo(w * 0.72f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.28f, h * 0.86f)
                    close()
                }
                drawPath(path, color, style = stroke)
            }
            StarBrookRoutes.SETTINGS -> {
                // Sliders: three rails, one knob each.
                val rails = listOf(0.28f to 0.62f, 0.50f to 0.36f, 0.72f to 0.58f)
                for ((yFrac, knobFrac) in rails) {
                    val y = h * yFrac
                    drawLine(color, Offset(w * 0.16f, y), Offset(w * 0.84f, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    drawCircle(color, radius = 2.4.dp.toPx(), center = Offset(w * knobFrac, y))
                }
            }
        }
    }
}

private data class NavDestination(val route: String, val label: String)

private val destinations = listOf(
    NavDestination(StarBrookRoutes.NEWS, "News"),
    NavDestination(StarBrookRoutes.WEATHER, "Weather"),
    NavDestination(StarBrookRoutes.SAVED, "Saved"),
    NavDestination(StarBrookRoutes.SETTINGS, "Settings"),
)

/**
 * Bottom navigation — News / Weather / Saved / Settings, the four
 * tabs of the app, in FIVE equal slots: the middle slot is empty and
 * belongs to the raised gold Portal star floating above the bar
 * (MainActivity), so the star can never cover a tab icon or label and
 * the two tabs either side of it sit at exactly the same distance
 * from centre. That is the whole alignment rule: symmetric slots,
 * not four tabs squeezed around an overlay.
 *
 * Selected state is quiet: gold icon + gold label + the same 2dp
 * gold rule the quiet text tabs use, no pill behind anything.
 * Unselected tabs are dim. The bar is 72dp tall (Build 51; was a
 * chunky 80dp) plus the system navigation-bar inset, so content
 * never sits under the gesture bar or the raised star.
 *
 * Transitions stay instant (no cross-fade): navigation-compose's
 * default ~700ms fade let the outgoing screen show through on every
 * tab switch (the Build 33 ghost) — MainActivity sets
 * Enter/ExitTransition.None for the same reason. The tab change
 * itself is the feedback: the gold pill moves, no blend frame.
 */
@Composable
fun StarBrookBottomNav(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = StarBrookColors.background,
    ) {
        Column {
            HorizontalDivider(
                color = StarBrookColors.border,
                thickness = StarBrookBorders.hairline,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // Dock glitch (Build 44): navigationBarsPadding AFTER
                    // the fixed height put the system inset INSIDE it,
                    // squeezing icon+label and clipping labels on
                    // 3-button nav. Inset first: the bar is
                    // bottomNavHeight of tabs PLUS the inset below.
                    .navigationBarsPadding()
                    .height(StarBrookSpacing.bottomNavHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((_, destination) in listOf(
                    destinations[0],
                    destinations[1],
                    null,
                    destinations[2],
                    destinations[3],
                ).withIndex()) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (destination != null) {
                            val selected = currentRoute == destination.route
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(
                                    StarBrookSpacing.stackTight,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigate(destination.route) }
                                    .semantics(mergeDescendants = true) {
                                        this.contentDescription = destination.label
                                        this.role = Role.Tab
                                        this.selected = selected
                                    }
                                    .padding(vertical = StarBrookSpacing.stack),
                            ) {
                                StarBrookNavIcon(destination.route, selected)
                                Text(
                                    text = destination.label,
                                    style = StarBrookType.navLabel,
                                    color = if (selected) StarBrookColors.gold
                                    else StarBrookColors.textSecondary,
                                    maxLines = 1,
                                )
                                // The selected tab carries the same 2dp
                                // gold rule as every quiet text tab.
                                Box(
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(StarBrookBorders.goldRule)
                                        .background(
                                            if (selected) StarBrookColors.gold
                                            else androidx.compose.ui.graphics.Color.Transparent,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
