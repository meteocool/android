package com.meteocool.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AlertFeedTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, berlin).toInstant().toEpochMilli()

    private fun alert(id: String, received: Long, muted: Boolean = false, dbz: Double? = null) =
        ReceivedAlert(id, "Rain", "Soon", received, muted, dbz)

    @Test fun `the badge counts delivered alerts after the last one seen`() {
        val seen = at(2026, 12, 9, 9)
        val alerts = listOf(
            alert("old", at(2026, 12, 9, 8)),
            alert("new", at(2026, 12, 9, 10)),
            alert("newer", at(2026, 12, 9, 11)),
            alert("held", at(2026, 12, 9, 12), muted = true),
        )
        assertEquals(2, AlertFeed.unseenCount(alerts, seen))
        assertEquals(3, AlertFeed.unseenCount(alerts, 0L))
        assertEquals(0, AlertFeed.unseenCount(emptyList(), 0L))
    }

    @Test fun `showing the alerts marks the newest as seen and never goes back`() {
        val alerts = listOf(alert("a", 1_000L), alert("b", 5_000L))
        assertEquals(5_000L, AlertFeed.seenUntil(alerts, 0L))
        assertEquals(9_000L, AlertFeed.seenUntil(alerts, 9_000L))
        assertEquals(7L, AlertFeed.seenUntil(emptyList(), 7L))
        assertEquals(0, AlertFeed.unseenCount(alerts, AlertFeed.seenUntil(alerts, 0L)))
    }

    @Test fun `alerts are grouped by local day, newest first`() {
        val alerts = listOf(
            alert("yesterday", at(2026, 12, 8, 17, 20)),
            alert("morning", at(2026, 12, 9, 9, 42)),
            alert("afternoon", at(2026, 12, 9, 14, 5)),
            // 00:30 in Berlin is still the previous day in UTC.
            alert("past midnight", at(2026, 12, 9, 0, 30)),
        )
        val list = AlertFeed.list(alerts, berlin)
        assertEquals(listOf(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 8)), list.days.map { it.date })
        assertEquals(listOf("afternoon", "morning", "past midnight"), list.days[0].alerts.map { it.request })
        assertEquals(listOf("yesterday"), list.days[1].alerts.map { it.request })
        assertEquals(LocalDate.of(2026, 12, 8), AlertFeed.list(alerts, ZoneId.of("UTC")).days.first { d -> d.alerts.any { it.request == "past midnight" } }.date)
    }

    @Test fun `held-back alerts are listed apart from the days`() {
        val list = AlertFeed.list(listOf(alert("sent", 2_000L), alert("held", 1_000L, muted = true)), berlin)
        assertEquals(listOf("sent"), list.days.flatMap { it.alerts }.map { it.request })
        assertEquals(listOf("held"), list.heldBack.map { it.request })
        assertTrue(AlertFeed.list(emptyList(), berlin).isEmpty)
    }

    @Test fun `heavy only keeps the alerts sent for heavy rain`() {
        val alerts = listOf(alert("light", 1_000L, dbz = 22.0), alert("heavy", 2_000L, dbz = 46.0), alert("unknown", 3_000L))
        assertEquals(listOf("heavy"), AlertFeed.list(alerts, berlin, heavyOnly = true).days.flatMap { it.alerts }.map { it.request })
        assertEquals(3, AlertFeed.list(alerts, berlin).days.sumOf { it.alerts.size })
    }

    @Test fun `intensity follows the peak reflectivity`() {
        assertEquals(AlertIntensity.UNKNOWN, AlertIntensity.of(null))
        assertEquals(AlertIntensity.UNKNOWN, AlertIntensity.of(Double.NaN))
        assertEquals(AlertIntensity.LIGHT, AlertIntensity.of(20.0))
        assertEquals(AlertIntensity.MODERATE, AlertIntensity.of(30.0))
        assertEquals(AlertIntensity.HEAVY, AlertIntensity.of(40.0))
        assertFalse(AlertFeed.isUnseen(alert("held", 5L, muted = true), 0L))
    }
}
