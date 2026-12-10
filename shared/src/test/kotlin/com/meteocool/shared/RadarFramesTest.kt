package com.meteocool.shared

import com.meteocool.shared.radar.RadarFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarFramesTest {

    private fun frame(id: String, upstream: Long, source: String, encoding: String = "rvp6-u8") =
        """{"tile_id":"$id-raw","upstream_time":$upstream,"source":"$source","values":{"tile_id":"$id","encoding":"$encoding"}}"""

    private val json = """
        {
          "frames": {
            "1000": ${frame("dwd-1000", 1000, "observation")},
            "1300": ${frame("dwd-1300", 1300, "observation")},
            "1600": ${frame("wn-1600", 1300, "nowcast_phys")},
            "1900": ${frame("wn-1900", 1300, "nowcast_phys")},
            "2200": ${frame("echo-2200", 1300, "nowcast_phys", encoding = "echotop-u8")},
            "2500": null
          },
          "products": {
            "merged": {
              "1000": ${frame("m-1000", 1010, "observation")},
              "1300": ${frame("m-1300", 1310, "observation")}
            }
          }
        }
    """.trimIndent()

    @Test
    fun `observed steps are the merged composite, forecast steps the nowcast after it`() {
        val frames = RadarFrames.parse(json).frames
        assertEquals(listOf(1000L, 1300L, 1600L, 1900L), frames.map { it.step })
        assertEquals(listOf("m-1000", "m-1300", "wn-1600", "wn-1900"), frames.map { it.tileId })
        assertEquals(listOf(false, false, true, true), frames.map { it.forecast })
        assertEquals(1310L, frames[1].upstreamTime)
    }

    @Test
    fun `the newest observation is the last merged step`() {
        val frames = RadarFrames.parse(json)
        assertEquals(1300L, frames.newestObservation)
        assertEquals("m-1300", frames.latest?.tileId)
    }

    @Test
    fun `a step between frames shows the one before it, a step before all the first`() {
        val frames = RadarFrames.parse(json)
        assertEquals("m-1300", frames.at(1450)?.tileId)
        assertEquals("wn-1900", frames.at(9999)?.tileId)
        assertEquals("m-1000", frames.at(0)?.tileId)
    }

    @Test
    fun `nowcast steps that overlap the observations are dropped`() {
        val overlap = json.replace("\"1600\": ${frame("wn-1600", 1300, "nowcast_phys")}", "\"1300\": ${frame("wn-1300", 1300, "nowcast_phys")}")
        val frames = RadarFrames.parse(overlap).frames
        assertTrue(frames.none { it.tileId == "wn-1300" })
    }

    @Test
    fun `garbage is no frames`() {
        assertTrue(RadarFrames.parse("not json").frames.isEmpty())
        assertTrue(RadarFrames.parse("[]").frames.isEmpty())
        assertNull(RadarFrames.parse("{}").newestObservation)
    }
}
