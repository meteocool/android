package com.meteocool.ui.map

/**
 * How old the radar on the map is, for the chip in the corner, and the calls
 * into the page's radar (`window.radar`, core's RadarCapability) that the
 * chip and the forecast sheet's player make.
 *
 * Times are unix seconds, the page's own unit for a frame.
 */
object RadarClock {

    /** The radar publishes every five minutes; three missed scans is outdated. */
    const val OUTDATED_AFTER_SECONDS = 15 * 60L

    /** The newest observation's frame, or `null` when the page has no radar yet. */
    const val OBSERVATION_SCRIPT = "(function () { var r = window.radar; return r && r.getMostRecentObservation ? " +
        "r.getMostRecentObservation() : null; })()"

    /** Back to following the newest observation, as the page's own player does on leaving. */
    const val RESET_SCRIPT = "window.radar && window.radar.resetToLatest && window.radar.resetToLatest();"

    /** Shows one frame without touching the page's play state; [step] is one of the radar's frame times. */
    fun showScript(step: Long): String = "window.radar && window.radar.setSource && window.radar.setSource($step);"

    /** The answer of [OBSERVATION_SCRIPT], which evaluateJavascript hands back as JSON text. */
    fun parseObservation(result: String?): Long? =
        result?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.toLong()

    sealed interface Age {
        data object JustNow : Age
        data class MinutesAgo(val minutes: Int) : Age
        data class HoursAgo(val hours: Int) : Age
        data class InMinutes(val minutes: Int) : Age
    }

    fun age(time: Long, now: Long): Age {
        val seconds = now - time
        val minutes = (seconds / 60).toInt()
        return when {
            seconds < -30 -> Age.InMinutes(((-seconds + 30) / 60).toInt())
            minutes < 1 -> Age.JustNow
            minutes < 60 -> Age.MinutesAgo(minutes)
            else -> Age.HoursAgo(minutes / 60)
        }
    }

    enum class Kind { LIVE, OUTDATED, PAST, FORECAST }

    /** What the chip says: a frame's [time], how old it is and which style it is in. */
    data class Chip(val time: Long, val age: Age, val kind: Kind)

    /**
     * The chip for the newest observation, or for another frame while the
     * player or the scrubber shows one: a frame before the newest observation
     * is radar as it was, and one after is the nowcast.
     */
    fun chip(newest: Long, shown: Long?, now: Long): Chip {
        val time = shown ?: newest
        val kind = when {
            time < newest -> Kind.PAST
            time > newest -> Kind.FORECAST
            now - newest > OUTDATED_AFTER_SECONDS -> Kind.OUTDATED
            else -> Kind.LIVE
        }
        return Chip(time, age(time, now), kind)
    }
}
