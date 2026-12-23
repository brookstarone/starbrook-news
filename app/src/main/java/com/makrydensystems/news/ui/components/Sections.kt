package com.makrydensystems.news.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.data.MarketsData
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookSpacing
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
            Column(
                modifier = Modifier.padding(
                    vertical = StarBrookSpacing.stackXl,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    StarBrookSpacing.stackTight,
                ),
            ) {
                Text(
                    text = markets.markets,
                    style = StarBrookType.body,
                    color = StarBrookColors.textPrimary,
                )
                if (!markets.marketsLabel.isNullOrBlank()) {
                    Text(
                        text = markets.marketsLabel,
                        style = StarBrookType.meta,
                        color = StarBrookColors.textSecondary,
                    )
                }
            }
            HorizontalDivider(
                color = StarBrookColors.border,
                thickness = StarBrookBorders.hairline,
            )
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

/**
 * The one inner-page header (Build 51): page title in the serif
 * display voice, one deck line under it saying what the page does,
 * same sizes and same gaps on Search, Local, Closings and every
 * inner screen. Top-level tabs get the masthead instead -- a page
 * never carries both a masthead title and a page title.
 */
@Composable
fun StarBrookPageHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
    ) {
        Text(
            text = title,
            style = StarBrookType.pageTitle,
            color = StarBrookColors.textPrimary,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
        }
    }
}

/**
 * The one toggle row (Build 51): one calm row per action, hairline
 * under, the whole row is the switch. Before Build 51 Settings alone
 * had two toggle rows with different padding, different hairlines
 * and different touch behaviour, and Portal had a third. Every
 * toggle in the app is this row: body label, optional deck
 * description, gold switch, 56dp minimum height.
 */
@Composable
fun StarBrookToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onChange,
                )
                .padding(vertical = StarBrookSpacing.stackLoose),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = StarBrookSpacing.stackXl),
                verticalArrangement = Arrangement.spacedBy(
                    StarBrookSpacing.stackTight,
                ),
            ) {
                Text(
                    text = label,
                    style = StarBrookType.body,
                    color = StarBrookColors.textPrimary,
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = StarBrookColors.onGold,
                    checkedTrackColor = StarBrookColors.gold,
                    checkedBorderColor = StarBrookColors.gold,
                    uncheckedThumbColor = StarBrookColors.textSecondary,
                    uncheckedTrackColor = StarBrookColors.surfaceVariant,
                    uncheckedBorderColor = StarBrookColors.border,
                ),
            )
        }
        HorizontalDivider(
            color = StarBrookColors.border,
            thickness = StarBrookBorders.hairline,
        )
    }
}

/**
 * The one text field (Build 51): fully round like every button,
 * gold focus ring, hairline at rest, deck placeholder, body input.
 * Search, ZIP entry and every form field render through here, so a
 * field can never again be a different shape or size per screen.
 * Errors speak in redsoft (readable on the night background), never
 * the raw live red.
 */
@Composable
fun StarBrookTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = placeholder,
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
                maxLines = 1,
            )
        },
        singleLine = true,
        isError = isError,
        supportingText = errorText?.let {
            {
                Text(
                    text = it,
                    style = StarBrookType.meta,
                    color = StarBrookColors.redsoft,
                )
            }
        },
        keyboardOptions = keyboardOptions,
        shape = StarBrookShapes.chip,
        textStyle = StarBrookType.body,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = StarBrookColors.gold,
            unfocusedBorderColor = StarBrookColors.border,
            focusedTextColor = StarBrookColors.textPrimary,
            unfocusedTextColor = StarBrookColors.textPrimary,
            cursorColor = StarBrookColors.gold,
            errorBorderColor = StarBrookColors.redsoft,
            focusedContainerColor = StarBrookColors.surfaceVariant,
            unfocusedContainerColor = StarBrookColors.surfaceVariant,
            errorContainerColor = StarBrookColors.surfaceVariant,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
