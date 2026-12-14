package com.makrydensystems.news.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Local-by-ZIP fetching: the same edge API the website uses
 * (https://starbrooknews.com/api/local?zip=), so web and app can
 * never disagree for the same ZIP. Failures throw; the UI shows the
 * honest could-not-check state, never invented local news.
 */
class LocalRepository(client: OkHttpClient) {

    private val client: OkHttpClient = client.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun fetch(zip: String): LocalPayload = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://starbrooknews.com/api/local?zip=$zip")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for local $zip")
            }
            val body = response.body?.string()
                ?: throw IOException("Empty local response for $zip")
            parseLocalPayload(body, json)
        }
    }
}

@Serializable
private data class LocalMarketDto(
    val city: String = "",
    val state: String = "",
    val distanceMi: Int = 0,
    val tier: String = "C",
    val feed: String? = null,
    val note: String = "",
)

@Serializable
private data class LocalHeadlineDto(
    val title: String = "",
    val link: String = "",
    val published: String? = null,
)

@Serializable
private data class LocalGameDto(
    val name: String = "",
    val detail: String = "",
)

@Serializable
private data class NearestTeamDto(
    val league: String = "",
    val abbr: String = "",
    val name: String = "",
    val city: String = "",
    val distanceMi: Int = 0,
    val gameToday: LocalGameDto? = null,
)

@Serializable
private data class LocalDistrictDto(
    val id: String = "",
    val name: String = "",
    val sharePct: Double = 0.0,
)

@Serializable
private data class LocalClosingsDto(
    val districts: List<LocalDistrictDto> = emptyList(),
    val note: String = "",
)

@Serializable
private data class LocalPayloadDto(
    val zip: String = "",
    val state: String = "",
    val place: String = "",
    val stateCode: String = "",
    val market: LocalMarketDto? = null,
    val headlines: List<LocalHeadlineDto>? = null,
    val nearestTeams: List<NearestTeamDto> = emptyList(),
    val closings: LocalClosingsDto? = null,
    val note: String = "",
)

fun parseLocalPayload(body: String, json: Json): LocalPayload {
    val dto = json.decodeFromString<LocalPayloadDto>(body)
    return LocalPayload(
        zip = dto.zip,
        place = dto.place,
        stateCode = dto.stateCode,
        market = dto.market?.let { m ->
            LocalMarket(
                city = m.city, state = m.state,
                distanceMi = m.distanceMi, tier = m.tier,
                feed = m.feed, note = m.note,
            )
        },
        headlines = dto.headlines?.map { h ->
            LocalHeadline(title = h.title, link = h.link, published = h.published)
        },
        nearestTeams = dto.nearestTeams.map { t ->
            NearestTeam(
                league = t.league, abbr = t.abbr, name = t.name,
                city = t.city, distanceMi = t.distanceMi,
                gameTodayName = t.gameToday?.name?.takeIf { it.isNotBlank() },
                gameTodayDetail = t.gameToday?.detail?.takeIf { it.isNotBlank() },
            )
        },
        closingsDistricts = dto.closings?.districts?.map { it.name } ?: emptyList(),
    )
}
