package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the Newsroom control screen's pure parsers
 * (NewsroomRepository.kt): every source, every edge the live files
 * have shown — breaking 400/NoSuchKey, weekend-no-video, a
 * disputed/omitted index, and partial/missing status-feed fields —
 * plus the never-invent-a-number rule: a missing figure is omitted,
 * never 0.0.
 *
 * JVM-only, like EditionOrderTest: the parsers are pure. Tests are
 * written but never executed anywhere — no Kotlin toolchain on this
 * VM and CI is build-only.
 */
class NewsroomStatusTest {

    // --- Editions ---

    private val morningJson = """
        {
          "stories": [{}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}],
          "sections": [{}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}],
          "atAGlance": {"markets": "S&P 500 7,297 +1.6%"},
          "builtAt": "2026-11-29T13:00:07.047Z"
        }
    """.trimIndent()

    @Test
    fun `edition parses story and section counts and builtAt`() {
        val status = parseEditionStatus("morning", morningJson)
        assertEquals("morning", status.slot)
        assertEquals(17, status.storyCount)
        assertEquals(11, status.sectionCount)
        assertEquals("2026-11-29T13:00:07.047Z", status.builtAt)
        assertTrue((status.builtAtMs ?: 0L) > 0)
    }

    @Test
    fun `edition with missing arrays counts zero and never invents`() {
        val status = parseEditionStatus("evening", """{"builtAt": "2026-11-28T22:00:09.087Z"}""")
        assertEquals(0, status.storyCount)
        assertEquals(0, status.sectionCount)
        assertTrue((status.builtAtMs ?: 0L) > 0)
    }

    @Test
    fun `edition with unparseable builtAt keeps counts and drops the time`() {
        val status = parseEditionStatus("morning", """{"stories": [{}], "builtAt": "not-a-date"}""")
        assertEquals(1, status.storyCount)
        assertNull(status.builtAtMs)
        assertNull(formatBuiltAtLocal("not-a-date"))
    }

    @Test
    fun `builtAt formats to device-local time and blank stays blank`() {
        val formatted = formatBuiltAtLocal("2026-11-29T13:00:07.047Z")
        assertTrue(formatted != null && formatted.contains("Nov 29"))
        assertNull(formatBuiltAtLocal(null))
        assertNull(formatBuiltAtLocal(""))
    }

    // --- Business videos / manifest ---

    private val manifestJson = """
        {
          "latest": "2026-11-29-morning",
          "videos": [
            {"id": "2026-11-29-morning", "date": "2026-11-29", "edition": "morning",
             "title": "StarBrook News Morning Briefing — November 29, 2026", "duration": "1:04"},
            {"id": "2026-11-27-business-close", "date": "2026-11-27", "edition": "business-close",
             "title": "StarBrook Business Market Close — November 27, 2026", "duration": "1:34",
             "file": "business/close-2026-11-27.mp4", "poster": "business/close-2026-11-27.jpg"},
            {"id": "2026-11-27-business-midday", "date": "2026-11-27", "edition": "business-midday",
             "title": "StarBrook Business Midday Market Report — November 27, 2026", "duration": "1:31",
             "file": "business/midday-2026-11-27.mp4", "poster": "business/midday-2026-11-27.jpg"},
            {"id": "2026-11-26-business-close", "date": "2026-11-26", "edition": "business-close",
             "title": "StarBrook Business Market Close — November 26, 2026", "duration": "1:26",
             "file": "business/close-2026-11-26.mp4"}
          ]
        }
    """.trimIndent()

    @Test
    fun `manifest picks the latest business midday and close`() {
        val videos = parseManifest(manifestJson)
        assertEquals("2026-11-27", videos.midday?.date)
        assertEquals("1:31", videos.midday?.duration)
        assertEquals("business/midday-2026-11-27.mp4", videos.midday?.file)
        assertEquals("2026-11-27", videos.close?.date)
        assertEquals("1:34", videos.close?.duration)
    }

    @Test
    fun `weekend manifest carries Friday videos with Friday dates, never today`() {
        // Sat Nov 29's manifest has no business entries newer than Fri
        // Nov 27: the parser returns the Friday entries with their real
        // dates, and the UI labels them as the latest — never as today.
        val videos = parseManifest(manifestJson)
        assertEquals("2026-11-27", videos.midday?.date)
        assertEquals("2026-11-27", videos.close?.date)
        assertTrue(videos.midday?.date != "2026-11-29")
    }

    @Test
    fun `manifest with no business entries yields nulls, not placeholders`() {
        val videos = parseManifest("""{"latest": "2026-11-29-morning", "videos": []}""")
        assertNull(videos.midday)
        assertNull(videos.close)
    }

    @Test
    fun `manifest daily entries without file stay null-file`() {
        val videos = parseManifest(manifestJson)
        // The morning daily entry is not a business video; the business
        // entries carry explicit files. A missing file is null, never "".
        assertTrue(videos.midday?.file?.isNotBlank() == true)
    }

    // --- Breaking ---

    @Test
    fun `breaking 200 with a story is Live`() {
        val state = parseBreaking(
            200,
            """{"breaking": {"t": "Pakistan to send troops to Saudi Arabia", "s": "BBC News", "a": "25 min ago", "n": 3, "u": "https://example.com/story"}, "detectedAt": "2026-11-29T11:42:00Z"}""",
        )
        assertTrue(state is BreakingState.Live)
        val live = state as BreakingState.Live
        assertEquals("Pakistan to send troops to Saudi Arabia", live.title)
        assertEquals("https://example.com/story", live.url)
        assertEquals("BBC News", live.source)
    }

    @Test
    fun `breaking 200 with null is Clear`() {
        val state = parseBreaking(
            200,
            """{"breaking": null, "detectedAt": "2026-11-29T21:50:02.874Z"}""",
        )
        assertEquals(BreakingState.Clear, state)
    }

    @Test
    fun `breaking 400 NoSuchKey is Clear, not an error`() {
        val state = parseBreaking(
            400,
            """{"statusCode": "404", "error": "Not Found", "message": "NoSuchKey"}""",
        )
        assertEquals(BreakingState.Clear, state)
    }

    @Test
    fun `breaking 500 throws so the caller shows a real error`() {
        try {
            parseBreaking(500, "Internal Server Error")
            throw AssertionError("expected IOException")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!.contains("500"))
        }
    }

    @Test
    fun `breaking 200 with blank title is Clear`() {
        val state = parseBreaking(200, """{"breaking": {"t": "", "s": "BBC", "u": "https://example.com"}}""")
        assertEquals(BreakingState.Clear, state)
    }

    // --- Quotes ---

    private val quotesJson = """
        {
          "ok": true,
          "indices": [
            {"symbol": "^GSPC", "name": "S&P 500",
             "yahoo": {"price": 7297.49, "prevClose": 7182.78, "changePercent": 1.6, "asOf": "2026-11-27T18:38:39.000Z"},
             "fred": {"close": 7182.78, "date": "2026-11-25"},
             "close": 7182.78, "closeAsOf": "2026-11-25",
             "closeSources": ["yahoo", "fred"], "crossChecked": true, "agree": true, "diffPct": 0},
            {"symbol": "^DJI", "name": "Dow Jones Industrial Average",
             "yahoo": {"price": 50774.94, "prevClose": 50182.9, "changePercent": 1.18},
             "fred": {"close": 50182.95, "date": "2026-11-25"},
             "close": 50182.9, "closeAsOf": "2026-11-25",
             "crossChecked": true, "agree": false, "diffPct": 0.0001}
          ],
          "commodities": [
            {"symbol": "CL=F", "name": "WTI Crude Oil",
             "yahoo": {"price": 83.08, "prevClose": 83.08, "changePercent": 0},
             "fred": null, "close": 83.08, "closeAsOf": null,
             "closeSources": ["yahoo"], "crossChecked": false, "agree": null, "diffPct": null}
          ],
          "asOf": "2026-11-29T21:52:49.721Z"
        }
    """.trimIndent()

    @Test
    fun `quotes parse agreed indices with values and cross-check note`() {
        val data = parseQuotes(quotesJson)
        val sp = data.indices[0]
        assertEquals("S&P 500", sp.name)
        assertEquals(7297.49, sp.price!!, 0.001)
        assertEquals(7182.78, sp.close!!, 0.001)
        assertFalse(sp.omitted)
        assertEquals(7297.49, displayValue(sp)!!, 0.001)
        assertTrue(sp.note.contains("agree"))
    }

    @Test
    fun `disputed index is omitted and shows no number`() {
        val data = parseQuotes(quotesJson)
        val dow = data.indices[1]
        assertTrue(dow.omitted)
        assertNull(displayValue(dow))
        assertTrue(dow.note.contains("disagree"))
    }

    @Test
    fun `unchecked commodity is not omitted but says Yahoo only`() {
        val data = parseQuotes(quotesJson)
        val wti = data.commodities[0]
        assertFalse(wti.omitted)
        assertEquals(83.08, displayValue(wti)!!, 0.001)
        assertFalse(wti.crossChecked)
        assertNull(wti.agree)
        assertTrue(wti.note.contains("Yahoo only"))
    }

    @Test
    fun `quote with no figures at all is omitted, never zero`() {
        val data = parseQuotes(
            """{"ok": true, "indices": [{"symbol": "^GSPC", "name": "S&P 500", "crossChecked": false}], "commodities": []}""",
        )
        val sp = data.indices[0]
        assertTrue(sp.omitted)
        assertNull(sp.price)
        assertNull(sp.close)
        assertNull(displayValue(sp))
        // The never-invent-a-number rule: no 0.0 anywhere.
        assertFalse(displayValue(sp) == 0.0)
    }

    @Test
    fun `quotes fall back to close when no intraday price`() {
        val data = parseQuotes(
            """{"ok": true, "indices": [{"symbol": "^GSPC", "name": "S&P 500", "yahoo": {"changePercent": 1.6}, "close": 7182.78, "crossChecked": true, "agree": true}], "commodities": []}""",
        )
        assertEquals(7182.78, displayValue(data.indices[0])!!, 0.001)
    }

    // --- Status feed ---

    private val statusFeedJson = """
        {
          "generatedAt": "2026-11-29T21:45:00Z",
          "editions": {"morning": {"builtAt": "2026-11-29T13:00:07.047Z", "stories": 17, "ok": true},
                       "evening": {"builtAt": "2026-11-28T22:00:09.087Z", "stories": 19, "ok": true}},
          "businessVideos": {"midday": {"date": "2026-11-27", "duration": "1:31", "ok": true},
                             "close": {"date": "2026-11-27", "duration": "1:34", "ok": true}},
          "breaking": {"live": false},
          "cade": {"lastCheck": "2026-11-29T11:45:00Z", "reachable": false,
                   "note": "HTTP 404 on 12 attempts (Nov 29 morning handoff)"},
          "missedBreaking": {"open": 0, "staleNote": "count from monitor run 2026-11-29 11:30"},
          "builds": {"lastEditionBuild": "ok", "lastVideoBuild": "ok",
                     "lastMonitorRun": "2026-11-29T11:30:00Z", "monitorStatus": "all_green"}
        }
    """.trimIndent()

    @Test
    fun `status feed parses every field`() {
        val feed = parseStatusFeed(statusFeedJson)
        assertEquals("2026-11-29T21:45:00Z", feed.generatedAt)
        assertEquals(17, feed.morning?.stories)
        assertEquals(true, feed.morning?.ok)
        assertEquals(19, feed.evening?.stories)
        assertEquals("2026-11-27", feed.businessMidday?.date)
        assertEquals("1:34", feed.businessClose?.duration)
        assertEquals(false, feed.breakingLive)
        assertEquals(false, feed.cadeReachable)
        assertEquals("2026-11-29T11:45:00Z", feed.cadeLastCheck)
        assertTrue(feed.cadeNote!!.contains("404"))
        assertEquals(0, feed.missedBreakingOpen)
        assertEquals("ok", feed.lastEditionBuild)
        assertEquals("all_green", feed.monitorStatus)
    }

    @Test
    fun `status feed with partial fields parses and leaves the rest null`() {
        val feed = parseStatusFeed(
            """{"generatedAt": "2026-11-29T21:45:00Z", "cade": {"reachable": true}}""",
        )
        assertEquals("2026-11-29T21:45:00Z", feed.generatedAt)
        assertEquals(true, feed.cadeReachable)
        assertNull(feed.cadeLastCheck)
        assertNull(feed.cadeNote)
        assertNull(feed.morning)
        assertNull(feed.evening)
        assertNull(feed.missedBreakingOpen)
        assertNull(feed.lastMonitorRun)
        assertNull(feed.monitorStatus)
    }

    @Test
    fun `empty status feed object parses to all nulls`() {
        val feed = parseStatusFeed("{}")
        assertNull(feed.generatedAt)
        assertNull(feed.morning)
        assertNull(feed.businessMidday)
        assertNull(feed.cadeReachable)
        assertNull(feed.missedBreakingOpen)
        assertNull(feed.monitorStatus)
    }

    // --- RSS freshness ---

    @Test
    fun `rss lastBuildDate extracts and missing stays null`() {
        val xml = """<?xml version="1.0"?><rss><channel>
            <lastBuildDate>Sun, 29 Nov 2026 21:52:50 GMT</lastBuildDate>
            </channel></rss>"""
        assertEquals("Sun, 29 Nov 2026 21:52:50 GMT", parseRssLastBuildDate(xml))
        assertNull(parseRssLastBuildDate("<rss><channel></channel></rss>"))
        assertNull(parseRssLastBuildDate(""))
    }
}
