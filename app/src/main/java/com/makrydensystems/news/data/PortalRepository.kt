package com.makrydensystems.news.data

import android.util.Log
import com.makrydensystems.news.data.local.AppDatabase
import com.makrydensystems.news.data.model.SavedStoryEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

// ---------------------------------------------------------------------------
// Portal data — Newsroom prefs, Shelf sync, Master Room. All three
// ride the Cloudflare shelf-auth D1 API (PORTAL_API_BASE, live since
// 2026-12-18; this app was the last client still calling the
// egress-restricted Supabase project, so every call here 402'd from
// the phone). The /api/sb Pages Function mimics the Supabase wire
// shapes below and scopes every row to the Bearer token's user
// server-side — no anon key, no apikey header.
// Every call here is best-effort from the UI's point of view: a failure
// never wipes local data and never crashes — local Room / DataStore is
// always the source of truth on screen, the server is the sync target.
//
//   news_subs (portal news.js — the live Newsroom page):
//     GET  /rest/v1/news_subs?select=morning,evening,subscribed,breaking,
//          sections&user_id=eq.<uid>
//     PATCH same URL, body { subscribed, morning, evening, breaking,
//          sections }   (sections = JSON array, or null = all sections)
//     POST /rest/v1/news_subs, body { user_id, email, morning, evening,
//          subscribed, breaking, sections: null }  (first subscribe)
//     The row holds: subscribed (master on/off), morning, evening,
//     breaking, sections (array of ids, or NULL for all). Portal
//     section ids: national, local, tech, business, sports, faith,
//     culture, science, entertainment, gaming, fashion. The app offers
//     all eleven (SettingsStore.ALL_SECTIONS, R-02 2026-11-24 —
//     sports/faith used to be web-only and were dropped locally on
//     sign-in); ids outside the eleven are preserved untouched on save
//     (read-modify-write keeps them).
//
//   shelf_items (migration 20261021000000_shelf_items.sql):
//     id = client UUID, url_hash = lowercase hex SHA-1 of the canonical
//     URL (tracking params stripped), partial unique index
//     (user_id, url_hash) WHERE deleted=false, deleted=true rows are
//     tombstones. Upsert:
//     POST /rest/v1/shelf_items?on_conflict=id with
//     Prefer: resolution=merge-duplicates,return=minimal.
//     `id` is the conflict target — NOT (user_id, url_hash): the only
//     unique index on those columns is PARTIAL (WHERE deleted=false),
//     and Postgres rejects a bare ON CONFLICT (user_id, url_hash)
//     against it (42P10: no unique or exclusion constraint matching
//     the ON CONFLICT specification). That is exactly what the app
//     sent until 2026-11-28, so EVERY push failed server-side and
//     syncShelf() swallowed it — nothing landed from the phone after
//     the last web-portal save (2026-11-19) while local Room held 27
//     stories. Verified live 2026-11-28: bare (user_id, url_hash)
//     → 42P10; ON CONFLICT (id) → OK (both in a rolled-back
//     transaction). `id` is deterministic per URL
//     (UUID.nameUUIDFromBytes("shelf:<link>")), so re-saves still
//     converge to one row, and a tombstone PATCH revives on re-save
//     because the upsert carries deleted=false on the same id.
//     Deletes are tombstones, never hard deletes:
//     PATCH /rest/v1/shelf_items?user_id=eq.<uid>&url_hash=eq.<hash>
//     body { deleted: true }.
//
//   master-room (Cloudflare port, 2026-12-22): GET
//     /functions/v1/master-room?action=overview (Bearer token,
//     operator gate server-side) returns {ok, subscribers{count},
//     resend{capPerDay,usedToday,headroom}, sends, gate, monitor,
//     feedHealth, videos, system{newsroomStatus}}; POST
//     {action:"chat",message} returns {ok,reply}. Verified live
//     2026-12-23: unauthenticated overview = 401 "Sign in first."
//     (was 404/402). Empty gate/monitor/feedHealth sections mean
//     "not reported by this backend" — they are never rendered as
//     healthy "Live" cards.
//
// "How Saved works" policy (enforced here, surfaced in the Hub):
//   guest saves stay local-only (Room saved_stories, this device);
//   signed-in saves sync to shelf_items. The card bookmark toggle
//   keeps reading Room isSavedFlow — there is exactly one saved-state
//   source; this class only converges Room <-> server, never a
//   parallel store.
// ---------------------------------------------------------------------------

private val JSON_MEDIA_TYPE = "application/json".toMediaType()

/** One Master Room status card (operator overview). */
data class MasterRoomStatus(
    val title: String,
    val subtitle: String,
    val statusLabel: String,
    val statusIsAlert: Boolean = false,
)

/**
 * Master Room status outcome — loading / cards / unreachable are
 * three different truths. Returning an empty list for all of them
 * made a dead backend read as "the newsroom is quiet".
 */
sealed interface MasterRoomResult {
    data class Cards(val cards: List<MasterRoomStatus>) : MasterRoomResult
    /** Signed out, or not an operator — the section stays hidden. */
    data object NotOperator : MasterRoomResult
    /** The call failed; [message] is plain language for the Hub. */
    data class Unavailable(val message: String) : MasterRoomResult
}

/** The signed-in user's Newsroom prefs as stored in news_subs. */
data class NewsroomPrefs(
    val subscribed: Boolean = true,
    val morning: Boolean = true,
    val evening: Boolean = true,
    val breaking: Boolean = true,
    /** null = all sections (server meaning). App sections are all eleven;
     * ids outside the app's eleven are preserved on save. */
    val sections: List<String>? = null,
)

class PortalRepository(
    private val client: OkHttpClient,
    private val auth: PortalAuth,
    private val settings: SettingsStore,
    private val db: AppDatabase,
) {

    // --- Newsroom prefs (news_subs) ---

    /** Load the stored row; null when the user has never subscribed
     * (the Hub then shows the Subscribe button, portal parity). */
    suspend fun loadNewsroomPrefs(): NewsroomPrefs? = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext null
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext null
        val request = restRequest(
            "GET",
            "/rest/v1/news_subs?select=morning,evening,subscribed,breaking,sections" +
                "&user_id=eq.$uid",
            null, token,
        )
        val rows = JSONArray(execute(request))
        if (rows.length() == 0) return@withContext null
        val row = rows.getJSONObject(0)
        NewsroomPrefs(
            subscribed = row.optBoolean("subscribed", true),
            morning = row.optBoolean("morning", true),
            evening = row.optBoolean("evening", true),
            breaking = row.optBoolean("breaking", true),
            sections = row.optJSONArray("sections")?.let { arr ->
                List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
            },
        )
    }

    /** Save prefs: PATCH the existing row, or POST a first row when the
     * user has never subscribed (portal news.js subscribe flow). Also
     * mirrors the values into local SettingsStore so the Hub and the
     * Settings screen agree even offline. */
    suspend fun saveNewsroomPrefs(prefs: NewsroomPrefs): Unit = withContext(Dispatchers.IO) {
        applyPrefsLocally(prefs)
        val token = auth.validAccessToken() ?: return@withContext
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext
        val email = auth.sessionEmail().ifBlank { auth.fetchAccountEmail() }
        val body = JSONObject().apply {
            put("subscribed", prefs.subscribed)
            put("morning", prefs.morning)
            put("evening", prefs.evening)
            put("breaking", prefs.breaking)
            if (prefs.sections == null) put("sections", JSONObject.NULL)
            else put("sections", JSONArray(prefs.sections))
        }.toString()
        val patch = restRequest(
            "PATCH",
            "/rest/v1/news_subs?user_id=eq.$uid",
            body, token,
        )
        val patchResult = runCatching { execute(patch) }
        // Cloudflare (like PostgREST) answers a PATCH that matched no
        // row with 200 + [] — that is NOT a save. Only a non-empty
        // result counts; otherwise fall through to the first-row
        // POST. (Before this, a first save "succeeded" into thin air
        // and the Hub said Saved.)
        if (patchResult.isSuccess &&
            runCatching { JSONArray(patchResult.getOrThrow()).length() > 0 }
                .getOrDefault(false)
        ) return@withContext
        // No row to patch (or the PATCH failed) — try the first-subscribe
        // POST, exactly like portal news.js #btn-subscribe. A failed
        // POST now throws: the Hub must say "saved on this device",
        // never claim a server save that did not happen.
        val postBody = JSONObject().apply {
            put("user_id", uid)
            put("email", email)
            put("morning", prefs.morning)
            put("evening", prefs.evening)
            put("subscribed", prefs.subscribed)
            put("breaking", prefs.breaking)
            if (prefs.sections == null) put("sections", JSONObject.NULL)
            else put("sections", JSONArray(prefs.sections))
        }.toString()
        execute(restRequest("POST", "/rest/v1/news_subs", postBody, token))
    }

    /**
     * Sign-in prefs sync (2026-11-24): a server row written before R-02
     * holds only the original five sections — applying it raw would
     * switch the six new sections off locally (Hub chips showed 5 on
     * while Settings showed 11). So sign-in MERGES the server row with
     * the local migrated set ([mergeNewsroomSections]), applies the
     * merged prefs locally, and pushes the merged set back to the server
     * when it differs from the row — the two surfaces agree from then
     * on. Returns the merged prefs, or null when there is no server row
     * yet (Hub shows Subscribe; local prefs stay untouched). Other
     * fields (subscribed/morning/evening/breaking) stay server-wins.
     * Best-effort: a failed push is swallowed — local state is already
     * correct and the next sign-in or Hub save converges the server.
     */
    suspend fun syncNewsroomPrefsOnSignIn(): NewsroomPrefs? = withContext(Dispatchers.IO) {
        val server = loadNewsroomPrefs() ?: return@withContext null
        val localSections = settings.sectionsFlow.first()
        val mergedSections = mergeNewsroomSections(server.sections, localSections)
        val preservedOutside = (server.sections ?: emptyList())
            .filter { it !in SettingsStore.ALL_SECTIONS }
        val merged = server.copy(
            sections = encodeSectionsForPush(mergedSections, preservedOutside),
        )
        applyPrefsLocally(merged)
        val serverSet = server.sections?.toSet() ?: SettingsStore.ALL_SECTIONS
        if (mergedSections + preservedOutside.toSet() != serverSet) {
            runCatching { saveNewsroomPrefs(merged) }
        }
        merged
    }

    suspend fun applyPrefsLocally(prefs: NewsroomPrefs) {
        settings.setNewsSubscribed(prefs.subscribed)
        settings.setPrefMorning(prefs.morning)
        settings.setPrefEvening(prefs.evening)
        settings.setPrefBreaking(prefs.breaking)
        val rawSections = prefs.sections
        val appSections = if (rawSections == null) {
            SettingsStore.ALL_SECTIONS
        } else {
            val known = rawSections.filter { it in SettingsStore.ALL_SECTIONS }.toSet()
            // Legacy row: national on, neither new id present yet —
            // hard news stays on under both new rows (Build 43).
            if ("national" in known && "world" !in known && "politics" !in known) {
                known + SettingsStore.SECTIONS_ADDED_WORLD
            } else {
                known
            }
        }
        // Sections are stored locally as the enabled set; a null (all)
        // server value enables every app section.
        for (section in SettingsStore.ALL_SECTIONS) {
            settings.setSectionEnabled(section, section in appSections)
        }
    }

    /** The prefs the Hub edits, from local state (instant, offline-safe).
     * Section ids outside the app's eleven are NOT in the local set;
     * saveNewsroomPrefs merges them back in via [loadNewsroomPrefs] —
     * callers that save should load first when signed in. */
    suspend fun localNewsroomPrefs(): NewsroomPrefs {
        val subscribed = settings.newsSubscribedFlow.first()
        val morning = settings.prefMorningFlow.first()
        val evening = settings.prefEveningFlow.first()
        val breaking = settings.prefBreakingFlow.first()
        val sections = settings.sectionsFlow.first()
        return NewsroomPrefs(
            subscribed = subscribed,
            morning = morning,
            evening = evening,
            breaking = breaking,
            sections = if (sections.size == SettingsStore.ALL_SECTIONS.size) null
            else sections.toList(),
        )
    }

    // --- Shelf sync (Room saved_stories <-> shelf_items) ---

    /**
     * The outcome of one [syncShelf] round trip — the failure KIND, not
     * just false. Until 2026-11-28 syncShelf() returned Boolean and
     * swallowed every exception, so nine days of failed pushes looked
     * exactly like "not signed in" and nobody could tell a dead token
     * from a dead network from a server rejection. Every kind maps to
     * one plain sentence ([userMessage]) for the Hub; the log line
     * carries the kind + HTTP status + PostgREST code — never a token,
     * URL, title, or body.
     */
    sealed interface ShelfSyncResult {
        /** Whole round trip completed. */
        data class Success(val pushed: Int, val pulled: Int) : ShelfSyncResult

        /** Some rows landed and some did not (or the pull failed while
         * the push ran): the next sync retries the rest. Local data is
         * untouched either way. */
        data class Partial(
            val pushed: Int,
            val failed: Int,
            val pullFailed: Boolean,
        ) : ShelfSyncResult

        /** No usable session: no token (signed out, or the refresh was
         * rejected and the session was cleared) or no user id. */
        data object NoSession : ShelfSyncResult

        /** Transport failure (offline / DNS / timeout). */
        data object Offline : ShelfSyncResult

        /** The server said 401: the session died (refresh rejected, or
         * the token the server sees is no longer valid). Sign in again. */
        data object Unauthorized : ShelfSyncResult

        /** Any other non-2xx from the server (e.g. 400 code 42P10 — the
         * old on_conflict target the partial index rejects). [status] is
         * the HTTP status, [code] the PostgREST error code if any. */
        data class ServerError(val status: Int, val code: String?) : ShelfSyncResult

        /** True when the round trip completed (all rows, or none were
         * due). Partial counts as NOT succeeded — the Hub says so. */
        val succeeded: Boolean get() = this is Success

        /** One plain sentence for the Hub. No internals, no codes. */
        val userMessage: String
            get() = when (this) {
                is Success -> "Shelf synced across your devices."
                is Partial -> if (pullFailed && failed == 0) {
                    "Your saves went up, but the Shelf couldn't be read back — try Sync again."
                } else {
                    "Some saves didn't sync — try Sync again. Your saves are safe on this device."
                }
                NoSession -> "Sign in to sync your Shelf — your saves are safe on this device."
                Offline -> "Couldn't reach the Shelf sync — your saves are safe on this device and will sync later."
                Unauthorized -> "Your sign-in expired — sign in again to sync your Shelf."
                is ServerError -> "The Shelf service had a hiccup — your saves are safe on this device and will sync later."
            }
    }

    /** Log one sync failure: kind + HTTP status + PostgREST code only.
     * Never a token, URL, title, or body. */
    private fun logShelfFailure(stage: String, error: Throwable) {
        val result = shelfSyncFailureOf(error)
        val detail = when (result) {
            is ShelfSyncResult.ServerError -> "status=${result.status} code=${result.code}"
            else -> result.javaClass.simpleName
        }
        Log.w(SHELF_TAG, "shelf $stage failed: $detail")
    }

    /**
     * Converge local Room and server Shelf, both ways. Pull first
     * (remote rows not in Room are inserted locally), then push (local
     * rows missing or newer remotely are upserted). Tombstones
     * (deleted=true) remove the local row. Best-effort: a failure
     * never wipes local data and never crashes — local Room is always
     * the source of truth on screen, the server is the sync target.
     * Call on sign-in, on Hub open, and from the Hub's Sync button.
     *
     * Failure handling (2026-11-28, the nine-day silent failure):
     * a failed pull NO LONGER blocks the push, and one failed row NO
     * LONGER aborts the rest — each stage records its own failure and
     * the result names the kind ([ShelfSyncResult]) instead of a bare
     * false. The push upserts ON CONFLICT (id): the old
     * (user_id, url_hash) target is rejected by Postgres (42P10)
     * because that unique index is partial — see the file header.
     *
     * Lane B (2026-12-14): NewsRepository now fires the
     * onShelfChanged hook after every save/unsave (wired in
     * AppContainer to syncShelf/pushShelfDelete), so a signed-in
     * save reaches the Shelf immediately instead of waiting for
     * the next Portal open. A failed instant sync never loses the
     * local save — the next syncShelf() converges it. Deletes made
     * on another device converge here via tombstones.
     */
    suspend fun syncShelf(): ShelfSyncResult = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext ShelfSyncResult.NoSession
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext ShelfSyncResult.NoSession
        val deviceId = settings.deviceId()
        // --- Pull (best-effort: a failed pull must not block the push) ---
        var pulled = 0
        var pullFailed = false
        var pullFailure: ShelfSyncResult? = null
        // Server rows by BOTH hash forms (Build 42 video fix): the web
        // Shelf writes id=crypto.randomUUID() and url_hash=SHA-1(raw
        // url); the app writes a deterministic id and the canonical
        // hash. Pushing a pulled web row back under the app id with
        // the same url_hash violates the partial unique index
        // (user_id,url_hash) WHERE deleted=false -> 23505 on EVERY
        // sync -> permanent "Some saves didn't sync". Existing rows
        // are now recognised and skipped/PATCHed by their real id.
        var remoteByHash: Map<String, RemoteShelfItem> = emptyMap()
        try {
            val remote = fetchRemoteShelf(token, uid)
            remoteByHash = remote.filter { !it.deleted }
                .flatMap { item ->
                    listOf(item.urlHash to item, urlHash(item.url) to item)
                }.toMap()
            val local = db.savedStoryDao().savedStories().first()
            // Lane B: identity is the CANONICAL url, not whichever
            // hash form a surface happened to write. The old pull
            // keyed local rows by canonical hash but compared the
            // remote row's stored (possibly web raw-URL) hash, so a
            // story saved on both web and phone inserted twice —
            // and a web tombstone (raw hash) never matched the
            // local row, so the next push resurrected it.
            val localByAnyHash = local.flatMap { row ->
                listOf(urlHash(row.link) to row, rawUrlHash(row.link) to row)
            }.toMap()
            val seenCanonical = local.map { canonicalUrl(it.link) }.toMutableSet()
            for (item in remote) {
                if (item.deleted) {
                    localByAnyHash[item.urlHash]?.let {
                        db.savedStoryDao().deleteByLink(it.link)
                        seenCanonical.remove(canonicalUrl(it.link))
                    }
                } else if (seenCanonical.add(canonicalUrl(item.url))) {
                    // First copy wins; a duplicate server row for the
                    // same canonical story is shown once, never twice.
                    db.savedStoryDao().insert(item.toEntity())
                }
            }
            pulled = remote.filter { !it.deleted }
                .distinctBy { canonicalUrl(it.url) }.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pullFailed = true
            pullFailure = shelfSyncFailureOf(e)
            logShelfFailure("pull", e)
            // A dead session will fail every push the same way —
            // say so once, honestly, instead of hammering the API
            // once per saved story and reporting a vague Partial.
            if (pullFailure is ShelfSyncResult.Unauthorized) {
                return@withContext ShelfSyncResult.Unauthorized
            }
        }
        // --- Push: every local row upserts (merge-duplicates on id
        // converges re-saves to one row). One bad row must not abort
        // the rest — record it and keep going. ---
        var pushed = 0
        var failed = 0
        var pushUnauthorized = false
        val refreshedLocal = db.savedStoryDao().savedStories().first()
        for (row in refreshedLocal) {
            try {
                val existing = remoteByHash[urlHash(row.link)]
                if (existing != null &&
                    existing.title == row.title &&
                    canonicalUrl(existing.url) == canonicalUrl(row.link)
                ) {
                    // Already on the server (often pulled from the web
                    // Shelf seconds ago) — no request, no 23505.
                    pushed++
                    continue
                }
                if (existing != null && existing.id.isNotBlank()) {
                    // Same story, server row under a web-minted id:
                    // update THAT row, never insert a second one.
                    val body = shelfUpsertBody(uid, deviceId, row, existing.id)
                    execute(
                        restRequest(
                            "PATCH",
                            "/rest/v1/shelf_items?id=eq.${existing.id}",
                            body, token,
                            prefer = "return=minimal",
                        ),
                    )
                } else {
                    val body = shelfUpsertBody(uid, deviceId, row)
                    execute(
                        restRequest(
                            "POST",
                            "/rest/v1/shelf_items?on_conflict=$SHELF_UPSERT_ON_CONFLICT",
                            body, token,
                            prefer = "resolution=merge-duplicates,return=minimal",
                        ),
                    )
                }
                pushed++
            } catch (e: CancellationException) {
                throw e
            } catch (e: PortalApiException) {
                // 23505 = the (user_id,url_hash) row already exists
                // (pull failed or raced a web save). That IS synced.
                if (e.code == "23505") {
                    pushed++
                } else {
                    failed++
                    if (e.status == 401) pushUnauthorized = true
                    logShelfFailure("push", e)
                }
            } catch (e: Exception) {
                failed++
                logShelfFailure("push", e)
            }
        }
        when {
            failed == 0 && !pullFailed -> ShelfSyncResult.Success(pushed, pulled)
            // Nothing landed and the session is dead / the network is
            // down: name that, not a vague Partial.
            pushed == 0 && pushUnauthorized -> ShelfSyncResult.Unauthorized
            pushed == 0 && pullFailure is ShelfSyncResult.Offline ->
                ShelfSyncResult.Offline
            else -> ShelfSyncResult.Partial(pushed, failed, pullFailed)
        }
    }

    /**
     * Push tombstones for a locally-unsaved story (best-effort).
     * Both hash forms: a row the old web code wrote carries the
     * raw-URL hash, an app row the canonical hash — patching only
     * one left the twin alive to resurrect on the next pull.
     */
    suspend fun pushShelfDelete(link: String): Boolean = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext false
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext false
        val body = JSONObject().apply { put("deleted", true) }.toString()
        listOf(urlHash(link), rawUrlHash(link)).distinct().map { hash ->
            runCatching {
                execute(
                    restRequest(
                        "PATCH",
                        "/rest/v1/shelf_items?user_id=eq.$uid&url_hash=eq.$hash",
                        body, token,
                    ),
                )
            }.isSuccess
        }.all { it }
    }

    private suspend fun fetchRemoteShelf(token: String, uid: String): List<RemoteShelfItem> {
        val request = restRequest(
            "GET",
            "/rest/v1/shelf_items?select=id,url,url_hash,title,source_name,snippet," +
                "image_url,published_ms,saved_at_ms,deleted,archived" +
                "&user_id=eq.$uid&deleted=eq.false&order=saved_at_ms.desc&limit=500",
            null, token,
        )
        // Tombstones matter too (a delete on another device must remove
        // the local row), so fetch them in a second pass.
        val live = JSONArray(execute(request))
        val tombRequest = restRequest(
            "GET",
            "/rest/v1/shelf_items?select=id,url_hash,deleted" +
                "&user_id=eq.$uid&deleted=eq.true&order=saved_at_ms.desc&limit=500",
            null, token,
        )
        val tombs = runCatching { JSONArray(execute(tombRequest)) }.getOrDefault(JSONArray())
        val items = mutableListOf<RemoteShelfItem>()
        for (i in 0 until live.length()) {
            val o = live.getJSONObject(i)
            items += RemoteShelfItem(
                id = o.optString("id"),
                urlHash = o.optString("url_hash"),
                url = o.optString("url"),
                title = o.optString("title"),
                source = o.optString("source_name"),
                snippet = o.optString("snippet").takeIf { it.isNotBlank() },
                image = o.optString("image_url").takeIf { it.isNotBlank() },
                publishedMs = o.optLong("published_ms", 0L),
                savedAtMs = o.optLong("saved_at_ms", System.currentTimeMillis()),
                deleted = false,
            )
        }
        for (i in 0 until tombs.length()) {
            val o = tombs.getJSONObject(i)
            items += RemoteShelfItem(
                id = o.optString("id"),
                urlHash = o.optString("url_hash"),
                url = "", title = "", source = null, snippet = null, image = null,
                publishedMs = 0L, savedAtMs = 0L, deleted = true,
            )
        }
        return items
    }

    private fun shelfUpsertBody(
        uid: String,
        deviceId: String,
        row: SavedStoryEntity,
        existingId: String? = null,
    ): String =
        JSONObject().apply {
            // Deterministic id: the same story always upserts to the same
            // row (a fresh random UUID on every push would churn the PK
            // under merge-duplicates). nameUUIDFromBytes is v3, stable
            // per URL — the server only needs it unique + stable. The id
            // derives from the CANONICAL url (2026-12-12) so the same
            // story saved under either news domain converges to one row
            // instead of two ids sharing one url_hash; for old-domain
            // links the canonical form is the link itself, so existing
            // row ids are unchanged.
            put(
                "id",
                existingId ?: java.util.UUID.nameUUIDFromBytes(
                    ("shelf:${canonicalUrl(row.link)}").toByteArray(Charsets.UTF_8),
                ).toString(),
            )
            put("user_id", uid)
            put("device_id", deviceId)
            put("url", row.link)
            put("url_hash", urlHash(row.link))
            put("title", row.title)
            put("source_name", row.source)
            put("snippet", row.excerpt ?: JSONObject.NULL)
            // Photo for the Portal Shelf card (column added
            // 2026-12-13; 0 of 29 live rows had one because no save
            // path wrote it).
            put("image_url", row.image ?: JSONObject.NULL)
            put("published_ms", row.published)
            put("saved_at_ms", row.savedAt)
            put("deleted", false)
            put("archived", false)
            put("version", 1)
        }.toString()

    // --- Master Room (operators only; data only) ---

    /** Operator status cards from the Cloudflare Master Room
     * overview. Failure is a named result, never an empty list
     * pretending the newsroom is quiet. */
    suspend fun masterRoomStatus(): MasterRoomResult = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken()
            ?: return@withContext MasterRoomResult.NotOperator
        val email = auth.sessionEmail()
        if (!StarBrookApi.isOperator(email)) {
            return@withContext MasterRoomResult.NotOperator
        }
        val data = try {
            JSONObject(execute(functionGetRequest(token, "overview")))
        } catch (e: CancellationException) {
            throw e
        } catch (e: PortalApiException) {
            return@withContext MasterRoomResult.Unavailable(
                when (e.status) {
                    401 -> "Your sign-in expired — sign in again to open the Master Room."
                    403 -> "This account doesn't have Master Room access."
                    else -> "The Master Room couldn't be reached — try again in a minute."
                },
            )
        } catch (e: Exception) {
            return@withContext MasterRoomResult.Unavailable(
                "The Master Room couldn't be reached — check your connection and try again.",
            )
        }
        if (data.optBoolean("ok", true) == false) {
            return@withContext MasterRoomResult.Unavailable(
                data.optString("error")
                    .ifBlank { "The Master Room couldn't be reached — try again in a minute." },
            )
        }
        val cards = parseStatusCards(data).ifEmpty { parseOverviewCards(data) }
        if (cards.isEmpty()) {
            MasterRoomResult.Unavailable(
                "The Master Room answered, but sent no status to show.",
            )
        } else {
            MasterRoomResult.Cards(cards)
        }
    }

    /** One CADE chat round-trip. Returns CADE's reply text, or null when
     * the call failed / the shape was unrecognised (Hub shows a retry). */
    suspend fun sendCadeMessage(message: String): String? = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext null
        val email = auth.sessionEmail()
        if (!StarBrookApi.isOperator(email)) return@withContext null
        val body = JSONObject().apply {
            put("action", "chat")
            put("message", message)
        }.toString()
        // CADE is an LLM round-trip: the shared 30s read timeout cut
        // slow replies off as "couldn't reach". 120s call budget, and
        // a server {ok:false,error} surfaces its own words instead of
        // a generic dead-end (Build 42 video fix).
        val chatClient = client.newBuilder()
            .callTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val data = JSONObject(execute(functionRequest(token, body), chatClient))
        if (data.optBoolean("ok", true) == false) {
            throw PortalApiException(
                data.optString("error")
                    .ifBlank { "CADE couldn't answer right now." },
                status = 200,
                code = "master_room_error",
            )
        }
        parseChatReply(data)
    }

    // --- shared HTTP ---

    private fun restRequest(
        method: String,
        path: String,
        bodyJson: String?,
        token: String,
        prefer: String? = null,
    ): Request {
        val builder = Request.Builder()
            .url(PORTAL_API_BASE + path)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
        if (prefer != null) builder.header("Prefer", prefer)
        val body = bodyJson?.toRequestBody(JSON_MEDIA_TYPE)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "".toRequestBody(JSON_MEDIA_TYPE))
            "PATCH" -> builder.patch(body ?: "".toRequestBody(JSON_MEDIA_TYPE))
            "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
            else -> builder.method(method, body)
        }
        return builder.build()
    }

    private fun functionGetRequest(token: String, action: String): Request =
        Request.Builder()
            .url(PORTAL_API_BASE + "/functions/v1/master-room?action=$action")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

    private fun functionRequest(token: String, bodyJson: String): Request =
        Request.Builder()
            .url(PORTAL_API_BASE + "/functions/v1/master-room")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

    /** Executes a request, returning the body text. Throws IOException
     * on transport failure and PortalApiException on non-2xx (friendly
     * message; a 401 here means the session died — the caller treats it
     * as signed-out). */
    private fun execute(request: Request, useClient: OkHttpClient = client): String {
        val code: Int
        val text: String
        try {
            useClient.newCall(request).execute().use { response ->
                code = response.code
                text = response.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw IOException(
                "You seem to be offline. Check your connection and try again.",
                e,
            )
        }
        if (code !in 200..299) {
            val data = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
            throw PortalApiException(
                friendlyAuthError(data, code, context = null),
                status = code,
                code = data.optString("error_code")
                    .ifBlank { data.optString("code") }.ifBlank { null },
            )
        }
        return text
    }

    companion object {
        /**
         * Sign-in section merge (2026-11-24). O5 = the original five
         * sections, A6 = the six R-02 added sections, S = server
         * sections (null = all), L = local migrated sections.
         * agreed = { s in O5 : (S == null || s in S) && s in L }
         *        ∪ { s in A6 : s in L }
         * For the old five, AND preserves a deliberate off-choice on
         * EITHER side (a web off stays off; a local off stays off).
         * For the new six, the server's absence is staleness, not a
         * choice — the web portal never offered science / entertainment
         * / gaming / fashion — so only the local choice counts. Known
         * edge: a deliberate web off of sports/faith (the two new
         * sections the web DID offer) is re-enabled once on sign-in;
         * turning it off again in the app then sticks, since a local
         * off is preserved by every future merge.
         */
        fun mergeNewsroomSections(
            serverSections: List<String>?,
            localSections: Set<String>,
        ): Set<String> {
            val server = serverSections?.toSet()
            val agreedOld = SettingsStore.SECTIONS_ORIGINAL_FIVE.filter { section ->
                (server == null || section in server) && section in localSections
            }.toSet()
            val agreedNew = SettingsStore.SECTIONS_ADDED_R02.filter { section ->
                section in localSections
            }.toSet()
            // Build 43 world/politics: a legacy server row (national
            // present, neither new id) means hard news on — both new
            // rows follow the local choice; a legacy row WITHOUT
            // national was a hard-news opt-out and keeps both off; a
            // new-era row naming either new id is respected exactly.
            val agreedWorld = SettingsStore.SECTIONS_ADDED_WORLD.filter { section ->
                section in localSections && when {
                    server == null -> true
                    "world" in server || "politics" in server -> section in server
                    else -> "national" in server
                }
            }.toSet()
            return agreedOld + agreedNew + agreedWorld
        }

        /**
         * Encode merged sections for the server row: null means "all"
         * (exactly like localNewsroomPrefs), but only when the merged
         * set is the full eleven AND no outside-eleven ids need
         * preserving — an explicit list keeps those ids. Order is
         * deterministic: the app's eleven in ALL_SECTIONS order, then
         * preserved ids in server order.
         */
        fun encodeSectionsForPush(
            mergedSections: Set<String>,
            preservedOutsideIds: List<String>,
        ): List<String>? {
            if (mergedSections == SettingsStore.ALL_SECTIONS &&
                preservedOutsideIds.isEmpty()
            ) {
                return null
            }
            return SettingsStore.ALL_SECTIONS.filter { it in mergedSections } +
                preservedOutsideIds.filter { it !in mergedSections }
        }

        /** Canonical URL for url_hash: both news domains collapse
         * to the old-domain form first (NewsLinks.canonicalNewsLink —
         * existing Shelf hashes are unchanged, a starbrooknews.com
         * save of the same story hashes identically), then tracking
         * params stripped (utm_*, fbclid, gclid, mc_*, _ga, _gl),
         * fragment dropped. */
        fun canonicalUrl(url: String): String =
            NewsLinks.canonicalShelfUrl(url)

        /** Lowercase hex SHA-1 of the canonical URL (migration spec). */
        fun urlHash(url: String): String = sha1Hex(canonicalUrl(url))

        /** Legacy web form: SHA-1 of the raw URL as saved. Rows
         * written before lane B carry this hash; deletes and
         * tombstone matching must recognize both forms. */
        fun rawUrlHash(url: String): String = sha1Hex(url.trim())

        private fun sha1Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-1")
            val bytes = digest.digest(value.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /** Lenient status parse: accepts {"cards":[{title,subtitle,
         * status,statusIsAlert|alert}]} or {"status": "..."} or a bare
         * {"message": ...}. Unknown shapes yield one honest card. */
        fun parseStatusCards(data: JSONObject): List<MasterRoomStatus> {
            val cards = data.optJSONArray("cards")
            if (cards != null && cards.length() > 0) {
                return List(cards.length()) { i ->
                    val o = cards.optJSONObject(i) ?: JSONObject()
                    MasterRoomStatus(
                        title = o.optString("title").ifBlank { "Master Room" },
                        subtitle = o.optString("subtitle")
                            .ifBlank { o.optString("detail") },
                        statusLabel = o.optString("status")
                            .ifBlank { o.optString("statusLabel") }
                            .ifBlank { "OK" },
                        statusIsAlert = o.optBoolean("statusIsAlert", false) ||
                            o.optBoolean("alert", false) ||
                            o.optString("status").equals("alert", ignoreCase = true),
                    )
                }
            }
            val text = data.optString("status")
                .ifBlank { data.optString("message") }
                .ifBlank { data.optString("text") }
            if (text.isNotBlank()) {
                return listOf(
                    MasterRoomStatus(
                        title = "Master Room",
                        subtitle = text,
                        statusLabel = "Live",
                    ),
                )
            }
            return emptyList()
        }

        /**
         * Cloudflare overview shape -> cards (2026-12-22 port):
         * subscribers{count}, resend{capPerDay,usedToday,headroom},
         * videos{manifest{latest},recent[]},
         * system{newsroomStatus{breaking{sentToday,cap,live},
         * editions{morning{stories,ok},evening{...}}}}.
         * gate/monitor/feedHealth arrive EMPTY from this backend
         * (their rows live elsewhere) — rendering them as "Live"
         * was a fake healthy signal, so empty sections are omitted
         * entirely. Unknown non-empty sections still render
         * generically so a server addition never reads as "quiet".
         */
        fun parseOverviewCards(data: JSONObject): List<MasterRoomStatus> {
            val cards = mutableListOf<MasterRoomStatus>()
            data.optJSONObject("subscribers")?.let { subs ->
                if (subs.has("count")) {
                    val count = subs.optInt("count", 0)
                    cards += MasterRoomStatus(
                        title = "Subscribers",
                        subtitle = "$count on the email list",
                        statusLabel = count.toString(),
                    )
                }
            }
            val status = data.optJSONObject("system")
                ?.optJSONObject("newsroomStatus")
            status?.optJSONObject("breaking")?.let { b ->
                cards += MasterRoomStatus(
                    title = "Breaking today",
                    subtitle = "${b.optInt("sentToday", 0)} of " +
                        "${b.optInt("cap", 0)} sent",
                    statusLabel = if (b.optBoolean("live", false)) {
                        "Live now"
                    } else {
                        "Not live"
                    },
                )
            }
            val editions = status?.optJSONObject("editions")
            for ((key, title) in listOf(
                "morning" to "Morning edition",
                "evening" to "Evening edition",
            )) {
                editions?.optJSONObject(key)?.let { ed ->
                    val ok = ed.optBoolean("ok", false)
                    cards += MasterRoomStatus(
                        title = title,
                        subtitle = "${ed.optInt("stories", 0)} stories",
                        statusLabel = if (ok) "Built" else "Check",
                        statusIsAlert = !ok,
                    )
                }
            }
            data.optJSONObject("resend")?.let { r ->
                if (r.has("usedToday")) {
                    val used = r.optInt("usedToday", 0)
                    val cap = r.optInt("capPerDay", 0)
                    cards += MasterRoomStatus(
                        title = "Email sends today",
                        subtitle = "$used of $cap used · " +
                            "${r.optInt("headroom", 0)} left",
                        statusLabel = if (cap > 0 && used >= cap) {
                            "At cap"
                        } else {
                            "Sending"
                        },
                        statusIsAlert = cap > 0 && used >= cap,
                    )
                }
            }
            data.optJSONObject("videos")?.let { v ->
                val latest = v.optJSONObject("manifest")
                    ?.optString("latest").orEmpty()
                val recent = v.optJSONArray("recent")?.length() ?: 0
                if (latest.isNotBlank() || recent > 0) {
                    cards += MasterRoomStatus(
                        title = "Videos",
                        subtitle = listOf(
                            latest.takeIf { it.isNotBlank() }
                                ?.let { "Latest: $it" },
                            "$recent recent".takeIf { recent > 0 },
                        ).filterNotNull().joinToString(" · "),
                        statusLabel = "Live",
                    )
                }
            }
            // Generic fallback for sections this build does not know:
            // non-empty only — an empty object/array is "not
            // reported", never a healthy card.
            val known = setOf(
                "ok", "where", "subscribers", "resend", "sends",
                "gate", "monitor", "feedHealth", "videos", "system",
            )
            val keys = data.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in known) continue
                val section = data.opt(key) ?: continue
                if (section == JSONObject.NULL) continue
                val empty = (section is JSONObject && section.length() == 0) ||
                    (section is JSONArray && section.length() == 0)
                if (empty) continue
                cards += MasterRoomStatus(
                    title = key.replaceFirstChar { it.uppercase() },
                    subtitle = "Reporting in.",
                    statusLabel = "Live",
                )
            }
            return cards
        }

        /** Lenient chat-reply parse: "reply" / "message" / "text", at
         * the top level or nested under "data" / "result". */
        fun parseChatReply(data: JSONObject): String? {
            for (key in listOf("reply", "message", "text", "answer")) {
                val value = data.optString(key)
                if (value.isNotBlank()) return value
            }
            for (nest in listOf("data", "result")) {
                val inner = data.optJSONObject(nest) ?: continue
                for (key in listOf("reply", "message", "text", "answer")) {
                    val value = inner.optString(key)
                    if (value.isNotBlank()) return value
                }
            }
            return null
        }
    }
}

/**
 * The PostgREST conflict target for the shelf upsert. `id` — the
 * deterministic per-URL UUID (see PortalRepository.shelfUpsertBody) —
 * NOT (user_id, url_hash): the only unique index on those columns is
 * partial (WHERE deleted=false) and Postgres rejects it as an
 * ON CONFLICT target (42P10). Pinned here so a future edit cannot
 * silently reintroduce the nine-day silent failure.
 */
internal const val SHELF_UPSERT_ON_CONFLICT = "id"

private const val SHELF_TAG = "ShelfSync"

/**
 * Map a sync failure to its [PortalRepository.ShelfSyncResult] kind.
 * Pure (no Android, no network) so unit tests can cover it directly.
 * PortalApiException IS an IOException, so it must be matched first.
 * A bare IOException is transport (offline); anything else is an
 * unexpected local failure, reported as a server error with no status
 * rather than hidden.
 */
internal fun shelfSyncFailureOf(error: Throwable): PortalRepository.ShelfSyncResult =
    when (error) {
        is PortalApiException -> when (error.status) {
            401 -> PortalRepository.ShelfSyncResult.Unauthorized
            else -> PortalRepository.ShelfSyncResult.ServerError(error.status, error.code)
        }
        is IOException -> PortalRepository.ShelfSyncResult.Offline
        else -> PortalRepository.ShelfSyncResult.ServerError(0, null)
    }

/** One remote shelf row, as pulled from shelf_items. */
private data class RemoteShelfItem(
    val id: String = "",
    val urlHash: String,
    val url: String,
    val title: String,
    val source: String?,
    val snippet: String?,
    val image: String?,
    val publishedMs: Long,
    val savedAtMs: Long,
    val deleted: Boolean,
) {
    fun toEntity(): SavedStoryEntity = SavedStoryEntity(
        // Canonical key (2026-12-12): a row saved on the web under
        // either news domain lands locally under the same link a
        // phone save uses, so isSaved/unsave match across domains.
        link = NewsLinks.canonicalNewsLink(url),
        title = title.ifBlank { url },
        source = source.orEmpty(),
        excerpt = snippet,
        // Pre-Wave-1 web rows stored an age DURATION in
        // published_ms (27 of 29 live rows, e.g. 1860000 = 31 min).
        // Anything that is not a plausible epoch falls back to the
        // save time instead of rendering as a 1970-era date.
        published = if (publishedMs > 1_000_000_000_000L) publishedMs else savedAtMs,
        section = "national",
        image = image,
        savedAt = savedAtMs,
    )
}
