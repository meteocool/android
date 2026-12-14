package com.meteocool.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.weather.WeatherData
import com.meteocool.weather.RainForecast
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

class WidgetUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val requested = inputData.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val ids = RainWidgetProvider.ids(context).filter { requested == AppWidgetManager.INVALID_APPWIDGET_ID || it == requested }
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            render(context, id)
        }
        return Result.success()
    }

    private suspend fun render(context: Context, id: Int) {
        val manager = AppWidgetManager.getInstance(context)
        val info = manager.getAppWidgetInfo(id) ?: return
        val kind = RainWidgetProvider.kind(info.provider.className) ?: return
        val config = WidgetStore.load(context, id)
        if (kind == WidgetKind.CLOCK || kind == WidgetKind.FORECAST) return renderSmall(context, manager, id, info.provider, kind, config)
        val views = RemoteViews(context.packageName, R.layout.widget_rain)
        // Launchers reapply updates to existing views, so XML defaults do not clear an old map.
        views.setViewVisibility(R.id.widget_map, View.GONE)
        views.setImageViewBitmap(R.id.widget_map, null)
        val edit = bindButtons(context, views, id, info.provider)
        views.setTextViewText(R.id.widget_title, context.getString(kind.title))
        views.removeAllViews(R.id.widget_rows)
        if (config == null) {
            views.setTextViewText(R.id.widget_updated, context.getString(R.string.widget_configure))
            views.setOnClickPendingIntent(R.id.widget_content, edit)
            manager.updateAppWidget(id, views)
            return
        }
        views.setTextViewText(R.id.widget_updated, context.getString(R.string.car_loading))
        manager.updateAppWidget(id, views)
        val drawnFor = Look(context)
        val threshold = (config.threshold ?: drawnFor.intensity).toDouble()
        val current = if (config.places.any { it.current }) WidgetData.currentLocation(context) else null
        var newest: Long? = null
        val limit = if (kind != WidgetKind.PLACES) 1 else visiblePlaceCount(
            manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 280),
            context.resources.configuration.fontScale)
        for ((index, place) in config.places.take(limit).withIndex()) {
            val latitude = place.latitude ?: current?.latitude
            val longitude = place.longitude ?: current?.longitude
            val row = RemoteViews(context.packageName, if (kind == WidgetKind.PLACES) R.layout.widget_place_compact else R.layout.widget_place)
            val name = if (place.current) context.getString(R.string.widget_current_location) else place.name
            row.setTextViewText(R.id.widget_place_name, name)
            val forecast = if (latitude != null && longitude != null) WeatherData.forecast(context, latitude, longitude, threshold) else null
            val now = System.currentTimeMillis() / 1000
            val valid = forecast?.takeIf { it.phase(now) != RainForecast.Phase.Unavailable }
            val status = if (latitude == null || longitude == null) context.getString(R.string.widget_no_location)
                else valid?.let { WidgetGraphics.summary(context, it, now) } ?: context.getString(R.string.widget_unavailable)
            row.setTextViewText(R.id.widget_place_summary, status)
            row.setContentDescription(R.id.widget_place_row, "$name. $status")
            if (valid != null) {
                newest = minOf(newest ?: Long.MAX_VALUE, valid.at((valid.observed - 1).coerceAtLeast(0)))
                if (kind != WidgetKind.RADAR || config.overlay == 2) {
                    val picture = WidgetGraphics.chart(context, valid,
                        if (kind == WidgetKind.RADAR) WidgetRange.HOUR else config.range, kind == WidgetKind.PLACES)
                    row.setImageViewBitmap(R.id.widget_chart, picture)
                    row.setViewVisibility(R.id.widget_chart, View.VISIBLE)
                }
                if (kind == WidgetKind.RADAR && config.overlay == 0) row.setViewVisibility(R.id.widget_place_summary, View.GONE)
            }
            if (latitude != null && longitude != null) {
                val open = openMap(context, id * 8 + index, latitude, longitude, config.zoom)
                row.setOnClickPendingIntent(R.id.widget_place_row, open)
                if (index == 0 && kind == WidgetKind.RADAR) {
                    // A map without a fresh observation could show an old storm as the present weather.
                    val options = manager.getAppWidgetOptions(id)
                    val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >
                        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    val map = if (valid != null) WidgetData.map(context, latitude, longitude, config.zoom, wide) else null
                    if (map != null) {
                        views.setImageViewBitmap(R.id.widget_map, map)
                        views.setOnClickPendingIntent(R.id.widget_map, open)
                        views.setViewVisibility(R.id.widget_map, View.VISIBLE)
                        views.setContentDescription(R.id.widget_map, context.getString(R.string.widget_map_description, name))
                    } else {
                        row.setTextViewText(R.id.widget_place_summary, context.getString(R.string.widget_unavailable))
                        row.setViewVisibility(R.id.widget_place_summary, View.VISIBLE)
                    }
                }
            }
            views.addView(R.id.widget_rows, row)
        }
        views.setTextViewText(R.id.widget_updated, newest?.let {
            context.getString(R.string.widget_as_of, WidgetGraphics.timestamp(context, it))
        } ?: context.getString(R.string.widget_refresh_help))
        currentCoroutineContext().ensureActive()
        if (drawnFor != Look(context) || config != WidgetStore.load(context, id) || manager.getAppWidgetInfo(id) == null) return
        manager.updateAppWidget(id, views)
    }

    /** The rain clock and the rain forecast: one place, what is on screen kept until the next forecast is drawn. */
    private suspend fun renderSmall(context: Context, manager: AppWidgetManager, id: Int, provider: ComponentName, kind: WidgetKind, config: WidgetConfig?) {
        if (config == null) {
            val clock = kind == WidgetKind.CLOCK
            val views = RemoteViews(context.packageName, if (clock) R.layout.widget_clock else R.layout.widget_forecast)
            views.setTextViewText(if (clock) R.id.widget_updated else R.id.widget_place_summary, context.getString(R.string.widget_configure))
            views.setOnClickPendingIntent(R.id.widget_content, bindButtons(context, views, id, provider))
            manager.updateAppWidget(id, views)
            return
        }
        val drawnFor = Look(context)
        val place = config.places.first()
        val current = if (place.current) WidgetData.currentLocation(context) else null
        val latitude = place.latitude ?: current?.latitude
        val longitude = place.longitude ?: current?.longitude
        val forecast = if (latitude != null && longitude != null)
            WeatherData.forecast(context, latitude, longitude, (config.threshold ?: drawnFor.intensity).toDouble()) else null
        val now = System.currentTimeMillis() / 1000
        val valid = forecast?.takeIf { it.phase(now) != RainForecast.Phase.Unavailable }
        val name = if (place.current) context.getString(R.string.widget_current_location) else place.shortName
        val status = when {
            latitude == null || longitude == null -> context.getString(R.string.widget_no_location)
            valid == null -> context.getString(R.string.widget_unavailable)
            else -> WidgetGraphics.summary(context, valid, now)
        }
        val spoken = listOfNotNull(name, status, valid?.let { WidgetGraphics.timestamp(context, it.at(it.observed - 1)) }).joinToString(". ")
        val open = if (latitude != null && longitude != null) openMap(context, id * 8, latitude, longitude, config.zoom) else null
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            bindButtons(context, this, id, provider)
            setContentDescription(R.id.widget_chart, spoken)
            if (open != null) setOnClickPendingIntent(R.id.widget_content, open)
        }
        val views = if (kind == WidgetKind.CLOCK) clock(context, manager.getAppWidgetOptions(id),
            { WidgetGraphics.clock(context, valid, config.dialHours, name, status, it) }, { views(R.layout.widget_clock) })
        else views(R.layout.widget_forecast).apply {
            setTextViewText(R.id.widget_place_name, name)
            setTextViewText(R.id.widget_place_summary, status)
            // Why there is no chart takes the chart's room.
            setInt(R.id.widget_place_summary, "setMaxLines", if (valid == null) 3 else 1)
            val shown = valid?.let { WidgetGraphics.shown(it, config.range) }
            setImageViewBitmap(R.id.widget_chart, valid?.let { WidgetGraphics.bars(context, it, config.range) })
            setTextViewText(R.id.widget_from, shown?.let { WidgetGraphics.time(context, valid.at(it.first)) }.orEmpty())
            setTextViewText(R.id.widget_to, shown?.let { WidgetGraphics.time(context, valid.at(it.last)) }.orEmpty())
        }
        currentCoroutineContext().ensureActive()
        if (drawnFor != Look(context) || config != WidgetStore.load(context, id) || manager.getAppWidgetInfo(id) == null) return
        manager.updateAppWidget(id, views)
    }

    /** The rain clock's [layout] with the dial [draw]n for it, so many pixels a side, in a square whatever the cells' shape. */
    private fun clock(context: Context, options: Bundle, draw: (Int) -> Bitmap, layout: () -> RemoteViews): RemoteViews {
        // A launcher's cells are at their narrowest and tallest in portrait, and the other way round in landscape.
        fun size(width: String, height: String) = SizeF(options.getInt(width).toFloat(), options.getInt(height).toFloat())
        val portrait = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val landscape = size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val density = context.resources.displayMetrics.density
        val picture = draw(dialPixels(maxOf(minOf(portrait.width, portrait.height), minOf(landscape.width, landscape.height)), density))
        fun views(size: SizeF) = layout().apply {
            setImageViewBitmap(R.id.widget_chart, picture)
            setViewVisibility(R.id.widget_updated, View.GONE)
            val (sides, ends) = squareMargins(size.width, size.height)
            setViewPadding(R.id.widget_content, (sides * density).toInt(), (ends * density).toInt(), (sides * density).toInt(), (ends * density).toInt())
        }
        // One for each size the launcher may show it at, and so its own square in each.
        val sizes = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) emptyList() else
            BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty().distinct()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.isNotEmpty())
            RemoteViews(sizes.associateWith(::views)) else RemoteViews(views(landscape), views(portrait))
    }

    /** The gear and the refresh button; returns what the gear opens. */
    private fun bindButtons(context: Context, views: RemoteViews, id: Int, provider: ComponentName): PendingIntent {
        val edit = PendingIntent.getActivity(context, id, Intent(context, WidgetConfigActivity::class.java)
            .setData(Uri.parse("meteocool-widget://configure/$id"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_edit, edit)
        views.setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(context, id,
            Intent(RainWidgetProvider.REFRESH).setComponent(provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), IMMUTABLE))
        return edit
    }

    private fun openMap(context: Context, request: Int, latitude: Double, longitude: Double, zoom: Double): PendingIntent {
        val link = Uri.parse(MeteocoolEnvironment.current.webHost).buildUpon()
            .appendQueryParameter("latLonZ", "$latitude,$longitude,$zoom").build()
        return PendingIntent.getActivity(context, request,
            Intent(context, MeteocoolActivity::class.java).setAction(Intent.ACTION_VIEW).setData(link), IMMUTABLE)
    }

    /** The app's settings a widget is drawn by: one drawn while they changed is not shown. */
    private data class Look(val api: String, val intensity: Int, val palette: String, val baseLayer: String) {
        constructor(context: Context) : this(MeteocoolEnvironment.currentApiBase, context.app.prefs.intensityDbz,
            context.app.prefs.radarColorMapping, context.app.prefs.baseLayer)
    }

    private companion object {
        const val IMMUTABLE = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
