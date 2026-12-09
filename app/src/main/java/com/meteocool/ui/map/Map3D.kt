package com.meteocool.ui.map

import com.google.gson.Gson

/**
 * The way back from the page's 3D map, which the app draws itself.
 *
 * Core draws its own "back" button over the 3D map only while its toolbar is
 * shown (`toolbarVisible === "yes"` in App.svelte), and the map tab loads it
 * with `toolbar=no`. Closing the storm sheet does not leave the 3D map either:
 * core's 3D detour stays there on purpose. Without a button of the app's own the
 * reader was left on the 3D map, looking straight down, with no way out.
 *
 * The page reports every switch (`mapShown:`), so the app remembers the last
 * flat map and switches back to it the way its own picker does
 * (`lm.setTarget(map, "map")`), or to the radar when that map is gone.
 */
object Map3D {
    /** The page's name for its 3D map. */
    const val MAP = "cells3d"

    /** Where the way back leads when no flat map was seen before. */
    const val FALLBACK = "radar"

    private val gson = Gson()

    /** The flat map to remember from a switch to [shown]; the 3D map itself keeps the one before. */
    fun remember(previous: String?, shown: String): String? = if (shown == MAP || shown.isBlank()) previous else shown

    /** Switches the page from its 3D map back to [previous], or to the radar; written for WebViews too old for `?.`. */
    fun backScript(previous: String?): String {
        val target = gson.toJson(previous?.takeIf { it.isNotBlank() && it != MAP } ?: FALLBACK)
        return """(() => {
  const lm = window.lm;
  if (!lm || !lm.getCapability) return;
  const target = lm.getCapability($target) ? $target : "$FALLBACK";
  if (lm.currentCap !== target) lm.setTarget(target, "map");
})();"""
    }
}
