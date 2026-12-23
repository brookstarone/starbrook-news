package com.makrydensystems.news.data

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

/**
 * My StarBrook account sync — rides the Makryden sign-in
 * (PortalAuth) and the news_subs row's `follows` column, on the
 * Cloudflare shelf-auth D1 API (PORTAL_API_BASE). This file used to
 * call the egress-restricted Supabase project directly, so follows
 * sync 402'd from the phone while the web worked.
 * Local-first: DataStore is the source of truth on screen; this only
 * converges device <-> account. Any failure reports Unavailable —
 * the UI then says "saved on this device", never claiming a sync
 * that did not happen (the Shelf honesty rule). In particular a
 * PATCH that matched no row (200 + []) is NOT a sync: the row is
 * created (subscribed=false — following topics must never enroll
 * anyone in email) and only a landed write reports Synced.
 */
class FollowSync(
    private val client: OkHttpClient,
    private val auth: PortalAuth,
    private val settings: SettingsStore,
) {
    enum class State { CHECKING, LOCAL, SYNCED, UNAVAILABLE }

    /** Pull account follows, merge with device, store, push back. */
    suspend fun sync(): State = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext State.LOCAL
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext State.LOCAL
        try {
            val get = Request.Builder()
                .url(
                    PORTAL_API_BASE +
                        "/rest/v1/news_subs?select=follows&user_id=eq.$uid",
                )
                .header("Authorization", "Bearer $token")
                .build()
            val remoteText = client.newCall(get).execute().use { res ->
                if (!res.isSuccessful) return@withContext State.UNAVAILABLE
                val body = res.body?.string().orEmpty()
                val rows = JSONArray(body)
                if (rows.length() == 0) null
                else rows.optJSONObject(0)?.optJSONObject("follows")?.toString()
            }
            val local = FollowLogic.fromJson(settings.followsJsonFlow.first())
            val merged = FollowLogic.merge(
                local,
                FollowLogic.fromJson(remoteText),
            )
            settings.setFollowsJson(FollowLogic.toJson(merged))
            push(token, uid, merged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            State.UNAVAILABLE
        }
    }

    /** Push the current device store (after a follow/unfollow). */
    suspend fun pushCurrent(): State = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext State.LOCAL
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext State.LOCAL
        val store = FollowLogic.fromJson(settings.followsJsonFlow.first())
        push(token, uid, store)
    }

    private fun push(token: String, uid: String, store: FollowStore): State {
        return try {
            val follows = JSONObject(FollowLogic.toJson(store))
            val patchBody = JSONObject().put("follows", follows).toString()
            val patch = Request.Builder()
                .url(PORTAL_API_BASE + "/rest/v1/news_subs?user_id=eq.$uid")
                .header("Authorization", "Bearer $token")
                .patch(patchBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val patched = client.newCall(patch).execute().use { res ->
                if (!res.isSuccessful) return State.UNAVAILABLE
                // 200 + [] = no row matched = nothing was saved.
                runCatching { JSONArray(res.body?.string().orEmpty()).length() > 0 }
                    .getOrDefault(false)
            }
            if (patched) return State.SYNCED
            // First sync for an account with no news_subs row: create
            // it with email OFF — follows are not a subscription.
            val createBody = JSONObject()
                .put("user_id", uid)
                .put("follows", follows)
                .put("subscribed", false)
                .put("morning", false)
                .put("evening", false)
                .put("breaking", false)
                .toString()
            val create = Request.Builder()
                .url(PORTAL_API_BASE + "/rest/v1/news_subs")
                .header("Authorization", "Bearer $token")
                .post(createBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(create).execute().use { res ->
                if (res.isSuccessful) State.SYNCED else State.UNAVAILABLE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            State.UNAVAILABLE
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
