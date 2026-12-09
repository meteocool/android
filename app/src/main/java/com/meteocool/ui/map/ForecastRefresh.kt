package com.meteocool.ui.map

import com.meteocool.location.MeteocoolLocation
import com.meteocool.weather.RainForecast
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What the forecast sheet has to show, apart from the words. */
sealed interface ForecastState {
    /** Location is off: there is no place to forecast for. */
    data object NoLocation : ForecastState

    /** Location is on and the first fix or the first answer is still to come. */
    data object Loading : ForecastState

    /** The forecast could not be had, and there is no older one to keep showing. */
    data object Failed : ForecastState

    data class Loaded(val forecast: RainForecast, val latitude: Double, val longitude: Double, val loadedAtMillis: Long) : ForecastState
}

/**
 * When the forecast is fetched again: for a place that is not the one it was
 * fetched for, and as the minutes pass. Fixes arrive every few seconds while
 * the map is open, and a new frame comes every five minutes, so neither
 * deserves a request each.
 */
object ForecastRefresh {

    /** Far enough that the rain at the new place can differ from the old. */
    const val MOVED_METRES = 1_000.0

    /** The radar publishes every five minutes; asking a little less often loses nothing. */
    const val MAX_AGE_MILLIS = 5 * 60_000L

    fun due(current: ForecastState, fix: MeteocoolLocation, nowMillis: Long): Boolean {
        if (current !is ForecastState.Loaded) return true
        if (nowMillis - current.loadedAtMillis >= MAX_AGE_MILLIS || nowMillis < current.loadedAtMillis) return true
        return metresBetween(current.latitude, current.longitude, fix.latitude, fix.longitude) >= MOVED_METRES
    }

    /** Where and when a place's name was asked for, or found. */
    data class PlaceLookup(val latitude: Double, val longitude: Double, val atMillis: Long)

    /**
     * Whether the place's name is to be asked for: not while the one found is for here, and not again
     * for a place that was tried and gave none, until the reader has moved on or as long has passed as
     * for the forecast. The geocoder is a network call to whatever backend the device uses.
     */
    fun placeLookupDue(found: PlaceLookup?, tried: PlaceLookup?, fix: MeteocoolLocation, nowMillis: Long): Boolean {
        if (found != null && movedFrom(found, fix) < MOVED_METRES) return false
        if (tried != null && nowMillis - tried.atMillis in 0 until MAX_AGE_MILLIS && movedFrom(tried, fix) < MOVED_METRES) return false
        return true
    }

    private fun movedFrom(lookup: PlaceLookup, fix: MeteocoolLocation) =
        metresBetween(lookup.latitude, lookup.longitude, fix.latitude, fix.longitude)

    /** Great-circle distance, by the haversine formula. */
    fun metresBetween(latA: Double, lonA: Double, latB: Double, lonB: Double): Double {
        val dLat = Math.toRadians(latB - latA)
        val dLon = Math.toRadians(lonB - lonA)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(latA)) * cos(Math.toRadians(latB)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METRES * asin(sqrt(h))
    }

    private const val EARTH_RADIUS_METRES = 6_371_000.0
}
