package com.makrydensystems.news.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "starbrook_news_settings",
)

/**
 * Settings (DataStore Preferences). One ZIP key serves BOTH weather and
 * local news — they are the same setting. ZIP defaults to null: no ZIP is
 * ever prefilled (no home ZIP, no default city); no ZIP means prompt, no video.
 * Notification defaults: breaking on, everything else off.
 */
class SettingsStore(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    // A corrupt prefs file degrades to defaults instead of crashing the app.
    private val prefsFlow: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** My StarBrook follows (lane D): the whole follow store as one
     * JSON string, byte-compatible with web sbFollows and the
     * news_subs.follows column. Local-first; FollowSync converges. */
    val followsJsonFlow: Flow<String?> =
        prefsFlow.map { it[Keys.FOLLOWS_JSON] }.distinctUntilChanged()

    suspend fun setFollowsJson(json: String) {
        dataStore.edit { it[Keys.FOLLOWS_JSON] = json }
    }

    val editionFlow: Flow<String> =
        prefsFlow.map { it[Keys.EDITION] ?: DEFAULT_EDITION }

    val sectionsFlow: Flow<Set<String>> =
        prefsFlow.map { migratedSections(it) }

    // distinctUntilChanged is load-bearing (tap-test #5): prefsFlow is
    // the raw DataStore flow and re-emits on EVERY write — including the
    // weather-cache write the Weather load itself performs after every
    // fetch. Without it, the same ZIP value re-emitted, combine
    // re-emitted, and flatMapLatest restarted the whole load, which
    // wrote the cache again — a self-triggering reload loop that snapped
    // the Weather screen back to the top every ~2s.
    val zipFlow: Flow<String?> =
        prefsFlow.map { it[Keys.ZIP] }.distinctUntilChanged()

    val notifyBreakingFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.NOTIFY_BREAKING] ?: true }

    val notifyMorningFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.NOTIFY_MORNING] ?: false }

    val notifyEveningFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.NOTIFY_EVENING] ?: false }

    val notifyWeatherFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.NOTIFY_WEATHER] ?: false }

    // CADE Shield reader guard: LABEL is the default — label only,
    // never block/remove a photo. BLUR is reader-chosen, OFF is off.
    val cadeShieldModeFlow: Flow<CadeShieldDetector.Mode> =
        prefsFlow.map {
            runCatching { CadeShieldDetector.Mode.valueOf(it[Keys.CADE_SHIELD_MODE] ?: "LABEL") }
                .getOrDefault(CadeShieldDetector.Mode.LABEL)
        }.distinctUntilChanged()

    // --- Portal Hub (Concept B) ---
    // Newsroom email prefs — the news_subs row (portal news.js). These
    // are the EMAIL edition prefs, deliberately separate from the
    // notify_* toggles above (those drive FCM subscriptions, another
    // agent's area). subscribed is the master gate: off means no edition
    // goes out even though the per-edition choices stay stored.
    val newsSubscribedFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.NEWS_SUBSCRIBED] ?: true }
    val prefMorningFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.PREF_MORNING] ?: true }
    val prefEveningFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.PREF_EVENING] ?: true }
    val prefBreakingFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.PREF_BREAKING] ?: true }

    // Portal session — mirrors the web portal's mk-portal-session
    // (portal.js takeTokens): access + refresh tokens, expiry epoch ms,
    // email, and the "keep me signed in" choice. Stored in DataStore
    // (app-private, same trust level as the web's localStorage). The
    // access token is only ever sent to Supabase, never logged.
    val portalSessionFlow: Flow<PortalSession?> = prefsFlow.map { prefs ->
        val access = prefs[Keys.SESSION_ACCESS]
        val refresh = prefs[Keys.SESSION_REFRESH]
        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
            null
        } else {
            PortalSession(
                accessToken = access,
                refreshToken = refresh,
                expiresAtMs = prefs[Keys.SESSION_EXP] ?: 0L,
                email = prefs[Keys.SESSION_EMAIL].orEmpty(),
                keepSignedIn = prefs[Keys.SESSION_REMEMBER] ?: true,
            )
        }
    }

    // ZIP must not show when signed out (2026-11-24): the stored ZIP is
    // a home ZIP the user entered, and signed-out the app behaves as if
    // no ZIP exists — empty field / prompt in Settings, Weather and the
    // Portal, no local content or weather video from it. The stored
    // value is NOT deleted: signing back in restores it without
    // re-entry. zipFlow stays as-is (FCM push registration reads the
    // stored ZIP); only display/content consumers use this flow.
    val effectiveZipFlow: Flow<String?> =
        combine(zipFlow, portalSessionFlow) { zip, session ->
            effectiveZip(zip, session != null)
        }.distinctUntilChanged()

    // First-run coach mark over the Portal star: false until the user has
    // dismissed it once; then it never shows again.
    val portalHintSeenFlow: Flow<Boolean> =
        prefsFlow.map { it[Keys.PORTAL_HINT_SEEN] ?: false }

    // Stable per-install device id for Shelf sync (shelf_items.device_id).
    // Generated once, then kept — never the advertising id, never reset
    // by sign-out.
    val deviceIdFlow: Flow<String> = prefsFlow.map { prefs ->
        prefs[Keys.DEVICE_ID] ?: ""
    }

    // Last FCM token registered with the server (Build #24). Kept so
    // an unregister can target exactly the token the server has, and
    // so a re-register can tell whether the token changed. The token
    // itself is only ever sent to Supabase, never logged.
    val fcmTokenFlow: Flow<String?> =
        prefsFlow.map { it[Keys.FCM_TOKEN] }.distinctUntilChanged()

    // Last breaking video the user has seen (tapped to play). The "New
    // breaking video" update banner shows only for a breaking video
    // NEWER than this id — once seen, it never re-prompts. Null until
    // the user has played any breaking video.
    val lastSeenBreakingVideoIdFlow: Flow<String?> =
        prefsFlow.map { it[Keys.LAST_SEEN_BREAKING_VIDEO_ID] }.distinctUntilChanged()

    suspend fun setLastSeenBreakingVideoId(id: String) {
        dataStore.edit { it[Keys.LAST_SEEN_BREAKING_VIDEO_ID] = id }
    }

    suspend fun setNewsSubscribed(enabled: Boolean) {
        dataStore.edit { it[Keys.NEWS_SUBSCRIBED] = enabled }
    }

    suspend fun setPrefMorning(enabled: Boolean) {
        dataStore.edit { it[Keys.PREF_MORNING] = enabled }
    }

    suspend fun setPrefEvening(enabled: Boolean) {
        dataStore.edit { it[Keys.PREF_EVENING] = enabled }
    }

    suspend fun setPrefBreaking(enabled: Boolean) {
        dataStore.edit { it[Keys.PREF_BREAKING] = enabled }
    }

    suspend fun savePortalSession(session: PortalSession) {
        dataStore.edit { prefs ->
            prefs[Keys.SESSION_ACCESS] = session.accessToken
            prefs[Keys.SESSION_REFRESH] = session.refreshToken
            prefs[Keys.SESSION_EXP] = session.expiresAtMs
            prefs[Keys.SESSION_EMAIL] = session.email
            prefs[Keys.SESSION_REMEMBER] = session.keepSignedIn
        }
    }

    suspend fun clearPortalSession() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.SESSION_ACCESS)
            prefs.remove(Keys.SESSION_REFRESH)
            prefs.remove(Keys.SESSION_EXP)
            prefs.remove(Keys.SESSION_EMAIL)
            prefs.remove(Keys.SESSION_REMEMBER)
        }
    }

    suspend fun setPortalHintSeen() {
        dataStore.edit { it[Keys.PORTAL_HINT_SEEN] = true }
    }

    /** Returns the existing device id, generating and storing one first. */
    suspend fun deviceId(): String {
        var current = ""
        dataStore.edit { prefs ->
            current = prefs[Keys.DEVICE_ID]
                ?: java.util.UUID.randomUUID().toString().also { prefs[Keys.DEVICE_ID] = it }
        }
        return current
    }

    suspend fun setEdition(edition: String) {
        dataStore.edit { it[Keys.EDITION] = edition }
    }

    /**
     * R-02 (2026-11-24): the enabled-set a user stored before this fix
     * only ever held the original five sections — the six new ones
     * (sports/faith/science/entertainment/gaming/fashion) were never
     * offered, so their absence cannot mean "turned off". A stored set
     * therefore gains the six on first read, while the user's off-choices
     * among the original five stay exactly as stored. Fresh installs
     * (no stored set) get all eleven. The flag is set by the first
     * [setSectionEnabled] write, which persists the migrated set; until
     * then this in-memory view is already correct, so Home shows all
     * 17 stories from the first launch after upgrade.
     */
    private fun migratedSections(prefs: Preferences): Set<String> {
        val stored = prefs[Keys.SECTIONS] ?: return ALL_SECTIONS
        return migratedSectionSet(
            stored,
            r02Migrated = prefs[Keys.SECTIONS_MIGRATED_R02] == true,
            worldMigrated = prefs[Keys.SECTIONS_MIGRATED_WORLD] == true,
        )
    }

    suspend fun setSectionEnabled(section: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            // Base on the migrated view, not the raw stored set: a stored
            // set predating R-02 lacks the six new sections, and reading
            // the raw set here would make turning one of them off a
            // silent no-op (it was never in the set to remove).
            val current = migratedSections(prefs)
            prefs[Keys.SECTIONS] = if (enabled) current + section else current - section
            prefs[Keys.SECTIONS_MIGRATED_R02] = true
            prefs[Keys.SECTIONS_MIGRATED_WORLD] = true
        }
    }

    suspend fun setZip(zip: String?) {
        dataStore.edit { prefs ->
            if (zip.isNullOrBlank()) prefs.remove(Keys.ZIP) else prefs[Keys.ZIP] = zip.trim()
        }
    }

    // Weather cache (Fix 4): the last fetched WeatherBundle + radar
    // frames + video flag, as one JSON blob, so the Weather screen can
    // render instantly on the next open while the network refreshes.
    suspend fun saveWeatherCache(json: String) {
        dataStore.edit { it[Keys.WEATHER_CACHE] = json }
    }

    suspend fun cachedWeatherJson(): String? {
        return prefsFlow.first()[Keys.WEATHER_CACHE]
    }

    suspend fun setNotifyBreaking(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_BREAKING] = enabled }
    }

    suspend fun setNotifyMorning(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_MORNING] = enabled }
    }

    suspend fun setNotifyEvening(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_EVENING] = enabled }
    }

    suspend fun setNotifyWeather(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_WEATHER] = enabled }
    }

    suspend fun setCadeShieldMode(mode: CadeShieldDetector.Mode) {
        dataStore.edit { it[Keys.CADE_SHIELD_MODE] = mode.name }
    }

    suspend fun setFcmToken(token: String) {
        dataStore.edit { it[Keys.FCM_TOKEN] = token }
    }

    suspend fun clearFcmToken() {
        dataStore.edit { prefs -> prefs.remove(Keys.FCM_TOKEN) }
    }

    // In-app updater (2026-11-23): when the update manifest was last
    // checked (ms epoch), and the versionCode the user tapped "Later"
    // on. A dismissed version never re-prompts; a newer one still
    // does. The check stamps only on a successful fetch — a failed
    // check leaves the stamp alone so the next launch retries.
    suspend fun lastAppUpdateCheckMs(): Long =
        prefsFlow.first()[Keys.LAST_APP_UPDATE_CHECK_MS] ?: 0L

    suspend fun setLastAppUpdateCheckMs(ms: Long) {
        dataStore.edit { it[Keys.LAST_APP_UPDATE_CHECK_MS] = ms }
    }

    suspend fun dismissedAppUpdateVersionCode(): Int =
        prefsFlow.first()[Keys.DISMISSED_APP_UPDATE_VERSION] ?: 0

    suspend fun setDismissedAppUpdateVersionCode(versionCode: Int) {
        dataStore.edit { it[Keys.DISMISSED_APP_UPDATE_VERSION] = versionCode }
    }

    private object Keys {
        val EDITION = stringPreferencesKey("edition")
        val FOLLOWS_JSON = stringPreferencesKey("follows_json")
        val SECTIONS = stringSetPreferencesKey("sections")
        val SECTIONS_MIGRATED_R02 = booleanPreferencesKey("sections_migrated_r02")
        val SECTIONS_MIGRATED_WORLD = booleanPreferencesKey("sections_migrated_world")
        val ZIP = stringPreferencesKey("zip")
        val NOTIFY_BREAKING = booleanPreferencesKey("notify_breaking")
        val NOTIFY_MORNING = booleanPreferencesKey("notify_morning")
        val NOTIFY_EVENING = booleanPreferencesKey("notify_evening")
        val NOTIFY_WEATHER = booleanPreferencesKey("notify_weather")
        // Portal Hub (Concept B).
        val NEWS_SUBSCRIBED = booleanPreferencesKey("news_subscribed")
        val PREF_MORNING = booleanPreferencesKey("news_pref_morning")
        val PREF_EVENING = booleanPreferencesKey("news_pref_evening")
        val PREF_BREAKING = booleanPreferencesKey("news_pref_breaking")
        val SESSION_ACCESS = stringPreferencesKey("portal_session_access")
        val SESSION_REFRESH = stringPreferencesKey("portal_session_refresh")
        val SESSION_EXP = longPreferencesKey("portal_session_exp")
        val SESSION_EMAIL = stringPreferencesKey("portal_session_email")
        val SESSION_REMEMBER = booleanPreferencesKey("portal_session_remember")
        val PORTAL_HINT_SEEN = booleanPreferencesKey("portal_hint_seen")
        val DEVICE_ID = stringPreferencesKey("portal_device_id")
        val WEATHER_CACHE = stringPreferencesKey("weather_cache_json")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val LAST_SEEN_BREAKING_VIDEO_ID = stringPreferencesKey("last_seen_breaking_video_id")
        val LAST_APP_UPDATE_CHECK_MS = longPreferencesKey("last_app_update_check_ms")
        val DISMISSED_APP_UPDATE_VERSION = intPreferencesKey("dismissed_app_update_version")
        val CADE_SHIELD_MODE = stringPreferencesKey("cade_shield_mode")
    }

    companion object {
        const val DEFAULT_EDITION = "morning"
        // R-02 (2026-11-24): every section value the live editions carry.
        // The old five-only set silently dropped Sports / Faith / Science /
        // Entertainment / Gaming / Fashion from Top Stories (6 of 17 in
        // the 2026-11-24 morning edition). New sections are on by default;
        // users turn them off in Settings / the Portal Hub like the rest.
        // Build 43 (2026-12-13): World + National & Politics join.
        // "national" stays in the set on purpose: Build 43 ships
        // BEFORE the server flip, so pre-flip editions still carry
        // section "national" and must keep rendering; after the flip
        // it simply stops arriving (breaking/originals may still use
        // it). Removing it would drop hard news on one side of the
        // flip or the other.
        val ALL_SECTIONS: Set<String> =
            setOf(
                "world", "politics", "national", "local", "tech",
                "business", "culture",
                "sports", "faith", "science",
                "entertainment", "gaming", "fashion",
            )
        // Sections added by Build 43; a stored set gains them on first
        // read UNLESS the user had turned National off — that opt-out
        // was for hard news and carries to both new rows.
        val SECTIONS_ADDED_WORLD: Set<String> = setOf("world", "politics")

        /**
         * Stored-set migration, pure for tests. R-02 gain first, then
         * the World gain: world/politics are added only when the
         * (R-02-migrated) stored set still has "national" on. Once
         * either migration flag is set by a toggle write, the stored
         * set is respected exactly.
         */
        fun migratedSectionSet(
            stored: Set<String>,
            r02Migrated: Boolean,
            worldMigrated: Boolean,
        ): Set<String> {
            var result = if (r02Migrated) stored else stored + SECTIONS_ADDED_R02
            if (!worldMigrated && "national" in result) {
                result = result + SECTIONS_ADDED_WORLD
            }
            return result
        }

        /**
         * Home visibility for one story section. A section id this
         * build does not know ALWAYS shows (rendered generically,
         * with its own strip chip) — an unknown id must never
         * silently drop stories again (R-02 class, Build 43 rule).
         * Blank sections show too. Known sections follow the user's
         * toggles, and the active strip section overrides a toggle.
         */
        fun storySectionVisible(
            section: String,
            enabled: Set<String>,
            activeSection: String?,
        ): Boolean {
            val sec = section.lowercase()
            if (sec.isBlank() || sec !in ALL_SECTIONS) return true
            return sec in enabled || sec == activeSection
        }
        // Sections added by R-02; a stored set gains exactly these on
        // first read after upgrade — see migratedSections.
        val SECTIONS_ADDED_R02: Set<String> =
            setOf("sports", "faith", "science", "entertainment", "gaming", "fashion")
        // The original five sections (pre-R-02); the sign-in merge in
        // PortalRepository treats these differently from the six added
        // by R-02 — see mergeNewsroomSections.
        val SECTIONS_ORIGINAL_FIVE: Set<String> =
            setOf("national", "local", "tech", "business", "culture")

        /**
         * The ZIP the app may show/use: the stored ZIP, but only while
         * signed in. Signed out the app behaves as if no ZIP exists.
         * Pure (no Android) so unit tests can cover it directly.
         */
        fun effectiveZip(storedZip: String?, signedIn: Boolean): String? =
            if (signedIn) storedZip else null
    }
}

/**
 * A portal session, mirroring the web portal's mk-portal-session
 * (portal.js takeTokens). [expiresAtMs] is epoch ms; a token is treated
 * as stale 60s before expiry so refresh happens before any authed call
 * would fail on it.
 */
data class PortalSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val email: String,
    val keepSignedIn: Boolean,
) {
    val isExpired: Boolean get() = System.currentTimeMillis() + 60_000L >= expiresAtMs
}
