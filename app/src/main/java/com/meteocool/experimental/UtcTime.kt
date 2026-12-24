package com.meteocool.experimental

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** The backend's UTC timestamps, without java.time, which came with Android 8. */
internal object UtcTime {
    private val iso = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?(?:Z|([+-])(\\d{2}):(\\d{2}))?")
    private val stamp = Regex("(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})")

    /** Milliseconds since 1970, or null for anything but a real date. Older BSON timestamps omit their UTC offset. */
    fun parseIso(value: String): Long? {
        val parts = iso.matchEntire(value)?.groupValues ?: return null
        val fraction = parts[7].padEnd(3, '0').take(3).toInt()
        val offset = if (parts[8].isEmpty()) 0 else {
            val hours = parts[9].toInt()
            val minutes = parts[10].toInt()
            if (hours > 18 || minutes > 59) return null
            (hours * 60 + minutes) * if (parts[8] == "-") -1 else 1
        }
        return millis(parts)?.let { it + fraction - offset * 60_000L }
    }

    /** Seconds since 1970 of a `20261105T123000` stamp. */
    fun parseStamp(value: String): Long? = stamp.matchEntire(value)?.let { millis(it.groupValues) }?.div(1000)

    fun stamp(seconds: Long): String =
        "%1\$tY%1\$tm%1\$tdT%1\$tH%1\$tM%1\$tS".format(Locale.ROOT, calendar().apply { timeInMillis = seconds * 1000 })

    private fun calendar() = GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT)

    private fun millis(parts: List<String>): Long? = try {
        calendar().run {
            isLenient = false
            clear()
            set(parts[1].toInt(), parts[2].toInt() - 1, parts[3].toInt(), parts[4].toInt(), parts[5].toInt(), parts[6].toInt())
            get(Calendar.YEAR) // Checks the fields.
            timeInMillis
        }
    } catch (_: IllegalArgumentException) { null }
}
