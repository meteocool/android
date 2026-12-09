package com.meteocool.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AlertLinkTest {

    private fun utc(day: Int, hour: Int, minute: Int, second: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, second, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun alert(received: Long, latitude: Double? = 48.137, longitude: Double? = 11.575) =
        ReceivedAlert("a", "Rain", "Soon", received, latitude = latitude, longitude = longitude)

    @Test fun `the link shows the radar at the grid frame the alert came in at`() {
        val received = utc(9, 14, 7, 42)
        assertEquals(
            "?layer=radar&latLonZ=48.13700,11.57500,9&t=20261209T1405Z",
            AlertLink.search(alert(received), now = received + 60_000),
        )
    }

    @Test fun `a time on the grid stays as it is`() {
        val received = utc(9, 23, 55)
        assertEquals(
            "?layer=radar&latLonZ=48.13700,11.57500,9&t=20261209T2355Z",
            AlertLink.search(alert(received), now = received),
        )
    }

    @Test fun `coordinates keep their sign and never read minus zero`() {
        val received = utc(9, 12, 0)
        assertEquals(
            "?layer=radar&latLonZ=-33.86880,151.20930,9&t=20261209T1200Z",
            AlertLink.search(alert(received, -33.8688, 151.2093), received),
        )
        assertEquals(
            "?layer=radar&latLonZ=0.00000,0.00000,9&t=20261209T1200Z",
            AlertLink.search(alert(received, -0.000001, 0.0), received),
        )
    }

    @Test fun `an alert without a valid place has no link`() {
        val received = utc(9, 12, 0)
        assertNull(AlertLink.search(alert(received, latitude = null), received))
        assertNull(AlertLink.search(alert(received, longitude = null), received))
        assertNull(AlertLink.search(alert(received, latitude = 91.0), received))
        assertNull(AlertLink.search(alert(received, longitude = Double.NaN), received))
    }

    @Test fun `only alerts inside the archive's reach are tappable`() {
        val received = utc(1, 12, 0)
        assertTrue(AlertLink.tappable(alert(received), now = received + 14L * 24 * 3_600_000))
        assertTrue(AlertLink.tappable(alert(received), now = received + AlertLink.REACH_MILLIS))
        assertFalse(AlertLink.tappable(alert(received), now = received + AlertLink.REACH_MILLIS + 1))
        assertFalse("from the future", AlertLink.tappable(alert(received), now = received - 1))
    }
}
