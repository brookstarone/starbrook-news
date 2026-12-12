package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Both-domains read links (2026-12-12): StarBrook moved from
 * makrydensystems.com/news to starbrooknews.com. This build must
 * parse BOTH domains' read/original/short-code links identically —
 * server JSON flips generation to the new domain only after this
 * build is installed, and old shared/saved links keep arriving on
 * the old domain. Foreign hosts must still fall through untouched.
 *
 * JVM-only, like BreakingReadTest: [NewsLinks] is pure (no
 * android.net.Uri), so these run on the JVM harness as well as in
 * the Android unit-test source set.
 */
class NewsLinksTest {

    private val article = "https://www.bbc.com/news/articles/c123"
    private val originalId = "df3f915f-44d4-457d-a5df-ffbac998d777"

    // --- ?u= article unwrap, both domains ---

    @Test
    fun oldDomainReadLinkUnwraps() {
        val parsed = NewsLinks.parseReadLink(
            "https://makrydensystems.com/news/read?u=$article",
        )
        assertEquals(article, parsed.articleUrl)
        assertNull(parsed.originalId)
        assertNull(parsed.shortCode)
    }

    @Test
    fun newDomainReadLinkUnwrapsIdentically() {
        val old = NewsLinks.parseReadLink(
            "https://makrydensystems.com/news/read?u=$article",
        )
        val new = NewsLinks.parseReadLink(
            "https://starbrooknews.com/read?u=$article",
        )
        assertEquals(old, new)
        assertEquals(article, new.articleUrl)
    }

    @Test
    fun newDomainOldPathAndOldDomainNewPathAlsoUnwrap() {
        // The 301 maps /news/read -> /read; accept both shapes on
        // both hosts so neither generation order can strand a link.
        assertEquals(
            article,
            NewsLinks.parseReadLink(
                "https://starbrooknews.com/news/read?u=$article",
            ).articleUrl,
        )
        assertEquals(
            article,
            NewsLinks.parseReadLink(
                "https://makrydensystems.com/read?u=$article",
            ).articleUrl,
        )
    }

    @Test
    fun encodedArticleUrlDecodesAndPlusSurvives() {
        val encoded = "https%3A%2F%2Fexample.com%2Fa+b%3Fx%3D1%26y%3D2"
        assertEquals(
            "https://example.com/a+b?x=1&y=2",
            NewsLinks.parseReadLink(
                "https://starbrooknews.com/read?u=$encoded",
            ).articleUrl,
        )
    }

    // --- ?original= lookup, both domains ---

    @Test
    fun originalLinkParsesOnBothDomains() {
        val old = NewsLinks.parseReadLink(
            "https://makrydensystems.com/news/read?original=$originalId",
        )
        val new = NewsLinks.parseReadLink(
            "https://starbrooknews.com/read?original=$originalId",
        )
        assertEquals(old, new)
        assertEquals(originalId, new.originalId)
        assertNull(new.articleUrl)
    }

    // --- /n/<code> short code, both domains ---

    @Test
    fun shortCodeParsesOnBothDomains() {
        val old = NewsLinks.parseReadLink("https://makrydensystems.com/n/Ab3dEf7h")
        val new = NewsLinks.parseReadLink("https://starbrooknews.com/n/Ab3dEf7h")
        assertEquals(old, new)
        assertEquals("Ab3dEf7h", new.shortCode)
        assertNull(new.articleUrl)
    }

    @Test
    fun readPageShortCodeParamParsesOnBothDomains() {
        assertEquals(
            "Ab3dEf7h",
            NewsLinks.parseReadLink(
                "https://starbrooknews.com/read?c=Ab3dEf7h",
            ).shortCode,
        )
        assertEquals(
            "Ab3dEf7h",
            NewsLinks.parseReadLink(
                "https://makrydensystems.com/news/read?c=Ab3dEf7h",
            ).shortCode,
        )
    }

    @Test
    fun wwwHostsUnwrap() {
        assertEquals(
            article,
            NewsLinks.parseReadLink(
                "https://www.starbrooknews.com/read?u=$article",
            ).articleUrl,
        )
        assertEquals(
            article,
            NewsLinks.parseReadLink(
                "https://www.makrydensystems.com/news/read?u=$article",
            ).articleUrl,
        )
    }

    // --- foreign / lookalike hosts fall through ---

    @Test
    fun foreignHostReadLinkFallsThroughAsDirectUrl() {
        val link = "https://example.com/read?u=$article"
        val parsed = NewsLinks.parseReadLink(link)
        assertEquals(link, parsed.articleUrl)
        assertNull(parsed.originalId)
        assertNull(parsed.shortCode)
    }

    @Test
    fun lookalikeHostsDoNotUnwrap() {
        for (host in listOf(
            "evil-makrydensystems.com",
            "makrydensystems.com.evil.example",
            "starbrooknews.com.evil.example",
            "notstarbrooknews.com",
        )) {
            val link = "https://$host/read?u=$article"
            assertEquals(link, NewsLinks.parseReadLink(link).articleUrl)
        }
    }

    @Test
    fun directArticleUrlAndBlankAndNonHttp() {
        assertEquals(article, NewsLinks.parseReadLink(article).articleUrl)
        assertEquals(ParsedReadLink(null, null, null), NewsLinks.parseReadLink(""))
        assertEquals(ParsedReadLink(null, null, null), NewsLinks.parseReadLink("   "))
        assertEquals(
            ParsedReadLink(null, null, null),
            NewsLinks.parseReadLink("starbrooknews.com/read?u=$article"),
        )
    }

    @Test
    fun newsDomainNonReadPathFallsThrough() {
        val link = "https://starbrooknews.com/weather/"
        assertEquals(link, NewsLinks.parseReadLink(link).articleUrl)
    }

    // --- canonical identity (Shelf hash / saved key) ---

    @Test
    fun canonicalOldDomainLinkIsItself() {
        // Existing Shelf rows were hashed from this exact shape;
        // canonicalizing must not change it (no orphaning).
        val old = "https://makrydensystems.com/news/read?u=$article"
        assertEquals(old, NewsLinks.canonicalNewsLink(old))
        assertEquals(old, NewsLinks.canonicalShelfUrl(old))
        val oldOriginal =
            "https://makrydensystems.com/news/read?original=$originalId"
        assertEquals(oldOriginal, NewsLinks.canonicalShelfUrl(oldOriginal))
        assertEquals(
            "https://makrydensystems.com/n/Ab3dEf7h",
            NewsLinks.canonicalShelfUrl("https://makrydensystems.com/n/Ab3dEf7h"),
        )
    }

    @Test
    fun canonicalNewDomainLinkMapsToOldForm() {
        assertEquals(
            NewsLinks.canonicalShelfUrl(
                "https://makrydensystems.com/news/read?u=$article",
            ),
            NewsLinks.canonicalShelfUrl(
                "https://starbrooknews.com/read?u=$article",
            ),
        )
        assertEquals(
            "https://makrydensystems.com/news/read?original=$originalId",
            NewsLinks.canonicalShelfUrl(
                "https://starbrooknews.com/read?original=$originalId",
            ),
        )
        assertEquals(
            "https://makrydensystems.com/n/Ab3dEf7h",
            NewsLinks.canonicalShelfUrl("https://starbrooknews.com/n/Ab3dEf7h"),
        )
    }

    @Test
    fun canonicalStripsTrackingOnEitherDomain() {
        assertEquals(
            "https://makrydensystems.com/news/read?u=$article",
            NewsLinks.canonicalShelfUrl(
                "https://starbrooknews.com/read?utm_source=x&u=$article&fbclid=y",
            ),
        )
        assertEquals(
            "https://example.com/story",
            NewsLinks.canonicalShelfUrl("https://example.com/story?utm_medium=x"),
        )
    }

    @Test
    fun canonicalLeavesForeignAndPortalLinksUntouched() {
        assertEquals(article, NewsLinks.canonicalNewsLink(article))
        assertEquals(
            "https://makrydensystems.com/account/",
            NewsLinks.canonicalNewsLink("https://makrydensystems.com/account/"),
        )
    }
}
