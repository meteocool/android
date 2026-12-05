package com.meteocool.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

open class RainWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        schedule(context, delayFirst = true)
        refresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == REFRESH) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (id in ids(context)) refresh(context, id, requireNetwork = false)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context, id)

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach {
            WidgetStore.delete(context, it)
            WorkManager.getInstance(context).cancelUniqueWork("widget-$it")
        }
    }

    override fun onDisabled(context: Context) {
        if (ids(context).isEmpty()) WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    companion object {
        const val REFRESH = "com.meteocool.widgets.REFRESH"
        private const val PERIODIC = "rain-widgets"
        private val providers = listOf(RadarWidgetProvider::class.java, ForecastWidgetProvider::class.java,
            ClockWidgetProvider::class.java, PlacesWidgetProvider::class.java)

        fun kind(className: String?): WidgetKind? = providers.indexOfFirst { it.name == className }
            .takeIf { it >= 0 }?.let { WidgetKind.entries[it] }

        fun ids(context: Context): List<Int> = providers.flatMap {
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, it)).toList()
        }

        fun schedule(context: Context, delayFirst: Boolean = false) {
            if (ids(context).isEmpty()) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val builder = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
            if (delayFirst) builder.setInitialDelay(15, TimeUnit.MINUTES)
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                builder.build(),
            )
        }

        fun refresh(
            context: Context,
            id: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            requireNetwork: Boolean = true,
        ) {
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID && ids(context).isEmpty()) return
            val builder = OneTimeWorkRequestBuilder<WidgetUpdateWorker>()
                .setInputData(workDataOf(AppWidgetManager.EXTRA_APPWIDGET_ID to id))
            if (requireNetwork) {
                builder.setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                "widget-$id",
                ExistingWorkPolicy.REPLACE,
                builder.build(),
            )
        }
    }
}

class RadarWidgetProvider : RainWidgetProvider()
class ForecastWidgetProvider : RainWidgetProvider()
class ClockWidgetProvider : RainWidgetProvider()
class PlacesWidgetProvider : RainWidgetProvider()
