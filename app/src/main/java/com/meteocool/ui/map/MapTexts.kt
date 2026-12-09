package com.meteocool.ui.map

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import com.meteocool.R
import com.meteocool.ui.map.ForecastSummary.Duration
import com.meteocool.ui.map.ForecastSummary.Headline
import com.meteocool.ui.map.RadarClock.Age
import com.meteocool.ui.map.RadarClock.Kind
import java.util.Date

/**
 * The words of the forecast sheet and the radar chip, put to what
 * [ForecastSummary] and [RadarClock] decided. They take string lookup and the
 * clock as functions, so what is said can be tested without resources.
 */
class MapTexts(
    private val string: (id: Int, args: List<Any>) -> String,
    private val clockTime: (seconds: Long) -> String,
    private val dateTime: (seconds: Long) -> String = clockTime,
) {
    constructor(context: Context) : this(
        string = { id, args -> context.getString(id, *args.toTypedArray()) },
        clockTime = { seconds -> DateFormat.getTimeFormat(context).format(Date(seconds * 1000)) },
        dateTime = { seconds -> DateUtils.formatDateTime(context, seconds * 1000, ARCHIVE_DATE_TIME) },
    )

    fun headline(headline: Headline): String = when (headline) {
        is Headline.StartsIn -> string(R.string.forecast_starts_in, listOf(level(headline.level), duration(headline.minutes)))
        is Headline.RainingNow -> string(R.string.forecast_raining_now, listOf(level(headline.level)))
        is Headline.Dry -> string(R.string.rain_dry_through, listOf(clockTime(headline.throughSeconds)))
        Headline.Unavailable -> string(R.string.rain_unavailable, emptyList())
    }

    /** Place, how long the rain lasts and how hard it gets, as one line. [summary] is null while there is no forecast. */
    fun subLine(summary: ForecastSummary?, place: String?): String {
        val parts = listOfNotNull(
            place ?: string(R.string.forecast_your_location, emptyList()),
            when (val duration = summary?.duration) {
                is Duration.Lasts -> string(R.string.forecast_lasts, listOf(duration(duration.minutes)))
                is Duration.EndsIn -> string(R.string.forecast_ends_in, listOf(duration(duration.minutes)))
                Duration.BeyondForecast -> string(R.string.forecast_beyond, emptyList())
                null -> null
            },
            summary?.peakMmPerHour?.let { string(R.string.forecast_peak, listOf(it)) },
        )
        return parts.joinToString(SEPARATOR)
    }

    fun noLocation(): String = string(R.string.forecast_no_location, emptyList())

    fun checking(): String = string(R.string.rain_checking, emptyList())

    fun unavailable(): String = string(R.string.rain_unavailable, emptyList())

    /** A tick under the chart: "Now", "+30 min", "−30 min", "+1 h". */
    fun label(minutes: Int): String = when {
        minutes == 0 -> string(R.string.forecast_now, emptyList())
        minutes > 0 -> "+" + duration(minutes)
        else -> MINUS + duration(-minutes)
    }

    fun chip(chip: RadarClock.Chip): String {
        val args = listOf(clockTime(chip.time), age(chip.age))
        return when (chip.kind) {
            Kind.LIVE, Kind.PAST -> string(R.string.radar_chip, args)
            Kind.OUTDATED -> string(R.string.radar_chip_outdated, args)
            Kind.FORECAST -> string(R.string.radar_chip_forecast, args)
        }
    }

    /** The sheet's headline in the archive: the moment the reader picked, with its day. */
    fun archiveHeadline(anchor: Long): String = string(R.string.archive_headline, listOf(dateTime(anchor)))

    /** The line under it: the stretch of the archive the player steps through. */
    fun archiveSpan(start: Long, end: Long): String = string(R.string.archive_span, listOf(clockTime(start), clockTime(end)))

    /** An archive frame, for the chip and the scrubber: a day and a time, as "3 d ago" says less. */
    fun archiveFrame(step: Long): String = string(R.string.radar_chip_archive, listOf(dateTime(step)))

    /** A frame's clock time, as the needle on the chart shows it. */
    fun clock(seconds: Long): String = clockTime(seconds)

    /**
     * The frame at [step] as the chip names it, for screen readers on the scrubber: radar as it was, now or the
     * nowcast, measured against the [newest] observation (the frame itself when that is not known yet).
     */
    fun frame(step: Long, newest: Long?, now: Long): String = chip(RadarClock.chip(newest ?: step, step, now))

    private fun level(level: Int): String = string(LEVELS[level], emptyList())

    private fun duration(minutes: Int): String = when {
        minutes < 60 -> string(R.string.forecast_minutes, listOf(minutes))
        minutes % 60 == 0 -> string(R.string.forecast_hours, listOf(minutes / 60))
        else -> string(R.string.forecast_hours_minutes, listOf(minutes / 60, minutes % 60))
    }

    private fun age(age: Age): String = when (age) {
        Age.JustNow -> string(R.string.radar_age_now, emptyList())
        is Age.MinutesAgo -> string(R.string.radar_age_minutes, listOf(age.minutes))
        is Age.HoursAgo -> string(R.string.radar_age_hours, listOf(age.hours))
        is Age.InMinutes -> string(R.string.radar_age_in, listOf(age.minutes))
    }

    private companion object {
        const val SEPARATOR = " · "
        const val MINUS = "−"
        const val ARCHIVE_DATE_TIME = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_SHOW_TIME

        /** In the order of [RainIntensity]'s levels. */
        val LEVELS = intArrayOf(
            R.string.forecast_level_light,
            R.string.forecast_level_rain,
            R.string.forecast_level_heavy,
            R.string.forecast_level_very_heavy,
            R.string.forecast_level_extreme,
        )
    }
}
