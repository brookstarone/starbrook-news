package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Build 51 full-text-inside: the server extractor 402s (restricted
 * Supabase project, verified live 2026-12-23 for NPR + CBS edition
 * URLs) and no Cloudflare extractor exists, so the direct
 * article-page parse is what puts full text inside the app. Shapes
 * mirror the live pages: CBS carries JSON-LD articleBody, NPR
 * carries #storytext paragraphs.
 */
class ArticleExtractionTest {

    private fun para(seed: String): String =
        "Officials said $seed on Tuesday, describing a decision that " +
            "drew immediate reaction from lawmakers, advocates and the " +
            "communities most affected by the change in policy."

    @Test
    fun `json-ld articleBody wins and glued sentences are spaced`() {
        val body = (1..6).joinToString("") { para("the strike $it") }
            .replace(". Officials", ".Officials")
        val html = """
            <html><head><script type="application/ld+json">
            {"@type":"NewsArticle","articleBody":"$body"}
            </script></head><body><p>Nav junk that is long enough to pass filters here.</p></body></html>
        """.trimIndent()
        val extracted = extractArticleBodyFromHtml(html)
        assertTrue(extracted != null && extracted.length >= 400)
        assertTrue(extracted!!.contains("policy. Officials"))
    }

    @Test
    fun `storytext paragraphs extract, boilerplate and dupes drop`() {
        val paras = (1..8).joinToString("") { "<p>${para("the ruling $it")}</p>" }
        val html = """
            <html><body><nav><p>${para("navigation")}</p></nav>
            <article class="story"><div id="storytext">
            <p>Catch up on what you missed with our Education newsletter, sent weekly.</p>
            $paras
            <p>${para("the ruling 1")}</p>
            <p>Edited by Someone And Someone Else, visual design by the team.</p>
            </div></article>
            <footer><p>${para("footer")}</p></footer></body></html>
        """.trimIndent()
        val extracted = extractArticleBodyFromHtml(html)!!
        assertTrue(extracted.contains("the ruling 8"))
        assertTrue(!extracted.contains("newsletter"))
        assertTrue(!extracted.contains("Edited by"))
        assertTrue(!extracted.contains("navigation"))
        assertEquals(1, extracted.split("the ruling 1").size - 1)
    }

    @Test
    fun `paywall stub and video page yield null, never boilerplate`() {
        val stub = "<html><body><article>" +
            "<p>Subscribe to continue reading this story and support our journalism today.</p>" +
            "<p>Sign in to your account to access the full article and more coverage.</p>" +
            "</article></body></html>"
        assertNull(extractArticleBodyFromHtml(stub))
        assertNull(extractArticleBodyFromHtml(""))
        assertNull(extractArticleBodyFromHtml("<html><body><p>Watch the video.</p></body></html>"))
    }

    @Test
    fun `cache key keeps meaningful query, strips tracking`() {
        assertEquals(
            ArticleBodyCache.key("https://example.com/story?id=7&utm_source=rss"),
            ArticleBodyCache.key("https://example.com/story?id=7&traffic_source=x#top"),
        )
        assertNotEquals(
            ArticleBodyCache.key("https://example.com/story?id=7"),
            ArticleBodyCache.key("https://example.com/story?id=8"),
        )
    }
}
