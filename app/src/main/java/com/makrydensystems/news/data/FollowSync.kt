package com.makrydensystems.news.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * My StarBrook account sync (lane D) — rides the EXISTING Makryden
 * sign-in (PortalAuth) and the EXISTING news_subs row, in the new
 * `follows` jsonb column (sql/20261214_news_subs_follows.sql).
 * Local-first: DataStore is the source of truth on screen; this only
 * converges device <-> account. If the column is not applied yet the
 * server answers 400 and sync reports Unavailable — the UI then says
 * "saved on this device", never claiming a sync that did not happen
 * (the Shelf honesty rule).
 */
class FollowSync(
    private val client: OkHttpClient,
    private val auth: PortalAuth,
    private val settings: SettingsStore,
) {
    enum class State { LOCAL, SYNCED, UNAVAILABLE }

    /** Pull account follows, merge with device, store, push back. */
    suspend fun sync(): State = withContext(Dispatchers.IO) {
        val token = auth.validAccessToken() ?: return@withContext State.LOCAL
        val uid = auth.userId()
        if (uid.isBlank()) return@withContext State.LOCAL
        try {
            val get = Request.Builder()
                .url(
                    StarBrookApi.SUPABASE_URL +
                        "/rest/v1/news_subs?select=follows&user_id=eq.$uid",
                )
                .header("apikey", StarBrookApi.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer $token")
                .build()
            val remoteText = client.newCall(get).execute().use { res ->
                if (!res.isSuccessful) return@withContext State.UNAVAILABLE
                val body = res.body?.string().orEmpty()
                val rows = org.json.JSONArray(body)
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
            val body = JSONObject()
                .put("follows", JSONObject(FollowLogic.toJson(store)))
                .toString()
            val request = Request.Builder()
                .url(
                    StarBrookApi.SUPABASE_URL +
                        "/rest/v1/news_subs?user_id=eq.$uid",
                )
                .header("apikey", StarBrookApi.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer $token")
                .patch(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(request).execute().use { res ->
                if (res.isSuccessful) State.SYNCED else State.UNAVAILABLE
            }
        } catch (e: Exception) {
            State.UNAVAILABLE
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
