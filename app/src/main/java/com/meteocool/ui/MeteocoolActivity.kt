package com.meteocool.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewGroupCompat
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.location.LocationPermissionWarning
import com.meteocool.notifications.Notifications
import com.meteocool.ui.map.MapDialog
import com.meteocool.ui.map.MapScreen
import com.meteocool.ui.map.MapViewModel
import com.meteocool.ui.map.SharedLink
import com.meteocool.ui.map.WebMap
import com.meteocool.ui.onboarding.OnboardingActivity
import com.meteocool.ui.theme.MeteocoolTheme

/**
 * The map. Settings is a screen of its own,
 * [com.meteocool.preferences.SettingsActivity].
 */
class MeteocoolActivity : ComponentActivity() {

    private val mapViewModel: MapViewModel by viewModels()

    /** Null only where onboarding comes first and this activity ends at once. */
    private var map: WebMap? = null

    private var acknowledgedNotificationTap = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A shared link comes here directly, past SplashActivity's check;
        // onboarding hands it back when it is done.
        if (!app.prefs.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java).setAction(intent.action).setData(intent.data))
            finish()
            return
        }
        val map = WebMap(this, mapViewModel).also { map = it }
        map.create()
        show(map)

        val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (map.goBack()) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        }
        onBackPressedDispatcher.addCallback(this, back)

        if (savedInstanceState == null) {
            handleNotificationTap(intent)
            handleSharedLink(intent)
        }
    }

    /**
     * The app's buttons in Compose over the map's page, which is a view of its
     * own below them: hosted inside Compose, its touches would go through
     * Compose's, and a pinch did not arrive whole. What Compose does not take
     * falls through to the page.
     */
    private fun show(map: WebMap) {
        enableEdgeToEdge()
        val root = FrameLayout(this)
        root.setBackgroundResource(R.color.window_background)
        root.addView(map.container)
        root.addView(ComposeView(this).apply { setContent { MeteocoolTheme { MapScreen(map) } } })
        // Before Android 11, the insets the page's container consumes would not reach the buttons either.
        ViewGroupCompat.installCompatInsetsDispatch(root)
        setContentView(root)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotificationTap(intent)
        handleSharedLink(intent)
    }

    private fun handleNotificationTap(intent: Intent?) {
        if (Notifications.isFromNotification(intent)) {
            acknowledgedNotificationTap = true
            app.registration.acknowledge("notification")
        }
    }

    /** A shared map link or a flight's link (App Links on meteocool.com and app.meteocool.com); anything else is ignored. */
    private fun handleSharedLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        SharedLink.flight(intent.dataString)?.let {
            mapViewModel.openFlight(it)
            return
        }
        SharedLink.search(intent.dataString)?.let { mapViewModel.openLink(it) }
    }

    override fun onStart() {
        super.onStart()
        map?.start()
        app.registration.refreshAuthorization()
    }

    override fun onResume() {
        super.onResume()
        map?.resume()
        // Being in the app counts as having seen the alert.
        Notifications.clearAll(this)
        if (acknowledgedNotificationTap) {
            acknowledgedNotificationTap = false
        } else if (app.prefs.pushToken != null) {
            app.registration.acknowledge("foreground")
        }
        map?.let { if (LocationPermissionWarning.isDue(this)) it.ui.dialog = MapDialog.LOCATION_DOWNGRADED }
    }

    override fun onPause() {
        map?.pause()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        map?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        map?.destroy()
    }

    /** The activity turns and folds without restarting, so the page and a flight on it survive. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        map?.applyOrientation()
    }
}
