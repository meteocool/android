package com.meteocool.ui.map

import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * How the forecast sheet's colour bar names its colours, as the page's own
 * legend does (core's `components/scales/`).
 *
 * The reflectivity products say what the colours are in pictograms (drizzle,
 * rain, heavy rain, hail) or in dBZ, whichever the page setting
 * `radarLegendUnit` holds; tapping the bar switches it, as tapping the page's
 * strip does. Echo tops and VIL are not reflectivity: they are drawn in a
 * palette of their own whatever the reader's palette is, and named in km or
 * kg/m² ([ColumnScale]), with no pictograms.
 */
enum class LegendUnit(val setting: String) {
    PICTOGRAM("pictogram"),
    DBZ("dbz"),
    ;

    /** The other one, which a tap on the bar switches to. */
    fun toggled(): LegendUnit = if (this == DBZ) PICTOGRAM else DBZ

    /** The settings that make the page's legend, and the sheet's, name the colours this way. */
    fun settings(): Map<String, String> = mapOf(SETTING to setting)

    companion object {
        const val SETTING = "radarLegendUnit"

        /** As core reads it: anything but `dbz` is pictograms, its default. */
        fun fromSetting(value: String?): LegendUnit = if (value == DBZ.setting) DBZ else PICTOGRAM

        /** The setting as a JSON string; null without the settings API. Written for WebViews too old for `?.`. */
        val READ_SCRIPT = "(function(){var s=window.settings;if(!s||!s.getString)return null;" +
            "return s.getString(\"$SETTING\",\"${PICTOGRAM.setting}\");})()"

        /** Reads the answer to [READ_SCRIPT]; no answer is the default. */
        fun fromScriptResult(result: String?): LegendUnit {
            val json = try {
                result?.let { JsonParser.parseString(it) }
            } catch (e: JsonSyntaxException) {
                null
            }
            return fromSetting(json?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString)
        }
    }
}

/**
 * An echo top's or VIL's own scale, as core's `lib/columnValues.ts` has it:
 * each colour (0xAARRGGBB) at its value, the stops spaced evenly along the
 * bar, a value between two coloured between them.
 */
class ColumnScale private constructor(
    /** What follows the last value, untranslated as on the page. */
    val unit: String,
    val stops: List<Pair<Double, Int>>,
) {
    val min: Double get() = stops.first().first
    val max: Double get() = stops.last().first

    /** The colour [fraction] (0 to 1) of the way along the bar. */
    fun colourAlong(fraction: Double): Int {
        val along = fraction.coerceIn(0.0, 1.0) * (stops.size - 1)
        val at = minOf(floor(along).toInt(), stops.size - 2)
        return mix(stops[at].second, stops[at + 1].second, along - at)
    }

    companion object {
        /** Viridis from its second tenth, 0 to 16 km above sea level; the lowest 2 km fade in. */
        val ECHO_TOP = ColumnScale(
            "km",
            listOf(
                0.0 to argb("#414487", 128),
                2.0 to argb("#355f8d"),
                4.0 to argb("#2a788e"),
                6.0 to argb("#21918c"),
                8.0 to argb("#22a884"),
                10.0 to argb("#44bf70"),
                12.0 to argb("#7ad151"),
                14.0 to argb("#bddf26"),
                16.0 to argb("#fde725"),
            ),
        )

        /** Plasma, 0.5 to 70 kg/m², its stops closest at the low end. */
        val VIL = ColumnScale(
            "kg/m²",
            listOf(
                0.5 to argb("#0d0887", 128),
                1.0 to argb("#41049d", 200),
                2.0 to argb("#6a00a8"),
                4.0 to argb("#8f0da4"),
                7.0 to argb("#b12a90"),
                10.0 to argb("#cc4778"),
                15.0 to argb("#e16462"),
                20.0 to argb("#f2844b"),
                30.0 to argb("#fca636"),
                45.0 to argb("#fcce25"),
                70.0 to argb("#f0f921"),
            ),
        )

        /** The scale [product] is drawn in, or null for a reflectivity product, which is in the reader's palette. */
        fun of(product: RadarProduct?): ColumnScale? = when (product) {
            RadarProduct.ECHOTOP18, RadarProduct.ECHOTOP45, RadarProduct.ECHOTOP50 -> ECHO_TOP
            RadarProduct.VIL -> VIL
            else -> null
        }

        private fun argb(hex: String, alpha: Int = 255): Int = (alpha shl 24) or hex.removePrefix("#").toInt(16)

        private fun mix(from: Int, to: Int, f: Double): Int {
            var out = 0
            for (shift in listOf(24, 16, 8, 0)) {
                val a = (from ushr shift) and 0xff
                val b = (to ushr shift) and 0xff
                out = out or (((a + f * (b - a)).roundToInt() and 0xff) shl shift)
            }
            return out
        }
    }
}
