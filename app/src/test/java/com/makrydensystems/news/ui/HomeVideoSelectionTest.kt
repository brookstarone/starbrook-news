package com.makrydensystems.news.ui

import com.makrydensystems.news.data.model.BriefingVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * R-19 / R-45 / R-20 (2026-11-25): the newest breaking video is the
 * newest BREAKING entry wherever it sits; the Home video row pins the
 * daily briefings first; the fallback label names the real source.
 */
class HomeVideoSelectionTest {

    private fun video(
        id: String,
        date: String = "2026-11-25",
        edition: String = "",
        isBreaking: Boolean = false,
        title: String = id,
    ) = BriefingVideo(
        id = id,
        date = date,
        edition = edition,
        isBreaking = isBreaking,
        title = title,
        duration = "1:30",
        file = "$id.mp4",
        posterUrl = null,
    )

    // 2026-11-25 13:00 America/Chicago.
    private val nowMs = java.time.LocalDateTime.parse("2026-11-25T13:00:00")
        .atZone(java.time.ZoneId.of("America/Chicago")).toInstant().toEpochMilli()

    // Manifest order, newest first: close, flash, midday, evening, morning.
    private val manifest = listOf(
        video("2026-11-25-close", edition = "business-close"),
        video("2026-11-25-breaking-1147", edition = "breaking", isBreaking = true, title = "Flash 11:47"),
        video("2026-11-25-midday", edition = "business-midday"),
        video("2026-11-25-evening", edition = "evening"),
        video("2026-11-25-morning", edition = "morning"),
        video("2026-11-24-morning", date = "2026-11-24", edition = "morning"),
    )

    @Test
    fun `newest breaking video is found behind the business close video`() {
        assertEquals("2026-11-25-breaking-1147", newestBreakingVideo(manifest, nowMs)?.id)
    }

    @Test
    fun `no breaking video means no top card and no banner`() {
        val noFlash = manifest.filter { !it.isBreaking }
        assertNull(newestBreakingVideo(noFlash, nowMs))
        assertNull(newestUnseenBreakingVideo(noFlash, null, nowMs))
    }

    @Test
    fun `unseen breaking video prompts until it is seen`() {
        assertEquals("2026-11-25-breaking-1147", newestUnseenBreakingVideo(manifest, null, nowMs)?.id)
        assertNull(newestUnseenBreakingVideo(manifest, "2026-11-25-breaking-1147", nowMs))
    }

    @Test
    fun `an older unseen flash still prompts when the newest is seen`() {
        val twoFlashes = listOf(
            video("2026-11-25-breaking-1200", isBreaking = true),
            video("2026-11-25-breaking-1100", isBreaking = true),
        )
        assertEquals(
            "2026-11-25-breaking-1100",
            newestUnseenBreakingVideo(
                twoFlashes, "2026-11-25-breaking-1200", nowMs,
            )?.id,
        )
    }

    @Test
    fun `home row pins morning and evening briefings then flash then business`() {
        assertEquals(
            listOf(
                "2026-11-25-morning",
                "2026-11-25-evening",
                "2026-11-25-breaking-1147",
                "2026-11-25-close",
            ),
            selectHomeVideos(manifest, nowMs).map { it.id },
        )
    }

    @Test
    fun `home row on a quiet day is just the two briefings`() {
        val quiet = manifest.filter { it.edition == "morning" || it.edition == "evening" }
        assertEquals(
            listOf("2026-11-25-morning", "2026-11-25-evening"),
            selectHomeVideos(quiet, nowMs).map { it.id },
        )
    }

    @Test
    fun `home row is empty when there are no videos`() {
        assertEquals(emptyList<BriefingVideo>(), selectHomeVideos(emptyList(), nowMs))
    }

    @Test
    fun `stale flash gets no top card, banner or home slot`() {
        // Lee Majors case: flash 10:22, checked 19:37 same day (>6h).
        val eveningMs = java.time.LocalDateTime.parse("2026-11-25T19:37:00")
            .atZone(java.time.ZoneId.of("America/Chicago"))
            .toInstant().toEpochMilli()
        val stale = listOf(
            video("2026-11-25-breaking-1022", edition = "breaking", isBreaking = true),
            video("2026-11-25-evening", edition = "evening"),
        )
        assertNull(newestBreakingVideo(stale, eveningMs))
        assertNull(newestUnseenBreakingVideo(stale, null, eveningMs))
        assertEquals(
            listOf("2026-11-25-evening"),
            selectHomeVideos(stale, eveningMs).map { it.id },
        )
    }

    @Test
    fun `friday market close is not pinned on sunday`() {
        val sundayMs = java.time.LocalDateTime.parse("2026-12-13T19:37:00")
            .atZone(java.time.ZoneId.of("America/Chicago"))
            .toInstant().toEpochMilli()
        val weekend = listOf(
            video("2026-12-13-evening", date = "2026-12-13", edition = "evening"),
            video("2026-12-13-morning", date = "2026-12-13", edition = "morning"),
            video(
                "2026-12-11-business-close", date = "2026-12-11",
                edition = "business-close",
            ),
        )
        assertEquals(
            listOf("2026-12-13-morning", "2026-12-13-evening"),
            selectHomeVideos(weekend, sundayMs).map { it.id },
        )
    }

    @Test
    fun `fallback note is null when the source is the requested edition`() {
        assertNull(editionFallbackNote("morning", "morning"))
        assertNull(editionFallbackNote("evening", null))
    }

    @Test
    fun `fallback note names the other edition`() {
        assertEquals(
            "Showing the morning edition — the evening edition isn't out yet.",
            editionFallbackNote("evening", "morning"),
        )
    }

    @Test
    fun `fallback note names latest when latest is the source`() {
        assertEquals(
            "Showing the latest stories — the evening edition isn't out yet.",
            editionFallbackNote("evening", "latest"),
        )
    }
}
