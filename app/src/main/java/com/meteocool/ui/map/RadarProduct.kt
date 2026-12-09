package com.meteocool.ui.map

import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException

/**
 * The product the radar map draws its observed frames from, as the layers menu
 * offers it. With `toolbar=no` the page's own picker is gone with its player,
 * so the app offers it instead.
 *
 * The values and their order are core's (`OBSERVED_PRODUCTS` in
 * src/lib/observedProduct.ts): the lowest scans, the column maxima, the echo
 * tops and VIL, then the reflectivity at a height. The choice holds on the
 * observed steps only; a forecast step is WN's, HX's quantity, whatever was
 * chosen, which is why the forecast sheet's chart and its legend stay in dBZ.
 *
 * The page is the only record of the choice, as for the overlays
 * ([MapOverlay]): the menu asks it what it draws as it opens, and a pick goes
 * to it through its `radarProduct` setting (`window.settings.injectSettings`,
 * the call its own picker makes through `settings.set`), which switches the
 * map at once, with no reload, and stores the choice in the page's own
 * storage. The app keeps no copy and pushes nothing on load, so a link's
 * product, and a pick made with the page's own picker in details mode, are
 * never overridden.
 */
enum class RadarProduct(val setting: String) {
    HX("hx"),
    MERGED("merged"),
    DMAX("dmax"),
    COLMAX("colmax"),
    ECHOTOP18("echotop18"),
    ECHOTOP45("echotop45"),
    ECHOTOP50("echotop50"),
    VIL("vil"),
    CAPPI2KM("cappi2km"),
    CAPPI3KM("cappi3km"),
    CAPPI5KM("cappi5km"),
    CAPPI8KM("cappi8km"),
    ;

    /** Where the layers menu draws a divider before this product: at the start of each of core's groups. */
    val group: Int
        get() = when (this) {
            HX, MERGED -> 0
            DMAX, COLMAX -> 1
            ECHOTOP18, ECHOTOP45, ECHOTOP50, VIL -> 2
            CAPPI2KM, CAPPI3KM, CAPPI5KM, CAPPI8KM -> 3
        }

    /** The settings that make the page draw this product. */
    fun settings(): Map<String, String> = mapOf(SETTING to setting)

    companion object {

        /** The page's setting, core's `radarProduct` in src/App.svelte. */
        const val SETTING = "radarProduct"

        val DEFAULT = HX

        /** The page's retired 1 km height, which core reads as the next one up (`linkedProduct`). */
        private const val RETIRED_HEIGHT = "cappi1km"

        /** The product the page's value names, as core reads it (`parseObservedProduct`): the retired height as the one that replaced it. */
        private fun named(value: String?): RadarProduct? =
            if (value == RETIRED_HEIGHT) CAPPI2KM else entries.firstOrNull { it.setting == value }

        /** What the page draws, its setting's value (a link's included); null without the settings API. */
        val READ_SCRIPT = "(function(){var s=window.settings;if(!s||!s.getString)return null;" +
            "return s.getString(\"$SETTING\",\"${DEFAULT.setting}\");})()"

        /**
         * Reads the answer to [READ_SCRIPT]. A value the page holds but the
         * app does not know (a product added to core since) is null, so the
         * menu offers no choice it cannot show as chosen.
         */
        fun fromScriptResult(result: String?): RadarProduct? {
            val json = try {
                result?.let { JsonParser.parseString(it) }
            } catch (e: JsonSyntaxException) {
                null
            }
            return json?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.let { named(it.asString) }
        }
    }
}
