package com.makrydensystems.news.ui

import com.makrydensystems.news.data.ExtractResult
import com.makrydensystems.news.data.NewsLinks
import com.makrydensystems.news.data.model.Breaking
import com.makrydensystems.news.data.model.BreakingOutlet
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the breaking-reader fix (2026-11-25): a breaking-only
 * story whose lead is a video/paywalled page must resolve to a Found
 * state carrying the live breaking entry's excerpt when extraction
 * fails, instead of a bare Unavailable with no text at all.
 *
 * JVM-only, like QuotesDataSourceTest: [breakingReadStory] is pure
 * (no android.net.Uri — the caller parses the read link's ?u=), and
 * the Breaking decode uses only kotlinx.serialization. The full
 * [ReadViewModel] branch (Found + Unavailable vs bare Unavailable)
 * is not unit-covered here — the ViewModel is private to ReadScreen;
 * it is covered by CI compile + the phone tap-test (1917 story).
 */
class BreakingReadTest {

    private val json = Json { ignoreUnknownKeys = true }

    // The 2026-11-25 19:17 defect case, verbatim: the CBS video lead
    // whose excerpt is the feed's og:description sentence the 1917
    // flash narrated.
    private val videoUrl =
        "https://www.cbsnews.com/video/trump-blames-volatile-stock-market-midterm-election-results/"
    private val readLink = "https://makrydensystems.com/news/read?u=$videoUrl"
    private val excerpt =
        "President Trump blamed the volatile stock market on the midterm election results that will put Democrats in control of Congress in January."
    private val breaking1917 = Breaking(
        title = "Trump blames volatile stock market on midterm election results",
        source = "CBS News",
        age = "9m ago",
        outletCount = 2,
        url = readLink,
        excerpt = excerpt,
    )

    // --- breakingReadStory: matching ---

    @Test
    fun matchesByReadPageLink() {
        val story = breakingReadStory(breaking1917, readLink, "", videoUrl, videoUrl)
        assertEquals(excerpt, story?.excerpt)
        assertEquals(videoUrl, story?.link)
        assertEquals("CBS News", story?.source)
    }

    @Test
    fun matchesByArticleUrlInsideReadLink() {
        // The tap arrives with a different read-link wrapper but the
        // same article URL inside the breaking entry's ?u=.
        val otherReadLink = "https://makrydensystems.com/news/read?u=$videoUrl&x=1"
        val story = breakingReadStory(breaking1917, otherReadLink, "", videoUrl, videoUrl)
        assertEquals(excerpt, story?.excerpt)
    }

    @Test
    fun matchesByTitleWhenLinksDiffer() {
        // Neither the read link nor either article URL matches — only
        // the title does (the entry's ?u= is the video URL, the tap's
        // is a different article).
        val story = breakingReadStory(
            breaking1917,
            "https://makrydensystems.com/news/read?u=https://example.com/other",
            "Trump blames volatile stock market on midterm election results",
            "https://example.com/other",
            videoUrl,
        )
        assertEquals(excerpt, story?.excerpt)
    }

    @Test
    fun linkMatchResolvesEvenWhenTitleDiffers() {
        // The read link is the strongest key, same as the edition
        // cache: a reworded headline on the same link still resolves.
        val story = breakingReadStory(
            breaking1917,
            readLink,
            "Trump blames market slide on midterms",
            videoUrl,
            videoUrl,
        )
        assertEquals(excerpt, story?.excerpt)
    }

    @Test
    fun differentStoryReturnsNull() {
        assertNull(
            breakingReadStory(
                breaking1917,
                "https://makrydensystems.com/news/read?u=https://example.com/other",
                "Something else entirely",
                "https://example.com/other",
                videoUrl,
            ),
        )
    }

    // --- breakingReadStory: excerpt gating ---

    @Test
    fun blankExcerptReturnsNull() {
        // No excerpt + failed extraction must still land on the honest
        // Unavailable state — the helper returns null so resolveOnce
        // falls through to it instead of a Found with no text.
        assertNull(breakingReadStory(breaking1917.copy(excerpt = "   "), readLink, "", videoUrl, videoUrl))
        assertNull(breakingReadStory(breaking1917.copy(excerpt = null), readLink, "", videoUrl, videoUrl))
    }

    @Test
    fun nullBreakingReturnsNull() {
        assertNull(breakingReadStory(null, readLink, "", videoUrl, videoUrl))
    }

    @Test
    fun excerptIsTrimmedAndLinkFallsBackToBreakingUrl() {
        val story = breakingReadStory(
            breaking1917.copy(excerpt = "  $excerpt  "),
            readLink,
            "",
            null,
            null,
        )
        assertEquals(excerpt, story?.excerpt)
        assertEquals(readLink, story?.link)
    }

    // --- Breaking JSON decode: the `outlets` key (2026-12-01) ---

    @Test
    fun breakingJsonWithOutletsDecodes() {
        // The 2026-12-01 SoCal flood case, shape-verbatim: the CBS
        // video lead plus corroborating outlets.
        val inner = json.decodeFromString<Breaking>(
            """{"t":"Southern California braces for flash flooding","s":"CBS News","a":"12m ago","n":3,"u":"$readLink","e":"","outlets":[{"s":"ABC News","u":"https://abcnews.go.com/US/southern-california-flash-flood/story?id=1","a":"10m ago"},{"s":"NBC News","u":"https://www.nbcnews.com/news/story-2","a":"11m ago"}]}""",
        )
        assertEquals(2, inner.outlets.size)
        assertEquals("ABC News", inner.outlets[0].source)
        assertEquals("https://abcnews.go.com/US/southern-california-flash-flood/story?id=1", inner.outlets[0].url)
        assertEquals("10m ago", inner.outlets[0].age)
        assertEquals("NBC News", inner.outlets[1].source)
        assertEquals("https://www.nbcnews.com/news/story-2", inner.outlets[1].url)
    }

    @Test
    fun breakingJsonWithoutOutletsDecodesToEmptyList() {
        val inner = json.decodeFromString<Breaking>(
            """{"t":"Senate passes bill","s":"BBC News","u":"https://makrydensystems.com/news/read?u=https://www.bbc.com/news/x"}""",
        )
        assertTrue(inner.outlets.isEmpty())
    }

    // --- breakingReadStory: blank excerpt + outlets ---

    @Test
    fun blankExcerptReturnsNullEvenWithOutlets() {
        // The helper stays excerpt-gated: a blank `e` still returns
        // null here. The outlet fallback lives in the caller
        // (resolveOnce), which tries the live entry's outlet URLs
        // before falling back to the excerpt path — so a blank
        // excerpt no longer strands the reader when outlets exist.
        val withOutlets = breaking1917.copy(
            excerpt = null,
            outlets = listOf(
                BreakingOutlet("ABC News", "https://abcnews.go.com/US/story?id=1", "10m ago"),
            ),
        )
        assertNull(breakingReadStory(withOutlets, readLink, "", videoUrl, videoUrl))
    }

    // --- outlet fallback: firstReadableCandidate (2026-12-01) ---
    //
    // The full ReadViewModel branch (Found with the winning outlet's
    // body vs Found + Unavailable excerpt vs bare Unavailable) is not
    // unit-covered here — the ViewModel is private to ReadScreen; it
    // is covered by CI compile + the phone tap-test (SoCal flood).
    // These tests prove the fallback selection itself: the lead is
    // tried first, the first readable outlet wins, and a total
    // failure returns null so resolveOnce keeps the excerpt path.

    private val floodLead =
        "https://www.cbsnews.com/video/southern-california-braces-for-flash-flooding-potential-mudslides/"
    private val floodAbc =
        "https://abcnews.go.com/US/southern-california-flash-flood/story?id=1"
    private val floodBody =
        "Rain flooded roads across Southern California.\n\nMudslides closed highways."

    @Test
    fun outletFallbackPicksReadableOutlet() = runBlocking {
        // The defect case, in miniature: the CBS video lead yields no
        // text, the ABC outlet reads fine — the outlet wins, with its
        // own source label and the body that actually read.
        val calls = mutableListOf<String>()
        val readable = firstReadableCandidate(
            listOf(
                ReadCandidate(floodLead, "CBS News"),
                ReadCandidate(floodAbc, "ABC News"),
            ),
        ) { url ->
            calls.add(url)
            if (url == floodAbc) ExtractResult.Ok(floodBody)
            else ExtractResult.Unavailable("video page")
        }
        assertEquals(floodAbc, readable?.first?.url)
        assertEquals("ABC News", readable?.first?.sourceLabel)
        assertEquals(floodBody, readable?.second)
        assertEquals(listOf(floodLead, floodAbc), calls)
    }

    @Test
    fun leadWinSkipsOutlets() = runBlocking {
        // A readable lead is never passed over for an outlet — the
        // outlets are not even attempted.
        val calls = mutableListOf<String>()
        val readable = firstReadableCandidate(
            listOf(
                ReadCandidate(floodLead, "CBS News"),
                ReadCandidate(floodAbc, "ABC News"),
            ),
        ) { url ->
            calls.add(url)
            ExtractResult.Ok(floodBody)
        }
        assertEquals(floodLead, readable?.first?.url)
        assertEquals("CBS News", readable?.first?.sourceLabel)
        assertEquals(listOf(floodLead), calls)
    }

    @Test
    fun allCandidatesFailingReturnsNull() = runBlocking {
        // Lead + every outlet failing keeps the excerpt path: null
        // here is what lets resolveOnce fall through to the existing
        // Found + BodyState.Unavailable branch when a breaking excerpt
        // exists (or the honest Unavailable state when it does not).
        val calls = mutableListOf<String>()
        val readable = firstReadableCandidate(
            listOf(
                ReadCandidate(floodLead, "CBS News"),
                ReadCandidate(floodAbc, "ABC News"),
            ),
        ) { url ->
            calls.add(url)
            ExtractResult.Unavailable("blocked")
        }
        assertNull(readable)
        assertEquals(listOf(floodLead, floodAbc), calls)
    }

    @Test
    fun sameArticleTriedOnce() = runBlocking {
        // The lead and an outlet pointing at the same article (same
        // URL apart from a tracking param) are tried once, not twice.
        val calls = mutableListOf<String>()
        val readable = firstReadableCandidate(
            listOf(
                ReadCandidate("$floodAbc&traffic_source=rss", "ABC News"),
                ReadCandidate(floodAbc, "ABC News"),
            ),
        ) { url ->
            calls.add(url)
            ExtractResult.Ok(floodBody)
        }
        assertEquals(1, calls.size)
        assertEquals(floodBody, readable?.second)
    }

    @Test
    fun blankCandidatesAreSkipped() = runBlocking {
        val readable = firstReadableCandidate(
            listOf(
                ReadCandidate("   ", "CBS News"),
                ReadCandidate(floodAbc, "ABC News"),
            ),
        ) { url ->
            if (url == floodAbc) ExtractResult.Ok(floodBody)
            else ExtractResult.Unavailable("must not be called")
        }
        assertEquals(floodAbc, readable?.first?.url)
    }

    // --- Breaking JSON decode: the `e` key ---

    @Test
    fun breakingJsonWithExcerptDecodes() {
        val inner = json.decodeFromString<Breaking>(
            """{"t":"Trump blames volatile stock market on midterm election results","s":"CBS News","a":"9m ago","n":2,"u":"$readLink","e":"$excerpt"}""",
        )
        assertEquals(excerpt, inner.excerpt)
        assertEquals(2, inner.outletCount)
        assertEquals(readLink, inner.url)
    }

    @Test
    fun breakingJsonWithoutExcerptDecodesToNull() {
        val inner = json.decodeFromString<Breaking>(
            """{"t":"Senate passes bill","s":"BBC News","u":"https://makrydensystems.com/news/read?u=https://www.bbc.com/news/x"}""",
        )
        assertNull(inner.excerpt)
        assertEquals(1, inner.outletCount)
    }

    // --- both domains (2026-12-12): starbrooknews.com links parse
    // identically to makrydensystems.com ones, so flipping JSON
    // generation to the new domain cannot strand the reader. ---

    @Test
    fun newDomainBreakingLinkUnwrapsAndMatches() {
        val newReadLink = "https://starbrooknews.com/read?u=$videoUrl"
        assertEquals(videoUrl, NewsLinks.parseReadLink(newReadLink).articleUrl)
        val newBreaking = breaking1917.copy(url = newReadLink)
        val story = breakingReadStory(
            newBreaking, newReadLink, "", videoUrl,
            NewsLinks.parseReadLink(newBreaking.url).articleUrl,
        )
        assertEquals(excerpt, story?.excerpt)
        assertEquals(videoUrl, story?.link)
    }

    @Test
    fun newDomainOutletLinkUnwraps() {
        // Outlet fallback unwrapping (resolveOnce) goes through the
        // same parser: a new-domain outlet read link yields the
        // outlet's article URL, not the read page itself.
        val outlet = BreakingOutlet(
            "ABC News",
            "https://starbrooknews.com/read?u=https://abcnews.go.com/US/story?id=1",
            "10m ago",
        )
        assertEquals(
            "https://abcnews.go.com/US/story?id=1",
            NewsLinks.parseReadLink(outlet.url).articleUrl,
        )
    }
}
