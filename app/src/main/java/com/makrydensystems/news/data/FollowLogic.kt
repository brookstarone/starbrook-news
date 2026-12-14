package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.Story
import org.json.JSONArray
import org.json.JSONObject

/**
 * My StarBrook follow logic (sellable lane D, 2026-12-14) — app
 * parity with web/my-starbrook.js. Same store shape, same scoring,
 * same promise: follows personalize the briefing, never the price.
 * StarBrook is free for everyone, the same for everyone.
 *
 * Pure functions (no Android) so unit tests cover them directly,
 * mirroring tests/test_my_starbrook.js on the web side. The store
 * JSON is byte-compatible with the web localStorage["sbFollows"]
 * value and the news_subs.follows column, so a follow made on the
 * phone and one made on the web merge instead of forking.
 */
data class Follow(
    val kind: String, // section | topic | team | ticker | place | story
    val id: String,
    val label: String,
    val addedAt: Long,
    val alerts: Boolean = true,
) {
    val key: String get() = "$kind:$id"
}

data class FollowStore(
    val follows: List<Follow> = emptyList(),
    val removed: List<Pair<String, Long>> = emptyList(),
    val updatedAt: Long = 0L,
)

data class BriefingItem(
    val story: Story,
    val score: Int,
    val reasons: List<String>,
)

data class Briefing(
    val personalized: Boolean,
    val matchedCount: Int,
    val items: List<BriefingItem>,
    val estSeconds: Int,
)

object FollowLogic {
    const val PROMISE =
        "Follows personalize your briefing. Never your price. " +
            "StarBrook is free for everyone, the same for everyone."
    const val MAX_FOLLOWS = 100
    const val BRIEFING_SIZE = 7

    val KINDS = setOf("section", "topic", "team", "ticker", "place", "story")

    val SECTION_LABELS = mapOf(
        "world" to "World",
        "politics" to "National & Politics",
        "national" to "National",
        "local" to "Local",
        "sports" to "Sports",
        "business" to "Business",
        "tech" to "Tech",
        "culture" to "Culture",
        "science" to "Science",
        "faith" to "Faith",
        "entertainment" to "Entertainment",
        "gaming" to "Gaming",
        "fashion" to "Fashion",
    )

    fun normId(kind: String, label: String): String {
        var id = label.trim().lowercase().replace(Regex("\\s+"), " ")
        if (kind == "ticker") id = id.removePrefix("$").uppercase()
        return id
    }

    fun sanitize(raw: Follow): Follow? {
        if (raw.kind !in KINDS) return null
        var label = raw.label.trim().take(80)
        if (label.isEmpty()) return null
        val id = normId(raw.kind, raw.id.ifBlank { label })
        if (id.isEmpty()) return null
        if (raw.kind == "section") {
            if (id !in SECTION_LABELS) return null
            label = SECTION_LABELS.getValue(id)
        }
        if (raw.kind == "ticker" &&
            !Regex("^[A-Z.^=][A-Z0-9.^=-]{0,9}$").matches(id)
        ) return null
        return raw.copy(id = id, label = label)
    }

    fun add(store: FollowStore, kind: String, label: String, now: Long): FollowStore {
        val clean = sanitize(Follow(kind, label, label, now)) ?: return store
        if (store.follows.any { it.key == clean.key }) return store
        if (store.follows.size >= MAX_FOLLOWS) return store
        return store.copy(
            follows = store.follows + clean,
            removed = store.removed.filter { it.first != clean.key },
            updatedAt = now,
        )
    }

    fun remove(store: FollowStore, kind: String, id: String, now: Long): FollowStore {
        val key = "$kind:${normId(kind, id)}"
        if (store.follows.none { it.key == key }) return store
        return store.copy(
            follows = store.follows.filter { it.key != key },
            removed = store.removed + (key to now),
            updatedAt = now,
        )
    }

    /** Union merge; a removal tombstone newer than addedAt wins. */
    fun merge(a: FollowStore, b: FollowStore): FollowStore {
        val byKey = mutableMapOf<String, Follow>()
        for (f in a.follows + b.follows) {
            val clean = sanitize(f) ?: continue
            val existing = byKey[clean.key]
            if (existing == null || clean.addedAt > existing.addedAt) {
                byKey[clean.key] = clean
            }
        }
        val removed = mutableMapOf<String, Long>()
        for ((key, at) in a.removed + b.removed) {
            if (at > (removed[key] ?: Long.MIN_VALUE)) removed[key] = at
        }
        val follows = byKey.values
            .filter { f -> (removed[f.key] ?: Long.MIN_VALUE) < f.addedAt }
            .sortedBy { it.addedAt }
            .take(MAX_FOLLOWS)
        return FollowStore(
            follows = follows,
            removed = removed.entries.map { it.key to it.value },
            updatedAt = maxOf(a.updatedAt, b.updatedAt),
        )
    }

    private fun wordMatch(haystack: String, needle: String): Boolean {
        if (needle.isEmpty()) return false
        val pattern = "(^|[^a-z0-9])" + Regex.escape(needle) +
            "([^a-z0-9]|$)"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }

    /** Same weights as web matchStory: section 2, topic/team/place
     * headline 3 / deck 2, ticker 3, followed live story 5. */
    fun match(story: Story, follows: List<Follow>): Pair<Int, List<String>> {
        var score = 0
        val reasons = mutableListOf<String>()
        val deck = story.excerpt ?: ""
        for (f in follows) {
            when (f.kind) {
                "section" -> if (story.section.lowercase() == f.id) {
                    score += 2
                    reasons += SECTION_LABELS[f.id] ?: f.label
                }
                "topic", "team", "place" -> when {
                    wordMatch(story.title, f.id) -> {
                        score += 3; reasons += f.label
                    }
                    wordMatch(deck, f.id) -> {
                        score += 2; reasons += f.label
                    }
                }
                "ticker" -> if (wordMatch(story.title + " " + deck, f.id) ||
                    wordMatch(story.title + " " + deck, "$" + f.id)
                ) {
                    score += 3; reasons += "$" + f.id
                }
                "story" -> if (story.link.contains("/live/" + f.id)) {
                    score += 5; reasons += f.label
                }
            }
        }
        return score to reasons
    }

    /** Your 60 Seconds: matched first, filled with top stories,
     * every item says why. No follows = top of the edition,
     * labelled as such, never dressed up as personalized. */
    fun your60(
        stories: List<Story>,
        follows: List<Follow>,
        limit: Int = BRIEFING_SIZE,
    ): Briefing {
        val scored = stories.mapIndexed { index, story ->
            val (score, reasons) = match(story, follows)
            Triple(index, story, BriefingItem(story, score, reasons))
        }
        val matched = scored.filter { it.third.score > 0 }
            .sortedWith(
                compareByDescending<Triple<Int, Story, BriefingItem>> {
                    it.third.score
                }.thenByDescending { it.second.published }
                    .thenBy { it.first },
            )
        val picked = matched.take(limit).toMutableList()
        if (picked.size < limit) {
            val used = picked.map { it.first }.toSet()
            for (entry in scored) {
                if (picked.size >= limit) break
                if (entry.first in used) continue
                picked += Triple(
                    entry.first, entry.second,
                    entry.third.copy(reasons = listOf("Top story")),
                )
            }
        }
        val items = picked.map { it.third }
        return Briefing(
            personalized = matched.isNotEmpty(),
            matchedCount = matched.size,
            items = items,
            estSeconds = items.size * 9,
        )
    }

    /* ----- JSON (web-compatible store shape) ----- */

    fun toJson(store: FollowStore): String {
        val follows = JSONArray()
        for (f in store.follows) {
            follows.put(
                JSONObject()
                    .put("kind", f.kind).put("id", f.id)
                    .put("label", f.label).put("addedAt", f.addedAt)
                    .put("alerts", f.alerts),
            )
        }
        val removed = JSONArray()
        for ((key, at) in store.removed) {
            removed.put(JSONObject().put("key", key).put("at", at))
        }
        return JSONObject()
            .put("version", 1).put("follows", follows)
            .put("removed", removed).put("updatedAt", store.updatedAt)
            .toString()
    }

    fun fromJson(text: String?): FollowStore {
        if (text.isNullOrBlank()) return FollowStore()
        return try {
            val root = JSONObject(text)
            val follows = mutableListOf<Follow>()
            val arr = root.optJSONArray("follows") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val clean = sanitize(
                    Follow(
                        kind = o.optString("kind"),
                        id = o.optString("id"),
                        label = o.optString("label"),
                        addedAt = o.optLong("addedAt"),
                        alerts = o.optBoolean("alerts", true),
                    ),
                ) ?: continue
                if (follows.none { it.key == clean.key }) follows += clean
            }
            val removed = mutableListOf<Pair<String, Long>>()
            val rarr = root.optJSONArray("removed") ?: JSONArray()
            for (i in 0 until rarr.length()) {
                val o = rarr.optJSONObject(i) ?: continue
                val key = o.optString("key")
                if (key.isNotEmpty()) removed += key to o.optLong("at")
            }
            FollowStore(
                follows = follows.take(MAX_FOLLOWS),
                removed = removed.take(200),
                updatedAt = root.optLong("updatedAt"),
            )
        } catch (e: Exception) {
            FollowStore()
        }
    }
}
