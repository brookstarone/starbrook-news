package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.CoverageStory
import com.makrydensystems.news.data.model.Story

/**
 * Badge integrity — app parity port of the web Wave 1 rules
 * (2026-12-13, page JS `gatedOutlets` / `isNonBadgeStory`, embed
 * `gated_outlets`, edition.ts `clusterCoverage`). Keep the three
 * layers identical:
 *  1. Coverage is deduped by outlet; the primary's own outlet never
 *     counts as corroboration.
 *  2. Betting/odds, listicle, opinion and how-to-watch/listen guide
 *     headlines never carry or earn the badge.
 *  3. Headline-similarity gate: a coverage headline must share >=2
 *     significant words with the primary at Jaccard >= 0.18 (or >=4
 *     shared words). One shared name is not one event.
 *
 * Pure JVM (no Android) so unit tests cover it directly.
 */

/** Betting/odds/picks content is not a corroborated news event. */
fun isBettingStory(title: String?): Boolean =
    Regex(
        """\b(odds|picks|prediction|predictions|spread|betting|bettors|best bets|parlay|over/under|moneyline|prop bets?)\b""",
        RegexOption.IGNORE_CASE,
    ).containsMatchIn(title ?: "")

fun isNonBadgeStory(title: String?): Boolean {
    val t = title ?: ""
    if (isBettingStory(t)) return true
    if (Regex("""^\s*\d+\s+\S""").containsMatchIn(t)) return true // listicle
    if (Regex(
            """\b(ranked|ranking|rankings|best .{0,40} of all time|things to know|what to know)\b""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(t)
    ) return true
    if (Regex(
            """\b(opinion|op-ed|editorial|commentary|column|my take|why i voted|how to watch|how to stream|how to listen|radio coverage|station, channel)\b""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(t)
    ) return true
    return false
}

private val BADGE_STOP = setOf(
    "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with",
    "after", "before", "from", "that", "this", "what", "how", "why",
    "when", "who", "is", "are", "was", "were", "be", "been", "its", "it",
    "as", "at", "by", "up", "out", "into", "over", "under", "new",
    "first", "top", "live", "says", "say", "said", "will", "would",
    "could", "should", "than", "more", "most", "just", "about", "your",
    "you", "his", "her", "their", "our",
)

fun badgeWords(title: String?): Set<String> =
    (title ?: "").lowercase()
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 4 && it !in BADGE_STOP }
        .toSet()

fun headlinesSameEvent(a: String?, b: String?): Boolean {
    val wa = badgeWords(a)
    val wb = badgeWords(b)
    if (wa.isEmpty() || wb.isEmpty()) return false
    val shared = wa.count { it in wb }
    if (shared >= 4) return true
    if (shared < 2) return false
    return shared.toDouble() / (wa.size + wb.size - shared) >= 0.18
}

/** Outlet identity: normalized display name, else the link's host. */
fun outletKey(source: String?, link: String?): String {
    val name = (source ?: "").lowercase().replace(Regex("[^a-z0-9]"), "")
    if (name.isNotEmpty()) return name
    val host = Regex("""^https?://([^/]+)""", RegexOption.IGNORE_CASE)
        .find(link ?: "")?.groupValues?.get(1)?.lowercase() ?: return ""
    return host.removePrefix("www.")
}

/**
 * The coverage entries that may count toward [story]'s badge, primary
 * excluded. Coverage without a headline (old cached payloads) is kept
 * only when it is a distinct outlet — the upstream builders now ship
 * titles and pre-gate, so this is the old-cache safety net, exactly
 * like the web.
 */
fun gatedCoverage(story: Story): List<CoverageStory> {
    if (isNonBadgeStory(story.title)) return emptyList()
    val seen = mutableSetOf(outletKey(story.source, story.link))
    val out = mutableListOf<CoverageStory>()
    for (c in story.coverage) {
        val key = outletKey(c.source, c.link)
        if (key.isEmpty() || key in seen) continue
        if (c.title.isNotBlank() && isNonBadgeStory(c.title)) continue
        if (c.title.isNotBlank() && !headlinesSameEvent(story.title, c.title)) continue
        seen += key
        out += c
    }
    return out
}

/**
 * The outlet count the badge may claim. When the payload carries
 * coverage, recount from the gated list instead of trusting `n`.
 * When it does not (edition JSON without coverage, Room cache rows,
 * saved stories), trust the server-gated `n` — except a non-badge
 * headline (odds/listicle/opinion/guide) always reads 1, so a stale
 * cache can never badge a betting piece. The badge itself renders
 * only at >= 2 (web parity); 1 means no badge.
 */
fun gatedOutletCount(story: Story): Int {
    if (isNonBadgeStory(story.title)) return 1
    if (story.coverage.isNotEmpty()) return 1 + gatedCoverage(story).size
    return story.outletCount.coerceAtLeast(1)
}
