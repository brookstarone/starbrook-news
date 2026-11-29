package com.makrydensystems.news.ui

import com.makrydensystems.news.data.model.isPlausibleStoryPublished
import com.makrydensystems.news.ui.components.formatRelativeTime
import com.makrydensystems.news.ui.components.formatStoryRelativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the implausible-date guard (2026-11-28, "296w ago"
 * bug): a saved CBS story ("Trump says Iran may be working on
 * biological weapons", genuinely Nov 18–19 2026) rendered "296w ago"
 * because its stored `published` was ~March 2021. [formatRelativeTime]
 * itself is correct — the data is bad — so the guard lives in
 * [isPlausibleStoryPublished] / [formatStoryRelativeTime]: an
 * implausible timestamp never renders as an age.
 *
 * JVM-only: all three functions are pure (explicit `nowMillis`), so
 * the tests pin `now` and never depend on the wall clock.
 */
class FormatStoryTimeTest {

    // 2026-11-28 18:00 UTC — the evening the bug was reported.
    private val now = 1_795_888_800_000L

    // ~March 2021, the stored `published` on the saved CBS story.
    // At `now` this is 2,077 days = 296 weeks old.
    private val march2021 = 1_616_371_200_000L

    // --- the reported case ---

    @Test
    fun unguardedFormatterReproducesTheBug() {
        // Proof the bug is in the data, not the formatter: the old
        // call site really did print "296w ago" for this timestamp.
        assertEquals("296w ago", formatRelativeTime(march2021, now))
    }

    @Test
    fun march2021StoryNeverRendersAnAge() {
        assertFalse(isPlausibleStoryPublished(march2021, now))
        assertEquals("", formatStoryRelativeTime(march2021, now))
    }

    // --- missing / future timestamps ---

    @Test
    fun missingTimestampIsImplausible() {
        assertFalse(isPlausibleStoryPublished(0L, now))
        assertFalse(isPlausibleStoryPublished(-1L, now))
        assertEquals("", formatStoryRelativeTime(0L, now))
    }

    @Test
    fun slightlyFutureTimestampIsClockSkewNotImplausible() {
        // 30 minutes ahead: within the skew tolerance, reads "just now".
        assertTrue(isPlausibleStoryPublished(now + 30 * 60_000L, now))
        assertEquals("just now", formatStoryRelativeTime(now + 30 * 60_000L, now))
    }

    @Test
    fun wildlyFutureTimestampIsImplausible() {
        assertFalse(isPlausibleStoryPublished(now + 2 * 60 * 60_000L, now))
        assertEquals("", formatStoryRelativeTime(now + 2 * 60 * 60_000L, now))
    }

    // --- plausible ages still render exactly as before ---

    @Test
    fun recentStoriesRenderAsBefore() {
        assertEquals("5m ago", formatStoryRelativeTime(now - 5 * 60_000L, now))
        assertEquals("3h ago", formatStoryRelativeTime(now - 3 * 60 * 60_000L, now))
        assertEquals("2d ago", formatStoryRelativeTime(now - 2 * 24 * 60 * 60_000L, now))
        assertEquals("1w ago", formatStoryRelativeTime(now - 10 * 24 * 60 * 60_000L, now))
        assertEquals("4w ago", formatStoryRelativeTime(now - 29 * 24 * 60 * 60_000L, now))
    }

    // --- the boundary: 30 days ---

    @Test
    fun olderThanThirtyDaysIsImplausible() {
        assertFalse(isPlausibleStoryPublished(now - 31 * 24 * 60 * 60_000L, now))
        assertEquals("", formatStoryRelativeTime(now - 31 * 24 * 60 * 60_000L, now))
    }
}
