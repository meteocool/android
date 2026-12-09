package com.meteocool.ui.map

import com.meteocool.location.MeteocoolLocation
import com.meteocool.weather.RainForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastRefreshTest {
    private val forecast = RainForecast(1_800_000_000L, 300, List(10) { 0.0 }, observed = 3, threshold = 10.0)
    private val loaded = ForecastState.Loaded(forecast, latitude = 48.0, longitude = 11.0, loadedAtMillis = 1_000_000L)

    private fun fix(latitude: Double = 48.0, longitude: Double = 11.0) =
        MeteocoolLocation(latitude, longitude, 500.0, 10f, 10f, 0f, 0f, 0L, 0L)

    @Test
    fun `everything but a loaded forecast is due`() {
        listOf(ForecastState.NoLocation, ForecastState.Loading, ForecastState.Failed).forEach {
            assertTrue(it.toString(), ForecastRefresh.due(it, fix(), 1_000_000L))
        }
    }

    @Test
    fun `a young forecast for the same place is kept`() {
        assertFalse(ForecastRefresh.due(loaded, fix(), 1_000_000L + 60_000))
        assertFalse(ForecastRefresh.due(loaded, fix(latitude = 48.005), 1_000_000L + 60_000))
    }

    @Test
    fun `an old forecast is fetched again`() {
        assertFalse(ForecastRefresh.due(loaded, fix(), 1_000_000L + ForecastRefresh.MAX_AGE_MILLIS - 1))
        assertTrue(ForecastRefresh.due(loaded, fix(), 1_000_000L + ForecastRefresh.MAX_AGE_MILLIS))
    }

    @Test
    fun `a clock that went backwards fetches again`() {
        assertTrue(ForecastRefresh.due(loaded, fix(), 999_999L))
    }

    @Test
    fun `moving a kilometre fetches again`() {
        assertTrue(ForecastRefresh.due(loaded, fix(latitude = 48.01), 1_000_000L + 60_000))
    }

    @Test
    fun `distance is the great circle, about 111 km per degree of latitude`() {
        assertEquals(111_195.0, ForecastRefresh.metresBetween(48.0, 11.0, 49.0, 11.0), 100.0)
        assertEquals(0.0, ForecastRefresh.metresBetween(48.0, 11.0, 48.0, 11.0), 0.0)
    }
}
