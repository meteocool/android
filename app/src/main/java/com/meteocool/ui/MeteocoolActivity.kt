package com.meteocool.ui

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.meteocool.BuildConfig
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.databinding.ActivityMeteocoolBinding
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.LocationPermissionWarning
import com.meteocool.notifications.Notifications
import com.meteocool.ui.map.MapViewModel
import com.meteocool.ui.map.SharedLink
import com.meteocool.ui.map.WebFragment
import com.meteocool.ui.onboarding.OnboardingActivity

/**
 * The map, with the settings in a drawer.
 */
class MeteocoolActivity : AppCompatActivity() {

    companion object {
        /** The demo alert is shown once per launch, not on every return to the app. */
        private var demoNoticeShown = false
    }

    private lateinit var binding: ActivityMeteocoolBinding

    private val mapViewModel: MapViewModel by viewModels()

    private var demoNotice: Dialog? = null
    private var locationWarning: Dialog? = null
    private var acknowledgedNotificationTap = false

    /** Settings, even part-way open, the demo notice or the location warning is over the map. */
    val coversMap: Boolean
        get() = binding.drawerLayout.isDrawerVisible(GravityCompat.START) ||
            demoNotice?.isShowing == true || locationWarning?.isShowing == true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A shared link comes here directly, past SplashActivity's check;
        // onboarding hands it back when it is done.
        if (!app.prefs.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java).setAction(intent.action).setData(intent.data))
            finish()
            return
        }
        binding = ActivityMeteocoolBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.drawerHeader.appVersion.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        ViewCompat.setOnApplyWindowInsetsListener(binding.drawer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, top = bars.top, bottom = bars.bottom)
            insets
        }

        val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.drawerLayout.isDrawerOpen(GravityCompat.START) ->
                        binding.drawerLayout.closeDrawer(GravityCompat.START)
                    mapFragment()?.goBack() == true -> Unit
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, back)
        // The map owns horizontal drags; the drawer opens from the settings button.
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        binding.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerClosed(drawerView: android.view.View) {
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            }
        })

        if (savedInstanceState == null) {
            handleNotificationTap(intent)
            handleSharedLink(intent)
        }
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

    /** A shared map link or a flight's link (App Links on app.meteocool.com); anything else is ignored. */
    private fun handleSharedLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        SharedLink.flight(intent.dataString)?.let {
            mapViewModel.openFlight(it)
            return
        }
        SharedLink.search(intent.dataString)?.let { mapViewModel.openLink(it) }
    }

    private fun mapFragment(): WebFragment? = supportFragmentManager.findFragmentById(R.id.map) as? WebFragment

    fun openSettings() {
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
        binding.drawerLayout.openDrawer(GravityCompat.START)
    }

    fun openDataLicences() {
        openSettings()
        (supportFragmentManager.findFragmentById(R.id.settingsContainer) as? com.meteocool.preferences.SettingsFragment)
            ?.scrollToPreference("data_sources")
    }

    override fun onStart() {
        super.onStart()
        app.registration.refreshAuthorization()
    }

    override fun onResume() {
        super.onResume()
        // Being in the app counts as having seen the alert.
        Notifications.clearAll(this)
        if (acknowledgedNotificationTap) {
            acknowledgedNotificationTap = false
        } else if (app.prefs.pushToken != null) {
            app.registration.acknowledge("foreground")
        }
        presentDemoNoticeIfNeeded()
        // One alert at a time; the warning waits for the next return.
        if (demoNotice?.isShowing != true && locationWarning?.isShowing != true) {
            locationWarning = LocationPermissionWarning.showIfNeeded(this)
        }
    }

    /** Demo Mode replays a recorded storm; nobody should take it for today's weather. */
    private fun presentDemoNoticeIfNeeded() {
        if (demoNoticeShown || MeteocoolEnvironment.current != MeteocoolEnvironment.DEMO || !app.prefs.onboardingDone) return
        demoNoticeShown = true
        demoNotice = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.demo_notice_title)
            .setMessage(R.string.demo_notice_message)
            .setNegativeButton(R.string.demo_notice_disable) { _, _ ->
                // Reloads the map and moves the push registration (MeteocoolEnvironment.changes).
                MeteocoolEnvironment.select(MeteocoolEnvironment.APP, app.prefs)
            }
            .setPositiveButton(R.string.demo_notice_continue, null)
            .show()
    }
}
