package com.meteocool.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.meteocool.R

/**
 * The intensity bar chart of the forecast sheet: one bar per radar frame, a
 * dashed marker at now, the needle where the map is showing, and time labels
 * under it. Dragging over it scrubs the map; the sheet decides what a
 * position means.
 */
class ForecastChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Called with the touched position along the chart, 0 to 1. */
    var onScrub: ((Float) -> Unit)? = null

    private var bars: List<ForecastSummary.Bar> = emptyList()
    private var nowPosition = 0f
    private var labels: List<Pair<Float, String>> = emptyList()
    private var needle: Float? = null

    private val density = resources.displayMetrics.density
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_primary)
        strokeWidth = 1.5f * density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(4 * density, 3 * density), 0f)
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_on_surface)
        strokeWidth = 2 * density
    }
    private val dryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.map_outline) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_on_surface_variant)
        textSize = 11 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val bar = RectF()

    fun show(bars: List<ForecastSummary.Bar>, nowPosition: Float, labels: List<Pair<Float, String>>) {
        this.bars = bars
        this.nowPosition = nowPosition
        this.labels = labels
        invalidate()
    }

    /** Where the map is showing, or null while it follows the newest observation. */
    fun setNeedle(position: Float?) {
        if (needle == position) return
        needle = position
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (bars.isEmpty()) return
        val labelHeight = textPaint.textSize + 6 * density
        val chartBottom = height - labelHeight
        val slot = width.toFloat() / bars.size
        val gap = (slot * 0.2f).coerceAtMost(2 * density)
        val minimum = 2 * density
        bars.forEachIndexed { index, item ->
            val colour = RainIntensity.colour(item.dbz)
            val left = index * slot + gap / 2
            val right = (index + 1) * slot - gap / 2
            if (colour == null) {
                bar.set(left, chartBottom - minimum, right, chartBottom)
                canvas.drawRoundRect(bar, minimum / 2, minimum / 2, dryPaint)
            } else {
                barPaint.color = colour
                val top = (chartBottom - RainIntensity.height(item.dbz) * chartBottom).coerceAtMost(chartBottom - minimum)
                bar.set(left, top, right, chartBottom)
                canvas.drawRoundRect(bar, 2 * density, 2 * density, barPaint)
            }
        }
        val nowX = nowPosition * width
        canvas.drawLine(nowX, 0f, nowX, chartBottom, nowPaint)
        needle?.let { canvas.drawLine(it * width, 0f, it * width, chartBottom, needlePaint) }
        val baseline = height - 4 * density
        labels.forEach { (position, text) ->
            val half = textPaint.measureText(text) / 2
            canvas.drawText(text, (position * width).coerceIn(half, width - half), baseline, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || bars.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The sheet would take the drag as its own.
                parent?.requestDisallowInterceptTouchEvent(true)
                scrubTo(event.x)
            }
            MotionEvent.ACTION_MOVE -> scrubTo(event.x)
            MotionEvent.ACTION_UP -> {
                scrubTo(event.x)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun scrubTo(x: Float) {
        if (width > 0) onScrub?.invoke((x / width).coerceIn(0f, 1f))
    }
}
