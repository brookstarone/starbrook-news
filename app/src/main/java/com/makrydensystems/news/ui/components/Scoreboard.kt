package com.makrydensystems.news.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.makrydensystems.news.data.SCORE_LEAGUES
import com.makrydensystems.news.data.SCORES_REFRESH_MS
import com.makrydensystems.news.data.ScoreGame
import com.makrydensystems.news.data.ScoresPayload
import com.makrydensystems.news.data.ScoresRepository
import com.makrydensystems.news.data.relevantGames
import com.makrydensystems.news.data.scoreDateMs
import com.makrydensystems.news.data.scoreLeague
import com.makrydensystems.news.data.scoresIntentGames
import com.makrydensystems.news.data.scoresStale
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live scoreboard — app parity with the web Sports section
 * (2026-12-13): league tabs, live games first, then upcoming, then
 * finals; team logos, records, big scores, quarter/clock, down &
 * distance, possession dot, red-zone flag, broadcast. Tap a game
 * for venue / watch / last play. Auto-refresh every 45s while on
 * screen; "Updated h:mm:ss" always shown; stale data is labeled
 * and drops the LIVE mark — never fake, never live-when-dead.
 * Data: ScoresRepository (/api/scores proxy, ESPN fallback).
 *
 * [fixedLeagueId] pins one league with no tabs (search intent);
 * [intentQuery] filters to the queried team's games in that mode.
 */
@Composable
fun Scoreboard(
    repository: ScoresRepository,
    modifier: Modifier = Modifier,
    fixedLeagueId: String? = null,
    intentQuery: String? = null,
) {
    var current by remember(fixedLeagueId) { mutableStateOf(fixedLeagueId ?: "nfl") }
    val cache = remember { mutableStateMapOf<String, ScoresPayload>() }
    var lastOk by remember { mutableLongStateOf(0L) }
    var loadFailed by remember(current) { mutableStateOf(false) }
    var retryTick by remember { mutableStateOf(0) }
    // One LazyColumn item must not carry the whole 14-game slate:
    // taller than the viewport it reads as truncated (only the live
    // game visible). Show the first six, expand on tap.
    var showAll by remember(current) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(current, retryTick) {
        while (true) {
            try {
                val payload = repository.fetch(current)
                cache[current] = payload
                lastOk = payload.fetchedAtMs
                loadFailed = false
            } catch (_: Exception) {
                // Keep the last good payload; staleness labels it.
                // With no payload at all this flips the card from
                // endless Loading to an honest error + Retry.
                loadFailed = true
            }
            now = System.currentTimeMillis()
            delay(SCORES_REFRESH_MS)
        }
    }
    // Probe the other leagues once so empty tabs hide (web rule:
    // a league with no games in the window does not show a tab,
    // unless it is the selected one).
    LaunchedEffect(fixedLeagueId) {
        if (fixedLeagueId != null) return@LaunchedEffect
        for (league in SCORE_LEAGUES) {
            if (league.id == current || cache.containsKey(league.id)) continue
            try {
                cache[league.id] = repository.fetch(league.id)
            } catch (_: Exception) {
                // Unknown stays visible until proven empty.
            }
        }
    }

    val data = cache[current]
    val stale = scoresStale(lastOk, now)
    val allGames = data?.let { relevantGames(it.games, now, ::scoreDateMs) } ?: emptyList()
    val games = if (intentQuery != null) scoresIntentGames(intentQuery, allGames) else allGames
    // Search intent with no matching game today = no card at all.
    if (intentQuery != null && data != null && games.isEmpty()) return
    val anyLive = games.any { it.state == "in" }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = StarBrookShapes.card,
        color = StarBrookColors.surface,
        border = BorderStroke(StarBrookBorders.card, StarBrookColors.border),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Scoreboard",
                    style = StarBrookType.headline,
                    color = StarBrookColors.textPrimary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (anyLive && !stale) {
                    Text(
                        text = "● LIVE",
                        style = StarBrookType.label,
                        color = StarBrookColors.liveRed,
                    )
                }
                Text(
                    text = if (lastOk > 0) "Updated ${clockTime(lastOk, withSeconds = true)}"
                    else "Loading scores…",
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                )
            }
            if (fixedLeagueId == null) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (league in SCORE_LEAGUES) {
                        val known = cache[league.id]
                        val hasGames = known == null ||
                            relevantGames(known.games, now, ::scoreDateMs).isNotEmpty()
                        if (league.id != current && !hasGames) continue
                        val selected = league.id == current
                        Surface(
                            shape = StarBrookShapes.chip,
                            color = if (selected) StarBrookColors.gold
                            else StarBrookColors.surfaceVariant,
                            border = BorderStroke(
                                StarBrookBorders.gold,
                                if (selected) StarBrookColors.gold else StarBrookColors.border,
                            ),
                            modifier = Modifier.clickable {
                                current = league.id
                                expanded.clear()
                            },
                        ) {
                            Text(
                                text = league.label,
                                style = StarBrookType.label,
                                color = if (selected) StarBrookColors.onGold
                                else StarBrookColors.textSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            if (stale && lastOk > 0) {
                Text(
                    text = "Scores may be delayed — last update " +
                        "${clockTime(lastOk, withSeconds = false)}. Retrying automatically.",
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                )
            }
            if (games.isEmpty()) {
                if (data == null && loadFailed) {
                    Text(
                        text = "Couldn't load scores — check your connection. " +
                            "Retrying automatically.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                    Surface(
                        shape = StarBrookShapes.chip,
                        color = StarBrookColors.surfaceVariant,
                        border = BorderStroke(
                            StarBrookBorders.gold, StarBrookColors.border,
                        ),
                        modifier = Modifier.clickable { retryTick++ },
                    ) {
                        Text(
                            text = "Retry now",
                            style = StarBrookType.label,
                            color = StarBrookColors.textPrimary,
                            modifier = Modifier.padding(
                                horizontal = 12.dp, vertical = 8.dp,
                            ),
                        )
                    }
                } else {
                    Text(
                        text = if (data != null)
                            "No ${scoreLeague(current).label} games today."
                        else "Loading today's games…",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
            } else {
                val visibleGames =
                    if (showAll || intentQuery != null) games else games.take(6)
                for (game in visibleGames) {
                    GameRow(
                        game = game,
                        expanded = expanded[game.id] == true,
                        onToggle = { expanded[game.id] = expanded[game.id] != true },
                    )
                }
            }
            if (intentQuery == null && games.size > 6) {
                Surface(
                    shape = StarBrookShapes.chip,
                    color = StarBrookColors.surfaceVariant,
                    border = BorderStroke(
                        StarBrookBorders.gold, StarBrookColors.border,
                    ),
                    modifier = Modifier.clickable { showAll = !showAll },
                ) {
                    Text(
                        text = if (showAll) "Show fewer games"
                        else "Show all ${games.size} games",
                        style = StarBrookType.label,
                        color = StarBrookColors.textPrimary,
                        modifier = Modifier.padding(
                            horizontal = 12.dp, vertical = 8.dp,
                        ),
                    )
                }
            }
            Text(
                text = "Scores from ESPN, refreshed every 45 seconds. " +
                    "Tap a game for venue, broadcast and last play.",
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
            )
        }
    }
}

@Composable
private fun GameRow(game: ScoreGame, expanded: Boolean, onToggle: () -> Unit) {
    val live = game.state == "in"
    val done = game.state == "post"
    val hi = game.teams.maxOfOrNull { it.score.toIntOrNull() ?: 0 } ?: 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val whenText = if (game.state == "pre") {
                scoreDateMs(game.date)?.let {
                    SimpleDateFormat("EEE h:mm a", Locale.US).format(Date(it))
                } ?: game.detail
            } else {
                game.detail
            }
            Text(
                text = (if (live) "● Live · " else "") + whenText,
                style = StarBrookType.caption,
                color = if (live) StarBrookColors.liveRed else StarBrookColors.textSecondary,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (game.broadcast.isNotBlank() && !expanded) {
                Text(
                    text = game.broadcast,
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                )
            }
        }
        for (team in game.teams) {
            val losing = (live || done) && (team.score.toIntOrNull() ?: 0) < hi
            val poss = live && game.possession.isNotEmpty() && game.possession == team.id
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (team.logo.isNotBlank()) {
                    AsyncImage(
                        model = team.logo,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Text(
                    text = team.name +
                        (if (poss) " ●" else "") +
                        (if (team.record.isNotBlank()) "  ${team.record}" else ""),
                    style = StarBrookType.body,
                    color = if (losing) StarBrookColors.textSecondary
                    else StarBrookColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (game.state == "pre") "–" else team.score,
                    style = StarBrookType.headline,
                    color = if (losing) StarBrookColors.textSecondary
                    else StarBrookColors.textPrimary,
                )
            }
        }
        if (live && game.situation.isNotBlank()) {
            Text(
                text = game.situation + if (game.redZone) " · Red zone" else "",
                style = StarBrookType.caption,
                color = StarBrookColors.gold,
            )
        }
        if (expanded) {
            val lines = buildList {
                if (game.venue.isNotBlank()) add(game.venue)
                if (game.broadcast.isNotBlank()) add("Watch: ${game.broadcast}")
                if (game.lastPlay.isNotBlank()) add("Last play: ${game.lastPlay}")
            }
            for (line in lines) {
                Text(
                    text = line,
                    style = StarBrookType.bodySmall,
                    color = StarBrookColors.textSecondary,
                )
            }
        }
    }
}

private fun clockTime(ms: Long, withSeconds: Boolean): String =
    SimpleDateFormat(if (withSeconds) "h:mm:ss a" else "h:mm a", Locale.US)
        .format(Date(ms))
