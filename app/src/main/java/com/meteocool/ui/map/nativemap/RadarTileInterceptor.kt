package com.meteocool.ui.map.nativemap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.meteocool.shared.api.TileUrls
import com.meteocool.shared.radar.RadarLut
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream

/**
 * Colours the radar's value tiles on the phone.
 *
 * The backend serves each radar frame as grayscale PNGs whose byte is the dBZ
 * (`rvp6-u8`). The map asks for them with a `mc_palette` marker on the URL; this
 * strips the marker, so the cache holds one raw tile whatever the palette, and
 * paints the tile with [RadarLut] before MapLibre sees it. Everything else
 * passes untouched.
 */
class RadarTileInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val palette = request.url.queryParameter(TileUrls.PALETTE_PARAM) ?: return chain.proceed(request)
        val raw = request.newBuilder()
            .url(request.url.newBuilder().removeAllQueryParameters(TileUrls.PALETTE_PARAM).build())
            .build()
        val response = chain.proceed(raw)
        if (!response.isSuccessful) return response
        val body = response.body ?: return response
        val bytes = body.bytes()
        val painted = paint(bytes, palette) ?: bytes
        return response.newBuilder()
            .request(request)
            .removeHeader("Content-Length")
            .body(painted.toResponseBody(PNG))
            .build()
    }

    private fun paint(png: ByteArray, palette: String): ByteArray? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = false
        }
        val source = BitmapFactory.decodeByteArray(png, 0, png.size, options) ?: return null
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        source.recycle()
        RadarLut.paint(pixels, RadarLut.forPalette(palette))
        val painted = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream(png.size * 2)
        painted.compress(Bitmap.CompressFormat.PNG, 100, out)
        painted.recycle()
        return out.toByteArray()
    }

    private companion object {
        val PNG = "image/png".toMediaType()
    }
}
