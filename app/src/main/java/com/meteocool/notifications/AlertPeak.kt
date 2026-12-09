package com.meteocool.notifications

import com.meteocool.weather.RainForecast

/**
 * The intensity of an alert whose message carried none: the strongest echo the
 * forecast expects from now on, which is what the alert warned about.
 */
object AlertPeak {

    /**
     * The highest reflectivity from the step [nowSeconds] falls in (never before the latest
     * observation) to the end of [forecast]. Steps without a value are skipped: missing radar
     * says nothing about the rain. Null when no step has one.
     */
    fun dbz(forecast: RainForecast, nowSeconds: Long): Double? {
        if (forecast.interval <= 0 || forecast.dbz.isEmpty()) return null
        val current = ((nowSeconds - forecast.start) / forecast.interval).toInt()
        val from = maxOf(forecast.observed - 1, current, 0).coerceAtMost(forecast.dbz.lastIndex)
        return forecast.dbz.drop(from).filterNotNull().filter { it.isFinite() }.maxOrNull()
    }
}
