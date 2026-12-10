package com.meteocool.shared.overlays

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.meteocool.shared.asObjectOrNull
import com.meteocool.shared.bool
import com.meteocool.shared.double
import com.meteocool.shared.long
import com.meteocool.shared.obj
import com.meteocool.shared.parseJsonOrNull
import com.meteocool.shared.string
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * The storm and mesocyclone feeds as GeoJSON the map's layers draw directly:
 * every value a style needs (age fade, ring size) is worked out here, so the
 * style only reads properties.
 */
object OverlayGeoJson {

    /** A storm's colour by severity, 0 to 3, as core's storm layer has it. */
    val SEVERITY_COLOURS = listOf("#2f9e44", "#f0b429", "#e03131", "#9c36b5")

    /**
     * How strongly a storm is drawn by how long ago it was last seen: core's
     * fade, full for twenty minutes, then down in steps to a trace after an hour.
     */
    fun stormOpacity(ageSeconds: Long): Double = when {
        ageSeconds < 20 * 60 -> 1.0
        ageSeconds < 40 * 60 -> 0.6
        ageSeconds < 60 * 60 -> 0.35
        else -> 0.15
    }

    /**
     * `data.meteocool.com/storms` as points (`kind: "cell"`) and their tracks
     * (`kind: "path"`), each with `severity`, `hail` and `opacity`, at [nowSeconds].
     */
    fun storms(json: String, nowSeconds: Long): String {
        val root = parseJsonOrNull(json)?.asObjectOrNull()
        val features = JsonArray()
        val source = root?.get("features")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        for (element in source) {
            val feature = element.asObjectOrNull() ?: continue
            val geometry = feature.obj("geometry") ?: continue
            if (geometry.string("type") != "Point") continue
            val properties = feature.obj("properties") ?: JsonObject()
            val severity = (properties.long("severity") ?: 0).toInt().coerceIn(0, 3)
            val hail = properties.bool("hail") ?: false
            val lastSeen = properties.string("last_seen")?.let(::epochSeconds) ?: nowSeconds
            val opacity = stormOpacity((nowSeconds - lastSeen).coerceAtLeast(0))
            val id = properties.string("id") ?: feature.string("id") ?: ""

            properties.obj("path")?.takeIf { it.string("type") == "LineString" }?.let { path ->
                features.add(feature("path", path, id, severity, hail, opacity))
            }
            features.add(feature("cell", geometry, id, severity, hail, opacity))
        }
        return collection(features)
    }

    /**
     * `data.meteocool.com/mesocyclones/all/` as points. DWD's detections
     * (`kind: "meso"`) carry their ring's `radius` in px by intensity (core's
     * `mesoRadiusPx`); meteocool's own rotation signatures (`kind:
     * "rotation"`) theirs by rotational velocity, and whether they persist.
     */
    fun mesocyclones(json: String): String {
        val list = parseJsonOrNull(json)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        val features = JsonArray()
        for (element in list) {
            val entry = element.asObjectOrNull() ?: continue
            val lat = entry.double("lat") ?: continue
            val lon = entry.double("lon") ?: continue
            val properties = JsonObject()
            when (entry.string("source") ?: "dwd") {
                "dwd" -> {
                    properties.addProperty("kind", "meso")
                    properties.addProperty("radius", mesoRadiusPx(entry.double("intensity") ?: 1.0))
                }
                else -> {
                    val vrot = entry.double("vrot_m_s") ?: 5.0
                    properties.addProperty("kind", "rotation")
                    properties.addProperty("radius", 9 + 6 * ((vrot - 5) / 15).coerceIn(0.0, 1.0))
                    properties.addProperty("persistent", entry.bool("persistent") ?: false)
                }
            }
            features.add(JsonObject().apply {
                addProperty("type", "Feature")
                add("geometry", point(lon, lat))
                add("properties", properties)
            })
        }
        return collection(features)
    }

    /** Core's ring size: an icon 183 px wide, scaled by intensity class. */
    fun mesoRadiusPx(intensity: Double): Double {
        val size = when {
            intensity > 4 -> 55
            intensity > 3 -> 46
            intensity > 2 -> 38
            intensity > 1 -> 30
            else -> 22
        }
        return 183 * 0.2 * (size / 40.0) / 2
    }

    private fun feature(kind: String, geometry: JsonObject, id: String, severity: Int, hail: Boolean, opacity: Double) =
        JsonObject().apply {
            addProperty("type", "Feature")
            add("geometry", geometry)
            add("properties", JsonObject().apply {
                addProperty("kind", kind)
                addProperty("id", id)
                addProperty("severity", severity)
                addProperty("hail", hail)
                addProperty("opacity", opacity)
            })
        }

    private fun point(lon: Double, lat: Double) = JsonObject().apply {
        addProperty("type", "Point")
        add("coordinates", JsonArray().apply { add(lon); add(lat) })
    }

    private fun collection(features: JsonArray): String = JsonObject().apply {
        addProperty("type", "FeatureCollection")
        add("features", features)
    }.toString()

    private fun epochSeconds(iso: String): Long? = try {
        Instant.parse(iso).epochSecond
    } catch (e: DateTimeParseException) {
        null
    }
}
