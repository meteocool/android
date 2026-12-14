package com.meteocool.preferences

import kotlin.math.roundToInt

/** The radar map's colours, from [ColormapTables]. */
object RadarPalette {
    /** The colour bars run from drizzle on the left to hail on the right, in dBZ. */
    const val BAR_FROM_DBZ = 5.0
    const val BAR_TO_DBZ = 65.0

    /** 0xRRGGBB of a reflectivity, or null below the palette's first entry. Unknown palettes are Classic. */
    fun colour(dbz: Double, palette: String): Int? {
        val (leftPad, rgb) = ColormapTables.tables[palette] ?: ColormapTables.tables.getValue("classic")
        // Half-up, as the map rounds (and as Swift's .toNearestOrAwayFromZero for these positive values).
        val index = ((dbz + 32.5) * 2).roundToInt()
        if (index < leftPad || rgb.isEmpty()) return null
        return rgb[minOf(index - leftPad, rgb.size - 1)]
    }
}
