package com.meteocool.ui.alerts

import com.meteocool.notifications.AlertFeed
import com.meteocool.notifications.AlertIntensity
import com.meteocool.notifications.ReceivedAlert
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class AlertRowsTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(berlin)
    private val today = LocalDate.of(2026, 12, 9)

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, berlin).toInstant().toEpochMilli()

    private val now = at(9, 18)

    private fun alert(id: String, received: Long, muted: Boolean = false, dbz: Double? = null, place: Boolean = true) =
        ReceivedAlert(id, "Rain", "Soon", received, muted, dbz, 48.137.takeIf { place }, 11.575.takeIf { place })

    private fun rows(alerts: List<ReceivedAlert>, seenUntil: Long = 0L) =
        AlertRows.of(AlertFeed.list(alerts, berlin), seenUntil, today, now)

    @Test fun `days are headed today, yesterday, then by date`() {
        val rows = rows(listOf(alert("a", at(9, 10)), alert("b", at(8, 10)), alert("c", at(5, 10))))
        assertEquals(
            listOf(
                AlertRow.Day(LocalDate.of(2026, 12, 9), DayLabel.TODAY),
                AlertRow.Day(LocalDate.of(2026, 12, 8), DayLabel.YESTERDAY),
                AlertRow.Day(LocalDate.of(2026, 12, 5), DayLabel.DATE),
            ),
            rows.filterIsInstance<AlertRow.Day>(),
        )
    }

    @Test fun `an alert shows its unseen dot, intensity and whether the map can show it`() {
        val seen = at(9, 9)
        val old = alert("old", at(9, 8), dbz = 25.0)
        val fresh = alert("fresh", at(9, 10), dbz = 45.0)
        val noPlace = alert("noPlace", at(9, 11), place = false)
        assertEquals(
            listOf(
                AlertRow.Day(today, DayLabel.TODAY),
                AlertRow.Entry(noPlace, unseen = true, intensity = AlertIntensity.UNKNOWN, tappable = false),
                AlertRow.Entry(fresh, unseen = true, intensity = AlertIntensity.HEAVY, tappable = true),
                AlertRow.Entry(old, unseen = false, intensity = AlertIntensity.LIGHT, tappable = true),
            ),
            rows(listOf(old, fresh, noPlace), seen),
        )
    }

    @Test fun `held back alerts close the list as one row over their time span`() {
        val rows = rows(listOf(alert("a", at(9, 10)), alert("m1", at(9, 12, 30), muted = true), alert("m2", at(8, 22), muted = true)))
        assertEquals(AlertRow.HeldBack(2, at(8, 22), at(9, 12, 30)), rows.last())
        assertEquals(3, rows.size)
    }

    @Test fun `nothing received gives no rows`() {
        assertEquals(emptyList<AlertRow>(), rows(emptyList()))
    }

    @Test fun `the held back range reads from to until`() {
        val format = { millis: Long -> clock.format(Instant.ofEpochMilli(millis)) }
        assertEquals("08:10–09:40", AlertRows.timeRange(at(9, 8, 10), at(9, 9, 40), format))
    }

    @Test fun `the held back range is one time when both ends read the same`() {
        val format = { millis: Long -> clock.format(Instant.ofEpochMilli(millis)) }
        assertEquals("08:10", AlertRows.timeRange(at(9, 8, 10), at(9, 8, 10), format))
        assertEquals("08:10", AlertRows.timeRange(at(9, 8, 10), at(9, 8, 10) + 20_000, format))
    }
}
