package com.makrydensystems.news.data

/**
 * School closings — app parity with starbrooknews.com/closings/
 * (Build 45 prep, 2026-12-14). Same API, same honesty rules as web:
 * silence is NEVER "open"; a status is asserted only from an explicit
 * district announcement with source + checked time; a check older
 * than 3 hours downgrades to unknown. Pure JVM for unit tests.
 * Destination: app/src/main/java/com/makrydensystems/news/data/Closings.kt
 */

data class ClosingDistrict(
    val id: String = "",
    val name: String = "",
    val state: String = "",
    val sharePct: Double = 0.0,
    val phone: String = "",
    val website: String = "",
    val city: String = "",
    val ncesUrl: String = "",
    /** "closed" | "delayed" | "open" | "unknown" (raw, pre-staleness) */
    val status: String = "unknown",
    /** "today" | "tomorrow" | null */
    val appliesTo: String? = null,
    val evidence: String = "",
    val tier: Int = 4,
    val checkedAtMs: Long? = null,
    val sourceUrl: String = "",
    val note: String = "",
)

data class ClosingsPayload(
    val zip: String,
    val checkedAtMs: Long,
    val districts: List<ClosingDistrict>,
)

const val CLOSINGS_STALE_MS: Long = 3 * 60 * 60 * 1000L

/** The honesty core, mirrored from the web page and the API. */
fun closingEffectiveStatus(d: ClosingDistrict, nowMs: Long): String {
    if (d.status != "closed" && d.status != "delayed" && d.status != "open") {
        return "unknown"
    }
    val at = d.checkedAtMs ?: return "unknown"
    if (nowMs - at > CLOSINGS_STALE_MS) return "unknown"
    return d.status
}

fun closingStatusLabel(status: String): String = when (status) {
    "closed" -> "Closed"
    "delayed" -> "Delayed"
    "open" -> "Open"
    else -> "No announcement found"
}

/** Pinned ("my district") first, then by share of the ZIP's homes. */
fun closingsOrdered(
    districts: List<ClosingDistrict>,
    pinnedId: String?,
): List<ClosingDistrict> = districts.sortedWith(
    compareByDescending<ClosingDistrict> { it.id == pinnedId }
        .thenByDescending { it.sharePct },
)

fun closingsDetail(d: ClosingDistrict, nowMs: Long, checkedLabel: String): String {
    val st = closingEffectiveStatus(d, nowMs)
    return when {
        st != "unknown" ->
            (if (d.appliesTo == "tomorrow") "For tomorrow: " else "For today: ") +
                d.evidence.ifBlank { closingStatusLabel(st) }
        d.status != "unknown" ->
            "Last announcement found said \"${closingStatusLabel(d.status)}\", " +
                "but that check is over 3 hours old, so it is shown as unknown " +
                "until re-checked."
        else ->
            "No announcement found as of $checkedLabel — that is not the same " +
                "as open. Check with the district directly."
    }
}
