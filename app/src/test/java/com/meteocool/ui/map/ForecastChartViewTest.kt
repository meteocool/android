package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class ForecastChartViewTest {
    @Test
    fun `a drag picks the bar under the finger, the ends and beyond included`() {
        assertEquals(0, ForecastChartView.barAt(0f, 300, 10))
        assertEquals(0, ForecastChartView.barAt(29.9f, 300, 10))
        assertEquals(1, ForecastChartView.barAt(30f, 300, 10))
        assertEquals(9, ForecastChartView.barAt(300f, 300, 10))
        assertEquals(0, ForecastChartView.barAt(-40f, 300, 10))
        assertEquals(9, ForecastChartView.barAt(999f, 300, 10))
    }
}
