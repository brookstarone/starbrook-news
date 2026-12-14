package com.makrydensystems.news.data

/**
 * StarBrook read-link identity across BOTH news domains (2026-12-12).
 *
 * StarBrook News moved from makrydensystems.com/news to
 * starbrooknews.com (root shape: / edition, /read, /weather/,
 * /n/<code>; the old /news* paths 301 with the query preserved).
 * Server JSON still emits old-domain read links until this build is
 * installed, then generation flips — so the app must PARSE both
 * domains' links identically, forever: old shared/saved links keep
 * arriving on the old domain, new ones on the new domain.
 *
 * Pure JVM (no android.net.Uri) so unit tests cover it directly,
 * like breakingReadStory / PushTapRoute. Query values are
 * percent-decoded only — '+' is NOT turned into a space (matching
 * android.net.Uri.getQueryParameter), so article URLs carrying '+'
 * survive unwrapping byte-for-byte.
 */

/** What an incoming read link can carry: a direct article URL, a read-page ?u= / ?original=, or a /n/<code> short code. */
data class ParsedReadLink(
    val articleUrl: String?,
    val originalId: String?,
    val shortCode: String?,
)

object NewsLinks {

    /** Hosts whose read/original/short-code links this app unwraps. Exact host match (www. allowed) — a lookalike host such as evil-makrydensystems.com or makrydensystems.com.evil.example must NOT unwrap. */
    private val NEWS_HOSTS = setOf(
        "makrydensystems.com",
        "www.makrydensystems.com",
        "starbrooknews.com",
        "www.starbrooknews.com",
    )

    fun isNewsHost(host: String?): Boolean =
        host?.lowercase() in NEWS_HOSTS

    private val SHORT_CODE = Regex("^/n/([A-Za-z0-9]{8})/?$")

    /** Read-page paths on either domain: old /news/read, new /read. Both accepted on both hosts (the 301 maps one onto the other, and JSON generation flips later). */
    private fun isReadPath(path: String): Boolean =
        path.trimEnd('/') == "/read" || path.trimEnd('/') == "/news/read"

    private data class SplitUrl(
        val scheme: String,
        val host: String,
        val path: String,
        val rawQuery: String?,
    )

    /** Lenient manual split (article URLs inside ?u= are often unencoded, which java.net.URI rejects). Returns null when there is no http(s) scheme + host. */
    private fun split(url: String): SplitUrl? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isBlank()) return null
        val tail = rest.substring(authorityEnd).substringBefore('#')
        val path = tail.substringBefore('?')
        val rawQuery = tail.substringAfter('?', "").ifEmpty { null }
        return SplitUrl(scheme, host, path, rawQuery)
    }

    private fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.write(hex)
                    i += 3
                    continue
                }
            }
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun queryParam(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (pair in rawQuery.split('&')) {
            val key = pair.substringBefore('=')
            if (key == name) {
                return percentDecode(pair.substringAfter('=', ""))
                    .takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    /**
     * Unwrap a StarBrook read link on EITHER domain:
     *  - makrydensystems.com/news/read?u=<article> and
     *    starbrooknews.com/read?u=<article> -> the article URL
     *  - ?original=<id> on either -> the Original id
     *  - /n/<8-char code> on either -> the short code
     * Anything else (foreign host, non-read path) falls through as a
     * direct article URL when it is http(s), exactly as before.
     */
    fun parseReadLink(rawLink: String): ParsedReadLink {
        val trimmed = rawLink.trim()
        if (trimmed.isBlank()) return ParsedReadLink(null, null, null)
        val parts = split(trimmed)
        if (parts != null && isNewsHost(parts.host)) {
            if (isReadPath(parts.path)) {
                // ?c=<code> is the read page's own short-code form
                // (the /n/<code> rewrite lands there); a shared
                // /read?c= link resolves the same way.
                val c = queryParam(parts.rawQuery, "c")
                    ?.takeIf { it.matches(Regex("[A-Za-z0-9]{8}")) }
                return ParsedReadLink(
                    articleUrl = queryParam(parts.rawQuery, "u"),
                    originalId = queryParam(parts.rawQuery, "original"),
                    shortCode = c,
                )
            }
            val code = SHORT_CODE.find(parts.path)?.groupValues?.getOrNull(1)
            if (code != null) return ParsedReadLink(null, null, code)
        }
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            ParsedReadLink(trimmed, null, null)
        } else {
            ParsedReadLink(null, null, null)
        }
    }

    /**
     * Canonical form of a StarBrook news link, for identity
     * comparisons (Shelf hash, saved-story key, cache match).
     *
     * DECISION (2026-12-12): the canonical form is the OLD-domain
     * shape — https://makrydensystems.com/news/read?<query> for read
     * links, https://makrydensystems.com/n/<code> for short codes —
     * because every Shelf row already on the server was hashed from
     * that shape. An old-domain link canonicalizes to itself
     * byte-for-byte, so existing saves keep matching (no orphaning);
     * the same story arriving on starbrooknews.com maps onto the
     * same canonical string, so it hashes/saves as the same story
     * instead of a duplicate. Non-news links are returned untouched.
     */
    fun canonicalNewsLink(url: String): String {
        val trimmed = url.trim()
        val parts = split(trimmed) ?: return url
        if (!isNewsHost(parts.host)) return url
        val query = parts.rawQuery?.let { "?$it" }.orEmpty()
        return when {
            isReadPath(parts.path) ->
                "https://makrydensystems.com/news/read$query"
            SHORT_CODE.matches(parts.path) ->
                "https://makrydensystems.com/n/" +
                    SHORT_CODE.find(parts.path)!!.groupValues[1] + query
            else -> url
        }
    }

    /**
     * Canonical URL for the Shelf url_hash: &amp; decoded,
     * [canonicalNewsLink] (both news domains collapse to one form),
     * then tracking params stripped (utm_*, fbclid, gclid, mc_*,
     * _ga, _gl), fragment dropped. For an old-domain link with no
     * tracking params this is the link itself, so pre-migration
     * hashes are unchanged.
     */
    fun canonicalShelfUrl(url: String): String {
        // Lane B (2026-12-14): decode HTML-escaped separators first.
        // The AP Taiwan URL arrived as "...?utm_source=flipboard&amp;
        // utm_content=..." — the second key parsed as "amp;utm_content",
        // survived tracking-strip, and hashed differently from the
        // web's raw-URL hash: the same story sat in shelf_items twice.
        // Must stay byte-identical to canonicalShelfUrl in the web JS.
        val decoded = url.trim().replace("&amp;", "&", ignoreCase = true)
        val noFragment = canonicalNewsLink(decoded).substringBefore("#")
        val base = noFragment.substringBefore("?")
        val query = noFragment.substringAfter("?", "")
        if (query.isBlank()) return base
        val kept = query.split("&").filter { param ->
            val key = param.substringBefore("=").lowercase()
            !(key.startsWith("utm_") || key == "fbclid" || key == "gclid" ||
                key.startsWith("mc_") || key == "_ga" || key == "_gl")
        }
        return if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
    }
}
