package com.meteocool.notifications

import com.meteocool.weather.RainForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertPeakTest {

    /** Steps of five minutes from t=1000 s; the first [observed] are observations. */
    private fun forecast(vararg dbz: Double?, observed: Int = 2) =
        RainForecast(start = 1_000, interval = 300, dbz = dbz.toList(), observed = observed, threshold = 20.0)

    @Test fun `the peak is the strongest echo from now on`() {
        val forecast = forecast(10.0, 55.0, 24.0, 38.0, 12.0)
        assertEquals(55.0, AlertPeak.dbz(forecast, nowSeconds = 1_000 + 300)!!, 0.0)
    }

    @Test fun `echoes already past are not the alert's`() {
        val forecast = forecast(10.0, 55.0, 24.0, 38.0, 12.0)
        assertEquals(38.0, AlertPeak.dbz(forecast, nowSeconds = 1_000 + 3 * 300 + 10)!!, 0.0)
    }

    @Test fun `a clock before the first step starts at the latest observation`() {
        val forecast = forecast(60.0, 15.0, 22.0, 31.0, observed = 2)
        assertEquals(31.0, AlertPeak.dbz(forecast, nowSeconds = 0)!!, 0.0)
    }

    @Test fun `missing steps are skipped, not counted as dry`() {
        val forecast = forecast(null, 15.0, null, 27.5, null)
        assertEquals(27.5, AlertPeak.dbz(forecast, nowSeconds = 1_000 + 300)!!, 0.0)
    }

    @Test fun `a series without a value from now on has no peak`() {
        assertNull(AlertPeak.dbz(forecast(40.0, null, null, null), nowSeconds = 1_000 + 300))
        assertNull(AlertPeak.dbz(forecast(), nowSeconds = 1_000))
    }

    @Test fun `a clock past the series ends on its last step`() {
        val forecast = forecast(10.0, 15.0, 22.0, 18.0)
        assertEquals(18.0, AlertPeak.dbz(forecast, nowSeconds = 1_000_000)!!, 0.0)
    }
}
