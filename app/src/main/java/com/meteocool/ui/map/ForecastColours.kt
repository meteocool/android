package com.meteocool.ui.map

import com.meteocool.preferences.RadarPalette
import kotlin.math.roundToInt

/**
 * The colour of a bar in the forecast chart: the one the page's own timeline
 * gives that step, so the chart and the radar on the map agree.
 *
 * The page colours a step with `dbz2color(step.dbz, $radarColormap)`
 * (`components/Timeline.svelte`, `lib/cmap_utils.ts` in meteocool/core), where
 * the colour map is its `radarColorMapping` setting, which the app injects from
 * [com.meteocool.preferences.Prefs.radarColorMapping]. [RadarPalette] holds the
 * same tables; keep it in sync with core's `colormaps.ts` (see scripts/colormaps.py).
 * The page draws a bar for echo above 0 dBZ only, and draws a step that is a
 * forecast rather than an observation at [FORECAST_ALPHA].
 */
object ForecastColours {

    /** The page's opacity for a forecast step. */
    const val FORECAST_ALPHA = 0.72f

    /** ARGB of the bar for [dbz] in [palette], or null when the page draws no bar: dry, missing or non-finite. */
    fun bar(dbz: Double?, palette: String, forecast: Boolean): Int? {
        if (dbz == null || !dbz.isFinite() || dbz <= 0.0) return null
        val rgb = RadarPalette.colour(dbz, palette) ?: return null
        val alpha = if (forecast) (FORECAST_ALPHA * 255).roundToInt() else 255
        return (alpha shl 24) or rgb
    }
}
