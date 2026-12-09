package com.meteocool.ui.map

import com.meteocool.preferences.RadarPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastColoursTest {

    @Test
    fun `an observed step has the colour the page gives its reflectivity`() {
        // dbz2color(20, "classic"): index round((20 + 32.5) * 2) = 105, entry 105 - 57 = 48.
        assertEquals(0xFF67C8DF.toInt(), ForecastColours.bar(20.0, "classic", forecast = false))
        // 42.5 dBZ is index 150, entry 93: the red.
        assertEquals(0xFFFF0000.toInt(), ForecastColours.bar(42.5, "classic", forecast = false))
    }

    @Test
    fun `every reflectivity has its own colour, not one of five`() {
        val colours = (10..50).map { ForecastColours.bar(it.toDouble(), "classic", forecast = false) }
        assertEquals(colours.size, colours.toSet().size)
    }

    @Test
    fun `the colour follows the chosen colour map`() {
        assertEquals(0xFF67C8DF.toInt(), ForecastColours.bar(20.0, "classic", forecast = false))
        assertEquals(RadarPalette.colour(20.0, "nws")?.let { 0xFF000000.toInt() or it }, ForecastColours.bar(20.0, "nws", forecast = false))
        assertEquals(ForecastColours.bar(20.0, "classic", forecast = false), ForecastColours.bar(20.0, "unknown", forecast = false))
    }

    @Test
    fun `a forecast step is drawn fainter, as the page draws it`() {
        assertEquals(0xB867C8DF.toInt(), ForecastColours.bar(20.0, "classic", forecast = true))
    }

    @Test
    fun `dry, missing and non finite steps have no bar`() {
        assertNull(ForecastColours.bar(null, "classic", forecast = false))
        assertNull(ForecastColours.bar(0.0, "classic", forecast = false))
        assertNull(ForecastColours.bar(-3.0, "classic", forecast = false))
        assertNull(ForecastColours.bar(Double.NaN, "classic", forecast = false))
        assertNull(ForecastColours.bar(Double.POSITIVE_INFINITY, "classic", forecast = false))
    }

    @Test
    fun `the legend runs from 5 dBZ to the last colour of the map`() {
        // Classic has 129 entries from index 57: half a dBZ each, from -4 to 60.
        assertEquals(5.0, RadarPalette.LEGEND_FROM_DBZ, 0.0)
        assertEquals(60.0, RadarPalette.legendToDbz("classic"), 0.0)
        assertEquals(RadarPalette.legendToDbz("classic"), RadarPalette.legendToDbz("unknown"), 0.0)
    }
}
