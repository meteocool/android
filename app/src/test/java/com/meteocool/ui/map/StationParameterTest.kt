package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationParameterTest {

    @Test
    fun `every value core offers is known by its setting`() {
        assertEquals(
            listOf("wind", "gusts", "temperature", "precipitation", "humidity", "pressure"),
            StationParameter.entries.map { it.setting },
        )
        StationParameter.entries.forEach { assertEquals(it, StationParameter.named(it.setting)) }
    }

    @Test
    fun `the page's answer gives the value it shows`() {
        assertEquals(StationParameter.GUSTS, StationParameter.fromScriptResult("\"gusts\""))
        assertEquals(StationParameter.PRESSURE, StationParameter.fromScriptResult("\"pressure\""))
    }

    @Test
    fun `an unknown value, no settings API and nonsense give nothing`() {
        assertNull(StationParameter.fromScriptResult("\"visibility\""))
        assertNull(StationParameter.fromScriptResult("null"))
        assertNull(StationParameter.fromScriptResult(null))
        assertNull(StationParameter.fromScriptResult(""))
        assertNull(StationParameter.fromScriptResult("{not json"))
        assertNull(StationParameter.fromScriptResult("true"))
    }

    @Test
    fun `a pick writes the page's own setting`() {
        assertEquals(mapOf("stationParameter" to "temperature"), StationParameter.TEMPERATURE.settings())
    }

    @Test
    fun `the read script asks with core's default`() {
        assertTrue(StationParameter.READ_SCRIPT.contains("s.getString(\"stationParameter\",\"wind\")"))
    }
}
