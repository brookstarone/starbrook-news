package com.makrydensystems.news.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makrydensystems.news.data.FollowLogic
import com.makrydensystems.news.data.FollowStore
import com.makrydensystems.news.data.FollowSync
import com.makrydensystems.news.data.SettingsStore
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.launch

/**
 * My StarBrook (lane D) — app parity with web /my/.
 * One follow system: sections (mirrored into the existing section
 * toggles, so home and My StarBrook never disagree), topics, teams,
 * tickers, places, live stories. Your 60 Seconds is a finite
 * briefing with a finish line. The Shelf stays the one save spot —
 * this screen links to it, it does not fork it.
 * Promise copy is FollowLogic.PROMISE, identical on web and app.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyStarBrookScreen(
    container: AppContainer,
    onStoryClick: (Story) -> Unit,
    onOpenShelf: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = container.settingsStore
    val scope = rememberCoroutineScope()
    val followsJson by settings.followsJsonFlow.collectAsState(initial = null)
    val stories by container.newsRepository.cachedStoriesFlow()
        .collectAsState(initial = emptyList())
    val store = remember(followsJson) { FollowLogic.fromJson(followsJson) }
    val briefing = remember(stories, store) {
        FollowLogic.your60(stories, store.follows)
    }
    // CHECKING, not LOCAL: claiming "sign in to sync" for the first
    // second — before the account check answers — was a false state
    // for every signed-in reader.
    var syncState by remember { mutableStateOf(FollowSync.State.CHECKING) }
    var draft by remember { mutableStateOf("") }
    var draftKind by remember { mutableStateOf("topic") }

    val sync = remember {
        FollowSync(container.okHttpClient, container.portalAuth, settings)
    }
    LaunchedEffect(Unit) { syncState = sync.sync() }

    fun persist(next: FollowStore) {
        scope.launch {
            settings.setFollowsJson(FollowLogic.toJson(next))
            syncState = sync.pushCurrent()
            // Live-story follows also refresh the FCM registration so
            // follow-story alerts can reach this phone (lane D patch
            // to FcmRegistrar carries liveSlugs).
            container.fcmRegistrar.ensureRegistered()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "My StarBrook",
                    style = StarBrookType.display.copy(fontSize = 32.sp, lineHeight = 36.sp),
                    color = StarBrookColors.textPrimary,
                )
                Text(
                    FollowLogic.PROMISE,
                    style = StarBrookType.bodySmall.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = StarBrookColors.textSecondary,
                )
                Text(
                    when (syncState) {
                        FollowSync.State.CHECKING ->
                            "Follows are saved on this device. " +
                                "Checking account sync…"
                        FollowSync.State.SYNCED ->
                            "Signed in — your follows sync to your " +
                                "Makryden account."
                        FollowSync.State.UNAVAILABLE ->
                            "Follows are saved on this device. Account " +
                                "sync couldn't finish just now — they'll " +
                                "sync next time it can reach your account."
                        FollowSync.State.LOCAL ->
                            "Follows are saved on this device. Sign in " +
                                "to sync them to your Makryden account."
                    },
                    color = StarBrookColors.textSecondary,
                )
            }
        }
        item {
            com.makrydensystems.news.ui.components.SectionHeader(
                title = if (briefing.personalized) "Your 60 Seconds"
                else "Your 60 Seconds — top of the edition",
            )
        }
        items(briefing.items) { item ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStoryClick(item.story) }
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        item.story.title,
                        style = StarBrookType.title.copy(fontSize = 19.sp, lineHeight = 25.sp),
                        color = StarBrookColors.textPrimary,
                    )
                    Text(
                        item.reasons.joinToString(" · ") +
                            " — " + item.story.source,
                        style = StarBrookType.caption.copy(fontSize = 13.sp),
                        color = StarBrookColors.gold,
                    )
                }
                androidx.compose.material3.HorizontalDivider(
                    color = StarBrookColors.border, thickness = 1.dp,
                )
            }
        }
        item {
            Text(
                "That's it — you're caught up in about " +
                    "${briefing.estSeconds} seconds.",
                color = StarBrookColors.textSecondary,
            )
        }
        item {
            com.makrydensystems.news.ui.components.SectionHeader(title = "Sections")
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (section in SettingsStore.ALL_SECTIONS.sorted()) {
                    val on = store.follows.any {
                        it.kind == "section" && it.id == section
                    }
                    // Quiet follow toggle: gold ✓ when on, dim when
                    // off — no Material chip boxes (premium).
                    Text(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable {
                            val now = System.currentTimeMillis()
                            val next = if (on) {
                                FollowLogic.remove(
                                    store, "section", section, now,
                                )
                            } else {
                                FollowLogic.add(
                                    store, "section", section, now,
                                )
                            }
                            // Unify with the existing section toggles:
                            // following a section turns its home row
                            // on; unfollowing turns it off. One truth.
                            scope.launch {
                                settings.setSectionEnabled(section, !on)
                            }
                            persist(next)
                            }
                            .padding(vertical = 12.dp),
                        text = (if (on) "✓ " else "") +
                            (FollowLogic.SECTION_LABELS[section]
                                ?: section),
                        style = StarBrookType.label.copy(fontSize = 14.sp),
                        color = if (on) StarBrookColors.gold
                        else StarBrookColors.textSecondary,
                    )
                }
            }
        }
        item {
            com.makrydensystems.news.ui.components.SectionHeader(title = "Following")
        }
        items(store.follows.filter { it.kind != "section" }) { follow ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(follow.label, color = StarBrookColors.textPrimary)
                Text(
                    "Unfollow",
                    color = StarBrookColors.gold,
                    modifier = Modifier
                        .clickable {
                            persist(
                                FollowLogic.remove(
                                    store, follow.kind, follow.id,
                                    System.currentTimeMillis(),
                                ),
                            )
                        }
                        .padding(8.dp),
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    for (kind in listOf("topic", "team", "ticker", "place")) {
                        Text(
                            text = (if (draftKind == kind) "✓ " else "") +
                                kind.replaceFirstChar { it.uppercase() },
                            style = StarBrookType.label.copy(fontSize = 14.sp),
                            color = if (draftKind == kind) StarBrookColors.gold
                            else StarBrookColors.textSecondary,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable { draftKind = kind }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Follow a $draftKind") },
                    placeholder = {
                        Text("e.g. Oklahoma City, Lions, AAPL")
                    },
                    shape = com.makrydensystems.news.ui.theme.StarBrookShapes.chip,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StarBrookColors.gold,
                        unfocusedBorderColor = StarBrookColors.border,
                        focusedTextColor = StarBrookColors.textPrimary,
                        unfocusedTextColor = StarBrookColors.textPrimary,
                        cursorColor = StarBrookColors.gold,
                        focusedLabelColor = StarBrookColors.textSecondary,
                        unfocusedLabelColor = StarBrookColors.textSecondary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                com.makrydensystems.news.ui.components.PortalGoldButton(
                    text = "Follow",
                    onClick = {
                        val label = draft.trim()
                        if (label.isNotEmpty()) {
                            persist(
                                FollowLogic.add(
                                    store, draftKind, label,
                                    System.currentTimeMillis(),
                                ),
                            )
                            draft = ""
                        }
                    },
                )
                Text(
                    "Tickers you follow join your Markets watchlist. " +
                        "Saved stories live on your Shelf — the one " +
                        "save spot.",
                    color = StarBrookColors.textSecondary,
                )
                com.makrydensystems.news.ui.components.PortalOutlineButton(
                    text = "Open your Shelf",
                    onClick = onOpenShelf,
                )
            }
        }
    }
}
