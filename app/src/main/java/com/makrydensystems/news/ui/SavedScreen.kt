package com.makrydensystems.news.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.components.EmptyState
import com.makrydensystems.news.ui.components.NewsCard
import com.makrydensystems.news.ui.components.PortalOutlineButton
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private class SavedViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.newsRepository
    private val portalRepo = container.portalRepository

    val saved = repo.savedFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val refreshing = MutableStateFlow(false)

    /** Last pull-to-refresh sync outcome, in plain words. Null
     * until the reader pulls; a failed sync is said out loud here
     * instead of leaving the "synced" header standing as a lie. */
    val syncMessage = MutableStateFlow<String?>(null)

    /** Unsave from the Shelf itself. The Room flow re-emits and the
     * row leaves the list; the edition cache is untouched. */
    fun unsave(link: String) {
        viewModelScope.launch { repo.unsaveStory(link) }
    }

    /**
     * Pull-to-refresh re-syncs the edition cache the Shelf opens into
     * and converges with the account Shelf on Cloudflare (web saves
     * arrive here without opening the Portal first). The outcome is
     * shown under the header — success and failure both, in plain
     * words; local saves are never touched by a failed sync.
     */
    fun refresh() {
        viewModelScope.launch {
            if (refreshing.value) return@launch
            refreshing.value = true
            try {
                runCatching { repo.refreshAll() }
                syncMessage.value = runCatching { portalRepo.syncShelf() }
                    .getOrNull()?.userMessage
                    ?: "Couldn't sync your Shelf — your saves are safe " +
                    "on this device and will sync later."
            } finally {
                refreshing.value = false
            }
        }
    }
}

/**
 * Shelf — local Room cache, renders instantly offline; signed-in
 * saves sync to the account Shelf on Cloudflare (free, no login
 * to read).
 *
 * LIST DIAGNOSIS (2026-11-19): the list wiring itself traces clean —
 * [com.makrydensystems.news.data.NewsRepository.savedFlow] reads the
 * `saved_stories` Room table and the LazyColumn renders it, and
 * [com.makrydensystems.news.data.NewsRepository.saveStory] writes it
 * from the read view. What made the Shelf read empty in practice:
 * the empty state promised "Tap the bookmark on any story", but no
 * story card in the app has a bookmark — the only save control is
 * "Save to your Shelf" at the bottom of the read view. The copy below
 * now describes the real path. (Opening a saved story is the
 * ReadViewModel's job — it can only find stories still in today's
 * editions; the Shelf passes the saved item's URL through unchanged,
 * see MainActivity's `story?link=` navigation, which already encodes
 * the saved story's link + title.)
 *
 * [signedIn] is passed by MainActivity from the portal session;
 * the header below names where saves live (this device vs the
 * account) and, after a pull-to-refresh, whether the last sync
 * actually landed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen(
    container: AppContainer,
    onStoryClick: (Story) -> Unit,
    modifier: Modifier = Modifier,
    signedIn: Boolean = false,
) {
    val vm: SavedViewModel = viewModel(
        factory = viewModelFactory { initializer { SavedViewModel(container) } },
    )
    val saved by vm.saved.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val syncMessage by vm.syncMessage.collectAsState()
    val pullState = rememberPullToRefreshState()

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { vm.refresh() },
        state = pullState,
        modifier = modifier.fillMaxSize().background(StarBrookColors.background),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = refreshing,
                containerColor = StarBrookColors.surface,
                color = StarBrookColors.gold,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (!signedIn) {
                            "Saved on this device only until you sign in. " +
                                "Sign in and these move to your Shelf on every device."
                        } else {
                            "Your Shelf — synced to your Makryden account, " +
                                "on every device. Pull down to sync now."
                        },
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                    )
                    if (syncMessage != null) {
                        Text(
                            text = syncMessage!!,
                            style = StarBrookType.caption,
                            color = StarBrookColors.gold,
                        )
                    }
                }
            }
            if (saved.isEmpty()) {
                item {
                    EmptyState(
                        title = "Nothing saved yet",
                        body = "Open any story, then tap 'Save to your Shelf' at the bottom of the article to keep it here.",
                    )
                }
            } else {
                items(saved, key = { it.link }) { story ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NewsCard(story = story, onClick = { onStoryClick(story) })
                        // Lane B: older saves from sources StarBrook
                        // no longer carries (NYT/AP/CNBC…) with no
                        // stored copy may not open — say so on the
                        // card instead of listing them as normal
                        // unread stories that dead-end. A stored
                        // copy reads offline and says that instead.
                        // Nothing is auto-deleted; Remove is the
                        // reader's call.
                        val hardSource = story.source.trim().lowercase() in
                            setOf("the new york times", "new york times",
                                "associated press", "ap", "cnbc",
                                "bloomberg", "bloomberg markets",
                                "marketwatch")
                        if (hardSource && story.body.isNullOrBlank()) {
                            Text(
                                text = "Older save — may not open in StarBrook. " +
                                    "If it won't open, Remove clears it.",
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        } else if (hardSource) {
                            Text(
                                text = "Saved copy — reads in StarBrook, even offline.",
                                style = StarBrookType.caption,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                        // One quiet row action (premium): remove is
                        // secondary to reading — same label, same tap.
                        Text(
                            text = "Remove from Shelf",
                            style = StarBrookType.label.copy(fontSize = 13.sp),
                            color = StarBrookColors.textSecondary,
                            modifier = Modifier
                                .clickable { vm.unsave(story.link) }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
