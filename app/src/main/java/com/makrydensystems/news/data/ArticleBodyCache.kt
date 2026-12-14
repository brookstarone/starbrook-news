package com.makrydensystems.news.data

/**
 * In-memory cache of extracted article bodies (Build 44, Dec 14 video:
 * every article open sat on a skeleton for ~2s because extraction ran
 * from scratch on every tap and nothing rendered until it finished).
 *
 * Keyed by article URL with tracking query/fragment stripped, so the
 * same story reached from Home, Search, Live now or the Shelf hits one
 * entry. Bounded LRU (eldest evicted past [capacity]) with a TTL so a
 * developing story's body cannot go stale for the whole session.
 * Process-lifetime only, on purpose: a Room table would mean a schema
 * version bump, and this database uses destructive migration — that
 * would wipe the reader's saved Shelf on upgrade. Prefetch (Home warms
 * the top stories) plus progressive render cover the cold case.
 * Pure Kotlin, clock injected — unit tests cover it without Android.
 */
class ArticleBodyCache(
    private val capacity: Int = 40,
    private val ttlMs: Long = 30 * 60_000L,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val body: String, val fetchedAtMs: Long)

    // accessOrder = true: get() refreshes recency, eldest evicts first.
    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > capacity
    }

    @Synchronized
    fun get(articleUrl: String): String? {
        val key = key(articleUrl)
        val entry = entries[key] ?: return null
        if (nowMs() - entry.fetchedAtMs > ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.body
    }

    @Synchronized
    fun put(articleUrl: String, body: String) {
        if (body.isBlank()) return
        entries[key(articleUrl)] = Entry(body, nowMs())
    }

    @Synchronized
    fun size(): Int = entries.size

    companion object {
        /** Same article ignoring tracking params (?traffic_source=rss) and fragments. */
        fun key(articleUrl: String): String =
            articleUrl.substringBefore('?').substringBefore('#').trim().trimEnd('/')
    }
}
