package com.makrydensystems.news.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------------------
// Newsroom control (v1, read-only) — public sources only, no auth.
// Verified live 2026-11-29: edition-morning/evening.json (news-editions),
// news-briefing-manifest.json (news-videos), breaking.json (200 = live,
// HTTP 400 = object absent = CLEAR), news-quotes?indices=1 (indices +
// commodities with cross-check flags), news-rss (lastBuildDate), and the
// companion newsroom_status.json feed (written server-side; absent =
// "not published yet", never an error).
// Base URLs live in StarBrookApi — never duplicated here, except the
// functions base, which NewsRepository also keeps local (Api.kt is
// owned by another agent).
// ---------------------------------------------------------------------------
private const val EDITIONS_BASE = "news-editions/"
private const val NEWSROOM_USER_AGENT = "StarBrookNews/1.0 (Android)"
private const val FUNCTIONS_BASE = "https://bamrgsjgvakyucyqtwlg.supabase.co/functions/v1/"
private const val QUOTES_PATH = "news-quotes?indices=1"
private const val STATUS_FEED_PATH = "news-videos/newsroom_status.json"

/** One edition slot's build state: counts straight from the live file. */
data class EditionStatus(
    val slot: String,
    val storyCount: Int,
    val sectionCount: Int,
    val builtAt: String?,
    val builtAtMs: Long?,
)

/** One business video from the briefing manifest. */
data class BusinessVideo(
    val id: String,
    val date: String,
    val edition: String,
    val title: String,
    val duration: String,
    val file: String?,
)

/** The latest business-midday / business-close entries (either may be absent). */
data class BusinessVideos(
    val midday: BusinessVideo?,
    val close: BusinessVideo?,
)

/** Breaking: live with its story, or clear. There is no third state. */
sealed interface BreakingState {
    data object Clear : BreakingState
    data class Live(
        val title: String,
        val url: String,
        val source: String,
        val detectedAt: String?,
    ) : BreakingState
}

/**
 * One index / commodity quote. [price] is the delayed intraday Yahoo
 * price, [close] the cross-checked close; either may be absent.
 * [omitted] is the never-invent-a-number rule: true when the endpoint
 * disputes the figure (agree == false) or publishes no figure at all
 * — the UI shows "Omitted", never a placeholder number. [note] is the
 * endpoint's own cross-check wording, in plain words.
 */
data class QuoteEntry(
    val name: String,
    val symbol: String,
    val price: Double?,
    val close: Double?,
    val closeAsOf: String?,
    val changePercent: Double?,
    val crossChecked: Boolean,
    val agree: Boolean?,
    val omitted: Boolean,
    val note: String,
)

data class QuotesData(
    val indices: List<QuoteEntry>,
    val commodities: List<QuoteEntry>,
    val asOf: String?,
)

/** One edition's health as the status feed reports it (all optional). */
data class EditionHealth(
    val builtAt: String?,
    val stories: Int?,
    val ok: Boolean?,
)

/** One business video's health as the status feed reports it (all optional). */
data class VideoHealth(
    val date: String?,
    val duration: String?,
    val ok: Boolean?,
)

/**
 * The companion status feed (newsroom_status.json). Every field is
 * optional — the writer only fills what it can prove, and the app
 * renders what is present and labels what is missing. A null feed
 * (file absent) means "not published yet", never an error.
 */
data class NewsroomStatusFeed(
    val generatedAt: String?,
    val morning: EditionHealth?,
    val evening: EditionHealth?,
    val businessMidday: VideoHealth?,
    val businessClose: VideoHealth?,
    val breakingLive: Boolean?,
    val cadeReachable: Boolean?,
    val cadeLastCheck: String?,
    val cadeNote: String?,
    val missedBreakingOpen: Int?,
    val missedBreakingNote: String?,
    val lastEditionBuild: String?,
    val lastVideoBuild: String?,
    val lastMonitorRun: String?,
    val monitorStatus: String?,
)

// --- Wire DTOs (private; only the shapes the live files actually have) ---

@Serializable
private data class EditionDto(
    val stories: List<JsonObject> = emptyList(),
    val sections: List<JsonObject> = emptyList(),
    val builtAt: String? = null,
)

@Serializable
private data class ManifestDto(
    val latest: String? = null,
    val videos: List<ManifestVideoDto> = emptyList(),
)

@Serializable
private data class ManifestVideoDto(
    val id: String = "",
    val date: String = "",
    val edition: String = "",
    val title: String = "",
    val duration: String = "",
    val file: String? = null,
    val poster: String? = null,
)

@Serializable
private data class BreakingDto(
    val breaking: BreakingItemDto? = null,
    val detectedAt: String? = null,
)

@Serializable
private data class BreakingItemDto(
    val t: String = "",
    val s: String = "",
    val a: String? = null,
    val n: Int = 1,
    val u: String = "",
)

@Serializable
private data class QuotesDto(
    val ok: Boolean = false,
    val indices: List<QuoteDto> = emptyList(),
    val commodities: List<QuoteDto> = emptyList(),
    val asOf: String? = null,
)

@Serializable
private data class QuoteDto(
    val symbol: String = "",
    val name: String = "",
    val yahoo: YahooQuoteDto? = null,
    val close: Double? = null,
    val closeAsOf: String? = null,
    val crossChecked: Boolean = false,
    val agree: Boolean? = null,
    val diffPct: Double? = null,
)

@Serializable
private data class YahooQuoteDto(
    val price: Double? = null,
    val prevClose: Double? = null,
    val changePercent: Double? = null,
)

@Serializable
private data class StatusFeedDto(
    val generatedAt: String? = null,
    val editions: EditionsHealthDto? = null,
    val businessVideos: BusinessHealthDto? = null,
    val breaking: BreakingHealthDto? = null,
    val cade: CadeHealthDto? = null,
    val missedBreaking: MissedBreakingDto? = null,
    val builds: BuildsHealthDto? = null,
)

@Serializable
private data class EditionsHealthDto(
    val morning: EditionHealthDto? = null,
    val evening: EditionHealthDto? = null,
)

@Serializable
private data class EditionHealthDto(
    val builtAt: String? = null,
    val stories: Int? = null,
    val ok: Boolean? = null,
)

@Serializable
private data class BusinessHealthDto(
    val midday: VideoHealthDto? = null,
    val close: VideoHealthDto? = null,
)

@Serializable
private data class VideoHealthDto(
    val date: String? = null,
    val duration: String? = null,
    val ok: Boolean? = null,
)

@Serializable
private data class BreakingHealthDto(
    val live: Boolean? = null,
)

@Serializable
private data class CadeHealthDto(
    val lastCheck: String? = null,
    val reachable: Boolean? = null,
    val note: String? = null,
)

@Serializable
private data class MissedBreakingDto(
    val open: Int? = null,
    val staleNote: String? = null,
)

@Serializable
private data class BuildsHealthDto(
    val lastEditionBuild: String? = null,
    val lastVideoBuild: String? = null,
    val lastMonitorRun: String? = null,
    val monitorStatus: String? = null,
)

// --- Pure parsers (no Android, no network — unit-testable) ---

/** Edition file → counts + build time. A missing stories/sections array counts as 0, never an invented number. */
internal fun parseEditionStatus(slot: String, json: String): EditionStatus {
    val dto = newsroomJson.decodeFromString<EditionDto>(json)
    return EditionStatus(
        slot = slot,
        storyCount = dto.stories.size,
        sectionCount = dto.sections.size,
        builtAt = dto.builtAt,
        builtAtMs = dto.builtAt?.let { parseInstantMsOrNull(it) },
    )
}

/**
 * Briefing manifest → latest business-midday / business-close entries.
 * The manifest is newest-first, so the first entry of each edition wins.
 * Business is Mon–Fri only: on a weekend (or before the first video of
 * the day) the latest entry is simply the last weekday's — the UI labels
 * it with its date and never presents it as today's.
 */
internal fun parseManifest(json: String): BusinessVideos {
    val dto = newsroomJson.decodeFromString<ManifestDto>(json)
    fun latest(edition: String): BusinessVideo? =
        dto.videos.firstOrNull { it.edition == edition }?.let {
            BusinessVideo(
                id = it.id,
                date = it.date,
                edition = it.edition,
                title = it.title,
                duration = it.duration,
                file = it.file,
            )
        }
    return BusinessVideos(
        midday = latest("business-midday"),
        close = latest("business-close"),
    )
}

/**
 * breaking.json → Live or Clear. HTTP 400 is the storage "object absent"
 * answer (NoSuchKey) — that means CLEAR, not an error. Any other
 * non-200 code throws, so the caller can show a real error state.
 */
internal fun parseBreaking(code: Int, body: String): BreakingState {
    if (code == 400) return BreakingState.Clear
    if (code != 200) throw IOException("HTTP $code for breaking.json")
    val dto = newsroomJson.decodeFromString<BreakingDto>(body)
    val item = dto.breaking ?: return BreakingState.Clear
    if (item.t.isBlank()) return BreakingState.Clear
    return BreakingState.Live(
        title = item.t,
        url = item.u,
        source = item.s,
        detectedAt = dto.detectedAt,
    )
}

/** news-quotes → indices + commodities. A disputed or figure-less entry is omitted, never given a placeholder. */
internal fun parseQuotes(json: String): QuotesData {
    val dto = newsroomJson.decodeFromString<QuotesDto>(json)
    return QuotesData(
        indices = dto.indices.map { it.toQuoteEntry() },
        commodities = dto.commodities.map { it.toQuoteEntry() },
        asOf = dto.asOf,
    )
}

private fun QuoteDto.toQuoteEntry(): QuoteEntry {
    val price = yahoo?.price
    val omitted = (price == null && close == null) || agree == false
    val note = when {
        agree == false -> "Omitted — Yahoo and FRED disagree"
        price == null && close == null -> "Omitted — no price published"
        crossChecked && agree == true -> "Yahoo + FRED agree"
        crossChecked -> "Cross-checked"
        else -> "Yahoo only — not cross-checked"
    }
    return QuoteEntry(
        name = name,
        symbol = symbol,
        price = price,
        close = close,
        closeAsOf = closeAsOf,
        changePercent = yahoo?.changePercent,
        crossChecked = crossChecked,
        agree = agree,
        omitted = omitted,
        note = note,
    )
}

/**
 * The number the UI may show for a quote entry, or null when the entry
 * is omitted. The never-invent-a-number rule lives here, not in the UI:
 * omitted → null, otherwise the delayed intraday price, else the close.
 */
internal fun displayValue(entry: QuoteEntry): Double? {
    if (entry.omitted) return null
    return entry.price ?: entry.close
}

/** newsroom_status.json → every field optional; a partial feed parses, missing fields stay null. */
internal fun parseStatusFeed(json: String): NewsroomStatusFeed {
    val dto = newsroomJson.decodeFromString<StatusFeedDto>(json)
    return NewsroomStatusFeed(
        generatedAt = dto.generatedAt,
        morning = dto.editions?.morning?.let { EditionHealth(it.builtAt, it.stories, it.ok) },
        evening = dto.editions?.evening?.let { EditionHealth(it.builtAt, it.stories, it.ok) },
        businessMidday = dto.businessVideos?.midday?.let { VideoHealth(it.date, it.duration, it.ok) },
        businessClose = dto.businessVideos?.close?.let { VideoHealth(it.date, it.duration, it.ok) },
        breakingLive = dto.breaking?.live,
        cadeReachable = dto.cade?.reachable,
        cadeLastCheck = dto.cade?.lastCheck,
        cadeNote = dto.cade?.note,
        missedBreakingOpen = dto.missedBreaking?.open,
        missedBreakingNote = dto.missedBreaking?.staleNote,
        lastEditionBuild = dto.builds?.lastEditionBuild,
        lastVideoBuild = dto.builds?.lastVideoBuild,
        lastMonitorRun = dto.builds?.lastMonitorRun,
        monitorStatus = dto.builds?.monitorStatus,
    )
}

/** news-rss XML → the channel's <lastBuildDate>, or null when absent. */
internal fun parseRssLastBuildDate(xml: String): String? {
    val match = Regex("<lastBuildDate>([^<]+)</lastBuildDate>").find(xml)
    return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
}

/** ISO instant → device-local "Nov 29, 1:00 PM". Null when absent or unparseable — the UI omits the time instead of guessing. */
internal fun formatBuiltAtLocal(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    val ms = parseInstantMsOrNull(iso) ?: return null
    return try {
        DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(ms))
    } catch (e: Exception) {
        null
    }
}

private val newsroomJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

private fun parseInstantMsOrNull(value: String): Long? = try {
    Instant.parse(value).toEpochMilli()
} catch (e: Exception) {
    null
}

/**
 * Newsroom repository (v1, read-only). One suspend function per source,
 * each returning a small data class and throwing [IOException] on
 * failure — the ViewModel maps that to FeedState.Error with a
 * plain-language message. [statusFeed] returns null when the feed file
 * is absent (not published yet); that is a real state, not an error.
 * All fetches run on Dispatchers.IO; every failure is per-source, so
 * one dead source never blanks the others.
 */
class NewsroomRepository(private val client: OkHttpClient) {

    suspend fun editionStatus(slot: String): EditionStatus = withContext(Dispatchers.IO) {
        val url = StarBrookApi.STORAGE_BASE + EDITIONS_BASE + "edition-$slot.json"
        parseEditionStatus(slot, getText(url))
    }

    suspend fun businessVideos(): BusinessVideos = withContext(Dispatchers.IO) {
        val url = StarBrookApi.STORAGE_BASE + "news-videos/news-briefing-manifest.json"
        parseManifest(getText(url))
    }

    suspend fun breaking(): BreakingState = withContext(Dispatchers.IO) {
        val url = StarBrookApi.STORAGE_BASE + EDITIONS_BASE + "breaking.json"
        val (code, body) = getCodeAndBody(url)
        parseBreaking(code, body)
    }

    suspend fun quotes(): QuotesData = withContext(Dispatchers.IO) {
        parseQuotes(getText(FUNCTIONS_BASE + QUOTES_PATH))
    }

    /** The RSS feed's last build time (freshness line), or null when the feed carries none. */
    suspend fun rssFreshness(): String? = withContext(Dispatchers.IO) {
        parseRssLastBuildDate(getText(StarBrookApi.RSS_URL))
    }

    /** Null when the status feed file is absent (HTTP 400/404) — not published yet. */
    suspend fun statusFeed(): NewsroomStatusFeed? = withContext(Dispatchers.IO) {
        val url = StarBrookApi.STORAGE_BASE + STATUS_FEED_PATH
        val (code, body) = getCodeAndBody(url)
        if (code == 400 || code == 404) return@withContext null
        if (code != 200) throw IOException("HTTP $code for newsroom_status.json")
        parseStatusFeed(body)
    }

    private fun getText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", NEWSROOM_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            return response.body?.string() ?: throw IOException("Empty response for $url")
        }
    }

    private fun getCodeAndBody(url: String): Pair<Int, String> {
        val request = Request.Builder().url(url).header("User-Agent", NEWSROOM_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            return response.code to (response.body?.string().orEmpty())
        }
    }
}
