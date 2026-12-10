package com.meteocool.ui.map.nativemap

import android.content.Context
import com.meteocool.network.UserAgent
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The one HTTP client of the native map, shared by MapLibre's tile loads and the
 * map's own API calls: one disk cache, one connection pool, the app's user
 * agent, and the radar colouring ([RadarTileInterceptor]).
 *
 * Radar and lightning tiles are immutable and say so, so the cache spares the
 * backend every frame the player shows again.
 */
object NativeMapHttp {

    private const val CACHE_BYTES = 64L * 1024 * 1024

    @Volatile
    private var client: OkHttpClient? = null

    fun client(context: Context): OkHttpClient = client ?: synchronized(this) {
        client ?: OkHttpClient.Builder()
            .cache(Cache(File(context.applicationContext.cacheDir, "native-map-http"), CACHE_BYTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", UserAgent.value).build())
            }
            .addInterceptor(RadarTileInterceptor())
            .build()
            .also { client = it }
    }
}
