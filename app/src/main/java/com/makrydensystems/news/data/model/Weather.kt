package com.makrydensystems.news.data.model

import java.time.OffsetDateTime
import kotlinx.serialization.Serializable

/**
 * Weather models — plain Kotlin data classes built from NWS JSON by
 * WeatherRepository. The six cacheable models are also @Serializable so
 * a fetched bundle can be stored as JSON in DataStore and re-emitted
 * cache-first on the next open (see WeatherRepository.CachedWeather).
 * NWS (api.weather.gov) is the only forecast source.
 */

// Current conditions, taken from the hourly period that CONTAINS now
// (Build 51: the first period in a cached bundle is an old hour once
// time passes — hero said a stale 43 while the hourly strip, which
// drops ended hours, led with a different temp. One truth: current
// always equals the first not-yet-ended hourly period; see
// [WeatherBundle.reconciledAt]).
@Serializable
data class CurrentConditions(
    val temperatureF: Int,
    // NWS forecast/hourly periods carry no feels-like value; null until a
    // gridpoint apparent-temperature read is wired (see TODO.md).
    val feelsLikeF: Int?,
    val condition: String,
    val shortForecast: String,
    val windMph: Int?,
    val windDirection: String?,
    val humidityPct: Int?,
    val iconUrl: String?,
    // NWS probabilityOfPrecipitation for the current hour (0-100), null
    // when NWS omits it.
    val precipitationChancePct: Int? = null,
    // ISO-8601 start of the hourly period these conditions came from.
    // Default keeps pre-Build-51 cached bundles decodable.
    val periodStartTime: String? = null,
)

@Serializable
data class HourlyPeriod(
    val startTime: String, // ISO-8601 with offset, as returned by NWS
    val temperatureF: Int,
    val shortForecast: String,
    val isDaytime: Boolean,
    // NWS probabilityOfPrecipitation (0-100), null when NWS omits it.
    // Default: a cached bundle written before this field existed must
    // still decode (missing field used to kill the whole cache read).
    val precipitationChancePct: Int? = null,
)

@Serializable
data class DailyForecast(
    val date: String, // YYYY-MM-DD
    val highF: Int?,
    val lowF: Int?,
    val shortForecast: String,
    val iconUrl: String?,
    // Highest NWS probabilityOfPrecipitation across the day/night pair
    // (0-100), null when NWS omits it.
    val precipitationChancePct: Int? = null,
)

@Serializable
data class WeatherAlert(
    val headline: String,
    val severity: String,
    val event: String,
    val description: String,
    val expires: String?, // ISO-8601, null when NWS omits it
)

@Serializable
data class WeatherBundle(
    val current: CurrentConditions,
    val hourly: List<HourlyPeriod>, // next 24 hours
    val daily: List<DailyForecast>, // next 7 days
    val alerts: List<WeatherAlert>,
    // False when the alerts fetch itself failed — alerts is empty either
    // way, but the UI tells "couldn't check" apart from "no alerts".
    // An alerts failure never fails the whole bundle.
    val alertsAvailable: Boolean,
)

/**
 * A ZIP resolved to coordinates + a human place name ("Oklahoma City,
 * OK"), from Zippopotam. The weather header shows the place name, never
 * a bare ZIP.
 */
data class ZipLocation(
    val lat: Double,
    val lon: Double,
    val placeName: String,
)

/**
 * One RainViewer radar frame. The live API keys frames by a path hash
 * ("/v2/radar/<hash>"), NOT by epoch time — the tile URL is built from
 * `path` (verified live 2026-11-19: epoch-pattern tiles return 410,
 * path-pattern tiles return 200). `time` is the frame's epoch seconds,
 * kept for display + animation order.
 */
@Serializable
data class RadarFrame(
    val time: Long,
    val path: String,
)

/** Epoch ms an hourly period starts, or null when unparsable. */
fun hourlyStartMs(startTime: String): Long? =
    runCatching { OffsetDateTime.parse(startTime).toInstant().toEpochMilli() }.getOrNull()

/**
 * Hours still to come at [nowMillis]: a period counts while its hour
 * has not ended (start + 1h > now). Unparsable start times are kept —
 * a bad timestamp must never drop a real hour.
 */
fun upcomingHourlyAt(hours: List<HourlyPeriod>, nowMillis: Long): List<HourlyPeriod> =
    hours.filter { hour ->
        val start = hourlyStartMs(hour.startTime) ?: return@filter true
        start + 60L * 60 * 1000 > nowMillis
    }

/**
 * Single-truth reconcile (Build 51, phone: stale 43 hero vs a
 * different hourly lead, rain "unavailable"): at render/fetch time,
 * drop ended hours and re-derive current temperature / condition /
 * rain chance from the first hour that has not ended, so the hero,
 * the hourly "Now" cell and the rain outlook can never disagree.
 * Daily rows before the current hour's calendar date are dropped too
 * (a cached bundle's "today" is yesterday by the next morning).
 * When every hour has ended the bundle is returned with an empty
 * hourly list — the caller must label it stale/updating, never
 * present its current temp as live. Pure; clock injected.
 */
fun WeatherBundle.reconciledAt(nowMillis: Long): WeatherBundle {
    val upcoming = upcomingHourlyAt(hourly, nowMillis)
    val lead = upcoming.firstOrNull()
    val today = lead?.startTime?.take(10)
    return copy(
        current = if (lead == null) current else current.copy(
            temperatureF = lead.temperatureF,
            condition = lead.shortForecast.ifBlank { current.condition },
            shortForecast = lead.shortForecast.ifBlank { current.shortForecast },
            precipitationChancePct = lead.precipitationChancePct
                ?: current.precipitationChancePct,
            periodStartTime = lead.startTime,
        ),
        hourly = upcoming,
        daily = if (today == null) daily else daily.filter { it.date >= today },
    )
}

/**
 * The place label the UI may show. Never a bare ZIP (Build 51: the
 * ZIP was visible on screen; signed-out/default must not surface
 * one): a blank label, the ZIP itself, or any 5-digit string becomes
 * "your area".
 */
fun weatherPlaceLabel(placeName: String?, zip: String? = null): String {
    val clean = placeName?.trim().orEmpty()
    if (clean.isBlank() || clean == zip?.trim() || clean.matches(Regex("\\d{5}"))) {
        return "your area"
    }
    return clean
}
