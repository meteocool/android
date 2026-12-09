package com.meteocool.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.RangeInfoCompat
import com.meteocool.R

/**
 * The intensity bar chart of the forecast sheet, which is also its scrubber:
 * one bar per radar frame, a dashed marker at now, the needle on the frame the
 * map shows (with that frame's time while it is not live), and time labels
 * under it. Dragging over it picks a frame; the sheet decides what that does.
 *
 * Screen readers get it as a seek bar over the frames, with the frame named
 * by [setNeedle]'s description and the scroll actions stepping through them.
 */
class ForecastChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Called with the frame (the bar) a drag or a screen reader picked. */
    var onSeek: ((Int) -> Unit)? = null

    private var bars: List<ForecastSummary.Bar> = emptyList()
    private var nowPosition = 0f
    private var labels: List<Pair<Float, String>> = emptyList()
    private var needle: Float? = null
    private var needleLabel: String? = null

    /** The bar the needle is on, for screen readers. */
    private var selected: Int? = null

    /** The last bar a drag picked, so a drag reports each bar once. */
    private var dragged: Int? = null
    private var palette = "classic"
    private var firstForecastBar = Int.MAX_VALUE

    private val density = resources.displayMetrics.density
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // The page's colours are fixed, whatever the sheet's surface is: a hairline in the text colour keeps the palette's pale
    // ends visible on the light sheet and its dark blues on the dark one.
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1 * density
        color = ColorUtils.setAlphaComponent(ContextCompat.getColor(context, R.color.map_on_surface), EDGE_ALPHA)
    }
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
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_surface)
        textSize = 11 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bar = RectF()
    private val pill = RectF()

    init {
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val at = selected ?: return
                if (bars.size < 2) return
                info.className = SeekBar::class.java.name
                info.rangeInfo = RangeInfoCompat.obtain(RangeInfoCompat.RANGE_TYPE_INT, 0f, bars.lastIndex.toFloat(), at.toFloat())
                if (!isEnabled) return
                if (at > 0) info.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                if (at < bars.lastIndex) info.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityActionCompat.ACTION_SET_PROGRESS)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                val at = selected
                if (!isEnabled || at == null || bars.size < 2) return super.performAccessibilityAction(host, action, args)
                val target = when (action) {
                    AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> at + 1
                    AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> at - 1
                    android.R.id.accessibilityActionSetProgress ->
                        args?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.toInt() ?: return false
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                if (target !in bars.indices) return false
                onSeek?.invoke(target)
                return true
            }
        })
    }

    /**
     * [palette] is the radar colour map the bars are coloured with; the bars from [firstForecastBar] on are the
     * forecast, which the page draws fainter than the observations.
     */
    fun show(
        bars: List<ForecastSummary.Bar>,
        nowPosition: Float,
        labels: List<Pair<Float, String>>,
        palette: String,
        firstForecastBar: Int?,
    ) {
        this.bars = bars
        this.palette = palette
        this.firstForecastBar = firstForecastBar ?: Int.MAX_VALUE
        this.nowPosition = nowPosition
        this.labels = labels
        invalidate()
    }

    /**
     * The needle on bar [index], at [position] along the chart, with [label] over it (null while live, when
     * the needle only marks where a drag starts from). [description] names the frame for screen readers.
     * A null [index] takes the needle away.
     */
    fun setNeedle(index: Int?, position: Float?, label: String?, description: String?) {
        ViewCompat.setStateDescription(this, description)
        if (selected == index && needle == position && needleLabel == label) return
        selected = index
        needle = position
        needleLabel = label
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
            val colour = ForecastColours.bar(item.dbz, palette, forecast = index >= firstForecastBar)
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
                canvas.drawRoundRect(bar, 2 * density, 2 * density, edgePaint)
            }
        }
        val nowX = nowPosition * width
        canvas.drawLine(nowX, 0f, nowX, chartBottom, nowPaint)
        needle?.let { drawNeedle(canvas, it * width, chartBottom) }
        val baseline = height - 4 * density
        labels.forEach { (position, text) ->
            val half = textPaint.measureText(text) / 2
            canvas.drawText(text, (position * width).coerceIn(half, width - half), baseline, textPaint)
        }
    }

    /** The needle, a knob on top while live, and the frame's time in a pill on top while it is not. */
    private fun drawNeedle(canvas: Canvas, x: Float, chartBottom: Float) {
        val label = needleLabel
        if (label == null) {
            val radius = 4 * density
            canvas.drawLine(x, radius, x, chartBottom, needlePaint)
            canvas.drawCircle(x, radius, radius, needlePaint)
            return
        }
        val padding = 6 * density
        val half = labelPaint.measureText(label) / 2 + padding
        val top = 0f
        val bottom = labelPaint.textSize + 2 * 3 * density
        val centre = x.coerceIn(half, (width - half).coerceAtLeast(half))
        pill.set(centre - half, top, centre + half, bottom)
        canvas.drawLine(x, bottom, x, chartBottom, needlePaint)
        canvas.drawRoundRect(pill, bottom / 2, bottom / 2, needlePaint)
        val baseline = (top + bottom) / 2 - (labelPaint.descent() + labelPaint.ascent()) / 2
        canvas.drawText(label, centre, baseline, labelPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || bars.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The sheet would take the drag as its own.
                parent?.requestDisallowInterceptTouchEvent(true)
                dragged = null
                scrubTo(event.x)
            }
            MotionEvent.ACTION_MOVE -> scrubTo(event.x)
            MotionEvent.ACTION_UP -> {
                scrubTo(event.x)
                dragged = null
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> dragged = null
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun scrubTo(x: Float) {
        if (width <= 0 || bars.isEmpty()) return
        val index = barAt(x, width, bars.size)
        if (index == dragged) return
        dragged = index
        onSeek?.invoke(index)
    }

    companion object {
        /** About a third: an edge, not an outline. */
        private const val EDGE_ALPHA = 90

        /** The bar under [x] on a chart [width] wide with [count] bars, the ends included. */
        fun barAt(x: Float, width: Int, count: Int): Int = (x / width * count).toInt().coerceIn(0, count - 1)
    }
}
