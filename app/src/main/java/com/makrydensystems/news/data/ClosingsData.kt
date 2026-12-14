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
 * School closings fetching: the same edge API the website uses
 * (https://starbrooknews.com/api/school-closings?zip=), so web and
 * app can never disagree for the same ZIP. Failures throw; the UI
 * shows the honest could-not-check state, never a guessed status.
 * Destination: app/src/main/java/com/makrydensystems/news/data/ClosingsData.kt
 * Also add to Api.kt: const val CLOSINGS_API =
 *   "https://starbrooknews.com/api/school-closings"
 */
class ClosingsRepository(client: OkHttpClient) {

    private val client: OkHttpClient = client.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun fetch(zip: String): ClosingsPayload = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://starbrooknews.com/api/school-closings?zip=$zip")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for closings $zip")
            }
            val body = response.body?.string()
                ?: throw IOException("Empty closings response for $zip")
            parseClosingsPayload(body, json)
        }
    }
}

@Serializable
private data class ClosingsDistrictDto(
    val id: String = "",
    val name: String = "",
    val state: String = "",
    val sharePct: Double = 0.0,
    val phone: String = "",
    val website: String = "",
    val city: String = "",
    val ncesUrl: String = "",
    val status: String = "unknown",
    val appliesTo: String? = null,
    val evidence: String = "",
    val tier: Int = 4,
    val checkedAt: Long? = null,
    val sourceUrl: String = "",
    val note: String = "",
)

@Serializable
private data class ClosingsPayloadDto(
    val zip: String = "",
    val checkedAt: Long = 0L,
    val districts: List<ClosingsDistrictDto> = emptyList(),
)

fun parseClosingsPayload(body: String, json: Json): ClosingsPayload {
    val dto = json.decodeFromString<ClosingsPayloadDto>(body)
    return ClosingsPayload(
        zip = dto.zip,
        checkedAtMs = dto.checkedAt,
        districts = dto.districts.map { d ->
            ClosingDistrict(
                id = d.id, name = d.name, state = d.state,
                sharePct = d.sharePct, phone = d.phone,
                website = d.website, city = d.city, ncesUrl = d.ncesUrl,
                status = d.status, appliesTo = d.appliesTo,
                evidence = d.evidence, tier = d.tier,
                checkedAtMs = d.checkedAt, sourceUrl = d.sourceUrl,
                note = d.note,
            )
        },
    )
}
