package com.makrydensystems.news.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.makrydensystems.news.data.BreakingState
import com.makrydensystems.news.data.BusinessVideo
import com.makrydensystems.news.data.BusinessVideos
import com.makrydensystems.news.data.EditionStatus
import com.makrydensystems.news.data.NewsroomRepository
import com.makrydensystems.news.data.NewsroomStatusFeed
import com.makrydensystems.news.data.QuoteEntry
import com.makrydensystems.news.data.QuotesData
import com.makrydensystems.news.data.StarBrookApi
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.displayValue
import com.makrydensystems.news.data.formatBuiltAtLocal
import com.makrydensystems.news.ui.components.PortalGoldButton
import com.makrydensystems.news.ui.components.PortalOutlineButton
import com.makrydensystems.news.ui.components.SkeletonCard
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/**
 * Newsroom control (v1, READ-ONLY). The phone surface for the
 * StarBrook newsroom: edition state, today's business videos, breaking
 * live/clear, market quotes, and newsroom health from the companion
 * status feed.
 *
 * Safe actions only: refresh, open edition (News tab), play video,
 * open breaking story. NO re-run, hold, release, publish, post, or
 * settings-change action exists in v1 — anything that would change
 * newsroom state needs its own per-action design and Matthew's tap,
 * never a "small addition" slipped in here.
 *
 * Data is public (no auth). One dead source never blanks the others:
 * every section carries its own FeedState. A missing status feed is
 * "not published yet", never an error. A disputed or figure-less quote
 * is shown as omitted, never with a placeholder number.
 */
private class NewsroomViewModel(
    private val repo: NewsroomRepository,
) : ViewModel() {

    // Retry trigger (the HomeViewModel wrinkle): the section flows
    // below are one-shot `flow {}` builders — each runs once and
    // completes. Bumping this tick re-collects them, which re-runs the
    // fetch. Every Refresh / Try again taps refresh() below.
    private val refreshTick = MutableStateFlow(0)

    // Set at ViewModel creation (the first load starts then) and on
    // every Refresh tap — "Last updated" is when the data was last
    // fetched, never a guess.
    private val _lastUpdatedAt = MutableStateFlow<Long?>(System.currentTimeMillis())
    val lastUpdatedAt: StateFlow<Long?> = _lastUpdatedAt.asStateFlow()

    fun refresh() {
        _lastUpdatedAt.value = System.currentTimeMillis()
        refreshTick.value += 1
    }

    private fun <T> sectionFlow(fetch: suspend () -> T): StateFlow<FeedState<T>> =
        refreshTick.flatMapLatest {
            flow {
                emit(FeedState.Loading)
                emit(safeLoad(fetch))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedState.Loading)

    private suspend fun <T> safeLoad(fetch: suspend () -> T): FeedState<T> = try {
        FeedState.Data(fetch())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FeedState.Error("Couldn't load this — check your connection and try again.")
    }

    val morning: StateFlow<FeedState<EditionStatus>> =
        sectionFlow { repo.editionStatus("morning") }
    val evening: StateFlow<FeedState<EditionStatus>> =
        sectionFlow { repo.editionStatus("evening") }
    val businessVideos: StateFlow<FeedState<BusinessVideos>> =
        sectionFlow { repo.businessVideos() }
    val breaking: StateFlow<FeedState<BreakingState>> =
        sectionFlow { repo.breaking() }
    val quotes: StateFlow<FeedState<QuotesData>> =
        sectionFlow { repo.quotes() }
    val rssFreshness: StateFlow<FeedState<String?>> =
        sectionFlow { repo.rssFreshness() }

    /** Data(null) = the status feed is not published yet — a real state, not an error. */
    val statusFeed: StateFlow<FeedState<NewsroomStatusFeed?>> =
        sectionFlow { repo.statusFeed() }
}

/** Health green — the site's --green (#34D399). The palette keeps no green token (success states use gold), but the design's health rule is words + colour together: OK is green, Attention gold, Down red. */
private val HealthGreen = Color(0xFF34D399)

@Composable
fun NewsroomScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenNews: () -> Unit,
    onPlayVideo: (url: String, title: String) -> Unit,
    onOpenStory: (link: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: NewsroomViewModel = viewModel(
        factory = viewModelFactory {
            initializer { NewsroomViewModel(container.newsroomRepository) }
        },
    )
    val morning by vm.morning.collectAsState()
    val evening by vm.evening.collectAsState()
    val businessVideos by vm.businessVideos.collectAsState()
    val breaking by vm.breaking.collectAsState()
    val quotes by vm.quotes.collectAsState()
    val rssFreshness by vm.rssFreshness.collectAsState()
    val statusFeed by vm.statusFeed.collectAsState()
    val lastUpdatedAt by vm.lastUpdatedAt.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(modifier = Modifier.height(4.dp))
        // Back path 1 — screen-top button to the Hub. System back
        // (path 2) pops the same way: this route sits above Portal.
        PortalOutlineButton(text = "← Back to Portal", onClick = onBack)
        Text(
            text = "Newsroom",
            style = StarBrookType.headline,
            color = StarBrookColors.textPrimary,
        )
        Text(
            text = "Read-only — refresh and open only. Nothing here changes the newsroom.",
            style = StarBrookType.bodySmall,
            color = StarBrookColors.textSecondary,
        )

        // --- Editions ---
        NewsroomSectionCard(title = "Editions") {
            EditionRow(
                label = "Morning",
                state = morning,
                onOpen = onOpenNews,
                onRetry = vm::refresh,
            )
            EditionRow(
                label = "Evening",
                state = evening,
                onOpen = onOpenNews,
                onRetry = vm::refresh,
            )
        }

        // --- Business videos ---
        NewsroomSectionCard(title = "Business videos") {
            when (businessVideos) {
                is FeedState.Loading -> SkeletonCard()
                is FeedState.Error -> SectionError(
                    message = (businessVideos as FeedState.Error).message,
                    onRetry = vm::refresh,
                )
                is FeedState.Data -> {
                    val videos = (businessVideos as FeedState.Data).value
                    val today = LocalDate.now()
                    if (today.dayOfWeek == DayOfWeek.SATURDAY ||
                        today.dayOfWeek == DayOfWeek.SUNDAY
                    ) {
                        val latest = videos.midday?.date ?: videos.close?.date
                        Text(
                            text = if (latest != null) {
                                "No business videos on weekends — latest $latest."
                            } else {
                                "No business videos on weekends."
                            },
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                    BusinessVideoRow(
                        label = "Midday",
                        video = videos.midday,
                        onPlayVideo = onPlayVideo,
                    )
                    BusinessVideoRow(
                        label = "Close",
                        video = videos.close,
                        onPlayVideo = onPlayVideo,
                    )
                }
            }
        }

        // --- Breaking ---
        NewsroomSectionCard(title = "Breaking") {
            when (breaking) {
                is FeedState.Loading -> SkeletonCard()
                is FeedState.Error -> SectionError(
                    message = (breaking as FeedState.Error).message,
                    onRetry = vm::refresh,
                )
                is FeedState.Data -> {
                    when (val value = (breaking as FeedState.Data).value) {
                        is BreakingState.Clear -> Text(
                            text = "All clear — no breaking story live.",
                            style = StarBrookType.body,
                            color = StarBrookColors.textPrimary,
                        )
                        is BreakingState.Live -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (value.url.isNotBlank()) {
                                        onOpenStory(value.url, value.title)
                                    } else {
                                        onOpenNews()
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "🔴 LIVE: ${value.title}",
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "›",
                                style = StarBrookType.title,
                                color = StarBrookColors.gold,
                            )
                        }
                    }
                }
            }
        }

        // --- Markets ---
        NewsroomSectionCard(title = "Markets") {
            when (quotes) {
                is FeedState.Loading -> SkeletonCard()
                is FeedState.Error -> SectionError(
                    message = (quotes as FeedState.Error).message,
                    onRetry = vm::refresh,
                )
                is FeedState.Data -> {
                    val data = (quotes as FeedState.Data).value
                    data.indices.forEach { QuoteRow(entry = it) }
                    if (data.commodities.isNotEmpty()) {
                        Text(
                            text = "Crude oil",
                            style = StarBrookType.label,
                            color = StarBrookColors.textSecondary,
                        )
                        data.commodities.forEach { QuoteRow(entry = it) }
                    }
                    val asOf = data.asOf?.let { formatBuiltAtLocal(it) }
                    if (asOf != null) {
                        Text(
                            text = "As of $asOf.",
                            style = StarBrookType.caption,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                }
            }
        }

        // --- Newsroom health (status feed) ---
        NewsroomSectionCard(title = "Newsroom health") {
            when (statusFeed) {
                is FeedState.Loading -> SkeletonCard()
                is FeedState.Error -> SectionError(
                    message = (statusFeed as FeedState.Error).message,
                    onRetry = vm::refresh,
                )
                is FeedState.Data -> {
                    val feed = (statusFeed as FeedState.Data).value
                    if (feed == null) {
                        Text(
                            text = "Status feed not published yet — edition, video, and market state above is live; operations health arrives with the feed.",
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    } else {
                        HealthRow(
                            label = "CADE",
                            value = when (feed.cadeReachable) {
                                true -> "OK — reachable"
                                false -> "Down — unreachable"
                                null -> "Unknown"
                            },
                            color = when (feed.cadeReachable) {
                                true -> HealthGreen
                                false -> StarBrookColors.liveRed
                                null -> StarBrookColors.textSecondary
                            },
                        )
                        if (feed.cadeLastCheck != null) {
                            val checked = formatBuiltAtLocal(feed.cadeLastCheck)
                            Text(
                                text = "Last checked ${checked ?: feed.cadeLastCheck}.",
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                        if (!feed.cadeNote.isNullOrBlank()) {
                            Text(
                                text = feed.cadeNote,
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                        HealthRow(
                            label = "Missed breaking",
                            value = feed.missedBreakingOpen?.let { "$it open" } ?: "Unknown",
                            color = if ((feed.missedBreakingOpen ?: 0) > 0) {
                                StarBrookColors.gold
                            } else {
                                HealthGreen
                            },
                        )
                        if (!feed.missedBreakingNote.isNullOrBlank()) {
                            Text(
                                text = feed.missedBreakingNote,
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                        HealthRow(
                            label = "Last edition build",
                            value = feed.lastEditionBuild ?: "Unknown",
                            color = healthWordColor(feed.lastEditionBuild),
                        )
                        HealthRow(
                            label = "Last video build",
                            value = feed.lastVideoBuild ?: "Unknown",
                            color = healthWordColor(feed.lastVideoBuild),
                        )
                        if (feed.lastMonitorRun != null) {
                            val run = formatBuiltAtLocal(feed.lastMonitorRun)
                            HealthRow(
                                label = "Last monitor run",
                                value = run ?: feed.lastMonitorRun,
                                color = StarBrookColors.textPrimary,
                            )
                        }
                        if (feed.monitorStatus != null) {
                            HealthRow(
                                label = "Monitor",
                                value = feed.monitorStatus,
                                color = healthWordColor(feed.monitorStatus),
                            )
                        }
                        if (feed.generatedAt != null) {
                            val generated = formatBuiltAtLocal(feed.generatedAt)
                            Text(
                                text = "Feed generated ${generated ?: feed.generatedAt}.",
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        // --- Refresh ---
        PortalGoldButton(text = "Refresh", onClick = vm::refresh)
        val updated = lastUpdatedAt?.let { formatBuiltAtLocal(Instant.ofEpochMilli(it).toString()) }
        Text(
            text = if (updated != null) "Last updated $updated." else "Not refreshed yet this visit.",
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        // Freshness footnote — the RSS feed's own build time, when present.
        if (rssFreshness is FeedState.Data) {
            val rssDate = (rssFreshness as FeedState.Data).value
            if (!rssDate.isNullOrBlank()) {
                Text(
                    text = "News feed current as of $rssDate.",
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** "ok" / "all_green" → green, anything else that is present → gold Attention, missing → secondary. Words + colour together, never colour alone. */
@Composable
private fun healthWordColor(word: String?): Color = when {
    word == null -> StarBrookColors.textSecondary
    word.equals("ok", ignoreCase = true) ||
        word.equals("all_green", ignoreCase = true) -> HealthGreen
    else -> StarBrookColors.gold
}

@Composable
private fun NewsroomSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = StarBrookShapes.card,
        color = StarBrookColors.surface,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = StarBrookType.title,
                color = StarBrookColors.textPrimary,
            )
            content()
        }
    }
}

@Composable
private fun EditionRow(
    label: String,
    state: FeedState<EditionStatus>,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        is FeedState.Loading -> SkeletonCard()
        is FeedState.Error -> SectionError(message = state.message, onRetry = onRetry)
        is FeedState.Data -> {
            val edition = state.value
            val built = formatBuiltAtLocal(edition.builtAt)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = StarBrookType.body,
                        color = StarBrookColors.textPrimary,
                    )
                    Text(
                        text = "${edition.storyCount} stories · ${edition.sectionCount} sections" +
                            if (built != null) " · built $built" else "",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
                Text(
                    text = "›",
                    style = StarBrookType.title,
                    color = StarBrookColors.gold,
                )
            }
        }
    }
}

@Composable
private fun BusinessVideoRow(
    label: String,
    video: BusinessVideo?,
    onPlayVideo: (url: String, title: String) -> Unit,
) {
    if (video == null) {
        Text(
            text = "$label — no video published yet.",
            style = StarBrookType.bodySmall,
            color = StarBrookColors.textSecondary,
        )
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val file = video.file
                if (!file.isNullOrBlank()) {
                    onPlayVideo(StarBrookApi.videoUrl(file), video.title)
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "$label · ${video.date} · ${video.duration}",
                style = StarBrookType.body,
                color = StarBrookColors.textPrimary,
            )
            Text(
                text = video.title,
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textSecondary,
            )
        }
        Text(
            text = "›",
            style = StarBrookType.title,
            color = StarBrookColors.gold,
        )
    }
}

@Composable
private fun QuoteRow(entry: QuoteEntry) {
    val value = displayValue(entry)
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = entry.name,
                style = StarBrookType.body,
                color = StarBrookColors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (value != null) {
                    String.format(Locale.US, "%,.2f", value)
                } else {
                    "Omitted"
                },
                style = StarBrookType.body,
                color = if (value != null) StarBrookColors.textPrimary else StarBrookColors.gold,
            )
        }
        val change = entry.changePercent
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = entry.note,
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (change != null && value != null) {
                Text(
                    text = String.format(Locale.US, "%+.2f%%", change),
                    style = StarBrookType.caption,
                    color = if (change >= 0) HealthGreen else StarBrookColors.liveRed,
                )
            }
        }
    }
}

@Composable
private fun HealthRow(
    label: String,
    value: String,
    color: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = StarBrookType.body,
            color = StarBrookColors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = StarBrookType.body,
            color = color,
        )
    }
}

/**
 * Per-source error: plain words + a Try again button. A compact inline
 * row, not the full-screen ErrorState — one dead source must not blank
 * the others, and the rest of the screen stays usable.
 */
@Composable
private fun SectionError(
    message: String,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = message,
            style = StarBrookType.bodySmall,
            color = StarBrookColors.textSecondary,
        )
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(
                containerColor = StarBrookColors.gold,
                contentColor = StarBrookColors.onGold,
            ),
            shape = StarBrookShapes.chip,
        ) {
            Text(text = "Try again", style = StarBrookType.label)
        }
    }
}
