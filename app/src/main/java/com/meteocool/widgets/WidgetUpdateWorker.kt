package com.meteocool.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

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
        if (kind != WidgetKind.RADAR) return renderSmall(context, manager, id, info.provider, kind, config)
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
        val place = config.places.first()
        val latitude = place.latitude ?: current?.latitude
        val longitude = place.longitude ?: current?.longitude
        val row = RemoteViews(context.packageName, R.layout.widget_place)
        val name = if (place.current) context.getString(R.string.widget_current_location) else place.name
        row.setTextViewText(R.id.widget_place_name, name)
        val (valid, status) = forecast(context, latitude, longitude, threshold)
        row.setTextViewText(R.id.widget_place_summary, status)
        row.setContentDescription(R.id.widget_place_row, "$name. $status")
        if (valid != null && config.overlay == 2) {
            row.setImageViewBitmap(R.id.widget_chart, WidgetGraphics.chart(context, valid, WidgetRange.HOUR))
            row.setViewVisibility(R.id.widget_chart, View.VISIBLE)
        }
        if (valid != null && config.overlay == 0) row.setViewVisibility(R.id.widget_place_summary, View.GONE)
        if (latitude != null && longitude != null) {
            val open = openMap(context, id * 8, latitude, longitude, config.zoom)
            row.setOnClickPendingIntent(R.id.widget_place_row, open)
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
        views.addView(R.id.widget_rows, row)
        views.setTextViewText(R.id.widget_updated, valid?.let {
            context.getString(R.string.widget_as_of, WidgetGraphics.timestamp(context, it.at((it.observed - 1).coerceAtLeast(0))))
        } ?: context.getString(R.string.widget_refresh_help))
        currentCoroutineContext().ensureActive()
        if (drawnFor != Look(context) || config != WidgetStore.load(context, id) || manager.getAppWidgetInfo(id) == null) return
        manager.updateAppWidget(id, views)
    }

    /** The place's forecast, unless there is none to show, and what to say of it. */
    private suspend fun forecast(context: Context, latitude: Double?, longitude: Double?, threshold: Double): Pair<RainForecast?, String> {
        if (latitude == null || longitude == null) return null to context.getString(R.string.widget_no_location)
        val now = System.currentTimeMillis() / 1000
        val valid = WeatherData.forecast(context, latitude, longitude, threshold)?.takeIf { it.phase(now) != RainForecast.Phase.Unavailable }
        return valid to (valid?.let { WidgetGraphics.summary(context, it, now) } ?: context.getString(R.string.widget_unavailable))
    }

    /** Every widget but the radar map: what is on screen is kept until the next forecast is drawn. */
    private suspend fun renderSmall(context: Context, manager: AppWidgetManager, id: Int, provider: ComponentName, kind: WidgetKind, config: WidgetConfig?) {
        if (config == null) {
            val views = RemoteViews(context.packageName, manager.getAppWidgetInfo(id)?.initialLayout ?: return)
            views.setTextViewText(if (kind == WidgetKind.FORECAST) R.id.widget_place_summary else R.id.widget_updated,
                context.getString(R.string.widget_configure))
            views.setOnClickPendingIntent(R.id.widget_content, bindButtons(context, views, id, provider))
            manager.updateAppWidget(id, views)
            return
        }
        val drawnFor = Look(context)
        val sizes = sizes(manager.getAppWidgetOptions(id))
        val buttons: (RemoteViews) -> Unit = { bindButtons(context, it, id, provider) }
        val views = if (kind == WidgetKind.PLACES) places(context, id, sizes, config, drawnFor, buttons)
            else onePlace(context, id, sizes, kind, config, drawnFor, buttons)
        currentCoroutineContext().ensureActive()
        if (drawnFor != Look(context) || config != WidgetStore.load(context, id) || manager.getAppWidgetInfo(id) == null) return
        manager.updateAppWidget(id, views)
    }

    /** The rain clock or the rain forecast. */
    private suspend fun onePlace(context: Context, id: Int, sizes: List<SizeF>, kind: WidgetKind, config: WidgetConfig, look: Look,
        buttons: (RemoteViews) -> Unit): RemoteViews {
        val place = config.places.first()
        val current = if (place.current) WidgetData.currentLocation(context) else null
        val latitude = place.latitude ?: current?.latitude
        val longitude = place.longitude ?: current?.longitude
        val (valid, status) = forecast(context, latitude, longitude, (config.threshold ?: look.intensity).toDouble())
        val name = if (place.current) context.getString(R.string.widget_current_location) else place.shortName
        val spoken = listOfNotNull(name, status, valid?.let { WidgetGraphics.timestamp(context, it.at(it.observed - 1)) }).joinToString(". ")
        val open = if (latitude != null && longitude != null) openMap(context, id * 8, latitude, longitude, config.zoom) else null
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            buttons(this)
            setContentDescription(R.id.widget_chart, spoken)
            if (open != null) setOnClickPendingIntent(R.id.widget_content, open)
        }
        if (kind == WidgetKind.CLOCK) {
            val density = context.resources.displayMetrics.density
            val picture = WidgetGraphics.clock(context, valid, config.dialHours, name, status,
                dialPixels(sizes.maxOf { minOf(it.width, it.height) }, density))
            return bySize(sizes) { size ->
                views(R.layout.widget_clock).apply {
                    setImageViewBitmap(R.id.widget_chart, picture)
                    setViewVisibility(R.id.widget_updated, View.GONE)
                    val (sides, ends) = squareMargins(size.width, size.height)
                    setViewPadding(R.id.widget_content, (sides * density).toInt(), (ends * density).toInt(), (sides * density).toInt(), (ends * density).toInt())
                }
            }
        }
        return views(R.layout.widget_forecast).apply {
            setTextViewText(R.id.widget_place_name, name)
            setTextViewText(R.id.widget_place_summary, status)
            // Why there is no chart takes the chart's room.
            setInt(R.id.widget_place_summary, "setMaxLines", if (valid == null) 3 else 1)
            val shown = valid?.let { WidgetGraphics.shown(it, config.range) }
            setImageViewBitmap(R.id.widget_chart, valid?.let { WidgetGraphics.bars(context, it, config.range, 960, 240) })
            setTextViewText(R.id.widget_from, shown?.let { WidgetGraphics.time(context, valid.at(it.first)) }.orEmpty())
            setTextViewText(R.id.widget_to, shown?.let { WidgetGraphics.time(context, valid.at(it.last)) }.orEmpty())
        }
    }

    /** As many of the places as fit, and under them the time their charts show. */
    private suspend fun places(context: Context, id: Int, sizes: List<SizeF>, config: WidgetConfig, look: Look,
        buttons: (RemoteViews) -> Unit): RemoteViews {
        val fontScale = context.resources.configuration.fontScale
        val threshold = (config.threshold ?: look.intensity).toDouble()
        val current = if (config.places.any { it.current }) WidgetData.currentLocation(context) else null
        var oldest: RainForecast? = null
        val chosen = config.places.take(sizes.maxOf { visiblePlaceCount(it.height, fontScale) })
        val forecasts = chosen.mapThreeAtATime {
            forecast(context, it.latitude ?: current?.latitude, it.longitude ?: current?.longitude, threshold)
        }
        val rows = chosen.mapIndexed { index, place ->
            val latitude = place.latitude ?: current?.latitude
            val longitude = place.longitude ?: current?.longitude
            val (valid, status) = forecasts[index]
            if (valid != null) oldest = minOf(oldest ?: valid, valid, compareBy { it.at(it.observed) })
            val name = when {
                place.current -> context.getString(R.string.widget_current_location)
                config.places.count { it.shortName == place.shortName } > 1 -> place.name
                else -> place.shortName
            }
            // A dry place needs no chart, and its words are the longest.
            val chart = valid?.takeIf { it.phase(System.currentTimeMillis() / 1000) != RainForecast.Phase.Dry && WidgetGraphics.anyRain(it, config.range) }
                ?.let { WidgetGraphics.bars(context, it, config.range, 288, 104) }
            val open = if (latitude != null && longitude != null) openMap(context, id * 8 + index, latitude, longitude, config.zoom) else null
            fun(lines: Int) = RemoteViews(context.packageName, R.layout.widget_places_row).apply {
                setTextViewText(R.id.widget_place_name, name)
                setTextViewText(R.id.widget_place_summary, status)
                setInt(R.id.widget_place_summary, "setMaxLines", lines)
                setContentDescription(R.id.widget_place_row, "$name. $status")
                setImageViewBitmap(R.id.widget_chart, chart)
                setViewVisibility(R.id.widget_chart, if (chart != null) View.VISIBLE else View.GONE)
                if (open != null) setOnClickPendingIntent(R.id.widget_place_row, open)
            }
        }
        val time = oldest?.let {
            val shown = WidgetGraphics.shown(it, config.range)
            WidgetGraphics.time(context, it.at(shown.first)) + " – " + WidgetGraphics.time(context, it.at(shown.last))
        }.orEmpty()
        return bySize(sizes) { size ->
            RemoteViews(context.packageName, R.layout.widget_places).apply {
                buttons(this)
                setTextViewText(R.id.widget_updated, time)
                removeAllViews(R.id.widget_rows)
                val fitting = rows.take(visiblePlaceCount(size.height, fontScale))
                fitting.forEach { addView(R.id.widget_rows, it(placeLines(size.height, fontScale, fitting.size))) }
            }
        }
    }

    /** The sizes in dp the launcher may show a widget at; before Android 12 portrait's, then landscape's. */
    private fun sizes(options: Bundle): List<SizeF> {
        // A launcher's cells are at their narrowest and tallest in portrait, and the other way round in landscape.
        fun dp(option: String) = options.getInt(option).takeIf { it > 0 }?.toFloat() ?: 110f
        val exact = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) emptyList() else
            BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
        return exact.ifEmpty {
            listOf(SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
                SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)))
        }
    }

    /** What [views] makes for each of the [sizes], for the launcher to show the one that fits. */
    private fun bySize(sizes: List<SizeF>, views: (SizeF) -> RemoteViews): RemoteViews =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RemoteViews(sizes.associateWith(views))
        else RemoteViews(views(sizes[1]), views(sizes[0]))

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

/** Reads three places at a time, so that a slow one does not hold up all the rest. The answers keep the places' order. */
internal suspend fun <T, R> List<T>.mapThreeAtATime(read: suspend (T) -> R): List<R> = coroutineScope {
    val semaphore = Semaphore(3)
    map { async { semaphore.withPermit { read(it) } } }.awaitAll()
}
