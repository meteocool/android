package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MapLegendTest {

    @Test
    fun `the unit is pictograms unless the page holds dBZ`() {
        assertEquals(LegendUnit.DBZ, LegendUnit.fromScriptResult("\"dbz\""))
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.fromScriptResult("\"pictogram\""))
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.fromScriptResult("\"knots\""))
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.fromScriptResult("null"))
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.fromScriptResult(null))
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.fromScriptResult("{not json"))
    }

    @Test
    fun `a tap switches between the two and writes the page's setting`() {
        assertEquals(LegendUnit.DBZ, LegendUnit.PICTOGRAM.toggled())
        assertEquals(LegendUnit.PICTOGRAM, LegendUnit.DBZ.toggled())
        assertEquals(mapOf("radarLegendUnit" to "dbz"), LegendUnit.DBZ.settings())
        assertTrue(LegendUnit.READ_SCRIPT.contains("s.getString(\"radarLegendUnit\",\"pictogram\")"))
    }

    @Test
    fun `echo tops and VIL have scales of their own, reflectivity has none`() {
        assertSame(ColumnScale.ECHO_TOP, ColumnScale.of(RadarProduct.ECHOTOP18))
        assertSame(ColumnScale.ECHO_TOP, ColumnScale.of(RadarProduct.ECHOTOP45))
        assertSame(ColumnScale.ECHO_TOP, ColumnScale.of(RadarProduct.ECHOTOP50))
        assertSame(ColumnScale.VIL, ColumnScale.of(RadarProduct.VIL))
        for (product in listOf(RadarProduct.HX, RadarProduct.MERGED, RadarProduct.DMAX, RadarProduct.COLMAX, RadarProduct.CAPPI2KM, RadarProduct.CAPPI8KM, null)) {
            assertNull(ColumnScale.of(product))
        }
    }

    @Test
    fun `the scales run over core's ranges, in core's units`() {
        assertEquals("km", ColumnScale.ECHO_TOP.unit)
        assertEquals(0.0, ColumnScale.ECHO_TOP.min, 0.0)
        assertEquals(16.0, ColumnScale.ECHO_TOP.max, 0.0)
        assertEquals("kg/m²", ColumnScale.VIL.unit)
        assertEquals(0.5, ColumnScale.VIL.min, 0.0)
        assertEquals(70.0, ColumnScale.VIL.max, 0.0)
    }

    @Test
    fun `the bar's colours are the stops', mixed between them`() {
        val top = ColumnScale.ECHO_TOP
        assertEquals(0x80414487.toInt(), top.colourAlong(0.0))
        assertEquals(0xFFFDE725.toInt(), top.colourAlong(1.0))
        // 4 km is the third of nine stops.
        assertEquals(0xFF2A788E.toInt(), top.colourAlong(2.0 / 8))
        // Halfway between the first two: alpha 128 to 255, each channel halfway.
        val half = top.colourAlong(0.5 / 8)
        assertEquals(192, half ushr 24)
        assertEquals((0x41 + 0x35 + 1) / 2, (half ushr 16) and 0xff)
    }
}
