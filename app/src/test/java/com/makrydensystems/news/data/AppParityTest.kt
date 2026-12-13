package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.CoverageStory
import com.makrydensystems.news.data.model.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App parity (2026-12-13): badge integrity, tokenized/fuzzy search
 * and scoreboard logic ported from the web Wave 1 / Sports landing.
 * Cases mirror the live web proofs: Bedlam same-outlet coverage,
 * Chiefs odds badge, Dragon Ball vs House of the Dragon, "Trunp",
 * "Chiefs Bengals" any order, "spiderman", nonsense empty.
 */
class AppParityTest {

    private fun story(
        title: String,
        source: String = "CBS Sports",
        section: String = "sports",
        n: Int = 1,
        coverage: List<CoverageStory> = emptyList(),
        published: Long = 1_000L,
        excerpt: String? = null,
    ) = Story(
        title = title,
        source = source,
        excerpt = excerpt,
        link = "https://example.com/${title.hashCode()}",
        published = published,
        section = section,
        outletCount = n,
        coverage = coverage,
    )

    private fun cov(title: String, source: String) =
        CoverageStory(title = title, source = source, link = "https://example.com/cov/${title.hashCode()}")

    // --- Badge rules -------------------------------------------------

    @Test
    fun oddsStoryNeverBadges() {
        val s = story(
            "Chiefs vs. Bengals odds, prediction, spread and picks",
            n = 3,
            coverage = listOf(
                cov("Chiefs Bengals odds and best bets", "ESPN"),
                cov("Bengals Chiefs prediction and parlay picks", "Fox Sports"),
            ),
        )
        assertTrue(isBettingStory(s.title))
        assertEquals(1, gatedOutletCount(s))
    }

    @Test
    fun sameOutletCoverageDeduped() {
        // Bedlam case: primary + 2 coverage, all News 9 -> 1.
        val s = story(
            "Bedlam football game ends with wild finish in Stillwater",
            source = "News 9",
            n = 3,
            coverage = listOf(
                cov("Bedlam football wild finish in Stillwater", "News 9"),
                cov("Stillwater Bedlam football game finish", "News9"),
            ),
        )
        assertEquals(1, gatedOutletCount(s))
    }

    @Test
    fun unrelatedCoverageRejectedBySimilarityGate() {
        // House of the Dragon vs Dragon Ball: one shared word.
        val s = story(
            "House of the Dragon season finale breaks records",
            source = "Variety",
            section = "entertainment",
            n = 2,
            coverage = listOf(cov("Dragon Ball Super new movie announced", "IGN")),
        )
        assertEquals(1, gatedOutletCount(s))
    }

    @Test
    fun distinctOutletsSameEventCount() {
        val s = story(
            "Trump and Zelenskyy reach Ukraine peace framework deal",
            source = "Reuters",
            section = "national",
            n = 3,
            coverage = listOf(
                cov("Trump Zelenskyy Ukraine peace framework announced", "Al Jazeera"),
                cov("Ukraine peace framework Trump Zelenskyy deal", "The Guardian"),
                cov("Vietnam trade deal signed in Hanoi", "BBC"),
            ),
        )
        // Vietnam-trade coverage shares too little: 1 + 2, not 4.
        assertEquals(3, gatedOutletCount(s))
    }

    @Test
    fun noCoverageTrustsServerCountExceptNonBadge() {
        assertEquals(2, gatedOutletCount(story("City council approves budget", n = 2)))
        assertEquals(1, gatedOutletCount(story("7 best movies of all time, ranked", n = 4)))
        assertEquals(1, gatedOutletCount(story("Opinion: why the mayor is wrong", n = 3)))
        assertEquals(1, gatedOutletCount(story("How to watch the Lions game tonight", n = 3)))
    }

    // --- Search ------------------------------------------------------

    private val pool = listOf(
        story("Chiefs vs. Bengals odds, prediction and picks", published = 300),
        story("Trump signs executive order on trade", source = "AP", section = "national", published = 200),
        story("Spider-Man sequel swings into theaters", source = "Variety", section = "entertainment", published = 100),
        story("Lions beat Titans in overtime thriller", published = 400),
    )

    @Test
    fun searchOrderAndPunctuationInsensitive() {
        val hits = rankSearchStories("Bengals, Chiefs!", pool)
        assertEquals("Chiefs vs. Bengals odds, prediction and picks", hits.first().title)
    }

    @Test
    fun searchFuzzyMisspelling() {
        val hits = rankSearchStories("Trunp", pool)
        assertTrue(hits.any { it.title.startsWith("Trump") })
    }

    @Test
    fun searchJoinedTokenMatchesHyphenated() {
        val hits = rankSearchStories("spiderman", pool)
        assertTrue(hits.any { it.title.startsWith("Spider-Man") })
    }

    @Test
    fun searchNonsenseIsHonestEmpty() {
        assertTrue(rankSearchStories("zzzzqqq", pool).isEmpty())
    }

    @Test
    fun searchTitleBeatsExcerpt() {
        val p = listOf(
            story("Weather report for the weekend", excerpt = "Lions fans should dress warm", published = 999),
            story("Lions win again", published = 1),
        )
        assertEquals("Lions win again", rankSearchStories("Lions", p).first().title)
    }

    // --- Scores ------------------------------------------------------

    private fun game(id: String, state: String, dateMs: Long, name: String = "A at B") =
        ScoreGame(id = id, name = name, date = dateMs.toString(), state = state)

    @Test
    fun relevantGamesLiveFirstThenUpcomingThenFinals() {
        val now = 1_000_000_000L
        val games = listOf(
            game("final", "post", now - 3_600_000),
            game("upcoming", "pre", now + 3_600_000),
            game("live", "in", now - 60_000),
            game("old", "post", now - 3 * 86_400_000L),
            game("far", "pre", now + 5 * 86_400_000L),
        )
        val out = relevantGames(games, now) { it.toLongOrNull() }
        assertEquals(listOf("live", "upcoming", "final"), out.map { it.id })
    }

    @Test
    fun staleAfterThreeMinutes() {
        assertFalse(scoresStale(1_000L, 1_000L + SCORES_STALE_MS))
        assertTrue(scoresStale(1_000L, 1_000L + SCORES_STALE_MS + 1))
        assertTrue(scoresStale(0L, 1_000L))
    }

    @Test
    fun scoresIntentLeagueDetection() {
        assertEquals("nfl", scoresLeagueFor("Lions score")?.id)
        assertEquals("nba", scoresLeagueFor("Lakers")?.id)
        assertEquals("nfl", scoresLeagueFor("scores")?.id)
        assertNull(scoresLeagueFor("city council budget"))
    }

    @Test
    fun scoresIntentFiltersToTeam() {
        val games = listOf(
            ScoreGame(
                id = "1", name = "Tennessee Titans at Detroit Lions", state = "in",
                teams = listOf(
                    ScoreTeam(name = "Titans", abbr = "TEN"),
                    ScoreTeam(name = "Lions", abbr = "DET", home = true),
                ),
            ),
            ScoreGame(
                id = "2", name = "Dallas Cowboys at Philadelphia Eagles", state = "in",
                teams = listOf(
                    ScoreTeam(name = "Cowboys", abbr = "DAL"),
                    ScoreTeam(name = "Eagles", abbr = "PHI", home = true),
                ),
            ),
        )
        assertEquals(listOf("1"), scoresIntentGames("Lions", games).map { it.id })
        assertEquals(2, scoresIntentGames("scores", games).size)
        assertTrue(scoresIntentGames("Packers", games).isEmpty())
    }
}
