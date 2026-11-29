package com.makrydensystems.news.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the wind-story reader layout fix (2026-11-28): the
 * wind body arrived as one unbroken block — 1,931 chars, 0 newlines,
 * 11 sentences — and paragraphsOf split only on blank lines, so the
 * reader rendered exactly 1 paragraph: a wall of text. The splitter
 * below groups sentences 2–3 per paragraph. The hero fix
 * (aspect-aware, whole portrait poster) is composable-only and is
 * covered by CI compile + the phone tap-test, not here.
 *
 * JVM-only, like StoryBodyTest: splitSentences / splitLongParagraph /
 * paragraphsOf are pure. Tests are written but never executed
 * anywhere — no Kotlin toolchain on this VM and CI is build-only.
 */
class ReaderParagraphsTest {

    // The 2026-11-28 wind story's body, verbatim from the live
    // evening edition (1,931 chars, 0 newlines, 11 sentences).
    private val windBody = """A cold front moves through Oklahoma tonight, bringing strong north winds this evening and overnight, especially in western Oklahoma, the National Weather Service in Norman said in its forecast discussion issued at 5:13 AM CST Saturday. Another relatively warm day is expected today ahead of the front, with highs still expected to be above average for the date, though increasing clouds ahead of the approaching storm system will somewhat limit the heating. The High Wind Watch has been upgraded to a High Wind Warning across portions of northwestern and western Oklahoma, and the watch has been expanded a little to the east to include Blaine, Major and Alfalfa Counties. The surface pressure gradient is forecast to be quite high this evening between the surface low deepening to 995 or 996 mb as it moves into the area and a 1023/1024 mb surface high in southeast Colorado. Wind gusts behind the frontal boundary may exceed 50 knots, especially across the western third of Oklahoma and western north Texas. The High Wind Warning runs from 7 PM this evening to 6 AM CST Sunday for zones OKZ004-005-009-010-014-021, and a Wind Advisory runs from 9 PM this evening to 8 AM CST Sunday for zones OKZ007-008-012-013-018>020-024>032-039>048-050>052. Farther east, the remainder of the forecast area will likely meet advisory criteria. The winds will decrease somewhat from west to east overnight as the surface low moves from Oklahoma toward the Ozarks and begins to fill. Temperatures will be cooler Sunday in the wake of the cold front, but the surface ridge moves quickly to the east on Sunday night, allowing southerly flow to return on Monday with slightly warmer temperatures expected. The warming trend continues Tuesday and Wednesday, peaking on Wednesday. The highest precipitation chances move in Wednesday night and move out Thursday night if this timing holds, with a cooler but still seasonable airmass behind that system.""".trimIndent()

    @Test
    fun windBodySplitsIntoElevenSentences() {
        val sentences = splitSentences(windBody)
        assertEquals(11, sentences.size)
        assertTrue(sentences[0].startsWith("A cold front moves through Oklahoma tonight"))
        assertTrue(sentences[0].endsWith("5:13 AM CST Saturday."))
        assertTrue(sentences[10].endsWith("behind that system."))
    }

    @Test
    fun abbreviationsTimesAndDecimalsNeverSplit() {
        val sentences = splitSentences(
            "The U.S. Senate met Nov. 17. Dr. Smith spoke at 5:13 AM. Gusts hit 45.5 mph. The bill passed.",
        )
        assertEquals(
            listOf(
                "The U.S. Senate met Nov. 17.",
                "Dr. Smith spoke at 5:13 AM.",
                "Gusts hit 45.5 mph.",
                "The bill passed.",
            ),
            sentences,
        )
    }

    @Test
    fun closingQuoteStillEndsTheSentence() {
        assertEquals(
            listOf("She said \"the storm is coming.\"", "Then she left."),
            splitSentences("She said \"the storm is coming.\" Then she left."),
        )
    }

    @Test
    fun splitSentencesHandlesBlankInput() {
        assertEquals(emptyList<String>(), splitSentences(""))
        assertEquals(emptyList<String>(), splitSentences("   "))
    }

    @Test
    fun windBodyBecomesFourParagraphs() {
        val paragraphs = splitLongParagraph(windBody)
        assertEquals(4, paragraphs.size)
        // 11 sentences grouped 3-3-3-2.
        assertEquals(3, splitSentences(paragraphs[0]).size)
        assertEquals(3, splitSentences(paragraphs[1]).size)
        assertEquals(3, splitSentences(paragraphs[2]).size)
        assertEquals(2, splitSentences(paragraphs[3]).size)
        // No text lost or duplicated in the regrouping.
        assertEquals(
            windBody.replace(Regex("\\s+"), " ").trim(),
            paragraphs.joinToString(" "),
        )
    }

    @Test
    fun shortParagraphsAreLeftUntouched() {
        val one = "Winds decrease overnight as the low moves east."
        assertEquals(listOf(one), splitLongParagraph(one))
        val two = "Winds decrease overnight. Temperatures fall Sunday."
        assertEquals(listOf(two), splitLongParagraph(two))
    }

    @Test
    fun paragraphsOfSplitsTheWindWallButKeepsBlankLineParagraphs() {
        assertEquals(4, paragraphsOf(windBody).size)
        assertEquals(
            listOf(
                "A cold front moves through Oklahoma tonight.",
                "Winds decrease overnight as the low moves east.",
            ),
            paragraphsOf(
                "A cold front moves through Oklahoma tonight.\n\nWinds decrease overnight as the low moves east.",
            ),
        )
    }
}
