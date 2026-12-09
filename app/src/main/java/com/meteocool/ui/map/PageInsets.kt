package com.meteocool.ui.map

import java.util.Locale

/**
 * Tells the page how much of its top and sides the status bar and the display
 * cutout cover, so the controls it still draws at the top (its storm sheet,
 * layer switcher and status sheet) clear them.
 *
 * The page places them with `--mc-safe-top`, `--mc-safe-left` and
 * `--mc-safe-right` (core's `:root`), which default to
 * `env(safe-area-inset-*)`. The Android WebView reports those as 0 even with
 * `viewport-fit=cover` and the real insets dispatched to it (checked on WebView
 * 133), so those controls sat under the status bar and the app's scrim. The app sets
 * the variables in a style element of its own instead, as the larger of the
 * WebView's own value and the app's: a WebView that does report the status bar
 * gets no second clearance. Not on the root's inline style: the page rewrites
 * that when it applies its theme. `:root:root` outranks the page's `:root`
 * wherever the two end up in the document.
 */
object PageInsets {

    /** The page's variable for each side the app hands over. */
    private const val TOP = "--mc-safe-top"
    private const val LEFT = "--mc-safe-left"
    private const val RIGHT = "--mc-safe-right"

    /** The id of the app's style element in the page, which [script] creates once and then replaces the rule of. */
    const val STYLE_ID = "android-safe-area"

    /**
     * The script that sets the page's safe-area variables to the given insets, in screen pixels at [density]
     * (the page's CSS pixel is a density-independent pixel: its viewport is `width=device-width, initial-scale=1`).
     */
    fun script(top: Int, left: Int, right: Int, density: Float): String {
        val rule = ":root:root{" +
            declaration(TOP, "top", top, density) +
            declaration(LEFT, "left", left, density) +
            declaration(RIGHT, "right", right, density) +
            "}"
        return "(function(){var e=document.getElementById('$STYLE_ID');" +
            "if(!e){e=document.createElement('style');e.id='$STYLE_ID';" +
            "(document.head||document.documentElement).appendChild(e);}" +
            "e.textContent='$rule';})();"
    }

    private fun declaration(variable: String, side: String, px: Int, density: Float): String =
        "$variable:max(env(safe-area-inset-$side, 0px), ${cssPx(px, density)}px);"

    /** [px] in CSS pixels at [density], to a tenth; 0 for a nonsense density or a negative inset. */
    fun cssPx(px: Int, density: Float): String {
        val css = if (density > 0f && density.isFinite()) px.coerceAtLeast(0) / density else 0f
        return String.format(Locale.ROOT, "%.1f", css)
    }
}
