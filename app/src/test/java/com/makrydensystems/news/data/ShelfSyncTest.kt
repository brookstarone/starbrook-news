package com.makrydensystems.news.data

import com.makrydensystems.news.data.PortalRepository.ShelfSyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Unit tests for the Shelf-sync failure fix (2026-11-28): syncShelf()
 * returned Boolean and swallowed every exception, so nine days of
 * failed pushes (nothing landed server-side after 2026-11-19 while
 * local Room held 27 stories) looked exactly like "not signed in".
 * The result now names the failure kind ([ShelfSyncResult]) and the
 * push upserts ON CONFLICT (id) — the old (user_id, url_hash) target
 * is rejected by Postgres (42P10) because that unique index is
 * partial (WHERE deleted=false). Verified live 2026-11-28 in a
 * rolled-back transaction: bare (user_id, url_hash) → 42P10,
 * ON CONFLICT (id) → OK.
 *
 * JVM-only: shelfSyncFailureOf / the conflict-target constant are
 * pure. Tests are written but never executed anywhere — no Kotlin
 * toolchain on this VM and CI is build-only.
 */
class ShelfSyncTest {

    @Test
    fun unauthorizedMapsToExpiredSignIn() {
        val result = shelfSyncFailureOf(
            PortalApiException("Session expired", 401),
        )
        assertTrue(result is ShelfSyncResult.Unauthorized)
        assertEquals(
            "Your sign-in expired — sign in again to sync your Shelf.",
            result.userMessage,
        )
    }

    @Test
    fun oldConflictTargetErrorMapsToServerErrorWithCode() {
        // The exact failure the app hit on every push until this fix:
        // PostgREST 400, Postgres 42P10, from ON CONFLICT
        // (user_id, url_hash) against the partial unique index.
        val result = shelfSyncFailureOf(
            PortalApiException("ON CONFLICT rejected", 400, "42P10"),
        )
        assertTrue(result is ShelfSyncResult.ServerError)
        val server = result as ShelfSyncResult.ServerError
        assertEquals(400, server.status)
        assertEquals("42P10", server.code)
    }

    @Test
    fun otherServerStatusesMapToServerError() {
        val result = shelfSyncFailureOf(
            PortalApiException("Server error", 500),
        )
        assertEquals(ShelfSyncResult.ServerError(500, null), result)
    }

    @Test
    fun transportFailureMapsToOffline() {
        val result = shelfSyncFailureOf(IOException("Network unreachable"))
        assertTrue(result is ShelfSyncResult.Offline)
    }

    @Test
    fun unexpectedFailureIsReportedNotHidden() {
        val result = shelfSyncFailureOf(RuntimeException("boom"))
        assertEquals(ShelfSyncResult.ServerError(0, null), result)
    }

    @Test
    fun upsertConflictTargetIsIdNotUserUrlHash() {
        // Pins the regression: (user_id, url_hash) can never be the
        // target again — Postgres rejects it against the partial index.
        assertEquals("id", SHELF_UPSERT_ON_CONFLICT)
    }

    @Test
    fun everyResultKindHasAPlainUserMessage() {
        val kinds: List<ShelfSyncResult> = listOf(
            ShelfSyncResult.Success(pushed = 27, pulled = 46),
            ShelfSyncResult.Partial(pushed = 3, failed = 24, pullFailed = false),
            ShelfSyncResult.NoSession,
            ShelfSyncResult.Offline,
            ShelfSyncResult.Unauthorized,
            ShelfSyncResult.ServerError(400, "42P10"),
        )
        for (kind in kinds) {
            assertTrue(kind.userMessage.isNotBlank())
        }
        assertTrue(ShelfSyncResult.Success(0, 0).succeeded)
        assertTrue(!ShelfSyncResult.Partial(0, 1, false).succeeded)
    }
}
