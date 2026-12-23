package com.makrydensystems.news.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import com.makrydensystems.news.data.ClosingDistrict
import com.makrydensystems.news.data.ClosingsPayload
import com.makrydensystems.news.data.ClosingsRepository
import com.makrydensystems.news.data.closingEffectiveStatus
import com.makrydensystems.news.data.closingStatusLabel
import com.makrydensystems.news.data.closingsDetail
import com.makrydensystems.news.data.closingsOrdered
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.ui.components.PortalGoldButton
import com.makrydensystems.news.ui.components.StarBrookPageHeader
import com.makrydensystems.news.ui.components.StarBrookTextField
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * School closings screen + Weather-tab card (Build 45 prep).
 * Parity with starbrooknews.com/closings/: same API, same ZIP
 * (effectiveZipFlow — signed-out shows no ZIP, per the 2026-11-24
 * rule), same honesty: no announcement found is never "open".
 * Destination: app/src/main/java/com/makrydensystems/news/ui/ClosingsScreen.kt
 * Wiring (MainActivity): route "closings" -> ClosingsScreen(container);
 * Weather tab gets ClosingsCard(container) { navigate("closings") }.
 * AppContainer: val closingsRepository = ClosingsRepository(okHttpClient)
 * (match the existing scoresRepository construction).
 */

private sealed interface ClosingsState {
    data object NeedZip : ClosingsState
    data object Loading : ClosingsState
    data class Loaded(val payload: ClosingsPayload) : ClosingsState
    data object Failed : ClosingsState
}

@Composable
private fun rememberClosingsState(
    container: AppContainer,
): Pair<ClosingsState, (String) -> Unit> {
    val zip by container.settingsStore.effectiveZipFlow
        .collectAsState(initial = null)
    var state by remember { mutableStateOf<ClosingsState>(ClosingsState.NeedZip) }
    val scope = rememberCoroutineScope()
    val repository = remember { ClosingsRepository(container.okHttpClient) }
    fun load(z: String) {
        state = ClosingsState.Loading
        scope.launch {
            state = try {
                ClosingsState.Loaded(repository.fetch(z))
            } catch (e: Exception) {
                ClosingsState.Failed
            }
        }
    }
    LaunchedEffect(zip) {
        val z = zip
        if (z.isNullOrBlank()) state = ClosingsState.NeedZip else load(z)
    }
    return state to { z: String ->
        scope.launch { container.settingsStore.setZip(z) }
    }
}

@Composable
fun ClosingsScreen(container: AppContainer, modifier: Modifier = Modifier) {
    val (state, saveZip) = rememberClosingsState(container)
    var zipInput by remember { mutableStateOf("") }
    var zipError by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = StarBrookSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stackLoose),
    ) {
        Spacer(modifier = Modifier.height(StarBrookSpacing.pageTop))
        StarBrookPageHeader(
            title = "School closings",
            subtitle = "Districts announce closings and delays \u2014 they rarely " +
                "announce \"we're open.\" No announcement found is never " +
                "shown as open; you get the district's link and phone instead.",
        )
        when (val s = state) {
            is ClosingsState.NeedZip -> {
                StarBrookTextField(
                    value = zipInput,
                    onValueChange = { zipInput = it.filter { c -> c.isDigit() }.take(5) },
                    placeholder = "Enter your ZIP code",
                    isError = zipError != null,
                    errorText = zipError,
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
            is ClosingsState.Loading -> Text(
                text = "Checking your districts…",
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
            is ClosingsState.Failed -> Text(
                text = "We could not check right now. That does not mean " +
                    "schools are open — check your district's own website " +
                    "or call the district directly.",
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
            is ClosingsState.Loaded -> {
                if (s.payload.districts.isEmpty()) {
                    Text(
                        text = "No districts mapped to ${s.payload.zip} in our " +
                            "registry. That means we do not know — it does not " +
                            "mean schools are open.",
                        style = StarBrookType.deck,
                        color = StarBrookColors.textSecondary,
                    )
                }
                closingsOrdered(s.payload.districts, null).forEach { d ->
                    ClosingDistrictRow(d)
                }
            }
        }
        Spacer(modifier = Modifier.height(StarBrookSpacing.pageBottom))
    }
}

/** Compact Weather-tab card: top districts + tap through to the screen. */
@Composable
fun ClosingsCard(container: AppContainer, onOpen: () -> Unit) {
    val (state, _) = rememberClosingsState(container)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stack),
    ) {
        com.makrydensystems.news.ui.components.SectionHeader(title = "School closings")
        when (val s = state) {
            is ClosingsState.Loaded -> {
                val now = System.currentTimeMillis()
                s.payload.districts.take(4).forEach { d ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = d.name,
                            style = StarBrookType.deck,
                            color = StarBrookColors.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = closingStatusLabel(closingEffectiveStatus(d, now)),
                            style = StarBrookType.deck,
                            color = StarBrookColors.gold,
                        )
                    }
                }
            }
            is ClosingsState.NeedZip -> Text(
                text = "Enter your ZIP to see school closings for your area.",
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
            is ClosingsState.Loading -> Text(
                text = "Checking your districts…",
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
            is ClosingsState.Failed -> Text(
                text = "Could not check right now — that does not mean schools are open.",
                style = StarBrookType.deck,
                color = StarBrookColors.textSecondary,
            )
        }
        Text(
            text = "All districts in your ZIP \u2192",
            style = StarBrookType.label,
            color = StarBrookColors.gold,
        )
    }
}

@Composable
private fun ClosingDistrictRow(d: ClosingDistrict) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val st = closingEffectiveStatus(d, now)
    val checkedLabel = d.checkedAtMs?.let {
        SimpleDateFormat("h:mm a", Locale.US).format(Date(it))
    } ?: "not checked"
    Column(
        modifier = Modifier.padding(vertical = StarBrookSpacing.stackLoose),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.stackTight),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = d.name,
                style = StarBrookType.body,
                color = StarBrookColors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = closingStatusLabel(st),
                style = StarBrookType.label,
                color = StarBrookColors.gold,
            )
        }
        Text(
            text = closingsDetail(d, now, checkedLabel),
            style = StarBrookType.deck,
            color = StarBrookColors.textSecondary,
        )
        if (st == "unknown") {
            val link = d.website.ifBlank { d.ncesUrl }
            if (link.isNotBlank()) {
                Text(
                    text = if (d.website.isNotBlank()) "District website" else "District listing (NCES)",
                    style = StarBrookType.label,
                    color = StarBrookColors.gold,
                    modifier = Modifier
                        .padding(vertical = StarBrookSpacing.stack)
                        .clickable {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                    },
                )
            }
            if (d.phone.isNotBlank()) {
                Text(
                    text = "Call ${d.phone}",
                    style = StarBrookType.label,
                    color = StarBrookColors.gold,
                    modifier = Modifier
                        .padding(vertical = StarBrookSpacing.stack)
                        .clickable {
                        context.startActivity(
                            Intent(Intent.ACTION_DIAL, Uri.parse("tel:${d.phone}")),
                        )
                    },
                )
            }
        }
    }
    HorizontalDivider(color = StarBrookColors.border, thickness = StarBrookBorders.hairline)
}
