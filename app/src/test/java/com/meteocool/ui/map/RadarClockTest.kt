package com.meteocool.ui.map

import com.meteocool.ui.map.RadarClock.Age
import com.meteocool.ui.map.RadarClock.Chip
import com.meteocool.ui.map.RadarClock.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadarClockTest {
    private val newest = 1_800_000_000L

    @Test
    fun `age is just now, minutes, then hours`() {
        assertEquals(Age.JustNow, RadarClock.age(newest, newest + 59))
        assertEquals(Age.MinutesAgo(2), RadarClock.age(newest, newest + 150))
        assertEquals(Age.MinutesAgo(59), RadarClock.age(newest, newest + 3599))
        assertEquals(Age.HoursAgo(1), RadarClock.age(newest, newest + 3600))
        assertEquals(Age.HoursAgo(2), RadarClock.age(newest, newest + 8000))
    }

    @Test
    fun `a frame ahead is in minutes, and a clock a few seconds behind is just now`() {
        assertEquals(Age.InMinutes(30), RadarClock.age(newest + 1800, newest))
        assertEquals(Age.JustNow, RadarClock.age(newest + 20, newest))
    }

    @Test
    fun `the newest observation is live until it is a quarter of an hour old`() {
        assertEquals(Chip(newest, Age.MinutesAgo(2), Kind.LIVE), RadarClock.chip(newest, null, newest + 120))
        assertEquals(Chip(newest, Age.MinutesAgo(15), Kind.LIVE), RadarClock.chip(newest, newest, newest + 900))
        assertEquals(Chip(newest, Age.MinutesAgo(16), Kind.OUTDATED), RadarClock.chip(newest, null, newest + 960))
    }

    @Test
    fun `another frame shows its own time, as radar that was or as the nowcast`() {
        assertEquals(Chip(newest - 900, Age.MinutesAgo(17), Kind.PAST), RadarClock.chip(newest, newest - 900, newest + 120))
        assertEquals(Chip(newest + 1800, Age.InMinutes(28), Kind.FORECAST), RadarClock.chip(newest, newest + 1800, newest + 120))
    }

    @Test
    fun `a past frame is never outdated, however old the newest one is`() {
        assertEquals(Kind.PAST, RadarClock.chip(newest, newest - 300, newest + 7200).kind)
    }

    @Test
    fun `the page's answer is a unix time or nothing`() {
        assertEquals(1_800_000_000L, RadarClock.parseObservation("1800000000"))
        assertEquals(1_800_000_000L, RadarClock.parseObservation("1800000000.0"))
        assertNull(RadarClock.parseObservation("null"))
        assertNull(RadarClock.parseObservation(null))
        assertNull(RadarClock.parseObservation("0"))
        assertNull(RadarClock.parseObservation("\"soon\""))
        assertNull(RadarClock.parseObservation("NaN"))
    }

    @Test
    fun `the scripts call the radar only when it is there`() {
        assertEquals("window.radar && window.radar.setSource && window.radar.setSource(1800000300);", RadarClock.showScript(1_800_000_300L))
        assertEquals("window.radar && window.radar.resetToLatest && window.radar.resetToLatest();", RadarClock.RESET_SCRIPT)
    }
}
