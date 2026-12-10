package com.meteocool.shared.api

import com.meteocool.shared.overlays.OverlayGeoJson
import com.meteocool.shared.radar.RadarFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant

/**
 * The read-only meteocool endpoints the native map draws from. Every call
 * returns null on any failure: the map keeps what it has and asks again on
 * its next round. The [client] should carry a disk cache; the backend's
 * cache headers then decide what goes out at all.
 */
class MeteocoolApi(
    private val client: OkHttpClient,
    private val api: HttpUrl = "https://api.meteocool.com".toHttpUrl(),
    private val data: HttpUrl = "https://data.meteocool.com".toHttpUrl(),
) {
    suspend fun radarFrames(): RadarFrames? =
        get(api.newBuilder().addPathSegments("v3/radar/timeseries").addQueryParameter("products", "merged").build())
            ?.let(RadarFrames::parse)

    suspend fun lightning(): LightningLayer? =
        get(api.newBuilder().addPathSegments("v3/lightning/layer").build())?.let(LightningLayer::parse)

    suspend fun motion(): MotionLayer? =
        get(api.newBuilder().addPathSegments("v3/motion/layer").build())?.let(MotionLayer::parse)

    /** The storms seen in the last [sinceSeconds] inside [bbox] (west, south, east, north), as map GeoJSON. */
    suspend fun storms(bbox: DoubleArray, nowSeconds: Long, sinceSeconds: Long = 60 * 60): String? {
        val url = data.newBuilder().addPathSegment("storms")
            .addQueryParameter("bbox", bbox.joinToString(",") { "%.2f".format(java.util.Locale.ROOT, it) })
            .addQueryParameter("since", Instant.ofEpochSecond(nowSeconds - sinceSeconds).toString())
            .build()
        return get(url)?.let { OverlayGeoJson.storms(it, nowSeconds) }
    }

    suspend fun mesocyclones(): String? =
        get(data.newBuilder().addPathSegments("mesocyclones/all/").build())?.let(OverlayGeoJson::mesocyclones)

    private suspend fun get(url: HttpUrl): String? = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        } catch (e: IOException) {
            null
        }
    }
}
