package com.makrydensystems.news.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.makrydensystems.news.data.SettingsStore
import com.makrydensystems.news.data.StarBrookApi
import com.makrydensystems.news.data.WeatherRepository
import com.makrydensystems.news.data.di.AppContainer
import com.makrydensystems.news.data.model.DailyForecast
import com.makrydensystems.news.data.model.HourlyPeriod
import com.makrydensystems.news.data.model.RadarFrame
import com.makrydensystems.news.data.model.WeatherAlert
import com.makrydensystems.news.data.model.WeatherBundle
import com.makrydensystems.news.data.model.ZipLocation
import com.makrydensystems.news.data.model.reconciledAt
import com.makrydensystems.news.data.model.upcomingHourlyAt
import com.makrydensystems.news.data.model.weatherPlaceLabel
import com.makrydensystems.news.ui.components.EmptyState
import com.makrydensystems.news.ui.components.ErrorState
import com.makrydensystems.news.ui.components.PortalGoldButton
import com.makrydensystems.news.ui.components.PortalOutlineButton
import com.makrydensystems.news.ui.components.SectionHeader
import com.makrydensystems.news.ui.components.SkeletonList
import com.makrydensystems.news.ui.components.StarBrookLiveGreen
import com.makrydensystems.news.ui.theme.StarBrookBorders
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookShapes
import com.makrydensystems.news.ui.theme.StarBrookSpacing
import com.makrydensystems.news.ui.theme.StarBrookType
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.tan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// R-46 (2026-11-25): periodic re-fetch while the Weather screen is
// collected — the forecast refreshes on its own instead of going stale
// while open. Silent (no indicator); pull-to-refresh is the visible one.
private const val WEATHER_REFRESH_MS = 45L * 60 * 1000

private data class FreshWeather(
    val loc: ZipLocation,
    val bundle: WeatherBundle,
    val frames: List<RadarFrame>,
    val videoExists: Boolean,
)

private sealed interface WeatherState {
    data object NeedZip : WeatherState
    data object Loading : WeatherState
    data class Error(val message: String) : WeatherState
    data class Ready(
        val bundle: WeatherBundle,
        val radarFrames: List<RadarFrame>,
        val videoExists: Boolean,
        val zip: String,
        val placeName: String,
        val lat: Double,
        val lon: Double,
        // True while a fresh radar fetch is still running behind a
        // cache-first render: RadarView shows a loading line instead of
        // flashing its "isn't available" state. False once the fresh
        // frames have arrived (even when that means zero frames).
        val radarLoading: Boolean = false,
        // R-21 (2026-11-25): true when this Ready is the last good
        // forecast kept on screen because the refresh failed (e.g. the
        // geocode threw) — the UI says so instead of silently serving
        // a stale forecast as fresh.
        val stale: Boolean = false,
    ) : WeatherState
}

private class WeatherViewModel(
    private val repo: WeatherRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    // Retry trigger: the load below only re-runs when the ZIP flow emits,
    // so a bare retry would do nothing. Bumping this tick re-emits the
    // SAME effective ZIP — the retry re-fetches without touching the ZIP.
    // (The old retry called clearZip(), which wiped the ZIP and dumped
    // the user back at the prompt to retype it.)
    private val retryTick = MutableStateFlow(0)

    // Pull-to-refresh state (R-46): true from the pull until the load
    // re-emits (Ready or Error). Guarded so a second pull / Try again
    // while a refresh is already running is a no-op. The periodic
    // re-fetch below bumps the tick directly — silent, no indicator.
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: kotlinx.coroutines.flow.StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        // R-46: re-fetch every 45 min while this ViewModel lives (the
        // Weather route is on the back stack). A tick while the screen
        // is not collected is harmless — the load re-runs on the next
        // collect, and a warm cache renders instantly with no skeleton
        // (lastReady guard below), so the radar loop index survives.
        viewModelScope.launch {
            while (true) {
                delay(WEATHER_REFRESH_MS)
                retryTick.value += 1
            }
        }
    }
    // Backstop (tap-test #5): the last Ready this load emitted, for the
    // ZIP it belongs to — recorded by the onEach before stateIn, so it is
    // always the Ready actually on screen. A reload of the SAME ZIP never
    // shows the Loading skeleton over it — the skeleton's short content
    // clamps the scroll offset to 0 and the screen snaps back to the top.
    // A genuinely different ZIP still loads with the skeleton, because
    // the old Ready belongs to another place.
    private val lastReady = MutableStateFlow<WeatherState.Ready?>(null)

    val state: kotlinx.coroutines.flow.StateFlow<WeatherState> =
        combine(settings.effectiveZipFlow, retryTick) { zip, _ -> zip }.flatMapLatest { zip ->
            if (zip.isNullOrBlank()) {
                flowOf<WeatherState>(WeatherState.NeedZip)
            } else {
                // R-21: tracks whether the fresh Ready already reached
                // the screen — shared by the flow below and its catch.
                var freshEmitted = false
                flow {
                    // Never emit Loading over a Ready for this ZIP: the
                    // reload keeps rendering the last Ready while the
                    // fresh load runs, so the scroll position survives.
                    // A different ZIP (or no Ready yet) still loads with
                    // the skeleton — the old content is for another place.
                    if (lastReady.value?.zip != zip) {
                        emit(WeatherState.Loading)
                    }
                    // Cache-first (Fix 4): a bundle younger than 60 min
                    // renders immediately, before any network call, so
                    // the screen never sits on skeletons for ~5s again.
                    // Radar frames go stale fast (RainViewer paths 410),
                    // so cached frames are reused only under 30 min —
                    // older than that, the cached render shows the radar
                    // loading line while the fresh frames load below.
                    val cached = repo.cachedWeather(zip)
                    val cacheAgeMs = cached?.let {
                        System.currentTimeMillis() - it.fetchedAtMs
                    } ?: Long.MAX_VALUE
                    // Any-age cache beats a blank skeleton (Build 42
                    // video fix): an older bundle renders immediately,
                    // labeled stale, while the fresh load runs behind
                    // it. The 60-min line now only decides the label.
                    if (cached != null) {
                        val radarFresh = cacheAgeMs < 30L * 60 * 1000
                        emit(
                            WeatherState.Ready(
                                bundle = cached.bundle,
                                radarFrames = if (radarFresh) cached.radarFrames else emptyList(),
                                videoExists = cached.videoExists,
                                zip = cached.zip,
                                placeName = cached.placeName,
                                lat = cached.lat,
                                lon = cached.lon,
                                radarLoading = !radarFresh,
                                stale = cacheAgeMs >= 30L * 60 * 1000 ||
                                    cached.bundle.hourly.isEmpty(),
                            ),
                        )
                    }
                    // Fresh load, bounded (Build 42 video fix): the
                    // serial geocode -> points -> forecast chain plus
                    // radar/video had no overall deadline, so one hung
                    // socket left the skeleton up indefinitely. 25s
                    // ceiling; on timeout the catch keeps the cached
                    // Ready (stale) or shows the error state.
                    val fresh = withTimeoutOrNull(25_000) {
                    val loc = repo.geocodeZip(zip)
                    val today = LocalDate.now(ZoneId.of("America/Chicago")).toString()
                    val (bundle, frames, videoExists) = coroutineScope {
                        val bundleDeferred = async {
                            repo.currentAndForecast(loc.lat, loc.lon)
                        }
                        // Radar is isolated like alerts (see
                        // WeatherRepository currentAndForecast): a failed
                        // RainViewer fetch must not kill the screen —
                        // empty frames render the radar section's honest
                        // unavailable state and the forecast stays live.
                        val framesDeferred = async {
                            try {
                                withTimeoutOrNull(8_000) { repo.radarFrames() }
                                    ?: emptyList()
                            } catch (e: Exception) {
                                emptyList()
                            }
                        }
                        val videoDeferred = async {
                            withTimeoutOrNull(6_000) {
                                repo.weatherVideoExists(zip, today, "midday")
                            } ?: false
                        }
                        Triple(
                            bundleDeferred.await(),
                            framesDeferred.await(),
                            videoDeferred.await(),
                        )
                    }
                    FreshWeather(loc, bundle, frames, videoExists)
                    } ?: throw java.io.IOException("Weather load timed out.")
                    val loc = fresh.loc
                    val bundle = fresh.bundle
                    val frames = fresh.frames
                    val videoExists = fresh.videoExists
                    emit(
                        WeatherState.Ready(
                            bundle = bundle,
                            radarFrames = frames,
                            videoExists = videoExists,
                            zip = zip,
                            placeName = loc.placeName,
                            lat = loc.lat,
                            lon = loc.lon,
                            radarLoading = false,
                        ),
                    )
                    freshEmitted = true
                    repo.storeWeather(
                        zip = zip,
                        placeName = loc.placeName,
                        lat = loc.lat,
                        lon = loc.lon,
                        bundle = bundle,
                        frames = frames,
                        videoExists = videoExists,
                    )
                    // Live alert re-checks (weather-alerts toggle, Wave 2):
                    // alertsFlow does one check immediately, then polls NWS
                    // every 10 min while the toggle is ON and emits only on
                    // change. Re-emit Ready with the fresh list so alerts
                    // update without reopening the screen; OFF suspends
                    // inside the flow and the first-load alerts stay.
                    repo.alertsFlow(loc.lat, loc.lon).collect { alerts ->
                        emit(
                            WeatherState.Ready(
                                bundle = bundle.copy(
                                    alerts = alerts,
                                    alertsAvailable = true,
                                ),
                                radarFrames = frames,
                                videoExists = videoExists,
                                zip = zip,
                                placeName = loc.placeName,
                                lat = loc.lat,
                                lon = loc.lon,
                                radarLoading = false,
                            ),
                        )
                    }
                }.catch { e ->
                    if (e is CancellationException) throw e
                    // R-21 (2026-11-25): a geocode failure must not
                    // destroy the forecast just rendered from a warm
                    // cache. When the last Ready on screen belongs to
                    // this ZIP, keep it visible with a "couldn't
                    // refresh" note. Only a genuine first load (no
                    // Ready for this ZIP — e.g. bad ZIP 00000, no
                    // cache) shows the error state. When the fresh
                    // load already emitted, a late failure (cache
                    // store / alerts tail) emits nothing — the fresh
                    // Ready stays on screen.
                    val last = lastReady.value
                    if (!freshEmitted && last != null && last.zip == zip) {
                        emit(last.copy(stale = true))
                    } else if (!freshEmitted) {
                        emit(
                            WeatherState.Error(
                                "Couldn't load the weather for that ZIP — check the ZIP and your connection, then try again.",
                            ),
                        )
                    }
                }
            }
        }
            // Record the last Ready (see lastReady): onEach runs before
            // the value reaches stateIn, so by the time any later reload
            // starts, the guard above sees the Ready that is on screen.
            // A Ready or Error also ends a pull-to-refresh (R-46).
            .onEach {
                if (it is WeatherState.Ready) lastReady.value = it
                if (it is WeatherState.Ready || it is WeatherState.Error) {
                    _isRefreshing.value = false
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WeatherState.Loading)

    fun setZip(zip: String) {
        viewModelScope.launch { settings.setZip(zip) }
    }

    /** Retry the load for the stored ZIP. The ZIP is never cleared here. */
    fun retry() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        retryTick.value += 1
    }

    fun clearZip() {
        viewModelScope.launch { settings.setZip(null) }
    }
}

/** Slippy-map tile for a lat/lon at zoom z. */
private fun tileXY(lat: Double, lon: Double, z: Int): Pair<Int, Int> {
    val n = 1 shl z
    val x = ((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    val latRad = Math.toRadians(lat)
    val y = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
        .coerceIn(0, n - 1)
    return x to y
}

private fun formatRadarTime(epochSeconds: Long): String {
    val ms = epochSeconds * 1_000L
    return SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))
}

/**
 * "2026-11-19T13:00:00-06:00" (NWS hourly startTime) -> "1 PM".
 * Unparsable input falls back to the raw string — never crashes.
 */
private fun formatHourLabel(iso: String): String {
    return try {
        OffsetDateTime.parse(iso)
            .format(DateTimeFormatter.ofPattern("h a", Locale.US))
    } catch (e: Exception) {
        iso
    }
}

/**
 * "2026-11-19" (daily forecast date) -> "Thu, Nov 19".
 * Unparsable input falls back to the raw string — never crashes.
 */
private fun formatDayLabel(date: String): String {
    return try {
        LocalDate.parse(date)
            .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    } catch (e: Exception) {
        date
    }
}

/** "68° / 53°" for today, or "—" when NWS gives neither. */
private fun todayHighLow(bundle: WeatherBundle): String {
    val today = bundle.daily.firstOrNull() ?: return "—"
    return buildString {
        today.highF?.let { append("$it°") }
        if (today.highF != null && today.lowF != null) append(" / ")
        today.lowF?.let { append("$it°") }
    }.ifEmpty { "—" }
}

/**
 * Expected-rain line from the NWS hourly precipitation chances (next
 * 12 hours). Honest about all three states: no data, no rain, rain.
 * Callers pass the UPCOMING hours only — a past hour's chance must
 * not set the "highest chance" for the hours ahead.
 */
internal fun expectedRainText(
    hours: List<HourlyPeriod>,
    daily: List<DailyForecast> = emptyList(),
    updating: Boolean = false,
): String {
    val next = hours.take(12)
    val chances = next.mapNotNull { it.precipitationChancePct }
    if (chances.isEmpty()) {
        // Build 51: hourly PoP missing/expired must not read as a
        // dead "unavailable" when the daily forecast carries a rain
        // chance — say that instead. Only with no rain data anywhere
        // is it honestly unavailable (or updating, when a refresh is
        // already running behind a stale cache).
        val dailyChance = daily.take(2).mapNotNull { it.precipitationChancePct }.maxOrNull()
        return when {
            dailyChance == null && updating -> "Rain outlook updating…"
            dailyChance == null -> "Rain outlook unavailable right now."
            dailyChance <= 0 -> "No rain expected today."
            else -> "Chance of rain today: $dailyChance%."
        }
    }
    val max = chances.max()
    if (max <= 0) return "No rain expected in the next 12 hours."
    val peak = next.firstOrNull { it.precipitationChancePct == max }
    val whenText = peak?.let { " around ${formatHourLabel(it.startTime)}" } ?: ""
    return "Highest chance of rain: $max%$whenText."
}

/**
 * Hours still to come (2026-12-01 UI upgrade): NWS hourly periods
 * start at the fetch hour and the bundle caches up to 60 min, so a
 * stale render can list an hour that already ended as "upcoming"
 * (the 8 AM hour still showing at 9:10). A period counts while its
 * hour has not ended (start + 1h > now). Unparsable start times are
 * kept — a bad timestamp must never drop a real hour. Pure (no
 * Android) so unit tests can cover it directly.
 */
internal fun upcomingHourly(
    hours: List<HourlyPeriod>,
    nowMillis: Long = System.currentTimeMillis(),
): List<HourlyPeriod> = upcomingHourlyAt(hours, nowMillis)

/**
 * A day's high/low as fractions of the week's range, for the 7-day
 * range bar: (start, end) in 0..1, or null when the day or the week
 * has no usable range. Pure (no Android) so unit tests can cover it.
 */
internal fun rangeFractions(
    lowF: Int?,
    highF: Int?,
    weekMinF: Int?,
    weekMaxF: Int?,
): Pair<Float, Float>? {
    if (lowF == null || highF == null || weekMinF == null || weekMaxF == null) return null
    val span = weekMaxF - weekMinF
    if (span <= 0) return null
    val start = ((lowF - weekMinF).toFloat() / span).coerceIn(0f, 1f)
    val end = ((highF - weekMinF).toFloat() / span).coerceIn(0f, 1f)
    if (end <= start) return null
    return start to end
}

/** NWS alert "expires" ISO-8601 -> "Mon, Dec 1 · 6:00 PM", or null. */
internal fun formatAlertTime(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        OffsetDateTime.parse(iso)
            .format(DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a", Locale.US))
    }.getOrNull()
}

/** One cell of the hero stats grid: small label over the value. */
@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
        )
        Text(
            text = value,
            style = StarBrookType.body,
            color = StarBrookColors.textPrimary,
        )
    }
}

/** One hour of the hourly strip: hour, temp, rain chance, condition. */
@Composable
private fun HourCell(hour: HourlyPeriod, isNow: Boolean, modifier: Modifier = Modifier) {
    // Premium: plain hour columns, gold underline on Now — no boxes.
    Column(
        modifier = modifier.width(68.dp).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
            Text(
                text = if (isNow) "Now" else formatHourLabel(hour.startTime),
                style = StarBrookType.label,
                color = if (isNow) StarBrookColors.gold else StarBrookColors.textPrimary,
                maxLines = 1,
            )
            Text(
                text = "${hour.temperatureF}°",
                style = StarBrookType.title,
                color = StarBrookColors.textPrimary,
                maxLines = 1,
            )
            Text(
                text = hour.precipitationChancePct?.let { "$it% rain" } ?: "—",
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
                maxLines = 1,
            )
        Text(
            text = hour.shortForecast,
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .width(28.dp)
                .height(2.dp)
                .background(
                    if (isNow) StarBrookColors.gold
                    else androidx.compose.ui.graphics.Color.Transparent,
                ),
        )
    }
}

/** The day's temperature shape: a gold line over the hourly temps. */
@Composable
private fun HourlyTrendLine(temps: List<Int>, modifier: Modifier = Modifier) {
    if (temps.size < 2) return
    val gold = StarBrookColors.gold
    val min = temps.min()
    val max = temps.max()
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(top = 8.dp),
    ) {
        val span = (max - min).coerceAtLeast(1)
        fun x(i: Int) = size.width * i / (temps.size - 1).toFloat()
        fun y(t: Int) = size.height * 0.85f - (size.height * 0.7f) * (t - min) / span
        val path = Path().apply {
            temps.forEachIndexed { i, t ->
                if (i == 0) moveTo(x(i), y(t)) else lineTo(x(i), y(t))
            }
        }
        drawPath(path, gold, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        temps.forEachIndexed { i, t ->
            drawCircle(
                gold,
                radius = if (i == 0) 5.dp.toPx() else 3.dp.toPx(),
                center = Offset(x(i), y(t)),
            )
        }
    }
}

/** One day of the 7-day forecast: day, rain chance, high/low, range bar. */
@Composable
private fun DayRow(
    day: DailyForecast,
    weekMinF: Int?,
    weekMaxF: Int?,
    modifier: Modifier = Modifier,
) {
    val fractions = rangeFractions(day.lowF, day.highF, weekMinF, weekMaxF)
    val gold = StarBrookColors.gold
    val track = StarBrookColors.surfaceVariant
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!day.iconUrl.isNullOrBlank()) {
                AsyncImage(
                    model = day.iconUrl,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = formatDayLabel(day.date),
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textPrimary,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = day.precipitationChancePct?.let { "$it% rain" } ?: "—",
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
                maxLines = 1,
            )
            Text(
                text = buildString {
                    day.highF?.let { append("$it° / ") }
                    day.lowF?.let { append("$it°") }
                }.ifEmpty { "—" },
                style = StarBrookType.bodySmall,
                color = StarBrookColors.textPrimary,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
        if (day.shortForecast.isNotBlank()) {
            Text(
                text = day.shortForecast,
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
            val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            drawRoundRect(track, cornerRadius = radius)
            if (fractions != null) {
                val (start, end) = fractions
                drawRoundRect(
                    gold,
                    topLeft = Offset(size.width * start, 0f),
                    size = Size(size.width * (end - start), size.height),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/**
 * One weather alert, expandable: severity colour + event + headline
 * always; tap for the full description and the expiry time. Areas
 * are NOT shown — the alert model carries no areas field (NWS
 * areaDesc is not stored), so nothing is invented here.
 */
@Composable
private fun AlertCard(alert: WeatherAlert, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val severe = alert.severity.equals("Severe", ignoreCase = true) ||
        alert.severity.equals("Extreme", ignoreCase = true)
    val watch = alert.event.contains("Watch", ignoreCase = true)
    val background = when {
        severe -> StarBrookColors.liveRed
        watch -> StarBrookColors.gold
        else -> StarBrookColors.accentPurple
    }
    val foreground = if (watch) StarBrookColors.onGold else StarBrookColors.textPrimary
    Surface(
        color = background,
        shape = StarBrookShapes.card,
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = alert.event.ifBlank { "Weather alert" },
                    style = StarBrookType.label,
                    color = foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = alert.severity,
                    style = StarBrookType.caption,
                    color = foreground,
                    maxLines = 1,
                )
            }
            Text(
                text = alert.headline,
                style = StarBrookType.bodySmall,
                color = foreground,
            )
            if (expanded) {
                if (alert.description.isNotBlank()) {
                    Text(
                        text = alert.description,
                        style = StarBrookType.bodySmall,
                        color = foreground,
                    )
                }
                formatAlertTime(alert.expires)?.let {
                    Text(
                        text = "Expires $it",
                        style = StarBrookType.caption,
                        color = foreground,
                    )
                }
            } else {
                Text(
                    text = "Tap for details",
                    style = StarBrookType.caption,
                    color = foreground,
                )
            }
        }
    }
}
/** OpenStreetMap base-map tile — the map the RainViewer radar sits on. */
private fun baseMapTileUrl(z: Int, x: Int, y: Int): String =
    "https://tile.openstreetmap.org/$z/$x/$y.png"

/**
 * OpenStreetMap's Tile Usage Policy requires tile requests to carry a
 * valid User-Agent identifying the application, with contact info.
 * Coil's default client sends OkHttp's generic "okhttp/…" UA, which
 * OSM blocks with 403 ("App is not following the tile usage policy")
 * — that was the black radar on the phone: all 9 base-map tiles 403'd
 * while the RainViewer overlay (which tolerates the generic UA) still
 * rendered. The base-map request below carries this UA; the
 * attribution line under the radar stays as-is.
 */
private const val OSM_TILE_USER_AGENT =
    "StarBrookNews/1.0 (https://starbrooknews.com; matt@makrydensystems.com)"

/**
 * Weather tab (v1). NWS only. No ZIP = prompt, no video, no default
 * city — ever. Radar is native RainViewer tiles (3x3 grid, zoom 7) over
 * an OpenStreetMap base map, with a play/pause loop; the per-ZIP midday
 * video plays natively.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
    container: AppContainer,
    onPlayVideo: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenClosings: () -> Unit = {},
    onOpenLocal: () -> Unit = {},
) {
    val vm: WeatherViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                WeatherViewModel(container.weatherRepository, container.settingsStore)
            }
        },
    )
    val state by vm.state.collectAsState()
    val isRefreshing by vm.isRefreshing.collectAsState()
    var zipInput by remember { mutableStateOf("") }
    var zipError by remember { mutableStateOf<String?>(null) }

    // R-46: pull-to-refresh on the Weather tab, wired to the same
    // retry() the error state uses. The radar loop index survives a
    // refresh (RadarView keeps it unkeyed — see there).
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { vm.retry() },
        modifier = modifier.fillMaxSize().background(StarBrookColors.background),
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = StarBrookSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(StarBrookSpacing.section),
    ) {
        when (val s = state) {
            is WeatherState.NeedZip -> {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Your weather starts with your ZIP code",
                    style = StarBrookType.headline,
                    color = StarBrookColors.textPrimary,
                )
                Text(
                    text = "Enter the ZIP you want the forecast for. The same ZIP drives your local news.",
                    style = StarBrookType.bodySmall,
                    color = StarBrookColors.textSecondary,
                )
                OutlinedTextField(
                    value = zipInput,
                    onValueChange = { zipInput = it.filter { c -> c.isDigit() }.take(5) },
                    placeholder = { Text("Enter your ZIP code", color = StarBrookColors.textSecondary) },
                    singleLine = true,
                    isError = zipError != null,
                    supportingText = zipError?.let { { Text(it, color = StarBrookColors.liveRed) } },
                    shape = StarBrookShapes.chip,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StarBrookColors.gold,
                        unfocusedBorderColor = StarBrookColors.border,
                        focusedTextColor = StarBrookColors.textPrimary,
                        unfocusedTextColor = StarBrookColors.textPrimary,
                        cursorColor = StarBrookColors.gold,
                        errorBorderColor = StarBrookColors.liveRed,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                // One button system (2026-12-01): the same gold primary
                // as every other "Save ZIP" in the app. Same onClick,
                // same validation.
                PortalGoldButton(
                    text = "Save ZIP",
                    onClick = {
                        if (zipInput.length == 5) {
                            zipError = null
                            vm.setZip(zipInput)
                        } else {
                            zipError = "That doesn't look like a ZIP code — 5 digits."
                        }
                    },
                )
            }
            is WeatherState.Loading -> SkeletonList(count = 4)
            is WeatherState.Error -> ErrorState(
                message = s.message,
                // Retry re-fetches for the stored ZIP — it never clears it.
                onRetry = { vm.retry() },
            )
            is WeatherState.Ready -> {
                // Single truth at render (Build 51): hero, hourly
                // "Now" and rain all read the hour containing now,
                // even when this Ready came from an older cache.
                val bundle = s.bundle.reconciledAt(System.currentTimeMillis())
                val current = bundle.current
                val placeLabel = weatherPlaceLabel(s.placeName, s.zip)
                val isStale = s.stale || bundle.hourly.isEmpty()
                // Upcoming hours only (2026-12-01 UI upgrade): the
                // hourly strip, the trend line and the rain outlook all
                // read this list, so a cached hour that already ended
                // never shows as upcoming.
                val upcomingHours = upcomingHourly(bundle.hourly)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Weather for $placeLabel",
                        style = StarBrookType.title,
                        color = StarBrookColors.textPrimary,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // One button system (2026-12-01): the same gold-outline
                    // secondary, content-sized beside the title (the old
                    // OutlinedButton was transparent-container; the system
                    // secondary fills with surface). Same onClick.
                    PortalOutlineButton(
                        text = "Change ZIP",
                        onClick = { vm.clearZip() },
                        fillWidth = false,
                    )
                }
                // R-21: this forecast is the last good one — the refresh
                // failed, so say so instead of passing it off as fresh.
                if (isStale) {
                    Text(
                        text = "Showing the last forecast for $placeLabel while we refresh.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
                // Current conditions hero card (2026-12-01 UI upgrade:
                // the temp is the card — 56sp — with the NWS condition
                // icon beside it and the day's high/low under the
                // condition). NWS hourly periods carry no feels-like
                // value, so the grid shows only stats NWS actually
                // provides — never a placeholder number. "—" means NWS
                // omitted the value. Feels-like renders only if NWS
                // ever provides it (the model carries the field).
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (!current.iconUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = current.iconUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(52.dp),
                                )
                            }
                            Text(
                                text = "${current.temperatureF}°",
                                style = StarBrookType.heroTemp,
                                color = StarBrookColors.textPrimary,
                            )
                            Column(
                                modifier = Modifier.weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = current.condition,
                                    style = StarBrookType.title,
                                    color = StarBrookColors.textPrimary,
                                )
                                Text(
                                    text = placeLabel,
                                    style = StarBrookType.bodySmall,
                                    color = StarBrookColors.textSecondary,
                                )
                                current.feelsLikeF?.let {
                                    Text(
                                        text = "Feels like $it°",
                                        style = StarBrookType.bodySmall,
                                        color = StarBrookColors.textSecondary,
                                    )
                                }
                                Text(
                                    text = "High / Low  ${todayHighLow(bundle)}",
                                    style = StarBrookType.bodySmall,
                                    color = StarBrookColors.textSecondary,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatCell(
                                label = "Wind",
                                value = current.windMph?.let {
                                    "${current.windDirection.orEmpty()} $it mph".trim()
                                } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                            StatCell(
                                label = "Humidity",
                                value = current.humidityPct?.let { "$it%" } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatCell(
                                label = "Rain chance",
                                value = current.precipitationChancePct?.let { "$it%" } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                            StatCell(
                                label = "High / Low",
                                value = todayHighLow(bundle),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                // Expected rain — NWS precipitation chances, next 12 hours.
                SectionHeader(title = "Expected rain")
                Text(
                    text = expectedRainText(upcomingHours, bundle.daily, updating = isStale),
                    style = StarBrookType.bodySmall,
                    color = StarBrookColors.textSecondary,
                )
                // Alerts — a failed alerts fetch must not kill the screen,
                // and no alerts is a real state, not a blank gap. Each
                // alert expands to its full text + expiry; the all-clear
                // is one restrained green dot, never a green banner.
                SectionHeader(title = "Alerts")
                if (bundle.alerts.isNotEmpty()) {
                    for (alert in bundle.alerts) {
                        AlertCard(alert = alert)
                    }
                } else if (bundle.alertsAvailable) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(StarBrookLiveGreen),
                        )
                        Text(
                            text = "No active weather alerts.",
                            style = StarBrookType.bodySmall,
                            color = StarBrookColors.textSecondary,
                        )
                    }
                } else {
                    Text(
                        text = "Couldn't check for weather alerts right now — the forecast above is still live.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                }
                // School closings + local by ZIP (Build 45 parity:
                // same APIs/ZIP as the website, honesty states in
                // the cards themselves).
                ClosingsCard(container) { onOpenClosings() }
                LocalCard(container) { onOpenLocal() }
                // Per-ZIP midday video.
                if (s.videoExists) {
                    val today = LocalDate.now(ZoneId.of("America/Chicago")).toString()
                    val videoUrl = StarBrookApi.MEDIA_BASE +
                        "weather/midday-${s.zip}-$today.mp4"
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Midday video for $placeLabel",
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            // One button system (2026-12-01): the same gold
                            // primary, content-sized in the row. Same onClick,
                            // same "▶ Watch" label.
                            PortalGoldButton(
                                text = "▶ Watch",
                                onClick = {
                                    onPlayVideo(
                                        videoUrl,
                                        "StarBrook Weather Midday — $placeLabel",
                                    )
                                },
                                fillWidth = false,
                            )
                        }
                    }
                } else {
                    // Honest empty state: the midday video posts around
                    // midday — before that there is nothing to play yet,
                    // so the card says so instead of vanishing.
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Midday video for $placeLabel",
                                style = StarBrookType.body,
                                color = StarBrookColors.textPrimary,
                            )
                            Text(
                                text = "Not up yet — the midday video posts around midday. Check back then.",
                                style = StarBrookType.bodySmall,
                                color = StarBrookColors.textSecondary,
                            )
                        }
                    }
                }
                // Hourly (next 12, upcoming only): a horizontal strip —
                // the current hour leads, highlighted gold, with its
                // rain chance on the cell — and a trend line under it
                // so the day's shape reads at a glance. Past hours
                // never show as upcoming (upcomingHours above).
                SectionHeader(title = "Hourly")
                val hours = upcomingHours.take(12)
                if (hours.isEmpty()) {
                    Text(
                        text = "Hourly forecast unavailable right now.",
                        style = StarBrookType.bodySmall,
                        color = StarBrookColors.textSecondary,
                    )
                } else {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(hours) { index, hour ->
                            HourCell(hour = hour, isNow = index == 0)
                        }
                    }
                    HourlyTrendLine(temps = hours.map { it.temperatureF })
                }
                // Daily — day, rain chance, high/low, and a range bar
                // showing where the day sits in the week's spread.
                SectionHeader(title = "7-day forecast")
                val weekMin = bundle.daily.mapNotNull { it.lowF }.minOrNull()
                val weekMax = bundle.daily.mapNotNull { it.highF }.maxOrNull()
                for (day in bundle.daily) {
                    DayRow(day = day, weekMinF = weekMin, weekMaxF = weekMax)
                }
                // Radar — native tiles, play/pause loop.
                SectionHeader(title = "Radar")
                RadarView(
                    repo = container.weatherRepository,
                    frames = s.radarFrames,
                    lat = s.lat,
                    lon = s.lon,
                    radarLoading = s.radarLoading,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
    }
}

@Composable
private fun RadarView(
    repo: WeatherRepository,
    frames: List<RadarFrame>,
    lat: Double,
    lon: Double,
    radarLoading: Boolean = false,
) {
    if (radarLoading) {
        // Cache-first render while the fresh radar is still loading:
        // a loading line, not the "isn't available" state.
        Text(
            text = "Loading radar…",
            style = StarBrookType.bodySmall,
            color = StarBrookColors.textSecondary,
        )
        return
    }
    if (frames.isEmpty()) {
        EmptyState(
            title = "Radar isn't available right now",
            body = "The forecast above is still live — radar comes back on its own.",
        )
        return
    }
    val loopFrames = remember(frames) { frames.takeLast(6) }
    // The loop index is NOT keyed on loopFrames (tap-test #5): every
    // fresh load hands this a new list instance, and keying remember on
    // it reset the index to lastIndex — the timestamp chip jumped
    // backwards on every refresh. The index now survives frame refreshes;
    // a size change only clamps it into range, never restarts the loop.
    var frameIndex by remember { mutableStateOf(loopFrames.lastIndex) }
    var playing by remember { mutableStateOf(false) }
    // Latest frames for the play coroutine, without restarting it: the
    // loop effect below is keyed on `playing` only, so it reads the
    // current list through this holder instead of a stale capture.
    val currentFrames by rememberUpdatedState(loopFrames)
    LaunchedEffect(loopFrames.size) {
        frameIndex = frameIndex.coerceIn(0, (loopFrames.size - 1).coerceAtLeast(0))
    }
    LaunchedEffect(playing) {
        while (playing) {
            delay(700)
            frameIndex = (frameIndex + 1) % currentFrames.size.coerceAtLeast(1)
        }
    }
    // Zoom 7 is the closest RainViewer serves: zoom 8+ returns its
    // "Zoom Level Not Supported" placeholder tile instead of radar
    // (verified live 2026-11-19). Zoom 6 was continental scale, so even
    // real rain rendered as a speck — it is still the "zoom out" step,
    // for seeing the wider picture, and the toggle below switches
    // between the two. No pan: dragging would need a tile-offset
    // layer the 3x3 grid does not have, and a wrong pan would move
    // the marker off the real location.
    var zoom by remember { mutableStateOf(7) }
    val context = LocalContext.current
    val (cx, cy) = tileXY(lat, lon, zoom)
    // Defensive clamp at the use site: the index is only ever clamped on
    // a size change, so a shrink between ticks can never index out of range.
    val frame = loopFrames[frameIndex.coerceIn(loopFrames.indices)]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(StarBrookColors.surface),
        ) {
            Column {
                for (dy in -1..1) {
                    Row {
                        for (dx in -1..1) {
                            // Base map underneath, radar overlay on top.
                            // RainViewer tiles are precipitation-only
                            // transparent PNGs, so without a base map the
                            // box was bare near-black background with a
                            // few faint specks — that was the dark/faint
                            // radar. Overlay at 0.7 opacity, matching the
                            // live website's radar.
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(baseMapTileUrl(zoom, cx + dx, cy + dy))
                                        .addHeader("User-Agent", OSM_TILE_USER_AGENT)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                AsyncImage(
                                    model = repo.radarTileUrl(frame, zoom, cx + dx, cy + dy),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(0.7f),
                                )
                            }
                        }
                    }
                }
            }
            // Location marker: the exact spot, not the grid centre —
            // the marker sits at the location's fractional position
            // inside its tile (a tile is ~250km wide at zoom 7, so
            // "centre of the grid" would be kilometres off). Gold ring
            // + gold dot, on top of the tiles.
            val n = 1 shl zoom
            val xFloat = (lon + 180.0) / 360.0 * n
            val latRad = Math.toRadians(lat)
            val yFloat = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
            val fracX = ((xFloat - cx + 1.0) / 3.0).toFloat()
            val fracY = ((yFloat - cy + 1.0) / 3.0).toFloat()
            Box(
                modifier = Modifier
                    .offset {
                        val half = (28.dp.toPx() / 2).toInt()
                        IntOffset(
                            (fracX * constraints.maxWidth).toInt() - half,
                            (fracY * constraints.maxHeight).toInt() - half,
                        )
                    }
                    .size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .border(2.dp, StarBrookColors.gold, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(StarBrookColors.gold),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Radar · ${formatRadarTime(frame.time)}",
                style = StarBrookType.caption,
                color = StarBrookColors.textSecondary,
            )
            // One button system (2026-12-01): the same gold-outline
            // secondary, content-sized (the old OutlinedButton was
            // transparent-container; the system secondary fills with
            // surface). Same onClick, same label.
            PortalOutlineButton(
                text = if (zoom == 7) "Zoom out" else "Zoom in",
                onClick = { zoom = if (zoom == 7) 6 else 7 },
                fillWidth = false,
            )
            PortalOutlineButton(
                text = if (playing) "❚❚ Pause" else "▶ Play loop",
                onClick = { playing = !playing },
                fillWidth = false,
            )
        }
        Text(
            text = "Map © OpenStreetMap contributors · Radar: RainViewer",
            style = StarBrookType.caption,
            color = StarBrookColors.textSecondary,
        )
    }
}
