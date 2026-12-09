package com.meteocool.ui.map

import kotlin.math.roundToInt

/**
 * How much of the bottom of the page its own toolbar and player take, in
 * details mode, so the locate button can sit above them instead of over them.
 *
 * The page draws them as floating trays (`.bottomToolbar`, and the player's
 * `.timeslider`, in core's `BottomToolbar.svelte` and `NowcastPlayback.svelte`)
 * whose height depends on the mode, the product and the screen, and says nothing
 * of it to the app, so the app measures them.
 */
object PageTray {

    /** The distance in CSS pixels from the top of the highest tray to the bottom of the page; 0 with no tray. */
    const val MEASURE_SCRIPT =
        "(function(){var h=window.innerHeight,m=0;" +
            "document.querySelectorAll('.bottomToolbar,.timeslider').forEach(function(e){" +
            "var r=e.getBoundingClientRect();if(r.height>0&&r.bottom>0)m=Math.max(m,h-r.top);});" +
            "return Math.round(m);})()"

    /** A page is never more than this much tray, whatever the script says: a tray that tall is not one. */
    private const val MAX_CSS_PIXELS = 600

    /** The tray's height in pixels from the answer to [MEASURE_SCRIPT], or 0 for no answer, no tray and nonsense. */
    fun heightPx(result: String?, density: Float): Int {
        val css = result?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return 0
        return (css.coerceAtMost(MAX_CSS_PIXELS.toDouble()) * density).roundToInt()
    }
}
