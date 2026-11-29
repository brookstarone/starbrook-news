package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Unit tests for the feed-order fix (2026-11-28): the app feed was
 * newest-first (`ORDER BY published DESC`), NOT the edition's curated
 * order. The Black Friday amendment re-stamped its `published` to
 * amendment time (2026-11-28 22:38:26 UTC — the newest timestamp in
 * the evening edition), so it leapfrogged the lead: the app led with
 * Black Friday while the website led with Netanyahu. The fix stamps
 * each story's flat-list index at insert ([withEditionPositions]) and
 * orders by it ([sortStoriesForDisplay] mirrors the DAO's
 * `ORDER BY editionPosition ASC, published DESC`).
 *
 * JVM-only, like StoryBodyTest: withEditionPositions /
 * sortStoriesForDisplay are pure. Tests are written but never executed
 * anywhere — no Kotlin toolchain on this VM and CI is build-only.
 */
class EditionOrderTest {

    // The 2026-11-28 evening edition, reduced: Netanyahu leads the
    // flat list; the Black Friday amendment sits at flat index 5
    // (head of Business) with `published` re-stamped to amendment
    // time — newer than every story in the edition, including the lead.
    private val leadMs = Instant.parse("2026-11-28T20:05:00Z").toEpochMilli()
    private val amendmentMs = Instant.parse("2026-11-28T22:38:26Z").toEpochMilli()

    private fun story(title: String, published: Long, section: String = "national") =
        Story(
            title = title,
            source = "Test",
            excerpt = null,
            link = "https://example.com/${title.hashCode()}",
            published = published,
            section = section,
        )

    private fun eveningFlatList(): List<Story> = listOf(
        story("Netanyahu addresses the nation", leadMs),
        story("Second story", leadMs - 60_000),
        story("Third story", leadMs - 120_000),
        story("Fourth story", leadMs - 180_000),
        story("Fifth story", leadMs - 240_000),
        // Amendment: flat index 5, but the NEWEST published timestamp.
        story(
            "Black Friday 2026: the best deals, chased down and verified",
            amendmentMs, "business",
        ),
        story("Seventh story", leadMs - 300_000),
    )

    @Test
    fun restampedAmendmentDoesNotLeapfrogTheLead() {
        val stamped = withEditionPositions(eveningFlatList(), "evening")
        val ordered = sortStoriesForDisplay(stamped)
        assertEquals("Netanyahu addresses the nation", ordered[0].title)
        assertEquals(
            "Black Friday 2026: the best deals, chased down and verified",
            ordered[5].title,
        )
        assertEquals(
            eveningFlatList().map { it.title },
            ordered.map { it.title },
        )
    }

    @Test
    fun publishedDescAloneWouldHavePutBlackFridayFirst() {
        // Documents the bug: this is what the old DAO order did.
        val byPublishedDesc = eveningFlatList().sortedByDescending { it.published }
        assertEquals(
            "Black Friday 2026: the best deals, chased down and verified",
            byPublishedDesc[0].title,
        )
    }

    @Test
    fun positionsAreFlatListIndicesAndEditionIsStamped() {
        val stamped = withEditionPositions(eveningFlatList(), "evening")
        stamped.forEachIndexed { index, s ->
            assertEquals(index, s.editionPosition)
            assertEquals("evening", s.edition)
        }
        assertTrue(stamped.all { it.published > 0 })
    }

    @Test
    fun publishedStillBreaksPositionTies() {
        val tied = listOf(
            story("Older", leadMs).copy(editionPosition = 0),
            story("Newer", leadMs + 60_000).copy(editionPosition = 0),
        )
        assertEquals("Newer", sortStoriesForDisplay(tied)[0].title)
    }

    @Test
    fun emptyAndSingleListsAreSafe() {
        assertTrue(sortStoriesForDisplay(emptyList()).isEmpty())
        assertEquals(1, withEditionPositions(listOf(story("Only", leadMs)), "morning").size)
    }
}
