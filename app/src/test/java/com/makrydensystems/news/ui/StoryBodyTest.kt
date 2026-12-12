package com.makrydensystems.news.ui

import com.makrydensystems.news.data.NewsLinks
import com.makrydensystems.news.data.model.Story
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the reader-expand fix (2026-11-28): a cached story
 * whose edition entry carries the full "body" (StarBrook Originals /
 * desk drafts) must resolve to its stored paragraphs instead of the
 * excerpt-only state — the 2026-11-28 wind story showed its 194-char
 * excerpt ending "…" with nothing tappable, because the Originals-row
 * fetch missed (no news_original_stories row for the story) and the
 * Story model dropped the edition's body entirely.
 *
 * JVM-only, like BreakingReadTest: [storedBodyParagraphs] is pure and
 * the Story decode uses only kotlinx.serialization. The full
 * [ReadViewModel] branch (Found + Ready vs Found + None) is not
 * unit-covered here — the ViewModel is private to ReadScreen; it is
 * covered by CI compile + the phone tap-test.
 */
class StoryBodyTest {

    private val json = Json { ignoreUnknownKeys = true }

    // The 2026-11-28 wind story's excerpt, verbatim from the live
    // evening edition (194 chars, ends mid-sentence at "…").
    private val windExcerpt =
        "A cold front moves through Oklahoma tonight, bringing strong north winds this evening and overnight, especially in western Oklahoma, the National Weather Service in Norman said in its forecast …"

    private fun storyWithBody(body: String?) = Story(
        title = "High Wind Warning tonight for northwest Oklahoma",
        source = "StarBrook Newsroom",
        excerpt = windExcerpt,
        link = "https://makrydensystems.com/news/read?original=df3f915f-44d4-457d-a5df-ffbac998d777",
        published = 1795903249687L,
        section = "local",
        body = body,
    )

    // --- edition JSON decode: the "body" key ---

    @Test
    fun editionEntryWithBodyDecodes() {
        val entry = """
            {"title":"High Wind Warning tonight for northwest Oklahoma",
             "source":"StarBrook Newsroom",
             "excerpt":"$windExcerpt",
             "link":"https://makrydensystems.com/news/read?original=df3f915f-44d4-457d-a5df-ffbac998d777",
             "published":1795903249687,
             "section":"local",
             "body":"A cold front moves through Oklahoma tonight.\n\nWinds decrease overnight as the low moves east.",
             "origin":"starbrook","label":"StarBrook Original","coverage":[]}
        """.trimIndent()
        val story = json.decodeFromString<Story>(entry)
        assertEquals(
            "A cold front moves through Oklahoma tonight.\n\nWinds decrease overnight as the low moves east.",
            story.body,
        )
        assertEquals(windExcerpt, story.excerpt)
    }

    @Test
    fun editionEntryWithoutBodyDecodesToNull() {
        val entry = """
            {"title":"Senate passes bill","source":"BBC News",
             "excerpt":"The Senate passed the bill late Tuesday.",
             "link":"https://makrydensystems.com/news/read?u=https://www.bbc.com/news/x",
             "published":1795903249687,"section":"national"}
        """.trimIndent()
        val story = json.decodeFromString<Story>(entry)
        assertNull(story.body)
    }

    // --- storedBodyParagraphs ---

    @Test
    fun storedBodyReturnsParagraphs() {
        val paragraphs = storedBodyParagraphs(
            storyWithBody("A cold front moves through Oklahoma tonight.\n\nWinds decrease overnight as the low moves east."),
        )
        assertEquals(
            listOf(
                "A cold front moves through Oklahoma tonight.",
                "Winds decrease overnight as the low moves east.",
            ),
            paragraphs,
        )
    }

    @Test
    fun storedBodyNullWhenBodyMissingOrBlank() {
        assertNull(storedBodyParagraphs(storyWithBody(null)))
        assertNull(storedBodyParagraphs(storyWithBody("   ")))
    }

    @Test
    fun storedBodyIsLongerThanTheTruncatedExcerpt() {
        // The defect, in numbers: the reader showed 194 chars ending
        // "…"; the stored body is the full text.
        val body = "A cold front moves through Oklahoma tonight, bringing strong north winds this evening and overnight. " +
            "Another relatively warm day is expected today ahead of the front. " +
        "The strongest winds are expected in western Oklahoma, the National Weather Service in Norman said in its forecast."
        val paragraphs = storedBodyParagraphs(storyWithBody(body))
        assertTrue(paragraphs!!.joinToString(" ").length > windExcerpt.length)
        assertTrue(!paragraphs.joinToString(" ").endsWith("…"))
    }

    // --- both domains (2026-12-12) ---

    @Test
    fun newDomainOriginalLinkDecodesAndParses() {
        val entry = """
            {"title":"High Wind Warning tonight for northwest Oklahoma",
             "source":"StarBrook Newsroom",
             "excerpt":"$windExcerpt",
             "link":"https://starbrooknews.com/read?original=df3f915f-44d4-457d-a5df-ffbac998d777",
             "published":1795903249687,
             "section":"local",
             "body":"A cold front moves through Oklahoma tonight."}
        """.trimIndent()
        val story = json.decodeFromString<Story>(entry)
        assertEquals(
            "df3f915f-44d4-457d-a5df-ffbac998d777",
            NewsLinks.parseReadLink(story.link).originalId,
        )
        // Same canonical identity as the old-domain Original link,
        // so a Shelf save under either domain is one row.
        assertEquals(
            NewsLinks.canonicalShelfUrl(
                "https://makrydensystems.com/news/read?original=df3f915f-44d4-457d-a5df-ffbac998d777",
            ),
            NewsLinks.canonicalShelfUrl(story.link),
        )
    }
}
