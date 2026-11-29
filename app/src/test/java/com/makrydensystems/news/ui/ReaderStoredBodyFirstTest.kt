package com.makrydensystems.news.ui

import com.makrydensystems.news.data.ExtractResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the stored-body-first reader fix (2026-11-28):
 * a cached/saved story that ALSO has an article URL must consult
 * its stored body BEFORE live extraction — Build 33 only consulted
 * the stored body when there was NO URL at all, so a story with a
 * URL went straight to extraction and a failed extraction was
 * terminal (Found + Unavailable), even when the edition entry
 * carried the full text.
 *
 * JVM-only: [bodyForUrlStory] is pure and takes the extraction as
 * a lambda, so tests can prove extraction is never invoked when a
 * stored body exists. The full [ReadViewModel] branch is covered by
 * CI compile + the phone tap-test (the ViewModel is private to
 * ReadScreen).
 */
class ReaderStoredBodyFirstTest {

    private val stored = listOf(
        "A cold front moves through Oklahoma tonight.",
        "Winds decrease overnight as the low moves east.",
    )

    @Test
    fun storedBodyWinsAndExtractionNeverRuns() {
        var extractCalled = false
        val body = bodyForUrlStory(stored) {
            extractCalled = true
            ExtractResult.Unavailable("must not be called")
        }
        assertEquals(BodyState.Ready(stored), body)
        assertFalse(extractCalled)
    }

    @Test
    fun storedBodyWinsEvenWhenExtractionWouldSucceed() {
        // The stored edition text is authoritative: a live extract
        // must not replace it (or get the chance to fail over it).
        var extractCalled = false
        val body = bodyForUrlStory(stored) {
            extractCalled = true
            ExtractResult.Ok("Live text that must not win.")
        }
        assertEquals(BodyState.Ready(stored), body)
        assertFalse(extractCalled)
    }

    @Test
    fun noStoredBodyExtractsLive() {
        val body = bodyForUrlStory(null) {
            ExtractResult.Ok("Live paragraph one.\n\nLive paragraph two.")
        }
        assertEquals(
            BodyState.Ready(listOf("Live paragraph one.", "Live paragraph two.")),
            body,
        )
    }

    @Test
    fun noStoredBodyExtractionFailureIsUnavailable() {
        var extractCalled = false
        val body = bodyForUrlStory(null) {
            extractCalled = true
            ExtractResult.Unavailable("blocked")
        }
        assertEquals(BodyState.Unavailable, body)
        assertTrue(extractCalled)
    }
}
