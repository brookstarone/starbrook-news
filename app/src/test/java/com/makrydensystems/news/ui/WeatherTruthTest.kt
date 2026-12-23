package com.makrydensystems.news.ui

import com.makrydensystems.news.data.ExtractResult
import com.makrydensystems.news.data.model.CurrentConditions
import com.makrydensystems.news.data.model.DailyForecast
import com.makrydensystems.news.data.model.HourlyPeriod
import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.data.model.WeatherBundle
import com.makrydensystems.news.data.model.reconciledAt
import com.makrydensystems.news.data.model.weatherPlaceLabel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Build 51: weather single truth (stale 43 hero vs hourly lead, rain
 * unavailable, ZIP visible) and reader article-URL/stored-body gates.
 */
class WeatherTruthTest {

    // 2026-12-01 09:10 CST.
    private val now = 1_796_137_800_000L

    private fun hour(start: String, temp: Int, pop: Int?) = HourlyPeriod(
        startTime = start, temperatureF = temp, shortForecast = "Cloudy",
        isDaytime = true, precipitationChancePct = pop,
    )

    private fun bundle() = WeatherBundle(
        current = CurrentConditions(
            temperatureF = 43, feelsLikeF = null, condition = "Sunny",
            shortForecast = "Sunny", windMph = 5, windDirection = "N",
            humidityPct = 40, iconUrl = null, precipitationChancePct = null,
            periodStartTime = "2026-12-01T07:00:00-06:00",
        ),
        hourly = listOf(
            hour("2026-12-01T07:00:00-06:00", 43, 0),
            hour("2026-12-01T08:00:00-06:00", 45, 10),
            hour("2026-12-01T09:00:00-06:00", 48, 30),
            hour("2026-12-01T10:00:00-06:00", 52, 20),
        ),
        daily = listOf(
            DailyForecast("2026-11-30", 50, 38, "Sunny", null, 0),
            DailyForecast("2026-12-01", 55, 40, "Cloudy", null, 30),
        ),
        alerts = emptyList(), alertsAvailable = true,
    )

    @Test
    fun heroMatchesHourlyNowAfterCacheAges() {
        val reconciled = bundle().reconciledAt(now)
        // 7 AM 43 is gone; hero = 9 AM hour = hourly lead.
        assertEquals(48, reconciled.current.temperatureF)
        assertEquals(reconciled.hourly.first().temperatureF, reconciled.current.temperatureF)
        assertEquals(30, reconciled.current.precipitationChancePct)
        assertEquals("2026-12-01T09:00:00-06:00", reconciled.current.periodStartTime)
        assertEquals(listOf("2026-12-01"), reconciled.daily.map { it.date })
    }

    @Test
    fun allHoursEndedLeavesEmptyHourlyForStaleLabel() {
        val later = now + 26L * 60 * 60 * 1000
        val reconciled = bundle().reconciledAt(later)
        assertEquals(emptyList<HourlyPeriod>(), reconciled.hourly)
        assertEquals(
            "Rain outlook updating…",
            expectedRainText(reconciled.hourly, emptyList(), updating = true),
        )
    }

    @Test
    fun rainFallsBackToDailyWhenHourlyPopMissing() {
        val hours = listOf(hour("2026-12-01T09:00:00-06:00", 48, null))
        assertEquals(
            "Chance of rain today: 30%.",
            expectedRainText(hours, bundle().daily),
        )
        assertEquals(
            "Rain outlook unavailable right now.",
            expectedRainText(hours, emptyList()),
        )
    }

    @Test
    fun zipNeverRendersAsPlace() {
        assertEquals("your area", weatherPlaceLabel("10001", "10001"))
        assertEquals("your area", weatherPlaceLabel("", "10001"))
        assertEquals("your area", weatherPlaceLabel(null, null))
        assertEquals("Oklahoma City, OK", weatherPlaceLabel("Oklahoma City, OK", "10001"))
    }

    // --- Reader gates ---

    private fun story(body: String?, excerpt: String?, link: String) = Story(
        title = "T", source = "NPR", excerpt = excerpt, link = link,
        published = 0L, section = "national", image = null, body = body,
    )

    @Test
    fun excerptLengthStoredBodyDoesNotBlockExtraction() {
        val excerpt = "A short summary of the story for the card."
        assertNull(storedBodyParagraphs(story(excerpt, excerpt, "https://npr.org/x")))
        val full = (1..6).joinToString("\n\n") {
            "Paragraph $it of the real full text, long enough to be a story body on its own."
        }
        assertEquals(6, storedBodyParagraphs(story(full, excerpt, "https://npr.org/x"))!!.size)
    }

    @Test
    fun articleUrlFallsBackToStoryLinkButNeverReadLink() {
        assertEquals(
            "https://www.npr.org/2026/story",
            articleUrlForStory(null, "https://www.npr.org/2026/story"),
        )
        assertEquals(
            "https://www.cbsnews.com/news/x/",
            articleUrlForStory("https://www.cbsnews.com/news/x/", "https://www.npr.org/y"),
        )
        assertNull(articleUrlForStory(null, "https://makrydensystems.com/news/read?original=abc"))
        assertNull(articleUrlForStory(null, null))
    }

    @Test
    fun stubExtractionIsUnavailableNotReady() = runBlocking {
        val body = bodyForUrlStory(null) { ExtractResult.Ok("Too short.") }
        assertEquals(BodyState.Unavailable, body)
    }
}
