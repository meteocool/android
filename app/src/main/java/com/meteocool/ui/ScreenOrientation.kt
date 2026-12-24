package com.meteocool.ui

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Bundle
import com.meteocool.R

/**
 * Which way the app's screens may turn, as on iOS: on a phone they stay
 * upright, as the map, its sheets, the settings and every other screen are
 * laid out for portrait. Only the 3D map turns with the phone ([com.meteocool.ui.map.WebMap]),
 * and the flight game holds landscape while it is up ([com.meteocool.ui.map.FlightMode]).
 * On a tablet everything turns.
 *
 * Phone or tablet is the `portrait_only` resource, true in `values` and false
 * in `values-sw600dp`, so a foldable opened out counts as a tablet.
 */
object ScreenOrientation {

    /** Puts [activity] upright on a phone, or lets it turn: always on a tablet, on a phone when [turns]. */
    fun apply(activity: Activity, turns: Boolean = false) {
        val wanted = if (turns || !activity.resources.getBoolean(R.bool.portrait_only)) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (activity.requestedOrientation != wanted) activity.requestedOrientation = wanted
    }

    /** Every activity of the app starts upright on a phone, from before its first layout. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = apply(activity)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
