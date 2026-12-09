package com.meteocool.ui.map

import com.meteocool.ui.map.ForecastSummary.Duration
import com.meteocool.ui.map.ForecastSummary.Headline
import com.meteocool.weather.RainForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastSummaryTest {
    private val start = 1_800_000_000L

    /** Thirty five-minute frames; the newest observation is frame 6, 2 minutes before [now]. */
    private val now = start + 1920
    private val dry = RainForecast(start, 300, List(30) { 0.0 }, observed = 7, threshold = 10.0)

    private fun withRain(vararg rain: Pair<Int, Double>) = dry.copy(
        dbz = dry.dbz.mapIndexed { index, value -> rain.toMap()[index] ?: value },
    )

    @Test
    fun `rain on its way is announced with its level, the wait, how long it lasts and its peak`() {
        val summary = ForecastSummary.of(withRain(10 to 25.0, 11 to 35.0, 12 to 25.0), now)

        assertEquals(Headline.StartsIn(RainIntensity.HEAVY, 18), summary.headline)
        assertEquals(Duration.Lasts(15), summary.duration)
        assertEquals(RainIntensity.millimetresPerHour(35.0), summary.peakMmPerHour!!, 0.0001)
    }

    @Test
    fun `rain that is falling says when it ends and takes its level from the strongest frame`() {
        val summary = ForecastSummary.of(withRain(4 to 25.0, 5 to 25.0, 6 to 25.0, 7 to 45.0, 8 to 25.0), now)

        assertEquals(Headline.RainingNow(RainIntensity.VERY_HEAVY), summary.headline)
        assertEquals(Duration.EndsIn(13), summary.duration)
        assertEquals(RainIntensity.millimetresPerHour(45.0), summary.peakMmPerHour!!, 0.0001)
    }

    @Test
    fun `rain with no end in the forecast is said to go on`() {
        val summary = ForecastSummary.of(withRain(*(6..29).map { it to 25.0 }.toTypedArray()), now)

        assertEquals(Headline.RainingNow(RainIntensity.RAIN), summary.headline)
        assertEquals(Duration.BeyondForecast, summary.duration)
    }

    @Test
    fun `a dry forecast says it is dry through its last frame and has no duration or peak`() {
        val summary = ForecastSummary.of(dry, now)

        assertEquals(Headline.Dry(dry.at(29)), summary.headline)
        assertNull(summary.duration)
        assertNull(summary.peakMmPerHour)
    }

    @Test
    fun `a forecast that is not fresh is unavailable, and still draws its bars`() {
        val summary = ForecastSummary.of(dry.copy(observed = 0), now)

        assertEquals(Headline.Unavailable, summary.headline)
        assertNull(summary.duration)
        assertEquals(29, summary.bars.size)
    }

    @Test
    fun `the chart opens half an hour back and runs to the last frame`() {
        val summary = ForecastSummary.of(dry, now)

        assertEquals((1..29).map { start + it * 300L }, summary.steps)
        assertEquals(start + 1800, summary.steps[summary.liveIndex!!])
        assertEquals(((now - summary.steps[0]) / 300.0 + 0.5).toFloat() / 29, summary.nowPosition, 0.0001f)
        assertEquals(0.5f / 29, summary.position(summary.steps[0]), 0.0001f)
    }

    @Test
    fun `without a forecast the player steps from half an hour back to two hours ahead of the newest observation`() {
        val frames = RadarFrames.around(start)

        assertEquals(start - 1800, frames.steps.first())
        assertEquals(start + 7200, frames.steps.last())
        assertEquals(start, frames.steps[frames.liveIndex])
        assertEquals(31, frames.steps.size)
    }

    @Test
    fun `labels fall every half hour from now`() {
        val summary = ForecastSummary.of(dry, now)

        assertEquals(listOf(0, 30, 60, 90), summary.labels.map { it.minutes })
        assertEquals(summary.nowPosition, summary.labels.first().position, 0.0001f)
    }
}
