package com.meteocool.ui.map

import kotlin.math.pow

/**
 * The forecast sheet's five-step intensity scale, from radar reflectivity: the
 * levels its headline names. Colours are not part of it: the chart and the
 * legend use the page's own colour map ([ForecastColours]).
 */
object RainIntensity {

    /** The sheet's level names, by index. */
    const val LIGHT = 0
    const val RAIN = 1
    const val HEAVY = 2
    const val VERY_HEAVY = 3
    const val EXTREME = 4

    /** The dBZ each level starts at; below the first there is no rain worth drawing. */
    private val LOWER_BOUNDS = doubleArrayOf(5.0, 20.0, 30.0, 40.0, 50.0)

    /** The dBZ at which a bar reaches full height. */
    private const val FULL_BAR_DBZ = 55.0

    /** The level of [dbz], or null for dry, missing or non-finite values. */
    fun level(dbz: Double?): Int? {
        if (dbz == null || !dbz.isFinite() || dbz < LOWER_BOUNDS[0]) return null
        return LOWER_BOUNDS.indexOfLast { dbz >= it }
    }

    /** How tall a bar is, 0 to 1. Linear in dBZ, so the scale does not fan out on the rare heavy cells. */
    fun height(dbz: Double?): Float {
        if (dbz == null || !dbz.isFinite()) return 0f
        return (dbz / FULL_BAR_DBZ).coerceIn(0.0, 1.0).toFloat()
    }

    /** Rain rate in mm/h by the Marshall-Palmer relation Z = 200 R^1.6, the usual one for a radar's own estimate. */
    fun millimetresPerHour(dbz: Double): Double = (10.0.pow(dbz / 10.0) / 200.0).pow(1 / 1.6)
}
