package com.meteocool.shared.api

import com.meteocool.shared.parseJsonOrNull
import com.meteocool.shared.asObjectOrNull
import com.meteocool.shared.long
import com.meteocool.shared.string

/**
 * The newest lightning tiles, from `/v3/lightning/layer`. Each tile set is
 * its own MVT source; the layer inside the tiles is named after [tileId]
 * without its dashes ([sourceLayer]), and each strike carries `time_wall`,
 * unix seconds.
 */
data class LightningLayer(val tileId: String, val processedTime: Long, val mostRecentStrike: Long?) {
    val sourceLayer: String get() = tileId.replace("-", "")

    companion object {
        fun parse(json: String): LightningLayer? {
            val root = parseJsonOrNull(json).asObjectOrNull() ?: return null
            val tileId = root.string("tile_id") ?: return null
            return LightningLayer(tileId, root.long("processed_time") ?: 0, root.long("most_recent_strike"))
        }
    }
}

/**
 * The newest rain motion field, from `/v3/motion/layer`: MVT points in the
 * layer `motion`, each with its eastward and northward speed `e` and `n` in
 * km/h, and the `level` (10 - zoom) it belongs to.
 */
data class MotionLayer(val tileId: String, val validAt: Long) {
    companion object {
        const val SOURCE_LAYER = "motion"

        fun parse(json: String): MotionLayer? {
            val root = parseJsonOrNull(json).asObjectOrNull() ?: return null
            val tileId = root.string("tile_id") ?: return null
            return MotionLayer(tileId, root.long("valid_at") ?: 0)
        }
    }
}

/** Where the map's tiles are, as MapLibre URL templates. */
object TileUrls {
    const val ASSETS = "https://assets.meteocool.com/meteoradar"

    /** Base map vector tiles, Protomaps schema, up to zoom 15. */
    const val BASEMAP = "https://map.meteocool.com/20260104/{z}/{x}/{y}.mvt"

    /**
     * Query parameter that marks a radar value tile for the app's colouring
     * interceptor, with the palette to colour it in. The interceptor takes it
     * off again before the request leaves the app.
     */
    const val PALETTE_PARAM = "mc_palette"

    /** A radar frame's value tiles, in TMS rows (`scheme: tms`), 512 px, zoom 3 to 9. */
    fun radar(tileId: String, palette: String): String = "$ASSETS/$tileId/{z}/{x}/{y}.png?$PALETTE_PARAM=$palette"

    fun lightning(tileId: String): String = "$ASSETS/$tileId/{z}/{x}/{y}.pbf"

    fun motion(tileId: String): String = "$ASSETS/$tileId/{z}/{x}/{y}.pbf"
}
