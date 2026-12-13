package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.Story
import java.text.Normalizer

/**
 * Search parity — port of the web Wave 1 search (2026-12-13, page JS
 * `searchStories`): tokenized, punctuation/order-insensitive, light
 * stemming, fuzzy misspelling tolerance (edit distance), relevance
 * ranking (title > source > snippet > section, all-tokens + phrase
 * bonuses, recency tiebreak). "Chiefs Bengals" in any order,
 * "Trunp" finds Trump, "spiderman" finds Spider-Man (the joined
 * token is indexed alongside the split tokens), nonsense finds
 * nothing. Pure JVM so unit tests cover it directly.
 */

private val SEARCH_STOP = setOf(
    "the", "a", "an", "and", "or", "of", "to", "in", "on", "for",
    "with", "vs", "versus", "at", "by", "is", "are", "what", "who",
    "when", "where", "how",
)

fun searchNorm(s: String?): String {
    val folded = Normalizer.normalize((s ?: "").lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "")
        .replace(Regex("['\\u2019]"), "")
    return folded.replace(Regex("[^a-z0-9]+"), " ").trim()
}

fun searchStem(w: String): String = when {
    w.length > 5 && w.endsWith("ies") -> w.dropLast(3) + "y"
    w.length > 6 && w.endsWith("ing") -> w.dropLast(3)
    w.length > 5 && w.endsWith("ed") -> w.dropLast(2)
    w.length > 4 && w.endsWith("es") -> w.dropLast(2)
    w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
    else -> w
}

fun searchTokens(s: String?): List<String> =
    searchNorm(s).split(Regex("\\s+"))
        .filter { it.isNotEmpty() && it !in SEARCH_STOP }
        .map(::searchStem)

/**
 * Field tokens plus joined neighbours ("spider man" also indexes
 * "spiderman") so a one-word query matches a hyphenated name and
 * vice versa. The web gets this from its pool titles carrying both
 * forms; the app indexes it explicitly.
 */
private fun fieldTokens(s: String?): List<String> {
    val toks = searchTokens(s)
    if (toks.size < 2) return toks
    val joined = toks.zipWithNext { a, b -> a + b }
    return toks + joined
}

fun editDistance(a: String, b: String, cap: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > cap) return cap + 1
    var prev = IntArray(b.length + 1) { it }
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
        cur[0] = i
        var best = cur[0]
        for (j in 1..b.length) {
            cur[j] = minOf(
                prev[j] + 1,
                cur[j - 1] + 1,
                prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
            )
            if (cur[j] < best) best = cur[j]
        }
        if (best > cap) return cap + 1
        val tmp = prev; prev = cur; cur = tmp
    }
    return prev[b.length]
}

/** 3 exact, 2 prefix, 1 fuzzy (misspelling), 0 no match. */
fun tokenMatch(q: String, fieldTokens: List<String>): Int {
    var best = 0
    for (w in fieldTokens) {
        if (w == q) return 3
        if (q.length >= 3 && w.startsWith(q)) best = maxOf(best, 2)
        else if (w.length >= 3 && q.startsWith(w)) best = maxOf(best, 2)
        else if (q.length >= 4) {
            val cap = if (q.length >= 8) 2 else 1
            if (editDistance(q, w, cap) <= cap) best = maxOf(best, 1)
        }
    }
    return best
}

/**
 * Ranked search over [pool]. A story carried in both editions is
 * ranked under each title and deduped after sorting, so it keeps
 * its best-matching title (the pipeline rewrites titles between
 * editions). Multi-word queries must match at least half their
 * tokens somewhere — one stray word is not a result.
 */
fun rankSearchStories(query: String, pool: List<Story>, limit: Int = 50): List<Story> {
    val qtoks = searchTokens(query)
    if (qtoks.isEmpty()) return emptyList()
    val phrase = searchNorm(query)
    data class Scored(val story: Story, val score: Int, val matched: Int)
    val scored = mutableListOf<Scored>()
    for (story in pool) {
        val titleToks = fieldTokens(story.title)
        val srcToks = fieldTokens(story.source)
        val snToks = fieldTokens(story.excerpt)
        val secToks = fieldTokens(story.section)
        var score = 0
        var matched = 0
        for (q in qtoks) {
            val best = maxOf(
                tokenMatch(q, titleToks) * 10,
                tokenMatch(q, srcToks) * 4,
                tokenMatch(q, snToks) * 3,
                tokenMatch(q, secToks) * 2,
            )
            if (best > 0) matched++
            score += best
        }
        if (matched == 0) continue
        if (qtoks.size >= 2 && matched < (qtoks.size + 1) / 2) continue
        if (matched == qtoks.size) score += 15
        if (phrase.length > 3 && searchNorm(story.title).contains(phrase)) score += 20
        scored += Scored(story, score, matched)
    }
    return scored
        .sortedWith(
            compareByDescending<Scored> { it.score }
                .thenByDescending { it.story.published },
        )
        .distinctBy { it.story.link }
        .take(limit)
        .map { it.story }
}
