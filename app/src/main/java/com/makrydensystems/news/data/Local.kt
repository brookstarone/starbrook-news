package com.makrydensystems.news.data

/**
 * Local layer — app parity with starbrooknews.com/local/ (Build 45
 * prep). Same API (/api/local?zip=), same ZIP (effectiveZipFlow),
 * same tier honesty: A = verified local source, B = market known
 * with no verified feed yet, C = regional/state. Tier B/C must
 * never render national headlines as local.
 * Destination: app/src/main/java/com/makrydensystems/news/data/Local.kt
 * Screen wiring: a "Local" section on the Weather tab (or its own
 * route "local") rendering market + headlines + weather + nearest
 * teams + closings districts from one LocalPayload fetch, mirroring
 * ClosingsScreen's NeedZip/Loading/Failed honesty states.
 */

data class LocalMarket(
    val city: String = "",
    val state: String = "",
    val distanceMi: Int = 0,
    /** "A" | "B" | "C" */
    val tier: String = "C",
    val feed: String? = null,
    val note: String = "",
)

data class LocalHeadline(
    val title: String = "",
    val link: String = "",
    val published: String? = null,
)

data class NearestTeam(
    val league: String = "",
    val abbr: String = "",
    val name: String = "",
    val city: String = "",
    val distanceMi: Int = 0,
    val gameTodayName: String? = null,
    val gameTodayDetail: String? = null,
)

data class LocalPayload(
    val zip: String,
    val place: String = "",
    val stateCode: String = "",
    val market: LocalMarket? = null,
    val headlines: List<LocalHeadline>? = null,
    val nearestTeams: List<NearestTeam> = emptyList(),
    val closingsDistricts: List<String> = emptyList(),
)

fun localTierLabel(tier: String): String = when (tier) {
    "A" -> "Verified local source"
    "B" -> "Market known — no verified local feed yet"
    else -> "Regional coverage"
}

/** Headlines render only for Tier A; anything else is the honest gap. */
fun localHeadlinesVisible(payload: LocalPayload): Boolean =
    payload.market?.tier == "A" && !payload.headlines.isNullOrEmpty()
