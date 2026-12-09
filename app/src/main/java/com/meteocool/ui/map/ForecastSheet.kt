package com.meteocool.ui.map

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.meteocool.R
import com.meteocool.databinding.ForecastSheetBinding
import com.meteocool.preferences.ColorBarDrawable
import com.meteocool.preferences.Prefs
import com.meteocool.preferences.RadarPalette
import java.text.NumberFormat
import kotlin.math.roundToInt

/**
 * The forecast sheet over the map: what the rain is about to do, a chart of
 * it, and the play button and scrubber that move the page's radar through
 * the same frames. The chart is the scrubber; the slider stands in for it
 * while there is no forecast to chart.
 *
 * The sheet draws what it is given ([show]) and tells its [Host] what to do
 * with the map; it owns the play timer, the collapsed or expanded state
 * (kept in [Prefs.forecastSheetCollapsed]) and where the sheet's top edge is,
 * which the buttons above it follow.
 */
class ForecastSheet(
    private val views: ForecastSheetBinding,
    private val prefs: Prefs,
    private val texts: MapTexts,
    private val host: Host,
) {
    interface Host {
        /** Runs these on the page's radar. */
        fun run(commands: List<ForecastPlayback.Command>)

        /** The frame the map is showing, or null while it follows the newest observation. */
        fun shownFrame(step: Long?)

        fun share()

        fun alertMe()

        /** The reader wants to see the radar further back than the sheet's frames go: pick a moment in the archive. */
        fun openArchive()

        /** Back from the archive to the live map. */
        fun leaveArchive()

        /** The sheet's top edge moved: while dragging, and when its content changed height. */
        fun edgeMoved()

        /** The reader tapped the reflectivity legend: switch it between pictograms and dBZ, on the page too. */
        fun toggleLegendUnit()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val playback = ForecastPlayback()
    private val behavior = BottomSheetBehavior.from(views.root)
    private val basePadding = views.root.paddingBottom

    private var state: ForecastState = ForecastState.NoLocation
    private var place: String? = null
    private var summary: ForecastSummary? = null
    private var newestObservation: Long? = null

    /** The past window the map is open in, or null while it is live; its frames replace the forecast's. */
    private var archive: RadarArchive.Window? = null

    /** Where the newest observation is among the steps, which is what the map shows while it is live. */
    private var liveIndex: Int? = null
    private var mapReady = false
    private var peekPending = false
    private var legendProduct: RadarProduct? = null
    private var legendUnit = LegendUnit.PICTOGRAM

    /** What the legend was last drawn for (palette, product and unit), so a render with the same skips the redraw. */
    private var legendDrawn: Triple<String, RadarProduct?, LegendUnit>? = null

    private val tick = object : Runnable {
        override fun run() {
            send(playback.tick())
            syncPlayback()
            if (playback.playing) handler.postDelayed(this, STEP_MILLIS)
        }
    }

    val view: View get() = views.root

    /** Whether the sheet is up and fully open. */
    val expanded: Boolean get() = behavior.state == BottomSheetBehavior.STATE_EXPANDED

    init {
        behavior.isHideable = false
        behavior.state = if (prefs.forecastSheetCollapsed) BottomSheetBehavior.STATE_COLLAPSED else BottomSheetBehavior.STATE_EXPANDED
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(sheet: View, newState: Int) {
                // Dragging and settling are on their way to one of these two.
                if (newState == BottomSheetBehavior.STATE_COLLAPSED) prefs.forecastSheetCollapsed = true
                if (newState == BottomSheetBehavior.STATE_EXPANDED) prefs.forecastSheetCollapsed = false
                labelHeaderAction()
                host.edgeMoved()
            }

            override fun onSlide(sheet: View, slideOffset: Float) = host.edgeMoved()
        })
        views.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            fitPeek()
            host.edgeMoved()
        }
        views.play.setOnClickListener { togglePlay() }
        views.sheetHeader.setOnClickListener { toggleExpanded() }
        views.scrub.addOnChangeListener { _, value, fromUser -> if (fromUser) seek(value.toInt()) }
        views.scrub.setLabelFormatter { value -> playback.steps.getOrNull(value.toInt())?.let(::describe).orEmpty() }
        views.chart.onSeek = ::seek
        views.share.setOnClickListener { host.share() }
        views.alertMe.setOnClickListener { host.alertMe() }
        views.archive.setOnClickListener { if (archive == null) host.openArchive() else host.leaveArchive() }
        views.legendBox.setOnClickListener { host.toggleLegendUnit() }
        labelHeaderAction()
        render()
    }

    /**
     * A tap on the handle or the header (the play button takes its own) opens a collapsed sheet and
     * closes an open one, as a swipe does.
     */
    private fun toggleExpanded() {
        behavior.state = if (expanded) BottomSheetBehavior.STATE_COLLAPSED else BottomSheetBehavior.STATE_EXPANDED
    }

    /** What the header's click does, for screen readers: it says so rather than just "double tap to activate". */
    private fun labelHeaderAction() {
        val context = views.root.context
        val label = context.getString(if (expanded) R.string.forecast_collapse else R.string.forecast_expand)
        ViewCompat.replaceAccessibilityAction(views.sheetHeader, AccessibilityActionCompat.ACTION_CLICK, label, null)
    }

    /** The system bars' room beside and under the sheet; the sheet's surface runs behind them. */
    fun setInsets(left: Int, right: Int, bottom: Int) {
        val side = views.root.resources.getDimensionPixelSize(R.dimen.map_sheet_padding)
        views.root.updatePadding(left = side + left, right = side + right, bottom = basePadding + bottom)
    }

    fun show(state: ForecastState, place: String?, nowSeconds: Long) {
        this.state = state
        this.place = place
        summary = (state as? ForecastState.Loaded)?.let { ForecastSummary.of(it.forecast, nowSeconds) }
        updateFrames()
        render()
    }

    /** The newest observation the page has, which is where the player's frames are when there is no forecast. */
    fun setNewestObservation(time: Long?) {
        if (time == newestObservation) return
        newestObservation = time
        updateFrames()
        render()
    }

    /** The map's buttons work only while the page runs; so do the ones here that call into it. */
    fun setMapReady(ready: Boolean) {
        mapReady = ready
        views.play.isEnabled = ready
        views.scrub.isEnabled = ready
        views.chart.isEnabled = ready
        views.share.isEnabled = ready
        views.archive.isEnabled = ready
        if (!ready) stop(resetMap = false)
    }

    /** The reader chose another radar colour map: the chart and the legend follow. */
    fun refreshPalette() = render()

    /**
     * What the legend explains: the page's radar product (null when unknown, read as reflectivity)
     * and, for reflectivity, whether it names the colours in pictograms or dBZ.
     */
    fun setLegend(product: RadarProduct?, unit: LegendUnit) {
        legendProduct = product
        legendUnit = unit
        render()
    }

    /**
     * The map opened [window] in the archive, or went back to live for null. The player steps through the
     * window's frames and rests on the picked moment; the forecast, which is about now, gives way until live.
     */
    fun showArchive(window: RadarArchive.Window?) {
        if (window == archive) return
        // The loop was over the other frames; the page has moved the map itself.
        handler.removeCallbacks(tick)
        playback.stop()
        archive = window
        updateFrames()
        render()
    }

    /** "Alert me here" is for someone who has no alerts yet. */
    fun setAlertAction(visible: Boolean) {
        views.alertMe.isVisible = visible
    }

    /** Back closes an open sheet before it leaves anything else. Returns whether it did. */
    fun collapseIfExpanded(): Boolean {
        if (!views.root.isVisible || !expanded) return false
        behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        return true
    }

    /** Ends the loop and, unless the page is gone, puts the map back on the newest observation. */
    fun stop(resetMap: Boolean = true) {
        handler.removeCallbacks(tick)
        val commands = playback.stop()
        if (resetMap) send(commands)
        syncPlayback()
    }

    private fun updateFrames() {
        archive?.let { window ->
            liveIndex = window.anchorIndex
            send(playback.update(window.steps, liveIndex))
            syncPlayback()
            return
        }
        val forecast = summary
        val around = newestObservation?.let(RadarFrames::around)
        val steps = forecast?.steps ?: around?.steps.orEmpty()
        liveIndex = if (forecast != null) RadarFrames.liveIndex(steps, forecast.liveIndex, newestObservation) else around?.liveIndex
        send(playback.update(steps, liveIndex))
        syncPlayback()
    }

    /** The player's commands to the page; in the archive, "back to live" is back to the picked moment. */
    private fun send(commands: List<ForecastPlayback.Command>) = host.run(RadarArchive.commands(commands, archive))

    private fun render() {
        val past = archive
        // The archive is about then, not about the rain here now: no chart, and the window in the header.
        val forecast = summary.takeIf { past == null }
        val located = state != ForecastState.NoLocation
        views.archive.text = views.root.context.getString(if (past == null) R.string.archive_open else R.string.archive_leave)
        views.archive.setIconResource(if (past == null) R.drawable.ic_history else R.drawable.ic_update)
        views.archive.contentDescription = views.root.context.getString(
            if (past == null) R.string.archive_open_description else R.string.archive_leave_description,
        )
        views.legend.parent.let { (it as View).isVisible = forecast != null }
        if (past != null) {
            views.headline.text = texts.archiveHeadline(past.anchor)
            views.subLine.text = texts.archiveSpan(past.start, past.end)
            views.subLine.isVisible = true
            views.chart.isVisible = false
            syncPlayback()
            return
        }
        views.headline.text = when (val current = state) {
            ForecastState.NoLocation -> texts.noLocation()
            ForecastState.Loading -> texts.checking()
            ForecastState.Failed -> texts.unavailable()
            is ForecastState.Loaded -> texts.headline(forecast?.headline ?: ForecastSummary.Headline.Unavailable)
        }
        views.subLine.text = if (located) texts.subLine(forecast, place) else ""
        views.subLine.isVisible = located
        views.chart.isVisible = forecast != null
        val palette = prefs.radarColorMapping
        renderLegend(palette)
        forecast?.let {
            views.chart.show(
                it.bars,
                it.nowPosition,
                it.labels.map { label -> label.position to texts.label(label.minutes) },
                palette,
                it.liveIndex?.plus(1),
            )
        }
        syncPlayback()
    }

    private fun togglePlay() {
        handler.removeCallbacks(tick)
        if (playback.playing) {
            playback.pause()
        } else {
            send(playback.play())
            if (playback.playing) handler.postDelayed(tick, STEP_MILLIS)
        }
        syncPlayback()
    }

    private fun seek(position: Int) {
        // Dragging takes over from the loop.
        handler.removeCallbacks(tick)
        playback.pause()
        send(playback.seek(position))
        syncPlayback()
    }

    /** Button, track, needle and the chip all say what the map shows. */
    private fun syncPlayback() {
        val steps = playback.steps
        val index = playback.index
        val selected = playback.selected
        views.play.setImageResource(if (playback.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
        views.play.contentDescription = views.root.context.getString(if (playback.playing) R.string.forecast_pause else R.string.forecast_play)
        // The chart scrubs while there is one; without a forecast the slider steps through the radar's frames.
        views.scrub.isVisible = steps.size >= 2 && (summary == null || archive != null)
        if (steps.size >= 2) {
            val last = (steps.size - 1).toFloat()
            val shown = (selected ?: 0).toFloat().coerceIn(0f, last)
            if (views.scrub.value > last) views.scrub.value = last
            views.scrub.valueTo = last
            views.scrub.value = shown
        }
        val step = selected?.let(steps::getOrNull)
        val forecast = summary.takeIf { archive == null }
        if (forecast == null || step == null) {
            views.chart.setNeedle(null, null, null, null)
        } else {
            // While live the needle only marks where a drag starts; the chip names the newest observation.
            views.chart.setNeedle(selected, forecast.position(step), index?.let { texts.clock(step) }, describe(step))
        }
        // In the archive the map rests on the picked moment, which is no live frame the chip could name by itself.
        host.shownFrame(index?.let { steps[it] } ?: archive?.anchor)
    }

    /** A frame as the chip names it, which is what a screen reader hears on the scrubber. */
    private fun describe(step: Long): String =
        if (archive != null) texts.archiveFrame(step) else texts.frame(step, newestObservation, System.currentTimeMillis() / 1000)

    private fun fitPeek() {
        // The peek is what is above the content: the handle and the header, and the room under the sheet.
        val peek = views.sheetHeader.bottom + views.root.paddingBottom
        if (peek <= 0 || peek == behavior.peekHeight || peekPending) return
        peekPending = true
        // Not inside the layout pass that reported it.
        views.root.post {
            peekPending = false
            behavior.setPeekHeight(views.sheetHeader.bottom + views.root.paddingBottom, false)
        }
    }

    /**
     * The legend as the page draws it: for reflectivity a strip of the page's colours over the range its
     * own legend covers, named by pictograms under it or by its end values in dBZ; for a column product
     * (echo tops, VIL) that product's own scale with its range and unit, which a tap doesn't change.
     */
    private fun renderLegend(palette: String) {
        val drawn = Triple(palette, legendProduct, legendUnit)
        if (drawn == legendDrawn) return
        legendDrawn = drawn
        val context = views.root.context
        val density = context.resources.displayMetrics.density
        val height = (8 * density).toInt()
        val outline = ContextCompat.getColor(context, R.color.map_outline)
        val column = ColumnScale.of(legendProduct)
        if (column != null) {
            views.legend.background = ColorBarDrawable(
                palette, -1, height, 4 * density, outline, column.min, column.max,
                colourAlong = column::colourAlong,
            )
            views.legendFrom.text = context.getString(R.string.map_legend_value, number(column.min), column.unit)
            views.legendTo.text = context.getString(R.string.map_legend_value, number(column.max), column.unit)
            views.legendFrom.isVisible = true
            views.legendTo.isVisible = true
            views.legendPictograms.isVisible = false
            views.legendBox.isClickable = false
            views.legendBox.contentDescription = null
            return
        }
        val to = RadarPalette.legendToDbz(palette)
        views.legend.background = ColorBarDrawable(palette, -1, height, 4 * density, outline, RadarPalette.LEGEND_FROM_DBZ, to)
        views.legendFrom.text = context.getString(R.string.forecast_legend_dbz, RadarPalette.LEGEND_FROM_DBZ.roundToInt())
        views.legendTo.text = context.getString(R.string.forecast_legend_dbz, to.roundToInt())
        val pictograms = legendUnit == LegendUnit.PICTOGRAM
        views.legendFrom.isVisible = !pictograms
        views.legendTo.isVisible = !pictograms
        views.legendPictograms.isVisible = pictograms
        views.legendBox.isClickable = true
        views.legendBox.contentDescription = context.getString(
            if (pictograms) R.string.map_legend_show_dbz else R.string.map_legend_show_pictograms,
        )
    }

    /** A scale's end value in the reader's number format, without a decimal when it has none. */
    private fun number(value: Double): String =
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

    private companion object {
        /** About a frame every half second: the whole hour and a half in under a minute. */
        const val STEP_MILLIS = 500L
    }
}
