package com.meteocool.notifications

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How strong the rain of an alert is, for its icon and the "heavy only" filter. */
enum class AlertIntensity {
    LIGHT, MODERATE, HEAVY, UNKNOWN;

    companion object {
        /** By the peak radar reflectivity the alert was sent for; without one, [UNKNOWN]. */
        fun of(dbz: Double?): AlertIntensity = when {
            dbz == null || !dbz.isFinite() -> UNKNOWN
            dbz >= 40.0 -> HEAVY
            dbz >= 30.0 -> MODERATE
            else -> LIGHT
        }
    }
}

/** The alerts received on one day, newest first. */
data class AlertDay(val date: LocalDate, val alerts: List<ReceivedAlert>)

/**
 * What the Alerts tab lists: the delivered alerts by day, and apart from
 * them the ones held back while alerts were muted.
 */
data class AlertList(val days: List<AlertDay>, val heldBack: List<ReceivedAlert>) {
    val isEmpty: Boolean get() = days.isEmpty() && heldBack.isEmpty()
}

/** The Alerts tab's logic, kept free of Android so it can be tested. */
object AlertFeed {

    /** Delivered alerts received after [seenUntil]: the Alerts tab's badge. Held-back ones never notified, so they don't count. */
    fun unseenCount(alerts: List<ReceivedAlert>, seenUntil: Long): Int =
        alerts.count { !it.muted && it.received > seenUntil }

    fun isUnseen(alert: ReceivedAlert, seenUntil: Long): Boolean = !alert.muted && alert.received > seenUntil

    /** What [com.meteocool.preferences.Prefs.alertsSeenUntil] becomes once the tab has shown [alerts]. */
    fun seenUntil(alerts: List<ReceivedAlert>, previous: Long): Long =
        maxOf(previous, alerts.maxOfOrNull { it.received } ?: previous)

    fun list(alerts: List<ReceivedAlert>, zone: ZoneId, heavyOnly: Boolean = false): AlertList {
        val shown = alerts
            .filter { !heavyOnly || AlertIntensity.of(it.dbz) == AlertIntensity.HEAVY }
            .sortedByDescending { it.received }
        val days = shown.filterNot { it.muted }
            .groupBy { Instant.ofEpochMilli(it.received).atZone(zone).toLocalDate() }
            .map { (date, alerts) -> AlertDay(date, alerts) }
        return AlertList(days, shown.filter { it.muted })
    }
}
