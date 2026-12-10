package com.meteocool.ui.map.nativemap

import com.google.gson.Gson
import com.meteocool.shared.api.TileUrls

/**
 * The base map of the native map as a MapLibre style: meteocool's own vector
 * tiles (map.meteocool.com, Protomaps schema), drawn like core's light and dark
 * base maps (core's `src/map/basemap`), muted so the radar reads on top.
 *
 * Glyphs are bundled in the app's assets (Noto Sans, OFL), so the map asks no
 * third party for fonts and labels draw offline from the first frame on. Only
 * the ranges for Latin, Greek and Cyrillic and general punctuation are
 * bundled; other scripts draw no labels.
 *
 * The radar goes in under [FIRST_LABEL], so place names stay readable over it.
 */
object NativeMapStyle {

    const val BASEMAP_SOURCE = "basemap"
    const val FIRST_LABEL = "place-country"

    const val FONT = "Noto Sans Regular"
    const val FONT_BOLD = "Noto Sans Medium"

    const val ATTRIBUTION = "© OpenStreetMap contributors (ODbL) · DWD &amp; national radar networks · " +
        "Blitzortung.org (CC BY-SA 4.0) · meteocool"

    private data class Palette(
        val earth: String,
        val water: String,
        val waterway: String,
        val forest: String,
        val glacier: String,
        val highway: String,
        val majorRoad: String,
        val boundary: String,
        val building: String,
        val ink: String,
        val halo: String,
    )

    private val LIGHT = Palette(
        earth = "#f6f4f0", water = "#cfe0ec", waterway = "#bcd4e4", forest = "#e8eee2", glacier = "#f2f6f8",
        highway = "#e3ddd2", majorRoad = "#eae5db", boundary = "#9a958c", building = "#e9e5df",
        ink = "#1b1e23", halo = "rgba(255,255,255,0.85)",
    )

    private val DARK = Palette(
        earth = "#1c1f24", water = "#16232e", waterway = "#1a2a37", forest = "#1f2420", glacier = "#22262b",
        highway = "#33383f", majorRoad = "#2c3037", boundary = "#5c626b", building = "#25282d",
        ink = "#eef1f5", halo = "rgba(0,0,0,0.75)",
    )

    /** The style as JSON, light or [dark], with place names in [language] where the tiles have them. */
    fun json(dark: Boolean, language: String): String {
        val p = if (dark) DARK else LIGHT
        val style = mapOf(
            "version" to 8,
            "name" to if (dark) "meteocool dark" else "meteocool light",
            "glyphs" to "asset://glyphs/{fontstack}/{range}.pbf",
            "sources" to mapOf(
                BASEMAP_SOURCE to mapOf(
                    "type" to "vector",
                    "tiles" to listOf(TileUrls.BASEMAP),
                    "minzoom" to 0,
                    "maxzoom" to 15,
                    "attribution" to ATTRIBUTION,
                ),
            ),
            "layers" to baseLayers(p) + labelLayers(p, language),
        )
        return Gson().toJson(style)
    }

    private fun baseLayers(p: Palette): List<Map<String, Any>> = listOf(
        mapOf("id" to "background", "type" to "background", "paint" to mapOf("background-color" to p.earth)),
        fill("earth", "earth", p.earth),
        fill("forest", "landcover", p.forest, listOf("in", listOf("get", "kind"), listOf("literal", listOf("forest", "wood")))),
        fill("forest-landuse", "landuse", p.forest, listOf("in", listOf("get", "kind"), listOf("literal", listOf("forest", "wood")))),
        fill("glacier", "landcover", p.glacier, listOf("==", listOf("get", "kind"), "glacier")),
        fill("water", "water", p.water, listOf("==", listOf("geometry-type"), "Polygon")),
        mapOf(
            "id" to "waterway", "type" to "line", "source" to BASEMAP_SOURCE, "source-layer" to "water",
            "filter" to listOf("==", listOf("geometry-type"), "LineString"),
            "paint" to mapOf("line-color" to p.waterway, "line-width" to widthByZoom(0.8)),
        ),
        fill("buildings", "buildings", p.building).plus("minzoom" to 14),
        road("major-road", "major_road", p.majorRoad, 1.1),
        road("highway", "highway", p.highway, 1.6),
        mapOf(
            "id" to "boundary", "type" to "line", "source" to BASEMAP_SOURCE, "source-layer" to "boundaries",
            "filter" to listOf("in", listOf("get", "kind"), listOf("literal", listOf("country", "unrecognized_country"))),
            "paint" to mapOf("line-color" to p.boundary, "line-width" to 1.2, "line-dasharray" to listOf(6, 4)),
        ),
    )

    /**
     * Place names, from big to small. A small place shows only from its zoom on,
     * as on core's map: cities always, towns from 10, villages and suburbs from
     * 12, the rest from 13.
     */
    private fun labelLayers(p: Palette, language: String): List<Map<String, Any>> {
        val kindDetail = listOf("get", "kind_detail")
        return listOf(
            place(FIRST_LABEL, p, language, listOf("==", listOf("get", "kind"), "country"), 18, bold = true, maxzoom = 7),
            place("place-region", p, language, listOf("==", listOf("get", "kind"), "region"), 16, minzoom = 5, maxzoom = 9),
            place("place-city", p, language, locality(listOf("==", kindDetail, "city")), 13, bold = true),
            place("place-town", p, language, locality(listOf("==", kindDetail, "town")), 12, minzoom = 10),
            place(
                "place-village", p, language,
                locality(listOf("in", kindDetail, listOf("literal", listOf("village", "suburb", "quarter")))), 11, minzoom = 12,
            ),
            place(
                "place-other", p, language,
                locality(listOf("!", listOf("in", kindDetail, listOf("literal", listOf("city", "town", "village", "suburb", "quarter"))))),
                11, minzoom = 13,
            ),
        )
    }

    private fun locality(detail: List<Any>) = listOf("all", listOf("==", listOf("get", "kind"), "locality"), detail)

    private fun fill(id: String, sourceLayer: String, colour: String, filter: List<Any>? = null): Map<String, Any> =
        buildMap {
            put("id", id)
            put("type", "fill")
            put("source", BASEMAP_SOURCE)
            put("source-layer", sourceLayer)
            if (filter != null) put("filter", filter)
            put("paint", mapOf("fill-color" to colour))
        }

    private fun road(id: String, kind: String, colour: String, width: Double): Map<String, Any> = mapOf(
        "id" to id, "type" to "line", "source" to BASEMAP_SOURCE, "source-layer" to "roads",
        "filter" to listOf("==", listOf("get", "kind"), kind),
        "layout" to mapOf("line-cap" to "round", "line-join" to "round"),
        "paint" to mapOf("line-color" to colour, "line-width" to widthByZoom(width)),
    )

    /** Core's road widths: half the base at zoom 6, 2.2 times it at 14. */
    private fun widthByZoom(base: Double) =
        listOf("interpolate", listOf("exponential", 1.4), listOf("zoom"), 6, base * 0.5, 14, base * 2.2)

    private fun place(
        id: String,
        p: Palette,
        language: String,
        filter: List<Any>,
        size: Int,
        bold: Boolean = false,
        minzoom: Int = 0,
        maxzoom: Int = 24,
    ): Map<String, Any> = mapOf(
        "id" to id, "type" to "symbol", "source" to BASEMAP_SOURCE, "source-layer" to "places",
        "minzoom" to minzoom, "maxzoom" to maxzoom,
        "filter" to filter,
        "layout" to mapOf(
            "text-field" to listOf("coalesce", listOf("get", "name:$language"), listOf("get", "name")),
            "text-font" to listOf(if (bold) FONT_BOLD else FONT),
            "text-size" to size,
            "text-max-width" to 8,
            "symbol-sort-key" to listOf("coalesce", listOf("get", "min_zoom"), 20),
        ),
        "paint" to mapOf("text-color" to p.ink, "text-halo-color" to p.halo, "text-halo-width" to 1.2),
    )
}
