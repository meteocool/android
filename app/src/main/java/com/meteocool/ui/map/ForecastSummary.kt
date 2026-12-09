package com.meteocool.ui.map

import com.meteocool.weather.RainForecast

/**
 * What the forecast sheet shows for a [RainForecast], as data. The words are
 * put to it by [ForecastSheet], which has the resources; everything that
 * decides what is said lives here, where it can be tested.
 *
 * The headline comes from [RainForecast.phase], so the sheet says what the
 * rain alerts say: it follows the reader's alert threshold, while the chart
 * draws every frame down to light drizzle.
 */
data class ForecastSummary(
    val headline: Headline,
    val duration: Duration?,
    /** The strongest rate of the rain the headline is about, in mm/h. */
    val peakMmPerHour: Double?,
    /** One bar per radar frame, oldest first: the look-back, now and the nowcast. */
    val bars: List<Bar>,
    /** The bar of the newest observation, which is what the map shows while it is live. */
    val liveIndex: Int?,
    /** Where now falls along the chart, 0 to 1. */
    val nowPosition: Float,
    val labels: List<Label>,
) {
    /** What the sheet's title says; a level is one of [RainIntensity]'s. */
    sealed interface Headline {
        data class StartsIn(val level: Int, val minutes: Int) : Headline
        data class RainingNow(val level: Int) : Headline
        data class Dry(val throughSeconds: Long) : Headline
        data object Unavailable : Headline
    }

    sealed interface Duration {
        /** Rain still to come lasts this long. */
        data class Lasts(val minutes: Int) : Duration

        /** Rain that is falling ends in this long. */
        data class EndsIn(val minutes: Int) : Duration

        /** No end inside the forecast. */
        data object BeyondForecast : Duration
    }

    data class Bar(val time: Long, val dbz: Double?)

    /** A tick under the chart: [minutes] from now, drawn at [position]. */
    data class Label(val minutes: Int, val position: Float)

    /** The frame times, which are what the player steps through. */
    val steps: List<Long> get() = bars.map { it.time }

    /** Where [time] falls along the chart: the middle of its bar, 0 to 1. */
    fun position(time: Long): Float = positionOf(bars, time)

    companion object {
        /** How much of the past the chart opens with, as the mockup: -30 min. */
        const val LOOK_BACK_SECONDS = 30 * 60L

        private const val LABEL_EVERY_MINUTES = 30

        fun of(forecast: RainForecast, nowSeconds: Long): ForecastSummary {
            val last = forecast.dbz.lastIndex
            val interval = forecast.interval.toLong()
            val first = ceilDiv(nowSeconds - LOOK_BACK_SECONDS - forecast.start, interval).toInt().coerceIn(0, last)
            val bars = (first..last).map { Bar(forecast.at(it), forecast.dbz[it]) }
            val live = (forecast.observed - 1 - first).takeIf { it in bars.indices }
            val phase = forecast.phase(nowSeconds)
            val episode = episode(phase, nowSeconds, forecast.interval)
            val peak = bars.filter { it.time >= episode.first && it.time < episode.last }
                .mapNotNull { it.dbz?.takeIf(Double::isFinite) }.maxOrNull()
            return ForecastSummary(
                headline = headline(phase, peak, nowSeconds, forecast.at(last)),
                duration = duration(phase, nowSeconds),
                peakMmPerHour = peak?.let(RainIntensity::millimetresPerHour)?.takeIf { RainIntensity.level(peak) != null },
                bars = bars,
                liveIndex = live,
                nowPosition = positionOf(bars, nowSeconds),
                labels = labels(bars, nowSeconds),
            )
        }

        /** The span the headline is about, [first, last): the rain falling now or the rain on its way. */
        private fun episode(phase: RainForecast.Phase, now: Long, interval: Int): LongRange = when (phase) {
            is RainForecast.Phase.Raining -> (now - interval)..(phase.end ?: Long.MAX_VALUE)
            is RainForecast.Phase.Approaching -> phase.arrival..(phase.end ?: Long.MAX_VALUE)
            else -> 0L..0L
        }

        private fun headline(phase: RainForecast.Phase, peak: Double?, now: Long, forecastEnd: Long): Headline {
            val level = RainIntensity.level(peak) ?: RainIntensity.LIGHT
            return when (phase) {
                is RainForecast.Phase.Raining -> Headline.RainingNow(level)
                is RainForecast.Phase.Approaching -> {
                    val minutes = roundedMinutes(phase.arrival - now)
                    if (minutes <= 0) Headline.RainingNow(level) else Headline.StartsIn(level, minutes)
                }
                RainForecast.Phase.Dry -> Headline.Dry(forecastEnd)
                RainForecast.Phase.Unavailable -> Headline.Unavailable
            }
        }

        private fun duration(phase: RainForecast.Phase, now: Long): Duration? = when (phase) {
            is RainForecast.Phase.Raining ->
                phase.end?.let { Duration.EndsIn(roundedMinutes(it - now).coerceAtLeast(1)) } ?: Duration.BeyondForecast
            is RainForecast.Phase.Approaching ->
                phase.end?.let { Duration.Lasts(roundedMinutes(it - phase.arrival).coerceAtLeast(1)) } ?: Duration.BeyondForecast
            else -> null
        }

        private fun ceilDiv(a: Long, b: Long): Long = -Math.floorDiv(-a, b)

        private fun roundedMinutes(seconds: Long): Int = ((seconds + 30).floorDiv(60L)).toInt()

        private fun positionOf(bars: List<Bar>, time: Long): Float {
            if (bars.size < 2) return 0f
            val interval = (bars[1].time - bars[0].time).toDouble()
            return (((time - bars[0].time) / interval + 0.5) / bars.size).coerceIn(0.0, 1.0).toFloat()
        }

        /** A tick every half hour from now, backwards and forwards, as far as the chart reaches. */
        private fun labels(bars: List<Bar>, now: Long): List<Label> {
            if (bars.size < 2) return emptyList()
            val step = LABEL_EVERY_MINUTES * 60L
            val from = ceilDiv(bars.first().time - now, step)
            val to = Math.floorDiv(bars.last().time - now, step)
            return (from..to).map { Label((it * LABEL_EVERY_MINUTES).toInt(), positionOf(bars, now + it * step)) }
        }
    }
}

/**
 * The frames the player steps through when there is no forecast to take them
 * from (location off, or the forecast not loaded): the look-back and the
 * nowcast's usual two hours, on the radar's five-minute grid from the newest
 * observation. A frame the page does not have is ignored by `setSource`, so
 * a horizon shorter than assumed only makes the loop end sooner.
 */
data class RadarFrames(val steps: List<Long>, val liveIndex: Int) {
    companion object {
        private const val INTERVAL_SECONDS = 300L
        private const val AHEAD_SECONDS = 2 * 60 * 60L

        /**
         * The step the map is live on, among a forecast's [steps]: the forecast's own newest observation,
         * or the page's [newestObservation] where that is newer, as the forecast can lag a frame behind
         * it. One that falls beyond the steps is no step of them.
         */
        fun liveIndex(steps: List<Long>, forecastLive: Int?, newestObservation: Long?): Int? {
            val page = newestObservation?.let { newest ->
                steps.indexOfLast { it <= newest }.takeIf { it >= 0 && newest - steps[it] < INTERVAL_SECONDS }
            }
            return listOfNotNull(forecastLive, page).maxOrNull()
        }

        fun around(newestObservation: Long): RadarFrames {
            val back = (ForecastSummary.LOOK_BACK_SECONDS / INTERVAL_SECONDS).toInt()
            val ahead = (AHEAD_SECONDS / INTERVAL_SECONDS).toInt()
            return RadarFrames((-back..ahead).map { newestObservation + it * INTERVAL_SECONDS }, liveIndex = back)
        }
    }
}
