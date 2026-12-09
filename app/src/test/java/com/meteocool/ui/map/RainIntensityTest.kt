package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RainIntensityTest {

    @Test
    fun `reflectivity maps to the five levels at their lower bounds`() {
        assertEquals(
            listOf(null, null, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4),
            listOf(-5.0, 4.9, 5.0, 19.9, 20.0, 29.9, 30.0, 39.9, 40.0, 49.9, 50.0, 70.0).map { RainIntensity.level(it) },
        )
    }

    @Test
    fun `missing and non finite values have no level and no colour`() {
        assertNull(RainIntensity.level(null))
        assertNull(RainIntensity.level(Double.NaN))
        assertNull(RainIntensity.colour(Double.POSITIVE_INFINITY))
        assertNull(RainIntensity.colour(0.0))
    }

    @Test
    fun `colours run from light green to red`() {
        assertEquals(
            listOf(0xffb7e4a6.toInt(), 0xff4bb36b.toInt(), 0xff2a6fc4.toInt(), 0xff7b3fc4.toInt(), 0xffd43c3c.toInt()),
            listOf(10.0, 25.0, 35.0, 45.0, 55.0).map { RainIntensity.colour(it) },
        )
    }

    @Test
    fun `bars grow with reflectivity and stop at full height`() {
        assertEquals(0f, RainIntensity.height(null), 0f)
        assertEquals(0f, RainIntensity.height(-10.0), 0f)
        assertEquals(0.5f, RainIntensity.height(27.5), 0.001f)
        assertEquals(1f, RainIntensity.height(80.0), 0f)
    }

    @Test
    fun `rain rate follows Marshall-Palmer`() {
        assertEquals(1.0, RainIntensity.millimetresPerHour(23.01), 0.01)
        assertEquals(11.5, RainIntensity.millimetresPerHour(40.0), 0.2)
    }
}
