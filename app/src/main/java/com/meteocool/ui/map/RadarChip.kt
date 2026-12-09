package com.meteocool.ui.map

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import androidx.annotation.ColorRes
import com.meteocool.R
import com.meteocool.ui.map.RadarClock.Kind

/**
 * The corner chip that says how old the radar is: the time of the frame the
 * map shows, and how long ago that was. Amber when the newest observation is
 * outdated, so a stalled radar is not taken for the weather.
 *
 * Whether it is shown is the fragment's call: it stays hidden until the page
 * has told us a time (before that there is nothing true to say), and while
 * the page has something over it.
 */
class RadarChip(
    private val card: View,
    private val dot: View,
    private val text: TextView,
    private val texts: MapTexts,
) {
    fun render(newest: Long?, shown: Long?, now: Long) {
        newest ?: return
        val chip = RadarClock.chip(newest, shown, now)
        text.text = texts.chip(chip)
        val context = card.context
        dot.backgroundTintList = ColorStateList.valueOf(context.getColor(dotColour(chip.kind)))
        text.setTextColor(context.getColor(if (chip.kind == Kind.OUTDATED) R.color.map_outdated else R.color.map_on_surface))
    }

    /** A frame of the archive: its day and time, in the past's colours. */
    fun renderArchive(shown: Long) {
        text.text = texts.archiveFrame(shown)
        val context = card.context
        dot.backgroundTintList = ColorStateList.valueOf(context.getColor(dotColour(Kind.PAST)))
        text.setTextColor(context.getColor(R.color.map_on_surface))
    }

    @ColorRes
    private fun dotColour(kind: Kind): Int = when (kind) {
        Kind.LIVE -> R.color.map_live
        Kind.OUTDATED -> R.color.map_outdated
        Kind.PAST -> R.color.map_on_surface_variant
        Kind.FORECAST -> R.color.map_primary
    }
}
