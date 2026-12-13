package com.makrydensystems.news.data

/**
 * Live scoreboard — app parity with the web Sports section
 * (2026-12-13). Data comes from the same edge proxy the website
 * uses, https://starbrooknews.com/api/scores?league= (one cached
 * ESPN fetch serves every reader), with a direct ESPN fallback if
 * the proxy fails. This file is the pure logic: leagues, game
 * ordering/relevance, staleness, and the search scores intent.
 * Fetching + JSON live in ScoresData.kt. Pure JVM for unit tests.
 */

data class ScoreLeague(val id: String, val label: String, val espnPath: String)

val SCORE_LEAGUES: List<ScoreLeague> = listOf(
    ScoreLeague("nfl", "NFL", "football/nfl"),
    ScoreLeague("nba", "NBA", "basketball/nba"),
    ScoreLeague("nhl", "NHL", "hockey/nhl"),
    ScoreLeague("ncaaf", "College Football", "football/college-football"),
    ScoreLeague("ncaam", "College Hoops", "basketball/mens-college-basketball"),
    ScoreLeague("mlb", "MLB", "baseball/mlb"),
)

fun scoreLeague(id: String): ScoreLeague =
    SCORE_LEAGUES.firstOrNull { it.id == id } ?: SCORE_LEAGUES[0]

data class ScoreTeam(
    val abbr: String = "",
    val name: String = "",
    val logo: String = "",
    val score: String = "",
    val home: Boolean = false,
    val record: String = "",
    val winner: Boolean = false,
    val id: String = "",
)

data class ScoreGame(
    val id: String = "",
    val name: String = "",
    /** ISO-8601 start, as the proxy/ESPN send it. */
    val date: String = "",
    /** "pre" | "in" | "post" */
    val state: String = "",
    val detail: String = "",
    val teams: List<ScoreTeam> = emptyList(),
    val situation: String = "",
    val possession: String = "",
    val redZone: Boolean = false,
    val lastPlay: String = "",
    val venue: String = "",
    val broadcast: String = "",
    val link: String = "",
)

data class ScoresPayload(
    val league: String,
    val fetchedAtMs: Long,
    val games: List<ScoreGame>,
)

const val SCORES_REFRESH_MS: Long = 45_000L
const val SCORES_STALE_MS: Long = 180_000L

/** Stale is labeled, never dressed as live (web rule). */
fun scoresStale(lastOkMs: Long, nowMs: Long): Boolean =
    lastOkMs <= 0L || nowMs - lastOkMs > SCORES_STALE_MS

/**
 * Games worth showing: live, plus yesterday-through-tomorrow.
 * Live first, then upcoming, then finals; by start inside each.
 * [dateMs] parses a game's ISO start (injected so this stays pure
 * and testable; unparseable dates sort last but live games stay).
 */
fun relevantGames(
    games: List<ScoreGame>,
    nowMs: Long,
    dateMs: (String) -> Long?,
): List<ScoreGame> {
    val day = 86_400_000L
    return games.filter { g ->
        if (g.state == "in") return@filter true
        val t = dateMs(g.date) ?: return@filter false
        t > nowMs - day && t < nowMs + 2 * day
    }.sortedWith(
        compareBy<ScoreGame> {
            when (it.state) { "in" -> 0; "pre" -> 1; else -> 2 }
        }.thenBy { dateMs(it.date) ?: Long.MAX_VALUE },
    )
}

/**
 * Search scores intent — port of the web `scoresLeagueFor`: a
 * team/league/score query answers from the live scoreboard above
 * the story hits. College teams are not in the intent map yet
 * (same honest gap as the web); story search still covers them.
 */
private val SCORE_INTENT_WORDS: Map<String, List<String>> = mapOf(
    "nfl" to listOf(
        "nfl", "football", "lions", "chiefs", "bengals", "cowboys",
        "eagles", "packers", "ravens", "bills", "jets", "giants",
        "patriots", "steelers", "broncos", "raiders", "chargers",
        "seahawks", "rams", "49ers", "niners", "saints", "falcons",
        "panthers", "buccaneers", "bucs", "vikings", "bears", "browns",
        "texans", "colts", "jaguars", "titans", "dolphins",
        "commanders", "cardinals", "detroit", "kansas city",
        "cincinnati", "dallas", "philadelphia", "green bay",
        "baltimore", "buffalo", "pittsburgh", "denver", "seattle",
        "new orleans", "atlanta", "minnesota", "chicago", "cleveland",
        "houston", "indianapolis", "jacksonville", "tennessee",
        "miami", "arizona",
    ),
    "nba" to listOf(
        "nba", "basketball", "lakers", "celtics", "warriors",
        "thunder", "knicks", "heat", "bulls", "mavericks", "mavs",
        "nuggets", "suns", "clippers", "rockets", "spurs",
        "timberwolves", "wolves",
    ),
    "nhl" to listOf(
        "nhl", "hockey", "bruins", "rangers", "penguins",
        "blackhawks", "red wings", "maple leafs", "canadiens",
        "oilers", "avalanche", "golden knights", "stars",
    ),
    "mlb" to listOf(
        "mlb", "baseball", "yankees", "dodgers", "red sox", "cubs",
        "astros", "braves", "mets", "phillies", "cardinals", "rangers",
    ),
)

fun scoresLeagueFor(query: String): ScoreLeague? {
    val q = " " + searchNorm(query) + " "
    val generic = Regex(
        """\b(score|scores|game|games|playing|won|win|lost|standings|schedule)\b"""
    ).containsMatchIn(q)
    for ((id, words) in SCORE_INTENT_WORDS) {
        if (words.any { q.contains(" $it ") }) return scoreLeague(id)
    }
    return if (generic) SCORE_LEAGUES[0] else null
}

/**
 * Games matching a scores-intent query: team-name tokens match
 * fuzzily; a bare "scores" query shows the live games. No match in
 * today's slate = no card (story results still show below).
 */
fun scoresIntentGames(query: String, games: List<ScoreGame>): List<ScoreGame> {
    // Stemmed forms included: searchTokens stems "scores" to
    // "scor" and "playing" to "play", so the drop list must carry
    // both or a bare "scores" query filters to no games.
    val drop = setOf(
        "score", "scor", "game", "playing", "play", "today",
        "tonight", "live", "final", "win", "won", "lost",
    )
    val qtoks = searchTokens(query).filter { it !in drop }
    if (qtoks.isEmpty()) return games.filter { it.state == "in" }
    return games.filter { g ->
        val nameToks = searchTokens(
            g.name + " " + g.teams.joinToString(" ") { "${it.name} ${it.abbr}" }
        )
        qtoks.any { q -> tokenMatch(q, nameToks) > 0 }
    }
}
