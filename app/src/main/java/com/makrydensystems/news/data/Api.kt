package com.makrydensystems.news.data

import com.makrydensystems.news.BuildConfig

/**
 * Public base URLs — single source of truth. No credentials anywhere in
 * this file (v1 fetches public URLs only; anything needing a key lives in
 * TODO.md and is NOT built here).
 */
object StarBrookApi {
    /** Editions JSON — Cloudflare R2 (Dec 22 2026: Supabase egress
     * restriction 402'd every edition fetch; R2 editions/ is source
     * of truth, mirror verified 5/5). */
    const val STORAGE_BASE = "https://media.starbrooknews.com/"
    /** All news-videos media — Cloudflare R2 (Dec 16 2026 egress move). */
    const val MEDIA_BASE = "https://media.starbrooknews.com/"
    const val RSS_URL = "https://starbrooknews.com/rss.xml"

    /** Full URL for a news-videos bucket file, e.g. "2026-11-19-morning.mp4". */
    fun videoUrl(file: String): String = MEDIA_BASE + file

    /** Full URL for a news-videos poster file. */
    fun posterUrl(poster: String?): String? =
        poster?.takeIf { it.isNotBlank() }?.let { MEDIA_BASE + it }

    // --- Makryden portal (Supabase project "makryden", same as the web
    // portal at makryden-systems.com/account/). Mirrors
    // ~/workspace/portal-news-work/repo_portal_js.json (portal.js) call
    // for call: same project URL, same anon key, same Auth REST paths,
    // same /rest/v1 table paths. The anon key is PUBLIC in the portal's
    // own JS, but it is NEVER committed here: it arrives via the
    // BuildConfig field fed from env / gradle property (see
    // app/build.gradle.kts). An empty key means "sign-in unavailable in
    // this build" — the Hub says so instead of failing mysteriously.
    const val SUPABASE_URL = "https://bamrgsjgvakyucyqtwlg.supabase.co"

    /** Live scores edge proxy — the same /api/scores the website's
     * Sports scoreboard uses (one cached ESPN fetch for every
     * reader). App parity, 2026-12-13. */
    const val SCORES_PROXY = "https://starbrooknews.com/api/scores"
    /** School closings + local-by-ZIP edge APIs — the same ones
     * the website uses (Build 45 parity, 2026-12-14). */
    const val CLOSINGS_API = "https://starbrooknews.com/api/school-closings"
    const val LOCAL_API = "https://starbrooknews.com/api/local"
    const val PORTAL_SITE = "https://makrydensystems.com"
    val SUPABASE_ANON_KEY: String get() = BuildConfig.SUPABASE_ANON_KEY

    /** Operator emails — the Master Room gate (CONTRACT.md). The server
     * function re-checks via its own callerEmail(); this only hides the
     * section from everyone else. */
    val OPERATOR_EMAILS: Set<String> = setOf(
        "brookstarone@gmail.com",
        "mattdouglas9216@gmail.com",
    )

    fun isOperator(email: String?): Boolean =
        email != null && OPERATOR_EMAILS.contains(email.trim().lowercase())
}
