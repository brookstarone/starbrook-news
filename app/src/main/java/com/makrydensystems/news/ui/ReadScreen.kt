package com.makrydensystems.news.ui

import android.net.Uri
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImagePainter
import coil.compose.LocalImageLoader
import coil.compose.rememberAsyncImagePainter
import com.makrydensystems.news.data.ExtractResult
import com.makrydensystems.news.data.NewsLinks
import com.makrydensystems.news.data.NewsRepository
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.model.isPlausibleStoryPublished
import com.makrydensystems.news.data.model.Breaking
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.openWebUrl
import com.makrydensystems.news.ui.components.CadeShieldedImage
import com.makrydensystems.news.ui.components.EmptyState
import com.makrydensystems.news.ui.components.ErrorState
import com.makrydensystems.news.ui.components.GoldOriginalBadge
import com.makrydensystems.news.ui.components.LiveStarMark
import com.makrydensystems.news.ui.components.PortalGoldButton
import com.makrydensystems.news.ui.components.PortalOutlineButton
import com.makrydensystems.news.ui.components.SkeletonList
import com.makrydensystems.news.ui.components.readerSaveButtonLabel
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private sealed interface ReadState {
    data object Loading : ReadState

    /** Story found, with its body state. `byline` is the stored Original byline when one exists; otherwise the byline is built from the beat. */
    data class Found(
        val story: Story,
        val body: BodyState,
        val articleUrl: String?,
        val byline: String? = null,
    ) : ReadState

    /**
     * The story/URL is known but the source would not share the full
     * text (blocked / paywalled / too short). Distinct from [Missing]:
     * there IS something to read at the source, so this state always
     * carries the "Read at [source]" link. Never a dead error.
     */
    data class Unavailable(
        val title: String,
        val articleUrl: String?,
        val source: String?,
    ) : ReadState

    /** No story in any cache and no usable URL — nothing to show but retry. */
    data object Missing : ReadState
}

internal sealed interface BodyState {
    /**
     * Headline/excerpt/hero already on screen, full text still being
     * extracted (Build 44 progressive render). The Dec 14 video sat on
     * a skeleton for ~2s because NOTHING rendered until extraction
     * finished, even though the card the reader tapped already carried
     * the title, excerpt and photo.
     */
    data object Loading : BodyState

    /** No full body and no article URL to fetch one from — excerpt only. */
    data object None : BodyState

    /** Full body paragraphs (extracted live, or stored in the Original row). */
    data class Ready(val paragraphs: List<String>) : BodyState

    /** Extraction was attempted and failed — excerpt plus a "Read at source" link. */
    data object Unavailable : BodyState
}

/** Same article ignoring tracking query params (?traffic_source=rss etc.) and fragments. */
private fun stripQuery(url: String): String =
    url.substringBefore('?').substringBefore('#').trimEnd('/')

private fun sameArticleUrl(a: String, b: String): Boolean =
    a.isNotBlank() && b.isNotBlank() && stripQuery(a) == stripQuery(b)

/**
 * Breaking-reader fix (2026-11-25): a story shell for the LIVE
 * breaking entry, when it is the story being read and it carries a
 * real excerpt. breaking.json's `u` is a read-page link, so the match
 * runs against the read link, the article URL inside it
 * ([breakingArticleUrl], parsed by the caller with [parseReadLink]),
 * and the title — the same three keys the edition cache uses.
 * Returns null when the entry is a different story or its excerpt is
 * blank: the caller then falls through to the honest Unavailable
 * state. A blank excerpt still returns null even when the entry
 * carries outlets — the outlet fallback lives in the caller
 * (resolveOnce tries the live entry's outlet URLs before falling
 * back to the excerpt path), so a blank `e` no longer strands the
 * reader when outlets exist (2026-12-01, SoCal flood). Pure (no
 * Android) so unit tests can cover it directly.
 */
internal fun breakingReadStory(
    breaking: Breaking?,
    link: String,
    title: String,
    articleUrl: String?,
    breakingArticleUrl: String?,
): Story? {
    if (breaking == null) return null
    val excerpt = breaking.excerpt?.trim().orEmpty()
    if (excerpt.isBlank()) return null
    val matches = breaking.url == link ||
        (articleUrl != null && (breaking.url == articleUrl || sameArticleUrl(breaking.url, articleUrl))) ||
        (breakingArticleUrl != null && articleUrl != null && sameArticleUrl(breakingArticleUrl, articleUrl)) ||
        (title.isNotBlank() && breaking.title.equals(title, ignoreCase = true))
    if (!matches) return null
    return Story(
        title = breaking.title,
        source = breaking.source,
        excerpt = excerpt,
        link = articleUrl ?: breakingArticleUrl ?: breaking.url,
        published = 0L,
        section = "national",
        image = null,
    )
}

private fun hostLabel(articleUrl: String): String =
    runCatching { Uri.parse(articleUrl).host }.getOrNull()
        ?.removePrefix("www.").orEmpty().ifBlank { "the source" }

/** Split a body into paragraphs on blank lines, then sentence-group
 * any wall-of-text paragraph (see [splitLongParagraph]). Internal so
 * unit tests can cover it directly, like [storedBodyParagraphs]. */
internal fun paragraphsOf(body: String): List<String> =
    body.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        .flatMap(::splitLongParagraph)

/**
 * Abbreviations that end in a period but do NOT end a sentence —
 * ported from the flash builder's split_sentences
 * (build_daily_video.py: _ABBR_PROTECT + _EXTRA_ABBR), plus
 * e.g./i.e./etc./a.m./p.m. Their periods are masked before splitting
 * so "Nov. 17" or "in the U.S." never becomes a sentence boundary;
 * decimals ("45.5 mph") and times ("5:13 AM") never split either —
 * the split needs terminal punctuation followed by whitespace.
 * Known limitation, same as the flash builder: "St." is protected,
 * so a sentence genuinely ending "...Main St." merges with the next
 * one — a rare miss, and the merge still reads as one paragraph.
 */
private val SENTENCE_ABBREVIATIONS = listOf(
    "Jan.", "Feb.", "Mar.", "Apr.", "May.", "Jun.", "Jul.",
    "Aug.", "Sep.", "Sept.", "Oct.", "Nov.", "Dec.",
    "vs.", "U.S.", "U.N.", "U.K.", "E.U.", "Mr.", "Mrs.", "Ms.",
    "Dr.", "St.", "Jr.", "Sr.", "e.g.", "i.e.", "etc.", "a.m.", "p.m.",
)

private const val ABBR_DOT = '\u0001'

/**
 * Split text into sentences with abbreviations protected — the flash
 * builder's split_sentences, ported to Kotlin. Boundaries are found
 * by scanning for terminal punctuation (with an optional closing
 * quote) followed by whitespace and slicing there, so no lookbehind
 * is needed. Pure (no Android) so unit tests can cover it directly.
 */
internal fun splitSentences(text: String): List<String> {
    val normalized = text.replace(Regex("\\s+"), " ").trim()
    if (normalized.isEmpty()) return emptyList()
    var masked = normalized
    for (abbr in SENTENCE_ABBREVIATIONS) {
        masked = masked.replace(abbr, abbr.replace(".", ABBR_DOT.toString()))
    }
    val boundary = Regex("[.!?][\"”'’]?\\s+")
    val sentences = mutableListOf<String>()
    var start = 0
    for (match in boundary.findAll(masked)) {
        val end = match.range.last + 1
        sentences.add(masked.substring(start, end).trim())
        start = end
    }
    sentences.add(masked.substring(start).trim())
    return sentences.map { it.replace(ABBR_DOT, '.') }.filter { it.isNotEmpty() }
}

private const val SENTENCES_PER_PARAGRAPH = 3

/**
 * A blank-line paragraph that is really a wall of sentences (desk-draft
 * bodies arrive as one unbroken block — the 2026-11-28 wind body is
 * 1,931 chars, 0 newlines, 11 sentences → exactly 1 paragraph) reads
 * as one endless block. Split it into sentences and regroup 2–3 per
 * paragraph (11 sentences → 4 paragraphs); a one- or two-sentence
 * paragraph is left untouched. Pure (no Android) so unit tests can
 * cover it directly.
 */
internal fun splitLongParagraph(paragraph: String): List<String> {
    val sentences = splitSentences(paragraph)
    if (sentences.size <= 2) return listOf(paragraph.trim())
    return sentences.chunked(SENTENCES_PER_PARAGRAPH).map { it.joinToString(" ") }
}

/**
 * Stored full body for a cached/saved story, as paragraphs — the
 * edition JSON's "body" for Originals / desk drafts (reader-expand
 * fix, 2026-11-28). Null when the story carries no stored body: the
 * caller keeps the old excerpt-only state. Pure (no Android) so unit
 * tests can cover it directly.
 */
internal fun storedBodyParagraphs(story: Story): List<String>? {
    val body = story.body?.trim().orEmpty()
    if (body.isBlank()) return null
    // Build 51: a stored body that is only the excerpt again (or a
    // stub) is NOT full text — treating it as stored-first stranded
    // the reader excerpt-only and extraction never ran. Full text
    // must be materially longer than the excerpt it replaces.
    val excerptLen = story.excerpt?.trim()?.length ?: 0
    if (body.length < 400 && body.length <= excerptLen + 120) return null
    if (body.length <= excerptLen) return null
    return paragraphsOf(body).takeIf { it.isNotEmpty() }
}

/**
 * The article URL to extract from for a cached/saved story (Build
 * 51): the read link's ?u= when present, else the story's OWN link
 * when that link is a direct article URL. The old code only used
 * ?u=/short-code, so a story matched by title whose tap link carried
 * no ?u= landed excerpt-only (BodyState.None) with extraction never
 * attempted — even though its edition link was the article itself.
 * Read-page/Original links unwrap to null here, never to themselves.
 */
internal fun articleUrlForStory(parsedArticleUrl: String?, storyLink: String?): String? =
    parsedArticleUrl?.takeIf { it.isNotBlank() }
        ?: storyLink?.let { NewsLinks.parseReadLink(it).articleUrl }

/**
 * Body resolution for a cached/saved story that ALSO has an article
 * URL — stored-body-first (2026-11-28). Build 33 only consulted the
 * stored body when there was NO URL at all, so a story with a URL
 * went straight to live extraction and a failed extraction was
 * terminal (Found + Unavailable): the Black Friday story has a URL,
 * no body in its edition entry, and extraction fails — and any
 * amended entry that DOES carry a body was still ignored in favour
 * of extraction. Now the stored body wins whenever one exists and
 * extraction never runs for it; extraction runs only when there is
 * no stored body, so a failed extraction can no longer discard
 * stored text. Suspend (the extraction lambda is suspend, matching
 * ReadViewModel.extract); still JVM-only, no Android, so unit tests
 * can cover it directly; [extract] is a lambda so tests can prove it
 * is never invoked when a stored body exists.
 */
internal suspend fun bodyForUrlStory(
    storedParagraphs: List<String>?,
    extract: suspend () -> ExtractResult,
): BodyState {
    if (storedParagraphs != null) return BodyState.Ready(storedParagraphs)
    return when (val extracted = extract()) {
        is ExtractResult.Ok -> {
            val paras = paragraphsOf(extracted.body)
            // Honest state: a stub body is not the full story.
            if (paras.sumOf { it.length } >= 300) BodyState.Ready(paras)
            else BodyState.Unavailable
        }
        is ExtractResult.Unavailable -> BodyState.Unavailable
    }
}

/** One URL the reader may try, with the source label to show when it is the one that reads. */
internal data class ReadCandidate(val url: String, val sourceLabel: String?)

/**
 * Outlet fallback (2026-12-01, SoCal flood): the lead URL may be a
 * video page with no article text while a corroborating outlet reads
 * fine. Try each candidate in order; the first ExtractResult.Ok wins
 * and is returned with its body. Null when every candidate failed —
 * the caller then falls back to the breaking excerpt path (when one
 * exists) or the honest Unavailable state. Candidates pointing at
 * the same article ignoring tracking query params / fragments are
 * tried once, not twice. Suspend (the extraction lambda is suspend,
 * matching ReadViewModel.extract); still JVM-only, no Android, so
 * unit tests can cover it directly; [extract] is a lambda so tests
 * can drive it without a repository.
 */
internal suspend fun firstReadableCandidate(
    candidates: List<ReadCandidate>,
    extract: suspend (String) -> ExtractResult,
): Pair<ReadCandidate, String>? {
    val seen = mutableSetOf<String>()
    for (candidate in candidates) {
        val url = candidate.url.trim()
        if (url.isBlank()) continue
        if (!seen.add(stripQuery(url))) continue
        when (val result = extract(url)) {
            is ExtractResult.Ok -> return candidate to result.body
            is ExtractResult.Unavailable -> continue
        }
    }
    return null
}

private class ReadViewModel(
    private val repo: NewsRepository,
    private val link: String,
    private val title: String,
) : ViewModel() {
    // Retry trigger (same one-shot-flow defect Wave 1 fixed on Home):
    // editionsFlow is a one-shot `flow {}` builder — each collect runs
    // once (cache, then one refresh) and completes — so a bare
    // repo.refreshAll() writing fresh rows to Room never re-emitted and
    // the old Try again button re-fetched into the void. Bumping this
    // tick re-runs the whole resolution below, which re-collects the
    // flows and re-attempts extraction. Every Try again taps refresh().
    private val refreshTick = MutableStateFlow(0)

    val state: StateFlow<ReadState> = refreshTick
        .flatMapLatest { resolve() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReadState.Loading)

    private fun resolve(): kotlinx.coroutines.flow.Flow<ReadState> = flow {
        emit(ReadState.Loading)
        resolveProgressive { emit(it) }
    }.flowOn(Dispatchers.IO)

    /**
     * Resolution order (mirrors the web Shelf read view: stored text
     * first, live fallback, distinct unavailable state):
     *  1. Edition caches (morning + evening) — exact link, query-
     *     stripped link, then title.
     *  2. Saved row (stored excerpt) — same matching.
     *  3. Original row (stored FULL body) for ?original= links, and
     *     /n/<code> short codes (their row carries the article URL).
     *  4. Live breaking entry (stored excerpt) — a breaking-only
     *     story lives in breaking.json, not in either edition, and a
     *     video/paywalled lead then extracts as Unavailable with no
     *     text at all. The entry is consulted only when steps 1–3
     *     missed, so the extraction order for edition stories is
     *     unchanged.
     *  5. Live story-body-extract call on the article URL — this is
     *     what rescues breaking/live taps, whose URLs are usually NOT
     *     in today's editions (verified live 2026-11-19: the Al
     *     Jazeera breaking URL is in neither edition, title unmatched,
     *     but extraction returns 2,439 chars). It runs ONLY when the
     *     story carries no stored body (stored-body-first, 2026-11-28:
     *     a stored body wins over extraction, so a failed extraction
     *     can no longer discard stored text). Outlet fallback
     *     (2026-12-01, SoCal flood): when the lead URL yields no text
     *     (a video page), each outlet URL from the live breaking entry
     *     is tried in order — the first readable one wins, with its
     *     own source label and article URL. When extraction fails
     *     everywhere and step 4 found an excerpt, the story resolves
     *     to Found with the excerpt shown instead of bare Unavailable.
     *  6. Honest [ReadState.Unavailable] when extraction is blocked
     *     and no stored text exists, with the Read Original link —
     *     never a dead error.
     * `first()` on editionsFlow takes the warm cache emission when
     * there is one (instant standard); a cold cache waits for the
     * post-refresh emission. Home's own collection keeps the cache
     * warm while the app is open.
     */
    private suspend fun resolveProgressive(emit: suspend (ReadState) -> Unit) {
        val parsed = NewsLinks.parseReadLink(link)
        val articleUrl = parsed.articleUrl
        // Same story, either domain: a cached/saved row keyed by the
        // old-domain link must match a new-domain tap (and reverse).
        val canonicalLink = NewsLinks.canonicalNewsLink(link)

        // One Room read for both editions (Build 44): the old path
        // collected editionsFlow("morning") then ("evening")
        // sequentially, and each collect also kicked a network refresh
        // behind its cache emit — pure latency before first paint.
        val cached = runCatching {
            repo.cachedStoriesFlow().first().firstOrNull { story ->
                story.link == link ||
                    NewsLinks.canonicalNewsLink(story.link) == canonicalLink ||
                    (articleUrl != null &&
                        (story.link == articleUrl || sameArticleUrl(story.link, articleUrl))) ||
                    (title.isNotBlank() && story.title.equals(title, ignoreCase = true))
            }
        }.getOrNull()

        val saved = if (cached != null) {
            null
        } else {
            runCatching { repo.savedFlow().first() }.getOrNull()
                ?.firstOrNull { row ->
                    row.link == link ||
                        NewsLinks.canonicalNewsLink(row.link) == canonicalLink ||
                        (articleUrl != null &&
                            (row.link == articleUrl || sameArticleUrl(row.link, articleUrl)))
                }
        }

        val original = if (parsed.originalId != null) {
            runCatching { repo.fetchOriginal(parsed.originalId) }.getOrNull()
        } else {
            null
        }

        val shortCodeStory = if (parsed.shortCode != null) {
            runCatching { repo.resolveShortCode(parsed.shortCode) }.getOrNull()
        } else {
            null
        }

        // An Original row carries its stored full body: no extraction call.
        // articleUrl stays the read page's ?u= (usually absent for
        // Originals) — the story link itself is the read page, not the
        // source article, so it must never be offered as "Read at source".
        if (original != null) {
            emit(ReadState.Found(
                story = original.story,
                body = BodyState.Ready(paragraphsOf(original.body)),
                articleUrl = parsed.articleUrl,
                byline = original.byline,
            ))
            return
        }

        val story = cached ?: saved ?: shortCodeStory
        val resolvedArticleUrl = articleUrl
            ?: shortCodeStory?.link?.let { articleUrlForStory(null, it) }
            ?: articleUrlForStory(null, story?.link)
        // Breaking-reader fix (2026-11-25): only when steps 1–3 missed.
        // A fresh fetch, not the flow's first emission — the flow emits
        // the Room cache first, which is null on a cold start, while
        // refreshBreaking() returns the live entry (null when no story
        // qualifies or detectedAt is stale, per the 6h web rule).
        // A failure here is swallowed: the extraction branches below
        // still run and land on the honest Unavailable state. The live
        // entry (not the Room row) is kept so the outlet fallback below
        // can read its `outlets` — Room never stores them (@Ignore).
        val breaking = if (story == null) {
            runCatching { repo.refreshBreaking() }.getOrNull()
        } else {
            null
        }
        val breakingStory = breaking?.let { b ->
            breakingReadStory(b, link, title, articleUrl, NewsLinks.parseReadLink(b.url).articleUrl)
        }
        // Outlet fallback (2026-12-01, SoCal flood): the live entry's
        // corroborating outlets, unwrapped to real article URLs the
        // same way as the lead's `u` (an outlet `u` may itself be a
        // read-page link carrying ?u=). Each outlet carries its own
        // source label, shown when it is the one that reads.
        val outletCandidates = breaking?.outlets.orEmpty().mapNotNull { outlet ->
            val outletUrl = NewsLinks.parseReadLink(outlet.url).articleUrl
                ?: outlet.url.takeIf { it.isNotBlank() }
            outletUrl?.let { ReadCandidate(it, outlet.source) }
        }
        if (story != null && resolvedArticleUrl != null) {
            // Stored-body-first (2026-11-28): a cached/saved story
            // whose edition entry carries the full body shows it
            // directly — live extraction is not attempted first and
            // cannot fail terminally over stored text. Extraction
            // runs only when there is no stored body.
            // Progressive render (Build 44): with no stored body the
            // shell (title/source/hero/excerpt) paints NOW and the
            // extracted text fills in — never a skeleton while a
            // known story waits on the network. A cached/prefetched
            // body resolves extract() instantly, so the second emit
            // simply replaces Loading in the same frame budget.
            val stored = storedBodyParagraphs(story)
            if (stored == null) {
                emit(
                    ReadState.Found(
                        story = story,
                        body = BodyState.Loading,
                        articleUrl = resolvedArticleUrl,
                    ),
                )
            }
            emit(
                ReadState.Found(
                    story = story,
                    body = bodyForUrlStory(stored) { extract(resolvedArticleUrl) },
                    articleUrl = resolvedArticleUrl,
                ),
            )
            return
        }
        if (story != null) {
            // Reader-expand fix (2026-11-28): a cached story whose
            // edition entry carries the full body (Originals / desk
            // drafts) shows it directly — no Originals-row fetch, no
            // extraction, no tap needed. Otherwise the old
            // excerpt-only state, unchanged.
            val paragraphs = storedBodyParagraphs(story)
            emit(
                if (paragraphs != null) {
                    ReadState.Found(
                        story = story,
                        body = BodyState.Ready(paragraphs),
                        articleUrl = null,
                    )
                } else {
                    ReadState.Found(
                        story = story,
                        body = BodyState.None,
                        articleUrl = null,
                    )
                },
            )
            return
        }
        if (resolvedArticleUrl != null) {
            // Outlet fallback (2026-12-01, SoCal flood): the lead may
            // be a video page with no article text while a
            // corroborating outlet reads fine. Try the lead first,
            // then each outlet in order; the first readable URL wins,
            // with its own source label and article URL.
            val candidates =
                listOf(ReadCandidate(resolvedArticleUrl, breakingStory?.source)) + outletCandidates
            // Progressive shell (Build 44): breaking/live taps carry a
            // title (and usually an excerpt) in the nav arg / breaking
            // entry — paint that now, extraction fills the body in.
            val shell = breakingStory
                ?: title.takeIf { it.isNotBlank() }?.let {
                    synthesizedStory(resolvedArticleUrl, "")
                }
            if (shell != null) {
                emit(
                    ReadState.Found(
                        story = shell,
                        body = BodyState.Loading,
                        articleUrl = resolvedArticleUrl,
                    ),
                )
            }
            val readable = firstReadableCandidate(candidates) { extract(it) }
            if (readable != null) {
                emit(foundFromReadable(readable.first, readable.second, breakingStory))
                return
            }
            if (breakingStory != null) {
                // All outlets failed and a breaking excerpt exists:
                // the stored excerpt is shown (Found + Unavailable
                // renders it) instead of the bare Unavailable state.
                emit(
                    ReadState.Found(
                        story = breakingStory,
                        body = BodyState.Unavailable,
                        articleUrl = resolvedArticleUrl,
                    ),
                )
                return
            }
            emit(
                ReadState.Unavailable(
                    title = title.ifBlank { hostLabel(resolvedArticleUrl) },
                    articleUrl = resolvedArticleUrl,
                    source = hostLabel(resolvedArticleUrl),
                ),
            )
            return
        }
        if (outletCandidates.isNotEmpty()) {
            // No lead article URL (the read link carried no ?u=) but
            // the live entry lists outlets — try them before falling
            // back to the excerpt-only state below.
            if (breakingStory != null) {
                emit(
                    ReadState.Found(
                        story = breakingStory,
                        body = BodyState.Loading,
                        articleUrl = null,
                    ),
                )
            }
            val readable = firstReadableCandidate(outletCandidates) { extract(it) }
            if (readable != null) {
                emit(foundFromReadable(readable.first, readable.second, breakingStory))
                return
            }
        }
        if (breakingStory != null) {
            // No article URL to extract from — the excerpt is the
            // whole story (Found + None renders it).
            emit(
                ReadState.Found(
                    story = breakingStory,
                    body = BodyState.None,
                    articleUrl = null,
                ),
            )
            return
        }
        emit(ReadState.Missing)
    }

    private suspend fun extract(articleUrl: String): ExtractResult =
        runCatching { repo.extractBody(articleUrl) }
            .getOrElse { ExtractResult.Unavailable(it.message) }

    /** A story shell for a URL no cache knows: title from the nav arg, source = the article host, excerpt = the body's first paragraph. */
    private fun synthesizedStory(articleUrl: String, body: String): Story {
        val firstPara = paragraphsOf(body).firstOrNull().orEmpty()
        return Story(
            title = title.ifBlank { hostLabel(articleUrl) },
            source = hostLabel(articleUrl),
            excerpt = firstPara.take(200),
            link = articleUrl,
            published = 0L,
            section = "national",
            image = null,
        )
    }

    /**
     * A readable URL's Found state (outlet fallback, 2026-12-01):
     * the breaking entry's title/source when one matched, relabelled
     * to the outlet that actually read (its own source label, e.g.
     * "ABC News" when the CBS video lead failed); otherwise a shell
     * synthesized from the winning URL. The articleUrl is the URL that
     * read — never the failed lead — so "Read at source" and the save
     * key both point at the text the user actually saw.
     */
    private fun foundFromReadable(
        winner: ReadCandidate,
        body: String,
        breakingStory: Story?,
    ): ReadState.Found {
        val story = breakingStory?.copy(
            source = winner.sourceLabel ?: breakingStory.source,
            link = winner.url,
        ) ?: synthesizedStory(winner.url, body).copy(
            source = winner.sourceLabel ?: hostLabel(winner.url),
        )
        return ReadState.Found(
            story = story,
            body = BodyState.Ready(paragraphsOf(body)),
            articleUrl = winner.url,
        )
    }

    // Saved state follows the FOUND story's link (breaking/live taps
    // arrive with a read-page URL; the saved row is keyed by the
    // edition link).
    val isSaved: StateFlow<Boolean> = state
        .flatMapLatest { s ->
            val key = (s as? ReadState.Found)?.story?.link ?: link.ifBlank { title }
            repo.isSavedFlow(key)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleSave() {
        viewModelScope.launch {
            val story = (state.value as? ReadState.Found)?.story ?: return@launch
            if (isSaved.value) repo.unsaveStory(story.link) else repo.saveStory(story)
        }
    }

    fun refresh() {
        refreshTick.value += 1
        viewModelScope.launch { runCatching { repo.refreshAll() } }
    }
}

private fun formatStoryTime(publishedMillis: Long): String {
    // Implausible-date guard (2026-11-28, "296w ago" bug): a stored
    // `published` years off (or missing) has no honest rendering —
    // hide the time rather than printing a wrong date.
    if (!isPlausibleStoryPublished(publishedMillis)) return ""
    val diffMin = (System.currentTimeMillis() - publishedMillis) / 60_000L
    return when {
        diffMin < 1 -> "Just now"
        diffMin < 60 -> "$diffMin min ago"
        diffMin < 60 * 24 -> "${diffMin / 60}h ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(publishedMillis))
    }
}

/**
 * Aspect-aware hero (2026-11-28, wind-story layout fix): the 9:16
 * portrait poster was forced into a 16:9 box with ContentScale.Crop,
 * showing only the middle ~32% of its height — the baked-in title
 * band, sliced mid-glyph at the box edge, duplicating the headline.
 * The orientation comes from the image's intrinsic size (Coil painter
 * state): landscape keeps the 16:9 Crop exactly as today (the Black
 * Friday landscape hero is unchanged); portrait shows the whole
 * image at its natural aspect with a 480dp max-height cap, so nothing
 * is ever sliced — never Fit-inside-16:9, which letterboxes and
 * shrinks the poster. While the image is still loading its size is
 * unknown, so the box starts 16:9 and settles once loaded. Rounded
 * corners + a thin border make the image read as its own element,
 * not a continuation of the headline.
 */
@Composable
private fun StoryHero(imageUrl: String?, title: String) {
    // Coil 2.x has no model-only overload: imageLoader is a required arg.
    val painter = rememberAsyncImagePainter(
        model = imageUrl,
        imageLoader = LocalImageLoader.current,
    )
    val intrinsicSize = (painter.state as? AsyncImagePainter.State.Success)
        ?.painter?.intrinsicSize
    // Natural portrait aspect (width / height), or null for landscape /
    // square / still loading — those keep the 16:9 box.
    val portraitRatio: Float? = intrinsicSize
        ?.takeIf { it.width > 0f && it.height > 0f && it.height > it.width }
        ?.let { it.width / it.height }
    val ratio = portraitRatio ?: (16f / 9f)
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val naturalHeight = maxWidth / ratio
        // Portrait: cap the height so a 9:16 poster does not eat the
        // screen; the width shrinks with it so the aspect is kept.
        val heroHeight = if (portraitRatio != null) minOf(naturalHeight, 480.dp) else naturalHeight
        val heroWidth = if (portraitRatio != null) heroHeight * ratio else maxWidth
        // CADE Shield: label-only by default; blur only if reader chose it.
        CadeShieldedImage(
            imageUrl,
            title,
            modifier = Modifier
                .width(heroWidth)
                .height(heroHeight),
        ) { shieldModifier ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(StarBrookShapes.card)
                    .border(1.dp, StarBrookColors.border, StarBrookShapes.card),
                contentAlignment = Alignment.Center,
            ) {
                LiveStarMark(size = 48.dp)
                if (!imageUrl.isNullOrBlank()) {
                    Image(
                        painter = painter,
                        contentDescription = title,
                        contentScale = if (portraitRatio != null) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.matchParentSize().then(shieldModifier),
                    )
                }
            }
        }
    }
}

/**
 * Native read view: title, source + time, hero image, and the FULL
 * article body — extracted live via story-body-extract, or stored in
 * the row for StarBrook Originals. When extraction is blocked the
 * excerpt stays plus a "Read at [source]" link (opened in the in-app
 * browser — a Custom Tab, never a WebView, never the system chooser).
 * A story no cache knows
 * still resolves through live extraction; only a blocked source with
 * no stored text lands on the honest unavailable state.
 */
@Composable
fun ReadScreen(
    container: AppContainer,
    link: String,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    // Web parity (Build 44): signed-out saves are device saves and
    // labelled as such; only a signed-in save claims the Shelf.
    signedIn: Boolean = false,
) {
    val vm: ReadViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                ReadViewModel(container.newsRepository, link, title)
            }
        },
    )
    val state by vm.state.collectAsState()
    val isSaved by vm.isSaved.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StarBrookColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        // Premium article masthead row: back left, serif wordmark,
        // hairline under — the web article topbar, native.
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹ Back",
                style = StarBrookType.label.copy(fontSize = 14.sp),
                color = StarBrookColors.gold,
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(top = 12.dp, bottom = 12.dp, end = 16.dp),
            )
            Text(
                text = "STARBROOK NEWS",
                style = StarBrookType.title.copy(fontSize = 17.sp, letterSpacing = 0.4.sp),
                color = StarBrookColors.textPrimary,
                maxLines = 1,
            )
        }
        HorizontalDivider(color = StarBrookColors.border, thickness = 1.dp)
        Spacer(modifier = Modifier.height(20.dp))
        when (val s = state) {
            is ReadState.Loading -> SkeletonList(count = 3)
            is ReadState.Missing -> ErrorState(
                message = "This story isn't in today's editions yet — it may have just landed. Try again in a moment.",
                onRetry = { vm.refresh() },
            )
            is ReadState.Unavailable -> {
                if (s.title.isNotBlank()) {
                    Text(
                        text = s.title,
                        style = StarBrookType.display,
                        color = StarBrookColors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Text(
                    text = "The source wouldn't share the full text of this story — it may be paywalled or blocking readers.",
                    style = StarBrookType.body,
                    color = StarBrookColors.textSecondary,
                )
                // Real buttons (2026-12-01): the old bare gold text
                // links read as body copy, not actions. Same intents
                // as before — gold primary opens the article in the
                // in-app Custom Tab, secondary retries the resolution.
                val articleUrl = s.articleUrl
                if (articleUrl != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PortalGoldButton(
                        text = "Read at ${s.source ?: "the source"}",
                        onClick = { openWebUrl(context, articleUrl) },
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                PortalOutlineButton(
                    text = "Try again",
                    onClick = { vm.refresh() },
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
            is ReadState.Found -> {
                val story = s.story
                if (story.isOriginal) {
                    GoldOriginalBadge()
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Text(
                    text = story.title,
                    style = StarBrookType.display,
                    color = StarBrookColors.textPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                val time = formatStoryTime(story.published)
                Text(
                    text = if (time.isBlank()) story.source else "${story.source} · $time",
                    style = StarBrookType.caption,
                    color = StarBrookColors.textSecondary,
                )
                if (story.isOriginal) {
                    Spacer(modifier = Modifier.height(4.dp))
                    // Stored byline when the Original row carried one
                    // (already cased: "… — Oklahoma Desk. Edited by
                    // CADE."); otherwise build it from the beat.
                    val desk = (story.beat ?: story.section)
                        .replaceFirstChar { it.uppercaseChar() }
                    Text(
                        text = s.byline
                            ?: "Reported by the StarBrook Newsroom — $desk Desk. Edited by CADE.",
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
                StoryHero(imageUrl = story.image, title = story.title)
                if (!story.image.isNullOrBlank() && story.source.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Photo: ${story.source}",
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                when (val body = s.body) {
                    is BodyState.Loading -> {
                        // Progressive render: excerpt now, full text
                        // fills in below it when extraction lands.
                        if (!story.excerpt.isNullOrBlank()) {
                            Text(
                                text = story.excerpt,
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                        Text(
                            text = "Loading the full story\u2026",
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                    is BodyState.Ready -> {
                        if (body.paragraphs.isEmpty()) {
                            // Stored body was blank: fall back to excerpt.
                            if (!story.excerpt.isNullOrBlank()) {
                                Text(
                                    text = story.excerpt,
                                    style = StarBrookType.body,
                                    color = StarBrookColors.textPrimary,
                                )
                            } else {
                                EmptyState(
                                    title = "Story text coming",
                                    body = "The full text of this story arrives with the next update.",
                                )
                            }
                        } else {
                            body.paragraphs.forEach { paragraph ->
                                Text(
                                    text = paragraph,
                                    style = StarBrookType.body.copy(
                                        fontSize = 17.sp, lineHeight = 27.sp,
                                    ),
                                    color = StarBrookColors.textPrimary,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                    is BodyState.Unavailable -> {
                        if (!story.excerpt.isNullOrBlank()) {
                            Text(
                                text = story.excerpt,
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                        Text(
                            text = "The full text couldn't be loaded from the source — it may be paywalled or blocking readers.",
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                        // Real buttons (2026-12-01): same treatment as
                        // the bare Unavailable state — gold primary to
                        // the source, secondary retry. Same intents as
                        // the old gold text links.
                        val articleUrl = s.articleUrl
                        if (articleUrl != null) {
                            Spacer(modifier = Modifier.height(16.dp))
                            PortalGoldButton(
                                text = "Read at ${story.source}",
                                onClick = { openWebUrl(context, articleUrl) },
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        PortalOutlineButton(
                            text = "Try again",
                            onClick = { vm.refresh() },
                        )
                    }
                    is BodyState.None -> {
                        if (!story.excerpt.isNullOrBlank()) {
                            Text(
                                text = story.excerpt,
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "That's the summary StarBrook has for this story — the full text lives at the source.",
                                style = StarBrookType.bodySmall,
                                color = StarBrookColors.textSecondary,
                            )
                        } else {
                            EmptyState(
                                title = "Story summary coming",
                                body = "The full text of this story arrives with the next update.",
                            )
                        }
                        val noneUrl = s.articleUrl
                        if (noneUrl != null) {
                            Spacer(modifier = Modifier.height(16.dp))
                            PortalGoldButton(
                                text = "Read at ${story.source}",
                                onClick = { openWebUrl(context, noneUrl) },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
                // One button system (2026-12-01): saving is an action,
                // not a text link — filled gold when saved, gold outline
                // when not, the same filled/outline pair the cards'
                // SaveButton uses. Same labels, same onClick; this
                // reverses the reader fix's deliberate leave-as-is for
                // this one control, because the app-wide rule is that a
                // primary action is never a bare text link.
                // Lane B: the label names where the story lives —
                // your Shelf (account) signed in, this device only
                // signed out. It used to claim the Shelf either way.
                if (isSaved) {
                    PortalGoldButton(
                        text = readerSaveButtonLabel(isSaved = true, signedIn = signedIn),
                        onClick = { scope.launch { vm.toggleSave() } },
                    )
                } else {
                    PortalOutlineButton(
                        text = readerSaveButtonLabel(isSaved = false, signedIn = signedIn),
                        onClick = { scope.launch { vm.toggleSave() } },
                    )
                }
                if (isSaved && !signedIn) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Sign in and it moves to Your Shelf, on every device.",
                        style = StarBrookType.caption,
                        color = StarBrookColors.textSecondary,
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
