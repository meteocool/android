package com.meteocool.ui.map

import com.meteocool.R
import com.meteocool.ui.map.ForecastSummary.Duration
import com.meteocool.ui.map.ForecastSummary.Headline
import com.meteocool.ui.map.RadarClock.Age
import com.meteocool.ui.map.RadarClock.Chip
import com.meteocool.ui.map.RadarClock.Kind
import com.meteocool.weather.RainForecast
import org.junit.Assert.assertEquals
import org.junit.Test

class MapTextsTest {
    /** Says which string was asked for and with what, so the tests read without resources. */
    private val texts = MapTexts(
        string = { id, args -> if (args.isEmpty()) "#$id" else "#$id(${args.joinToString()})" },
        clockTime = { seconds -> "t$seconds" },
        dateTime = { seconds -> "d$seconds" },
    )

    private fun s(id: Int, vararg args: Any) = if (args.isEmpty()) "#$id" else "#$id(${args.joinToString()})"

    @Test
    fun `rain on its way is a level and a wait`() {
        assertEquals(
            s(R.string.forecast_starts_in, s(R.string.forecast_level_light), s(R.string.forecast_minutes, 25)),
            texts.headline(Headline.StartsIn(RainIntensity.LIGHT, 25)),
        )
    }

    @Test
    fun `a wait of more than an hour is in hours and minutes`() {
        assertEquals(
            s(R.string.forecast_starts_in, s(R.string.forecast_level_extreme), s(R.string.forecast_hours_minutes, 1, 5)),
            texts.headline(Headline.StartsIn(RainIntensity.EXTREME, 65)),
        )
        assertEquals(
            s(R.string.forecast_starts_in, s(R.string.forecast_level_rain), s(R.string.forecast_hours, 2)),
            texts.headline(Headline.StartsIn(RainIntensity.RAIN, 120)),
        )
    }

    @Test
    fun `rain that is falling, a dry forecast and a missing one each have their line`() {
        assertEquals(
            s(R.string.forecast_raining_now, s(R.string.forecast_level_heavy)),
            texts.headline(Headline.RainingNow(RainIntensity.HEAVY)),
        )
        assertEquals(s(R.string.rain_dry_through, "t1800000000"), texts.headline(Headline.Dry(1_800_000_000L)))
        assertEquals(s(R.string.rain_unavailable), texts.headline(Headline.Unavailable))
    }

    @Test
    fun `the sub line is place, duration and peak`() {
        val summary = ForecastSummary.of(forecastWithRain(), NOW)

        assertEquals(
            listOf(
                "Munich",
                s(R.string.forecast_lasts, s(R.string.forecast_minutes, 15)),
                s(R.string.forecast_peak, RainIntensity.millimetresPerHour(35.0)),
            ).joinToString(" · "),
            texts.subLine(summary, "Munich"),
        )
    }

    @Test
    fun `without a place the sub line says your location, and without a forecast it says nothing more`() {
        assertEquals(s(R.string.forecast_your_location), texts.subLine(null, null))
        assertEquals("Munich", texts.subLine(null, "Munich"))
    }

    @Test
    fun `rain that goes on says so, and one that is falling says when it ends`() {
        val summary = ForecastSummary.of(forecastWithRain(), NOW)

        assertEquals(
            listOf("x", s(R.string.forecast_beyond)).joinToString(" · "),
            texts.subLine(summary.copy(duration = Duration.BeyondForecast, peakMmPerHour = null), "x"),
        )
        assertEquals(
            listOf("x", s(R.string.forecast_ends_in, s(R.string.forecast_minutes, 7))).joinToString(" · "),
            texts.subLine(summary.copy(duration = Duration.EndsIn(7), peakMmPerHour = null), "x"),
        )
    }

    @Test
    fun `chart ticks are now, plus and minus`() {
        assertEquals(s(R.string.forecast_now), texts.label(0))
        assertEquals("+" + s(R.string.forecast_minutes, 30), texts.label(30))
        assertEquals("+" + s(R.string.forecast_hours, 1), texts.label(60))
        assertEquals("−" + s(R.string.forecast_minutes, 30), texts.label(-30))
    }

    @Test
    fun `the chip names the radar's time and age`() {
        val time = "t1800000000"
        assertEquals(
            s(R.string.radar_chip, time, s(R.string.radar_age_minutes, 2)),
            texts.chip(Chip(1_800_000_000L, Age.MinutesAgo(2), Kind.LIVE)),
        )
        assertEquals(s(R.string.radar_chip, time, s(R.string.radar_age_now)), texts.chip(Chip(1_800_000_000L, Age.JustNow, Kind.PAST)))
    }

    @Test
    fun `an outdated radar says so, and a frame ahead is the forecast`() {
        val time = "t1800000000"
        assertEquals(
            s(R.string.radar_chip_outdated, time, s(R.string.radar_age_hours, 2)),
            texts.chip(Chip(1_800_000_000L, Age.HoursAgo(2), Kind.OUTDATED)),
        )
        assertEquals(
            s(R.string.radar_chip_forecast, time, s(R.string.radar_age_in, 30)),
            texts.chip(Chip(1_800_000_000L, Age.InMinutes(30), Kind.FORECAST)),
        )
    }

    private fun forecastWithRain(): RainForecast {
        val start = NOW - 1920
        return RainForecast(
            start, 300, List(30) { if (it in 10..12) listOf(25.0, 35.0, 25.0)[it - 10] else 0.0 }, observed = 7, threshold = 10.0,
        )
    }

    private companion object {
        const val NOW = 1_800_001_920L
    }

    @Test
    fun `the scrubber names its frame as the chip would`() {
        val newest = 1_800_000_000L
        val now = newest + 120

        assertEquals("t${newest + 900}", texts.clock(newest + 900))
        assertEquals(
            s(R.string.radar_chip_forecast, "t${newest + 900}", s(R.string.radar_age_in, 13)),
            texts.frame(newest + 900, newest, now),
        )
        assertEquals(s(R.string.radar_chip, "t$newest", s(R.string.radar_age_minutes, 2)), texts.frame(newest, newest, now))
        assertEquals(
            s(R.string.radar_chip, "t${newest - 600}", s(R.string.radar_age_minutes, 12)),
            texts.frame(newest - 600, null, now),
        )
    }

    @Test
    fun `the archive names its moment with the day, and its span in clock times`() {
        assertEquals(s(R.string.archive_headline, "d1000"), texts.archiveHeadline(1000))
        assertEquals(s(R.string.archive_span, "t100", "t200"), texts.archiveSpan(100, 200))
        assertEquals(s(R.string.radar_chip_archive, "d500"), texts.archiveFrame(500))
    }
}
