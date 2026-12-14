package com.makrydensystems.news.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.data.LocalPayload
import com.makrydensystems.news.data.LocalRepository
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.localHeadlinesVisible
import com.makrydensystems.news.data.localTierLabel
import com.makrydensystems.news.ui.components.PortalGoldButton
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.launch

/**
 * Local by ZIP screen + Weather-tab card (Build 45).
 * Parity with starbrooknews.com/local/: same API, same ZIP
 * (effectiveZipFlow — signed-out shows no ZIP), same tier honesty:
 * headlines render only for a verified local source (Tier A);
 * Tier B/C say so plainly instead of dressing national news as local.
 */

private sealed interface LocalState {
    data object NeedZip : LocalState
    data object Loading : LocalState
    data class Loaded(val payload: LocalPayload) : LocalState
    data object Failed : LocalState
}

@Composable
private fun rememberLocalState(
    container: AppContainer,
): Pair<LocalState, (String) -> Unit> {
    val zip by container.settingsStore.effectiveZipFlow
        .collectAsState(initial = null)
    var state by remember { mutableStateOf<LocalState>(LocalState.NeedZip) }
    val scope = rememberCoroutineScope()
    val repository = remember { LocalRepository(container.okHttpClient) }
    fun load(z: String) {
        state = LocalState.Loading
        scope.launch {
            state = try {
                LocalState.Loaded(repository.fetch(z))
            } catch (e: Exception) {
                LocalState.Failed
            }
        }
    }
    LaunchedEffect(zip) {
        val z = zip
        if (z.isNullOrBlank()) state = LocalState.NeedZip else load(z)
    }
    return state to { z: String ->
        scope.launch { container.settingsStore.setZip(z) }
    }
}

@Composable
fun LocalScreen(container: AppContainer, modifier: Modifier = Modifier) {
    val (state, saveZip) = rememberLocalState(container)
    var zipInput by remember { mutableStateOf("") }
    var zipError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = StarBrookSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.section),
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Local",
            style = StarBrookType.title,
            color = StarBrookColors.textPrimary,
        )
        Text(
            text = "Your ZIP's market, headlines, nearest teams and " +
                "school districts — anywhere in the country. Where we " +
                "have no verified local source yet, we say so.",
            style = StarBrookType.bodySmall,
            color = StarBrookColors.textSecondary,
        )
        when (val s = state) {
            is LocalState.NeedZip -> {
                OutlinedTextField(
                    value = zipInput,
                    onValueChange = { zipInput = it.filter { c -> c.isDigit() }.take(5) },
                    placeholder = {
                        Text("Enter your ZIP code", color = StarBrookColors.textSecondary)
                    },
                    singleLine = true,
                    isError = zipError != null,
                    supportingText = zipError?.let {
                        { Text(it, color = StarBrookColors.liveRed) }
                    },
                    shape = StarBrookShapes.chip,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StarBrookColors.gold,
                        unfocusedBorderColor = StarBrookColors.border,
                        focusedTextColor = StarBrookColors.textPrimary,
                        unfocusedTextColor = StarBrookColors.textPrimary,
                        cursorColor = StarBrookColors.gold,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                PortalGoldButton(
                    text = "Save ZIP",
                    onClick = {
                        if (zipInput.length == 5) {
                            zipError = null
                            saveZip(zipInput)
                        } else {
                            zipError = "That doesn't look like a ZIP code — 5 digits."
                        }
                    },
                )
            }
            is LocalState.Loading -> Text(
                text = "Finding your market…",
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
            is LocalState.Failed -> Text(
                text = "We could not check your local page right now. " +
                    "That does not mean nothing is happening near you.",
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
            is LocalState.Loaded -> {
                val p = s.payload
                if (p.place.isNotBlank()) {
                    Text(
                        text = "${p.place}, ${p.stateCode} · ${p.zip}",
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                    )
                }
                p.market?.let { m ->
                    Text(
                        text = "Nearest market: ${m.city}, ${m.state} " +
                            "(about ${m.distanceMi} mi) — ${localTierLabel(m.tier)}",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.gold,
                    )
                    if (m.note.isNotBlank()) {
                        Text(
                            text = m.note,
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                }
                if (localHeadlinesVisible(p)) {
                    Text(
                        text = "Local headlines",
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                    )
                    p.headlines.orEmpty().forEach { h ->
                        Text(
                            text = h.title,
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(h.link)),
                                    )
                                }
                                .padding(vertical = 4.dp),
                        )
                    }
                } else {
                    Text(
                        text = "No verified local headlines for this market " +
                            "yet — we won't dress national news up as local.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
                if (p.nearestTeams.isNotEmpty()) {
                    Text(
                        text = "Nearest teams",
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                    )
                    p.nearestTeams.forEach { t ->
                        val game = t.gameTodayName?.let { name ->
                            " · Today: $name" +
                                (t.gameTodayDetail?.let { " ($it)" } ?: "")
                        } ?: ""
                        Text(
                            text = "${t.league.uppercase()}: ${t.name} (${t.city}, " +
                                "about ${t.distanceMi} mi)$game",
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                }
                if (p.closingsDistricts.isNotEmpty()) {
                    Text(
                        text = "School districts in your ZIP",
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                    )
                    p.closingsDistricts.forEach { name ->
                        Text(
                            text = name,
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                    Text(
                        text = "Closings status is checked on the School " +
                            "closings screen — no announcement found is " +
                            "never shown as open.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** Compact Weather-tab card: market + tier, tap through to Local. */
@Composable
fun LocalCard(container: AppContainer, onOpen: () -> Unit) {
    val (state, _) = rememberLocalState(container)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Local",
            style = StarBrookType.title,
            color = StarBrookColors.textPrimary,
        )
        when (val s = state) {
            is LocalState.Loaded -> {
                val p = s.payload
                Text(
                    text = listOf(p.place, p.stateCode)
                        .filter { it.isNotBlank() }.joinToString(", ") +
                        (p.market?.let { m ->
                            " · ${m.city} market — ${localTierLabel(m.tier)}"
                        } ?: ""),
                    style = StarBrookType.bodySmall,
                    color = StarBrookColors.textSecondary,
                )
            }
            is LocalState.NeedZip -> Text(
                text = "Enter your ZIP to see your local market.",
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
            is LocalState.Loading -> Text(
                text = "Finding your market…",
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
            is LocalState.Failed -> Text(
                text = "Could not check your local page right now.",
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
        }
        Text(
            text = "Your local page →",
            style = StarBrookType.bodySmall,
            color = StarBrookColors.gold,
        )
    }
}
