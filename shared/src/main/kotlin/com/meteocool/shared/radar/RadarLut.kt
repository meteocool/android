package com.meteocool.shared.radar

/**
 * The palette maths of the native map's radar layer.
 *
 * The backend serves each radar frame as value tiles: 8-bit grayscale PNGs
 * whose byte is the reflectivity, `(dBZ + 32.5) * 2` (encoding [ENCODING]).
 * The app colours them itself, as core does on the GPU (`rvp6Table` in
 * `src/lib/rvp6.ts`): a 256-entry table per palette, looked up per pixel.
 */
object RadarLut {
    /** The only value encoding the radar layer can draw. */
    const val ENCODING = "rvp6-u8"

    private val cache = mutableMapOf<String, IntArray>()

    /**
     * The 256 colours of [palette] as 0xAARRGGBB, by byte. Byte 0 is "no
     * echo" and 255 "no data": both transparent. Every byte below the
     * palette's first entry is transparent, every byte past its last takes
     * the last. Unknown palettes are Classic.
     */
    fun forPalette(palette: String): IntArray = synchronized(cache) {
        cache.getOrPut(palette) { build(palette) }
    }

    private fun build(palette: String): IntArray {
        val (leftPad, rgba) = RadarColormaps.tables[palette] ?: RadarColormaps.tables.getValue("classic")
        return IntArray(256) { byte ->
            when {
                byte == 0 || byte == 255 || rgba.isEmpty() -> 0
                byte < leftPad -> 0
                else -> rgba[minOf(byte - leftPad, rgba.size - 1)]
            }
        }
    }

    /** The byte of a reflectivity, as the tiles store it. */
    fun byteOf(dbz: Double): Int = Math.round((dbz + 32.5) * 2).toInt().coerceIn(0, 255)

    /** The reflectivity of a byte. */
    fun dbzOf(byte: Int): Double = byte / 2.0 - 32.5

    /**
     * Colours decoded tile pixels in place. Each pixel arrives as
     * 0xAARRGGBB of the grayscale tile: its red channel is the byte, its
     * alpha what is left of it after a cut (fully opaque almost everywhere),
     * which scales the palette's own alpha.
     */
    fun paint(pixels: IntArray, lut: IntArray) {
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val kept = pixel ushr 24
            val colour = lut[(pixel shr 16) and 0xFF]
            pixels[i] = when {
                kept == 0 || colour == 0 -> 0
                kept == 255 -> colour
                else -> {
                    val alpha = ((colour ushr 24) * kept + 127) / 255
                    (alpha shl 24) or (colour and 0xFFFFFF)
                }
            }
        }
    }
}
