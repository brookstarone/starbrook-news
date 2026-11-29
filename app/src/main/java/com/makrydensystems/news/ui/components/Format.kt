package com.makrydensystems.news.ui.components

import com.makrydensystems.news.data.model.isPlausibleStoryPublished
import java.util.concurrent.TimeUnit

/**
 * Relative time for story timestamps, matching the web's friendly
 * phrasing ("12m ago", "2h ago"). Epoch millis in, short string out.
 * A missing timestamp (0 or negative — a saved story with no
 * published value) has no honest age: "" so callers can omit the
 * time element instead of rendering "~2920w ago" (R-41). Future
 * timestamps read "just now".
 */
internal fun formatRelativeTime(publishedMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (publishedMillis <= 0) return ""
    val diff = (nowMillis - publishedMillis).coerceAtLeast(0L)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
    if (minutes < 1) return "just now"
    if (minutes < 60) return "${minutes}m ago"
    val hours = TimeUnit.MILLISECONDS.toHours(diff)
    if (hours < 24) return "${hours}h ago"
    val days = TimeUnit.MILLISECONDS.toDays(diff)
    if (days < 7) return "${days}d ago"
    val weeks = days / 7
    return "${weeks}w ago"
}

/**
 * Story age for story cards / strips — [formatRelativeTime] guarded
 * by [isPlausibleStoryPublished] (2026-11-28, "296w ago" bug: a saved
 * CBS story genuinely from Nov 18–19 2026 carried a March 2021
 * `published` and rendered "296w ago"). An implausible timestamp
 * returns "" so the caller omits the time element instead of
 * printing a nonsense age — the source alone stands. Use this for
 * STORY timestamps only; [formatRelativeTime] stays the unguarded
 * formatter for anything that can legitimately be old (Portal
 * message timestamps).
 */
internal fun formatStoryRelativeTime(
    publishedMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String =
    if (isPlausibleStoryPublished(publishedMillis, nowMillis)) {
        formatRelativeTime(publishedMillis, nowMillis)
    } else {
        ""
    }

/** Section labels as the reader sees them — title case, never raw keys. */
internal fun formatSection(section: String): String {
    val trimmed = section.trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.lowercase().replaceFirstChar { it.uppercaseChar() }
}
