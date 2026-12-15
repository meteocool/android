package com.meteocool.widgets

import com.meteocool.location.MeteocoolLocation
import org.junit.Assert.*
import org.junit.Test

class WidgetConfigTest {
    @Test fun `as many places are shown as fit the height at the text size`() {
        assertEquals(4, visiblePlaceCount(218f, 1f))
        assertEquals(6, visiblePlaceCount(464f, 1f))
        assertEquals(3, visiblePlaceCount(218f, 1.3f))
        assertEquals(1, visiblePlaceCount(60f, 2f))
    }

    @Test fun `a place forecast may wrap only where there is room`() {
        assertEquals(2, placeLines(218f, 1f, 4))
        assertEquals(1, placeLines(190f, 1f, 4))
        assertEquals(1, placeLines(218f, 1.3f, 4))
        assertEquals(2, placeLines(218f, 1.3f, 3))
    }

    @Test fun `the rain clock names a place without its region and country`() {
        assertEquals("Dresden", WidgetPlace("Dresden, Saxony, Germany", 51.05, 13.74).shortName)
        assertEquals("Garmisch-Partenkirchen", WidgetPlace("Garmisch-Partenkirchen", 47.5, 11.1).shortName)
        assertEquals(", Saxony", WidgetPlace(", Saxony", 51.0, 13.0).shortName)
    }

    @Test fun `text fits the dial only with its corners inside the circle`() {
        assertTrue(insideCircle(60f, 80f, 50f))
        assertFalse(insideCircle(61f, 80f, 50f))
        assertFalse(insideCircle(100f, 1f, 50f))
    }

    @Test fun `the rain clock is a square in the middle of whatever cells it gets`() {
        assertEquals(Pair(0f, 25f), squareMargins(150f, 200f))
        assertEquals(Pair(60f, 0f), squareMargins(270f, 150f))
        assertEquals(Pair(0f, 0f), squareMargins(150f, 150f))
    }

    @Test fun `the dial is drawn sharp but never too large for a launcher`() {
        assertEquals(420, dialPixels(160f, 2.625f))
        assertEquals(640, dialPixels(400f, 3f))
        assertEquals(200, dialPixels(0f, 2f))
    }

    @Test fun `all widget options round trip`() {
        val config = WidgetConfig(listOf(WidgetPlace("Munich", 48.1, 11.5), WidgetPlace("current")),
            WidgetRange.ALL, 6.5, 2, 41, 2)
        assertEquals(config, WidgetConfig.decode(WidgetConfig.encode(config)))
        assertEquals(WidgetConfig(), WidgetConfig.decode(WidgetConfig.encode(WidgetConfig())))
    }

    @Test fun `a widget set up when its map could be hidden keeps its settings`() {
        val config = WidgetConfig(listOf(WidgetPlace("Munich", 48.1, 11.5)), WidgetRange.AROUND_NOW)
        val stored = WidgetConfig.encode(config).dropLast(1) + ",\"showMap\":false}"
        assertEquals(config, WidgetConfig.decode(stored))
    }

    @Test fun `bad configuration cannot make a network location`() {
        assertNull(WidgetConfig.decode(null))
        assertNull(WidgetConfig.decode("{}"))
        assertNull(WidgetConfig.decode("not json"))
        for (place in listOf(WidgetPlace("bad", 91.0, 0.0), WidgetPlace("bad", 0.0, -181.0),
            WidgetPlace("bad", 1.0, null), WidgetPlace("", 1.0, 1.0))) {
            assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(listOf(place)))))
        }
        assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(emptyList()))))
        assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(List(7) { WidgetPlace("$it", 1.0, 2.0) })) ))
        assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(threshold = 100))))
        assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(zoom = 99.0))))
        assertNull(WidgetConfig.decode(WidgetConfig.encode(WidgetConfig(dialHours = 3))))
    }

    @Test fun `location must be recent finite and accurate`() {
        val now = 1_800_000_000_000L
        val fix = MeteocoolLocation(48.1, 11.5, 0.0, 100f, -1f, -1f, -1f, now - 60_000, 0)
        assertTrue(WidgetData.usableLocation(fix, now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(timeMillis = now - 60_001), now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(timeMillis = now + 60_001), now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(accuracy = -1f), now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(accuracy = 1001f), now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(accuracy = Float.NaN), now, 60_000))
        assertFalse(WidgetData.usableLocation(fix.copy(latitude = Double.NaN), now, 60_000))
        assertTrue(WidgetData.usableLocation(fix.copy(timeMillis = now - 300_000), now, 300_000))
        assertFalse(WidgetData.usableLocation(fix.copy(timeMillis = now - 300_001), now, 300_000))
    }
}
