package com.meteocool.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.preferences.RadarPalette
import com.meteocool.weather.RainForecast
import java.util.Date
import kotlin.math.max
import kotlin.math.min

/** Absolute times keep a launcher-delayed update from presenting an old countdown as current. */
object WidgetGraphics {
    fun time(context: Context, seconds: Long): String = DateFormat.getTimeFormat(context).format(Date(seconds * 1000))
    fun timestamp(context: Context, seconds: Long): String =
        DateFormat.getDateFormat(context).format(Date(seconds * 1000)) + " " + time(context, seconds)

    fun summary(context: Context, forecast: RainForecast, now: Long): String = when (val phase = forecast.phase(now)) {
        is RainForecast.Phase.Raining -> phase.end?.let { context.getString(R.string.widget_rain_until, time(context, it)) }
            ?: context.getString(R.string.widget_rain_continues)
        is RainForecast.Phase.Approaching -> context.getString(R.string.widget_rain_at, time(context, phase.arrival))
        RainForecast.Phase.Dry -> context.getString(R.string.widget_dry_through, time(context, forecast.at(forecast.dbz.lastIndex)))
        RainForecast.Phase.Unavailable -> context.getString(R.string.widget_unavailable)
    }

    fun chart(context: Context, forecast: RainForecast, range: WidgetRange): Bitmap {
        val width = 480
        val height = 140
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shown = shown(forecast, range)
        val start = shown.first
        val end = shown.last + 1
        val count = (end - start).coerceAtLeast(1)
        val base = height - 28f
        val step = width.toFloat() / count
        drawBars(context, canvas, forecast, shown, step, base)
        paint.color = Color.WHITE
        paint.strokeWidth = 2f
        val nowX = (forecast.observed - start) * step
        canvas.drawLine(nowX, 0f, nowX, base, paint)
        paint.textSize = 20f
        canvas.drawText(time(context, forecast.at(start)), 0f, height - 3f, paint)
        val endText = time(context, forecast.at((end - 1).coerceAtLeast(start)))
        canvas.drawText(endText, width - paint.measureText(endText), height - 3f, paint)
        return bitmap
    }

    /** The bars alone, for a layout to stretch over its room: a line marks now where the [range] starts earlier. */
    fun bars(context: Context, forecast: RainForecast, range: WidgetRange, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val shown = shown(forecast, range)
        val step = width.toFloat() / shown.count().coerceAtLeast(1)
        drawBars(context, canvas, forecast, shown, step, height.toFloat())
        if (range.past > 0) {
            val nowX = (forecast.observed - shown.first) * step
            canvas.drawLine(nowX, 0f, nowX, height.toFloat(), Paint().apply { color = Color.WHITE; strokeWidth = 4f })
        }
        return bitmap
    }

    /** The steps of [forecast] a chart of [range] shows. */
    fun shown(forecast: RainForecast, range: WidgetRange): IntRange =
        max(0, forecast.observed - range.past) until min(forecast.dbz.size, forecast.observed + range.ahead)

    /** Whether a chart of [range] would show anything but a flat line. */
    fun anyRain(forecast: RainForecast, range: WidgetRange): Boolean = shown(forecast, range).any { (forecast.dbz[it] ?: 0.0) > 0 }

    private fun drawBars(context: Context, canvas: Canvas, forecast: RainForecast, shown: IntRange, step: Float, base: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (index in shown) {
            val dbz = forecast.dbz[index]
            val left = (index - shown.first) * step
            if (dbz == null) {
                paint.color = Color.LTGRAY
                canvas.drawLine(left, base - 10, left + step - 1, base, paint)
                continue
            }
            paint.color = RadarPalette.colour(dbz, context.app.prefs.radarColorMapping)?.let { it or Color.BLACK } ?: 0xFF6D7582.toInt()
            paint.alpha = if (dbz >= forecast.threshold) 255 else 140
            val barHeight = if (dbz <= 0) 2f else (dbz.coerceIn(0.0, 60.0) / 60 * (base - 4)).toFloat().coerceAtLeast(3f)
            canvas.drawRect(left + 1, base - barHeight, left + step - 1, base, paint)
        }
    }

    /**
     * The rain clock: a square picture of [size] pixels, the dial all round it and, inside the dial, the [place],
     * its [status], and when the dial starts and how far it reaches. Without a [forecast] the dial is empty.
     */
    fun clock(context: Context, forecast: RainForecast?, hours: Int, place: String, status: String, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val count = hours * 12
        val sweep = 360f / count
        val margin = size * 0.075f
        val bounds = RectF(margin, margin, size - margin, size - margin)
        for (offset in 0 until count) {
            val dbz = forecast?.let { it.dbz.getOrNull(it.observed + offset) }
            paint.color = dbz?.let { RadarPalette.colour(it, context.app.prefs.radarColorMapping) }?.let { it or Color.BLACK }
                ?: 0xFF6D7582.toInt()
            paint.strokeWidth = size * if (forecast != null && dbz != null && dbz >= forecast.threshold) 0.07f else 0.03f
            canvas.drawArc(bounds, -90 + offset * sweep + 1f, sweep - 2f, false, paint)
        }
        val text = SpannableStringBuilder()
        text.append(place, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.append('\n').append(status, RelativeSizeSpan(0.9f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (forecast != null) {
            val from = text.append('\n').length
            text.append(time(context, forecast.at(forecast.observed))).append(" · ")
                .append(context.getString(R.string.widget_clock_hours, hours))
            text.setSpan(RelativeSizeSpan(0.8f), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(0xFFBEC8D4.toInt()), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = insideDial(text, size * 0.365f, size * 0.1f)
        canvas.translate((size - layout.width) / 2f, (size - layout.height) / 2f)
        layout.draw(canvas)
        return bitmap
    }

    /** [text] centred in lines, as large as fits a circle of [radius]: [largest] pixels, or smaller for a longer one. */
    private fun insideDial(text: CharSequence, radius: Float, largest: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        var layout: StaticLayout
        var scale = 1f
        while (true) {
            paint.textSize = largest * scale
            // The narrower the lines, the more of them: the widest block of them that is inside the circle.
            for (width in WIDTHS) {
                layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (radius * width).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                    .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED).build()
                val widest = (0 until layout.lineCount).maxOf(layout::getLineWidth)
                // A word wider than the lines is broken anywhere: smaller text keeps it whole.
                val whole = (1 until layout.lineCount).all { !text[layout.getLineStart(it) - 1].isLetterOrDigit() }
                if (scale <= SMALLEST || (whole && insideCircle(widest, layout.height.toFloat(), radius))) return layout
            }
            scale -= 0.05f
        }
    }

    private val WIDTHS = listOf(1.85f, 1.7f, 1.55f, 1.4f)
    private const val SMALLEST = 0.5f
}

/** Whether a block [width] by [height] with its middle on a circle's fits in it. */
fun insideCircle(width: Float, height: Float, radius: Float): Boolean = width * width + height * height <= 4 * radius * radius

/** What to leave free at the sides and at the ends of [width] by [height] for a square in its middle. */
fun squareMargins(width: Float, height: Float): Pair<Float, Float> {
    val side = minOf(width, height)
    return Pair((width - side) / 2, (height - side) / 2)
}

/** The pixels a side of the rain clock's picture, for a square [sideDp] wide: sharp, but never more than a launcher takes. */
fun dialPixels(sideDp: Float, density: Float): Int = (sideDp * density).toInt().coerceIn(200, 640)
