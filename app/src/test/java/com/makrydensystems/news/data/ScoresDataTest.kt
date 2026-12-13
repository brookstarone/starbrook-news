package com.makrydensystems.news.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scoreboard payload parsing: the /api/scores proxy shape (trimmed
 * from the live Dec 13, 2026 response) and the ESPN direct fallback
 * shape must normalize to the same model.
 */
class ScoresDataTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Test
    fun proxyPayloadParses() {
        val body = """
            {"league":"nfl","fetchedAt":1797202660111,"source":"ESPN","games":[
              {"id":"401873118","name":"Los Angeles Chargers at Las Vegas Raiders",
               "date":"2026-12-13T21:05Z","state":"in","detail":"9:04 - 3rd",
               "teams":[
                 {"abbr":"LAC","name":"Chargers","logo":"https://a.espncdn.com/lac.png",
                  "score":"21","home":false,"record":"1-11","winner":false,"id":"24"},
                 {"abbr":"LV","name":"Raiders","logo":"","score":"9","home":true,
                  "record":"5-7","winner":false,"id":"13"}],
               "situation":"1st & 10 at LV 18","possession":"13","redZone":false,
               "lastPlay":"Official Timeout at 09:04.","venue":"Allegiant Stadium",
               "broadcast":"CBS","link":""}]}
        """.trimIndent()
        val payload = parseProxyPayload("nfl", body, json)
        assertEquals("nfl", payload.league)
        assertEquals(1797202660111L, payload.fetchedAtMs)
        val g = payload.games.single()
        assertEquals("in", g.state)
        assertEquals("9:04 - 3rd", g.detail)
        assertEquals(listOf("Chargers", "Raiders"), g.teams.map { it.name })
        assertEquals("21", g.teams[0].score)
        assertTrue(g.teams[1].home)
        assertEquals("13", g.possession)
    }

    @Test
    fun espnFallbackPayloadParses() {
        val body = """
            {"events":[
              {"id":"1","name":"Tennessee Titans at Detroit Lions",
               "date":"2026-12-13T18:00Z",
               "status":{"type":{"state":"in","shortDetail":"1:56 - 4th"}},
               "competitions":[{
                 "competitors":[
                   {"team":{"id":"10","abbreviation":"TEN","shortDisplayName":"Titans",
                            "displayName":"Tennessee Titans","logo":""},
                    "score":"24","homeAway":"away","winner":false,
                    "records":[{"summary":"3-10"}]},
                   {"team":{"id":"8","abbreviation":"DET","shortDisplayName":"Lions",
                            "displayName":"Detroit Lions","logo":""},
                    "score":"31","homeAway":"home","winner":false,
                    "records":[{"summary":"11-2"}]}],
                 "situation":{"downDistanceText":"2nd & 7 at DET 40",
                              "possession":"8","isRedZone":false,
                              "lastPlay":{"text":"Run up the middle"}},
                 "venue":{"fullName":"Ford Field"},
                 "broadcasts":[{"names":["FOX"]}]}],
               "links":[{"rel":["summary"],"href":"https://www.espn.com/game"}]}]}
        """.trimIndent()
        val payload = parseEspnPayload("nfl", body, json, fetchedAtMs = 42L)
        val g = payload.games.single()
        assertEquals(42L, payload.fetchedAtMs)
        assertEquals("1:56 - 4th", g.detail)
        // Away first, home last — the proxy's order.
        assertEquals(listOf("Titans", "Lions"), g.teams.map { it.name })
        assertEquals("31", g.teams[1].score)
        assertEquals("Ford Field", g.venue)
        assertEquals("FOX", g.broadcast)
        assertEquals("https://www.espn.com/game", g.link)
    }
}
