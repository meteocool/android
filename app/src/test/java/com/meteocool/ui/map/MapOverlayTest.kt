package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapOverlayTest {

    @Test
    fun `the page's answer gives each overlay's state`() {
        val states = MapOverlay.fromScriptResult(
            """{"layerCells":true,"layerMesocyclones":false,"layerLightning":false,"layerStations":true,"layerMotion":true}""",
        )
        assertEquals(
            mapOf(
                MapOverlay.STORMS to true,
                MapOverlay.MESOCYCLONES to false,
                MapOverlay.LIGHTNING to false,
                MapOverlay.STATIONS to true,
                MapOverlay.MOTION to true,
            ),
            states,
        )
    }

    @Test
    fun `an overlay the page did not answer for is left out`() {
        val states = MapOverlay.fromScriptResult("""{"layerCells":false,"layerLightning":null,"layerStations":"true"}""")
        assertEquals(mapOf(MapOverlay.STORMS to false), states)
    }

    @Test
    fun `no settings API, no answer and nonsense give nothing`() {
        assertTrue(MapOverlay.fromScriptResult("null").isEmpty())
        assertTrue(MapOverlay.fromScriptResult(null).isEmpty())
        assertTrue(MapOverlay.fromScriptResult("").isEmpty())
        assertTrue(MapOverlay.fromScriptResult("[true]").isEmpty())
        assertTrue(MapOverlay.fromScriptResult("{not json").isEmpty())
    }

    @Test
    fun `the read script asks for every overlay's setting`() {
        MapOverlay.entries.forEach { assertTrue(MapOverlay.READ_SCRIPT.contains("s.getBoolean(\"${it.setting}\")")) }
    }

    @Test
    fun `switching the stations by hand ends their automatic default`() {
        assertEquals(mapOf("layerStations" to true, "stationsAuto" to false), MapOverlay.STATIONS.settingsFor(true))
        assertEquals(mapOf("layerCells" to false), MapOverlay.STORMS.settingsFor(false))
        assertEquals(mapOf("layerLightning" to true), MapOverlay.LIGHTNING.settingsFor(true))
        assertEquals(mapOf("layerMesocyclones" to false), MapOverlay.MESOCYCLONES.settingsFor(false))
        assertEquals(mapOf("layerMotion" to true), MapOverlay.MOTION.settingsFor(true))
    }
}
