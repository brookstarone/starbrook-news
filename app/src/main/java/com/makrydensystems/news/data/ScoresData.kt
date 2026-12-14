package com.makrydensystems.news.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Scoreboard fetching: the StarBrook edge proxy first
 * (https://starbrooknews.com/api/scores?league= — one cached ESPN
 * fetch serves every reader, the same source the website's Sports
 * section uses), direct ESPN as fallback when the proxy fails.
 * Both normalize to [ScoresPayload]. Failures throw; the UI keeps
 * the last good payload and labels it stale, never fake-live.
 */
class ScoresRepository(client: OkHttpClient) {

    // Bounded per call (Build 42 video fix): a hung proxy/ESPN socket
    // must fail in seconds so the fallback (or the UI error state)
    // engages — never an endless "Loading today's games…".
    private val client: OkHttpClient = client.newBuilder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun fetch(leagueId: String): ScoresPayload = withContext(Dispatchers.IO) {
        val league = scoreLeague(leagueId)
        try {
            val body = getText("${StarBrookApi.SCORES_PROXY}?league=${league.id}")
            parseProxyPayload(league.id, body, json)
        } catch (proxyError: Exception) {
            val body = getText(
                "https://site.api.espn.com/apis/site/v2/sports/" +
                    "${league.espnPath}/scoreboard"
            )
            parseEspnPayload(league.id, body, json, System.currentTimeMillis())
        }
    }

    private fun getText(url: String): String {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            return response.body?.string() ?: throw IOException("Empty response for $url")
        }
    }
}

/** ISO-8601 instant to epoch ms, null when unparseable. */
fun scoreDateMs(iso: String): Long? =
    try {
        Instant.parse(iso).toEpochMilli()
    } catch (_: Exception) {
        null
    }

// --- Proxy shape: {league, fetchedAt, source, games:[...]} ---------

@Serializable
private data class ProxyTeam(
    val abbr: String = "",
    val name: String = "",
    val logo: String = "",
    val score: String = "",
    val home: Boolean = false,
    val record: String = "",
    val winner: Boolean = false,
    val id: String = "",
)

@Serializable
private data class ProxyGame(
    val id: String = "",
    val name: String = "",
    val date: String = "",
    val state: String = "",
    val detail: String = "",
    val teams: List<ProxyTeam> = emptyList(),
    val situation: String = "",
    val possession: String = "",
    val redZone: Boolean = false,
    val lastPlay: String = "",
    val venue: String = "",
    val broadcast: String = "",
    val link: String = "",
)

@Serializable
private data class ProxyPayload(
    val league: String = "",
    val fetchedAt: Long = 0L,
    val games: List<ProxyGame> = emptyList(),
)

internal fun parseProxyPayload(leagueId: String, body: String, json: Json): ScoresPayload {
    val parsed = json.decodeFromString<ProxyPayload>(body)
    return ScoresPayload(
        league = parsed.league.ifBlank { leagueId },
        fetchedAtMs = if (parsed.fetchedAt > 0) parsed.fetchedAt else System.currentTimeMillis(),
        games = parsed.games.map { g ->
            ScoreGame(
                id = g.id, name = g.name, date = g.date, state = g.state,
                detail = g.detail,
                teams = g.teams.map { t ->
                    ScoreTeam(
                        abbr = t.abbr, name = t.name, logo = t.logo,
                        score = t.score, home = t.home, record = t.record,
                        winner = t.winner, id = t.id,
                    )
                },
                situation = g.situation, possession = g.possession,
                redZone = g.redZone, lastPlay = g.lastPlay,
                venue = g.venue, broadcast = g.broadcast, link = g.link,
            )
        },
    )
}

// --- ESPN direct shape (fallback; mirrors the proxy's trimming) ----

@Serializable
private data class EspnTeamInfo(
    val id: String = "",
    val abbreviation: String = "",
    val shortDisplayName: String = "",
    val displayName: String = "",
    val logo: String = "",
)

@Serializable
private data class EspnRecord(val summary: String = "")

@Serializable
private data class EspnCompetitor(
    val team: EspnTeamInfo = EspnTeamInfo(),
    val score: String = "",
    val homeAway: String = "",
    val winner: Boolean = false,
    val records: List<EspnRecord> = emptyList(),
)

@Serializable
private data class EspnLastPlay(val text: String = "")

@Serializable
private data class EspnSituation(
    val downDistanceText: String = "",
    val possession: String = "",
    val isRedZone: Boolean = false,
    val lastPlay: EspnLastPlay? = null,
)

@Serializable
private data class EspnVenue(val fullName: String = "")

@Serializable
private data class EspnBroadcast(val names: List<String> = emptyList())

@Serializable
private data class EspnCompetition(
    val competitors: List<EspnCompetitor> = emptyList(),
    val situation: EspnSituation? = null,
    val venue: EspnVenue? = null,
    val broadcasts: List<EspnBroadcast> = emptyList(),
)

@Serializable
private data class EspnStatusType(val state: String = "", val shortDetail: String = "")

@Serializable
private data class EspnStatus(val type: EspnStatusType = EspnStatusType())

@Serializable
private data class EspnLink(val rel: List<String> = emptyList(), val href: String = "")

@Serializable
private data class EspnEvent(
    val id: String = "",
    val name: String = "",
    val date: String = "",
    val status: EspnStatus = EspnStatus(),
    val competitions: List<EspnCompetition> = emptyList(),
    val links: List<EspnLink> = emptyList(),
)

@Serializable
private data class EspnPayload(val events: List<EspnEvent> = emptyList())

internal fun parseEspnPayload(
    leagueId: String,
    body: String,
    json: Json,
    fetchedAtMs: Long,
): ScoresPayload {
    val parsed = json.decodeFromString<EspnPayload>(body)
    return ScoresPayload(
        league = leagueId,
        fetchedAtMs = fetchedAtMs,
        games = parsed.events.map { e ->
            val c = e.competitions.firstOrNull() ?: EspnCompetition()
            val sit = c.situation
            ScoreGame(
                id = e.id,
                name = e.name,
                date = e.date,
                state = e.status.type.state,
                detail = e.status.type.shortDetail,
                teams = c.competitors.map { x ->
                    ScoreTeam(
                        abbr = x.team.abbreviation,
                        name = x.team.shortDisplayName.ifBlank { x.team.displayName },
                        logo = x.team.logo,
                        score = x.score,
                        home = x.homeAway == "home",
                        record = x.records.firstOrNull()?.summary ?: "",
                        winner = x.winner,
                        id = x.team.id,
                    )
                }.sortedBy { if (it.home) 1 else 0 },
                situation = sit?.downDistanceText ?: "",
                possession = sit?.possession ?: "",
                redZone = sit?.isRedZone ?: false,
                lastPlay = sit?.lastPlay?.text ?: "",
                venue = c.venue?.fullName ?: "",
                broadcast = c.broadcasts.firstOrNull()?.names?.joinToString(", ") ?: "",
                link = e.links.firstOrNull { "summary" in it.rel }?.href ?: "",
            )
        },
    )
}
