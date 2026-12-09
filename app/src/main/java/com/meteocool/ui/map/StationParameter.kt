package com.meteocool.ui.map

import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException

/**
 * The one value the weather stations show on the map: core's `StationChoice`
 * (lib/stations.ts), the page setting `stationParameter`.
 *
 * Like [RadarProduct], the page is the one record: the layers menu asks it
 * which value it shows as it opens, and a pick goes to it through
 * `window.settings.injectSettings`, which redraws the stations at once and
 * stores the choice in the page's own storage. The app keeps no copy, so a
 * link's choice is never overridden.
 */
enum class StationParameter(val setting: String) {
    WIND("wind"),
    GUSTS("gusts"),
    TEMPERATURE("temperature"),
    PRECIPITATION("precipitation"),
    HUMIDITY("humidity"),
    PRESSURE("pressure"),
    ;

    /** The settings that make the stations show this value. */
    fun settings(): Map<String, String> = mapOf(SETTING to setting)

    companion object {
        const val SETTING = "stationParameter"

        /** Core's default, `DEFAULT_STATION_CHOICE`. */
        val DEFAULT = WIND

        /** What the stations show now, as a JSON string; null without the settings API. Written for WebViews too old for `?.`. */
        val READ_SCRIPT = "(function(){var s=window.settings;if(!s||!s.getString)return null;" +
            "return s.getString(\"$SETTING\",\"${DEFAULT.setting}\");})()"

        /** The value named [setting], or null for one the app does not know. */
        fun named(setting: String): StationParameter? = entries.firstOrNull { it.setting == setting }

        /**
         * Reads the answer to [READ_SCRIPT]. A value the app does not know (a
         * parameter added to core since) is null, so the menu offers no choice
         * it cannot show as chosen.
         */
        fun fromScriptResult(result: String?): StationParameter? {
            val json = try {
                result?.let { JsonParser.parseString(it) }
            } catch (e: JsonSyntaxException) {
                null
            }
            return json?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.let { named(it.asString) }
        }
    }
}
