package com.makrydensystems.news.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.makrydensystems.news.data.EditionLoad
import com.makrydensystems.news.data.MarketsData
import com.makrydensystems.news.data.NewsRepository
import com.makrydensystems.news.data.isBettingStory
import com.makrydensystems.news.data.SettingsStore
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.model.BriefingVideo
import com.makrydensystems.news.data.model.Breaking
import com.makrydensystems.news.data.model.LiveItem
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.data.model.isBusinessVideo
import com.makrydensystems.news.ui.components.BreakingStrip
import com.makrydensystems.news.ui.components.EmptyState
import com.makrydensystems.news.ui.components.ErrorState
import com.makrydensystems.news.ui.components.FeaturedCard
import com.makrydensystems.news.ui.components.LiveNowRow
import com.makrydensystems.news.ui.components.LiveTicker
import com.makrydensystems.news.ui.components.MarketsSection
import com.makrydensystems.news.ui.components.NewsCard
import com.makrydensystems.news.ui.components.OriginalsSection
import com.makrydensystems.news.ui.components.PortalOutlineButton
import com.makrydensystems.news.ui.components.Scoreboard
import com.makrydensystems.news.ui.components.SectionHeader
import com.makrydensystems.news.ui.components.SkeletonList
import com.makrydensystems.news.ui.components.VideoCard
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/** Live auto-refresh interval (2026-12-01 UI upgrade): 5 minutes. */
private const val LIVE_AUTO_REFRESH_MS = 5L * 60 * 1000

private class HomeViewModel(
    private val repo: NewsRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    val edition: StateFlow<String> = settings.editionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "morning")

    // Strip section selection: null = Top Stories = the
    // whole edition, unfiltered. Any other value filters Home to that
    // section's stories (STORIES/MARKETS), expands the videos list
    // (VIDEO), or routes off Home (WEATHER — via HomeScreen's callback).
    private val _selectedSection = MutableStateFlow<DrawerSection?>(null)
    val selectedSection: StateFlow<DrawerSection?> = _selectedSection

    fun selectSection(section: DrawerSection?) {
        _selectedSection.value = section
    }

    // Live pause (2026-12-01 UI upgrade): one switch for the whole
    // live block — the ticker's auto-advance AND the auto-refresh
    // below. Pausing means "don't move anything while I read".
    private val _livePaused = MutableStateFlow(false)
    val livePaused: StateFlow<Boolean> = _livePaused.asStateFlow()

    fun setLivePaused(paused: Boolean) {
        _livePaused.value = paused
    }

    // Retry trigger (DEFECT 1, design-audit gap #5): the feed flows below
    // are one-shot `flow {}` builders — each runs once (cache, then one
    // refresh) and completes, and the DAO reads are suspend one-shots, not
    // observable Flows. So repo.refreshAll() writing fresh rows to Room
    // never re-emitted: the Try again button re-fetched into the void and
    // the ErrorState stayed forever. Bumping this tick re-collects the
    // flows, which re-runs the fetch and emits the new result. Every
    // Try again on this screen taps refresh() below.
    private val refreshTick = MutableStateFlow(0)

    // Pull-to-refresh state (Home UI): true from the pull until the
    // feed re-emits (cache first, so this clears as soon as the
    // re-rendered feed is on screen; the quiet background refresh
    // keeps going). Guarded so a second pull / Try again while a
    // refresh is already running is a no-op.
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Live auto-refresh (2026-12-01 UI upgrade): the live feeds
    // re-fetch every 5 min while Home lives, so Live now stays fresh
    // without a pull — silently (no indicator) and never while live
    // updates are paused or a refresh is already running. A re-fetch
    // re-renders the same cache-first data, so the scroll position
    // survives. The init sits after refreshTick on purpose: the
    // coroutine reads it on its first tick, never during construction.
    init {
        viewModelScope.launch {
            while (true) {
                delay(LIVE_AUTO_REFRESH_MS)
                if (!_isRefreshing.value && !_livePaused.value) {
                    refreshTick.value += 1
                }
            }
        }
    }

    // The current edition load, shared: the stories list and the
    // fallback label below both read it, and two collectors must not
    // run two fetch/poll loops. R-20: the load carries which file the
    // stories actually came from.
    private val editionLoad: kotlinx.coroutines.flow.Flow<EditionLoad> =
        refreshTick.flatMapLatest { edition.flatMapLatest { repo.editionsFlow(it) } }
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    // Which file the displayed stories actually came from ("morning" |
    // "evening" | "latest"), or null before the first load. Home labels
    // a fallback render from this (R-20).
    init {
        // Article prefetch (Build 44): warm extracted bodies for the
        // top of the edition while the reader scans Home, so a tap
        // opens full text instantly instead of a ~2s skeleton. The
        // repository bounds it (top 8, two at a time, cache-skipping);
        // a re-emit with the same links is a no-op there.
        viewModelScope.launch {
            // Guarded: an upstream edition failure (empty cache +
            // dead backend) must never kill viewModelScope — the
            // stories flow surfaces it as ErrorState instead.
            editionLoad.catch { }.collect { load ->
                runCatching {
                    repo.prefetchArticleBodies(
                        load.stories.mapNotNull { story ->
                            com.makrydensystems.news.data.NewsLinks
                                .parseReadLink(story.link).articleUrl ?: story.link
                        },
                    )
                }
            }
        }
    }

    val editionSource: StateFlow<String?> = editionLoad
        .catch { emit(EditionLoad(emptyList(), edition.value)) }
        .map { it.sourceEdition }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val stories: StateFlow<FeedState<List<Story>>> = combine(
        editionLoad,
        settings.sectionsFlow,
        selectedSection,
    ) { load, enabled, selected ->
            // R-02 (2026-11-24): SettingsStore.ALL_SECTIONS now holds all
            // eleven live sections, so the prefs filter alone no longer
            // drops Sports / Faith / Science / Entertainment / Gaming /
            // Fashion (6 of 17 in the 2026-11-24 morning edition). A
            // strip section's stories still always pass — the active
            // strip section overrides a Settings toggle-off, and Home
            // then filters the displayed list to that section. With no
            // strip section active this is the prefs filter on its own.
            val active = if (selected != null &&
                (selected.kind == DrawerSectionKind.STORIES ||
                    selected.kind == DrawerSectionKind.MARKETS)
            ) selected.storySection else null
            // Build 43: unknown section ids always pass (generic
            // render + dynamic chip) — never silently dropped.
            load.stories.filter { story ->
                SettingsStore.storySectionVisible(story.section, enabled, active)
            }
        }
        .asFeedState()
        .onEach { if (it is FeedState.Data || it is FeedState.Error) _isRefreshing.value = false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedState.Loading)

    val breaking = refreshTick
        .flatMapLatest { repo.breakingFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val liveNow = refreshTick
        .flatMapLatest { repo.liveNowFlow() }
        .asFeedState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedState.Loading)

    val videos = refreshTick
        .flatMapLatest { repo.videosFlow() }
        .asFeedState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedState.Loading)

    // Breaking flash, top of Home (2026-11-23, Nvidia gap): the manifest
    // lists newest first, so the first entry is usually the newest
    // content. When that entry is a breaking flash it gets a prominent
    // card at the top of Home — independent of breaking.json, which
    // clears within hours and left the flash buried at the bottom of
    // the list. Once a newer briefing lands, the flash drops back to
    // the list below. R-19 (2026-11-25): the flash is the newest
    // BREAKING entry wherever it sits — after the 15:00 business-close
    // video lands, the 11:47 flash is second, not first, and must
    // still get its card.
    val topBreakingVideo: StateFlow<BriefingVideo?> = videos
        .map { state ->
            if (state is FeedState.Data) {
                newestBreakingVideo(state.value)
            } else {
                null
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // "New breaking video" update prompt: the newest breaking video the
    // user has not seen yet (seen = tapped to play, persisted in
    // DataStore). Null when there is nothing new — the banner never
    // re-prompts for a video already watched. R-19: same newest-
    // breaking selection as the top card — a flash behind a newer
    // briefing still prompts while it is unseen.
    val newBreakingVideo: StateFlow<BriefingVideo?> = combine(
        videos,
        settings.lastSeenBreakingVideoIdFlow,
    ) { state, seenId ->
        if (state is FeedState.Data) {
            newestUnseenBreakingVideo(state.value, seenId)
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Tapping any breaking video marks it seen (the banner goes away).
    fun markBreakingVideoSeen(id: String) {
        viewModelScope.launch { settings.setLastSeenBreakingVideoId(id) }
    }

    // Wave 2: Originals (PostgREST, published rows) and Business (the
    // current edition's at-a-glance line + Business section). Both ride
    // the same refreshTick retry as the other feeds. Originals is empty
    // until the anon key is wired (TODO.md §1) — the section then hides.
    val originals: StateFlow<FeedState<List<Story>>> = refreshTick
        .flatMapLatest { repo.originalsFlow() }
        .asFeedState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedState.Loading)

    val markets: StateFlow<MarketsData?> = refreshTick
        .flatMapLatest { edition.flatMapLatest { repo.marketsFlow(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setEdition(edition: String) {
        viewModelScope.launch { settings.setEdition(edition) }
    }

    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        refreshTick.value += 1
    }

    // Bookmark state (Home UI): the EXISTING saved-stories source —
    // Room DAO via the repository. No new API; the portal agent keeps
    // this source in sync with the portal Shelf.
    fun isSavedFlow(link: String) = repo.isSavedFlow(link)

    fun toggleSave(story: Story, isSaved: Boolean) {
        viewModelScope.launch {
            if (isSaved) repo.unsaveStory(story.link) else repo.saveStory(story)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onStoryClick: (Story) -> Unit,
    onVideoClick: (BriefingVideo) -> Unit,
    onBreakingClick: (Breaking) -> Unit,
    onLiveClick: (LiveItem) -> Unit,
    onSearchClick: () -> Unit,
    // Strip "Weather" destination. Default no-op so existing callers
    // compile; MainActivity wires this to the Weather route.
    onWeatherClick: () -> Unit = {},
    // Bookmark seam (portal agent owns the receiving side): [isSignedIn]
    // comes from the portal session (MainActivity collects it) and
    // [onPortalClick] opens "portal?reason=save" (MainActivity wires it).
    isSignedIn: Boolean = false,
    onPortalClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: HomeViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                HomeViewModel(container.newsRepository, container.settingsStore)
            }
        },
    )
    val edition by vm.edition.collectAsState()
    val editionSource by vm.editionSource.collectAsState()
    val storiesState by vm.stories.collectAsState()
    val breaking by vm.breaking.collectAsState()
    val liveState by vm.liveNow.collectAsState()
    val videosState by vm.videos.collectAsState()
    val topBreakingVideo by vm.topBreakingVideo.collectAsState()
    val newBreakingVideo by vm.newBreakingVideo.collectAsState()
    val originalsState by vm.originals.collectAsState()
    val marketsData by vm.markets.collectAsState()
    val isRefreshing by vm.isRefreshing.collectAsState()
    var showAllLive by remember { mutableStateOf(false) }

    // Bookmark: the story ALWAYS toggles the Shelf (Room, via the repo)
    // — guest saves are local-only, per the portal data-layer policy.
    // A signed-out SAVE additionally offers sign-in right there
    // (onPortalClick -> "portal?reason=save"); unsaving never prompts.
    val onBookmark: (Story, Boolean) -> Unit = { story, saved ->
        vm.toggleSave(story, saved)
        if (!isSignedIn && !saved) onPortalClick()
    }

    // Tapping any breaking video marks it seen (the update banner goes
    // away) — the top card, the banner, and the bottom list all route
    // through here, so every path to the video counts as seeing it.
    val handleVideoClick: (BriefingVideo) -> Unit = { video ->
        if (video.isBreaking) vm.markBreakingVideoSeen(video.id)
        onVideoClick(video)
    }

    // Section navigation (strip): null = Top Stories = whole edition.
    val selectedSection by vm.selectedSection.collectAsState()
    val stripSelected = selectedSection ?: DRAWER_SECTIONS.first()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val livePaused by vm.livePaused.collectAsState()

    // Index of the "Video briefings" header in the LazyColumn, computed
    // from the same states that build the list: section strip, search,
    // update banner (when an unseen breaking video exists), breaking,
    // top breaking card (when the newest video is a flash), ticker,
    // edition switcher, stories block, spacer, Live header, live block,
    // spacer. Coerced at scroll time against the real count.
    val videoHeaderIndex: () -> Int = {
        val storyItems = when (val state = storiesState) {
            is FeedState.Loading -> 1
            is FeedState.Error -> 1
            is FeedState.Data -> {
                val visible = visibleStoriesFor(state.value, selectedSection)
                // +1 for the scoreboard card in the Sports view.
                val scoreboardItems =
                    if (selectedSection?.storySection == "sports") 1 else 0
                if (visible.isEmpty()) 1 + scoreboardItems
                else visible.size + 1 + scoreboardItems
            }
        }
        val liveItems = when (val state = liveState) {
            is FeedState.Loading -> 1
            is FeedState.Error -> 1
            is FeedState.Data -> {
                val shown = if (showAllLive) state.value.size else state.value.take(3).size
                shown + if (state.value.size > 3) 1 else 0
            }
        }
        // The LIVE ticker is one item when the live feed has data
        // (it sits right after the breaking strip, web order).
        val tickerItems = when (val state = liveState) {
            is FeedState.Data -> if (state.value.isNotEmpty()) 1 else 0
            else -> 0
        }
        // The update banner and the top breaking card sit above the
        // stories, so each shifts the target down by one when present.
        val bannerItems = (if (newBreakingVideo != null) 1 else 0) +
            (if (topBreakingVideo != null) 1 else 0)
        7 + bannerItems + tickerItems + storyItems + liveItems
    }

    // One strip tap = go: Weather routes off Home, Video scrolls to
    // the (expanded) videos list, every story section scrolls to the
    // top of its filtered list. Mirrors the website drawer (navGo in
    // news_new_main.js) — the strip IS the drawer, horizontal.
    fun onSectionSelect(section: DrawerSection) {
        vm.selectSection(if (section.kind == DrawerSectionKind.ALL) null else section)
        scope.launch {
            when (section.kind) {
                DrawerSectionKind.WEATHER -> onWeatherClick()
                DrawerSectionKind.VIDEO -> {
                    val target = videoHeaderIndex()
                        .coerceIn(0, (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                    listState.animateScrollToItem(target)
                }
                else -> listState.animateScrollToItem(0)
            }
        }
    }

    // Pull-to-refresh (the empty state promises it): the same
    // refresh() the Try again buttons use — one tick re-collects
    // every feed. The indicator clears when the feed re-emits.
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { vm.refresh() },
        modifier = modifier.fillMaxSize(),
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .padding(horizontal = StarBrookSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.section),
    ) {
        item {
            // Section strip (2026-12-01 UI upgrade): the website's nav
            // drawer, horizontal — Top Stories is the default, the
            // active section is the gold chip. One item in the list, so
            // videoHeaderIndex below is untouched.
            SectionStrip(
                sections = drawerSectionsFor(
                    (storiesState as? FeedState.Data)?.value.orEmpty(),
                ),
                selected = stripSelected,
                onSelect = ::onSectionSelect,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        item {
            // Search entry — a real field, not decoration. Tapping
            // opens the full Search screen (that is the expansion:
            // the compact row is the icon, Search is the field).
            // Premium: one quiet search row on a hairline — no pill.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSearchClick),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchGlyph()
                    Text(
                        text = "Search StarBrook News…",
                        style = StarBrookType.bodySmall.copy(fontSize = 15.sp),
                        color = StarBrookColors.textSecondary,
                    )
                }
                HorizontalDivider(color = StarBrookColors.border, thickness = 1.dp)
            }
        }
        // UPDATE BANNER (2026-11-23, Nvidia gap): a breaking flash that
        // arrived since the user last looked gets an explicit Update
        // prompt at the very top — no silent burial below the fold.
        // Tapping it plays the flash and marks it seen.
        newBreakingVideo?.let { video ->
            item {
                NewBreakingVideoBanner(
                    video = video,
                    onWatch = { handleVideoClick(video) },
                )
            }
        }
        item {
            BreakingStrip(
                breaking = breaking,
                onClick = { breaking?.let { onBreakingClick(it) } },
                // Watch rides on the strip only when a breaking video
                // exists for this story — otherwise the strip stays
                // text-only and the video card below carries the play.
                onWatch = topBreakingVideo?.let { video ->
                    { handleVideoClick(video) }
                },
            )
        }
        // TOP BREAKING VIDEO CARD (same gap): when the newest breaking
        // video is a flash it sits here as a full card — independent
        // of breaking.json, which clears within hours.
        topBreakingVideo?.let { video ->
            item {
                VideoCard(video = video, onClick = { handleVideoClick(video) })
            }
        }
        // LIVE ticker (web .liveticker, right under the breaking
        // strip): the live items, one headline at a time, tappable
        // to the story. Same latest.json feed as Live now below —
        // hidden entirely when there is nothing live.
        when (val state = liveState) {
            is FeedState.Data -> {
                if (state.value.isNotEmpty()) {
                    item {
                        LiveTicker(
                            items = state.value,
                            onItemClick = { onLiveClick(it) },
                            // One pause for the whole live block: this
                            // also stops the 5-minute auto-refresh, so
                            // pausing never moves the reader's position.
                            paused = livePaused,
                            onPausedChange = { vm.setLivePaused(it) },
                        )
                    }
                }
            }
            else -> { /* Loading / Error: no ticker; Live now shows its own state. */ }
        }
        item {
            // R-20: when the stories on screen came from a fallback
            // file, say so under the switcher — inside this same item,
            // so the videoHeaderIndex math below is untouched.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EditionSwitcher(
                    edition = edition,
                    onSelect = { vm.setEdition(it) },
                )
                editionFallbackNote(edition, editionSource)?.let { note ->
                    Text(
                        text = note,
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
            }
        }
        when (val state = storiesState) {
            is FeedState.Loading -> item { SkeletonList(count = 5) }
            is FeedState.Error -> item {
                ErrorState(message = state.message, onRetry = { vm.refresh() })
            }
            is FeedState.Data -> {
                val active = selectedSection
                val stories = visibleStoriesFor(state.value, active)
                // Scoreboard (app parity 2026-12-13): top of
                // Sports, above the stories — the web order, and
                // shown even when the edition carries no sports
                // stories. Real scores via /api/scores; a reader
                // who tapped Sports for the Lions score gets it
                // without leaving StarBrook.
                if (active?.storySection == "sports") {
                    item {
                        Scoreboard(repository = container.scoresRepository)
                    }
                }
                if (stories.isEmpty()) {
                    item {
                        if (active == null) {
                            EmptyState(
                                title = "No stories in this edition yet",
                                body = "The next edition lands soon — pull down to check again.",
                                actionLabel = "Try again",
                                onAction = { vm.refresh() },
                            )
                        } else {
                            EmptyState(
                                title = "No ${active.label} stories in this edition",
                                body = "Try the other edition, or go back to Top Stories to see everything.",
                                actionLabel = "Show all stories",
                                onAction = { vm.selectSection(null) },
                            )
                        }
                    }
                } else {
                    item {
                        SectionHeader(
                            title = active?.label
                                ?: if (edition == "evening") "Evening Edition" else "Morning Edition",
                        )
                    }
                    item {
                        val first = stories.first()
                        val firstSavedFlow = remember(first.link) { vm.isSavedFlow(first.link) }
                        val firstSaved by firstSavedFlow.collectAsState(initial = false)
                        FeaturedCard(
                            story = first,
                            onClick = { onStoryClick(first) },
                            isSaved = firstSaved,
                            signedIn = isSignedIn,
                            onBookmarkClick = { onBookmark(first, firstSaved) },
                        )
                    }
                    items(stories.drop(1)) { story ->
                        val savedFlow = remember(story.link) { vm.isSavedFlow(story.link) }
                        val saved by savedFlow.collectAsState(initial = false)
                        NewsCard(
                            story = story,
                            onClick = { onStoryClick(story) },
                            isSaved = saved,
                            signedIn = isSignedIn,
                            onBookmarkClick = { onBookmark(story, saved) },
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
        item {
            // Pause / Resume lives on the timeline header: the same
            // switch as the ticker's own control, so pausing stops
            // the ticker advance AND the auto-refresh.
            SectionHeader(
                title = "Live now",
                actionLabel = if (livePaused) "Resume" else "Pause",
                onAction = { vm.setLivePaused(!livePaused) },
            )
        }
        when (val state = liveState) {
            is FeedState.Loading -> item { SkeletonList(count = 3) }
            is FeedState.Error -> item {
                ErrorState(message = state.message, onRetry = { vm.refresh() })
            }
            is FeedState.Data -> {
                val items = if (showAllLive) state.value else state.value.take(3)
                itemsIndexed(items) { index, live ->
                    LiveNowRow(
                        item = live,
                        onClick = { onLiveClick(live) },
                        isLast = index == items.lastIndex,
                    )
                }
                if (state.value.size > 3) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            // One button system (2026-12-01): the same
                            // gold-outline secondary, content-sized (the
                            // old OutlinedButton was transparent-container;
                            // the system secondary fills with surface).
                            // Same label, same onClick.
                            PortalOutlineButton(
                                text = if (showAllLive) "Show less" else "See all live updates",
                                onClick = { showAllLive = !showAllLive },
                                fillWidth = false,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
        item { SectionHeader(title = "Video briefings") }
        when (val state = videosState) {
            is FeedState.Loading -> item { SkeletonList(count = 2) }
            is FeedState.Error -> item {
                ErrorState(message = state.message, onRetry = { vm.refresh() })
            }
            is FeedState.Data -> {
                // Strip "Video" shows the whole daily list (briefings +
                // flashes — 8 live 2026-11-19); otherwise the home row
                // shows the pinned set (R-45): latest morning + evening
                // briefings first, then the newest flash + business
                // video — never just the manifest's first 3.
                val videos = if (selectedSection?.kind == DrawerSectionKind.VIDEO) {
                    state.value
                } else {
                    selectHomeVideos(state.value)
                }
                items(videos) { video ->
                    VideoCard(video = video, onClick = { handleVideoClick(video) })
                }
            }
        }
        // SECTIONS (Wave 2): Originals + Business. Originals render
        // only on Top Stories (no strip filter active — a filter means
        // "only this section"). Business renders on Top Stories AND on
        // the strip-Business view (R-22): the Business view used to hide
        // the markets ticker from the very view that advertises it.
        // They sit BELOW the video block on purpose: videoHeaderIndex
        // above counts the items above "Video briefings", and anything
        // inserted above it would shift the strip scroll target.
        if (selectedSection == null) {
            when (val state = originalsState) {
                is FeedState.Loading -> {}
                is FeedState.Error -> item {
                    ErrorState(message = state.message, onRetry = { vm.refresh() })
                }
                is FeedState.Data -> {
                    if (state.value.isNotEmpty()) {
                        item {
                            OriginalsSection(stories = state.value, onStoryClick = onStoryClick)
                        }
                    }
                }
            }
        }
        // R-22: in the strip-Business view the filtered feed already
        // owns the business stories — MarketsSection renders the ticker
        // line only there, so the stories are never listed twice. On
        // Top Stories it keeps its stories + ticker, as before.
        if (selectedSection == null ||
            selectedSection?.kind == DrawerSectionKind.MARKETS
        ) {
            marketsData?.let { markets ->
                item {
                    MarketsSection(
                        markets = markets,
                        onStoryClick = onStoryClick,
                        showStories = selectedSection == null,
                    )
                }
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
    }
}

/**
 * Breaking-video freshness (Build 42 video fix): a flash is BREAKING
 * for 6 hours — the same window breaking.json uses
 * (BREAKING_FRESH_MS) — then it is just a video in the list. Before
 * this, the newest flash kept its top card, red BREAKING badge and
 * UPDATE banner until a newer flash replaced it (Lee Majors flash
 * from 10:22 AM still shouting at 7:37 PM). The manifest carries no
 * timestamp, so the start is parsed from the id
 * ("2026-12-13-breaking-1022", Central); an unparseable id falls
 * back to "dated today (Central)".
 */
internal const val BREAKING_VIDEO_FRESH_MS: Long = 6L * 60 * 60 * 1000

internal fun breakingVideoStartMs(video: BriefingVideo): Long? {
    val match = Regex("^(\\d{4}-\\d{2}-\\d{2})-breaking-(\\d{2})(\\d{2})")
        .find(video.id) ?: return null
    return runCatching {
        LocalDateTime.parse(
            "${match.groupValues[1]}T${match.groupValues[2]}:${match.groupValues[3]}:00",
        ).atZone(ZoneId.of("America/Chicago")).toInstant().toEpochMilli()
    }.getOrNull()
}

internal fun isFreshBreakingVideo(
    video: BriefingVideo,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    if (!video.isBreaking) return false
    val start = breakingVideoStartMs(video)
    if (start == null) {
        val today = java.time.Instant.ofEpochMilli(nowMs)
            .atZone(ZoneId.of("America/Chicago")).toLocalDate().toString()
        return video.date == today
    }
    val age = nowMs - start
    // 15 min of clock skew either way; older than 6h is not breaking.
    return age >= -15L * 60 * 1000 && age <= BREAKING_VIDEO_FRESH_MS
}

/**
 * R-19 (2026-11-25): the newest FRESH breaking video in the
 * manifest, wherever it sits — NOT only when it is first. Pure (no
 * Android) so unit tests can cover it directly.
 */
internal fun newestBreakingVideo(
    videos: List<BriefingVideo>,
    nowMs: Long = System.currentTimeMillis(),
): BriefingVideo? =
    videos.firstOrNull { isFreshBreakingVideo(it, nowMs) }

/** The newest fresh breaking video the user has not seen yet. A stale
 * unseen flash never prompts — the UPDATE banner is for news, not
 * archaeology. */
internal fun newestUnseenBreakingVideo(
    videos: List<BriefingVideo>,
    seenId: String?,
    nowMs: Long = System.currentTimeMillis(),
): BriefingVideo? =
    videos.firstOrNull { it.id != seenId && isFreshBreakingVideo(it, nowMs) }

/**
 * R-45 (2026-11-25): the Home video row — the latest morning +
 * evening briefings pinned first, then the newest flash and the
 * newest business video. The old take(3) pushed the morning briefing
 * below the fold on a day with two flashes plus the midday business
 * video. At most 4 entries, deduped by id. Pure (no Android) so unit
 * tests can cover it directly.
 */
internal fun selectHomeVideos(
    videos: List<BriefingVideo>,
    nowMs: Long = System.currentTimeMillis(),
): List<BriefingVideo> {
    // Date gates (Build 42 video fix): the home row is TODAY's
    // briefings. Daily briefings may reach back to yesterday (the
    // evening edition before today's morning lands); business video
    // is same-day only — Friday's Market Close was still pinned on
    // Sunday; a flash must still be fresh (see above).
    val today = java.time.Instant.ofEpochMilli(nowMs)
        .atZone(ZoneId.of("America/Chicago")).toLocalDate()
    val yesterday = today.minusDays(1).toString()
    val todayText = today.toString()
    val morning = videos.firstOrNull {
        !it.isBreaking && it.edition.equals("morning", ignoreCase = true) &&
            it.date >= yesterday
    }
    val evening = videos.firstOrNull {
        !it.isBreaking && it.edition.equals("evening", ignoreCase = true) &&
            it.date >= yesterday
    }
    val flash = videos.firstOrNull { isFreshBreakingVideo(it, nowMs) }
    val business = videos.firstOrNull {
        it.isBusinessVideo && it.date == todayText
    }
    return listOfNotNull(morning, evening, flash, business).distinctBy { it.id }
}

/**
 * R-20 (2026-11-25): the fallback label for the edition switcher —
 * null when the stories on screen are the requested edition (or the
 * source is not known yet), else one plain sentence naming both.
 * Pure (no Android) so unit tests can cover it directly.
 */
internal fun editionFallbackNote(requestedEdition: String, sourceEdition: String?): String? {
    if (sourceEdition == null || sourceEdition == requestedEdition) return null
    val requestedLabel = if (requestedEdition == "evening") "evening" else "morning"
    return if (sourceEdition == "latest") {
        "Showing the latest stories — the $requestedLabel edition isn't out yet."
    } else {
        val sourceLabel = if (sourceEdition == "evening") "evening" else "morning"
        "Showing the $sourceLabel edition — the $requestedLabel edition isn't out yet."
    }
}

/**
 * Stories shown for the active strip section (null = Top Stories =
 * the whole edition, unfiltered). STORIES and MARKETS both filter by
 * the edition JSON's lowercase `section` value — the Business strip
 * entry filters to "business".
 */
private fun visibleStoriesFor(stories: List<Story>, active: DrawerSection?): List<Story> {
    val wanted: String? = if (active != null &&
        (active.kind == DrawerSectionKind.STORIES || active.kind == DrawerSectionKind.MARKETS)
    ) {
        active.storySection
    } else {
        null
    } ?: return stories
    val filtered = stories.filter { it.section.lowercase() == wanted }
    // Sports: results/recaps lead, betting/odds pieces sort last
    // (web rule, 2026-12-13 — an odds story led Sports while the
    // Lions were playing). Stable sort keeps edition order inside
    // each group.
    return if (wanted == "sports") {
        filtered.sortedBy { if (isBettingStory(it.title)) 1 else 0 }
    } else {
        filtered
    }
}

// ---------------------------------------------------------------------------
// Section strip model — moved here from SectionsDrawer.kt in the
// 2026-12-01 UI upgrade, when the modal drawer became the horizontal
// strip. Labels + order are AUTHORITATIVE from the website drawer,
// verified live 2026-11-19 against both edition JSONs
// (edition-morning.json + edition-evening.json, 15 stories each):
// - Top Stories -> the whole edition, unfiltered (the website's
//   topSection is the top of the page, not a story filter).
// - Business -> the edition's Business section (its story carries
//   section "business") + the atAGlance.markets strip.
// - Weather -> the Weather screen (NWS, per-ZIP).
// - Video -> the daily videos list from the briefing manifest.
// - Oklahoma -> section "local"; Culture -> "culture"; Sports ->
//   "sports"; Tech -> "tech"; Faith -> "faith"; Science -> "science".
// - Entertainment -> "entertainment"; Gaming -> "gaming";
//   Fashion -> "fashion" (R-02, 2026-11-24: the website drawer does
//   not list these three, but the app must — without a row they were
//   reachable only by guessing a search query).
// - Saved is deliberately not listed (it lives in the bottom bar).
// ---------------------------------------------------------------------------

enum class DrawerSectionKind {
    /** Whole edition, no filter (Top Stories). */
    ALL,

    /** Filter Home to one edition section's stories. */
    STORIES,

    /** Business view: the Business section's stories + markets strip. */
    MARKETS,

    /** Show the full daily videos list on Home. */
    VIDEO,

    /** Navigate to the Weather screen. */
    WEATHER,
}

data class DrawerSection(
    val label: String,
    val kind: DrawerSectionKind,
    /** Lowercase `section` value in edition-JSON stories, for STORIES/MARKETS. */
    val storySection: String? = null,
)

val DRAWER_SECTIONS: List<DrawerSection> = listOf(
    DrawerSection("Top Stories", DrawerSectionKind.ALL),
    // Build 43: hard-news rows right after Top Stories, before
    // Culture/Sports (web row order).
    DrawerSection("World", DrawerSectionKind.STORIES, "world"),
    DrawerSection("National & Politics", DrawerSectionKind.STORIES, "politics"),
    DrawerSection("Business", DrawerSectionKind.MARKETS, "business"),
    DrawerSection("Weather", DrawerSectionKind.WEATHER),
    DrawerSection("Video", DrawerSectionKind.VIDEO),
    DrawerSection("Oklahoma", DrawerSectionKind.STORIES, "local"),
    DrawerSection("Culture", DrawerSectionKind.STORIES, "culture"),
    DrawerSection("Sports", DrawerSectionKind.STORIES, "sports"),
    DrawerSection("Tech", DrawerSectionKind.STORIES, "tech"),
    DrawerSection("Faith", DrawerSectionKind.STORIES, "faith"),
    DrawerSection("Science", DrawerSectionKind.STORIES, "science"),
    DrawerSection("Entertainment", DrawerSectionKind.STORIES, "entertainment"),
    DrawerSection("Gaming", DrawerSectionKind.STORIES, "gaming"),
    DrawerSection("Fashion", DrawerSectionKind.STORIES, "fashion"),
)

/**
 * Strip chips for the stories on screen: the fixed drawer plus a
 * generic chip for every section id this build does not know, in
 * first-seen order. Unknown sections render and stay browsable —
 * they are never silently dropped (Build 43 rule).
 */
internal fun drawerSectionsFor(stories: List<Story>): List<DrawerSection> {
    val known = DRAWER_SECTIONS.mapNotNull { it.storySection }.toSet() +
        SettingsStore.ALL_SECTIONS
    val extras = stories.map { it.section.lowercase() }
        .filter { it.isNotBlank() && it !in known }
        .distinct()
        .map { sec ->
            DrawerSection(
                label = sec.replace('-', ' ').replace('_', ' ')
                    .replaceFirstChar { it.uppercaseChar() },
                kind = DrawerSectionKind.STORIES,
                storySection = sec,
            )
        }
    return DRAWER_SECTIONS + extras
}

@Composable
private fun SectionStrip(
    sections: List<DrawerSection>,
    selected: DrawerSection,
    onSelect: (DrawerSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Premium section nav (web .desknav): quiet text tabs on a
    // hairline, selected = gold text + gold underline. No chips.
    Column(modifier = modifier.fillMaxWidth()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(sections) { section ->
                val isSelected = section == selected
                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable { onSelect(section) }
                        .padding(top = 12.dp),
                ) {
                    Text(
                        text = section.label,
                        style = StarBrookType.label.copy(fontSize = 14.sp),
                        color = if (isSelected) StarBrookColors.gold
                        else StarBrookColors.textSecondary,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                if (isSelected) StarBrookColors.gold
                                else androidx.compose.ui.graphics.Color.Transparent,
                            ),
                    )
                }
            }
        }
        HorizontalDivider(color = StarBrookColors.border, thickness = 1.dp)
    }
}

/** A magnifier glyph, drawn — no icon-font dependency. */
@Composable
private fun SearchGlyph(modifier: Modifier = Modifier) {
    val color = StarBrookColors.textSecondary
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, radius = size.width * 0.30f, center = Offset(size.width * 0.42f, size.height * 0.42f), style = stroke)
        drawLine(
            color,
            Offset(size.width * 0.64f, size.height * 0.64f),
            Offset(size.width * 0.86f, size.height * 0.86f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun EditionSwitcher(
    edition: String,
    onSelect: (String) -> Unit,
) {
    // Premium: quiet edition tabs — gold underline on the active
    // edition, 48dp touch height, no pills.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        for ((key, label) in listOf("morning" to "Morning Edition", "evening" to "Evening Edition")) {
            val selected = edition == key
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable { onSelect(key) }
                    .padding(top = 10.dp),
            ) {
                Text(
                    text = label,
                    style = StarBrookType.label.copy(fontSize = 14.sp),
                    color = if (selected) StarBrookColors.gold
                    else StarBrookColors.textSecondary,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            if (selected) StarBrookColors.gold
                            else androidx.compose.ui.graphics.Color.Transparent,
                        ),
                )
            }
        }
    }
}

/**
 * "New breaking video" update prompt (2026-11-23, Nvidia gap): the
 * visible Update affordance for breaking content. Gold, one row, the
 * whole row taps through to play the flash. Shows only while the
 * newest breaking video is unseen — once played, the id is persisted
 * and the banner never re-prompts for it.
 */
@Composable
private fun NewBreakingVideoBanner(
    video: BriefingVideo,
    onWatch: () -> Unit,
) {
    // Premium: gold rule + quiet row — the update is unmissable
    // without a gold slab shouting over the lead.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onWatch),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(StarBrookColors.gold),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "UPDATE — NEW BREAKING VIDEO",
                    style = StarBrookType.kicker,
                    color = StarBrookColors.gold,
                    maxLines = 1,
                )
                Text(
                    text = video.title,
                    style = StarBrookType.title.copy(fontSize = 18.sp, lineHeight = 24.sp),
                    color = StarBrookColors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "▶ Watch",
                style = StarBrookType.label.copy(fontSize = 13.sp),
                color = StarBrookColors.gold,
                maxLines = 1,
            )
        }
        HorizontalDivider(color = StarBrookColors.border, thickness = 1.dp)
    }
}
