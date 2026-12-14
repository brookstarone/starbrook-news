package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lane D: FollowLogic parity with web tests/test_my_starbrook.js.
 * Landing drops this into app/src/test/.../data/ with the rest.
 */
class FollowLogicTest {

    private fun story(
        title: String,
        section: String,
        published: Long = 0L,
        link: String = "https://example.com/$title",
    ) = Story(
        title = title, source = "AP", excerpt = "", link = link,
        published = published, section = section,
    )

    @Test
    fun promiseNeverPrice() {
        assertTrue(FollowLogic.PROMISE.contains("Never your price"))
        assertTrue(FollowLogic.PROMISE.contains("free for everyone"))
    }

    @Test
    fun addDedupeNormalize() {
        var store = FollowStore()
        store = FollowLogic.add(store, "ticker", "\$aapl", 1)
        assertEquals("AAPL", store.follows[0].id)
        store = FollowLogic.add(store, "ticker", "AAPL", 2)
        assertEquals(1, store.follows.size)
        store = FollowLogic.add(store, "section", "politics", 3)
        assertEquals("National & Politics", store.follows[1].label)
        store = FollowLogic.add(store, "section", "nope", 4)
        assertEquals(2, store.follows.size)
    }

    @Test
    fun mergeDoesNotResurrectRemoved() {
        var phone = FollowLogic.add(FollowStore(), "team", "Lions", 100)
        var web = FollowLogic.remove(phone, "team", "lions", 200)
        assertEquals(0, FollowLogic.merge(phone, web).follows.size)
        web = FollowLogic.add(web, "team", "Lions", 300)
        assertEquals(1, FollowLogic.merge(phone, web).follows.size)
        phone = FollowLogic.add(phone, "topic", "Oklahoma City", 400)
        assertEquals(2, FollowLogic.merge(phone, web).follows.size)
    }

    @Test
    fun matchScoringAndWordBoundary() {
        var store = FollowStore()
        store = FollowLogic.add(store, "section", "sports", 1)
        store = FollowLogic.add(store, "team", "Lions", 2)
        val hit = FollowLogic.match(story("Lions win again", "sports"),
            store.follows)
        assertEquals(5, hit.first)
        val miss = FollowLogic.match(
            story("Lionel Richie tours", "culture"), store.follows)
        assertEquals(0, miss.first)
    }

    @Test
    fun your60FiniteAndHonest() {
        val stories = listOf(
            story("Top one", "world", published = 50),
            story("Lions win", "sports", published = 10),
            story("Markets up", "business", published = 40),
        )
        val none = FollowLogic.your60(stories, emptyList())
        assertFalse(none.personalized)
        assertEquals("Top one", none.items[0].story.title)
        val store = FollowLogic.add(FollowStore(), "team", "Lions", 1)
        val mine = FollowLogic.your60(stories, store.follows, limit = 2)
        assertTrue(mine.personalized)
        assertEquals(2, mine.items.size)
        assertEquals("Lions win", mine.items[0].story.title)
        assertEquals("Top story", mine.items[1].reasons[0])
        assertEquals(18, mine.estSeconds)
    }

    @Test
    fun jsonRoundTripWebShape() {
        var store = FollowLogic.add(FollowStore(), "ticker", "NVDA", 7)
        store = FollowLogic.remove(
            FollowLogic.add(store, "team", "Lions", 8), "team", "Lions", 9)
        val back = FollowLogic.fromJson(FollowLogic.toJson(store))
        assertEquals(store.follows, back.follows)
        assertEquals(store.removed, back.removed)
        assertNull(FollowLogic.sanitize(Follow("bogus", "x", "x", 0)))
    }

    @Test
    fun sameClusterOneStoryOnce() {
        // Premium lane B (2026-12-14): same person + event class is
        // one briefing slot, even with different wording/links.
        assertTrue(
            FollowLogic.sameCluster(
                "Former Prime Minister Paul Martin dies at 87",
                "Paul Martin, former Canadian prime minister, has died",
            ),
        )
        assertTrue(
            FollowLogic.sameCluster(
                "Lions beat Packers in overtime thriller",
                "Lions beat Packers in overtime thriller",
            ),
        )
        assertFalse(
            FollowLogic.sameCluster(
                "Lions beat Packers in overtime thriller",
                "City council approves new library budget",
            ),
        )
        assertFalse(FollowLogic.sameCluster("", "Anything at all"))
    }

    @Test
    fun your60DedupesSameCluster() {
        val stories = listOf(
            story(
                "Former Prime Minister Paul Martin dies at 87", "world",
                published = 50, link = "https://example.com/a",
            ),
            story(
                "Paul Martin, former Canadian prime minister, has died",
                "politics", published = 49, link = "https://example.com/b",
            ),
            story("Markets climb on jobs report", "business", published = 48),
        )
        val briefing = FollowLogic.your60(stories, emptyList(), limit = 3)
        val titles = briefing.items.map { it.story.title }
        assertEquals(2, titles.size)
        assertEquals(1, titles.count { it.contains("Paul Martin") })
    }
}
