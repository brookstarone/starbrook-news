package com.makrydensystems.news.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.data.MarketsData
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookType

/**
 * Business (Wave 2): the edition's at-a-glance ticker line plus the
 * edition's Business section stories. Both come from the edition JSON
 * ([MarketsData]); the header is the section's own JSON name
 * ([MarketsData.sectionName]) — never hardcoded. Hidden entirely when
 * the edition carries neither (the repository emits null then), never
 * an empty card.
 *
 * R-22 (2026-11-25): [showStories] is false in the drawer-Business
 * view — the filtered feed there already owns the business stories,
 * so the section renders the ticker line only and the stories are
 * never listed twice. On Top Stories it keeps stories + ticker.
 */
@Composable
fun MarketsSection(
    markets: MarketsData,
    onStoryClick: (Story) -> Unit,
    modifier: Modifier = Modifier,
    showStories: Boolean = true,
) {
    Column(modifier = modifier) {
        SectionHeader(title = markets.sectionName)
        if (markets.markets.isNotBlank()) {
            // Quiet ticker line on a hairline (premium): no box.
            Column(modifier = Modifier.padding(vertical = 14.dp)) {
                Text(
                    text = markets.markets,
                    style = StarBrookType.body,
                    color = StarBrookColors.textPrimary,
                )
                if (!markets.marketsLabel.isNullOrBlank()) {
                    Text(
                        text = markets.marketsLabel,
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            HorizontalDivider(color = StarBrookColors.border, thickness = 1.dp)
        }
        if (showStories) {
            markets.stories.forEach { story ->
                NewsCard(story = story, onClick = { onStoryClick(story) })
            }
        }
    }
}

/**
 * StarBrook Originals (Wave 2): the newsroom's own reporting, fetched
 * from PostgREST (news_original_stories, published rows). Every row
 * carries the gold "StarBrook Original" kicker via [NewsCard] (the
 * [Story.isOriginal] flag the Originals pipeline fills). Tapping one
 * opens the read view at its ?original= link, which resolves the
 * stored full body — no extraction call.
 */
@Composable
fun OriginalsSection(
    stories: List<Story>,
    onStoryClick: (Story) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SectionHeader(title = "StarBrook Originals")
        stories.forEach { story ->
            NewsCard(story = story, onClick = { onStoryClick(story) })
        }
    }
}
