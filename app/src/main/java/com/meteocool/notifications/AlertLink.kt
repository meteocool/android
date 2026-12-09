package com.meteocool.notifications

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The map page's link to the moment an alert came in, for the Alerts tab to open
 * through [com.meteocool.ui.map.MapViewModel.openLink].
 *
 * The page's own format (lib/deepLink.ts): `latLonZ=lat,lon,zoom` and `t=` a frame in UTC
 * on the radar's five-minute grid. The page shows such a frame from its live timeline
 * (two hours back) or, further back, from its archive, which keeps about a month and opens
 * only frames exactly on the grid. A frame it no longer has leaves the map on the live one,
 * so a row is made tappable only where the link can work.
 */
object AlertLink {

    /**
     * How long after an alert the link is still offered: 28 days, inside the month the page's
     * archive keeps. The history holds 14 days, so today every alert with a place qualifies; this
     * keeps rows from promising a frame the archive has dropped should the history grow.
     */
    const val REACH_MILLIS = 28L * 24 * 60 * 60 * 1000

    private const val STEP_MILLIS = 5L * 60 * 1000
    private const val ZOOM = 9
    private val frame = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** The search (`?…`) showing the radar where [alert] was sent for, at the grid frame it came in at; null where the map can't. */
    fun search(alert: ReceivedAlert, now: Long): String? {
        val latitude = alert.latitude ?: return null
        val longitude = alert.longitude ?: return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        if (now - alert.received !in 0..REACH_MILLIS) return null
        val onGrid = alert.received - alert.received % STEP_MILLIS
        val view = "${coordinate(latitude)},${coordinate(longitude)},$ZOOM"
        return "?layer=radar&latLonZ=$view&t=${frame.format(Instant.ofEpochMilli(onGrid))}"
    }

    fun tappable(alert: ReceivedAlert, now: Long): Boolean = search(alert, now) != null

    /** Five decimals, a metre, as the page writes them; never "-0.00000". */
    private fun coordinate(value: Double): String =
        String.format(Locale.ROOT, "%.5f", value).let { if (it.startsWith("-") && it.none { c -> c in '1'..'9' }) it.drop(1) else it }
}
