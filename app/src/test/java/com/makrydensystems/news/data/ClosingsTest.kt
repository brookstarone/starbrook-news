package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * School closings honesty rules (Build 45 prep) — mirror of the web
 * tests in starbrook-closings-work/tests/test-closings.mjs.
 * Destination: app/src/test/java/com/makrydensystems/news/data/ClosingsTest.kt
 */
class ClosingsTest {

    private val now = 1_800_000_000_000L

    @Test fun silenceIsNeverOpen() {
        val d = ClosingDistrict(status = "unknown", checkedAtMs = now)
        assertEquals("unknown", closingEffectiveStatus(d, now))
        assertEquals("No announcement found", closingStatusLabel("unknown"))
    }

    @Test fun garbageStatusIsUnknown() {
        val d = ClosingDistrict(status = "fine", checkedAtMs = now)
        assertEquals("unknown", closingEffectiveStatus(d, now))
    }

    @Test fun freshClosedStaysClosed() {
        val d = ClosingDistrict(status = "closed", checkedAtMs = now - 1_000)
        assertEquals("closed", closingEffectiveStatus(d, now))
    }

    @Test fun staleOver3hDowngradesToUnknown() {
        val d = ClosingDistrict(
            status = "open",
            checkedAtMs = now - CLOSINGS_STALE_MS - 1,
        )
        assertEquals("unknown", closingEffectiveStatus(d, now))
    }

    @Test fun exactly3hIsFresh() {
        val d = ClosingDistrict(
            status = "open",
            checkedAtMs = now - CLOSINGS_STALE_MS,
        )
        assertEquals("open", closingEffectiveStatus(d, now))
    }

    @Test fun noCheckTimeIsUnknown() {
        val d = ClosingDistrict(status = "closed", checkedAtMs = null)
        assertEquals("unknown", closingEffectiveStatus(d, now))
    }

    @Test fun pinnedDistrictSortsFirst() {
        val a = ClosingDistrict(id = "a", sharePct = 90.0)
        val b = ClosingDistrict(id = "b", sharePct = 10.0)
        assertEquals(listOf(b, a), closingsOrdered(listOf(a, b), "b"))
        assertEquals(listOf(a, b), closingsOrdered(listOf(b, a), null))
    }

    @Test fun unknownDetailNeverSaysOpen() {
        val d = ClosingDistrict(status = "unknown", checkedAtMs = now)
        val detail = closingsDetail(d, now, "6:00 AM")
        assertEquals(true, detail.contains("No announcement found as of 6:00 AM"))
        assertEquals(true, detail.contains("not the same as open"))
    }
}
