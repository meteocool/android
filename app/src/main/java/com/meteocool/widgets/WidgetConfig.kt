package com.meteocool.widgets

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.meteocool.R
import com.meteocool.preferences.Prefs

enum class WidgetKind(@param:StringRes val title: Int) {
    RADAR(R.string.widget_radar),
    FORECAST(R.string.widget_forecast),
    CLOCK(R.string.widget_clock),
    PLACES(R.string.widget_places),
}
enum class WidgetRange(val past: Int, val ahead: Int) {
    @SerializedName("HOUR") HOUR(0, 12),
    @SerializedName("TWO_HOURS") TWO_HOURS(0, 24),
    @SerializedName("AROUND_NOW") AROUND_NOW(6, 18),
    @SerializedName("ALL") ALL(24, 24),
}

data class WidgetPlace(
    @SerializedName("name") val name: String,
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("longitude") val longitude: Double? = null,
) {
    val current: Boolean get() = latitude == null && longitude == null

    /** "Dresden" of "Dresden, Saxony, Germany": for where there is room for no more. */
    val shortName: String get() = name.substringBefore(',').trim().ifEmpty { name }
    fun valid(): Boolean = name.isNotBlank() && name.length <= 200 &&
        (current || (latitude != null && longitude != null && validCoordinate(latitude, longitude)))
}

data class WidgetConfig(
    @SerializedName("places") val places: List<WidgetPlace> = listOf(WidgetPlace("current")),
    @SerializedName("range") val range: WidgetRange = WidgetRange.TWO_HOURS,
    @SerializedName("zoom") val zoom: Double = 9.5,
    @SerializedName("overlay") val overlay: Int = 1,
    @SerializedName("threshold") val threshold: Int? = null,
    @SerializedName("dialHours") val dialHours: Int = 1,
) {
    companion object {
        const val MAX_PLACES = 6
        val zooms = listOf(11.0, 9.5, 8.0, 6.5)
        private val gson = Gson()
        fun encode(config: WidgetConfig): String = gson.toJson(config)

        /** Settings are private, but corrupted/restored data must not become an API coordinate. */
        fun decode(value: String?): WidgetConfig? = try {
            val json = JsonParser.parseString(value ?: "").asJsonObject
            val places = json.getAsJsonArray("places").map { element ->
                val place = element.asJsonObject
                WidgetPlace(place["name"].asString,
                    place["latitude"]?.takeUnless { it.isJsonNull }?.asDouble,
                    place["longitude"]?.takeUnless { it.isJsonNull }?.asDouble)
            }
            WidgetConfig(places, WidgetRange.valueOf(json["range"].asString), json["zoom"].asDouble,
                json["overlay"].asInt, json["threshold"]?.takeUnless { it.isJsonNull }?.asInt,
                json["dialHours"].asInt).takeIf {
                it.places.size in 1..MAX_PLACES && it.places.all(WidgetPlace::valid) && it.zoom in zooms &&
                    it.overlay in 0..2 && (it.threshold == null || it.threshold in Prefs.INTENSITIES) &&
                    it.dialHours in 1..2
            }
        } catch (_: RuntimeException) { null }
    }
}

fun validCoordinate(latitude: Double, longitude: Double): Boolean =
    latitude.isFinite() && longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0

/** How many places fit a widget of that height (layout/widget_places.xml) with a line under each name. */
fun visiblePlaceCount(heightDp: Float, fontScale: Float): Int =
    (placesHeight(heightDp, fontScale) / (31 * fontScale + 7)).toInt().coerceIn(1, WidgetConfig.MAX_PLACES)

/** How many lines fit under each name when the widget shows so many [places]. */
fun placeLines(heightDp: Float, fontScale: Float, places: Int): Int =
    if (placesHeight(heightDp, fontScale) / places >= 43 * fontScale + 2) 2 else 1

private fun placesHeight(heightDp: Float, fontScale: Float) = heightDp - 21 - 14 * fontScale

object WidgetStore {
    const val PREFERENCES = "widgets"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    fun load(context: Context, id: Int): WidgetConfig? = WidgetConfig.decode(prefs(context).getString(id.toString(), null))
    fun save(context: Context, id: Int, config: WidgetConfig) {
        prefs(context).edit { putString(id.toString(), WidgetConfig.encode(config)) }
    }
    fun delete(context: Context, id: Int) { prefs(context).edit { remove(id.toString()) } }
}
