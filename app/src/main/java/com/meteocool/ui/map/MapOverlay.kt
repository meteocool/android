package com.meteocool.ui.map

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException

/**
 * The radar map's overlays the layers menu switches: the storms, the
 * mesocyclones, the lightning, the weather stations and the rain's motion
 * arrows. With `toolbar=no` the page's own switches for them
 * are gone with its player, so the app offers them instead.
 *
 * They go through core's settings API (`window.settings`, src/lib/Settings.ts),
 * the same settings the page's own switches write, under these keys (core's
 * `OVERLAY_SETTINGS` in src/lib/urlState.ts):
 *
 * - `layerCells`, the storms, on by default;
 * - `layerMesocyclones`, DWD's mesocyclones, on by default;
 * - `layerLightning`, the strikes, on by default;
 * - `layerStations`, DWD's stations, off by default, with `stationsAuto`
 *   turning them on by themselves over a dry Germany until the reader first
 *   switches them;
 * - `layerMotion`, the rain's motion arrows, off by default.
 *
 * `injectSettings` switches an overlay on the page at once, with no reload, and
 * the page stores it in its own storage, so the page is the one record: the menu
 * asks it what is on when it opens, and the app keeps no copy. A copy pushed on
 * every load would undo a link's overlays, which the page holds for that load
 * only.
 */
enum class MapOverlay(val setting: String) {
    STORMS("layerCells"),
    MESOCYCLONES("layerMesocyclones"),
    LIGHTNING("layerLightning"),
    STATIONS("layerStations"),
    MOTION("layerMotion"),
    ;

    companion object {

        /**
         * What is on now, as the map shows it (a link's overlays included), as
         * an object of [setting] to boolean; null without the settings API.
         * Written for WebViews too old for `?.`.
         */
        val READ_SCRIPT = "(function(){var s=window.settings;if(!s||!s.getBoolean)return null;return {" +
            entries.joinToString(",") { "\"${it.setting}\":s.getBoolean(\"${it.setting}\")" } + "};})()"

        /**
         * Reads the answer to [READ_SCRIPT]: each overlay the page answered for,
         * on or off. Empty for no answer or anything that is not one, so the
         * menu offers no switch it cannot show the state of.
         */
        fun fromScriptResult(result: String?): Map<MapOverlay, Boolean> {
            val json = try {
                result?.let { JsonParser.parseString(it) }
            } catch (e: JsonSyntaxException) {
                null
            }
            val states = json?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyMap()
            return entries.mapNotNull { overlay -> overlay.stateIn(states)?.let { overlay to it } }.toMap()
        }

        private fun MapOverlay.stateIn(states: JsonObject): Boolean? {
            val value = states.get(setting)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean } ?: return null
            return value.asBoolean
        }
    }

    /**
     * The settings that switch this overlay [on]. The stations also end
     * `stationsAuto`: switched by hand, they are the reader's choice from then
     * on, as when the page's own switch is used.
     */
    fun settingsFor(on: Boolean): Map<String, Boolean> =
        if (this == STATIONS) mapOf(setting to on, "stationsAuto" to false) else mapOf(setting to on)
}
