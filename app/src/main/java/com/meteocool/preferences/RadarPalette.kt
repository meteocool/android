package com.meteocool.preferences

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.core.graphics.withClip
import kotlin.math.roundToInt

/** The radar map's colours, from [ColormapTables]. */
object RadarPalette {
    /** The colour bars run from drizzle on the left to hail on the right, in dBZ. */
    const val BAR_FROM_DBZ = 5.0
    const val BAR_TO_DBZ = 65.0

    /**
     * Where the page's legend strip starts: its own `LEGEND_FROM_DBZ`, in
     * `components/scales/RadarScaleLine.svelte`. Below it every palette only
     * fades in. It ends on the palette's last entry ([legendToDbz]).
     */
    const val LEGEND_FROM_DBZ = 5.0

    /** The dBZ of [palette]'s last entry, where the page's legend strip ends. Unknown palettes are Classic. */
    fun legendToDbz(palette: String): Double {
        val (leftPad, rgb) = ColormapTables.tables[palette] ?: ColormapTables.tables.getValue("classic")
        return (leftPad + rgb.size - 1) / 2.0 - 32.5
    }

    /** 0xRRGGBB of a reflectivity, or null below the palette's first entry. Unknown palettes are Classic. */
    fun colour(dbz: Double, palette: String): Int? {
        val (leftPad, rgb) = ColormapTables.tables[palette] ?: ColormapTables.tables.getValue("classic")
        // Half-up, as the map rounds (and as Swift's .toNearestOrAwayFromZero for these positive values).
        val index = ((dbz + 32.5) * 2).roundToInt()
        if (index < leftPad || rgb.isEmpty()) return null
        return rgb[minOf(index - leftPad, rgb.size - 1)]
    }
}

/**
 * A palette as a bar, drizzle to hail, for the colour map picker. Steps below
 * the palette's first entry stay transparent, as on the map; [outline] keeps
 * the pale low end visible on a light background. It runs over [fromDbz] to
 * [toDbz], the picker's range by default. A scale of its own, not
 * reflectivity, gives [colourAlong] instead: 0xAARRGGBB along the bar, 0 to 1.
 */
class ColorBarDrawable(
    private val palette: String,
    private val widthPx: Int,
    private val heightPx: Int,
    private val cornerPx: Float,
    outline: Int,
    private val fromDbz: Double = RadarPalette.BAR_FROM_DBZ,
    private val toDbz: Double = RadarPalette.BAR_TO_DBZ,
    private val colourAlong: ((Double) -> Int)? = null,
) : Drawable() {
    private val fill = Paint()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * (heightPx / 14f).coerceAtLeast(1f)
        color = outline
    }
    private val clip = Path()

    override fun getIntrinsicWidth() = widthPx
    override fun getIntrinsicHeight() = heightPx

    override fun draw(canvas: Canvas) {
        val box = RectF(bounds)
        val inset = stroke.strokeWidth / 2
        val outlineBox = RectF(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset)
        clip.reset()
        clip.addRoundRect(outlineBox, cornerPx, cornerPx, Path.Direction.CW)
        canvas.withClip(clip) {
            val steps = bounds.width().coerceAtLeast(1)
            for (step in 0 until steps) {
                val fraction = (step + 0.5) / steps
                fill.color = colourAlong?.invoke(fraction)
                    ?: RadarPalette.colour(fromDbz + fraction * (toDbz - fromDbz), palette)?.let { 0xFF000000.toInt() or it }
                    ?: continue
                drawRect(box.left + step, box.top, box.left + step + 1, box.bottom, fill)
            }
        }
        canvas.drawRoundRect(outlineBox, cornerPx, cornerPx, stroke)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        stroke.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
