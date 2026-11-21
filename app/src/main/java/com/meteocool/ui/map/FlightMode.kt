package com.meteocool.ui.map

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * The window while the page's flight game is up: turned to landscape, the
 * system bars hidden until swiped in, and laid out into the display cutout.
 * The fragment hides its own buttons and hands the cutout to the page.
 *
 * What the window had before is kept and put back on [leave], so a page that
 * goes away mid-flight never leaves the app in landscape. The activity
 * handles rotation itself (its configChanges), so the WebView and the flight
 * survive the turn.
 */
class FlightMode(private val activity: Activity) {

    var active = false
        private set

    private var orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var barsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    private var cutoutMode = 0

    private val bars: WindowInsetsControllerCompat
        get() = WindowCompat.getInsetsController(activity.window, activity.window.decorView)

    fun enter() {
        if (active) return
        active = true
        orientation = activity.requestedOrientation
        barsBehavior = bars.systemBarsBehavior
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            cutoutMode = activity.window.attributes.layoutInDisplayCutoutMode
            // enableEdgeToEdge asks for the same; the flight does not rely on it.
            setCutoutMode(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            )
        }
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideBars()
    }

    /** Hides the bars again; older Androids bring them back when the app returns. */
    fun reapply() {
        if (active) hideBars()
    }

    fun leave() {
        if (!active) return
        active = false
        bars.show(WindowInsetsCompat.Type.systemBars())
        bars.systemBarsBehavior = barsBehavior
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setCutoutMode(cutoutMode)
        activity.requestedOrientation = orientation
    }

    private fun hideBars() {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setCutoutMode(mode: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val window = activity.window
        if (window.attributes.layoutInDisplayCutoutMode == mode) return
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = mode }
    }
}
