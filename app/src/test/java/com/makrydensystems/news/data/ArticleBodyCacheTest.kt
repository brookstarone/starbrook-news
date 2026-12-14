package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Build 44: extracted-body cache behind instant article open. */
class ArticleBodyCacheTest {

    @Test
    fun `hit ignores tracking params and fragment`() {
        val cache = ArticleBodyCache(nowMs = { 1_000L })
        cache.put("https://example.com/story?traffic_source=rss", "full text")
        assertEquals("full text", cache.get("https://example.com/story"))
        assertEquals("full text", cache.get("https://example.com/story#comments"))
    }

    @Test
    fun `expired entry misses and is dropped`() {
        var now = 0L
        val cache = ArticleBodyCache(ttlMs = 60_000L, nowMs = { now })
        cache.put("https://example.com/a", "body")
        now = 61_000L
        assertNull(cache.get("https://example.com/a"))
        assertEquals(0, cache.size())
    }

    @Test
    fun `lru evicts eldest past capacity, recent get survives`() {
        val cache = ArticleBodyCache(capacity = 2, nowMs = { 0L })
        cache.put("https://example.com/1", "one")
        cache.put("https://example.com/2", "two")
        assertEquals("one", cache.get("https://example.com/1")) // refresh recency
        cache.put("https://example.com/3", "three")
        assertNull(cache.get("https://example.com/2"))
        assertEquals("one", cache.get("https://example.com/1"))
        assertEquals("three", cache.get("https://example.com/3"))
    }

    @Test
    fun `blank body never cached`() {
        val cache = ArticleBodyCache(nowMs = { 0L })
        cache.put("https://example.com/a", "  ")
        assertNull(cache.get("https://example.com/a"))
    }
}
