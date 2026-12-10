package com.meteocool.shared

import com.meteocool.shared.radar.RadarColormaps
import com.meteocool.shared.radar.RadarLut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RadarLutTest {

    @Test
    fun `no echo and no data are transparent`() {
        for (palette in RadarColormaps.tables.keys) {
            val lut = RadarLut.forPalette(palette)
            assertEquals(palette, 0, lut[0])
            assertEquals(palette, 0, lut[255])
        }
    }

    @Test
    fun `bytes below the palette start are transparent, the first entry starts at its pad`() {
        val (leftPad, rgba) = RadarColormaps.tables.getValue("classic")
        val lut = RadarLut.forPalette("classic")
        assertEquals(0, lut[leftPad - 1])
        assertEquals(rgba[0], lut[leftPad])
        assertEquals(rgba[10], lut[leftPad + 10])
    }

    @Test
    fun `classic fades in through its alpha`() {
        val lut = RadarLut.forPalette("classic")
        // core's RVP6_CLASSIC starts at [151, 147, 86, 10].
        assertEquals(0x0A979356, lut[57])
        assertEquals(0xFF, lut[57 + 20] ushr 24)
    }

    @Test
    fun `bytes past the table take its last colour`() {
        val (leftPad, rgba) = RadarColormaps.tables.getValue("classic")
        val lut = RadarLut.forPalette("classic")
        assertEquals(rgba.last(), lut[254])
        assert(leftPad + rgba.size - 1 < 254)
    }

    @Test
    fun `unknown palettes are classic`() {
        assertEquals(RadarLut.forPalette("classic").toList(), RadarLut.forPalette("nope").toList())
    }

    @Test
    fun `tables are built once`() {
        assertSame(RadarLut.forPalette("nws"), RadarLut.forPalette("nws"))
    }

    @Test
    fun `bytes and dBZ round trip`() {
        assertEquals(105, RadarLut.byteOf(20.0))
        assertEquals(20.0, RadarLut.dbzOf(105), 0.0)
        assertEquals(0, RadarLut.byteOf(-60.0))
        assertEquals(255, RadarLut.byteOf(200.0))
    }

    @Test
    fun `paint looks up the red channel and keeps the tile's cut`() {
        val lut = IntArray(256).also { it[105] = 0xFF112233.toInt(); it[90] = 0x80445566.toInt() }
        val grey = { byte: Int, alpha: Int -> (alpha shl 24) or (byte shl 16) or (byte shl 8) or byte }
        val pixels = intArrayOf(grey(105, 255), grey(90, 255), grey(105, 0), grey(105, 128), grey(1, 255))
        RadarLut.paint(pixels, lut)
        assertEquals(0xFF112233.toInt(), pixels[0])
        assertEquals(0x80445566.toInt(), pixels[1])
        assertEquals(0, pixels[2])
        assertEquals(0x80112233.toInt(), pixels[3])
        assertEquals(0, pixels[4])
    }
}
