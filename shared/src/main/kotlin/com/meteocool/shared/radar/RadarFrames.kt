package com.meteocool.shared.radar

import com.google.gson.JsonObject
import com.meteocool.shared.parseJsonOrNull
import com.meteocool.shared.asObjectOrNull
import com.meteocool.shared.long
import com.meteocool.shared.obj
import com.meteocool.shared.string

/** One radar frame the map can draw: its step on the five-minute grid, and the tiles that show it. */
data class RadarFrame(
    /** The frame's step, unix seconds, as the sheet's player counts. */
    val step: Long,
    val tileId: String,
    /** When the radars measured it, unix seconds; a nowcast's is the observation it started from. */
    val upstreamTime: Long,
    val forecast: Boolean,
)

/**
 * The frames of `/v3/radar/timeseries?products=merged`, oldest first.
 *
 * The observed steps are the merged European composite (`products.merged`).
 * The steps after the newest of them come from the timeseries' own `frames`,
 * DWD's nowcast, which only covers Germany: there is no merged forecast.
 * Frames in an encoding the app cannot colour are left out.
 */
data class RadarFrames(val frames: List<RadarFrame>) {

    /** The newest observed step, or null with none: what the chip and the sheet start from. */
    val newestObservation: Long? get() = frames.lastOrNull { !it.forecast }?.step

    /** The newest observed frame: what the map shows while the player is off. */
    val latest: RadarFrame? get() = frames.lastOrNull { !it.forecast }

    /**
     * The frame to show for [step]: the one on it, else the nearest one
     * before it, else the first. Null only with no frames at all.
     */
    fun at(step: Long): RadarFrame? =
        frames.lastOrNull { it.step <= step } ?: frames.firstOrNull()

    companion object {
        val EMPTY = RadarFrames(emptyList())

        fun parse(json: String): RadarFrames {
            val root = parseJsonOrNull(json).asObjectOrNull() ?: return EMPTY
            val merged = root.obj("products")?.obj("merged")
            val observed = frameMap(merged, forecast = false)
            val newest = observed.keys.maxOrNull()
            val forecast = frameMap(root.obj("frames"), forecast = true)
                .filterValues { it.forecast }
                .filterKeys { newest == null || it > newest }
            return RadarFrames((observed + forecast).values.sortedBy { it.step })
        }

        private fun frameMap(frames: JsonObject?, forecast: Boolean): Map<Long, RadarFrame> {
            frames ?: return emptyMap()
            return frames.entrySet().mapNotNull { (key, value) ->
                val step = key.toLongOrNull() ?: return@mapNotNull null
                val frame = value.asObjectOrNull() ?: return@mapNotNull null
                val values = frame.obj("values")
                val tileId = values?.string("tile_id") ?: frame.string("tile_id") ?: return@mapNotNull null
                if (values?.string("encoding") != RadarLut.ENCODING) return@mapNotNull null
                val source = frame.string("source")
                // In the timeseries' own frames, observations are DWD's alone; only its nowcast is wanted there.
                val isForecast = forecast && source != null && source != "observation"
                step to RadarFrame(step, tileId, frame.long("upstream_time") ?: step, isForecast)
            }.toMap()
        }
    }
}
