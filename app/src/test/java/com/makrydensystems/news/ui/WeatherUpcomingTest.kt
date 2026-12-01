package com.makrydensystems.news.ui

import com.makrydensystems.news.data.model.HourlyPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for the 2026-12-01 weather UI upgrade's pure helpers:
 * [upcomingHourly] (past hours never show as upcoming) and
 * [rangeFractions] (the 7-day range bar). JVM-only: both take explicit
 * inputs, so the tests pin `now` and never depend on the wall clock.
 */
class WeatherUpcomingTest {

    // 2026-12-01 09:10 CST = 15:10 UTC — the morning ChatGPT's
    // screenshot was taken, when the hourly list was said to start
    // at 8 AM.
    private val now = 1_796_137_800_000L

    private fun hour(startTime: String, temp: Int = 50) = HourlyPeriod(
        startTime = startTime,
        temperatureF = temp,
        shortForecast = "Sunny",
        isDaytime = true,
        precipitationChancePct = 0,
    )

    // --- upcomingHourly: the reported case ---

    @Test
    fun pastHourIsDropped() {
        val hours = listOf(
            hour("2026-12-01T08:00:00-06:00", 45),
            hour("2026-12-01T09:00:00-06:00", 48),
            hour("2026-12-01T10:00:00-06:00", 52),
        )
        val upcoming = upcomingHourly(hours, now)
        assertEquals(2, upcoming.size)
        assertEquals("2026-12-01T09:00:00-06:00", upcoming[0].startTime)
        assertEquals("2026-12-01T10:00:00-06:00", upcoming[1].startTime)
    }

    @Test
    fun currentHourCountsAsUpcoming() {
        // The 9 AM hour runs 9:00–10:00; at 9:10 it is still current.
        val hours = listOf(hour("2026-12-01T09:00:00-06:00", 48))
        assertEquals(1, upcomingHourly(hours, now).size)
    }

    @Test
    fun hourThatEndedAnHourAgoIsDropped() {
        // The 7 AM hour ended at 8:00; at 9:10 it is long gone.
        val hours = listOf(hour("2026-12-01T07:00:00-06:00", 44))
        assertEquals(0, upcomingHourly(hours, now).size)
    }

    @Test
    fun unparsableStartTimeIsKeptNeverDropped() {
        val hours = listOf(hour("not-a-date", 50))
        assertEquals(1, upcomingHourly(hours, now).size)
    }

    @Test
    fun emptyListStaysEmpty() {
        assertEquals(0, upcomingHourly(emptyList(), now).size)
    }

    // --- rangeFractions ---

    @Test
    fun rangeFractionsMidWeek() {
        // Week 40–70; a 50–60 day sits at 1/3 to 2/3 of the bar.
        val fractions = rangeFractions(lowF = 50, highF = 60, weekMinF = 40, weekMaxF = 70)
        assertEquals(1f / 3f, fractions!!.first, 0.001f)
        assertEquals(2f / 3f, fractions.second, 0.001f)
    }

    @Test
    fun rangeFractionsColdestAndHottestDaysSpanTheBar() {
        val fractions = rangeFractions(lowF = 40, highF = 70, weekMinF = 40, weekMaxF = 70)
        assertEquals(0f, fractions!!.first, 0.001f)
        assertEquals(1f, fractions.second, 0.001f)
    }

    @Test
    fun rangeFractionsNullWhenAnyInputMissing() {
        assertNull(rangeFractions(lowF = null, highF = 60, weekMinF = 40, weekMaxF = 70))
        assertNull(rangeFractions(lowF = 50, highF = null, weekMinF = 40, weekMaxF = 70))
        assertNull(rangeFractions(lowF = 50, highF = 60, weekMinF = null, weekMaxF = 70))
        assertNull(rangeFractions(lowF = 50, highF = 60, weekMinF = 40, weekMaxF = null))
    }

    @Test
    fun rangeFractionsNullWhenWeekHasNoSpread() {
        assertNull(rangeFractions(lowF = 50, highF = 50, weekMinF = 50, weekMaxF = 50))
    }

    @Test
    fun rangeFractionsNullWhenHighBelowLow() {
        assertNull(rangeFractions(lowF = 60, highF = 50, weekMinF = 40, weekMaxF = 70))
    }
}
