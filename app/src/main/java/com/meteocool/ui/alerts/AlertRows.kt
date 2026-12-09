package com.meteocool.ui.alerts

import com.meteocool.notifications.AlertFeed
import com.meteocool.notifications.AlertIntensity
import com.meteocool.notifications.AlertLink
import com.meteocool.notifications.AlertList
import com.meteocool.notifications.ReceivedAlert
import java.time.LocalDate

/** How a day header reads: relative for the last two days, the date after that. */
enum class DayLabel { TODAY, YESTERDAY, DATE }

/** A line of the Alerts tab, in the order shown. */
sealed interface AlertRow {
    data class Day(val date: LocalDate, val label: DayLabel) : AlertRow

    /** [tappable]: the map can show the moment this alert came in ([AlertLink]). */
    data class Entry(val alert: ReceivedAlert, val unseen: Boolean, val intensity: AlertIntensity, val tappable: Boolean) : AlertRow

    /** The alerts that came in while muted, [from] to [until] (epoch millis), which never notified. */
    data class HeldBack(val count: Int, val from: Long, val until: Long) : AlertRow
}

/** The Alerts tab's rows, built apart from the views so they can be tested. */
object AlertRows {

    /**
     * Day headers over their alerts, then one row for what was held back while muted.
     * [seenUntil] is what had been seen when the tab was opened, so what is new still shows its dot.
     */
    fun of(list: AlertList, seenUntil: Long, today: LocalDate, now: Long): List<AlertRow> = buildList {
        list.days.forEach { day ->
            add(AlertRow.Day(day.date, label(day.date, today)))
            day.alerts.forEach {
                add(AlertRow.Entry(it, AlertFeed.isUnseen(it, seenUntil), AlertIntensity.of(it.dbz), AlertLink.tappable(it, now)))
            }
        }
        if (list.heldBack.isNotEmpty()) {
            add(AlertRow.HeldBack(list.heldBack.size, list.heldBack.minOf { it.received }, list.heldBack.maxOf { it.received }))
        }
    }

    private fun label(date: LocalDate, today: LocalDate) = when (date) {
        today -> DayLabel.TODAY
        today.minusDays(1) -> DayLabel.YESTERDAY
        else -> DayLabel.DATE
    }

    /** "08:10–09:40", or one time when both ends read the same ([format] is the user's clock). */
    fun timeRange(from: Long, until: Long, format: (Long) -> String): String {
        val start = format(from)
        val end = format(until)
        return if (start == end) start else "$start–$end"
    }
}
