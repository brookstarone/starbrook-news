package com.makrydensystems.news.data.model

import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * News models — field names are FIXED by DESIGN.md §7 (the components read
 * these exact fields). JSON shapes were verified live 2026-11-19 against the
 * public Supabase storage bucket (see NewsRepository for the URLs).
 *
 * Story / Breaking / LiveItem / BriefingVideo are both @Serializable (network)
 * and Room @Entity (offline cache). Saved stories live in a separate table
 * ([SavedStoryEntity]) because one entity class maps to exactly one table.
 */

// ---------------------------------------------------------------------------
// Story — edition JSON: {"title","source","excerpt","link","published":ms,
// "section","image","n"} — "n" is the outlet count (trust mark; web
// fallback is 1 when missing). isOriginal / beat are NOT in the edition
// JSON; they default off and are filled by the Originals pipeline
// (TODO.md) when it lands.
// DEFECT 1 (2026-11-19): the live bucket JSON OMITS "excerpt"/"image" on
// some stories (morning 2026-11-19 story 13 "Gaten Matarazzo…" has no
// "image" key at all; evening has two such stories). kotlinx-serialization
// treats a nullable property WITHOUT a default as required — an absent key
// throws MissingFieldException and kills the WHOLE edition decode. The
// "= null" defaults on excerpt/image below make an absent key decode to
// null instead. "title"/"source"/"link"/"published"/"section" stay required:
// every observed story carries them, and a story without them is unusable.
// ---------------------------------------------------------------------------
@Serializable
@Entity(tableName = "cached_stories", primaryKeys = ["link", "edition"])
data class Story @Ignore constructor(
    val title: String,
    val source: String,
    val excerpt: String? = null,
    val link: String,
    val published: Long, // ms epoch
    val section: String,
    val image: String? = null,
    // Full body text when the edition JSON carries one (StarBrook
    // Originals / desk drafts embed "body" in the edition entry).
    // The reader shows it directly instead of excerpt-only.
    // Absent on wire stories — the null default keeps old JSON
    // decoding safe. Room column too — the DB version bump in
    // AppDatabase covers it; the cache is refetchable.
    val body: String? = null,
    val isOriginal: Boolean = false,
    val beat: String? = null,
    // Outlet count from the edition JSON's "n" key (trust mark — the
    // card reads "Confirmed by N outlets"). Room column too: the DB
    // version bump in AppDatabase covers the added column; the cache is
    // refetchable, so the destructive migration on upgrade is fine.
    @SerialName("n") val outletCount: Int = 1,
    // Room-only: which edition cache this row belongs to ("morning" /
    // "evening"). NOT part of the network JSON (kotlinx @Transient) and
    // never read by the UI. It is a composite-PK column so the same story
    // can sit in both edition caches.
    @Transient val edition: String = "",
    // Room-only: this story's index in the edition JSON's flat `stories`
    // list (0 = lead). The website renders the flat list in order; the
    // app MUST do the same — ORDER BY published DESC let a re-stamped
    // amendment leapfrog the lead (Black Friday, 2026-11-28: the
    // amendment re-stamped `published` to amendment time, the newest
    // timestamp in the edition, so the app led with Black Friday while
    // the website led with Netanyahu). Stamped at insert by
    // NewsRepository.refreshEdition (mapIndexed — the same R-40
    // manifestIndex precedent as videos). @Transient = not part of the
    // network JSON; Room still persists it as a column, like `edition`
    // above. `published` keeps meaning "original publish time" — a
    // future amendment stamps `amended_at` in the JSON instead of
    // rewriting `published`.
    @Transient val editionPosition: Int = 0,
    // Same-event coverage from the edition JSON ("coverage": nested
    // story entries, newest first — edition.ts clusterCoverage).
    // @Ignore like Breaking.outlets: no Room column, no migration;
    // cached/saved rows carry an empty list and the badge then
    // trusts the server-gated "n" (BadgeRules.gatedOutletCount).
    // When coverage IS present the app recounts the badge itself
    // (outlet dedupe, same-event gate, no odds badge).
    @Ignore val coverage: List<CoverageStory> = emptyList(),
) {
    // Room constructor: kapt rejects the primary constructor (the
    // @Ignore coverage parameter has no column), so this covers
    // exactly the stored columns, like Breaking's. Serialization
    // keeps using the primary constructor.
    constructor(
        title: String,
        source: String,
        excerpt: String?,
        link: String,
        published: Long,
        section: String,
        image: String?,
        body: String?,
        isOriginal: Boolean,
        beat: String?,
        outletCount: Int,
        edition: String,
        editionPosition: Int,
    ) : this(
        title, source, excerpt, link, published, section, image, body,
        isOriginal, beat, outletCount, edition, editionPosition,
        emptyList(),
    )
}

// ---------------------------------------------------------------------------
// CoverageStory — one same-event entry from a story's "coverage" list
// in the edition JSON. Only the fields the badge gate reads; unknown
// keys (excerpt/image/section/n/...) are ignored by the decoder.
// ---------------------------------------------------------------------------
@Serializable
data class CoverageStory(
    val title: String = "",
    val source: String = "",
    val link: String = "",
    val published: Long = 0L,
)

// ---------------------------------------------------------------------------
// BreakingOutlet — one corroborating outlet from breaking.json's
// "outlets" array: {"s","u","a"} (source display name, article URL,
// age string). The 2026-12-01 SoCal flood case: the lead URL is a CBS
// VIDEO page with no article text, while the corroborating ABC article
// reads fine — the reader tries each outlet URL in order when the
// lead yields no text. "u" may be a direct article URL or a read-page
// link (?u=...), like the lead's "u"; the reader unwraps it the same
// way. Decoded from the JSON only — never stored (see Breaking).
// ---------------------------------------------------------------------------
@Serializable
data class BreakingOutlet(
    @SerialName("s") val source: String,
    @SerialName("u") val url: String,
    @SerialName("a") val age: String? = null,
)

// ---------------------------------------------------------------------------
// Breaking — breaking.json: {"breaking": null | {"t","s","a","n","u","e"},
// "detectedAt": ISO-8601}. Live file was null when verified (2026-11-19
// ~12:55 CST); the compact keys are confirmed from the live web page JS
// (news_mix.html renderBreaking/fetchLiveBreaking: b.t title, b.s source,
// b.a age string, b.n outlet count, b.u read-page link) plus the 6-hour
// freshness rule on detectedAt, which the repository mirrors.
// "e" is the lead's verified feed excerpt (breaking-reader fix,
// 2026-11-25) — the reader shows it when story-body-extract fails on
// a breaking-only story instead of a bare Unavailable.
// ---------------------------------------------------------------------------
@Serializable
@Entity(tableName = "breaking")
data class Breaking @Ignore constructor(
    @SerialName("t") val title: String,
    @SerialName("s") val source: String,
    @SerialName("a") val age: String? = null, // display string, e.g. "25 min ago"
    @SerialName("n") val outletCount: Int = 1, // trust mark
    @PrimaryKey @SerialName("u") val url: String, // read-page link
    // R-39 (2026-11-25): when breaking.json detected this item (epoch
    // ms), copied from the envelope's detectedAt by refreshBreaking.
    // 0 = unknown (old cache rows / unparseable) — the strip then falls
    // back to the server's frozen age string. NOT part of the breaking
    // JSON object itself; the default keeps the decode safe. Room
    // column too — the DB version bump in AppDatabase covers it.
    val detectedAtMs: Long = 0L,
    // Breaking-reader fix (2026-11-25): the lead's verified feed
    // excerpt from breaking.json ("e"). The reader shows it when
    // story-body-extract fails on a breaking-only story (video or
    // paywalled lead) instead of a bare Unavailable. Null when the
    // pipeline has no real excerpt — never a headline repeat. Room
    // column too — the DB version bump in AppDatabase covers it.
    @SerialName("e") val excerpt: String? = null,
    // Outlet fallback (2026-12-01, SoCal flood): breaking.json's
    // "outlets" array — every corroborating outlet {s, u, a}. The
    // reader tries each outlet URL in order when the lead URL (a
    // video page, paywalled) yields no text. @Ignore: Room never
    // stores it — no column, no migration, no version bump. That is
    // safe because the live reader path uses refreshBreaking()'s
    // decoded return value, not the Room row (NewsRepository returns
    // the decoded entry when fresh; the breaking strip only ever
    // reads title/source/age/outletCount/detectedAtMs off the cached
    // row, never outlets). Absent on old JSON → empty list.
    @SerialName("outlets")
    @Ignore
    val outlets: List<BreakingOutlet> = emptyList(),
) {
    // Room constructor (2026-12-01, Build 37 CI attempt #2): Room's
    // kapt check rejects the primary constructor — its `outlets`
    // parameter has no matching column, and @Ignore on a constructor
    // property does not exclude the parameter from kapt's check. This
    // secondary constructor covers exactly the stored columns, so
    // Room uses it; kotlinx.serialization keeps using the primary
    // constructor above, and no migration is needed. A Room row's
    // outlets is always empty — the live reader path uses
    // refreshBreaking()'s decoded return value, not the cached row.
    constructor(
        title: String,
        source: String,
        age: String?,
        outletCount: Int,
        url: String,
        detectedAtMs: Long,
        excerpt: String?,
    ) : this(title, source, age, outletCount, url, detectedAtMs, excerpt, emptyList())
}

// ---------------------------------------------------------------------------
// LiveItem — latest.json: {"stories":[{"t","s","a","u","published","label"}]}
// Verified live 2026-11-19 (8 stories, label "live", builtAt present).
// ---------------------------------------------------------------------------
@Serializable
@Entity(tableName = "live_items")
data class LiveItem(
    @SerialName("t") val title: String,
    @SerialName("s") val source: String,
    @SerialName("a") val age: String? = null,
    @PrimaryKey @SerialName("u") val url: String,
    val published: Long,
    val label: String = "live",
)

// ---------------------------------------------------------------------------
// BriefingVideo — news-briefing-manifest.json:
// {"latest","videos":[{"id","date","edition","breaking","title",
// "duration":"m:ss","file","poster"}]}.
// Verified live 2026-11-19: breaking flashes carry explicit "file" +
// "poster" (bare filenames in the news-videos bucket). Daily morning /
// evening entries carry NEITHER — the repository derives them by edition:
// morning file = "news-briefing-<date>.mp4", evening file =
// "news-briefing-<date>-evening.mp4" (posters likewise ".jpg"); both
// verified to exist live (morning 2026-11-19, evening 2026-11-18).
// "file" stays a bare bucket filename; the player builds the full URL as
// storage base + "news-videos/" + file. posterUrl is a full URL.
// ---------------------------------------------------------------------------
@Serializable
@Entity(tableName = "videos")
data class BriefingVideo(
    @PrimaryKey val id: String,
    val date: String,
    val edition: String,
    @SerialName("breaking") val isBreaking: Boolean = false,
    val title: String,
    val duration: String, // "m:ss"
    val file: String,
    @SerialName("poster") val posterUrl: String?,
    // R-40 (2026-11-25): position in the manifest (0 = newest), so
    // videos sharing one date string order deterministically. Set by
    // refreshVideos from the manifest order; NOT in the manifest JSON
    // itself — the default keeps the decode safe. Room column too —
    // the DB version bump in AppDatabase covers it.
    val manifestIndex: Int = 0,
)

/** Business videos (midday + market close) carry an edition slug
 * starting with "business" ("business-midday" / "business-close"). */
val BriefingVideo.isBusinessVideo: Boolean
    get() = edition.startsWith("business", ignoreCase = true)

// ---------------------------------------------------------------------------
// SavedStoryEntity — the Shelf (local Room only in v1, no login). Same
// fields as Story plus when it was saved; the cached-edition row and the
// saved row are independent (unsaving never evicts the edition cache).
// ---------------------------------------------------------------------------
@Entity(tableName = "saved_stories")
data class SavedStoryEntity(
    @PrimaryKey val link: String,
    val title: String,
    val source: String,
    val excerpt: String?,
    val published: Long,
    val section: String,
    val image: String?,
    // Stored full body (reader-expand fix 2026-11-28): a Shelf row
    // saved from an edition entry keeps its body, so re-reading it
    // shows the full text instead of the excerpt-only dead end.
    val body: String? = null,
    val isOriginal: Boolean = false,
    val beat: String? = null,
    val savedAt: Long = 0L,
) {
    fun toStory(): Story = Story(
        title = title,
        source = source,
        excerpt = excerpt,
        link = link,
        published = published,
        section = section,
        image = image,
        body = body,
        isOriginal = isOriginal,
        beat = beat,
    )

    companion object {
        fun fromStory(story: Story, savedAt: Long = System.currentTimeMillis()): SavedStoryEntity =
            SavedStoryEntity(
                link = story.link,
                title = story.title,
                source = story.source,
                excerpt = story.excerpt,
                published = story.published,
                section = story.section,
                image = story.image,
                body = story.body,
                isOriginal = story.isOriginal,
                beat = story.beat,
                savedAt = savedAt,
            )
    }
}

// ---------------------------------------------------------------------------
// Story-timestamp plausibility (2026-11-28, "296w ago" bug): a saved CBS
// story ("Trump says Iran may be working on biological weapons",
// genuinely Nov 18–19 2026) rendered "296w ago" because its stored
// `published` was ~March 2021 — the formatter was correct, the data
// was bad. A story in a StarBrook edition is at most a few days old;
// anything older than 30 days, missing (<= 0), or more than an hour
// in the future (past clock skew) is implausible and must never
// render as an age. Lives here (the bottom layer) so the display
// code (Format.kt), the reader (ReadScreen.kt) and the save path
// (NewsRepository) all share one rule with no layering cycle.
// ---------------------------------------------------------------------------
/** A story older than this cannot plausibly sit in today's editions. */
internal const val MAX_STORY_AGE_MS: Long = 30L * 24 * 60 * 60 * 1000

/** Clock-skew tolerance for a slightly-future timestamp. */
internal const val STORY_FUTURE_SKEW_MS: Long = 60L * 60 * 1000

/** Pure (no Android) so unit tests can cover it directly. */
internal fun isPlausibleStoryPublished(
    publishedMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): Boolean {
    if (publishedMillis <= 0L) return false
    if (publishedMillis > nowMillis + STORY_FUTURE_SKEW_MS) return false
    return nowMillis - publishedMillis <= MAX_STORY_AGE_MS
}
