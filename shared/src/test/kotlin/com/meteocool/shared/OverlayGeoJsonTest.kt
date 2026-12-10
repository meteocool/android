package com.meteocool.shared

import com.google.gson.JsonParser
import com.meteocool.shared.api.LightningLayer
import com.meteocool.shared.api.MotionLayer
import com.meteocool.shared.overlays.OverlayGeoJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class OverlayGeoJsonTest {

    private val now = Instant.parse("2026-12-10T09:30:00Z").epochSecond

    private val storms = """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[5.86,53.28]},
           "properties":{"id":"a","last_seen":"2026-12-10T09:20:00Z","severity":2,"hail":true,
             "path":{"type":"LineString","coordinates":[[4.8,53.3],[5.86,53.28]]}}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[8.0,50.0]},
           "properties":{"id":"b","last_seen":"2026-12-10T08:00:00Z","severity":7}},
          {"type":"Feature","geometry":{"type":"Polygon","coordinates":[]},"properties":{}}
        ]}
    """.trimIndent()

    @Test
    fun `storms become a cell and its path, with severity, hail and fade`() {
        val features = JsonParser.parseString(OverlayGeoJson.storms(storms, now)).asJsonObject.getAsJsonArray("features")
        val kinds = features.map { it.asJsonObject["properties"].asJsonObject["kind"].asString }
        assertEquals(listOf("path", "cell", "cell"), kinds)
        val a = features[1].asJsonObject["properties"].asJsonObject
        assertEquals(2, a["severity"].asInt)
        assertEquals(true, a["hail"].asBoolean)
        assertEquals(1.0, a["opacity"].asDouble, 0.0)
        val b = features[2].asJsonObject["properties"].asJsonObject
        assertEquals("severity is clamped", 3, b["severity"].asInt)
        assertEquals(0.15, b["opacity"].asDouble, 0.0)
    }

    @Test
    fun `storms fade in core's steps`() {
        assertEquals(1.0, OverlayGeoJson.stormOpacity(19 * 60), 0.0)
        assertEquals(0.6, OverlayGeoJson.stormOpacity(20 * 60), 0.0)
        assertEquals(0.35, OverlayGeoJson.stormOpacity(45 * 60), 0.0)
        assertEquals(0.15, OverlayGeoJson.stormOpacity(2 * 60 * 60), 0.0)
    }

    @Test
    fun `broken feeds are empty collections`() {
        assertEquals("""{"type":"FeatureCollection","features":[]}""", OverlayGeoJson.storms("<html>", now))
        assertEquals("""{"type":"FeatureCollection","features":[]}""", OverlayGeoJson.mesocyclones("{}"))
    }

    @Test
    fun `mesocyclones and rotation signatures are told apart by source`() {
        val json = """[
            {"lat":48.1,"lon":11.5,"intensity":3,"time":"x","diameter":4},
            {"lat":48.2,"lon":11.6,"source":"meteocool","vrot_m_s":20,"persistent":true},
            {"lat":"bad","lon":1}
        ]"""
        val features = JsonParser.parseString(OverlayGeoJson.mesocyclones(json)).asJsonObject.getAsJsonArray("features")
        assertEquals(2, features.size())
        val meso = features[0].asJsonObject["properties"].asJsonObject
        assertEquals("meso", meso["kind"].asString)
        assertEquals(OverlayGeoJson.mesoRadiusPx(3.0), meso["radius"].asDouble, 0.0)
        val rotation = features[1].asJsonObject["properties"].asJsonObject
        assertEquals("rotation", rotation["kind"].asString)
        assertEquals(15.0, rotation["radius"].asDouble, 0.0)
        assertEquals(true, rotation["persistent"].asBoolean)
    }

    @Test
    fun `lightning tiles name their layer after the tile id without dashes`() {
        val layer = LightningLayer.parse("""{"processed_time":1,"tile_id":"1707d7c2-2d1a-435d","most_recent_strike":2,"num_strikes":3}""")
        assertEquals("1707d7c22d1a435d", layer?.sourceLayer)
        assertEquals(2L, layer?.mostRecentStrike)
        assertNull(LightningLayer.parse("{}"))
        assertEquals(1796894400L, MotionLayer.parse("""{"tile_id":"m","valid_at":1796894400}""")?.validAt)
    }
}
